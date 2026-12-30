#!/usr/bin/env python3
"""folio-pkg — check a Folio package, or a whole source, before anyone installs from it.

    tools/folio-pkg.py validate docs/sdk/source      a source: its index and every package in it
    tools/folio-pkg.py validate path/to/package      one package folder
    tools/folio-pkg.py validate thing.foliopkg       a packed one

It checks three kinds of thing:

* **The schemas.** Every file is validated against `docs/sdk/schema/v1`, which is the contract.
* **What the schemas can't see.** That the index and the packages agree, that every picture a package names is
  actually there, that an externalApp has somewhere to install from, that a signed source's entry matches its index.
* **What a phone will have to do.** Sizes, entry counts and path rules, so a package that no phone would accept is
  caught here instead of there.

No dependencies: a person writing their first tweak should need python3 and nothing else. The schema validator covers
the subset the Folio schemas use, and refuses to run if a schema starts using a keyword it doesn't know - it must
never pass something by ignoring a rule.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import pathlib
import re
import struct
import sys
import time
import zipfile

def _schema_dir() -> pathlib.Path:
    """Where the schemas are: a source repository keeps a copy, Folio's own repository has the originals."""
    here = pathlib.Path(__file__).resolve().parent
    candidates = [
        pathlib.Path(os.environ["FOLIO_SCHEMAS"]) if os.environ.get("FOLIO_SCHEMAS") else None,
        here.parent / "schema" / "v1",
        here.parent / "docs" / "sdk" / "schema" / "v1",
    ]
    for candidate in candidates:
        if candidate and (candidate / "manifest.schema.json").is_file():
            return candidate
    raise SystemExit(
        "folio-pkg: can't find the schemas. Keep a copy in schema/v1, or point FOLIO_SCHEMAS at one."
    )


SCHEMA_DIR = _schema_dir()


def _load_access() -> dict | None:
    """What access each capability needs (capability-access.json beside the schemas, ADR 0013). None in an older copy
    of the schemas, from before the file existed: then the fallback rule can't be checked and says so."""
    path = SCHEMA_DIR / "capability-access.json"
    return json.loads(path.read_text(encoding="utf-8")) if path.is_file() else None


ACCESS = _load_access()

# The extensions a source or a package may contain. Anything else is rejected on sight by the phone, so it is an
# error here. `.sig` and `.pub` belong to a source rather than a package.
PACKAGE_SUFFIXES = {".json", ".png", ".webp", ".jpg", ".jpeg", ".js"}
# A video is a file on a source's own host, named by a page and fetched when someone taps play. It never goes inside a
# .foliopkg, so PACKAGE_SUFFIXES stays as it was for every Folio that reads one.
SOURCE_SUFFIXES = PACKAGE_SUFFIXES | {".sig", ".pub", ".foliopkg", ".gif", ".mp4"}
# A page's pictures. A .gif may move, like an animated .webp; it is fetched from the source, never read from a package.
PICTURE_SUFFIXES = {".png", ".webp", ".jpg", ".jpeg", ".gif"}
# Read but refused (format-v1): no Folio installs a package of one. The app's list is PackageKind.reserved.
RESERVED_KINDS = ("settingsSchema", "script")

MAX_ZIP_COMPRESSED = 20 * 1024 * 1024
MAX_ZIP_UNCOMPRESSED = 50 * 1024 * 1024
MAX_ZIP_ENTRIES = 500
BIG_PICTURE = 1024 * 1024        # a warning: the store shows these before anything is installed
HUGE_PICTURE = 4 * 1024 * 1024   # an error: nobody should download this for a thumbnail
# What the phone holds a moving picture to (MarketImages.MAX_ANIMATION_BYTES); over it, it is shown as a still.
MAX_MOVING_PICTURE = 1_500_000
# What the phone holds a video to (MarketMedia.MAX_VIDEO_BYTES, Depiction.MAX_VIDEO_SECONDS). Over either, it won't play.
MAX_VIDEO_BYTES = 8 * 1024 * 1024
MAX_VIDEO_SECONDS = 30

VERSION_RE = re.compile(r"^\d+\.\d+\.\d+(-[A-Za-z0-9.]+)?$")


# ---------------------------------------------------------------------------------------------------------------
# a small JSON Schema validator: the subset the Folio schemas use, and nothing else
# ---------------------------------------------------------------------------------------------------------------

KNOWN_KEYWORDS = {
    "$schema", "$id", "$ref", "$defs", "definitions", "title", "description", "examples", "default",
    "type", "enum", "const", "required", "properties", "additionalProperties", "propertyNames",
    "maxProperties", "minProperties", "dependentRequired", "pattern", "minLength", "maxLength",
    "items", "minItems", "maxItems", "uniqueItems", "contains", "minimum", "maximum", "format",
    "allOf", "anyOf", "oneOf", "not", "if", "then", "else",
}

# The language-tag pattern the schemas use for translations (LocalizedText.TAG on the phone).
LANGUAGE_TAG = "^[a-z]{2,3}(-[A-Za-z0-9]{2,8})*$"

TYPES = {
    "object": dict, "array": list, "string": str, "boolean": bool,
    "number": (int, float), "integer": int, "null": type(None),
}


