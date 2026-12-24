#!/usr/bin/env python3
"""Settings > Roadmap agrees with the feature gates in the code (REL-47).

    python tools/check-roadmap.py

A row in app/src/main/assets/roadmap.json may list the FeatureGate keys it covers in "gates" (Folio ignores the field).
Fails (exit 1) when:
- a row names a gate that FeatureGate.kt doesn't have;
- a row with a gate sits in a release other than the one the gate opens in, or under Later or Exploring: the code says
  when it ships, so the page must too;
- a row with a gate is still Planned or Exploring, though its code is in Folio;
- a gate that opens in a release not yet out (CHANGELOG.md still says Unreleased, or has no section for it) is named by
  no row, so a feature is being built that the roadmap doesn't mention. Folio Dev-only gates are left out.

On 24 Dec 2026 the roadmap had not been touched since beta 5: six rows built and in the betas still said Planned, three
shipped rows sat under Later, and eight gated features had no row at all.
"""
import json
import re
import sys

ROADMAP = "app/src/main/assets/roadmap.json"
GATES = "app/src/main/java/com/mccal/folio/FeatureGate.kt"
GATE = re.compile(r'^\s+[A-Z][A-Z0-9_]*\("(\w+)",\s*closedSince = "[^"]*",\s*opensIn = "([0-9.]+)"(.*)$', re.M)
RELEASED = re.compile(r"^## \[([0-9.]+)\] - \d{4}-\d{2}-\d{2}", re.M)


def read_gates(kotlin):
    """key -> (opensIn, devOnly)"""
    return {m.group(1): (m.group(2), "devOnly = true" in m.group(3)) for m in GATE.finditer(kotlin)}


def problems(roadmap, gates, released):
    out, named = [], set()
    for section in roadmap["sections"]:
        where = section.get("release") or section.get("title")
        for item in section["items"]:
            for key in item.get("gates", []):
                named.add(key)
                row = f"{where} > {item['title']}"
                if key not in gates:
                    out.append(f"{row}: names gate {key}, which FeatureGate.kt doesn't have")
                    continue
                opens, dev_only = gates[key]
                if section.get("release") in released:
                    continue  # a shipped release: REL-14b checks it at the bump
                if not dev_only and section.get("release") != opens:
                    out.append(f"{row}: gate {key} opens in {opens}, so the row belongs in {opens}'s section")
                if item["status"] in ("planned", "exploring"):
                    out.append(f"{row}: gate {key} is in the code, so it is Building (In beta once a beta has it), not {item['status']}")
    for key, (opens, dev_only) in sorted(gates.items()):
        if not dev_only and opens not in released and key not in named:
            out.append(f"gate {key} opens in {opens} but no roadmap row names it in \"gates\"")
    return out


def main():
    roadmap = json.load(open(ROADMAP, encoding="utf-8"))
    gates = read_gates(open(GATES, encoding="utf-8").read())
    released = set(RELEASED.findall(open("CHANGELOG.md", encoding="utf-8").read()))
    found = problems(roadmap, gates, released)
    for line in found:
        print(line)
    print(f"roadmap: {len(gates)} gates, {len(found)} problem(s)")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
