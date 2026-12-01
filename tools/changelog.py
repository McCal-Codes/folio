#!/usr/bin/env python3
"""Folio's release notes: CHANGELOG.md plus the notes still waiting in changelog.d/ (ADR 0014).

    python tools/changelog.py check                 every note in changelog.d/ is well formed and not a duplicate
    python tools/changelog.py preview               print the Unreleased section as it will read after collect
    python tools/changelog.py collect               fold changelog.d/ into CHANGELOG.md and delete the notes
    python tools/changelog.py count [--ref REV]     how many Unreleased lines a revision has, both kinds counted

A change's note is one small file, changelog.d/<branch>.md, holding the same lines a person would have added to the
Unreleased section of CHANGELOG.md, under the same headings:

    ### Added
    - **Bold title of 40 characters or fewer:** what a person sees. <!-- beta 7 -->

Two branches never write the same file, so they never conflict over the notes. A line added straight to CHANGELOG.md
still counts the same way, so branches written before this tool need no change.

The rule for folding a note in is the one the app's build uses for the bundled changelog (app/build.gradle.kts,
BundleChangelogTask), so a dev build shows a note before it is collected: notes are read in file-name order, and
each heading's lines go straight under that heading in the Unreleased section, newest first as the file is written;
a heading the section lacks is added at its end, Added, Changed and Fixed first.
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FRAGMENTS = "changelog.d"
NOT_A_NOTE = {"README.md"}
UNRELEASED = re.compile(r"^## \[[^\]]+\] - Unreleased")
TITLE = re.compile(r"^- \*\*(.+?)\*\*")
BETA_TAG = re.compile(r"\s*<!--\s*beta\s+(\d+)\s*-->\s*$")
HEADING_ORDER = ["Added", "Changed", "Fixed"]
MAX_TITLE = 40


def title_of(bullet: str) -> str | None:
    """The bold title of a line, without its colon, or None for a line that has none."""
    m = TITLE.match(bullet)
    return m.group(1).strip().rstrip(":").strip() if m else None


def body_of(bullet: str) -> str:
    """A line with its beta tag and spacing taken off, for spotting the same note written twice."""
    return " ".join(BETA_TAG.sub("", bullet).split()).lower()


def parse_fragment(text: str) -> tuple[list[tuple[str, str]], list[str]]:
    """The (heading, line) pairs in a note, and what is wrong with its shape."""
    pairs, problems, heading = [], [], None
    for number, raw in enumerate(text.replace("\r\n", "\n").split("\n"), 1):
        line = raw.rstrip()
        if not line.strip():
            continue
        if line.startswith("### "):
            heading = line[4:].strip()
        elif line.startswith("- "):
            if heading is None:
                problems.append(f"line {number}: put it under a heading such as ### Added, ### Changed or ### Fixed")
            else:
                pairs.append((heading, line))
        else:
            problems.append(f"line {number}: a note is a '### Heading' or a line starting with '- ', each on one line")
    return pairs, problems


def bullet_problems(bullet: str) -> list[str]:
    """What keeps a line from reading right in What's New (REL-35, REL-36)."""
    problems = []
    title = title_of(bullet)
    if title is None:
        problems.append("open it with a bold title, like '- **Short title:** what a person sees'")
    elif len(title) > MAX_TITLE:
        problems.append(f"the title is {len(title)} characters; keep it to {MAX_TITLE} or fewer")
    if not BETA_TAG.search(bullet):
        problems.append("end it with the beta that first ships it, like <!-- beta 7 -->")
    if "—" in bullet:
        problems.append("it has an em dash; use a colon, a comma or two sentences")
    return problems


def section_bounds(lines: list[str]) -> tuple[int, int] | None:
    """The Unreleased heading's index and the index just past its section, or None when there is no such section."""
    start = next((i for i, line in enumerate(lines) if UNRELEASED.match(line)), None)
    if start is None:
        return None
    end = next((i for i in range(start + 1, len(lines)) if lines[i].startswith("## ")), len(lines))
    return start, end


def unreleased_bullets(changelog: str) -> list[str]:
    lines = changelog.replace("\r\n", "\n").split("\n")
    bounds = section_bounds(lines)
    if bounds is None:
        return []
    return [line.rstrip() for line in lines[bounds[0] + 1:bounds[1]] if line.startswith("- ")]


def grouped(fragments: list[tuple[str, str]]) -> dict[str, list[str]]:
    """Every note's lines by heading, notes in file-name order."""
    wanted: dict[str, list[str]] = {}
    for _, text in sorted(fragments):
        for heading, bullet in parse_fragment(text)[0]:
            wanted.setdefault(heading, []).append(bullet)
    return wanted


def assemble(changelog: str, fragments: list[tuple[str, str]]) -> str:
    """CHANGELOG.md with the notes folded into its Unreleased section. Unchanged when there is no such section."""
    wanted = grouped(fragments)
    lines = changelog.replace("\r\n", "\n").split("\n")
    bounds = section_bounds(lines)
    if bounds is None or not wanted:
        return "\n".join(lines)
    start, end = bounds
    order = [h for h in HEADING_ORDER if h in wanted] + [h for h in wanted if h not in HEADING_ORDER]
    for heading in order:
        bullets = wanted[heading]
        at = next((i for i in range(start + 1, end) if lines[i].strip() == f"### {heading}"), None)
        if at is not None:
            lines[at + 1:at + 1] = bullets
            end += len(bullets)
        else:
            tail = end
            while tail > start + 1 and not lines[tail - 1].strip():
                tail -= 1
            block = ["", f"### {heading}", *bullets]
            lines[tail:tail] = block
            end += len(block)
    return "\n".join(lines)