class SchemaSet:
    """The schemas, loaded once, with refs resolved against the folder they came from."""

    def __init__(self, folder: pathlib.Path):
        self.folder = folder
        self.by_name: dict[str, dict] = {}
        for path in sorted(folder.glob("*.schema.json")):
            schema = json.loads(path.read_text())
            self._check_keywords(schema, path.name)
            self.by_name[path.name] = schema

    # Which keywords hold schemas, so the walk knows where a schema stops and ordinary data begins: a
    # dependentRequired's keys are field names, not keywords, and an enum's values are just values.
    _SCHEMA_VALUED = ("items", "contains", "not", "if", "then", "else", "additionalProperties", "propertyNames")
    _SCHEMA_LISTS = ("allOf", "anyOf", "oneOf")
    _SCHEMA_MAPS = ("properties", "$defs", "definitions")

    def _check_keywords(self, node, where: str) -> None:
        """A schema using a keyword this validator ignores would pass files it should fail. Refuse instead."""
        if not isinstance(node, dict):
            return
        for key, value in node.items():
            if key not in KNOWN_KEYWORDS:
                raise SystemExit(
                    f"folio-pkg: {where} uses the schema keyword {key!r}, which this tool does not implement.\n"
                    f"Teach it that keyword before trusting it again."
                )
            if key in self._SCHEMA_MAPS and isinstance(value, dict):
                for sub in value.values():
                    self._check_keywords(sub, where)
            elif key in self._SCHEMA_LISTS and isinstance(value, list):
                for sub in value:
                    self._check_keywords(sub, where)
            elif key in self._SCHEMA_VALUED:
                self._check_keywords(value, where)

    def get(self, name: str) -> dict:
        if name not in self.by_name:
            raise SystemExit(f"folio-pkg: no schema called {name} in {self.folder}")
        return self.by_name[name]

    def resolve(self, ref: str, current: dict) -> dict:
        if ref.startswith("#/"):
            node = current
            for part in ref[2:].split("/"):
                node = node[part]
            return node
        return self.get(ref)

    def validate(self, instance, schema: dict, where: str, root: dict | None = None) -> list[str]:
        """Returns a list of problems, each one a sentence about a place in the file."""
        root = root or schema
        out: list[str] = []
        if "$ref" in schema:
            target = self.resolve(schema["$ref"], root)
            new_root = target if not schema["$ref"].startswith("#/") else root
            return self.validate(instance, target, where, new_root)

        if "type" in schema:
            wanted = schema["type"] if isinstance(schema["type"], list) else [schema["type"]]
            # JSON has no separate boolean-as-number, and a bool is an int in Python: keep them apart.
            ok = any(
                isinstance(instance, TYPES[name]) and not (name != "boolean" and isinstance(instance, bool))
                for name in wanted
            )
            if not ok:
                return [f"{where}: expected {' or '.join(wanted)}, found {_name_of(instance)}"]

        if "const" in schema and instance != schema["const"]:
            out.append(f"{where}: must be {schema['const']!r}")
        if "enum" in schema and instance not in schema["enum"]:
            out.append(f"{where}: {instance!r} is not one of {', '.join(map(str, schema['enum']))}")

        if isinstance(instance, str):
            # Python's `$` also matches before a trailing newline; the phone's `\z` doesn't, so neither does this.
            if "pattern" in schema and not re.search(schema["pattern"].replace("$", r"\Z"), instance):
                out.append(f"{where}: {instance!r} does not match {schema['pattern']}")
            if "minLength" in schema and len(instance) < schema["minLength"]:
                out.append(f"{where}: shorter than {schema['minLength']} characters")
            if "maxLength" in schema and len(instance) > schema["maxLength"]:
                out.append(f"{where}: longer than {schema['maxLength']} characters")

        if isinstance(instance, (int, float)) and not isinstance(instance, bool):
            if "minimum" in schema and instance < schema["minimum"]:
                out.append(f"{where}: below {schema['minimum']}")
            if "maximum" in schema and instance > schema["maximum"]:
                out.append(f"{where}: above {schema['maximum']}")

        if isinstance(instance, list):
            if "minItems" in schema and len(instance) < schema["minItems"]:
                out.append(f"{where}: needs at least {schema['minItems']} item(s)")
            if "maxItems" in schema and len(instance) > schema["maxItems"]:
                out.append(f"{where}: more than {schema['maxItems']} items")
            if schema.get("uniqueItems") and _has_duplicates(instance):
                out.append(f"{where}: repeats an item")
            if "items" in schema:
                for i, item in enumerate(instance):
                    out += self.validate(item, schema["items"], f"{where}[{i}]", root)
            if "contains" in schema and not any(
                not self.validate(item, schema["contains"], where, root) for item in instance
            ):
                out.append(f"{where}: nothing in this list is what it needs to contain")

        if isinstance(instance, dict):
            for key in schema.get("required", []):
                if key not in instance:
                    out.append(f"{where}: missing {key}")
            properties = schema.get("properties", {})
            for key, value in instance.items():
                if key in properties:
                    out += self.validate(value, properties[key], f"{where}.{key}", root)
                elif schema.get("additionalProperties") is False:
                    out.append(f"{where}: {key} is not a field this file may have")
                elif isinstance(schema.get("additionalProperties"), dict):
                    out += self.validate(value, schema["additionalProperties"], f"{where}.{key}", root)
                if "propertyNames" in schema:
                    out += self.validate(key, schema["propertyNames"], f"{where}: the name {key!r}", root)
            # Not a schema rule: the phone matches language tags without case (LocalizedText), so it refuses text with
            # two keys like pt-BR and pt-br, which the schema alone lets through.
            if schema.get("propertyNames", {}).get("pattern") == LANGUAGE_TAG:
                seen: dict[str, str] = {}
                for key in instance:
                    if key.lower() in seen:
                        out.append(f"{where}: {key!r} and {seen[key.lower()]!r} are the same language")
                    seen.setdefault(key.lower(), key)
            if "maxProperties" in schema and len(instance) > schema["maxProperties"]:
                out.append(f"{where}: more than {schema['maxProperties']} entries")
            if "minProperties" in schema and len(instance) < schema["minProperties"]:
                out.append(f"{where}: fewer than {schema['minProperties']} entries")
            for key, others in schema.get("dependentRequired", {}).items():
                if key in instance:
                    for other in others:
                        if other not in instance:
                            out.append(f"{where}: {key} also needs {other}")

        for sub in schema.get("allOf", []):
            out += self.validate(instance, sub, where, root)
        if "anyOf" in schema and not any(not self.validate(instance, sub, where, root) for sub in schema["anyOf"]):
            out.append(f"{where}: does not match any of the allowed shapes")
        if "oneOf" in schema:
            matches = sum(1 for sub in schema["oneOf"] if not self.validate(instance, sub, where, root))
            if matches != 1:
                out.append(
                    f"{where}: matches {matches} of the allowed shapes, and should match exactly one"
                )
        if "not" in schema and not self.validate(instance, schema["not"], where, root):
            out.append(f"{where}: is a shape this file may not have")
        if "if" in schema:
            branch = "then" if not self.validate(instance, schema["if"], where, root) else "else"
            if branch in schema:
                out += self.validate(instance, schema[branch], where, root)
        return out


def _name_of(value) -> str:
    if value is None:
        return "null"
    if isinstance(value, bool):
        return "a boolean"
    if isinstance(value, str):
        return "a string"
    if isinstance(value, (int, float)):
        return "a number"
    if isinstance(value, list):
        return "a list"
    return "an object"


def _has_duplicates(items: list) -> bool:
    seen: list = []
    for item in items:
        if item in seen:
            return True
        seen.append(item)
    return False


# ---------------------------------------------------------------------------------------------------------------
# what was found
# ---------------------------------------------------------------------------------------------------------------

class Report:
    def __init__(self) -> None:
        self.errors: list[str] = []
        self.warnings: list[str] = []
        self.notes: list[str] = []

    def error(self, message: str) -> None:
        self.errors.append(message)

    def warn(self, message: str) -> None:
        self.warnings.append(message)

    def note(self, message: str) -> None:
        self.notes.append(message)

    def print(self, subject: str, counted: str, strict: bool) -> int:
        for message in self.errors:
            print(f"  ✗ {message}")
        for message in self.warnings:
            print(f"  ! {message}")
        for message in self.notes:
            print(f"  · {message}")
        parts = [counted]
        parts.append(f"{len(self.errors)} error" + ("" if len(self.errors) == 1 else "s"))
        parts.append(f"{len(self.warnings)} warning" + ("" if len(self.warnings) == 1 else "s"))
        print(f"{subject}: " + ", ".join(parts))
        if self.errors:
            return 1
        return 1 if strict and self.warnings else 0


