import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("check_docs", Path(__file__).with_name("check-docs.py"))
cd = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cd)

TRACKED = {"README.md", "docs/a.md", "docs/sdk/b.md", "docs/sdk/source/x.json"}
FOLDERS = {"docs", "docs/sdk", "docs/sdk/source"}


class Links(unittest.TestCase):
    def broken(self, source, text):
        return cd.broken_links(source, text, TRACKED, FOLDERS)

    def test_a_link_to_a_file_or_folder_that_exists_passes(self):
        self.assertEqual(self.broken("docs/a.md", "[b](sdk/b.md) [up](../README.md) [src](sdk/source/) [h](#top)"), [])

    def test_a_missing_file_is_reported(self):
        self.assertEqual(self.broken("docs/a.md", "[gone](sdk/examples/cabinet/)"), ["sdk/examples/cabinet/"])

    def test_web_addresses_and_anchors_are_left_alone(self):
        self.assertEqual(self.broken("docs/a.md", "[w](https://x.dev/y) [m](mailto:a@b.c) [s](b.md#part)"), ["b.md#part"])

    def test_a_link_inside_a_code_block_is_an_example(self):
        self.assertEqual(self.broken("docs/a.md", "```\n[x](nope.md)\n```\n"), [])

    def test_a_link_that_climbs_out_of_the_repository_is_broken(self):
        self.assertEqual(self.broken("README.md", "[x](../elsewhere.md)"), ["../elsewhere.md"])


class Rules(unittest.TestCase):
    def test_bold_leads_define_rules(self):
        text = "- **REL-32 MUST** start\n- **REL-12** A fix\n- **A11Y-16 SHOULD** x"
        self.assertEqual(cd.defined_rules(text), {"REL-32", "REL-12", "A11Y-16"})

    def test_a_lettered_rule_named_inside_its_parent_counts(self):
        self.assertIn("REL-14b", cd.defined_rules("- **REL-14 MUST** give (`check`, REL-14b)."))

    def test_a_lettered_rule_without_its_parent_does_not(self):
        self.assertNotIn("REL-44a", cd.defined_rules("see REL-44a"))

    def test_a_lettered_rule_mentioned_outside_its_parent_does_not(self):
        text = "- **REL-44 MUST** keep a retrospective.\n- **REL-45 MUST** check links, unlike REL-44a.\n"
        self.assertNotIn("REL-44a", cd.defined_rules(text))


if __name__ == "__main__":
    unittest.main()
