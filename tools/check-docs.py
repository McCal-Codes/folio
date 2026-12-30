#!/usr/bin/env python3
"""Every link between Folio's own documents goes somewhere, and every rule ID they cite exists (REL-45).

    python tools/check-docs.py

Reads every tracked Markdown file. Fails (exit 1) when:
- a relative link names a file or folder that isn't in the repository (anchors after `#` aren't checked), or
- a rule ID such as REL-32 or A11Y-16 is cited but no standard in docs/standards/ defines it. A rule is defined by its
  bold lead, `**REL-32 MUST**` or `**REL-12**`; a lettered rule such as REL-14b also counts when its standard names it.

On 6 Dec 2026 a merge (pull request 746) dropped REL-44 and REL-44a, the retrospective rules, from releases.md, and for
two weeks the releases page and the retrospectives page pointed at a rule that wasn't there. Code blocks are skipped.
Takes no network and a second.
"""
import re
import subprocess
import sys
from pathlib import PurePosixPath

ROOT = PurePosixPath(".")
# Copied in from elsewhere and kept as it came: its links point into the other project.
EXEMPT = {"docs/UPSTREAM-DUOLAUNCHER-README.md"}
PREFIXES = ("REL", "TST", "A11Y", "DYN", "ADP", "WEB", "PRV", "MKT", "CMP", "INT", "PNL")
LINK = re.compile(r"\[[^\]\n]*\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")
FENCE = re.compile(r"^(```|~~~).*?^\1[^\n]*$", re.M | re.S)
INLINE_CODE = re.compile(r"`[^`\n]*`")
RULE = re.compile(r"\b((?:%s)-\d+[a-z]?)\b" % "|".join(PREFIXES))
DEFINED = re.compile(r"\*\*((?:%s)-\d+[a-z]?)(?:\*\*| (?:MUST|SHOULD|MAY))" % "|".join(PREFIXES))


def prose(text):
    """The text without fenced code blocks, where links and IDs are examples, not references."""
    return FENCE.sub("", text)


def resolve(source, target):
    """The repository path a relative link in [source] points at, or None when it climbs out of the repository."""
    parts = []
    for part in (PurePosixPath(source).parent / target.split("#")[0]).parts:
        if part == "..":
            if not parts:
                return None
            parts.pop()
        elif part != ".":
            parts.append(part)
    return "/".join(parts)


def broken_links(source, text, tracked, folders):
    out = []
    for match in LINK.finditer(prose(text)):
        target = match.group(1)
        if re.match(r"^[a-z][a-z0-9+.-]*:", target, re.I) or target.startswith(("#", "<")):
            continue  # a web address, mail, an anchor on the same page
        path = resolve(source, target)
        if path is None or (path and path.rstrip("/") not in tracked and path.rstrip("/") not in folders):
            out.append(target)
    return out


BULLET = re.compile(r"^- \*\*((?:%s)-\d+)[ *].*?(?=^- \*\*|^#|\Z)" % "|".join(PREFIXES), re.M | re.S)


def defined_rules(standards_text):
    defined = set(DEFINED.findall(standards_text))
    # A lettered rule named inside its own parent's bullet (REL-14b inside REL-14's text) is defined there; a mention
    # anywhere else is not, or a dropped REL-44a would still count while REL-44 exists.
    for bullet in BULLET.finditer(standards_text):
        defined |= {r for r in RULE.findall(bullet.group(0)) if r[-1].isalpha() and r[:-1] == bullet.group(1)}
    return defined


def main():
    tracked = set(subprocess.run(["git", "ls-files"], capture_output=True, text=True, check=True).stdout.splitlines())
    folders = {"/".join(t.split("/")[:i]) for t in tracked for i in range(1, t.count("/") + 1)}
    docs = sorted(t for t in tracked if t.endswith(".md") and t not in EXEMPT)
    texts = {d: open(d, encoding="utf-8").read() for d in docs}
    defined = defined_rules("\n".join(t for d, t in texts.items() if d.startswith("docs/standards/")))
    problems = []
    for doc, text in texts.items():
        problems += [f"{doc}: links to {t}, which isn't in the repository" for t in broken_links(doc, text, tracked, folders)]
        for rule in sorted(set(RULE.findall(INLINE_CODE.sub("", prose(text))))):
            if rule not in defined:
                problems.append(f"{doc}: cites {rule}, which no standard in docs/standards/ defines")
    for line in problems:
        print(line)
    print(f"docs: {len(docs)} files, {len(defined)} rules defined, {len(problems)} problem(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
