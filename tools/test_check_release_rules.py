"""REL-37 in tools/check-release-rules.sh: no text file stored with CRLF, no bullet twice in the Unreleased notes.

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
class LineEndingRule(unittest.TestCase):
    def setUp(self):
        self.dir = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.dir, True)
        self.git("init", "-q", "-b", "main")
        self.write("CHANGELOG.md", NOTES.encode())
        self.write("a.kt", b"fun a() {}\n")
        self.commit("first")
        self.git("checkout", "-q", "-b", "topic")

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


if __name__ == "__main__":
    unittest.main()
