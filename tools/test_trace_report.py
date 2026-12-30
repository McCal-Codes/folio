"""Tests for tools/trace-report.py. Run: python3 -m unittest discover -s tools -p 'test_*.py'"""
import importlib.util
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("trace_report", Path(__file__).with_name("trace-report.py"))
trace_report = importlib.util.module_from_spec(spec)
spec.loader.exec_module(trace_report)

FOLIO = "com.mccal.folio"
MAPPING = f"""# compiler: R8
{FOLIO}.Home -> a.b:
    1:5:void render():10:14 -> c
{FOLIO}.State -> a.d:
    1:3:void set():20:22 -> e
"""


def mark(kind, t, pid, name=None, tid=None):
    tail = f"B|{pid}|{name}" if kind == "B" else f"E|{pid}"
    return f"  app-{tid or pid} ({pid}) [000] ...1 {t:.6f}: tracing_mark_write: {tail}"


def synthetic(pid=100):
    """One 30 ms frame: Home (20 ms) holds Card (8 ms) and a write section; a 4 ms second frame."""
    p = pid
    return [
        mark("B", 10.000, p, "Choreographer#doFrame 1"),
        mark("B", 10.002, p, f"{FOLIO}.Home.<anonymous>.<anonymous> (Home.kt:1)"),
        mark("B", 10.003, p, f"{FOLIO}.Card (Card.kt:9)"),
        mark("E", 10.011, p),
        mark("B", 10.012, p, "write a.d.e:2 < a.b.c:3"),
        mark("E", 10.0121, p),
        mark("E", 10.022, p),
        mark("E", 10.030, p),
        mark("B", 10.100, p, "Choreographer#doFrame 2"),
        mark("E", 10.104, p),
        mark("B", 10.200, p, "Choreographer#doFrame 3", tid=p + 1),  # not the main thread
        mark("E", 10.300, p, tid=p + 1),
        "# unrelated line",
    ]


def events_of(lines, pid="100"):
    return list(trace_report.main_thread_events(lines, pid))


class TraceReportTest(unittest.TestCase):
    def test_ignores_other_threads(self):
        self.assertEqual(len(events_of(synthetic())), 10)

    def test_find_pids(self):
        self.assertEqual(trace_report.find_pids(synthetic(100) + synthetic(200)), ["100", "200"])
        self.assertEqual(trace_report.find_pids(synthetic()), ["100"])

    def test_slow(self):
        out = trace_report.slow_report(events_of(synthetic()), over=12)
        self.assertEqual(out[0], "2 frames, 1 over 12 ms on the main thread")
        self.assertEqual(out[1], "--- 30.0 ms")
        self.assertIn(f"{FOLIO}.Home.<anonymous>.<anonymous> (Home.kt:1)", out[2])

    def test_tree_collapses_anonymous_and_nests(self):
        out = trace_report.tree_report(events_of(synthetic()))
        self.assertEqual(out[0], "slowest frame, 30.0 ms")
        self.assertIn(f"{FOLIO}.Home.<anon> (Home.kt:1)", out[2])
        self.assertTrue(out[3].startswith("   ") and "Card" in out[3])
        self.assertEqual(len(trace_report.tree_report(events_of(synthetic()), frame=2)), 2)

    def test_tree_depth_limit(self):
        out = trace_report.tree_report(events_of(synthetic()), depth=1)
        self.assertFalse(any("Card" in line for line in out))

    def test_under(self):
        out = trace_report.under_report(events_of(synthetic()), "Home")
        self.assertEqual(out[0], "runs 1")
        self.assertIn("Card (Card.kt:9)", out[1])
        self.assertIn("1 x  d1", out[1])

    def test_under_missing_anchor(self):
        with self.assertRaises(SystemExit):
            trace_report.under_report(events_of(synthetic()), "Nope")

    def test_writes_maps_names(self):
        mapping = trace_report.Mapping(MAPPING.splitlines())
        out = trace_report.writes_report(events_of(synthetic()), mapping, over=20)
        self.assertEqual(out[0], "2 frames, 1 over 20 ms, 1 state writes")
        self.assertEqual(out[1], "=== frame 30.0 ms")
        self.assertIn(f"{FOLIO}.State.set:21 < {FOLIO}.Home.render:12", out[2])

    def test_writes_needs_write_sections(self):
        lines = [x for x in synthetic() if "write" not in x]
        with self.assertRaises(SystemExit):
            trace_report.writes_report(events_of(lines), trace_report.Mapping([]))

    def test_cli_pid_and_errors(self):
        tmp = Path(tempfile.mkdtemp())
        trace = tmp / "t.trace"
        trace.write_text("\n".join(synthetic(100) + synthetic(200)))
        with self.assertRaises(SystemExit) as many:
            trace_report.main(["slow", str(trace)])
        self.assertIn("100, 200", str(many.exception))
        self.assertEqual(trace_report.main(["slow", str(trace), "--pid", "100"]), 0)
        with self.assertRaises(SystemExit) as missing:
            trace_report.main(["slow", str(tmp / "nope.trace")])
        self.assertIn("no such file", str(missing.exception))
        empty = tmp / "e.trace"
        empty.write_text("nothing here\n")
        with self.assertRaises(SystemExit) as none:
            trace_report.main(["slow", str(empty)])
        self.assertIn("wrote Choreographer#doFrame", str(none.exception))


if __name__ == "__main__":
    unittest.main()
