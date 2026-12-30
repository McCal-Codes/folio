"""tools/check-release-rules.sh: REL-37 (no text file stored with CRLF, no bullet twice in the Unreleased notes), and on a
version bump, beta and stable, REL-44 (the previous version's retrospective exists) and REL-4b (a stable is its last beta).

Each case builds a throwaway repository (a `main` commit, then a branch with one change) and runs the real script in it,
so what is tested is what CI runs. Needs bash and git; skipped without them.
"""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parent / "check-release-rules.sh"
NOTES = "# Changelog\n\n## [1.0.0] - Unreleased\n\n### Added\n\n- **One** first line\n- **Two** second line\n\n## [0.9.0] - 2026-01-01\n\n- **Old** line\n"


@unittest.skipUnless(shutil.which("bash") and shutil.which("git"), "needs bash and git")
class Repo(unittest.TestCase):
    def setUp(self):
        self.dir = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.dir, True)
        self.git("init", "-q", "-b", "main")
        self.write("CHANGELOG.md", NOTES.encode())
        self.write("a.kt", b"fun a() {}\n")
        self.on_main()
        self.commit("first")
        self.git("checkout", "-q", "-b", "topic")

    def on_main(self):
        pass

    def git(self, *args):
        return subprocess.run(
            ["git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "core.autocrlf=false",
             "-c", "commit.gpgsign=false", *args],
            cwd=self.dir, check=True, capture_output=True, text=True)

    def write(self, name, data):
        path = self.dir / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)

    def commit(self, message):
        self.git("add", "-A")
        self.git("commit", "-q", "-m", message)

    def check(self):
        run = subprocess.run(["bash", str(SCRIPT), "main"], cwd=self.dir, capture_output=True, text=True,
                             env={**__import__("os").environ, "PR_BRANCH": "topic"})
        return run.returncode, run.stdout + run.stderr


class LineEndingRule(Repo):
    def test_lf_files_pass(self):
        self.write("b.kt", b"fun b() {}\n")
        self.commit("add b")
        code, out = self.check()
        self.assertEqual(code, 0, out)
        self.assertIn("every tracked text file is stored with LF", out)

    def test_crlf_text_file_fails(self):
        self.write("b.kt", b"fun b() {}\r\nfun c() {}\r\n")
        self.commit("add b with CRLF")
        code, out = self.check()
        self.assertNotEqual(code, 0, out)
        self.assertIn("b.kt", out)
        self.assertIn("stored with CRLF", out)

    def test_mixed_file_fails(self):
        self.write("b.kt", b"fun b() {}\r\nfun c() {}\n")
        self.commit("add mixed")
        code, out = self.check()
        self.assertNotEqual(code, 0, out)
        self.assertIn("b.kt", out)

    def test_text_marked_minus_text_passes(self):
        self.write(".gitattributes", b"signed/** -text\n")
        self.write("signed/fixture.json", b"{}\r\n")
        self.commit("signed fixture")
        code, out = self.check()
        self.assertEqual(code, 0, out)

    def test_binary_with_crlf_bytes_passes(self):
        self.write(".gitattributes", b"*.bin binary\n")
        self.write("x.bin", b"\x00\r\n\x01")
        self.commit("binary")
        code, out = self.check()
        self.assertEqual(code, 0, out)

    def test_duplicate_unreleased_bullet_fails(self):
        self.write("CHANGELOG.md", NOTES.replace("- **Two** second line\n", "- **Two** second line\n- **Two** second line\n").encode())
        self.commit("duplicate")
        code, out = self.check()
        self.assertNotEqual(code, 0, out)
        self.assertIn("same bullet twice", out)
        self.assertIn("**Two** second line", out)

    def test_same_bullet_in_a_released_section_is_not_a_duplicate(self):
        notes = NOTES.replace("- **Old** line\n", "- **One** first line\n")
        self.write("CHANGELOG.md", notes.encode())
        self.commit("repeat across sections")
        code, out = self.check()
        self.assertEqual(code, 0, out)


def build_file(version, candidate="false", extra=""):
    return f'val folioVersion = "{version}"\nval folioReleaseCandidate = {candidate}\n{extra}'.encode()


class VersionBump(Repo):
    """main is at 1.0.0-beta.2, tagged, marked as the release candidate; the topic branch bumps it."""

    def on_main(self):
        self.write("app/build.gradle.kts", build_file("1.0.0-beta.2", "true"))
        self.write("app/src/main/assets/roadmap.json", b'{"sections": []}\n')

    def commit(self, message):
        super().commit(message)
        if message == "first":
            self.git("tag", "v1.0.0-beta.2")

    def bump(self, version, retrospective, extra=""):
        self.write("app/build.gradle.kts", build_file(version, extra=extra))
        if retrospective:
            self.write("docs/releases/retrospectives/1.0.0-beta.2.md", b"# Retrospective: Folio 1.0.0-beta.2\n")
        self.commit("bump")
        return self.check()

    def test_a_beta_bump_without_the_last_retrospective_fails(self):
        code, out = self.bump("1.0.0-beta.3", retrospective=False)
        self.assertNotEqual(code, 0, out)
        self.assertIn("REL-44 folioVersion moves to 1.0.0-beta.3 but 1.0.0-beta.2 has no retrospective", out)

    def test_a_beta_bump_after_the_retrospective_passes(self):
        code, out = self.bump("1.0.0-beta.3", retrospective=True)
        self.assertEqual(code, 0, out)
        self.assertIn("REL-44 1.0.0-beta.2 has its retrospective", out)

    def test_a_stable_bump_without_the_last_retrospective_fails(self):
        code, out = self.bump("1.0.0", retrospective=False)
        self.assertNotEqual(code, 0, out)
        self.assertIn("1.0.0-beta.2 has no retrospective", out)

    def test_a_stable_bump_may_clear_the_release_candidate_mark(self):
        code, out = self.bump("1.0.0", retrospective=True)
        self.assertEqual(code, 0, out)
        self.assertIn("REL-4b 1.0.0 ships the same app as v1.0.0-beta.2", out)

    def test_a_stable_bump_that_changes_the_build_file_fails(self):
        code, out = self.bump("1.0.0", retrospective=True, extra="val more = 1\n")
        self.assertNotEqual(code, 0, out)
        self.assertIn("app/build.gradle.kts, beyond the version", out)


if __name__ == "__main__":
    unittest.main()
