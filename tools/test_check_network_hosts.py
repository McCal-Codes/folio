import importlib.util
import pathlib
import shutil
import tempfile
import unittest
from unittest import mock

spec = importlib.util.spec_from_file_location("check_network_hosts", pathlib.Path(__file__).with_name("check-network-hosts.py"))
cnh = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cnh)

ROOT = pathlib.Path(__file__).resolve().parent.parent

CLIENT = "app/src/main/java/com/x/Client.kt"
LINKS = "app/src/main/java/com/x/Links.kt"


def privacy(contact=(), links=(), dev=()):
    def table(title, hosts):
        rows = "".join(f"| `{h}` | what | when | sees |\n" for h in hosts)
        return f"### {title}\n\n| Host | a | b | c |\n|---|---|---|---|\n{rows}\n"
    return ("# Data\n\nSome prose with api.example.net in it.\n\n" + table(cnh.CONTACT_HEADING, contact)
            + table(cnh.OPEN_HEADING, links) + table(cnh.DEV_HEADING, dev) + "## Next\n")


class Fixture(unittest.TestCase):
    """A small repository in a temporary folder; the tool's own lists of known files are emptied so only hosts are tested."""

    def setUp(self):
        self.dir = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)
        for name in ("KNOWN_CALL_SITES", "USER_SUPPLIED", "NAMES_FOR_ANOTHER_FILE"):
            patcher = mock.patch.object(cnh, name, [] if name == "USER_SUPPLIED" else {})
            patcher.start()
            self.addCleanup(patcher.stop)

    def write(self, rel, text):
        path = self.dir / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def problems(self, doc, known=()):
        found = cnh.scan(self.dir)
        with mock.patch.object(cnh, "KNOWN_CALL_SITES", {k: "test" for k in known}):
            return cnh.compare(found, cnh.documented(doc))


class HostsInCodeAndDocument(Fixture):
    def test_a_contacted_host_with_a_row_passes(self):
        self.write(CLIENT, 'val c = URL("https://api.mccal.test/v1").openConnection()\n')
        self.assertEqual([], self.problems(privacy(contact=["api.mccal.test"]), known=[CLIENT]))

    def test_a_host_in_code_but_not_in_privacy_fails(self):
        self.write(CLIENT, 'val c = URL("https://api.mccal.test/v1").openConnection()\n')
        problems = self.problems(privacy(), known=[CLIENT])
        self.assertEqual(1, len(problems))
        self.assertIn("api.mccal.test is contacted by Folio's code", problems[0])
        self.assertIn(f"{CLIENT}:1", problems[0])

    def test_a_host_in_privacy_but_not_in_code_fails(self):
        self.write(LINKS, 'val a = "https://kept.mccal.test/x"\n')
        problems = self.problems(privacy(contact=["gone.mccal.test"], links=["kept.mccal.test"]))
        self.assertEqual(1, len(problems))
        self.assertIn("gone.mccal.test has a row in PRIVACY.md", problems[0])
        self.assertIn("no code names it any more", problems[0])

    def test_every_table_is_checked_for_a_row_without_code(self):
        self.write(LINKS, 'val a = "https://kept.mccal.test/x"\n')
        problems = self.problems(privacy(links=["kept.mccal.test", "old-link.test"], dev=["old-dev.test"]))
        self.assertEqual(2, len(problems))
        self.assertTrue(all("no code names it any more" in p for p in problems))

    def test_several_hosts_in_one_row_are_all_read(self):
        doc = "### " + cnh.OPEN_HEADING + "\n\n| Host | x |\n|---|---|\n| `a.test`, `b.test` | both |\n"
        self.assertEqual({"a.test", "b.test"}, set(cnh.documented(doc)[cnh.OPEN_HEADING]))

    def test_a_host_in_two_tables_fails(self):
        self.write(CLIENT, 'val c = URL("https://api.mccal.test").openConnection()\n')
        problems = self.problems(privacy(contact=["api.mccal.test"], links=["api.mccal.test"]), known=[CLIENT])
        self.assertTrue(any("under both" in p for p in problems))


