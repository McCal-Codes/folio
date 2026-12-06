"""The bundled tweak packages are copies of McCal-Codes/folio-tweaks at a pinned commit (tools/sync-bundled-tweaks.py).

CI runs this with the other tool tests. The first test is the guard on the real files; the last one asks GitHub whether
the pin is telling the truth, and only runs in CI, so a person without a network can still run the rest.
"""

import importlib.util
import json
import os
import pathlib
import shutil
import tempfile
import unittest

HERE = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("sync_bundled_tweaks", HERE / "sync-bundled-tweaks.py")
sync = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sync)


class BundledCopies(unittest.TestCase):
    def test_the_copies_in_the_repository_match_the_pin(self):
        self.assertEqual([], sync.check())

    def test_every_pinned_tweak_has_its_copy(self):
        pin = sync.load_pin(sync.PIN)
        copied = [json.loads((sync.SOURCE / p).read_text(encoding="utf-8"))["id"]
                  for p in pin["files"] if sync.MANIFEST.match(p)]
        self.assertTrue(copied)
        self.assertEqual(sorted(pin["packages"]), sorted(copied))


class Copying(unittest.TestCase):
    """`update` and `check` over a throwaway copy of the source, fed by what is already in it."""

    def setUp(self):
        self.temp = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.temp)
        self.source = self.temp / "source"
        shutil.copytree(sync.SOURCE, self.source)
        self.pin = self.temp / "pin.json"
        shutil.copy(sync.PIN, self.pin)
        self.files = {path: (sync.SOURCE / path).read_bytes() for path in sync.load_pin(sync.PIN)["files"]}

    def newer(self, folder, version):
        path = f"packages/{folder}/manifest.json"
        manifest = json.loads(self.files[path])
        manifest["version"] = version
        self.files[path] = (json.dumps(manifest, indent=2) + "\n").encode()

    def update(self):
        return sync.update(self.files, "a" * 40, self.source, self.pin)

    def check(self):
        return sync.check(self.source, self.pin)

    def test_a_new_version_reaches_the_folder_the_index_and_the_pin(self):
        self.newer("duet", "9.0.0")
        pin = self.update()
        self.assertEqual("9.0.0", pin["packages"]["com.mccal.folio.duet"])
        index = json.loads((self.source / "index.json").read_text(encoding="utf-8"))
        entry = next(e for e in index["packages"] if e["id"] == "com.mccal.folio.duet")
        self.assertEqual("9.0.0", entry["version"])
        self.assertEqual("9.0.0", entry["manifest"]["version"])
        self.assertEqual([], self.check())

    def test_folio_s_own_packages_are_left_alone(self):
        before = (self.source / "packages/theme-clear/theme.json").read_bytes()
        ids = [e["id"] for e in json.loads((self.source / "index.json").read_text(encoding="utf-8"))["packages"]]
        self.update()
        self.assertEqual(before, (self.source / "packages/theme-clear/theme.json").read_bytes())
        after = json.loads((self.source / "index.json").read_text(encoding="utf-8"))["packages"]
        self.assertEqual(ids, [e["id"] for e in after])

    def test_a_hand_edit_to_a_copy_is_caught(self):
        page = self.source / "packages/cabinet/depiction.json"
        page.write_bytes(page.read_bytes().replace(b"Cabinet", b"Cupboard"))
        self.assertTrue(any("packages/cabinet/depiction.json differs" in p for p in self.check()))

    def test_a_file_added_to_a_copied_folder_is_caught_and_update_removes_it(self):
        extra = self.source / "packages/palette/effect.json"
        extra.write_text("{}")
        self.assertTrue(any("packages/palette/effect.json is not in the pin" in p for p in self.check()))
        self.update()
        self.assertFalse(extra.exists())

    def test_a_package_the_index_does_not_list_is_not_copied(self):
        self.files["packages/extra/manifest.json"] = json.dumps({"id": "com.example.extra", "version": "1.0.0"}).encode()
        pin = self.update()
        self.assertNotIn("com.example.extra", pin["packages"])
        self.assertFalse((self.source / "packages/extra").exists())

    def test_a_package_the_index_starts_to_list_is_copied(self):
        manifest = {"id": "com.example.extra", "version": "1.0.0"}
        self.files["packages/extra/manifest.json"] = json.dumps(manifest).encode()
        self.files["packages/extra/depiction.json"] = b'{"blocks": []}'
        index_path = self.source / "index.json"
        index = json.loads(index_path.read_text(encoding="utf-8"))
        index["packages"].append({"id": "com.example.extra"})
        sync.write_json(index_path, index)
        pin = self.update()
        self.assertEqual("1.0.0", pin["packages"]["com.example.extra"])
        self.assertTrue((self.source / "packages/extra/manifest.json").is_file())
        self.assertEqual([], self.check())

    def test_a_pinned_package_that_disappears_upstream_is_refused(self):
        path = "packages/flipbook/manifest.json"
        self.files[path] = self.files[path].replace(b"com.mccal.folio.flipbook", b"com.mccal.folio.other")
        with self.assertRaisesRegex(sync.Problem, "com.mccal.folio.flipbook: pinned and listed"):
            self.update()

    def test_a_picture_that_is_named_but_missing_is_refused_before_anything_is_written(self):
        del self.files["assets/icons/duet.png"]
        before = self.pin.read_bytes()
        with self.assertRaisesRegex(sync.Problem, "assets/icons/duet.png is named but not"):
            self.update()
        self.assertEqual(before, self.pin.read_bytes())


@unittest.skipUnless(os.environ.get("CI"), "asks GitHub, so only in CI")
class Upstream(unittest.TestCase):
    def test_the_pin_matches_folio_tweaks_at_the_pinned_commit(self):
        self.assertEqual([], sync.check_upstream(None))


if __name__ == "__main__":
    unittest.main()
