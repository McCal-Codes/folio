import importlib.util
import subprocess
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("changelog", Path(__file__).with_name("changelog.py"))
cl = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cl)

CHANGELOG = """# Changelog

Intro.

## [0.7.0] - Unreleased

### Added
- **Old feature:** was here first. <!-- beta 6 -->

### Fixed
- **Old fix:** a crash. <!-- beta 6 -->

## [0.6.9] - 2026-10-31

### Added
- **Released:** long ago.
"""

NOTE = "### Added\n- **New feature:** something to see. <!-- beta 7 -->\n"


class Fragments(unittest.TestCase):
    def test_reads_lines_under_their_headings(self):
        pairs, problems = cl.parse_fragment("### Added\n- **A:** a <!-- beta 7 -->\n\n### Fixed\n- **B:** b <!-- beta 7 -->\n")
        self.assertEqual(problems, [])
        self.assertEqual([h for h, _ in pairs], ["Added", "Fixed"])

    def test_a_line_needs_a_heading(self):
        self.assertIn("heading", cl.parse_fragment("- **A:** a <!-- beta 7 -->")[1][0])

    def test_a_wrapped_line_is_refused(self):
        self.assertTrue(cl.parse_fragment("### Added\n- **A:** a\n  more <!-- beta 7 -->")[1])

    def test_windows_line_endings_read_the_same(self):
        self.assertEqual(cl.parse_fragment(NOTE.replace("\n", "\r\n")), cl.parse_fragment(NOTE))


class Lines(unittest.TestCase):
    def test_a_good_line(self):
        self.assertEqual(cl.bullet_problems("- **Short title:** text. <!-- beta 7 -->"), [])

    def test_needs_a_title_a_short_one_and_a_beta_tag(self):
        self.assertTrue(cl.bullet_problems("- plain text <!-- beta 7 -->"))
        self.assertTrue(cl.bullet_problems("- **" + "x" * 41 + ":** text <!-- beta 7 -->"))
        self.assertTrue(cl.bullet_problems("- **Short:** text"))

    def test_title_drops_its_colon_inside_or_outside_the_bold(self):
        self.assertEqual(cl.title_of("- **A title:** text"), "A title")
        self.assertEqual(cl.title_of("- **A title**: text"), "A title")


class FirstSentence(unittest.TestCase):
    """What's New shows a line as its title and its first sentence, so the check holds that sentence to 90 (REL-41)."""

    def line(self, detail):
        return f"- **Short title:** {detail} <!-- beta 8 -->"

    def test_ninety_passes_and_ninety_one_does_not(self):
        self.assertEqual(cl.bullet_problems(self.line("x" * 89 + ".")), [])
        problems = cl.bullet_problems(self.line("x" * 90 + "."))
        self.assertEqual(len(problems), 1)
        self.assertIn("first sentence is 91 characters", problems[0])

    def test_only_the_first_sentence_counts(self):
        self.assertEqual(cl.bullet_problems(self.line("Short and to the point. " + "Then as much detail as the full changelog wants. " * 20)), [])

    def test_a_link_counts_as_its_words_and_marks_do_not_count(self):
        link = "[the guide](https://github.com/McCal-Codes/folio/blob/main/docs/user-guide.md)"
        self.assertEqual(cl.bullet_problems(self.line(f"See {link} for **every** step of `setup`. More after.")), [])

    def test_a_title_with_nothing_after_it_fails(self):
        self.assertIn("say what a person sees", cl.bullet_problems("- **Short title:** <!-- beta 8 -->")[0])

    def test_a_note_whose_first_sentence_runs_on_fails_the_check(self):
        long = "### Fixed\n- **Home pages stay level:** " + "unfolded, a short upward drag on a Home page whose rows fill the screen could scroll that page by a small step" + ". <!-- beta 8 -->\n"
        problems = cl.problems_in(CHANGELOG, [("b.md", long)])
        self.assertEqual(len(problems), 1)
        self.assertIn("changelog.d/b.md: 'Home pages stay level'", problems[0])

    def test_the_examples_the_app_reads_too(self):
        rows = [r.split("\t") for r in Path(__file__).with_name("first-sentence-examples.tsv").read_text(encoding="utf-8").splitlines()
                if r and not r.startswith("#")]
        self.assertGreaterEqual(len(rows), 8)
        for detail, first, read in rows:
            self.assertEqual(cl.first_sentence(detail), first)
            self.assertEqual(cl.plain(first), read)
            self.assertEqual(cl.first_sentence(cl.detail_of(self.line(detail))), first)


