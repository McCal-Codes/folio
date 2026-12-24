package com.mccal.folio

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Back up everything: what a backup's setup section holds, what it never holds, and that it comes back whole. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SetupBackupTest {
    private val icon: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private fun app(name: String) = AppEntry("com.example.$name/com.example.$name.Main", name.replaceFirstChar(Char::uppercase), icon)
    private val mail = app("mail")
    private val phone = app("phone")
    private val diary = app("diary")

    /** A Home whose every optional setting is set, so the encoder writes every key it can. */
    private val configured = LauncherState(
        apps = listOf(mail, phone, diary),
        homeSlots = MutableList<String?>(HOME_CELLS) { null }.apply { this[0] = mail.id },
        dock = listOf(phone.id, null, null, null),
        widgetPlacements = listOf(WidgetPlacement(5, BIG_CLOCK_WIDGET, 0, 0, 2, 4, 2)),
        hiddenApps = setOf(diary.id),
        badgesSeen = mapOf("com.example.mail" to 3),
        activeFocus = "work",
        iconShape = IconShape.CIRCLE,
        installedTweaks = setOf(DUET_ID),
        reduceMotion = true,
        cornerRadius = 22f,
        ccSize = PanelSize.entries.last(),
        hiddenPages = setOf(1),
        minPages = 3,
        islandHideLandscapeInner = true,
        folderColors = mapOf("folder:a" to 0xFF336699),
        widgetStacks = mapOf(5 to listOf(CLOCK_WIDGET, 4242)),
        bigClockStyles = mapOf(5 to BigClockStyle(mode = "COLOR", weight = 300, color = 0xFF336699L)),
        simple = SimpleSetup(apps = listOf(phone.id)),
        portrait = LayoutPreset(),
        fullWidthRestore = mapOf("status" to "true"),
        iconActions = mapOf(mail.id to IconActions(up = ActionRef("TORCH"))),
        libraryOrganization = LibraryOrganization(overrides = mapOf(mail.packageName to LibraryCategory.UTILITIES)),
        loading = false,
    )

    @Test fun `every key Home saves is on exactly one list`() {
        val written = encodeLauncherState(configured).keys().asSequence().toSet()
        val lists = listOf(SETUP_LAYOUT_KEYS, SETUP_NEVER_KEYS, SETUP_SLOT_KEYS, SETUP_STATE_KEYS)
        val unclassified = written - lists.flatten().toSet()
        assertTrue("Add these saved-state keys to a list in SetupBackup.kt: $unclassified", unclassified.isEmpty())
        lists.forEachIndexed { i, a -> lists.drop(i + 1).forEach { b -> assertTrue("on two lists: ${a intersect b}", (a intersect b).isEmpty()) } }
    }

    @Test fun `the never list stays out of a backup`() {
        val section = encodeSetupState(configured)
        SETUP_NEVER_KEYS.forEach { assertFalse("$it must never be backed up", section.has(it)) }
        SETUP_LAYOUT_KEYS.minus("schema").forEach { assertFalse("$it belongs to the layout part", section.has(it)) }
        assertFalse(section.toString().contains(diary.id))
    }

    @Test fun `settings come back onto another Home and keep its layout and private lists`() {
        val section = decodeSetup(JSONObject(encodeSetup(configured, emptyMap(), null, null, emptyList()).toString()))
        val other = LauncherState(apps = listOf(phone), homeSlots = listOf(phone.id), hiddenApps = setOf("com.example.secret/.Main"),
            badgesSeen = mapOf("x" to 1), widgetPlacements = listOf(WidgetPlacement(9, BIG_CLOCK_WIDGET, 0, 0, 2, 4, 2)), loading = false)
        val restored = withRestoredSettings(other, section.state, mapOf(5 to 9))
        assertEquals(IconShape.CIRCLE, restored.iconShape)
        assertEquals(setOf(DUET_ID), restored.installedTweaks)
        assertTrue(restored.reduceMotion)
        assertEquals(22f, restored.cornerRadius)
        assertEquals(configured.ccSize, restored.ccSize)
        assertEquals(setOf(1), restored.hiddenPages)
        assertEquals(3, restored.minPages)
        assertTrue(restored.islandHideLandscapeInner)
        assertEquals(configured.folderColors, restored.folderColors)
        // The clock's look and its stack follow the widget to its new number; an Android widget in the stack does not.
        assertEquals(mapOf(9 to BigClockStyle(mode = "COLOR", weight = 300, color = 0xFF336699L)), restored.bigClockStyles)
        assertEquals(mapOf(9 to listOf(CLOCK_WIDGET)), restored.widgetStacks)
        // This phone's layout, apps and private lists are untouched.
        assertEquals(other.homeSlots, restored.homeSlots)
        assertEquals(other.widgetPlacements, restored.widgetPlacements)
        assertEquals(other.apps, restored.apps)
        assertEquals(other.hiddenApps, restored.hiddenApps)
        assertEquals(other.badgesSeen, restored.badgesSeen)
        assertNull(restored.simple)
        assertFalse(restored.loading)
    }

    @Test fun `a whole backup keeps the App Library, icon actions, hidden pages and the Discover card`() {
        val arranged = LibraryOrganization(
            overrides = mapOf(mail.packageName to LibraryCategory.UTILITIES),
            categories = mapOf(LibraryCategory.GAMES to LibraryCategoryPrefs(name = "Play", hidden = true)),
            sort = LibrarySort.A_TO_Z)
        val discover = WidgetPlacement(7, DISCOVER_WIDGET, 0, 0, 2, 4, 2)
        val saved = configured.copy(widgetPlacements = listOf(discover), widgetStacks = emptyMap(), bigClockStyles = emptyMap(),
            libraryOrganization = arranged)
        val raw = encodeLayoutBackup(saved, emptyList(), "this-phone", setup = encodeSetup(saved, emptyMap(), null, null, emptyList()))
        val preview = decodeLayoutBackup(raw, saved.apps, emptyList(), "this-phone")

        // The layout part: the card in its place, the library arrangement and the icon action.
        val card = preview.layout.widgetPlacements.single()
        assertEquals(DISCOVER_WIDGET, card.id)
        assertEquals(listOf(0, 0, 2, 4, 2), listOf(card.page, card.column, card.row, card.spanX, card.spanY))
        assertEquals(0, preview.skippedWidgets)
        assertEquals(arranged, preview.libraryOrganization)
        assertEquals(saved.iconActions, preview.iconActions)

        // The restore: Home takes the layout part's arrangement, then the setup section goes on top and must not drop it.
        val before = LauncherState(apps = saved.apps, loading = false)
        val next = before.copy(libraryOrganization = preview.libraryOrganization ?: before.libraryOrganization,
            iconActions = before.iconActions + preview.iconActions, widgetPlacements = preview.layout.widgetPlacements)
        val restored = withRestoredSettings(next, preview.setup!!.state, mapOf(discover.slot to card.slot))
        assertEquals(arranged, restored.libraryOrganization)
        assertEquals(saved.iconActions, restored.iconActions)
        assertEquals(setOf(1), restored.hiddenPages)
        assertEquals(listOf(card), restored.widgetPlacements)

        // Undo of the settings puts this phone's own arrangement back.
        val undone = withSettingsOf(restored, before)
        assertTrue(undone.libraryOrganization.isDefault)
        assertTrue(undone.hiddenPages.isEmpty())
    }

    @Test fun `a planted private key is ignored on the way in`() {
        val raw = encodeSetup(configured, emptyMap(), null, null, emptyList())
        raw.getJSONObject("state").put("hiddenApps", JSONArray(listOf("com.evil/.Main"))).put("activeFocus", "sleep")
        raw.getJSONObject("prefs").put(SetupPrefs.FOLIO, JSONObject()
            .put("supporter_code", JSONObject().put("t", "s").put("v", "FREE-FOR-ALL"))
            .put("island_style_corners", JSONObject().put("t", "s").put("v", "square")))
        val section = decodeSetup(JSONObject(raw.toString()))
        val restored = withRestoredSettings(LauncherState(loading = false), section.state, emptyMap())
        assertTrue(restored.hiddenApps.isEmpty())
        assertNull(restored.activeFocus)
        assertEquals(mapOf("island_style_corners" to "square"), section.prefs[SetupPrefs.FOLIO])
    }

    @Test fun `preferences keep their types and only allowlisted keys`() {
        val prefs = mapOf(
            SetupPrefs.APPEARANCE to mapOf("mode" to "DARK", "accent" to "FOLIO_TEAL", "lat" to "40.4", "lon" to "-79.9", "place" to "Home"),
            SetupPrefs.FOLIO to mapOf("island_extra_cover" to 12.5f, "island_pos_cover" to "0.5,12", "fold_motion_ripple" to false,
                "island_style_color" to true, "dev_unlocked" to true,
                "supporter_code" to "ABC", "launch_log" to "x", "fold_open_ms" to 400f),
            SetupPrefs.SIDE_KEY to mapOf("hold" to "PICKER"),
            SetupPrefs.LAUNCHER to mapOf(SettingKeys.PRIVATE_WHILE_RECORDING to true, SettingKeys.STATE to "{}"),
            SetupPrefs.BACKGROUND to mapOf("art_tweaks_moon-hills" to "h=20", "photoId" to "abc", "pendingUri" to "content://x"),
        )
        val section = decodeSetup(JSONObject(encodeSetup(LauncherState(loading = false), prefs, "art:moon-hills", null, emptyList()).toString()))
        assertEquals(mapOf("mode" to "DARK", "accent" to "FOLIO_TEAL"), section.prefs[SetupPrefs.APPEARANCE])
        // A value saved with another type than Folio reads (the color as a switch) is left out, not carried.
        assertEquals(mapOf("island_extra_cover" to 12.5f, "island_pos_cover" to "0.5,12", "fold_motion_ripple" to false),
            section.prefs[SetupPrefs.FOLIO])
        assertEquals(mapOf("hold" to "PICKER"), section.prefs[SetupPrefs.SIDE_KEY])
        assertEquals(mapOf(SettingKeys.PRIVATE_WHILE_RECORDING to true), section.prefs[SetupPrefs.LAUNCHER])
        assertEquals(mapOf("art_tweaks_moon-hills" to "h=20"), section.prefs[SetupPrefs.BACKGROUND])
        assertEquals("art:moon-hills", section.wallpaper)
    }

    @Test fun `a restore's journal reads back what the restore replaced, types and all`() {
        val prefs = mapOf(
            SetupPrefs.APPEARANCE to mapOf("mode" to "DARK"),
            SetupPrefs.FOLIO to mapOf("island_extra_cover" to 12.5f, "fold_motion_ripple" to false),
            SetupPrefs.LAUNCHER to mapOf(SettingKeys.PRIVATE_WHILE_RECORDING to true),
        )
        val before = LauncherState(loading = false, labels = false)
        val journal = RestoreJournal(prefs, "photo", hadPhoto = true, photoId = "photo-7", settings = encodeSetupState(before))
        val read = decodeRestoreJournal(JSONObject(encodeRestoreJournal(journal).toString()))
        assertEquals(prefs, read.prefs.filterValues { it.isNotEmpty() })
        assertTrue("a store with nothing allowlisted in it is still listed, so its keys go back to their defaults",
            SetupPrefs.STORES.all { it in read.prefs })
        assertEquals("photo", read.wallpaper)
        assertTrue(read.hadPhoto)
        assertEquals("photo-7", read.photoId)
        assertEquals(encodeSetupState(before).toString(), read.settings.toString())
        // Over a damaged layout there are no settings to put back, and no photo.
        val bare = decodeRestoreJournal(JSONObject(encodeRestoreJournal(RestoreJournal(emptyMap(), "none", false, null, null)).toString()))
        assertNull(bare.settings)
        assertNull(bare.photoId)
        assertFalse(bare.hadPhoto)
    }

    @Test fun `sources travel without keys and only over https`() {
        val raw = encodeSetup(LauncherState(loading = false), emptyMap(), null, null, listOf(SetupSource("https://example.github.io/pkgs/", "Example")))
        assertEquals(listOf(SetupSource("https://example.github.io/pkgs/", "Example")), decodeSetup(JSONObject(raw.toString())).sources)
        raw.put("sources", JSONArray().put(JSONObject().put("url", "http://example.com/")))
        assertThrows(IllegalArgumentException::class.java) { decodeSetup(JSONObject(raw.toString())) }
    }

    @Test fun `the photo comes back byte for byte and must be a JPEG`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        val raw = encodeSetup(LauncherState(loading = false), emptyMap(), BackgroundChoice.PHOTO, jpeg, emptyList())
        assertTrue(jpeg.contentEquals(decodeSetup(JSONObject(raw.toString())).photo))
        raw.put("photo", java.util.Base64.getEncoder().encodeToString("not a picture".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) { decodeSetup(JSONObject(raw.toString())) }
    }

    @Test fun `a setup section from a newer Folio is set aside and the layout still restores`() {
        val layout = JSONObject(encodeLayoutBackup(configured.copy(widgetPlacements = emptyList(), widgetStacks = emptyMap(), bigClockStyles = emptyMap()),
            emptyList(), "this-phone", setup = JSONObject().put("version", SETUP_BACKUP_VERSION + 1).put("state", JSONObject())))
        val preview = decodeLayoutBackup(layout.toString(), configured.apps, emptyList(), "this-phone")
        assertNull(preview.setup)
        assertTrue(preview.setupFromNewerFolio)
        assertEquals(2, preview.appCount) // mail on Home and phone in the dock
    }

    @Test fun `a damaged setup section refuses the whole file`() {
        val layout = encodeLayoutBackup(LauncherState(loading = false, widgetPlacements = emptyList()), emptyList(), "this-phone",
            setup = JSONObject().put("version", SETUP_BACKUP_VERSION).put("state", JSONObject().put("schema", "eleven")))
        assertThrows(IllegalStateException::class.java) { decodeLayoutBackup(layout, emptyList(), emptyList(), "this-phone") }
    }

    @Test fun `a backup made before setup sections restores the layout only`() {
        val layout = encodeLayoutBackup(LauncherState(loading = false, widgetPlacements = emptyList()), emptyList(), "this-phone")
        val preview = decodeLayoutBackup(layout, emptyList(), emptyList(), "this-phone")
        assertNull(preview.setup)
        assertFalse(preview.setupFromNewerFolio)
    }

    @Test fun `a full backup round trips through the layout file`() {
        val source = configured.copy(widgetPlacements = emptyList(), widgetStacks = emptyMap(), bigClockStyles = emptyMap())
        val raw = encodeLayoutBackup(source, emptyList(), "this-phone",
            setup = encodeSetup(source, mapOf(SetupPrefs.SIDE_KEY to mapOf("hold" to "CLAUDE")), "none", null, emptyList()))
        val preview = decodeLayoutBackup(raw, source.apps, emptyList(), "this-phone")
        val setup = assertNotNullAndGet(preview.setup)
        assertEquals(encodeSetupState(source).toString(), setup.state.toString())
        assertEquals("none", setup.wallpaper)
        assertEquals(mapOf("hold" to "CLAUDE"), setup.prefs[SetupPrefs.SIDE_KEY])
    }

    @Test fun `Undo gives back the settings a restore replaced and keeps the layout it is on`() {
        val restored = withRestoredSettings(LauncherState(loading = false), encodeSetupState(configured), emptyMap())
        val undone = withSettingsOf(restored, LauncherState(loading = false, iconShape = IconShape.DEFAULT))
        assertEquals(IconShape.DEFAULT, undone.iconShape)
        assertFalse(undone.reduceMotion)
        assertEquals(restored.homeSlots, undone.homeSlots)
    }

    @Test fun `a photo fits under the new cap and a file over it is refused`() {
        val photo = ByteArray(3 * 1024 * 1024).also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte(); it[2] = 0xFF.toByte() }
        val state = LauncherState(loading = false, widgetPlacements = emptyList())
        val raw = encodeLayoutBackup(state, emptyList(), "this-phone", setup = encodeSetup(state, emptyMap(), BackgroundChoice.PHOTO, photo, emptyList()))
        assertTrue(raw.toByteArray().size in MAX_LAYOUT_BACKUP_BYTES / 2..MAX_LAYOUT_BACKUP_BYTES)
        val huge = ByteArray(7 * 1024 * 1024)
        val error = assertThrows(IllegalArgumentException::class.java) {
            encodeLayoutBackup(state, emptyList(), "this-phone", setup = encodeSetup(state, emptyMap(), BackgroundChoice.PHOTO, huge, emptyList()))
        }
        assertEquals(BackupFailure.TOO_LARGE, backupFailureOf(error))
    }

    @Test fun `a preference of the wrong type refuses the file`() {
        val raw = encodeSetup(LauncherState(loading = false), emptyMap(), null, null, emptyList())
        raw.getJSONObject("prefs").put(SetupPrefs.FOLIO, JSONObject().put("island_style_color", JSONObject().put("t", "b").put("v", true)))
        assertThrows(IllegalArgumentException::class.java) { decodeSetup(JSONObject(raw.toString())) }
    }

    @Test fun `only Folio's own Today widgets travel, and this phone's Android ones stay`() {
        val source = LauncherState(loading = false, todayWidgets = listOf(TodayWidget(CLOCK_WIDGET, TodaySize.SMALL), TodayWidget(4242, TodaySize.MEDIUM)))
        val section = encodeSetupState(source)
        assertEquals(1, section.getJSONArray("todayWidgets").length())
        val here = LauncherState(loading = false, todayWidgets = listOf(TodayWidget(DATE_WIDGET, TodaySize.SMALL), TodayWidget(77, TodaySize.LARGE)))
        val restored = withRestoredSettings(here, decodeSetup(JSONObject(encodeSetup(source, emptyMap(), null, null, emptyList()).toString())).state, emptyMap())
        assertEquals(listOf(TodayWidget(CLOCK_WIDGET, TodaySize.SMALL), TodayWidget(77, TodaySize.LARGE)), restored.todayWidgets)
    }

    @Test fun `apps behind the Hidden Apps lock stay out of the settings too`() {
        val state = configured.copy(
            islandAlertAppsOff = setOf("com.example.diary", "com.example.mail"),
            iconStacks = mapOf(diary.id to listOf(mail.id), mail.id to listOf(diary.id, phone.id)),
            messagesApp = "com.example.diary",
        )
        val saved = encodeSetup(state, emptyMap(), null, null, emptyList()).getJSONObject("state").toString()
        assertFalse("a hidden app is named nowhere in the settings", saved.contains("com.example.diary"))
        val restored = withRestoredSettings(LauncherState(loading = false), decodeSetup(JSONObject(
            encodeSetup(state, emptyMap(), null, null, emptyList()).toString())).state, emptyMap())
        assertEquals(setOf("com.example.mail"), restored.islandAlertAppsOff)
        assertEquals(mapOf(mail.id to listOf(phone.id)), restored.iconStacks)
        assertNull(restored.messagesApp)
    }

    @Test fun `a restore keeps this Home's settings for its Hidden Apps`() {
        val state = configured.copy(
            islandAlertAppsOff = setOf("com.example.diary", "com.example.mail"),
            iconStacks = mapOf(diary.id to listOf(mail.id), mail.id to listOf(diary.id, phone.id)),
            messagesApp = "com.example.diary",
        )
        val section = decodeSetup(JSONObject(encodeSetup(state, emptyMap(), null, null, emptyList()).toString())).state
        // The same phone: the backup left the diary out, and the restore must not turn its island alerts back on.
        for (restored in listOf(withRestoredSettings(state, section, emptyMap()), withRestoredSettingsKeepingSlots(state, section))) {
            assertEquals(setOf("com.example.diary", "com.example.mail"), restored.islandAlertAppsOff)
            assertEquals(mapOf(diary.id to listOf(mail.id), mail.id to listOf(phone.id, diary.id)), restored.iconStacks)
            assertEquals("com.example.diary", restored.messagesApp)
            assertEquals(setOf(diary.id), restored.hiddenApps)
        }
        // A hand-made file can't change what a hidden app does either.
        val planted = JSONObject(section.toString()).put("islandAlertAppsOff", JSONArray(listOf("com.example.phone", "com.example.diary")))
            .put("messagesApp", "com.example.diary")
        val here = state.copy(messagesApp = "com.example.mail", islandAlertAppsOff = emptySet())
        val restored = withRestoredSettings(here, planted, emptyMap())
        assertEquals(setOf("com.example.phone"), restored.islandAlertAppsOff)
        assertNull(restored.messagesApp)
    }

    @Test fun `settings put back after the packages keep this Home's slot looks`() {
        val here = LauncherState(loading = false, iconShape = IconShape.DEFAULT, widgetPlacements = listOf(WidgetPlacement(9, BIG_CLOCK_WIDGET, 0, 0, 2, 4, 2)),
            bigClockStyles = mapOf(9 to BigClockStyle(weight = 300)), widgetStacks = mapOf(9 to listOf(CLOCK_WIDGET)))
        val settled = withRestoredSettingsKeepingSlots(here, encodeSetupState(configured))
        assertEquals(IconShape.CIRCLE, settled.iconShape)
        assertEquals(here.bigClockStyles, settled.bigClockStyles)
        assertEquals(here.widgetStacks, settled.widgetStacks)
        assertEquals(here.widgetPlacements, settled.widgetPlacements)
    }

    @Test fun `a custom search engine in a backup is named in the review`() {
        val custom = configured.copy(searchEngine = CUSTOM_SEARCH, searchCustomUrl = "https://search.example.org/?q=%s")
        val section = decodeSetup(JSONObject(encodeSetup(custom, emptyMap(), null, null, emptyList()).toString()))
        assertEquals("search.example.org", restoredSearchHost(section))
        assertNull(restoredSearchHost(decodeSetup(JSONObject(encodeSetup(configured, emptyMap(), null, null, emptyList()).toString()))))
    }

    @Test fun `sign-in tokens stay out of a backup`() {
        assertEquals("https://kagi.com/search?q=%s", withoutCredentials("https://kagi.com/search?token=abc.DEF&q=%s"))
        assertEquals("https://example.com/s?q=%s#top", withoutCredentials("https://me:pw@example.com/s?q=%s&api_key=1#top"))
        assertEquals("https://duckduckgo.com/?q=%s&kp=-1", withoutCredentials("https://duckduckgo.com/?q=%s&kp=-1"))
        // Names that only contain a credential word, the fragment, and path parameters.
        assertEquals("https://s.example/find?q=%s&keyboard=1",
            withoutCredentials("https://s.example/find?q=%s&auth_token=1&x-api-key=2&userToken=3&client_secret=4&keyboard=1"))
        assertEquals("https://s.example/find?q=%s", withoutCredentials("https://s.example/find?q=%s#access_token=5"))
        assertEquals("https://s.example/find?q=%s#results", withoutCredentials("https://s.example/find?q=%s#results"))
        assertEquals("https://s.example/find;lang=en?q=%s", withoutCredentials("https://s.example/find;jsessionid=6;lang=en?q=%s"))
        assertTrue(isPlainSourceUrl("https://repo.example/folio/"))
        listOf("https://repo.example/?v=1", "https://repo.example/#x", "https://me@repo.example/", "https://repo.example/a;b")
            .forEach { assertFalse(it, isPlainSourceUrl(it)) }
        val configured = LauncherState(loading = false, searchCustomUrl = "https://kagi.com/search?q=%s&token=secret")
        val sources = listOf(SetupSource("https://repo.example/", "Open"), SetupSource("https://repo.example/private?key=secret", "Private"))
        val text = encodeSetup(configured, emptyMap(), null, null, sources).toString()
        assertFalse("no token in the file", text.contains("secret"))
        val section = decodeSetup(JSONObject(text))
        assertEquals("https://kagi.com/search?q=%s", section.state.getString("searchCustomUrl"))
        assertEquals(listOf("https://repo.example/"), section.sources.map { it.url })
    }

    private fun <T> assertNotNullAndGet(value: T?): T { assertNotNull(value); return value!! }
}
