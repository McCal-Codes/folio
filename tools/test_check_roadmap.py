import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("check_roadmap", Path(__file__).with_name("check-roadmap.py"))
cr = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cr)

KOTLIN = """
    MUSIC_WIDGET("musicWidget", closedSince = "2026-10-27", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),
    STORAGE("storage", closedSince = "2026-10-24", opensIn = "0.7.1", { OPEN_IN_0_7_1 }),
    WEATHER_WIDGET("weatherWidget", closedSince = "2026-12-07", opensIn = "0.7.0", { OPEN_WEATHER }, devOnly = true),
    PAGE_EFFECTS("pageEffects", closedSince = "2026-09-24", opensIn = "0.6.8", { OPEN_IN_0_6_8 }),
"""


def roadmap(*sections):
    return {"sections": [{"release" if r[0].isdigit() else "title": r, "items": items} for r, items in sections]}


def row(title, status="building", gates=()):
    return {"title": title, "status": status, "gates": list(gates)}


class Gates(unittest.TestCase):
    gates = cr.read_gates(KOTLIN)

    def test_reads_keys_releases_and_dev_only(self):
        self.assertEqual(self.gates["storage"], ("0.7.1", False))
        self.assertEqual(self.gates["weatherWidget"], ("0.7.0", True))

    def check(self, *sections):
        return cr.problems(roadmap(*sections), self.gates, {"0.6.8"})

    def test_every_open_gate_named_in_its_release_passes(self):
        self.assertEqual(self.check(("0.7.0", [row("Music", gates=["musicWidget"])]),
                                    ("0.7.1", [row("Storage", gates=["storage"])])), [])

    def test_a_gate_in_the_wrong_release_fails(self):
        out = self.check(("0.7.0", [row("Music", gates=["musicWidget"]), row("Storage", gates=["storage"])]))
        self.assertEqual(len(out), 1)
        self.assertIn("belongs in 0.7.1", out[0])

    def test_a_gated_row_under_later_fails(self):
        out = self.check(("0.7.0", [row("Music", gates=["musicWidget"])]), ("Later", [row("Storage", gates=["storage"])]))
        self.assertIn("belongs in 0.7.1", out[0])

    def test_a_planned_row_whose_code_exists_fails(self):
        out = self.check(("0.7.0", [row("Music", "planned", ["musicWidget"])]), ("0.7.1", [row("S", gates=["storage"])]))
        self.assertIn("not planned", out[0])

    def test_a_gate_with_no_row_fails(self):
        self.assertIn("storage", self.check(("0.7.0", [row("Music", gates=["musicWidget"])]))[0])

    def test_an_unknown_gate_fails(self):
        out = self.check(("0.7.0", [row("Music", gates=["musicWidget", "nope"])]), ("0.7.1", [row("S", gates=["storage"])]))
        self.assertIn("nope", out[0])

    def test_released_and_dev_only_gates_need_no_row(self):
        self.assertEqual(self.check(("0.7.0", [row("Music", gates=["musicWidget"])]), ("0.7.1", [row("S", gates=["storage"])])), [])

    def test_on_a_stable_its_own_section_is_left_to_rel_14b(self):
        # After the 0.7.0 stable bump dates its section, its rows are REL-14b's to check and its gates need no row,
        # but a gate that moved to 0.7.1 still needs one there.
        released = {"0.6.8", "0.7.0"}
        stable = ("0.7.0", [row("Music", "done", ["musicWidget"]), row("Storage", "done", ["storage"])])
        self.assertEqual(cr.problems(roadmap(stable, ("0.7.1", [row("S", gates=["storage"])])), self.gates, released), [])
        out = cr.problems(roadmap(stable), self.gates, released)
        self.assertEqual(len(out), 1, out)
        self.assertIn("gate storage opens in 0.7.1 but no roadmap row names it", out[0])


class Limits(unittest.TestCase):
    def test_reads_the_cuts_from_the_parser(self):
        kotlin = 'val itemTitle = item.optString("title").trim().takeIf { it.isNotEmpty() }?.take(60)\n' \
                 '    item.optString("detail").trim().take(240), status)\n'
        self.assertEqual(cr.read_limits(kotlin), {"title": 60, "detail": 240})

    def test_a_detail_longer_than_the_page_shows_fails(self):
        long = {"title": "Watch", "status": "exploring", "detail": "x" * 241}
        out = cr.problems(roadmap(("Exploring", [long, row("Short")])), {}, set(), {"detail": 240})
        self.assertEqual(len(out), 1)
        self.assertIn("241 characters", out[0])


if __name__ == "__main__":
    unittest.main()