LEADS = """# Changelog

## [0.7.0] - Unreleased

### Added
- **Newest:** from the last note. <!-- beta 8 -->
- **Backup:** keeps your setup. <!-- beta 8 -->
- **Import:** brings a layout across. <!-- beta 8 -->
- **Older:** shipped before. <!-- beta 7 -->

### Fixed
- **Backup fix:** a crash. <!-- beta 8 -->

## [0.6.9] - 2026-10-31

### Added
- **Backup:** an older release's line with the same title.
"""


class Lead(unittest.TestCase):
    """The release names the features What's New leads with: they move to the top of Added, in the order named (REL-42)."""

    def test_named_lines_move_to_the_top_in_the_order_named(self):
        out, problems = cl.lead(LEADS, ["Import", "backup:"])
        self.assertEqual(problems, [])
        self.assertEqual([cl.title_of(b) for b in cl.unreleased_bullets(out)], ["Import", "Backup", "Newest", "Older", "Backup fix"])

    def test_nothing_else_changes(self):
        out, _ = cl.lead(LEADS, ["Import"])
        self.assertEqual(sorted(out.split("\n")), sorted(LEADS.split("\n")))
        self.assertTrue(out.endswith(LEADS[LEADS.index("### Fixed"):]))

    def test_an_unknown_title_changes_nothing(self):
        out, problems = cl.lead(LEADS, ["Import", "Backup fix"])
        self.assertEqual(out, LEADS)
        self.assertIn("no Added line is titled 'Backup fix'", problems[0])

    def test_a_line_written_twice_keeps_both_copies(self):
        twice = LEADS.replace("- **Older:** shipped before. <!-- beta 7 -->", "- **Older:** shipped before. <!-- beta 7 -->\n- **Import:** brings a layout across. <!-- beta 8 -->")
        out, problems = cl.lead(twice, ["Import"])
        self.assertEqual(problems, [])
        self.assertEqual(len(out.split("\n")), len(twice.split("\n")))
        self.assertEqual([cl.title_of(b) for b in cl.unreleased_bullets(out)][:5], ["Import", "Newest", "Backup", "Older", "Import"])

    def test_four_at_most_and_none_twice(self):
        self.assertTrue(cl.lead(LEADS, ["Newest", "Backup", "Import", "Older", "Newest"])[1])
        self.assertTrue(cl.lead(LEADS, ["Backup", "backup"])[1])

    def test_the_command_waits_for_collect(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "CHANGELOG.md").write_bytes(LEADS.encode())
            (root / "changelog.d").mkdir()
            (root / "changelog.d" / "waiting.md").write_bytes(NOTE.encode())
            self.assertEqual(cl.main(["--root", tmp, "lead", "Import"]), 1)
            self.assertEqual((root / "CHANGELOG.md").read_bytes().decode(), LEADS)
            (root / "changelog.d" / "waiting.md").unlink()
            self.assertEqual(cl.main(["--root", tmp, "lead", "Import"]), 0)
            written = (root / "CHANGELOG.md").read_bytes()
            self.assertNotIn(b"\r\n", written)
            self.assertEqual(cl.title_of(cl.unreleased_bullets(written.decode())[0]), "Import")


