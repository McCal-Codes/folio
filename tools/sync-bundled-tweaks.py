#!/usr/bin/env python3
"""Copies Folio's bundled tweak packages from their own repository into docs/sdk/source, at a pinned commit.

folio-tweaks is where a tweak package is written: its manifest, page, changelog, pictures and what it switches on.
Folio bundles a copy so the Market works with no network. This script makes that copy and checks nobody edited it here.

    python3 tools/sync-bundled-tweaks.py update --commit <sha>              from GitHub
    python3 tools/sync-bundled-tweaks.py update --commit <sha> --from DIR   from a local folio-tweaks clone, at that commit
    python3 tools/sync-bundled-tweaks.py update --from DIR                  from a clone's working tree (leaves no commit
                                                                            in the pin, which CI refuses)
    python3 tools/sync-bundled-tweaks.py check                              the copies match the pin; no network
    python3 tools/sync-bundled-tweaks.py check --upstream [--from DIR]      and the pin matches folio-tweaks

A package is bundled when docs/sdk/source/index.json lists its id and the tweak repository has a folder for it, so
there is no list of packages here. `docs/sdk/tweaks.pin.json` names the repository (the one setting) and records the
commit, each package's version and the SHA-256 of every copied file. Everything else in docs/sdk/source is Folio's own
and is left alone.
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

COMMIT = re.compile(r"[0-9a-f]{40}\Z")
SAFE_PATH = re.compile(r"(?!/)(?!.*\.\.)[A-Za-z0-9._/-]+\Z")
REPOSITORY_NAME = re.compile(r"[A-Za-z0-9_-][A-Za-z0-9._-]*/[A-Za-z0-9_-][A-Za-z0-9._-]*\Z")
MANIFEST = re.compile(r"packages/([A-Za-z0-9._-]+)/manifest\.json\Z")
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


def download(repository: str, commit: str) -> dict[str, bytes]:
    """packages/ and assets/ of [commit] on GitHub. Read in memory: nothing downloaded is written or run."""
    url = f"https://codeload.github.com/{repository}/tar.gz/{commit}"
    for attempt in range(3):
        try:
            with urllib.request.urlopen(url, timeout=30) as response:
                data = response.read(MAX_DOWNLOAD + 1)
            break
        except urllib.error.HTTPError as problem:
            if problem.code == 404:
                raise Problem(f"{repository} has no commit {commit} on GitHub: push it, then pin it") from problem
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


def upstream(folder: pathlib.Path | None, commit: str, repository: str) -> dict[str, bytes]:
    if commit and not COMMIT.match(commit):
        raise Problem(f"{commit!r} is not a full commit id (40 hex digits)")
    if folder:
        return read_commit(folder, commit) if commit else read_tree(folder)
    if not commit:
        raise Problem("name a --commit, or a local clone with --from")
    return download(repository, commit)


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


def select(files: dict[str, bytes], index: dict, pinned=()) -> tuple[dict[str, bytes], dict[str, dict]]:
    """The files to copy, and each bundled package's manifest by folder, from a read of the tweak repository.

    A package is bundled when [index] lists its id. One that is [pinned] and still listed must still be there.
    """
    order = [entry["id"] for entry in index["packages"]]
    found: dict[str, tuple[str, dict]] = {}
    for path in sorted(files):
        match = MANIFEST.match(path)
        if not match:
            continue
        manifest = as_json(files, path)
        package_id = manifest.get("id")
        if package_id in order:
            if package_id in found:
                raise Problem(f"{package_id} is in both packages/{found[package_id][0]} and packages/{match[1]}")
            found[package_id] = (match[1], manifest)
    missing = sorted((set(pinned) & set(order)) - set(found))
    if missing:
        raise Problem(f"{', '.join(missing)}: pinned and listed in the index, but the tweak repository no longer has it")
    if not found:
        raise Problem("the tweak repository has none of the packages the index lists")

    chosen: dict[str, bytes] = {}
    manifests: dict[str, dict] = {}
    for package_id in sorted(found, key=order.index):
        folder, manifest = found[package_id]
        prefix = f"packages/{folder}/"
        depiction = as_json(files, prefix + str(manifest.get("depiction", "depiction.json")))
        manifests[folder] = manifest
        for path in [p for p in files if p.startswith(prefix)] + pictures(manifest, depiction):
            if not SAFE_PATH.match(path) or not path.startswith(("packages/", "assets/")):
                raise Problem(f"{folder}: {path!r} is not a path inside the source")
            if path not in files:
                raise Problem(f"{folder}: {path} is named but not in the tweak repository")
            chosen[path] = files[path]
    return chosen, manifests


def folders_of(paths) -> set[str]:
    """The package folders that [paths] reach into."""
    return {path.split("/")[1] for path in paths if SAFE_PATH.match(path) and re.match(r"packages/[^/]+/.", path)}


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


def repository_of(pin: dict) -> str:
    name = str(pin.get("repository", ""))
    if not REPOSITORY_NAME.match(name):
        raise Problem(f"the pin's \"repository\" should be owner/name, not {name!r}")
    return name


def load_index(source: pathlib.Path) -> dict:
    return json.loads((source / "index.json").read_text(encoding="utf-8"))


def update(files: dict[str, bytes], commit: str, source: pathlib.Path = SOURCE, pin_path: pathlib.Path = PIN) -> dict:
    previous = load_pin(pin_path)
    repository = repository_of(previous)
    before = load_index(source)
    chosen, manifests = select(files, before, previous.get("packages", {}))
    old = previous.get("files", {})
    index_path = source / "index.json"
    index = index_with(before, manifests)

    # A file the last copy had and this one doesn't leaves with it, as does anything extra in a copied folder.
    stale = {path for path in old if path not in chosen}
    for folder in folders_of(old) | set(manifests):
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
        "repository": repository,
        "commit": commit,
        "packages": {m["id"]: m["version"] for m in manifests.values()},
        "files": {path: digest(data) for path, data in sorted(chosen.items())},
    }
    write_json(pin_path, pin)
    return pin


def check(source: pathlib.Path = SOURCE, pin_path: pathlib.Path = PIN) -> list[str]:
    """What is wrong with the copies, by the pin alone. Empty when nothing is."""
    pin = load_pin(pin_path)
    repository = repository_of(pin)
    problems = []
    listed = pin.get("files", {})
    for path, expected in listed.items():
        target = source / path
        if not SAFE_PATH.match(path):
            problems.append(f"the pin lists {path!r}, which is not a path inside the source")
        elif not target.is_file():
            problems.append(f"{path} is pinned but missing")
        elif digest(target.read_bytes()) != expected:
            problems.append(f"{path} differs from the pinned copy: change it in {repository}, then run `update`")
    index = {e["id"]: e for e in load_index(source)["packages"]}
    versions = pin.get("packages", {})
    if not versions:
        problems.append("the pin names no packages")
    copied = set()
    for folder in sorted(folders_of(listed)):
        for path in sorted((source / "packages" / folder).rglob("*")):
            name = path.relative_to(source).as_posix()
            if path.is_file() and name not in listed:
                problems.append(f"{name} is not in the pin: add it in {repository}, then run `update`")
        manifest_path = source / "packages" / folder / "manifest.json"
        if not manifest_path.is_file():
            problems.append(f"packages/{folder} has no manifest.json")
            continue
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        package_id = manifest.get("id")
        copied.add(package_id)
        version = versions.get(package_id)
        entry = index.get(package_id)
        embedded = {k: v for k, v in manifest.items() if k != "$schema"}
        if version is None:
            problems.append(f"the pin doesn't name {package_id}")
        elif entry is None:
            problems.append(f"{package_id} isn't in docs/sdk/source/index.json")
        else:
            if manifest.get("version") != version:
                problems.append(f"{package_id} is {manifest.get('version')} here but pinned at {version}")
            if entry.get("version") != version or entry.get("manifest") != embedded:
                problems.append(f"index.json's entry for {package_id} doesn't match its manifest: run `update`")
    for package_id in sorted(set(versions) - copied):
        problems.append(f"{package_id} is pinned but has no copy in docs/sdk/source")
    return problems


def check_upstream(folder: pathlib.Path | None, pin_path: pathlib.Path = PIN,
                   source: pathlib.Path = SOURCE) -> list[str]:
    """Whether the pin says what the tweak repository holds at the pinned commit."""
    pin = load_pin(pin_path)
    repository = repository_of(pin)
    commit = pin.get("commit", "")
    if not commit and not folder:
        return [f"the pin names no commit: merge the change in {repository}, then `update --commit <sha>`"]
    chosen, manifests = select(upstream(folder, commit, repository), load_index(source), pin.get("packages", {}))
    problems = []
    actual = {path: digest(data) for path, data in chosen.items()}
    listed = pin.get("files", {})
    for path in sorted(set(actual) | set(listed)):
        if actual.get(path) != listed.get(path):
            problems.append(f"{path}: the pin and {repository} at {commit[:12] or 'the working tree'} disagree")
    versions = {m["id"]: m["version"] for m in manifests.values()}
    if versions != pin.get("packages"):
        problems.append(f"package versions in the pin don't match {repository}")
    return problems


def main() -> int:
    parser = argparse.ArgumentParser(description="Copy Folio's bundled tweak packages at a pinned commit.")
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
            pin = update(upstream(args.folder, args.commit, repository_of(load_pin(PIN))), args.commit)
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