def read_fragments(root: Path) -> list[tuple[str, str]]:
    folder = root / FRAGMENTS
    if not folder.is_dir():
        return []
    return sorted((p.name, p.read_text(encoding="utf-8")) for p in folder.glob("*.md") if p.name not in NOT_A_NOTE)


def problems_in(changelog: str, fragments: list[tuple[str, str]]) -> list[str]:
    """Everything `check` reports: each note's shape and lines, and any line that is already written elsewhere."""
    problems = []
    if fragments and section_bounds(changelog.replace("\r\n", "\n").split("\n")) is None:
        problems.append("CHANGELOG.md has no '## [x.y.z] - Unreleased' section for the notes to go in")
    seen_titles: dict[str, str] = {}
    seen_bodies: dict[str, str] = {}
    for bullet in unreleased_bullets(changelog):
        if (title := title_of(bullet)):
            seen_titles.setdefault(title.lower(), "CHANGELOG.md")
        seen_bodies.setdefault(body_of(bullet), "CHANGELOG.md")
    for name, text in sorted(fragments):
        pairs, shape = parse_fragment(text)
        where = f"{FRAGMENTS}/{name}"
        problems += [f"{where}: {p}" for p in shape]
        if not pairs and not shape:
            problems.append(f"{where}: it has no line; add one, or delete the file")
        for _, bullet in pairs:
            label = title_of(bullet) or bullet[2:42]
            problems += [f"{where}: '{label}': {p}" for p in bullet_problems(bullet)]
            body, title = body_of(bullet), (title_of(bullet) or "").lower()
            if body in seen_bodies:
                problems.append(f"{where}: '{label}' is already written in {seen_bodies[body]}; keep one")
            elif title and title in seen_titles:
                problems.append(f"{where}: the title '{label}' is already used in {seen_titles[title]}; keep one line, or retitle")
            seen_bodies.setdefault(body, where)
            if title:
                seen_titles.setdefault(title, where)
    return problems


def git(*args: str) -> str:
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True, encoding="utf-8").stdout


def at_revision(ref: str) -> tuple[str, list[tuple[str, str]]]:
    """CHANGELOG.md and the notes as a commit has them."""
    changelog = git("show", f"{ref}:CHANGELOG.md")
    fragments = []
    for path in git("ls-tree", "--name-only", f"{ref}:{FRAGMENTS}").split():
        if path.endswith(".md") and path not in NOT_A_NOTE:
            fragments.append((path, git("show", f"{ref}:{FRAGMENTS}/{path}")))
    return changelog, fragments


def count(changelog: str, fragments: list[tuple[str, str]]) -> int:
    return len(unreleased_bullets(changelog)) + sum(len(parse_fragment(text)[0]) for _, text in fragments)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--root", type=Path, default=ROOT, help="the repository to read (default: this one)")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("check", help="check every note in changelog.d/")
    commands.add_parser("preview", help="print the Unreleased section as it will read after collect")
    commands.add_parser("collect", help="fold changelog.d/ into CHANGELOG.md and delete the notes")
    counting = commands.add_parser("count", help="how many Unreleased lines there are, CHANGELOG.md and notes together")
    counting.add_argument("--ref", help="read a commit instead of the working tree")
    args = parser.parse_args(argv)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")

    if args.command == "count" and args.ref:
        print(count(*at_revision(args.ref)))
        return 0
    path = args.root / "CHANGELOG.md"
    changelog = path.read_text(encoding="utf-8")
    fragments = read_fragments(args.root)

    if args.command == "count":
        print(count(changelog, fragments))
        return 0
    if args.command == "check":
        problems = problems_in(changelog, fragments)
        for problem in problems:
            print(f"FAIL: {problem}")
        if not problems:
            print(f"ok: {len(fragments)} note(s) in {FRAGMENTS}/, each well formed and written once")
        return 1 if problems else 0
    if args.command == "preview":
        lines = assemble(changelog, fragments).split("\n")
        bounds = section_bounds(lines)
        if bounds is None:
            print("CHANGELOG.md has no '## [x.y.z] - Unreleased' section.")
            return 1
        print("\n".join(lines[bounds[0]:bounds[1]]).rstrip())
        return 0
    # collect
    if not fragments:
        print(f"Nothing to collect: {FRAGMENTS}/ has no notes.")
        return 0
    problems = problems_in(changelog, fragments)
    if problems:
        for problem in problems:
            print(f"FAIL: {problem}")
        print("Nothing was changed. Fix the notes, then collect again.")
        return 1
    path.write_bytes(assemble(changelog, fragments).encode("utf-8"))
    for name, _ in fragments:
        (args.root / FRAGMENTS / name).unlink()
    print(f"Folded {len(fragments)} note(s) into CHANGELOG.md and deleted them. Commit both together.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
