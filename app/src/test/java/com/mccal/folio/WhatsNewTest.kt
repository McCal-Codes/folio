package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewTest {
    private val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }

    /**
     * The changelog the app bundles: CHANGELOG.md with changelog.d/'s waiting notes folded in by the bundleChangelog task
     * (ADR 0014). Gradle writes it before any test runs, so these tests read the same text What's New does.
     */
    private fun bundled(): String {
        val file = java.io.File(root, "app/build/generated/changelog/CHANGELOG.md")
        assertTrue("Run the tests through Gradle: it writes ${file.path} first", file.isFile)
        return file.readText()
    }

    @Test fun `every note waiting in changelog_d is in the bundled Unreleased section`() {
        val notes = java.io.File(root, "changelog.d").listFiles { f -> f.name.endsWith(".md") && f.name != "README.md" }.orEmpty()
        val newest = WhatsNew.parse(bundled()).first()
        val lines = newest.sections.flatMap { it.second }
        notes.flatMap { it.readLines() }.filter { it.startsWith("- ") }.forEach { line ->
            val text = line.removePrefix("- ").replace(Regex("""\s*<!--\s*beta\s+\d+\s*-->\s*$"""), "").trim()
            assertTrue("Not bundled: $text", text in lines)
        }
    }

    @Test fun `parses version sections and ignores other headings`() {
        val md = """
            # Changelog
            Intro text.
            ## [0.4.0] - 2026-09-14
            ### Added
            - Focus
            - Themes
            ### Fixed
            - A bug
            ## [0.3.0] - 2026-09-13
            - Loose item
            ## DuoLauncher history
            ### 0.15.0
            - Not Folio
        """.trimIndent()
        val notes = WhatsNew.parse(md)
        assertEquals(listOf("0.4.0", "0.3.0"), notes.map { it.version })
        assertEquals("2026-09-14", notes[0].date)
        assertEquals(listOf("Added" to listOf("Focus", "Themes"), "Fixed" to listOf("A bug")), notes[0].sections)
        assertEquals(listOf("" to listOf("Loose item")), notes[1].sections)
    }
    @Test fun `the bundled changelog's newest section matches the app version`() {
        val newest = WhatsNew.parse(bundled()).first()
        val gradle = java.io.File(root, "app/build.gradle.kts").readText()
        // A beta carries its release's notes, so the section to match is the version without the suffix.
        val version = Regex("""val folioVersion = "([^"]+)"""").find(gradle)!!.groupValues[1].substringBefore('-')
        // Notes for the next version are written under "Unreleased" before its bump (REL-7, REL-13), so until then
        // the app is still the newest dated release.
        val notes = WhatsNew.parse(bundled())
        val shipped = if (newest.date == "Unreleased" && newest.version != version) notes[1] else newest
        assertEquals(version, shipped.version)
    }

    @Test fun `a Folio Dev build's number is not part of its beta`() {
        assertEquals(1, WhatsNew.betaNumber("0.7.1-beta.1+1425"))
        assertEquals(null, WhatsNew.betaNumber("0.7.0+1425"))
    }

    @Test fun `a beta shows the notes for the release it belongs to`() {
        // 0.7.0-beta.1 and 0.7.0 share a versionCode on purpose, and the changelog has one section for both.
        assertEquals("0.7.0", "0.7.0-beta.1".substringBefore('-'))
        assertEquals("0.7.0", "0.7.0".substringBefore('-'))
    }

    @Test fun `bold titles split from their detail and plain lines keep their text`() {
        assertEquals(NoteItem("More rows", "Home adds rows."), WhatsNew.split("**More rows:** home adds rows."))
        assertEquals(NoteItem("Big Clock", "A clock."), WhatsNew.split("**Big Clock**: A clock."))
        assertEquals(NoteItem(null, "Folders can be moved again."), WhatsNew.split("Folders can be moved again."))
        // Markers survive: What's New draws them with MarketText rather than showing them as typed.
        assertEquals(NoteItem(null, "A folder holds **twelve** apps."), WhatsNew.split("A folder holds **twelve** apps."))
    }

    @Test fun `every new feature in the current release has a short bold title`() {
        val latest = WhatsNew.parse(bundled()).first()
        // A hotfix (x.y.z.n) may carry only fixes; a feature release must have something under Added. A release still being
        // written may start with a fix (0.7.1 did), so the rule holds once the section has its date.
        val section = latest.sections.firstOrNull { it.first == "Added" }
        if (section == null) {
            assertTrue("${latest.version} has no Added section", latest.version.count { it == '.' } == 3 || latest.date.equals("Unreleased", true))
            return
        }
        val added = section.second.map(WhatsNew::split)
        assertTrue(added.isNotEmpty())
        added.forEach { assertTrue("Needs a title: ${it.detail}", it.title != null && it.title!!.length <= 40) }
    }
    @Test fun `a release note's own emphasis and links survive into what Folio draws`() {
        // What's New hands the detail to MarketText, so an entry can stress a word or point at a page. The same
        // subset the Market's package pages use: bold, italic, https links, and nothing that escapes into markup.
        val note = WhatsNew.split("**Folders:** hold **twelve** apps now, see [the guide](https://github.com/McCal-Codes/folio/blob/main/docs/user-guide.md).")
        assertEquals("Folders", note.title)
        val drawn = MarketText.inline(note.detail)
        assertEquals("Hold twelve apps now, see the guide.", drawn.text)
        val bold = drawn.spanStyles.single { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.SemiBold }
        assertEquals("twelve", drawn.text.substring(bold.start, bold.end))
        val link = drawn.getLinkAnnotations(0, drawn.text.length).single()
        assertEquals("the guide", drawn.text.substring(link.start, link.end))
        assertEquals("https://github.com/McCal-Codes/folio/blob/main/docs/user-guide.md", (link.item as androidx.compose.ui.text.LinkAnnotation.Url).url)
    }

    @Test fun `a link that is not https is left as the author typed it`() {
        val drawn = MarketText.inline("see [here](http://example.com)")
        assertEquals("see [here](http://example.com)", drawn.text)
        assertEquals(0, drawn.getLinkAnnotations(0, drawn.text.length).size)
    }

    private val tagged = WhatsNew.parse("""
        ## [0.7.0] - Unreleased
        ### Added
        - **Old one:** from the start. <!-- beta 1 -->
        - **Middle:** came in beta 3. <!-- beta 3 -->
        - **Newest:** beta 5 only. <!-- beta 5 -->
        ### Fixed
        - A fix from beta 3 <!-- beta 3 -->
        - A fix from beta 5 <!--beta 5-->
        ## [0.6.0] - 2026-10-01
        ### Added
        - **Plain:** no tag at all.
    """.trimIndent())

    @Test fun `a hidden beta tag is taken off the line and remembered`() {
        val seven = tagged[0]
        assertEquals(listOf("**Old one:** from the start.", "**Middle:** came in beta 3.", "**Newest:** beta 5 only."), seven.sections[0].second)
        assertEquals(1, seven.betaOf["**Old one:** from the start."])
        assertEquals(5, seven.betaOf["A fix from beta 5"])
        assertEquals(listOf(1, 3, 5), seven.betas)
        assertTrue(tagged[1].betaOf.isEmpty())
        assertEquals(listOf("**Plain:** no tag at all."), tagged[1].sections[0].second)
    }

    @Test fun `forBeta keeps only that beta's lines and drops empty headings`() {
        val five = tagged[0].forBeta(5)
        assertEquals(listOf("Added" to listOf("**Newest:** beta 5 only."), "Fixed" to listOf("A fix from beta 5")), five.sections)
        assertEquals(listOf("Fixed" to listOf("A fix from beta 3")), tagged[0].forBeta(3).sections.filter { it.first == "Fixed" })
        assertTrue(tagged[0].forBeta(4).sections.isEmpty())
    }

    @Test fun `beta numbers come from the version name`() {
        assertEquals(5, WhatsNew.betaNumber("0.7.0-beta.5"))
        assertEquals(12, WhatsNew.betaNumber("0.7.0-beta.12"))
        assertEquals(null, WhatsNew.betaNumber("0.7.0"))
        assertEquals(null, WhatsNew.betaNumber("0.7.0-dev"))
        assertEquals(null, WhatsNew.betaNumber(""))
    }

    @Test fun `a beta's sheet shows only that beta and earlier betas move to history`() {
        val view = WhatsNew.sheetNotes(tagged, "0.7.0-beta.5")
        assertEquals("0.7.0-beta.5", view.release?.version)
        assertEquals(listOf("**Newest:** beta 5 only.", "A fix from beta 5"), view.release!!.sections.flatMap { it.second })
        // Newest earlier beta first, then the older releases; the whole 0.7.0 is not listed twice.
        assertEquals(listOf("0.7.0-beta.3", "0.7.0-beta.1", "0.6.0"), view.older.map { it.version })
        assertEquals(listOf("**Middle:** came in beta 3.", "A fix from beta 3"), view.older[0].sections.flatMap { it.second })
    }

    @Test fun `the release a dev build or an untagged release shows everything`() {
        val stable = WhatsNew.sheetNotes(tagged, "0.7.0")
        assertEquals("0.7.0", stable.release?.version)
        assertEquals(5, stable.release!!.sections.sumOf { it.second.size })
        assertEquals(listOf("0.6.0"), stable.older.map { it.version })
        assertEquals("0.7.0", WhatsNew.sheetNotes(tagged, "0.7.0-dev").release?.version)
        // A beta with no lines of its own still shows the release rather than an empty sheet.
        assertEquals("0.7.0", WhatsNew.sheetNotes(tagged, "0.7.0-beta.4").release?.version)
        assertEquals("0.6.0", WhatsNew.sheetNotes(tagged, "0.6.0").release?.version)
    }

    // Short notes in the app (REL-41 to REL-43): a line is its title and one short sentence, wherever the sheet shows it.

    @Test fun `a line shows its first sentence when that is ninety characters or fewer`() {
        val fits = "x".repeat(89) + "."
        assertEquals(fits, WhatsNew.short(NoteItem("Title", "$fits Then the detail, as long as the changelog likes.")))
        // One character more and the sheet shows the title alone, rather than cutting the sentence with an ellipsis.
        assertEquals(null, WhatsNew.short(NoteItem("Title", "x".repeat(90) + ". More.")))
        assertEquals(null, WhatsNew.short(NoteItem("Title", "")))
    }

    @Test fun `a link counts as its words and emphasis marks do not count`() {
        val linked = "See [the guide](https://github.com/McCal-Codes/folio/blob/main/docs/user-guide.md) for **every** step of `setup`."
        assertEquals("See the guide for every step of setup.", WhatsNew.plain(linked))
        // What comes back still has its markers: the sheet draws them with MarketText.
        assertEquals(linked, WhatsNew.short(NoteItem("Title", "$linked And more after it.")))
    }

    @Test fun `a line with no title keeps its first sentence however long`() {
        val long = "A folder " + "that goes on ".repeat(12) + "can be moved again."
        assertTrue(long.length > WhatsNew.SHORT_MAX)
        assertEquals(long, WhatsNew.short(NoteItem(null, "$long Another sentence.")))
    }

    @Test fun `the check and the app find the same first sentence and count it the same`() {
        val rows = java.io.File(root, "tools/first-sentence-examples.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split("\t") }
        assertTrue(rows.size >= 8)
        rows.forEach { (detail, first, read) ->
            assertEquals(first, WhatsNew.firstSentence(detail))
            assertEquals(read, WhatsNew.plain(first))
        }
        val tool = java.io.File(root, "tools/changelog.py").readText()
        assertEquals(WhatsNew.SHORT_MAX, Regex("""MAX_FIRST_SENTENCE = (\d+)""").find(tool)!!.groupValues[1].toInt())
        assertEquals(FEATURES_SHOWN, Regex("""MAX_LEADS = (\d+)""").find(tool)!!.groupValues[1].toInt())
    }

    private val withTesters = WhatsNew.parse("""
        ## [0.7.0] - Unreleased
        ### Added
        - **Backup:** keeps your setup. <!-- beta 8 -->
        ### Fixed
        - **A fix:** something works again. <!-- beta 8 -->
        ### For testers
        - **Build page:** lists the beta so far. <!-- beta 8 -->
        - **Only testers:** the one line of beta 9. <!-- beta 9 -->
        ## [0.6.0] - 2026-10-01
        ### Added
        - **Plain:** no tag at all.
    """.trimIndent())

    @Test fun `lines for testers are left out except on Folio Dev`() {
        val whole = withTesters[0]
        val user = WhatsNew.lists(WhatsNew.forReaders(whole, dev = false), dev = false)
        assertEquals(listOf("Backup"), user.features.map { it.title })
        assertEquals(listOf("A fix"), user.others.map { it.title })
        assertTrue(user.testers.isEmpty())
        // Version History reads the same sections, so the heading is gone there too.
        assertEquals(listOf("Added", "Fixed"), WhatsNew.forReaders(whole, dev = false).sections.map { it.first })
        val dev = WhatsNew.lists(WhatsNew.forReaders(whole, dev = true), dev = true)
        assertEquals(listOf("A fix"), dev.others.map { it.title })
        assertEquals(listOf("Build page", "Only testers"), dev.testers.map { it.title })
    }

    @Test fun `a beta with only testers' lines shows the release, not an empty sheet`() {
        val user = WhatsNew.sheetNotes(withTesters.map { WhatsNew.forReaders(it, dev = false) }, "0.7.0-beta.9")
        assertEquals("0.7.0", user.release?.version)
        assertEquals(listOf("Backup"), WhatsNew.lists(user.release, dev = false).features.map { it.title })
        // Beta 9 is gone for a reader, so it is not listed as a beta of its own anywhere.
        assertEquals(listOf(8), WhatsNew.forReaders(withTesters[0], dev = false).betas)
        val eight = WhatsNew.sheetNotes(withTesters.map { WhatsNew.forReaders(it, dev = false) }, "0.7.0-beta.8")
        assertEquals("0.7.0-beta.8", eight.release?.version)
        assertTrue(eight.older.all { it.sections.isNotEmpty() })
        val dev = WhatsNew.sheetNotes(withTesters.map { WhatsNew.forReaders(it, dev = true) }, "0.7.0-beta.9")
        assertEquals("0.7.0-beta.9", dev.release?.version)
        assertEquals(listOf("Only testers"), WhatsNew.lists(dev.release, dev = true).testers.map { it.title })
    }

    @Test fun `the full changelog opens at the build's own tag`() {
        assertEquals("https://github.com/McCal-Codes/folio/blob/v0.7.0-beta.8/CHANGELOG.md", WhatsNew.changelogUrl("0.7.0-beta.8", dev = false))
        assertEquals("https://github.com/McCal-Codes/folio/blob/v0.7.0/CHANGELOG.md", WhatsNew.changelogUrl("0.7.0", dev = false))
        assertEquals("https://github.com/McCal-Codes/folio/blob/v0.6.9.2/CHANGELOG.md", WhatsNew.changelogUrl("0.6.9.2", dev = false))
        // Folio Dev is built between tags, and a name that is not a tag has no page of its own: both read main.
        assertEquals("https://github.com/McCal-Codes/folio/blob/main/CHANGELOG.md", WhatsNew.changelogUrl("0.7.0-beta.8", dev = true))
        assertEquals("https://github.com/McCal-Codes/folio/blob/main/CHANGELOG.md", WhatsNew.changelogUrl("", dev = false))
        assertEquals("https://github.com/McCal-Codes/folio/blob/main/CHANGELOG.md", WhatsNew.changelogUrl("0.7.0-dev/../x", dev = false))
    }

    @Test fun `every line written since the rule has a short title and a short first sentence`() {
        // The 240 lines of 0.7.0 betas 1 to 7 were written before the rule and stay as they are; What's New shows their
        // title, and their first sentence where it already fits. Everything newer is held to it here, so a line added
        // straight to CHANGELOG.md is checked as a note in changelog.d/ is by `python tools/changelog.py check`.
        val newest = WhatsNew.parse(bundled()).first()
        val ruled = newest.sections.flatMap { it.second }.filter { newest.version != "0.7.0" || (newest.betaOf[it] ?: 0) >= 8 }
        ruled.map(WhatsNew::split).forEach { note ->
            assertTrue("Needs a bold title of 40 characters or fewer: ${note.detail.take(60)}", note.title != null && note.title!!.length <= 40)
            val first = WhatsNew.plain(WhatsNew.firstSentence(note.detail))
            assertTrue("'${note.title}': the first sentence is ${first.length} characters, keep it to ${WhatsNew.SHORT_MAX} or fewer", first.isNotBlank() && first.length <= WhatsNew.SHORT_MAX)
        }
    }

    @Test fun `every line still unreleased carries a beta tag no newer than the next beta`() {
        val newest = WhatsNew.parse(bundled()).first()
        if (!newest.date.equals("Unreleased", true)) return
        val gradle = java.io.File(root, "app/build.gradle.kts").readText()
        val version = Regex("""val folioVersion = "([^"]+)"""").find(gradle)!!.groupValues[1]
        // The beta being written: one past the last, or the first after a stable release such as 0.7.0, whose notes open the next
        // section. A stable version of this same section is the release being cut, and any beta it had is allowed.
        val next = WhatsNew.betaNumber(version)?.plus(1) ?: if (version == newest.version) Int.MAX_VALUE else 1
        val lines = newest.sections.flatMap { it.second }
        val untagged = lines.filter { it !in newest.betaOf }
        assertTrue("Add <!-- beta N --> to the end of: ${untagged.take(3)}", untagged.isEmpty())
        // A line may name the beta being written but not a beta that never existed.
        val tooNew = newest.betaOf.filterValues { it > next }
        assertTrue("Tagged for a beta further ahead than the next one: ${tooNew.keys.take(3)}", tooNew.isEmpty())
    }
}
