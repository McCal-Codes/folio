#!/usr/bin/env python3
"""Copies the eight tweak packages from McCal-Codes/folio-tweaks into docs/sdk/source, at a pinned commit.

folio-tweaks is where a tweak package is written: its manifest, page, changelog, pictures and what it switches on.
Folio bundles a copy so the Market works with no network. This script makes that copy and checks nobody edited it here.

    python3 tools/sync-bundled-tweaks.py update --commit <sha>              from GitHub
    python3 tools/sync-bundled-tweaks.py update --commit <sha> --from DIR   from a local folio-tweaks clone, at that commit
    python3 tools/sync-bundled-tweaks.py update --from DIR                  from a clone's working tree (leaves no commit
                                                                            in the pin, which CI refuses)
    python3 tools/sync-bundled-tweaks.py check                              the copies match the pin; no network
    python3 tools/sync-bundled-tweaks.py check --upstream [--from DIR]      and the pin matches folio-tweaks

`docs/sdk/tweaks.pin.json` records the commit, each package's version and the SHA-256 of every copied file. The themes,
the app listings and revoked.json in docs/sdk/source are Folio's own and are left alone.
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import pathlib
import re
import subprocess
import sys
import tarfile
import time
import urllib.error
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCE = ROOT / "docs/sdk/source"
PIN = ROOT / "docs/sdk/tweaks.pin.json"

REPOSITORY = "McCal-Codes/folio-tweaks"
# The packages Folio ships a copy of, by folder name, in the order the index lists them. The ids are permanent.
BUNDLED = {
    "cabinet": "com.mccal.folio.cabinet",
    "harborline": "com.mccal.folio.harborline",
    "roll-call": "com.mccal.folio.roll-call",
    "palette": "com.mccal.folio.palette",
    "colored-albums": "com.mccal.folio.colored-albums",
    "flipbook": "com.mccal.folio.flipbook",
    "duet": "com.mccal.folio.duet",
    "standby-2": "com.mccal.folio.standby-2",
}
COMMIT = re.compile(r"[0-9a-f]{40}\Z")
SAFE_PATH = re.compile(r"(?!/)(?!.*\.\.)[A-Za-z0-9._/-]+\Z")
MAX_DOWNLOAD = 40 * 1024 * 1024


class Problem(Exception):
    """Something a person has to fix, worded for them."""


# ---------------------------------------------------------------------------------------------------------------
# reading folio-tweaks
# ---------------------------------------------------------------------------------------------------------------

def read_tree(folder: pathlib.Path) -> dict[str, bytes]:
    """packages/ and assets/ of a clone's working tree."""
    files = {}
    for top in ("packages", "assets"):
        for path in sorted((folder / top).rglob("*")):
            if path.is_file():
                files[path.relative_to(folder).as_posix()] = path.read_bytes()
    return files


def read_commit(folder: pathlib.Path, commit: str) -> dict[str, bytes]:
    """packages/ and assets/ of [commit] in a local clone, whatever its working tree holds."""
    done = subprocess.run(["git", "-C", str(folder), "archive", "--format=tar", commit, "packages", "assets"],
                          capture_output=True)
    if done.returncode != 0:
        raise Problem(f"git can't read {commit} in {folder}: {done.stderr.decode(errors='replace').strip()}")
    return read_tar(done.stdout, strip=0)


def download(commit: str) -> dict[str, bytes]:
    """packages/ and assets/ of [commit] on GitHub. Read in memory: nothing downloaded is written or run."""
    url = f"https://codeload.github.com/{REPOSITORY}/tar.gz/{commit}"
    for attempt in range(3):
        try:
            with urllib.request.urlopen(url, timeout=30) as response:
                data = response.read(MAX_DOWNLOAD + 1)
            break
        except urllib.error.HTTPError as problem:
            if problem.code == 404:
                raise Problem(f"{REPOSITORY} has no commit {commit} on GitHub: push it, then pin it") from problem
            if attempt == 2:
                raise Problem(f"couldn't download {url}: {problem}") from problem
        except OSError as problem:
            if attempt == 2:
                raise Problem(f"couldn't download {url}: {problem}") from problem
        time.sleep(2 * (attempt + 1))
    if len(data) > MAX_DOWNLOAD:
        raise Problem(f"{url} is larger than a source should be")
    # GitHub puts everything under a folder named for the repository and commit.
    return read_tar(data, strip=1)


def read_tar(data: bytes, strip: int) -> dict[str, bytes]:
    files = {}
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:*") as archive:
        for member in archive.getmembers():
            parts = member.name.split("/")[strip:]
            if member.isfile() and parts and parts[0] in ("packages", "assets"):
                files["/".join(parts)] = archive.extractfile(member).read()
    return files


