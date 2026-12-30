#!/usr/bin/env python3
"""Read a Perfetto/atrace text trace of Folio and say where the slow frames went.

Capture the trace on the phone (for example `adb shell atrace` or `perfetto`, converted to text), then ask one of four
questions about it. The trace is read as text and can be tens of megabytes: it is never printed. Only the main thread
of the app (the thread whose id equals the process id) is looked at.

    python3 tools/trace-report.py slow   TRACE [--pid N] [--over 12]
    python3 tools/trace-report.py tree   TRACE [--pid N] [--depth 9] [--frame slowest|N]
    python3 tools/trace-report.py under  TRACE [--pid N] --anchor TEXT
    python3 tools/trace-report.py writes TRACE [--pid N] --mapping mapping.txt [--over 20]

  slow    the frames that took longer than --over milliseconds (default 12), each with its biggest sections.
  tree    the composable tree (nested sections) of one frame, to --depth levels. --frame slowest (default) picks the
          longest frame; a number picks the Nth frame in the trace, counting from 1.
  under   under every section whose name contains --anchor, the time and the count for each composable below it.
  writes  the state writes made in the 35 ms before each frame over --over milliseconds (default 20), grouped by the
          first com.mccal.folio frames of their call stack. This needs `write ...` sections, which Folio Dev writes
          with the COMPOSE_TRACE command (see docs/dev-mode.md). The fast build shrinks names, so give that build's
          app/build/outputs/mapping/fast/mapping.txt with --mapping and the names are mapped back.

--pid is optional. When the trace has exactly one process that wrote Choreographer#doFrame, that one is used;
otherwise the pids found are listed and you pick one.
"""
import argparse
import bisect
import collections
import re
import sys
from pathlib import Path

DO_FRAME = "Choreographer#doFrame"
WRITE_WINDOW_S = 0.035
LINE_RX = re.compile(r"-(\d+)\s+\(.*?\) \[\d+\] \S+ ([0-9.]+): tracing_mark_write: ([BE])\|(\d+)(?:\|(.*))?$")
ANON_RX = re.compile(r"(\.<anonymous>)+")
MAPPING_CLASS_RX = re.compile(r"^(\S+) -> (\S+):$")
MAPPING_METHOD_RX = re.compile(r"^\s+(?:(\d+):(\d+):)?\S+ ([^\s(]+)\([^)]*\)(?::(\d+)(?::(\d+))?)? -> (\S+)$")


def fail(message: str):
    raise SystemExit(f"trace-report: {message}")


def short(name: str) -> str:
    """Collapse the repeated `.<anonymous>` that Kotlin lambdas pile up."""
    return ANON_RX.sub(".<anon>", name)


def read_lines(path: Path):
    if not path.is_file():
        fail(f"no such file: {path}")
    with open(path, encoding="utf-8", errors="replace") as handle:
        for line in handle:
            yield line.rstrip()


def main_thread_events(lines, pid: str):
    """Yield (kind, seconds, name) for the begin and end marks the main thread of `pid` wrote, in file order."""
    for line in lines:
        if "tracing_mark_write" not in line:
            continue
        m = LINE_RX.search(line)
        if m and m.group(1) == pid and m.group(4) == pid:
            yield m.group(3), float(m.group(2)), (m.group(5) or "").strip()


def find_pids(lines) -> list:
    """Process ids whose main thread began a Choreographer#doFrame section."""
    found = set()
    for line in lines:
        if DO_FRAME not in line:
            continue
        m = LINE_RX.search(line)
        if m and m.group(3) == "B" and m.group(1) == m.group(4) and (m.group(5) or "").startswith(DO_FRAME):
            found.add(m.group(4))
    return sorted(found, key=int)


def resolve_pid(path: Path, pid):
    if pid:
        return str(pid)
    found = find_pids(read_lines(path))
    if len(found) == 1:
        return found[0]
    if not found:
        fail(f"no process in {path} wrote {DO_FRAME}; is this a trace of an app that drew frames?")
    fail(f"{len(found)} processes wrote {DO_FRAME} in {path} (pids {', '.join(found)}); pick one with --pid")


def frame_sections(events):
    """Frames as dicts with dur (ms) and secs, the total ms per section name inside the frame."""
    stack, frames, cur = [], [], None
    for kind, t, name in events:
        if kind == "B":
            stack.append((name, t))
            if name.startswith(DO_FRAME):
                cur = {"start": t, "secs": collections.defaultdict(float)}
        elif stack:
            name, t0 = stack.pop()
            ms = (t - t0) * 1000
            if cur is not None:
                cur["secs"][name] += ms
                if name.startswith(DO_FRAME):
                    cur["dur"] = ms
                    frames.append(cur)
                    cur = None
    return frames


