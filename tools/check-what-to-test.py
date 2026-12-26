#!/usr/bin/env python3
"""The beta testers' What to Test list is for the beta being built (REL-48).

    python tools/check-what-to-test.py

app/src/main/assets/what-to-test.json names the beta it is for in "release". Fails (exit 1) when:
- "release" is neither the app's versionName (folioVersion in app/build.gradle.kts) nor the next beta, so a list may be
  prepared ahead but never lags behind. A stable (0.7.0) may also carry the list of one of its own betas
  (0.7.0-beta.10): REL-4b ships the last beta's app unchanged, this file included;
- the file holds more items than WhatToTest.kt's MAX_ITEMS (the page shows no more);
- an item has an empty title.

On 24 Dec 2026 the file still said 0.7.0-beta.8 with that beta's 30 items, and beta 9 shipped with it.
"""
import json
import re
import sys

LIST = "app/src/main/assets/what-to-test.json"
GRADLE = "app/build.gradle.kts"
PAGE = "app/src/main/java/com/mccal/folio/WhatToTest.kt"
VERSION = re.compile(r'^val folioVersion = "([^"]+)"', re.M)
MAX_ITEMS = re.compile(r"\bMAX_ITEMS\s*=\s*(\d+)")
BETA = re.compile(r"^(.*-beta\.)(\d+)$")


def next_beta(version):
    """0.7.0-beta.9 -> 0.7.0-beta.10; None for a version that isn't a beta."""
    m = BETA.match(version)
    return f"{m.group(1)}{int(m.group(2)) + 1}" if m else None


def problems(version, listing, max_items):
    out = []
    release = listing.get("release", "")
    allowed = [version] + ([next_beta(version)] if next_beta(version) else [])
    own_beta = next_beta(version) is None and BETA.match(release) is not None and release.startswith(version + "-beta.")
    if release not in allowed and not own_beta:
        hint = f" or one of its betas ({version}-beta.N)" if next_beta(version) is None else ""
        out.append(f'"release" is {release!r}; it must be {" or ".join(allowed)}{hint}')
    items = listing.get("items", [])
    if len(items) > max_items:
        out.append(f"{len(items)} items, but the page shows {max_items}: cut the list to this beta's items")
    for i, item in enumerate(items, 1):
        if not str(item.get("title", "")).strip():
            out.append(f"item {i} ({item.get('id', 'no id')}) has an empty title")
    return out


def main():
    version = VERSION.search(open(GRADLE, encoding="utf-8").read()).group(1)
    max_items = int(MAX_ITEMS.search(open(PAGE, encoding="utf-8").read()).group(1))
    listing = json.load(open(LIST, encoding="utf-8"))
    found = problems(version, listing, max_items)
    for line in found:
        print(line)
    print(f"what-to-test: {listing.get('release')} for {version}, {len(listing.get('items', []))} of {max_items} items, {len(found)} problem(s)")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