# ---------------------------------------------------------------------------------------------------------------
# the checks
# ---------------------------------------------------------------------------------------------------------------

PACKAGE_NAME_RE = re.compile(r"(?!/)(?!.*\.\.)[A-Za-z0-9._/-]+")


def load_json(path: pathlib.Path, report: Report, where: str) -> dict | None:
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
    except FileNotFoundError:
        report.error(f"{where}: missing")
        return None
    except UnicodeDecodeError:
        report.error(f"{where}: not UTF-8 text")
        return None
    except json.JSONDecodeError as problem:
        report.error(f"{where}: not valid JSON - {problem.msg} on line {problem.lineno}")
        return None
    if not isinstance(value, dict):
        report.error(f"{where}: must be a JSON object")
        return None
    return value


def inside(root: pathlib.Path, named: str, report: Report, where: str) -> pathlib.Path | None:
    """[named] under [root], or None (reported) when it points anywhere else: a source is read, never the disk."""
    if isinstance(named, str):
        path = (root / named).resolve()
        if path.is_relative_to(root.resolve()):
            return path
    report.error(f"{where}: {named!r} points outside the source")
    return None


def is_moving(picture: pathlib.Path) -> bool:
    """Whether a picture may move: a GIF, or a WebP whose header sets the animation flag (MarketImages.isAnimated)."""
    head = picture.read_bytes()[:24]
    if head[:4] == b"GIF8":
        return True
    return head[:4] == b"RIFF" and head[8:12] == b"WEBP" and head[12:16] == b"VP8X" and len(head) > 20 and bool(head[20] & 0x02)


def check_picture(root: pathlib.Path, named: str, where: str, report: Report) -> None:
    """Pictures are relative paths on the source's own host, and a phone downloads them before installing anything."""
    if named.startswith("/") or named.startswith("http://") or named.startswith("https://"):
        report.error(f"{where}: {named} must be a path inside the source, not an address")
        return
    if ".." in pathlib.PurePosixPath(named).parts:
        report.error(f"{where}: {named} climbs out of the source")
        return
    suffix = pathlib.PurePosixPath(named).suffix.lower()
    if suffix not in PICTURE_SUFFIXES:
        report.error(f"{where}: {named} is not a picture Folio can show ({', '.join(sorted(PICTURE_SUFFIXES))})")
        return
    picture = root / named
    if not picture.is_file():
        report.error(f"{where}: {named} is named but not there")
        return
    size = picture.stat().st_size
    if size > MAX_MOVING_PICTURE and is_moving(picture):
        report.warn(f"{where}: {named} is {size // 1024} KB; over {MAX_MOVING_PICTURE // 1000} KB the phone shows a moving picture still")
    if size > HUGE_PICTURE:
        report.error(f"{where}: {named} is {size // 1024 // 1024} MB; the store shows this before anything is installed")
    elif size > BIG_PICTURE:
        report.warn(f"{where}: {named} is {size // 1024} KB; it is downloaded just to show the package")


def mp4_seconds(data: bytes) -> float | None:
    """The length in the file's movie header (mvhd), or None when there isn't one this can read."""
    at = data.find(b"mvhd")
    if at < 4 or len(data) < at + 24:
        return None
    version = data[at + 4]
    try:
        if version == 0:
            timescale, duration = struct.unpack(">II", data[at + 16:at + 24])
        else:
            timescale = struct.unpack(">I", data[at + 24:at + 28])[0]
            duration = struct.unpack(">Q", data[at + 28:at + 36])[0]
    except struct.error:
        return None
    return duration / timescale if timescale else None


def check_video(root: pathlib.Path, video: dict, where: str, report: Report) -> None:
    """A video on a page: a small H.264 .mp4 that is as long as the page says, with a poster that is a real picture."""
    named = video.get("video", "")
    check_picture(root, video.get("poster", ""), f"{where}: poster", report)
    if named.startswith(("/", "http://", "https://")) or ".." in pathlib.PurePosixPath(named).parts:
        report.error(f"{where}: {named} must be a path inside the source, not an address")
        return
    if pathlib.PurePosixPath(named).suffix.lower() != ".mp4":
        report.error(f"{where}: {named} is not an .mp4 file")
        return
    file = root / named
    if not file.is_file():
        report.error(f"{where}: {named} is named but not there")
        return
    data = file.read_bytes()
    if len(data) > MAX_VIDEO_BYTES:
        report.error(f"{where}: {named} is {len(data) // 1024} KB; Folio plays at most {MAX_VIDEO_BYTES // 1024 // 1024} MB")
    if b"avc1" not in data:
        report.error(f"{where}: {named} is not H.264 (no avc1 track); older phones cannot play anything else")
    if b"soun" in data:
        report.warn(f"{where}: {named} has a sound track; Folio plays it muted, so it only adds download size")
    length = mp4_seconds(data)
    if length is None:
        report.warn(f"{where}: {named}: could not read its length to check it against seconds")
    else:
        if length > MAX_VIDEO_SECONDS + 1:
            report.error(f"{where}: {named} runs {length:.0f} seconds; Folio plays at most {MAX_VIDEO_SECONDS}")
        elif abs(length - video.get("seconds", length)) > 1.5:
            report.error(f"{where}: {named} runs {length:.0f} seconds but the page says {video.get('seconds')}")


# What Folio clamps each channel's values to (PageEffectChannels.Channel), and what channels need from the manifest.
EFFECT_CHANNELS = {
    "rotationY": (-90, 90), "rotationZ": (-45, 45), "translateX": (-1, 1), "translateY": (0, 0.25), "scale": (0.6, 1),
}
CHANNELS_FEATURE = "tweaks.pageEffects.channels"
CHANNELS_SINCE = (0, 7, 0)
# The same for icons (IconEffect.Channel), and the most a column may lag.
ICON_CURVES = {
    "rotationZ": (-360, 360), "scale": (0.3, 1.2), "translateX": (-2, 2), "translateY": (-2, 2), "alpha": (0, 1),
}
ICON_REST = {"scale": 1, "alpha": 1}
ICONS_FEATURE = "tweaks.pageEffects.icons"
ICONS_SINCE = (0, 7, 0)
MAX_STAGGER = 0.6