def upstream(folder: pathlib.Path | None, commit: str) -> dict[str, bytes]:
    if commit and not COMMIT.match(commit):
        raise Problem(f"{commit!r} is not a full commit id (40 hex digits)")
    if folder:
        return read_commit(folder, commit) if commit else read_tree(folder)
    if not commit:
        raise Problem("name a --commit, or a local clone with --from")
    return download(commit)


# ---------------------------------------------------------------------------------------------------------------
# which files a copy is made of
# ---------------------------------------------------------------------------------------------------------------

def as_json(files: dict[str, bytes], path: str) -> dict:
    if path not in files:
        raise Problem(f"{path} is missing")
    try:
        return json.loads(files[path].decode("utf-8"))
    except ValueError as problem:
        raise Problem(f"{path} is not JSON: {problem}") from problem


def pictures(manifest: dict, depiction: dict) -> list[str]:
    """Every picture a package names. They live on the source, beside the packages rather than inside them."""
    named = [manifest.get("icon")]
    for block in depiction.get("blocks", []):
        if block.get("type") == "hero":
            named.append(block.get("image"))
        if block.get("type") == "screenshots":
            named.extend(block.get("images", []))
    return [path for path in named if path]


def select(files: dict[str, bytes]) -> tuple[dict[str, bytes], dict[str, dict]]:
    """The files to copy, and each bundled package's manifest, from a read of folio-tweaks."""
    chosen: dict[str, bytes] = {}
    manifests: dict[str, dict] = {}
    for folder, package_id in BUNDLED.items():
        prefix = f"packages/{folder}/"
        manifest = as_json(files, prefix + "manifest.json")
        if manifest.get("id") != package_id:
            raise Problem(f"{prefix}manifest.json says {manifest.get('id')}, but {folder} is {package_id}")
        depiction = as_json(files, prefix + str(manifest.get("depiction", "depiction.json")))
        manifests[folder] = manifest
        for path in [p for p in files if p.startswith(prefix)] + pictures(manifest, depiction):
            if not SAFE_PATH.match(path) or not path.startswith(("packages/", "assets/")):
                raise Problem(f"{folder}: {path!r} is not a path inside the source")
            if path not in files:
                raise Problem(f"{folder}: {path} is named but not in {REPOSITORY}")
            chosen[path] = files[path]
    return chosen, manifests


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def index_with(index: dict, manifests: dict[str, dict]) -> dict:
    """index.json with the bundled packages' entries rewritten from their manifests. Everything else stays."""
    wanted = {m["id"]: m for m in manifests.values()}
    entries = []
    for entry in index["packages"]:
        manifest = wanted.pop(entry["id"], None)
        if manifest is None:
            entries.append(entry)
            continue
        embedded = {k: v for k, v in manifest.items() if k != "$schema"}
        entries.append({**entry, "version": manifest["version"], "manifest": embedded})
    if wanted:
        raise Problem(f"docs/sdk/source/index.json doesn't list {', '.join(wanted)}: add the entry's place first")
    return {**index, "packages": entries}


def write_json(path: pathlib.Path, value: dict) -> None:
    path.write_bytes((json.dumps(value, indent=2, ensure_ascii=False) + "\n").encode("utf-8"))


# ---------------------------------------------------------------------------------------------------------------
# the two commands
# ---------------------------------------------------------------------------------------------------------------

