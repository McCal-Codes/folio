import importlib.util
import json
import pathlib
import shutil
import struct
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("folio_pkg", pathlib.Path(__file__).with_name("folio-pkg.py"))
pkg = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pkg)

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCE = ROOT / "docs/sdk/source"


def manifest(*features):
    return {"requires": {"features": list(features)}}


def page(fallback=None):
    block = {"type": "compatibility", "screens": ["cover", "inner"]}
    if fallback:
        block["fallback"] = fallback
    return {"blocks": [block]}


class FallbackTest(unittest.TestCase):
    """ADR 0013: above Standard, a package's page says what still works without the access it needs."""

    def check(self, man, dep, access=None):
        report = pkg.Report()
        pkg.check_fallback(man, dep, "x/manifest.json", report, access)
        return report

    def test_the_tier_is_the_most_any_feature_needs(self):
        self.assertEqual(pkg.package_access([], pkg.ACCESS), "standard")
        self.assertEqual(pkg.package_access(["theme", "wallpaper"], pkg.ACCESS), "standard")
        self.assertEqual(pkg.package_access(["theme", "tweaks.tintMedia"], pkg.ACCESS), "notifications")
        self.assertEqual(pkg.package_access(["tweaks.appPanels"], pkg.ACCESS), "standard")  # only better with it

    def test_above_standard_without_a_fallback_is_an_error(self):
        self.assertEqual(len(self.check(manifest("tweaks.notificationAppRow"), page()).errors), 1)
        self.assertEqual(len(self.check(manifest("tweaks.notificationAppRow"), None).errors), 1)
        self.assertEqual(len(self.check(manifest("tweaks.notificationAppRow"), {"blocks": [{"type": "markdown", "text": "hi"}]}).errors), 1)

    def test_a_fallback_or_standard_access_passes(self):
        self.assertEqual(self.check(manifest("tweaks.notificationAppRow"), page("The row doesn't appear.")).errors, [])
        self.assertEqual(self.check(manifest("tweaks.notificationAppRow"), page({"en": "The row doesn't appear."})).errors, [])
        self.assertEqual(self.check(manifest("theme"), page()).errors, [])
        self.assertEqual(self.check({}, None).errors, [])

    def test_an_old_copy_of_the_schemas_warns_instead_of_failing(self):
        report = pkg.Report()
        saved, pkg.ACCESS = pkg.ACCESS, None
        try:
            pkg.check_fallback(manifest("tweaks.tintMedia"), None, "x/manifest.json", report)
        finally:
            pkg.ACCESS = saved
        self.assertEqual(report.errors, [])
        self.assertEqual(len(report.warnings), 1)

    def test_the_table_covers_exactly_the_features_the_schema_allows(self):
        schema = json.loads((ROOT / "docs/sdk/schema/v1/manifest.schema.json").read_text(encoding="utf-8"))
        allowed = schema["properties"]["requires"]["properties"]["features"]["items"]["enum"]
        self.assertEqual(sorted(pkg.ACCESS["capabilities"]), sorted(allowed))
        for feature, row in pkg.ACCESS["capabilities"].items():
            self.assertIn(row["needs"], pkg.ACCESS["tiers"], feature)
            if "betterWith" in row:
                self.assertGreater(pkg.ACCESS["tiers"].index(row["betterWith"]), pkg.ACCESS["tiers"].index(row["needs"]), feature)

    def test_folios_own_source_needs_its_fallbacks(self):
        with tempfile.TemporaryDirectory() as tmp:
            copy = pathlib.Path(tmp) / "source"
            shutil.copytree(SOURCE, copy)
            schemas = pkg.SchemaSet(pkg.SCHEMA_DIR)
            report = pkg.Report()
            pkg.check_package(copy / "packages/roll-call", copy, schemas, report)
            self.assertEqual(report.errors, [])
            dep_path = copy / "packages/roll-call/depiction.json"
            dep = json.loads(dep_path.read_text(encoding="utf-8"))
            for block in dep["blocks"]:
                block.pop("fallback", None)
            dep_path.write_text(json.dumps(dep), encoding="utf-8")
            report = pkg.Report()
            pkg.check_package(copy / "packages/roll-call", copy, schemas, report)
            self.assertEqual(len(report.errors), 1)
            self.assertIn("needs notifications access", report.errors[0])