def _is_number(value) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def check_effect(effect, where: str, report: Report, schemas: SchemaSet | None = None, manifest=None):
    """A page effect, as Folio reads it: the schema for its shape, then what a schema can't say. Out of range is
    clamped, so only a warning; anything Folio can't read at all, starting with an effect that isn't an object, is an
    error. With [manifest], channels also need tweaks.pageEffects.channels and minFolio 0.7.0, or an older Folio would
    install the effect and draw only its four numbers; icons need tweaks.pageEffects.icons and minFolio 0.7.0 the same
    way."""
    if not isinstance(effect, dict):
        report.error(f"{where}: must be a JSON object with maxRotation, pivot, shrink and cameraWidths")
        return
    if schemas is not None:
        for problem in schemas.validate(effect, schemas.get("effect.schema.json"), where):
            report.error(problem)
    for key, low, high in (("maxRotation", -90, 90), ("shrink", 0, 0.3), ("cameraWidths", 1.5, 4)):
        value = effect.get(key)
        if not _is_number(value):
            report.error(f"{where}: {key} must be a number")
        elif not low <= value <= high:
            report.warn(f"{where}: {key} {value} is outside {low} to {high}; Folio will clamp it")
    if effect.get("pivot") not in ("seam", "center"):
        report.error(f"{where}: pivot must be seam or center")
    if "channels" in effect:
        check_channels(effect["channels"], f"{where}: channels", report)
        check_since(manifest, CHANNELS_FEATURE, CHANNELS_SINCE, f"{where}: channels",
                    "or an older Folio would draw only the four numbers", report)
    if "icons" in effect:
        check_icons(effect["icons"], f"{where}: icons", report)
        check_since(manifest, ICONS_FEATURE, ICONS_SINCE, f"{where}: icons",
                    "or an older Folio would turn the page and leave the icons still", report)


def check_since(manifest, feature: str, since: tuple, what: str, why: str, report: Report):
    """A part of effect.json that an older Folio would skip needs its own capability and a minFolio that has it."""
    if not isinstance(manifest, dict):
        return
    requires = manifest.get("requires")
    features = requires.get("features") if isinstance(requires, dict) else None
    if not isinstance(features, list) or feature not in features:
        report.error(f"{what} need {feature} in requires.features, {why}")
    version = manifest.get("minFolio")
    if not isinstance(version, str) or not VERSION_RE.match(version) or \
            tuple(int(x) for x in version.split("-")[0].split(".")) < since:
        report.error(f"{what} need minFolio {'.'.join(map(str, since))} or later")


def check_curves(curves: dict, ranges: dict, rest: dict, at_rest: str, where: str, report: Report, edge: bool = False):
    """Keys in order, values inside what Folio clamps to, and no value at 0 that Folio would ignore. With [edge] (a
    page's channels), also a curve steep near a full page out."""
    for name, (low, high) in ranges.items():
        curve = curves.get(name)
        if not isinstance(curve, dict) or not isinstance(curve.get("keys"), list):
            continue
        last = None
        for i, key in enumerate(curve["keys"]):
            if not isinstance(key, dict):
                continue
            at, value = key.get("at"), key.get("value")
            if _is_number(at):
                if last is not None and at <= last:
                    report.error(f"{where}.{name}.keys[{i}]: at {at} must be after the key before it ({last})")
                last = at
            if _is_number(value) and not low <= value <= high:
                report.warn(f"{where}.{name}.keys[{i}]: value {value} is outside {low} to {high}; Folio will clamp it")
            if _is_number(at) and at == 0 and _is_number(value) and value != rest.get(name, 0):
                report.warn(f"{where}.{name}.keys[{i}]: {at_rest}, so {value} at 0 is ignored")
        check_one_way(curve, low, high, rest.get(name, 0), f"{where}.{name}", report, fade=name == "alpha")
        if edge:
            check_edge(curve, low, high, rest.get(name, 0), f"{where}.{name}", report)


# Folio bakes each curve to this many samples (PageEffectChannels.SAMPLES) from at most MAX_KEYS keys.
SAMPLES = 33
MAX_KEYS = 8
# Every curve is at rest within REST_ZONE of a settled page (PageEffectChannels.REST_ZONE, PagerFeel.OVERSHOOT); a page
# channel that moves more than EDGE_SWING of its range in the last REST_ZONE of a page is steep at the edge.
REST_ZONE = 0.08
EDGE_SWING = 0.25
EASES = {
    "linear": lambda t: t,
    "in": lambda t: t * t,
    "out": lambda t: 1 - (1 - t) * (1 - t),
    "inOut": lambda t: 2 * t * t if t < 0.5 else 1 - 2 * (1 - t) * (1 - t),
}


# Java's Double.valueOf, which Android's JSONObject.optDouble uses on a string: decimal or hexadecimal, an optional
# f or d suffix, surrounding control characters and spaces ignored. NaN and Infinity read but are dropped as not finite.
_JAVA_DECIMAL = re.compile(r"[+-]?(NaN|Infinity|(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?[fFdD]?)")
_JAVA_HEX = re.compile(r"([+-]?)0[xX]([0-9a-fA-F]+\.?[0-9a-fA-F]*|\.[0-9a-fA-F]+)[pP]([+-]?\d+)[fFdD]?")


def _float32(value: float) -> float:
    """Kotlin's toFloat(): the nearest 32-bit float, infinite past its range."""
    try:
        return struct.unpack("f", struct.pack("f", value))[0]
    except OverflowError:
        return math.copysign(math.inf, value)


def app_number(value):
    """A number as Folio's curve reader takes it (JSONObject.optDouble, then toFloat()): a JSON number, or a string
    Java reads as one ("0.5"). None for anything else, and for what isn't finite once it is a 32-bit float, which Folio
    drops too. A string number is still an error for the Market and the schema; this is only how Folio would draw it."""
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        try:
            number = float(value)
        except OverflowError:
            return None
    elif isinstance(value, str):
        text = value.strip("".join(chr(c) for c in range(33)))
        hexadecimal = _JAVA_HEX.fullmatch(text)
        if hexadecimal:
            sign, digits, exponent = hexadecimal.groups()
            try:
                number = float.fromhex(f"{sign}0x{digits}p{exponent}")
            except OverflowError:
                return None
        elif _JAVA_DECIMAL.fullmatch(text):
            number = float(text.rstrip("fFdD"))
        else:
            return None
    else:
        return None
    number = _float32(number)
    return number if math.isfinite(number) else None


def read_curve(curve, low, high):
    """The keys and ease Folio reads from one curve (PageEffectChannels.Curve.from): each key with two numbers Folio
    can read ([app_number]), at held to 0..1 and value to low..high, the first MAX_KEYS of those, sorted, a repeated at
    keeping its first value. Any ease that isn't one of Folio's names, a non-string included, is linear. None when no
    key is left, or the curve or its keys aren't an object and a list."""
    if not isinstance(curve, dict) or not isinstance(curve.get("keys"), list):
        return None
    keys = []
    for key in curve["keys"]:
        if not isinstance(key, dict):
            continue
        at, value = app_number(key.get("at")), app_number(key.get("value"))
        if at is not None and value is not None:
            keys.append((min(max(at, 0.0), 1.0), _float32(min(max(value, low), high))))
    keys = keys[:MAX_KEYS]
    keys.sort(key=lambda k: k[0])
    seen, unique = set(), []
    for at, value in keys:
        if at not in seen:
            seen.add(at)
            unique.append((at, value))
    if not unique:
        return None
    ease = curve.get("ease")
    return unique, ease if isinstance(ease, str) and ease in EASES else "linear"