def need_frames(frames, pid):
    if not frames:
        fail(f"no completed {DO_FRAME} sections for pid {pid}; check --pid and that the trace has app tracing on")


def slow_report(events, over: float = 12.0, pid="?") -> list:
    frames = frame_sections(events)
    need_frames(frames, pid)
    slow = [f for f in frames if f["dur"] > over]
    out = [f"{len(frames)} frames, {len(slow)} over {over:g} ms on the main thread"]
    for f in sorted(slow, key=lambda f: -f["dur"])[:6]:
        out.append("--- %.1f ms" % f["dur"])
        items = [(k, v) for k, v in f["secs"].items() if not k.startswith("Choreographer") and v >= 1.5]
        for k, v in sorted(items, key=lambda x: -x[1])[:14]:
            out.append("  %6.1f  %s" % (v, k[:110]))
    return out


def frame_trees(events):
    """Each frame as a node [name, start, ms, children]. `write` sections are skipped, as they are not composables."""
    stack, frames, cur = [], [], None
    for kind, t, name in events:
        if kind == "B":
            if name.startswith("write "):
                stack.append((name, t, None))
                continue
            node = [name, t, 0, []]
            if name.startswith(DO_FRAME):
                cur = node
            elif stack and stack[-1][2] is not None:
                stack[-1][2][3].append(node)
            stack.append((name, t, node))
        elif stack:
            _, t0, node = stack.pop()
            if node is None:
                continue
            node[2] = (t - t0) * 1000
            if node is cur:
                frames.append(cur)
                cur = None
    return frames


def tree_lines(node, max_depth: int, depth: int = 0) -> list:
    if node[2] < 1.0:
        return []
    name = node[0]
    mine = "com.mccal.folio" in name or name.startswith(("Compose", "Recomposer", "animation", "traversal", "Choreo"))
    out, next_depth = [], depth
    if mine:
        out.append("  " * depth + "%5.1f %s" % (node[2], short(name)[:130]))
        next_depth = depth + 1
    if next_depth < max_depth:
        for child in node[3]:
            out += tree_lines(child, max_depth, next_depth)
    return out


def tree_report(events, depth: int = 9, frame="slowest", pid="?") -> list:
    frames = frame_trees(events)
    need_frames(frames, pid)
    if frame == "slowest":
        chosen, label = max(frames, key=lambda f: f[2]), "slowest frame"
    else:
        if not 1 <= frame <= len(frames):
            fail(f"--frame {frame} is outside 1..{len(frames)} (the trace has {len(frames)} frames)")
        chosen, label = frames[frame - 1], f"frame {frame} of {len(frames)}"
    return [f"{label}, {chosen[2]:.1f} ms"] + tree_lines(chosen, depth)


def under_report(events, anchor: str) -> list:
    stack, inside = [], None
    count, total, runs = collections.Counter(), collections.Counter(), 0
    for kind, t, name in events:
        if kind == "B":
            stack.append((name, t))
            if inside is None and anchor in name:
                inside = len(stack)
                runs += 1
        elif stack:
            name, t0 = stack.pop()
            if inside is None:
                continue
            level = len(stack) + 1
            if level == inside:
                inside = None
            elif level <= inside + 3 and "com.mccal.folio" in name:
                key = (level - inside, short(name)[:110])
                count[key] += 1
                total[key] += (t - t0) * 1000
    if not runs:
        fail(f"no section name contains {anchor!r}")
    out = [f"runs {runs}"]
    for key, ms in sorted(total.items(), key=lambda x: -x[1])[:25]:
        out.append("%6.1f ms %4d x  d%d %s" % (ms, count[key], key[0], key[1]))
    return out