class Assemble(unittest.TestCase):
    def section(self, text):
        lines = text.split("\n")
        start, end = cl.section_bounds(lines)
        return lines[start:end]

    def test_lines_go_straight_under_their_heading(self):
        out = self.section(cl.assemble(CHANGELOG, [("b.md", NOTE)]))
        self.assertEqual(out[2:4], ["### Added", "- **New feature:** something to see. <!-- beta 7 -->"])
        self.assertIn("- **Old feature:** was here first. <!-- beta 6 -->", out)

    def test_notes_keep_file_name_order(self):
        a = "### Fixed\n- **From a:** a <!-- beta 7 -->\n"
        b = "### Fixed\n- **From b:** b <!-- beta 7 -->\n"
        out = cl.assemble(CHANGELOG, [("b.md", b), ("a.md", a)])
        self.assertLess(out.index("From a"), out.index("From b"))
        self.assertLess(out.index("From b"), out.index("Old fix"))

    def test_a_missing_heading_is_added_at_the_end_of_the_section(self):
        out = cl.assemble(CHANGELOG, [("c.md", "### Changed\n- **Moved:** a thing. <!-- beta 7 -->\n")])
        self.assertIn("- **Old fix:** a crash. <!-- beta 6 -->\n\n### Changed\n- **Moved:** a thing. <!-- beta 7 -->\n\n## [0.6.9]", out)

    def test_released_sections_are_untouched(self):
        out = cl.assemble(CHANGELOG, [("b.md", NOTE)])
        self.assertTrue(out.endswith(CHANGELOG[CHANGELOG.index("## [0.6.9]"):]))

    def test_no_notes_no_change(self):
        self.assertEqual(cl.assemble(CHANGELOG, []), CHANGELOG)

    def test_counts_both_kinds(self):
        self.assertEqual(cl.count(CHANGELOG, []), 2)
        self.assertEqual(cl.count(CHANGELOG, [("b.md", NOTE)]), 3)


class Check(unittest.TestCase):
    def test_a_good_note_passes(self):
        self.assertEqual(cl.problems_in(CHANGELOG, [("b.md", NOTE)]), [])

    def test_a_line_already_in_the_changelog_fails(self):
        dup = "### Added\n- **Old feature:** was here first. <!-- beta 7 -->\n"
        self.assertIn("already written in CHANGELOG.md", cl.problems_in(CHANGELOG, [("b.md", dup)])[0])

    def test_the_same_title_in_two_notes_fails(self):
        other = "### Fixed\n- **New feature:** reworded on another branch. <!-- beta 7 -->\n"
        problems = cl.problems_in(CHANGELOG, [("a.md", NOTE), ("b.md", other)])
        self.assertEqual(len(problems), 1)
        self.assertIn("changelog.d/a.md", problems[0])

    def test_an_empty_note_fails(self):
        self.assertTrue(cl.problems_in(CHANGELOG, [("b.md", "\n")]))

    def test_notes_need_an_unreleased_section(self):
        released = CHANGELOG.replace("Unreleased", "2026-12-01")
        self.assertTrue(cl.problems_in(released, [("b.md", NOTE)]))


class Collect(unittest.TestCase):
    def test_folds_the_notes_in_and_deletes_them_but_not_the_readme(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "CHANGELOG.md").write_bytes(CHANGELOG.encode())
            (root / "changelog.d").mkdir()
            (root / "changelog.d" / "README.md").write_text("How to add a note.")
            (root / "changelog.d" / "my-branch.md").write_bytes(NOTE.encode())
            self.assertEqual(cl.main(["--root", tmp, "collect"]), 0)
            self.assertEqual((root / "CHANGELOG.md").read_bytes().decode(), cl.assemble(CHANGELOG, [("my-branch.md", NOTE)]))
            self.assertEqual(sorted(p.name for p in (root / "changelog.d").iterdir()), ["README.md"])
            self.assertNotIn(b"\r\n", (root / "CHANGELOG.md").read_bytes())

    def test_a_bad_note_changes_nothing(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "CHANGELOG.md").write_text(CHANGELOG)
            (root / "changelog.d").mkdir()
            (root / "changelog.d" / "bad.md").write_text("- no heading")
            self.assertEqual(cl.main(["--root", tmp, "collect"]), 1)
            self.assertTrue((root / "changelog.d" / "bad.md").exists())


class Revisions(unittest.TestCase):
    def test_count_reads_a_commit(self):
        with tempfile.TemporaryDirectory() as tmp:
            run = lambda *a: subprocess.run(["git", *a], cwd=tmp, check=True, capture_output=True)
            run("init", "-q")
            Path(tmp, "CHANGELOG.md").write_text(CHANGELOG)
            Path(tmp, "changelog.d").mkdir()
            Path(tmp, "changelog.d", "README.md").write_text("x")
            Path(tmp, "changelog.d", "n.md").write_text(NOTE)
            run("add", ".")
            run("-c", "user.name=t", "-c", "user.email=t@example.com", "commit", "-qm", "x")
            old_root, cl.ROOT = cl.ROOT, Path(tmp)
            try:
                self.assertEqual(cl.count(*cl.at_revision("HEAD")), 3)
            finally:
                cl.ROOT = old_root


if __name__ == "__main__":
    unittest.main()