def bake(curve: dict, low, high, identity) -> list:
    """The curve as Folio draws it, written as it is: read as Folio reads it ([read_curve]), eased, rest at 0,
    SAMPLES floats (PageEffectChannels.Curve.bake). Empty when Folio would read no key."""
    read = read_curve(curve, low, high)
    if read is None:
        return []
    unique, name = read
    ease = EASES[name]

    def value_at(x):
        from_at, from_value = 0, identity
        for at, value in unique:
            if at <= 0:
                continue  # rest at 0, whatever the key says
            if x <= at:
                return from_value + (value - from_value) * ease((x - from_at) / (at - from_at))
            from_at, from_value = at, value
        return from_value

    return [identity] + [value_at(i / (SAMPLES - 1)) for i in range(1, SAMPLES)]


def one_way(table: list, identity) -> list:
    """The same table held to one direction from rest toward its last value (PageEffectChannels.oneWay)."""
    toward = table[-1] - identity
    if abs(toward) < 1e-6:
        return [identity] * len(table)
    sign = 1 if toward > 0 else -1
    farthest, held = 0, []
    for value in table:
        farthest = max(farthest, (value - identity) * sign)
        held.append(identity + sign * farthest)
    return held


def check_one_way(curve: dict, low, high, identity, where: str, report: Report, fade: bool = False):
    """A curve whose baked samples (eased, as Folio draws them, not just its keys) turn back toward rest or cross
    back past it as the page moves out can pulse or flash (WCAG 2.3.1). Folio holds it one way until the person turns
    the effect on from a warning (PageEffectChannels.Curve.oscillates). Say so once per curve."""
    written = bake(curve, low, high, identity)
    if not written:
        return
    held = one_way(written, identity)
    tolerance = (high - low) * 1e-4  # PageEffectChannels.OSCILLATION_TOLERANCE
    turn = next((i for i in range(len(written)) if abs(written[i] - held[i]) > tolerance), None)
    if turn is None:
        return
    how = "fades and comes back up" if fade else "turns back as the page moves out"
    report.warn(f"{where}: {how} (from {(turn - 1) / (SAMPLES - 1):.2f} of a page), so this effect can pulse or flash; "
                f"Folio will warn people before turning it on, and until then holds the curve one way")


def edge_swing(table: list, low, high) -> float:
    """The share of the range a baked curve spans in the last REST_ZONE of a page: from the value a page REST_ZONE
    short of a full page out draws (pageReach, blended between samples) to every sample after it
    (PageEffectChannels.Curve.edgeSwing)."""
    start = (1 - 2 * REST_ZONE) / (1 - REST_ZONE)  # pageReach at 1 - REST_ZONE
    scaled = start * (SAMPLES - 1)
    index = int(scaled)
    first = table[index] + (table[index + 1] - table[index]) * (scaled - index)
    values = [first] + table[index + 1:]
    return (max(values) - min(values)) / max(high - low, 1e-6)


def check_edge(curve: dict, low, high, identity, where: str, report: Report):
    """A page's channels are not held near a full page out (pageReach), so a curve that moves more than EDGE_SWING of
    its range in the last REST_ZONE of a page moves the thin strip of the next page sharply as a swipe lands, once out
    and back. One way, so not a pulse; Flipbook notes it beside the effect (PageEffectChannels.steepAtEdge)."""
    written = bake(curve, low, high, identity)
    if not written:
        return
    swing = edge_swing(written, low, high)
    if swing > EDGE_SWING:
        report.warn(f"{where}: moves {swing:.0%} of its range in the last {REST_ZONE} of a page, steep at the edge; the "
                    f"thin strip of the next page changes that sharply as a swipe lands, and Flipbook says so")


def check_icons(icons, where: str, report: Report):
    """The values in an icons object: what the schema can't say. Shapes are the schema's to report."""
    if not isinstance(icons, dict):
        return
    check_curves(icons, ICON_CURVES, ICON_REST, "an icon on a settled page is always drawn at rest", where, report)
    stagger = icons.get("stagger")
    if _is_number(stagger) and not 0 <= stagger <= MAX_STAGGER:
        report.warn(f"{where}.stagger: {stagger} is outside 0 to {MAX_STAGGER}; Folio will clamp it")


def check_channels(channels, where: str, report: Report):
    """The values in a channels object: what the schema can't say. Shapes are the schema's to report."""
    if not isinstance(channels, dict):
        return
    check_curves(channels, EFFECT_CHANNELS, {"scale": 1}, "a settled page is always drawn at rest", where, report,
                 edge=True)
    pivot_x, pivot_y = channels.get("pivotX"), channels.get("pivotY")
    if _is_number(pivot_x) and not 0 <= pivot_x <= 1:
        report.warn(f"{where}.pivotX: {pivot_x} is outside 0 to 1; Folio will clamp it")
    if _is_number(pivot_y) and not 0 <= pivot_y <= 2:
        report.warn(f"{where}.pivotY: {pivot_y} is outside 0 to 2; Folio will clamp it")


def check_reserved_kinds(kinds, where: str, report: Report):
    """Folio refuses a package of a reserved kind and won't install it, so a source mustn't offer one, as a folder
    or packed. A kind that isn't a list is the schema's to report."""
    if not isinstance(kinds, list):
        return
    for kind in RESERVED_KINDS:
        if kind in kinds:
            report.error(f"{where}: kind {kind} is reserved; Folio refuses a package of it and won't install it")


FOLIO_ID = "com.mccal.folio"
# Folio's own app ids. No package may use one: a source listing one is claiming to be Folio (format-v1.md, Folio as a package).
FOLIO_RESERVED_IDS = {FOLIO_ID, FOLIO_ID + ".dev", FOLIO_ID + ".profile"}
# Capabilities that Folio 0.7.0 beta 8 and older don't know. A package that depends on com.mccal.folio requires one, so
# those builds read the manifest as needing a newer Folio rather than as needing a package called com.mccal.folio.
SINCE_BETA_9 = {"tweaks.standby2.quietStart", "link.homeSnapshot"}
FOLIO_BETA_RE = re.compile(r"~beta(?!\.\d+(?:$|[^0-9]))")


def check_folio_core(manifest: dict, where: str, report: Report):
    """Folio as a package (0.7.0 beta 9): its ids are reserved, a beta is spelled ~beta.N, and a package that depends on
    Folio also requires a capability beta 8 doesn't know, until beta 8 no longer matters."""
    if manifest.get("id") in FOLIO_RESERVED_IDS:
        report.error(f"{where}: {manifest['id']} is Folio's own id, so no package can use it")
    on_folio = []
    for field in ("depends", "conflicts", "breaks"):
        for relation in manifest.get(field) or []:
            if not isinstance(relation, str) or relation.split(" ")[0] != FOLIO_ID:
                continue
            if field == "depends":
                on_folio.append(relation)
            if FOLIO_BETA_RE.search(relation):
                report.error(f"{where}: {field} {relation!r}: write a Folio beta as ~beta.N, like 0.7.0~beta.9")
    if not on_folio:
        return
    requires = manifest.get("requires")
    features = requires.get("features") if isinstance(requires, dict) else None
    if not isinstance(features, list) or not SINCE_BETA_9.intersection(features):
        report.error(f"{where}: depends on {FOLIO_ID}, so it also needs one of {', '.join(sorted(SINCE_BETA_9))} in "
                     f"requires.features, or Folio 0.7.0 beta 8 and older would look for a package called {FOLIO_ID}")


