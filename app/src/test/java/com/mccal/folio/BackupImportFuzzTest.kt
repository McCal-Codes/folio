package com.mccal.folio

import android.content.ComponentName
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/**
 * A backup's setup section and a Nova Launcher backup both come from a file the person picked, which could be damaged or
 * made to do harm. Each parser must answer every one quickly, by refusing it or with a result inside what Folio allows
 * (PRV-15). This throws thousands of damaged and hostile files at them, the way the theme importer and the Market's
 * parsers are fuzzed. A refusal is any exception; an Error (a stack overflow, running out of memory) is a finding.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupImportFuzzTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val icon: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private fun app(name: String) = AppEntry("com.example.$name/com.example.$name.Main", name.replaceFirstChar(Char::uppercase), icon)
    private val apps = listOf("mail", "phone", "notes", "photos", "chat", "maps").map(::app)
    private val home = LauncherState(apps = apps, loading = false)

    /** What a hostile or broken file might put where a value should be. */
    // Made afresh each time: one shared list and object would end up inside each other after enough mutations, a loop no file can hold.
    private val junk: List<Any> get() = listOf(
        JSONObject.NULL, "", " ", "null", "🙂".repeat(200), "x".repeat(5_000), -1, 0, Int.MAX_VALUE, Int.MIN_VALUE, Long.MIN_VALUE,
        Long.MAX_VALUE, 1e308, -1e308, 0.5, true, false, JSONArray(), JSONObject(), JSONArray().put(JSONArray().put(1)),
        "https://example.com/", "http://example.com/", "https://user:pw@example.com/?token=1", "art:", "art:moon-hills", "photo",
        "/data/data/com.mccal.folio/files/x", "../../x", "\u0000", "com.evil/.Main",
    )

    private fun <T> expectRefusalOrResult(input: String, run: () -> T): T? = try { run() } catch (_: Exception) { null }
        catch (error: Throwable) { fail("${error::class.java.simpleName} for ${input.take(160)}"); null }

    private fun timed(label: String, limitSeconds: Double, block: () -> Unit) {
        val started = System.nanoTime()
        block()
        val seconds = (System.nanoTime() - started) / 1e9
        assertTrue("$label took ${"%.1f".format(seconds)} s", seconds < limitSeconds)
    }

    // The setup section ------------------------------------------------------------------------------------------------

    private val setupSeed: String = run {
        val state = home.copy(iconShape = IconShape.CIRCLE, reduceMotion = true, cornerRadius = 22f, minPages = 3, hiddenPages = setOf(1),
            folderColors = mapOf("folder:a" to 0xFF336699), islandAlertAppsOff = setOf("com.example.mail"), messagesApp = "com.example.chat",
            iconStacks = mapOf(apps[0].id to listOf(apps[1].id)), widgetStacks = mapOf(5 to listOf(CLOCK_WIDGET)),
            bigClockStyles = mapOf(5 to BigClockStyle(weight = 300)), standByStands = listOf(StandAngle(0f, .94f, .34f)))
        val prefs = mapOf(
            SetupPrefs.APPEARANCE to mapOf("mode" to "DARK", "accent" to "FOLIO_TEAL"),
            SetupPrefs.FOLIO to mapOf("island_extra_cover" to 12.5f, "island_pos_cover" to "0.5,12", "fold_motion_ripple" to false,
                "island_style_custom_color" to 0x336699),
            SetupPrefs.SIDE_KEY to mapOf("hold" to "PICKER"),
            SetupPrefs.LAUNCHER to mapOf(SettingKeys.PRIVATE_WHILE_RECORDING to true),
            SetupPrefs.BACKGROUND to mapOf("art_tweaks_moon-hills" to "h=20"),
        )
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        encodeSetup(state, prefs, BackgroundChoice.PHOTO, jpeg, listOf(SetupSource("https://example.github.io/pkgs/", "Example"))).toString()
    }

    /** Every object and array in [root], so a mutation can land anywhere in the tree, not only at the top. */
    private fun containers(root: Any, into: MutableList<Any> = mutableListOf()): List<Any> {
        into += root
        when (root) {
            is JSONObject -> root.keys().forEach { key -> root.opt(key)?.takeIf { it is JSONObject || it is JSONArray }?.let { containers(it, into) } }
            is JSONArray -> for (i in 0 until root.length()) root.opt(i)?.takeIf { it is JSONObject || it is JSONArray }?.let { containers(it, into) }
        }
        return into
    }

    private fun mutateSetup(random: Random): String {
        val json = JSONObject(setupSeed)
        repeat(random.nextInt(1, 6)) {
            when (val target = containers(json).random(random)) {
                is JSONObject -> {
                    val keys = target.keys().asSequence().toList()
                    when (random.nextInt(5)) {
                        0 -> if (keys.isNotEmpty()) target.put(keys.random(random), junk.random(random))
                        1 -> if (keys.isNotEmpty()) target.remove(keys.random(random))
                        2 -> target.put(listOf("extra", "hiddenApps", "activeFocus", "simple", "supporter_code", "lat", "t", "v").random(random), junk.random(random))
                        3 -> if (keys.isNotEmpty()) target.put(keys.random(random), target.opt(keys.random(random)))
                        // The schema or version moved, as a file from an older or newer Folio would have it.
                        else -> target.put(if (target.has("schema")) "schema" else "version", random.nextInt(-2, STATE_SCHEMA + 3))
                    }
                }
                is JSONArray -> when (random.nextInt(3)) {
                    0 -> target.put(junk.random(random))
                    1 -> if (target.length() > 0) target.remove(random.nextInt(target.length()))
                    else -> repeat(random.nextInt(1, 80)) { target.put(JSONObject().put("url", "https://example.com/$it")) }
                }
            }
        }
        return json.toString()
    }

    private fun checkSection(section: SetupSection, from: String) {
        val state = section.state
        SETUP_NEVER_KEYS.forEach { assertTrue("$it must never come in: $from", !state.has(it)) }
        state.keys().forEach { assertTrue("$it is a setting or slot look: $from", it == "schema" || it in SETUP_STATE_KEYS || it in SETUP_SLOT_KEYS) }
        section.prefs.forEach { (store, values) -> values.forEach { (key, value) ->
            val type = SetupPrefs.typeOf(store, key)
            assertTrue("$store/$key is allowlisted with its own type: $from", when (type) {
                "b" -> value is Boolean; "i" -> value is Int; "f" -> value is Float && value.isFinite(); "s" -> value is String && value.length <= 2_000
                else -> false
            })
        } }
        section.wallpaper?.let { assertTrue("a wallpaper Folio knows: $from", it == "none" || it == "photo" || (it.startsWith("art:") && it.length in 5..200)) }
        section.photo?.let { assertTrue("a JPEG within the cap: $from", it.size in 4..MAX_LAYOUT_BACKUP_BYTES && it[0] == 0xFF.toByte() && it[1] == 0xD8.toByte()) }
        assertTrue("at most 50 sources: $from", section.sources.size <= 50)
        section.sources.forEach { assertTrue("https only: $from", it.url.startsWith("https://") && it.url.none(Char::isWhitespace)) }
        // A section that passed its checks goes onto a Home without trouble, and leaves this phone's private lists alone.
        val base = home.copy(hiddenApps = setOf(apps[5].id), badgesSeen = mapOf("x" to 1), activeFocus = "work")
        val restored = withRestoredSettings(base, state, mapOf(5 to 9))
        assertTrue("private lists stay this phone's: $from", restored.hiddenApps == base.hiddenApps && restored.badgesSeen == base.badgesSeen &&
            restored.activeFocus == base.activeFocus && restored.homeSlots == base.homeSlots)
        assertTrue("stands StandBy can use: $from", restored.standByStands.size <= StandAngles.MAX && restored.standByStands.none(StandAngles::tooFlat))
        withRestoredSettingsKeepingSlots(base, state)
    }

    @Test fun `damaged setup sections are refused or come back inside what Folio allows`() {
        val random = Random(20261201)
        checkSection(decodeSetup(JSONObject(setupSeed)), "the seed")
        timed("3,000 setup sections", 60.0) {
            repeat(3_000) {
                val input = mutateSetup(random)
                expectRefusalOrResult(input) { decodeSetup(JSONObject(input)) }?.let { checkSection(it, input.take(200)) }
            }
        }
    }

    @Test fun `hostile setup sections are refused without trouble`() {
        val deep = JSONObject().apply { var inner = this; repeat(500) { val next = JSONObject(); inner.put("a", next); inner = next } }
        val hostile = listOf(
            JSONObject(), JSONObject().put("version", "1"), JSONObject().put("version", "NaN"), JSONObject().put("version", 1.5),
            JSONObject().put("version", 99).put("state", JSONObject()),
            JSONObject().put("version", 1).put("state", JSONObject().put("schema", -5)),
            JSONObject().put("version", 1).put("state", JSONObject().put("schema", STATE_SCHEMA).put("widgetStacks", deep)),
            JSONObject().put("version", 1).put("state", JSONObject().put("schema", STATE_SCHEMA)).put("photo", "!!not base64!!"),
            JSONObject().put("version", 1).put("state", JSONObject().put("schema", STATE_SCHEMA))
                .put("sources", JSONArray().apply { repeat(10_000) { put(JSONObject().put("url", "https://e.com/$it")) } }),
            JSONObject().put("version", 1).put("state", JSONObject().put("schema", STATE_SCHEMA))
                .put("prefs", JSONObject().put(SetupPrefs.FOLIO, JSONObject().put("island_extra_x", JSONObject().put("t", "f").put("v", "NaN")))),
            JSONObject().put("version", 1).put("state", JSONObject().put("schema", STATE_SCHEMA).put("iconStacks",
                JSONObject().apply { repeat(5_000) { put("k$it", JSONArray().put("v$it")) } })),
        )
        timed("hostile setup sections", 30.0) {
            hostile.forEach { section ->
                val text = section.toString()
                expectRefusalOrResult(text) { decodeSetup(JSONObject(text)) }?.let { checkSection(it, text.take(200)) }
            }
        }
    }

    // Nova Launcher ------------------------------------------------------------------------------------------------------

    private val intents = listOf(
        null, "", "garbage", "#Intent;end", "#Intent;component=;end", "#Intent;component=/;end", "#Intent;package=;end",
        "#Intent;action=android.intent.action.CALL;end", "#Intent;component=com.example.mail/.Main;end",
        "#Intent;component=com.example.notes/com.example.notes.Main;end", "#Intent;package=com.example.chat;end",
        "#Intent;component=com.example.gone/.Main;end", "#Intent;component=com.example.mail/.Main%24X;end", "intent:#Intent;S.x=%ZZ;end",
        "#Intent;component=${"a".repeat(1_000)}/.Main;end", "#Intent;launchFlags=0xZZ;end", "android-app://com.example.maps",
    )

    private fun randomRow(random: Random, ids: List<Long>): NovaItem {
        fun small() = if (random.nextInt(8) == 0) listOf(Int.MIN_VALUE, -1, Int.MAX_VALUE, 1_000).random(random) else random.nextInt(0, 8)
        val container = when (random.nextInt(6)) { 0, 1, 2 -> -100L; 3 -> -101L; 4 -> ids.randomOrNull(random) ?: -100L; else -> listOf(-200L, 0L, Long.MIN_VALUE).random(random) }
        return NovaItem(id = ids.random(random), title = listOf(null, "", "Folder", "🙂".repeat(300)).random(random), intent = intents.random(random),
            container = container, screen = if (random.nextInt(10) == 0) listOf(Int.MIN_VALUE, -1, 99, 1_000_000).random(random) else random.nextInt(0, 4),
            cellX = small(), cellY = small(), spanX = small(), spanY = small(), itemType = random.nextInt(-1, 7),
            widgetProvider = listOf(null, "", "x", "com.example.weather/.Provider", "/", "com.example.w/").random(random),
            rank = small(), profileId = listOf(null, 0L, 10L, -1L, Long.MAX_VALUE).random(random))
    }

    private fun checkLayout(rows: List<NovaItem>, homeRows: Int) {
        val current = home.copy(homeRows = homeRows)
        val standIn = { component: ComponentName, label: String -> AppEntry(component.flattenToString(), label, icon) }
        val from = rows.take(6).toString()
        val (state, leftOut) = try { novaLayout(rows, current, "Folder", "Personal", standIn) }
            catch (error: Throwable) { throw AssertionError("novaLayout must take any rows: $from", error) }
        assertTrue("left out is a count: $from", leftOut in 0..rows.size)
        assertTrue("at most 100 pages: $from", state.homeSlots.size <= 100 * HOME_CELLS)
        assertTrue("a dock Folio can hold: $from", state.dock.size <= MAX_DOCK_SLOTS)
        assertTrue("at most 500 widgets: $from", state.widgetPlacements.size <= 500)
        state.widgetPlacements.forEach { w ->
            assertTrue("a widget on the grid: $w from $from", w.spanX >= 1 && w.spanY >= 1 && w.column >= 0 && w.row >= 0 &&
                w.column + w.spanX <= GRID_COLUMNS && w.row + w.spanY <= GRID_ROWS)
        }
        // What the import makes is a backup the review always accepts, as any file Folio wrote itself.
        val raw = encodeLayoutBackup(state, emptyList(), "this-phone")
        try { decodeLayoutBackup(raw, current.apps, emptyList(), "this-phone") }
        catch (error: Exception) { throw AssertionError("the review refused a Nova import: $from", error) }
    }

    @Test fun `any nova rows make a layout on the grid that the review accepts`() {
        val random = Random(20261202)
        timed("2,000 Nova layouts", 90.0) {
            repeat(2_000) {
                val ids = List(random.nextInt(1, 12)) { random.nextLong(1, 40) }
                checkLayout(List(random.nextInt(0, 40)) { randomRow(random, ids) }, homeRows = random.nextInt(3, 9))
            }
            // As many rows as a backup may hold, all on Home, in the dock or in one folder.
            val ids = (1L..5_000L).toList()
            checkLayout(ids.map { NovaItem(it, "a$it", "#Intent;component=com.example.a$it/.Main;end", -100, (it / 20).toInt(), (it % 5).toInt(), (it / 5 % 4).toInt(), 1, 1, NovaItemType.APP) }, 6)
            checkLayout(ids.map { NovaItem(it, "a$it", "#Intent;component=com.example.a$it/.Main;end", -101, 0, it.toInt(), 0, 1, 1, NovaItemType.APP) }, 6)
            checkLayout(listOf(NovaItem(1, "Big", null, -100, 0, 0, 0, 1, 1, NovaItemType.FOLDER)) +
                ids.drop(1).map { NovaItem(it, "a$it", "#Intent;component=com.example.a$it/.Main;end", 1, 0, 0, 0, 1, 1, NovaItemType.APP, rank = it.toInt()) }, 6)
            checkLayout(ids.take(600).map { NovaItem(it, "W", null, -100, (it / 4).toInt(), 0, 0, 4, 4, NovaItemType.WIDGET, widgetProvider = "com.example.w/.P$it") }, 6)
        }
    }

    private val columns = "_id INTEGER PRIMARY KEY, title TEXT, intent TEXT, container INTEGER, screen INTEGER, cellX INTEGER, cellY INTEGER, " +
        "spanX INTEGER, spanY INTEGER, itemType INTEGER, appWidgetProvider TEXT, rank INTEGER, profileId INTEGER"

    private fun database(name: String, build: (SQLiteDatabase) -> Unit): ByteArray {
        val file = File(context.cacheDir, "$name.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use(build)
        return file.readBytes().also { file.delete() }
    }

    private fun zip(name: String, entries: List<Pair<String, ByteArray>>): File = File(context.cacheDir, "$name.novabackup").apply {
        ZipOutputStream(outputStream()).use { out -> entries.forEach { (entry, bytes) -> out.putNextEntry(ZipEntry(entry)); out.write(bytes); out.closeEntry() } }
    }

    private val goodDatabase by lazy {
        database("fuzz-seed") { sql ->
            sql.execSQL("CREATE TABLE favorites ($columns)")
            sql.execSQL("CREATE TABLE workspaceScreens (_id INTEGER PRIMARY KEY, screenRank INTEGER)")
            sql.execSQL("INSERT INTO workspaceScreens VALUES (1, 0), (3, 1)")
            val random = Random(7)
            repeat(40) { i ->
                val row = randomRow(random, (1L..12L).toList())
                sql.insert("favorites", null, ContentValues().apply {
                    put("_id", i + 1); put("title", row.title); put("intent", row.intent); put("container", row.container); put("screen", row.screen)
                    put("cellX", row.cellX); put("cellY", row.cellY); put("spanX", row.spanX); put("spanY", row.spanY); put("itemType", row.itemType)
                    put("appWidgetProvider", row.widgetProvider); put("rank", row.rank); row.profileId?.let { put("profileId", it) }
                })
            }
        }
    }

    private fun readChecked(file: File, label: String) {
        val read = expectRefusalOrResult(label) { NovaBackupReader.read(context, Uri.fromFile(file)) }
        read?.let { rows ->
            assertTrue("at most 5,000 rows: $label", rows.size <= 5_000)
            rows.forEach { assertTrue("text is cut to 2,000: $label", (it.title?.length ?: 0) <= 2_000 && (it.intent?.length ?: 0) <= 2_000) }
            checkLayout(rows, 6)
        }
        assertTrue("the copied database is gone: $label", context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("nova-import-") })
        file.delete()
    }

    @Test fun `damaged nova files are refused or read within their limits`() {
        val random = Random(20261203)
        readChecked(zip("seed", listOf("nova.db" to goodDatabase)), "the seed")
        timed("damaged Nova files", 120.0) {
            repeat(150) { n ->
                // A damaged database inside a sound zip: bytes changed, or the file cut short.
                val bytes = goodDatabase.copyOf()
                when (random.nextInt(3)) {
                    0 -> repeat(random.nextInt(1, 40)) { bytes[random.nextInt(bytes.size)] = random.nextInt(256).toByte() }
                    1 -> repeat(random.nextInt(1, 8)) { val at = random.nextInt(bytes.size); for (i in at until minOf(bytes.size, at + 64)) bytes[i] = 0 }
                    else -> Unit
                }
                val db = if (random.nextInt(4) == 0) bytes.copyOf(random.nextInt(bytes.size)) else bytes
                readChecked(zip("db$n", listOf("nova.db" to db)), "database $n")
            }
            repeat(150) { n ->
                // A damaged zip: bytes changed or cut short.
                val file = zip("zip$n", listOf("nova.xml" to "<map/>".toByteArray(), "nova.db" to goodDatabase))
                val bytes = file.readBytes()
                repeat(random.nextInt(1, 20)) { bytes[random.nextInt(bytes.size)] = random.nextInt(256).toByte() }
                file.writeBytes(if (random.nextBoolean()) bytes else bytes.copyOf(random.nextInt(bytes.size)))
                readChecked(file, "zip $n")
            }
        }
    }

    @Test fun `hostile nova databases are refused without trouble`() {
        val hostile = mapOf(
            "no favorites" to database("h1") { it.execSQL("CREATE TABLE other (_id INTEGER)") },
            "columns missing" to database("h2") { it.execSQL("CREATE TABLE favorites (title TEXT)") },
            "text where numbers go" to database("h3") { sql ->
                sql.execSQL("CREATE TABLE favorites ($columns)")
                sql.execSQL("INSERT INTO favorites (_id, container, screen, cellX, spanX, itemType, profileId) VALUES (1, 'home', 'x', 'y', 'z', 'app', 'me')")
                sql.execSQL("INSERT INTO favorites (_id, container, screen, itemType, intent, title) VALUES (2, -100, 9223372036854775807, 0, x'00ff', x'00')")
            },
            "too many rows" to database("h4") { sql ->
                sql.execSQL("CREATE TABLE favorites ($columns)")
                sql.beginTransaction()
                try { repeat(5_001) { sql.execSQL("INSERT INTO favorites (container, itemType) VALUES (-100, 0)") }; sql.setTransactionSuccessful() }
                finally { sql.endTransaction() }
            },
            "huge text" to database("h5") { sql ->
                sql.execSQL("CREATE TABLE favorites ($columns)")
                sql.execSQL("INSERT INTO favorites (_id, title, intent, container, itemType) VALUES (1, ?, ?, -100, 0)", arrayOf("t".repeat(1_000_000), "#Intent;" + "x".repeat(1_000_000)))
            },
            "pages table of junk" to database("h6") { sql ->
                sql.execSQL("CREATE TABLE favorites ($columns)")
                sql.execSQL("INSERT INTO favorites (_id, intent, container, screen, itemType) VALUES (1, '#Intent;component=com.example.mail/.Main;end', -100, 5, 0)")
                sql.execSQL("CREATE TABLE workspaceScreens (_id TEXT, screenRank TEXT)")
                sql.execSQL("INSERT INTO workspaceScreens VALUES ('a', 'b'), (5, 2147483648), (NULL, NULL)")
            },
            "pages as a view" to database("h7") { sql ->
                sql.execSQL("CREATE TABLE favorites ($columns)")
                sql.execSQL("CREATE VIEW workspaceScreens AS SELECT 1 AS _id, 0 AS screenRank")
            },
            "a trigger" to database("h8") { sql ->
                sql.execSQL("CREATE TABLE favorites ($columns)")
                sql.execSQL("CREATE TRIGGER t AFTER INSERT ON favorites BEGIN DELETE FROM favorites; END")
            },
        )
        timed("hostile Nova databases", 60.0) {
            hostile.forEach { (label, db) -> readChecked(zip(label.replace(' ', '-'), listOf("nova.db" to db)), label) }
            readChecked(zip("empty-db", listOf("nova.db" to ByteArray(0))), "an empty nova.db")
            readChecked(zip("not-sqlite", listOf("nova.db" to "SQLite format 3\u0000 but no".toByteArray())), "not SQLite")
            readChecked(zip("path", listOf("../../../nova.db" to goodDatabase)), "a path out of the archive")
            readChecked(zip("many", List(300) { "x$it" to ByteArray(1) }), "too many entries")
            readChecked(File(context.cacheDir, "nothing.novabackup").apply { writeBytes(ByteArray(0)) }, "an empty file")
        }
    }
}