class FolioCoreTest(unittest.TestCase):
    """Folio as a package (0.7.0 beta 9): `depends: com.mccal.folio (>= 0.7.0~beta.9)`."""

    def check(self, man):
        report = pkg.Report()
        pkg.check_folio_core(man, "x/manifest.json", report)
        return report.errors

    def test_a_folio_dependency_with_a_beta_9_capability_passes(self):
        for feature in ("link.homeSnapshot", "tweaks.standby2.quietStart"):
            man = {"id": "dev.example.app", "depends": ["com.mccal.folio (>= 0.7.0~beta.9)"], "requires": {"features": [feature]}}
            self.assertEqual(self.check(man), [])
        self.assertEqual(self.check({"id": "dev.example.app", "depends": ["com.mccal.folio (>= 0.7.1)"],
                                     "requires": {"features": ["link.homeSnapshot"]}}), [])

    def test_without_one_beta_8_would_look_for_a_package(self):
        self.assertEqual(len(self.check({"id": "dev.example.app", "depends": ["com.mccal.folio (>= 0.7.0~beta.9)"]})), 1)
        self.assertEqual(len(self.check({"id": "dev.example.app", "depends": ["com.mccal.folio (>= 0.7.0~beta.9)"],
                                         "requires": {"features": ["tweaks.standby2"]}})), 1)

    def test_a_beta_is_spelled_one_way(self):
        man = {"id": "dev.example.app", "depends": ["com.mccal.folio (>= 0.7.0~beta9)"], "requires": {"features": ["link.homeSnapshot"]}}
        self.assertEqual(len(self.check(man)), 1)
        man["depends"] = ["com.mccal.folio (>= 0.7.0~beta.10)"]
        self.assertEqual(self.check(man), [])

    def test_folios_own_ids_are_reserved(self):
        for reserved in ("com.mccal.folio", "com.mccal.folio.dev", "com.mccal.folio.profile"):
            self.assertEqual(len(self.check({"id": reserved})), 1, reserved)
        self.assertEqual(self.check({"id": "com.mccal.folio.cabinet"}), [])

    def test_the_schema_accepts_a_folio_dependency(self):
        schemas = pkg.SchemaSet(pkg.SCHEMA_DIR)
        man = json.loads((SOURCE / "packages/cabinet/manifest.json").read_text(encoding="utf-8"))
        man["depends"] = ["com.mccal.folio (>= 0.7.0~beta.9)"]
        man["requires"]["features"].append("link.homeSnapshot")
        self.assertEqual(schemas.validate(man, schemas.get("manifest.schema.json"), "x"), [])
        self.assertEqual(self.check(man), [])


class SlotTest(unittest.TestCase):
    """`slot` is reserved: Folio 0.7.0 refuses a package that declares one, so validate does too."""

    REASON = "reserved for exclusive-slot switching; Folio 0.7.0 refuses packages that use it"

    def limits(self, man):
        report = pkg.Report()
        pkg.check_limits(man, "x/manifest.json", report)
        return report.errors

    def test_a_slot_is_an_error_with_the_reason(self):
        errors = self.limits({"minFolio": "0.7.0", "slot": "tweaks.appPanels", "requires": {"features": ["tweaks.appPanels"]}})
        self.assertEqual(len(errors), 1)
        self.assertIn(self.REASON, errors[0])
        self.assertEqual(self.limits({"minFolio": "0.7.0", "requires": {"features": ["tweaks.appPanels"]}}), [])

    def test_validate_refuses_a_package_that_declares_one(self):
        with tempfile.TemporaryDirectory() as tmp:
            copy = pathlib.Path(tmp) / "source"
            shutil.copytree(SOURCE, copy)
            schemas = pkg.SchemaSet(pkg.SCHEMA_DIR)
            path = copy / "packages/cabinet/manifest.json"
            man = json.loads(path.read_text(encoding="utf-8"))
            man["minFolio"] = "0.7.0"
            man["slot"] = man["requires"]["features"][0]
            path.write_text(json.dumps(man), encoding="utf-8")
            report = pkg.Report()
            pkg.check_package(copy / "packages/cabinet", copy, schemas, report)
            self.assertTrue(any(self.REASON in e for e in report.errors), report.errors)

    def test_the_schema_documents_it_as_reserved(self):
        schema = json.loads((ROOT / "docs/sdk/schema/v1/manifest.schema.json").read_text(encoding="utf-8"))
        self.assertIn(self.REASON.lower(), schema["properties"]["slot"]["description"].lower())