LIMIT_FIELDS = ("minSdk", "maxSdk", "maxFolio", "slot", "breaks")
LIMITS_SINCE = (0, 7, 0)
# The app refuses a package with a slot on every path (CompatCheck.Slot), so a source mustn't publish one.
SLOT_UNSUPPORTED = "slot is not supported: it is reserved for exclusive-slot switching; Folio 0.7.0 refuses packages that use it"


def check_limits(manifest: dict, where: str, report: Report):
    """ADR 0013's fields, the rules a schema can't state. An older Folio skips a field it doesn't know, so a package
    that uses one of these must need a Folio that reads them, or an older one would install it while ignoring its
    limits. Shapes are the schema's to report; this only looks at values that are already the right type."""
    check_folio_core(manifest, where, report)
    used = [field for field in LIMIT_FIELDS if field in manifest]
    version = manifest.get("minFolio")
    if used and isinstance(version, str) and VERSION_RE.match(version):
        if tuple(int(x) for x in version.split("-")[0].split(".")) < LIMITS_SINCE:
            report.error(f"{where}: {', '.join(used)} need minFolio 0.7.0 or later, or an older Folio would skip them")
    low, high = manifest.get("minSdk"), manifest.get("maxSdk")
    if isinstance(low, int) and isinstance(high, int) and low > high:
        report.error(f"{where}: minSdk {low} is above maxSdk {high}")
    if "slot" in manifest:
        report.error(f"{where}: {SLOT_UNSUPPORTED}")
    newest = manifest.get("maxFolio")
    if isinstance(newest, str) and isinstance(version, str) and VERSION_RE.match(version) and re.match(r"^\d+\.\d+$", newest):
        if tuple(int(x) for x in newest.split(".")) < tuple(int(x) for x in version.split("-")[0].split(".")[:2]):
            report.error(f"{where}: maxFolio {newest} is older than minFolio {version}")


def package_access(features, access: dict) -> str:
    """The access a package with these features needs: the most any of them needs, and "standard" for none."""
    needs = [access["capabilities"].get(f, {}).get("needs", "standard") for f in features if isinstance(f, str)]
    return max(needs, key=access["tiers"].index, default="standard")


def check_fallback(manifest: dict, depiction, where: str, report: Report, access: dict | None = None) -> None:
    """Above Standard, a package's page says what still works without the access it needs (ADR 0013): its
    compatibility block has a fallback. The tier comes from requires.features; authors never declare it."""
    access = ACCESS if access is None else access
    requires = manifest.get("requires")
    features = requires.get("features") if isinstance(requires, dict) else None
    if not isinstance(features, list) or not features:
        return
    if access is None:
        report.warn(f"{where}: fallback not checked: this copy of the schemas has no capability-access.json "
                    f"(copy it from Folio's docs/sdk/schema/v1)")
        return
    tier = package_access(features, access)
    if tier == "standard":
        return
    blocks = depiction.get("blocks") if isinstance(depiction, dict) else None
    if not any(isinstance(b, dict) and b.get("type") == "compatibility" and b.get("fallback") for b in blocks or []):
        report.error(f"{where}: needs {tier} access, so its page needs a compatibility block with a fallback: "
                     f"what still works without that access")


def check_package(folder: pathlib.Path, source_root: pathlib.Path, schemas: SchemaSet, report: Report) -> dict | None:
    """One package folder: its manifest, its page, and the files its manifest promises."""
    name = folder.name
    manifest = load_json(folder / "manifest.json", report, f"{name}/manifest.json")
    if manifest is None:
        return None
    for problem in schemas.validate(manifest, schemas.get("manifest.schema.json"), f"{name}/manifest.json"):
        report.error(problem)

    kinds = manifest.get("kind", [])
    check_reserved_kinds(kinds, name, report)
    check_limits(manifest, f"{name}/manifest.json", report)
    if "script" not in kinds and (folder / "script.js").is_file():
        report.error(f"{name}: there is a script.js, but kind does not include script")
    if "tweakBundle" in kinds and not (folder / "tweaks.json").is_file():
        report.error(f"{name}: kind includes tweakBundle, but there is no tweaks.json")
    if "pageEffect" in kinds:
        effect_file = folder / "effect.json"
        if not effect_file.is_file():
            report.error(f"{name}: kind includes pageEffect, but there is no effect.json")
        else:
            try:
                effect = json.loads(effect_file.read_text(encoding="utf-8"))
            except ValueError as problem:
                report.error(f"{name}/effect.json: not JSON ({problem})")
            else:
                check_effect(effect, f"{name}/effect.json", report, schemas, manifest)

    version = manifest.get("minFolio")
    if isinstance(version, str) and not VERSION_RE.match(version):
        report.error(f"{name}/manifest.json: minFolio {version!r} is not a version like 0.7.0")

    if manifest.get("icon"):
        check_picture(source_root, manifest["icon"], f"{name}/manifest.json: icon", report)

    depiction = None
    named_depiction = manifest.get("depiction")
    if named_depiction:
        depiction_path = inside(folder, named_depiction, report, f"{name}/manifest.json: depiction")
        depiction = load_json(depiction_path, report, f"{name}/{named_depiction}") if depiction_path else None
        if depiction is not None:
            for problem in schemas.validate(depiction, schemas.get("depiction.schema.json"), f"{name}/{named_depiction}"):
                report.error(problem)
            for i, block in enumerate(depiction.get("blocks", [])):
                spot = f"{name}/{named_depiction}: blocks[{i}]"
                if block.get("type") == "hero" and block.get("image"):
                    check_picture(source_root, block["image"], spot, report)
                if block.get("type") == "screenshots":
                    for picture in block.get("images", []):
                        check_picture(source_root, picture, spot, report)
                    for j, video in enumerate(block.get("videos", [])):
                        if isinstance(video, dict):
                            check_video(source_root, video, f"{spot}.videos[{j}]", report)
    check_fallback(manifest, depiction, f"{name}/manifest.json", report)

    for extra, schema_name in (("tweaks.json", "tweaks.schema.json"), ("settings.json", "settings.schema.json")):
        path = folder / extra
        if path.is_file():
            content = load_json(path, report, f"{name}/{extra}")
            if content is not None:
                for problem in schemas.validate(content, schemas.get(schema_name), f"{name}/{extra}"):
                    report.error(problem)

    for path in sorted(folder.rglob("*")):
        if path.is_file() and path.suffix.lower() not in PACKAGE_SUFFIXES:
            report.error(f"{name}/{path.relative_to(folder)}: a package may not contain this kind of file")
    return manifest


