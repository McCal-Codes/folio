import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("check_text", Path(__file__).with_name("check-text.py"))
ct = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ct)

DASH = "\u2014"


class Markers(unittest.TestCase):
    def test_a_conflict_marker_at_a_line_start_fails(self):
        text = "a\n" + "<" * 7 + " HEAD\nb\n" + "=" * 7 + "\nc\n" + ">" * 7 + " main\n"
        self.assertEqual(len(ct.problems_in("docs/x.md", text)), 3)

    def test_a_heading_underline_or_a_long_rule_passes(self):
        self.assertEqual(ct.problems_in("docs/x.md", "Title\n" + "=" * 9 + "\n" + "=" * 7 + "x\n"), [])


class NotReady(unittest.TestCase):
    def test_capitals_fail(self):
        self.assertEqual(len(ct.problems_in("app/A.kt", "// STOP" + "SHIP\n// DO NOT " + "MERGE\n")), 2)

    def test_ordinary_prose_passes(self):
        self.assertEqual(ct.problems_in("docs/x.md", "Do not merge A's branch, and do not commit the build edit.\n"), [])


class EmDashes(unittest.TestCase):
    def test_strings_people_read_fail(self):
        for path in ("app/src/main/res/values-b+ko/strings.xml", "app/src/main/assets/roadmap.json",
                     "docs/sdk/source/packages/x/depiction.json", "changelog.d/fix-x.md",
                     "fastlane/metadata/android/en-US/full_description.txt"):
            self.assertEqual(len(ct.problems_in(path, "one " + DASH + " two")), 1, path)

    def test_code_and_docs_are_left_alone(self):
        for path in ("app/src/main/java/com/mccal/folio/StatusRail.kt", "docs/standards/releases.md"):
            self.assertEqual(ct.problems_in(path, "one " + DASH + " two"), [], path)


class StoreLimits(unittest.TestCase):
    def test_a_long_short_description_fails(self):
        self.assertEqual(len(ct.problems_in("fastlane/metadata/android/en-US/short_description.txt", "x" * 81)), 1)

    def test_a_trailing_newline_does_not_count(self):
        self.assertEqual(ct.problems_in("fastlane/metadata/android/en-US/title.txt", "x" * 50 + "\n"), [])

    def test_a_new_changelog_over_500_fails(self):
        self.assertEqual(len(ct.problems_in("fastlane/metadata/android/en-US/changelogs/7000.txt", "x" * 501)), 1)

    def test_a_published_changelog_keeps_its_length_and_no_more(self):
        path = "fastlane/metadata/android/en-US/changelogs/606.txt"
        self.assertEqual(ct.problems_in(path, "x" * 647), [])
        self.assertEqual(len(ct.problems_in(path, "x" * 648)), 1)


if __name__ == "__main__":
    unittest.main()