class BannersTest(unittest.TestCase):
    """The index's banner carousel (0.7.0 beta 9): its shape is the schema's, and it points at things that are there."""

    def check(self, change):
        with tempfile.TemporaryDirectory() as tmp:
            copy = pathlib.Path(tmp) / "source"
            shutil.copytree(SOURCE, copy)
            index = json.loads((copy / "index.json").read_text(encoding="utf-8"))
            change(index)
            (copy / "index.json").write_text(json.dumps(index), encoding="utf-8")
            report = pkg.Report()
            pkg.check_source(copy, pkg.SchemaSet(pkg.SCHEMA_DIR), report)
            return [e for e in report.errors if "banners" in e]

    def test_folios_own_banners_pass(self):
        self.assertEqual(self.check(lambda index: None), [])

    def test_a_banner_for_a_package_not_listed_is_an_error(self):
        def change(index):
            index["banners"]["items"][0]["package"] = "dev.example.missing"
        self.assertEqual(len(self.check(change)), 1)

    def test_a_banner_needs_a_package_or_a_link_and_not_both(self):
        def both(index):
            index["banners"]["items"][0]["url"] = "https://example.com"
        def neither(index):
            del index["banners"]["items"][0]["package"]
        self.assertNotEqual(self.check(both), [])
        self.assertNotEqual(self.check(neither), [])

    def test_a_link_banner_and_a_missing_picture(self):
        def link(index):
            index["banners"]["items"][0] = {"image": "assets/heroes/cabinet.webp", "title": "Read more", "url": "https://example.com"}
        def missing(index):
            index["banners"]["items"][0]["image"] = "assets/heroes/nothing.webp"
        self.assertEqual(self.check(link), [])
        self.assertEqual(len(self.check(missing)), 1)


def mp4(seconds, avc=True, sound=False, padding=0):
    """The smallest thing the checker reads: a movie header with a length, a track name, and some bytes."""
    mvhd = b"mvhd" + struct.pack(">B3xIIII", 0, 0, 0, 1000, int(seconds * 1000)) + bytes(80)
    body = (b"avc1" if avc else b"") + (b"soun" if sound else b"") + bytes(padding)
    return struct.pack(">I", 8 + len(mvhd)) + mvhd + body