def check_source(root: pathlib.Path, schemas: SchemaSet, report: Report) -> str:
    """A whole source: the index, every package in it, and whether the two agree."""
    index = load_json(root / "index.json", report, "index.json")
    if index is None:
        return "no index"
    for problem in schemas.validate(index, schemas.get("index.schema.json"), "index.json"):
        report.error(problem)

    if index.get("icon"):
        check_picture(root, index["icon"], "index.json: icon", report)

    listed: dict[str, dict] = {}
    for i, entry in enumerate(index.get("packages", [])):
        package_id = entry.get("id")
        if package_id in listed:
            report.error(f"index.json: packages[{i}] lists {package_id} twice")
        listed[package_id] = entry
        manifest = entry.get("manifest", {})
        if manifest.get("id") and manifest["id"] != package_id:
            report.error(f"index.json: packages[{i}] is filed under {package_id} but its manifest says {manifest['id']}")
        # The schema lets a listing be up to 100 MB because an app may be; a package may not be over 20 MB.
        if isinstance(entry.get("size"), int) and entry["size"] > MAX_ZIP_COMPRESSED and "externalApp" not in manifest.get("kind", []):
            report.error(f"index.json: packages[{i}] ({package_id}) is {entry['size']} bytes, over the 20 MB a package may be (only an app may be larger)")
        if manifest.get("version") and manifest["version"] != entry.get("version"):
            report.error(
                f"index.json: {package_id} is listed as {entry.get('version')} "
                f"but its manifest says {manifest['version']}"
            )

    for i, featured in enumerate(index.get("featured", [])):
        if featured.get("package") not in listed:
            report.error(f"index.json: featured[{i}] points at {featured.get('package')}, which this source doesn't list")
        if featured.get("image"):
            check_picture(root, featured["image"], f"index.json: featured[{i}]", report)

    # The banner carousel (0.7.0 beta 9). The schema checks its shape; this checks it points at things that are there.
    banners = index.get("banners")
    for i, banner in enumerate(banners.get("items", []) if isinstance(banners, dict) else []):
        if not isinstance(banner, dict):
            continue
        if banner.get("package") and banner["package"] not in listed:
            report.error(f"index.json: banners.items[{i}] points at {banner['package']}, which this source doesn't list")
        if isinstance(banner.get("image"), str):
            check_picture(root, banner["image"], f"index.json: banners.items[{i}]", report)

    packages_dir = root / "packages"
    on_disk: dict[str, pathlib.Path] = {}
    if packages_dir.is_dir():
        for folder in sorted(p for p in packages_dir.iterdir() if p.is_dir()):
            manifest = check_package(folder, root, schemas, report)
            if manifest and manifest.get("id"):
                if manifest["id"] in on_disk:
                    report.error(f"{folder.name}: another folder already publishes {manifest['id']}")
                on_disk[manifest["id"]] = folder
                entry = listed.get(manifest["id"])
                if entry is None:
                    report.error(f"{folder.name}: {manifest['id']} is not in index.json, so nobody will see it")
                else:
                    embedded = {k: v for k, v in entry.get("manifest", {}).items() if k != "$schema"}
                    folder_copy = {k: v for k, v in manifest.items() if k != "$schema"}
                    if embedded != folder_copy:
                        report.error(
                            f"{folder.name}: index.json carries a different manifest from the one in the folder"
                        )

    # A published source carries .foliopkg zips rather than folders. Check those too, and check that what is inside
    # each one is what the index advertises - a stale zip beside a fresh index is the classic publishing mistake.
    packed: dict[str, pathlib.Path] = {}
    for archive_path in sorted((root / "packages").glob("*.foliopkg")) if packages_dir.is_dir() else []:
        inside = check_foliopkg(archive_path, schemas, report, standalone=False)
        if inside and inside.get("id"):
            packed[inside["id"]] = archive_path
            entry = listed.get(inside["id"])
            if entry is None:
                report.error(f"packages/{archive_path.name}: {inside['id']} is not in index.json, so nobody will see it")
            else:
                advertised = {k: v for k, v in entry.get("manifest", {}).items() if k != "$schema"}
                actual = {k: v for k, v in inside.items() if k != "$schema"}
                if advertised != actual:
                    report.error(
                        f"packages/{archive_path.name}: what is inside differs from what index.json advertises"
                    )

    for package_id, entry in listed.items():
        kinds = entry.get("manifest", {}).get("kind", [])
        url = entry.get("url")
        if "externalApp" in kinds:
            # An app lives wherever its releases do; the source only says where, and what the bytes must hash to.
            if url is not None and not str(url).startswith("https://"):
                report.error(f"index.json: {package_id} is an app, so its url has to be an https:// link to the APK")
            continue
        if package_id not in on_disk and package_id not in packed:
            report.error(f"index.json lists {package_id}, but there is no folder or .foliopkg for it here")
            continue
        if package_id in packed:
            # A phone refuses a package with no url, sha256 and size, and refuses one whose bytes don't match them.
            # Checking here is cheaper than finding out from someone who pressed Get.
            archive = packed[package_id]
            if url is None:
                report.error(f"index.json: {package_id} has no url, so no phone can download it")
            elif not str(url).startswith("https://") and (root / url).resolve() != archive.resolve():
                report.error(f"index.json: {package_id}'s url is {url}, but its package is packages/{archive.name}")
            data = archive.read_bytes()
            if entry.get("sha256") != hashlib.sha256(data).hexdigest():
                report.error(f"index.json: {package_id}'s sha256 doesn't match packages/{archive.name}")
            if entry.get("size") != len(data):
                report.error(f"index.json: {package_id}'s size doesn't match packages/{archive.name}")

    signed = (root / "entry.json").is_file()
    check_entry(root, schemas, report)
    check_revoked(root, schemas, report, signed)

    extras = [
        str(path.relative_to(root))
        for path in sorted(root.rglob("*"))
        if path.is_file() and path.suffix.lower() not in SOURCE_SUFFIXES
        # The web page at the top is for browsers. A phone never asks for it, so it is allowed there and nowhere else.
        and path != root / "index.html"
    ]
    if extras:
        shown = ", ".join(extras[:3]) + (f" and {len(extras) - 3} more" if len(extras) > 3 else "")
        report.warn(f"{len(extras)} file(s) here can't be published, so keep them out of what you upload: {shown}")

    return f"{len(listed)} package" + ("" if len(listed) == 1 else "s")