def load_pin(pin_path: pathlib.Path) -> dict:
    try:
        return json.loads(pin_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as problem:
        raise Problem(f"can't read {pin_path.name}: {problem}") from problem


def update(files: dict[str, bytes], commit: str, source: pathlib.Path = SOURCE, pin_path: pathlib.Path = PIN) -> dict:
    chosen, manifests = select(files)
    old = load_pin(pin_path).get("files", {}) if pin_path.is_file() else {}
    index_path = source / "index.json"
    index = index_with(json.loads(index_path.read_text(encoding="utf-8")), manifests)

    # A file the last copy had and this one doesn't leaves with it, as does anything extra in a copied folder.
    stale = {path for path in old if path not in chosen}
    for folder in BUNDLED:
        for path in (source / "packages" / folder).rglob("*"):
            if path.is_file() and path.relative_to(source).as_posix() not in chosen:
                stale.add(path.relative_to(source).as_posix())
    for path in stale:
        if SAFE_PATH.match(path):
            (source / path).unlink(missing_ok=True)
    for path, data in chosen.items():
        target = source / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
    write_json(index_path, index)

    pin = {
        "repository": REPOSITORY,
        "commit": commit,
        "packages": {m["id"]: m["version"] for m in manifests.values()},
        "files": {path: digest(data) for path, data in sorted(chosen.items())},
    }
    write_json(pin_path, pin)
    return pin


def check(source: pathlib.Path = SOURCE, pin_path: pathlib.Path = PIN) -> list[str]:
    """What is wrong with the copies, by the pin alone. Empty when nothing is."""
    pin = load_pin(pin_path)
    problems = []
    if pin.get("repository") != REPOSITORY:
        problems.append(f"the pin names {pin.get('repository')}, not {REPOSITORY}")
    listed = pin.get("files", {})
    for path, expected in listed.items():
        target = source / path
        if not SAFE_PATH.match(path):
            problems.append(f"the pin lists {path!r}, which is not a path inside the source")
        elif not target.is_file():
            problems.append(f"{path} is pinned but missing")
        elif digest(target.read_bytes()) != expected:
            problems.append(f"{path} differs from the pinned copy: change it in {REPOSITORY}, then run `update`")
    index = {e["id"]: e for e in json.loads((source / "index.json").read_text(encoding="utf-8"))["packages"]}
    for folder, package_id in BUNDLED.items():
        for path in sorted((source / "packages" / folder).rglob("*")):
            name = path.relative_to(source).as_posix()
            if path.is_file() and name not in listed:
                problems.append(f"{name} is not in the pin: add it in {REPOSITORY}, then run `update`")
        version = pin.get("packages", {}).get(package_id)
        entry = index.get(package_id)
        manifest_path = source / "packages" / folder / "manifest.json"
        if version is None:
            problems.append(f"the pin doesn't name {package_id}")
        elif entry is None or not manifest_path.is_file():
            problems.append(f"{package_id} isn't in docs/sdk/source")
        else:
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
            embedded = {k: v for k, v in manifest.items() if k != "$schema"}
            if manifest.get("version") != version:
                problems.append(f"{package_id} is {manifest.get('version')} here but pinned at {version}")
            if entry.get("version") != version or entry.get("manifest") != embedded:
                problems.append(f"index.json's entry for {package_id} doesn't match its manifest: run `update`")
    return problems


def check_upstream(folder: pathlib.Path | None, pin_path: pathlib.Path = PIN) -> list[str]:
    """Whether the pin says what folio-tweaks holds at the pinned commit."""
    pin = load_pin(pin_path)
    commit = pin.get("commit", "")
    if not commit and not folder:
        return [f"the pin names no commit: merge the change in {REPOSITORY}, then `update --commit <sha>`"]
    chosen, manifests = select(upstream(folder, commit))
    problems = []
    actual = {path: digest(data) for path, data in chosen.items()}
    listed = pin.get("files", {})
    for path in sorted(set(actual) | set(listed)):
        if actual.get(path) != listed.get(path):
            problems.append(f"{path}: the pin and {REPOSITORY} at {commit[:12] or 'the working tree'} disagree")
    versions = {m["id"]: m["version"] for m in manifests.values()}
    if versions != pin.get("packages"):
        problems.append(f"package versions in the pin don't match {REPOSITORY}")
    return problems


def main() -> int:
    parser = argparse.ArgumentParser(description="Copy Folio's tweak packages from folio-tweaks at a pinned commit.")
    commands = parser.add_subparsers(dest="command", required=True)
    up = commands.add_parser("update", help="copy the packages and write the pin")
    up.add_argument("--commit", default="", help="the folio-tweaks commit, 40 hex digits")
    up.add_argument("--from", dest="folder", type=pathlib.Path, help="a local folio-tweaks clone")
    verify = commands.add_parser("check", help="check the copies against the pin")
    verify.add_argument("--upstream", action="store_true", help="also check the pin against folio-tweaks")
    verify.add_argument("--from", dest="folder", type=pathlib.Path, help="a local folio-tweaks clone")
    args = parser.parse_args()
    try:
        if args.command == "update":
            pin = update(upstream(args.folder, args.commit), args.commit)
            for package_id, version in pin["packages"].items():
                print(f"{package_id} {version}")
            print(f"{len(pin['files'])} files copied" + ("" if args.commit else "; no commit pinned yet"))
            return 0
        problems = check()
        if args.upstream:
            problems += check_upstream(args.folder)
    except Problem as problem:
        problems = [str(problem)]
    for message in problems:
        print(f"  ✗ {message}")
    print("bundled tweaks: " + (f"{len(problems)} problem(s)" if problems else "match the pin"))
    return 1 if problems else 0


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    sys.exit(main())
