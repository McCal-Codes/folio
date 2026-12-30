#!/usr/bin/env python3
"""Text that must never reach main, and the limits app stores set on Folio's listing (REL-46).

    python tools/check-text.py

Fails (exit 1) on any of these, in tracked files only:
- a merge conflict marker at the start of a line, in any text file. A union-merged file (REL-38) never stops with one,
  but a hand merge can leave one, and in a Markdown or JSON file nothing else notices until someone reads it;
- a note in capitals that says a change isn't ready (the words are in NOT_READY below, spelled in parts);
- an em dash in text people read in the app or a store: strings.xml in every language, the app's JSON assets, Folio's
  own packages in docs/sdk/source, changelog.d and fastlane's metadata (REL-9 asks it of the changelog; this is the
  same rule for the rest);
- a store text over its limit: title 50 characters, short description 80, full description 4000, a changelog 500
  (F-Droid's limits; Google Play's are the same or looser except Play's 30-character title). A file that was already
  published longer keeps its allowance in ALLOWED_OVER, so a new one can't.
Takes no network and a second.
"""
import re
import subprocess
import sys

TEXT = re.compile(r"\.(kt|kts|java|xml|md|txt|json|py|sh|ps1|bat|cmd|yml|yaml|html|css|js|mjs|pro|toml|properties|gradle)$")
# Spelled in two parts so this file and its tests don't match themselves.
MARKER = re.compile(r"^(?:" + "<" * 7 + r"|" + "=" * 7 + r"|" + ">" * 7 + r")(?: |$)", re.M)
NOT_READY = re.compile(r"\b(?:STOP" + r"SHIP|DO NOT (?:COM" + r"MIT|MER" + r"GE))\b")
EM_DASH = "\u2014"
READ_BY_PEOPLE = re.compile(r"^(?:(?:app|market)/src/main/res/values[^/]*/strings\.xml"
                            r"|(?:app|market)/src/main/assets/.*\.json"
                            r"|docs/sdk/source/.*\.json"
                            r"|changelog\.d/.*\.md"
                            r"|fastlane/metadata/.*\.txt)$")
LIMITS = [(re.compile(r"^fastlane/metadata/android/[^/]+/title\.txt$"), 50),
          (re.compile(r"^fastlane/metadata/android/[^/]+/short_description\.txt$"), 80),
          (re.compile(r"^fastlane/metadata/android/[^/]+/full_description\.txt$"), 4000),
          (re.compile(r"^fastlane/metadata/android/[^/]+/changelogs/\d+\.txt$"), 500)]
# Published before this check existed, and kept as published (fastlane/README.md). Length allowed, not more.
ALLOWED_OVER = {"fastlane/metadata/android/en-US/changelogs/606.txt": 647}


def problems_in(path, text):
    out = []
    for m in MARKER.finditer(text):
        out.append(f"{path}:{text.count(chr(10), 0, m.start()) + 1}: a merge conflict marker")
    for m in NOT_READY.finditer(text):
        out.append(f"{path}:{text.count(chr(10), 0, m.start()) + 1}: says {m.group(0)}")
    if READ_BY_PEOPLE.match(path) and EM_DASH in text:
        line = text.count("\n", 0, text.index(EM_DASH)) + 1
        out.append(f"{path}:{line}: an em dash in text people read; use a colon, a comma or two sentences")
    for pattern, limit in LIMITS:
        if pattern.match(path):
            length = len(text.strip())
            allowed = max(limit, ALLOWED_OVER.get(path, 0))
            if length > allowed:
                out.append(f"{path}: {length} characters, over the store limit of {allowed}")
    return out


def main():
    tracked = subprocess.run(["git", "ls-files"], capture_output=True, text=True, check=True).stdout.splitlines()
    problems, read = [], 0
    for path in tracked:
        if not TEXT.search(path):
            continue
        try:
            with open(path, encoding="utf-8") as f:
                text = f.read()
        except (OSError, UnicodeDecodeError):
            continue  # deleted in the working tree, or not text after all
        read += 1
        problems += problems_in(path, text)
    for line in problems:
        print(line)
    print(f"text: {read} files, {len(problems)} problem(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