class KindsOfHost(Fixture):
    def test_a_link_only_in_a_browser_file_is_a_link(self):
        self.write(LINKS, 'val u = Uri.parse("https://help.mccal.test/page")\n')
        found = cnh.scan(self.dir)
        self.assertEqual("opened", found.kind("help.mccal.test"))
        self.assertEqual([], self.problems(privacy(links=["help.mccal.test"])))

    def test_a_link_is_not_accepted_in_the_contacted_table_by_accident(self):
        self.write(LINKS, 'val u = Uri.parse("https://help.mccal.test/page")\n')
        problems = self.problems(privacy(contact=["help.mccal.test"]))
        self.assertEqual(1, len(problems))
        self.assertIn("only opens it as a link", problems[0])

    def test_a_contacted_host_may_not_hide_in_the_links_table(self):
        self.write(CLIENT, 'val c = URL("https://api.mccal.test").openConnection()\n')
        problems = self.problems(privacy(links=["api.mccal.test"]), known=[CLIENT])
        self.assertTrue(any("is contacted by Folio's code" in p and "links only" in p for p in problems))
        self.assertTrue(any("listed as a link only" in p for p in problems))

    def test_a_link_without_a_row_fails(self):
        self.write(LINKS, 'val u = "https://help.mccal.test/page"\n')
        problems = self.problems(privacy())
        self.assertEqual(1, len(problems))
        self.assertIn("link Folio opens", problems[0])

    def test_debug_code_and_localhost_are_dev_only(self):
        self.write("app/src/debug/java/com/x/Probe.kt", 'val u = "https://bench.mccal.test/x"\n')
        self.write(LINKS, 'val l = "http://localhost:8787/"\n')
        found = cnh.scan(self.dir)
        self.assertEqual("dev", found.kind("bench.mccal.test"))
        self.assertEqual("dev", found.kind("localhost"))
        self.assertEqual([], self.problems(privacy(dev=["bench.mccal.test", "localhost"])))
        self.assertEqual(2, len(self.problems(privacy())))

    def test_a_dev_only_host_cannot_be_called_shipped(self):
        self.write("app/src/dev/res/xml/net.xml", '<domain>localhost</domain><a href="https://dev.mccal.test"/>\n')
        problems = self.problems(privacy(contact=["dev.mccal.test"]))
        self.assertTrue(any("only Folio Dev code names it" in p for p in problems))

    def test_a_host_built_from_a_variable_is_reported_not_listed(self):
        self.write(CLIENT, 'val s = "https://$owner.github.io/$repo/"\nval t = "https://${host}/x"\n')
        found = cnh.scan(self.dir)
        self.assertEqual({}, found.hosts)
        self.assertEqual(2, len(found.dynamic))

    def test_a_host_held_in_a_constant_is_read_as_that_host(self):
        self.write(LINKS, 'internal const val API_HOST = "api.mccal.test"\nfun u() = URL("https://$API_HOST/v1?q=1")\n'
                          'fun v() = "https://${API_HOST}/v2"\n')
        found = cnh.scan(self.dir)
        self.assertEqual(["api.mccal.test"], list(found.hosts))
        self.assertEqual([], found.dynamic)

    def test_a_variable_that_is_not_a_host_constant_stays_dynamic(self):
        self.write(LINKS, 'val API_HOST = computeHost()\nfun u() = URL("https://$API_HOST/v1")\n')
        found = cnh.scan(self.dir)
        self.assertEqual({}, found.hosts)
        self.assertEqual(1, len(found.dynamic))

    def test_a_file_that_names_a_host_for_another_file_is_contacting(self):
        model = "app/src/main/java/com/x/Model.kt"
        self.write(model, 'const val H = "api.mccal.test"\nfun url() = URL("https://$H/v1")\n')
        with mock.patch.object(cnh, "NAMES_FOR_ANOTHER_FILE", {model: (r"fun url", "builds the address")}):
            found = cnh.scan(self.dir)
        self.assertEqual("contacted", found.kind("api.mccal.test"))
        self.assertEqual([], found.stale)

    def test_a_names_for_another_file_entry_that_no_longer_matches_fails(self):
        model = "app/src/main/java/com/x/Model.kt"
        self.write(model, 'const val H = "api.mccal.test"\n')
        with mock.patch.object(cnh, "NAMES_FOR_ANOTHER_FILE", {model: (r"fun url", "builds the address")}):
            self.assertEqual([(model, "fun url")], cnh.scan(self.dir).stale)

    def test_a_file_that_asks_for_the_shared_client_is_a_call_site(self):
        self.write(CLIENT, 'val http = FolioConnections.client(context)\nconst val S = "https://src.mccal.test/a/"\n')
        found = cnh.scan(self.dir)
        self.assertEqual("contacted", found.kind("src.mccal.test"))
        self.assertIn(CLIENT, found.call_sites)

    def test_a_bare_scheme_check_is_not_a_host(self):
        self.write(CLIENT, 'if (u.startsWith("https://") || u.startsWith("http://")) ok()\n')
        self.assertEqual({}, cnh.scan(self.dir).hosts)

    def test_a_port_and_user_info_do_not_change_the_host(self):
        self.write(LINKS, 'val a = "https://user@Help.MCCAL.test:8443/x"\n')
        self.assertEqual(["help.mccal.test"], list(cnh.scan(self.dir).hosts))


