import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("check_what_to_test", Path(__file__).with_name("check-what-to-test.py"))
cw = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cw)


def listing(release, count=3, title="A title"):
    return {"release": release, "items": [{"id": f"i{n}", "title": title, "steps": ["x"]} for n in range(count)]}


class WhatToTest(unittest.TestCase):
    def test_the_same_beta_passes(self):
        self.assertEqual(cw.problems("0.7.0-beta.9", listing("0.7.0-beta.9"), 40), [])

    def test_the_next_beta_passes(self):
        self.assertEqual(cw.problems("0.7.0-beta.9", listing("0.7.0-beta.10"), 40), [])

    def test_two_behind_fails(self):
        self.assertEqual(len(cw.problems("0.7.0-beta.10", listing("0.7.0-beta.8"), 40)), 1)

    def test_two_ahead_fails(self):
        self.assertEqual(len(cw.problems("0.7.0-beta.8", listing("0.7.0-beta.10"), 40)), 1)

    def test_over_the_cap_fails(self):
        found = cw.problems("0.7.0-beta.9", listing("0.7.0-beta.9", count=41), 40)
        self.assertEqual(len(found), 1)
        self.assertIn("41 items", found[0])

    def test_at_the_cap_passes(self):
        self.assertEqual(cw.problems("0.7.0-beta.9", listing("0.7.0-beta.9", count=40), 40), [])

    def test_an_empty_title_fails(self):
        self.assertEqual(len(cw.problems("0.7.0-beta.9", listing("0.7.0-beta.9", title="  "), 40)), 3)

    def test_a_final_release_takes_its_own_version(self):
        self.assertEqual(cw.problems("0.7.0", listing("0.7.0"), 40), [])

    def test_a_final_release_keeps_its_last_betas_list(self):
        # REL-4b: the stable ships the last beta's app unchanged, What to Test included.
        self.assertEqual(cw.problems("0.7.0", listing("0.7.0-beta.10"), 40), [])

    def test_a_final_release_refuses_another_versions_list(self):
        self.assertEqual(len(cw.problems("0.7.0", listing("0.6.9-beta.8"), 40)), 1)
        self.assertEqual(len(cw.problems("0.7.0", listing("0.7.1-beta.1"), 40)), 1)
        self.assertEqual(len(cw.problems("0.7.0", listing("0.7.0.1"), 40)), 1)

    def test_next_beta(self):
        self.assertEqual(cw.next_beta("0.7.0-beta.9"), "0.7.0-beta.10")
        self.assertIsNone(cw.next_beta("0.7.0"))


if __name__ == "__main__":
    unittest.main()