class Mapping:
    """An R8 mapping.txt: shrunk class and method names back to the source names."""

    def __init__(self, lines):
        self.classes = {}
        self.methods = collections.defaultdict(list)
        current = None
        for line in lines:
            if line.startswith("#"):
                continue
            if not line.startswith(" "):
                m = MAPPING_CLASS_RX.match(line.rstrip())
                if m:
                    current = m.group(2)
                    self.classes[current] = m.group(1)
                continue
            m = MAPPING_METHOD_RX.match(line.rstrip())
            if m and current:
                a, b, name, original_line, _, obfuscated = m.groups()
                self.methods[(current, obfuscated)].append(
                    (int(a) if a else None, int(b) if b else None, name, int(original_line) if original_line else None)
                )

    def frame(self, text: str) -> list:
        m = re.match(r"^(.*)\.([^.:]+):(\d+)$", text)
        if not m:
            return [text]
        cls, method, line = m.group(1), m.group(2), int(m.group(3))
        original = self.classes.get(cls, cls)
        out = []
        for a, b, name, original_line in self.methods.get((cls, method), []):
            if a is not None and a <= line <= b:
                full = name if "." in name else original + "." + name
                out.append("%s:%s" % (full, (original_line + line - a) if original_line else line))
        return out or ["%s.%s:%d" % (original, method, line)]


def load_mapping(path: Path) -> Mapping:
    if not path.is_file():
        fail(f"no such mapping file: {path}")
    return Mapping(read_lines(path))


def writes_report(events, mapping: Mapping, over: float = 20.0, pid="?") -> list:
    writes, stack, frames = [], [], []
    for kind, t, name in events:
        if kind == "B":
            if name.startswith("write "):
                writes.append((t, name[6:]))
            stack.append((name, t))
        elif stack:
            name, t0 = stack.pop()
            if name.startswith(DO_FRAME):
                frames.append((t0, (t - t0) * 1000))
    need_frames(frames, pid)
    if not writes:
        fail("the trace has no `write` sections; turn on COMPOSE_TRACE in Folio Dev first (docs/dev-mode.md)")
    times = [w[0] for w in writes]
    slow = [f for f in frames if f[1] > over]
    out = [f"{len(frames)} frames, {len(slow)} over {over:g} ms, {len(writes)} state writes"]
    for start, dur in slow:
        out.append("=== frame %.1f ms" % dur)
        groups = collections.Counter()
        lo = bisect.bisect_left(times, start - WRITE_WINDOW_S)
        hi = bisect.bisect_right(times, start + dur / 1000)
        for _, stack_text in writes[lo:hi]:
            full = [x for frame in stack_text.split(" < ") for x in mapping.frame(frame)]
            mine = [x for x in full if x.startswith("com.mccal.folio") and "ComposeTrace" not in x][:3]
            groups[" < ".join(mine) or ("lib: " + " < ".join(full[:3]))] += 1
        for key, n in groups.most_common(10):
            out.append("  %3d  %s" % (n, key[:260]))
    return out


def build_parser():
    parser = argparse.ArgumentParser(prog="trace-report.py", description=__doc__.split("\n")[0])
    sub = parser.add_subparsers(dest="command", required=True)

    def add(name, help_text):
        p = sub.add_parser(name, help=help_text)
        p.add_argument("trace", type=Path, help="atrace text file")
        p.add_argument("--pid", help="process id (optional when only one process drew frames)")
        return p

    p = add("slow", "slow frames and their biggest sections")
    p.add_argument("--over", type=float, default=12.0, help="milliseconds (default 12)")
    p = add("tree", "composable tree of one frame")
    p.add_argument("--depth", type=int, default=9)
    p.add_argument("--frame", default="slowest", help="slowest (default) or the frame number, counting from 1")
    p = add("under", "child composables under an anchor section")
    p.add_argument("--anchor", required=True, help="text in the section name to look under")
    p = add("writes", "state writes before each slow frame")
    p.add_argument("--mapping", required=True, type=Path, help="R8 mapping.txt of the build that was traced")
    p.add_argument("--over", type=float, default=20.0, help="milliseconds (default 20)")
    return parser


def run(args) -> list:
    if not args.trace.is_file():
        fail(f"no such file: {args.trace}")
    pid = resolve_pid(args.trace, args.pid)
    events = list(main_thread_events(read_lines(args.trace), pid))
    if args.command == "slow":
        return slow_report(events, args.over, pid)
    if args.command == "tree":
        frame = args.frame
        if frame != "slowest":
            if not frame.isdigit():
                fail("--frame takes slowest or a frame number")
            frame = int(frame)
        return tree_report(events, args.depth, frame, pid)
    if args.command == "under":
        return under_report(events, args.anchor)
    return writes_report(events, load_mapping(args.mapping), args.over, pid)


def main(argv=None) -> int:
    for line in run(build_parser().parse_args(argv)):
        print(line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