class VideosTest(unittest.TestCase):
    """The media row's videos (0.7.0 beta 10): files on the source, named by the page, held to what the phone plays."""

    def check(self, change=None, clip=None, poster=True, name="assets/demo.mp4", seconds=12):
        with tempfile.TemporaryDirectory() as tmp:
            copy = pathlib.Path(tmp) / "source"
            shutil.copytree(SOURCE, copy)
            depiction = copy / "packages/cabinet/depiction.json"
            page = json.loads(depiction.read_text(encoding="utf-8"))
            block = next(b for b in page["blocks"] if b["type"] == "screenshots")
            block["videos"] = [{"video": name, "poster": "assets/home-clear.webp" if poster else "assets/none.webp", "seconds": seconds}]
            if change:
                change(block)
            depiction.write_text(json.dumps(page), encoding="utf-8")
            if clip is not None:
                (copy / "assets").mkdir(exist_ok=True)
                (copy / "assets/demo.mp4").write_bytes(clip)
            report = pkg.Report()
            pkg.check_source(copy, pkg.SchemaSet(pkg.SCHEMA_DIR), report)
            return report

    def test_a_short_h264_clip_with_a_poster_passes(self):
        report = self.check(clip=mp4(12))
        self.assertEqual(report.errors, [])

    def test_the_length_must_match_the_page(self):
        self.assertEqual(len(self.check(clip=mp4(25)).errors), 1)

    def test_a_clip_over_the_limit_is_an_error(self):
        self.assertTrue(any("at most 30" in e for e in self.check(clip=mp4(45), seconds=30).errors))

    def test_too_big_is_an_error(self):
        self.assertTrue(any("MB" in e for e in self.check(clip=mp4(12, padding=pkg.MAX_VIDEO_BYTES)).errors))

    def test_it_must_be_h264(self):
        self.assertTrue(any("H.264" in e for e in self.check(clip=mp4(12, avc=False)).errors))

    def test_sound_is_a_warning_only(self):
        report = self.check(clip=mp4(12, sound=True))
        self.assertEqual(report.errors, [])
        self.assertTrue(any("sound" in w for w in report.warnings))

    def test_a_missing_file_or_poster_is_an_error(self):
        self.assertTrue(any("not there" in e for e in self.check(clip=None).errors))
        self.assertTrue(any("none.webp" in e for e in self.check(clip=mp4(12), poster=False).errors))

    def test_an_address_or_another_extension_is_an_error(self):
        self.assertNotEqual(self.check(clip=mp4(12), name="https://other.example/v.mp4").errors, [])
        self.assertNotEqual(self.check(clip=mp4(12), name="assets/demo.webm").errors, [])

    def test_the_schema_limits_apply(self):
        def many(block):
            block["videos"] = block["videos"] * 5
        self.assertNotEqual(self.check(many, clip=mp4(12)).errors, [])
        self.assertNotEqual(self.check(clip=mp4(12), seconds=31).errors, [])

    def test_a_video_is_allowed_in_a_source_and_never_in_a_package(self):
        self.assertIn(".mp4", pkg.SOURCE_SUFFIXES)
        self.assertNotIn(".mp4", pkg.PACKAGE_SUFFIXES)
        self.assertNotIn(".gif", pkg.PACKAGE_SUFFIXES)
        self.assertIn(".gif", pkg.PICTURE_SUFFIXES)

    def test_a_moving_picture_over_the_limit_is_a_warning(self):
        gif = b"GIF89a" + bytes(pkg.MAX_MOVING_PICTURE + 10)
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / "m.gif").write_bytes(gif)
            report = pkg.Report()
            pkg.check_picture(root, "m.gif", "page", report)
            self.assertEqual(report.errors, [])
            self.assertTrue(any("shows a moving picture still" in w for w in report.warnings))


class MarkdownParityTest(unittest.TestCase):
    """folio-pkg and the app answer the same about every markdown block in the shared list (0.7.0 checklist, line 9).

    The Kotlin half is MarkdownParityTest in the market module; both read the same file."""

    CASES = ROOT / "market/src/test/resources/conformance/markdown-cases.json"

    def test_folio_pkg_gives_each_case_its_expected_answer(self):
        schemas = pkg.SchemaSet(pkg.SCHEMA_DIR)
        schema = schemas.get("depiction.schema.json")
        cases = json.loads(self.CASES.read_text(encoding="utf-8"))["cases"]
        self.assertGreater(len(cases), 10)
        # The same-language check keys off this pattern; if the schema's changes, that check would stop running.
        self.assertIn(json.dumps(pkg.LANGUAGE_TAG), (pkg.SCHEMA_DIR / "depiction.schema.json").read_text(encoding="utf-8"))
        for case in cases:
            with self.subTest(case["name"]):
                page = {"format": 1, "blocks": [{"type": "markdown", "text": case["text"]}]}
                problems = schemas.validate(page, schema, "depiction.json")
                self.assertEqual(case["expect"], "reject" if problems else "accept", problems)


if __name__ == "__main__":
    unittest.main()