def check_entry(root: pathlib.Path, schemas: SchemaSet, report: Report) -> None:
    """The signed pointer to the index, if this source has one yet."""
    entry_path = root / "entry.json"
    if not entry_path.is_file():
        report.note("no entry.json: unsigned, so Folio will call it an unknown developer")
        return
    entry = load_json(entry_path, report, "entry.json")
    if entry is None:
        return
    for problem in schemas.validate(entry, schemas.get("entry.schema.json"), "entry.json"):
        report.error(problem)
    if not (root / "entry.json.sig").is_file():
        report.error("entry.json has no entry.json.sig beside it, so no phone will accept it")
    if not (root / "key.pub").is_file():
        report.warn("no key.pub: whoever adds this source has nothing to pin")

    pointer = entry.get("index", {})
    if not isinstance(pointer, dict):
        return
    index_path = inside(root, pointer.get("path", "index.json"), report, "entry.json: index.path")
    if index_path and index_path.is_file():
        raw = index_path.read_bytes()
        if pointer.get("size") is not None and pointer["size"] != len(raw):
            report.error(f"entry.json: says the index is {pointer['size']} bytes; it is {len(raw)}")
        digest = hashlib.sha256(raw).hexdigest()
        if isinstance(pointer.get("sha256"), str) and pointer["sha256"].lower() != digest:
            report.error("entry.json: the index's sha256 does not match the index that is here")
    stamp = entry.get("timestamp")
    if isinstance(stamp, int) and stamp > time.time() + 3600:
        report.warn("entry.json: the timestamp is in the future, which a phone will refuse")


def check_revoked(root: pathlib.Path, schemas: SchemaSet, report: Report, signed: bool) -> None:
    path = root / "revoked.json"
    if not path.is_file():
        return
    revoked = load_json(path, report, "revoked.json")
    if revoked is None:
        return
    for problem in schemas.validate(revoked, schemas.get("revoked.schema.json"), "revoked.json"):
        report.error(problem)
    if signed and not (root / "revoked.json.sig").is_file():
        report.error("revoked.json has no signature beside it, so a phone will ignore it")


def check_foliopkg(path: pathlib.Path, schemas: SchemaSet, report: Report, standalone: bool = True):
    """A packed package: the limits a phone applies before it will open one. Returns the manifest inside it."""
    if path.stat().st_size > MAX_ZIP_COMPRESSED:
        report.error(f"{path.name} is over the 20 MB a .foliopkg may be")
    try:
        archive = zipfile.ZipFile(path)
    except zipfile.BadZipFile:
        report.error(f"{path.name}: not a zip archive")
        return None

    names = archive.namelist()
    if len(names) > MAX_ZIP_ENTRIES:
        report.error(f"{path.name}: {len(names)} entries, over the 500 allowed")
    total = 0
    seen = set()
    for info in archive.infolist():
        total += info.file_size
        name = info.filename
        # The phone's own rule (PackageArchive.NAME), so a package this passes is one the phone opens.
        if not PACKAGE_NAME_RE.fullmatch(name.rstrip("/")) or len(name) > 200:
            report.error(f"{name}: a package may not contain a path like this")
        if name in seen:
            report.error(f"{name}: appears twice in the archive")
        seen.add(name)
        if (info.external_attr >> 16) & 0o170000 == 0o120000:
            report.error(f"{name}: symlinks are not allowed in a package")
        if not info.is_dir() and pathlib.PurePosixPath(name).suffix.lower() not in PACKAGE_SUFFIXES:
            report.error(f"{name}: a package may not contain this kind of file")
    if total > MAX_ZIP_UNCOMPRESSED:
        report.error(f"{path.name}: unpacks to over the 50 MB allowed")
    if "manifest.json" not in names:
        report.error(f"{path.name}: no manifest.json at the top of the archive")
        return None

    try:
        manifest = json.loads(archive.read("manifest.json").decode("utf-8"))
    except UnicodeDecodeError:
        report.error(f"{path.name}: manifest.json is not UTF-8 text")
        return None
    except json.JSONDecodeError as problem:
        report.error(f"{path.name}: manifest.json is not valid JSON - {problem.msg}")
        return None
    if not isinstance(manifest, dict):
        report.error(f"{path.name}: manifest.json must be a JSON object")
        return None
    prefix = "" if standalone else f"packages/{path.name}: "
    label = f"{prefix}manifest.json"
    for problem in schemas.validate(manifest, schemas.get("manifest.schema.json"), label):
        report.error(problem)
    # The schema lists the reserved kinds, so it passes them; a packed one would otherwise reach a source unseen.
    check_reserved_kinds(manifest.get("kind"), label, report)
    check_limits(manifest, label, report)
    if "depiction" in manifest and manifest["depiction"] not in names:
        report.error(f"{label}: names {manifest['depiction']}, which is not in the archive")
    depiction = None
    if isinstance(manifest.get("depiction"), str) and manifest["depiction"] in names:
        try:
            depiction = json.loads(archive.read(manifest["depiction"]).decode("utf-8"))
        except ValueError:
            pass  # a broken page is reported where the page itself is checked
    check_fallback(manifest, depiction, label, report)
    # A published source carries only archives, so what a phone installs gets the same effect checks as a folder.
    kinds = manifest.get("kind")
    if isinstance(kinds, list) and "pageEffect" in kinds:
        if "effect.json" not in names:
            report.error(f"{label}: kind includes pageEffect, but there is no effect.json in the archive")
        else:
            try:
                effect = json.loads(archive.read("effect.json").decode("utf-8"))
            except ValueError as problem:
                report.error(f"{prefix}effect.json: not JSON ({problem})")
            else:
                check_effect(effect, f"{prefix}effect.json", report, schemas, manifest)
    if standalone:
        report.note("pictures are not checked here: they live on the source, not in the package")
    return manifest


# ---------------------------------------------------------------------------------------------------------------

def validate(target: pathlib.Path, strict: bool) -> int:
    schemas = SchemaSet(SCHEMA_DIR)
    report = Report()
    print(f"{target}")
    if target.is_file() and target.suffix == ".foliopkg":
        check_foliopkg(target, schemas, report)
        counted = "1 package"
    elif (target / "index.json").is_file():
        counted = check_source(target, schemas, report)
    elif (target / "manifest.json").is_file():
        check_package(target, target.parent.parent if target.parent.name == "packages" else target, schemas, report)
        counted = "1 package"
    else:
        print(f"folio-pkg: {target} is neither a source (index.json), a package (manifest.json) nor a .foliopkg")
        return 2
    return report.print(str(target), counted, strict)


def main() -> int:
    parser = argparse.ArgumentParser(description="Check a Folio package or source.")
    commands = parser.add_subparsers(dest="command", required=True)
    check = commands.add_parser("validate", help="check a source, a package folder or a .foliopkg")
    check.add_argument("path", type=pathlib.Path)
    check.add_argument("--strict", action="store_true", help="treat warnings as failures, for CI")
    args = parser.parse_args()
    if args.command == "validate":
        return validate(args.path, args.strict)
    return 2


if __name__ == "__main__":
    sys.exit(main())