class WhereAHostAppears(Fixture):
    def test_comments_are_ignored(self):
        self.write(LINKS, '''\
// see https://line.mccal.test/a
/** KDoc: https://kdoc.mccal.test/b */
/* block /* nested https://nested.mccal.test */ still comment https://after.mccal.test */
val ok = 1 // trailing https://trailing.mccal.test
''')
        self.assertEqual({}, cnh.scan(self.dir).hosts)

    def test_slashes_inside_a_string_are_not_a_comment(self):
        self.write(LINKS, 'val a = "https://real.mccal.test/x" // https://comment.mccal.test\nval b = """\nhttps://raw.mccal.test/y\n"""\n'
                          'val c = "${f("https://inner.mccal.test")}"\n')
        self.assertEqual({"real.mccal.test", "raw.mccal.test", "inner.mccal.test"}, set(cnh.scan(self.dir).hosts))

    def test_xml_namespaces_and_comments_are_ignored(self):
        self.write("app/src/main/res/xml/a.xml", '''\
<?xml version="1.0"?>
<!-- docs: https://comment.mccal.test -->
<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:app="https://ns.mccal.test/res">
  <path android:fillColor="#000"/>
</vector>
''')
        self.assertEqual({}, cnh.scan(self.dir).hosts)

    def test_the_allow_list_is_for_real_code_literals(self):
        self.write(LINKS, 'val a = "http://schemas.android.com/apk/res/android"\nval b = "https://example.com"\nval c = "https://example.org/x"\n')
        self.assertEqual({}, cnh.scan(self.dir).hosts)

    def test_tests_and_fixtures_are_not_the_app(self):
        self.write("app/src/test/java/com/x/FooTest.kt", 'val u = "https://fixture.mccal.test"\n')
        self.write("app/src/androidTest/java/com/x/BarTest.kt", 'val u = "https://device.mccal.test"\n')
        self.write("app/src/main/assets/licenses/Apache.txt", "http://www.apache.org/licenses/\n")
        self.assertEqual({}, cnh.scan(self.dir).hosts)

    def test_every_allow_entry_has_a_reason(self):
        for host, reason in cnh.ALLOWED.items():
            self.assertTrue(reason.strip(), host)


class NewWaysToReachTheNetwork(Fixture):
    def test_a_new_file_that_opens_connections_fails_until_it_is_known(self):
        self.write(CLIENT, 'val c = url.openConnection()\n')
        problems = self.problems(privacy())
        self.assertEqual(1, len(problems))
        self.assertIn("KNOWN_CALL_SITES", problems[0])
        self.assertEqual([], self.problems(privacy(), known=[CLIENT]))

    def test_a_known_file_that_no_longer_connects_is_flagged(self):
        self.write(CLIENT, "val x = 1\n")
        self.assertTrue(any("no longer opens connections" in p for p in self.problems(privacy(), known=[CLIENT])))

    def test_a_web_view_counts(self):
        self.write(CLIENT, "val w = WebView(context)\n")
        self.assertTrue(any("embeds a page" in p for p in self.problems(privacy())))

    def test_a_network_library_fails(self):
        self.write("app/build.gradle.kts", 'dependencies {\n    implementation("com.squareup.okhttp3:okhttp:4.12.0")\n    implementation("io.coil-kt.coil3:coil-compose:3.2.0")\n}\n')
        problems = self.problems(privacy())
        self.assertEqual(1, len(problems))
        self.assertIn("okhttp", problems[0])

    def test_a_stale_user_supplied_entry_fails(self):
        self.write(CLIENT, "val x = 1\n")
        with mock.patch.object(cnh, "USER_SUPPLIED", [(CLIENT, r"no such thing", "gone")]):
            found = cnh.scan(self.dir)
        self.assertTrue(any("no longer matches" in p for p in cnh.compare(found, cnh.documented(privacy()))))


class TheRealRepository(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.found = cnh.scan(ROOT)

    def test_privacy_md_names_exactly_what_the_code_contacts(self):
        found = self.found
        tables = cnh.documented((ROOT / "PRIVACY.md").read_text(encoding="utf-8"))
        self.assertEqual([], cnh.compare(found, tables))

    def test_the_hosts_folio_contacts_today(self):
        found = self.found
        contacted = {h for h in found.hosts if found.kind(h) == "contacted"}
        self.assertEqual({"api.github.com", "raw.githubusercontent.com", "folio-supporter-codes.mccal.workers.dev",
                          "mccal-codes.github.io",
                          # The Weather widget (Folio Dev only for now); the host is the WEATHER_HOST constant.
                          "api.open-meteo.com",
                          # The Discover widget's three news sources (0.7.0 beta 7); only the one chosen is asked.
                          "news.google.com", "feeds.bbci.co.uk", "www.theguardian.com"}, contacted)

    def test_the_user_supplied_paths_are_all_found(self):
        found = self.found
        self.assertEqual([], found.stale)
        self.assertEqual(len(cnh.USER_SUPPLIED), len(found.user_supplied))

    def test_main_passes(self):
        self.assertEqual(0, cnh.main())


if __name__ == "__main__":
    unittest.main()
