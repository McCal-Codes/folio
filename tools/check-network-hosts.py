#!/usr/bin/env python3
"""PRIVACY.md has to name every server Folio's code contacts, and nothing the code no longer contacts.

PRIVACY.md promises which servers Folio talks to and when (PRV-9). This is the check behind that promise, run by CI, in
both directions, like tools/check-permissions.py: a host in the code without a row in PRIVACY.md fails, and so does a row
for a host the code no longer names.

It reads URL string literals in the app and the Market module (Kotlin, Java, XML, Gradle) and sorts every host into one
of three kinds, because they need different rules:

  contacted   Folio's own code opens a connection to it. Must be a row of "Servers Folio contacts".
  opened      Folio only hands the link to the user's browser or another app, which contacts it, not Folio. Must be a row of
              "Links Folio opens in your browser" (a contacted host may not hide there; a link may sit in the first table).
  dev only    Debug and Folio Dev code, and a source served from the phone itself. A row of "Folio Dev builds only".

A host is "contacted" when it is written in a file that opens connections (see CONTACTING). That is a per-file rule, on
purpose: a link added to such a file has to be argued about, not waved through.

Hosts that are not known until the app runs (a Market source the person adds, the address a release lists for its own
download) cannot be listed by name. The tool does not pretend to: it prints the code paths that handle them
(USER_SUPPLIED), so a reviewer can see them, and it fails if a new file starts opening connections or a network library
is added, since the host list would no longer be the whole story.

What it does not see: see the "cannot see" lines printed at the end, and the docstring of NOT_SEEN.

    python3 tools/check-network-hosts.py
"""
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DOC = ROOT / "PRIVACY.md"

CONTACT_HEADING = "Servers Folio contacts"
OPEN_HEADING = "Links Folio opens in your browser"
DEV_HEADING = "Folio Dev builds only"

# Source sets that ship to everyone, and the ones that only Folio Dev and debug builds carry. Tests are not scanned: a
# fixture is not something the app does.
SHIPPED_SETS = ("main", "release", "fast")
DEV_SETS = ("debug", "dev")
MODULES = ("app", "market")
GRADLE_FILES = ("app/build.gradle.kts", "market/build.gradle.kts")
SUFFIXES = {".kt", ".java", ".xml", ".kts"}

# Hosts that are not network contacts wherever they appear, each with the reason. Comments, XML namespace attributes and
# tests are already skipped by where they appear; this is for literals in real code.
ALLOWED = {
    "schemas.android.com": "the Android XML namespace, read as an attribute namespace and never fetched",
    "www.w3.org": "an XML or SVG namespace, never fetched",
    "example.com": "RFC 2606 reserved name: an input hint, and the probe that asks which app is the default browser "
                   "(it only asks the package manager)",
    "example.org": "RFC 2606 reserved name, as above",
    "example.net": "RFC 2606 reserved name, as above",
}

# A source served from the phone itself (`adb reverse`); only Folio Dev switches it on, and it never leaves the phone.
DEV_ONLY_HOSTS = {"localhost", "127.0.0.1"}

# A file that opens connections. A host written in one is contacted; a host written anywhere else is only a link.
CONTACTING = re.compile(r"openConnection\(|UrlHttpClient\(|HttpsURLConnection|okhttp3|\bSocket\(|DownloadManager|NewsHttp\.get\(|FolioConnections\.client\(|FolioConnections\.open\(")
# Code that can reach the network, or show a page, in a way the host list would not see.
BROWSING = re.compile(r"\bWebView\b|CustomTabs|loadUrl\(")

# Every file that is allowed to open connections or embed a page, and what it does. A new file in this class fails the
# check until someone has read it and added it here: the host list is only the whole story while this list is.
KNOWN_CALL_SITES = {
    "app/src/main/java/com/mccal/folio/Roadmap.kt": "Settings > Roadmap: one GET of the roadmap file on GitHub",
    "app/src/main/java/com/mccal/folio/Supporters.kt": "the Supporters list: one GET of its file on GitHub",
    "app/src/main/java/com/mccal/folio/SoftwareUpdate.kt": "Software Update and the Beta Updates teaser: GitHub's API, "
        "the supporter worker, and the release download address the API (or the worker's redirect) returns",
    "app/src/main/java/com/mccal/folio/SupporterRenewal.kt": "Renew automatically: one request to the supporter worker",
    "app/src/main/java/com/mccal/folio/FolioConnections.kt": "how the Market, the Roadmap, the Supporters list and Software "
        "Update open a connection (Android 14's network engine, else HttpURLConnection); it names no host, its callers do",
    "app/src/main/java/com/mccal/folio/MarketSession.kt": "hands the Market its HTTP client (FolioConnections.client) and "
        "names Folio's own two sources, the supporter source and Folio Community Tweaks",
    "app/src/main/java/com/mccal/folio/MarketImages.kt": "pictures a Market package names, through the same client and "
        "only from the source's own host",
    "app/src/main/java/com/mccal/folio/WeatherRepository.kt": "the Weather widget: one GET of the forecast through NewsHttp, "
        "only to the one weather host, with the place rounded to two decimals",
    "market/src/main/java/com/mccal/folio/market/Http.kt": "UrlHttpClient, the one HTTPS client the Market uses "
        "(HTTPS only, no cookies, User-Agent: Folio)",
    "app/src/main/java/com/mccal/folio/NewsFeed.kt": "the Discover widget: one GET of the chosen news source's feed, "
        "through NewsHttp and only on that source's own host",
    "app/src/main/java/com/mccal/folio/NewsPictures.kt": "NewsHttp, the one client the Discover widget uses (HTTPS only, "
        "no cookies, User-Agent: Folio), and the pictures a feed names when Feed pictures is on",
}

# Files that name a host but hand the request to another file, so the connection call is not in the file that names the
# host. Each is (file, pattern that must still be in it, what it is); a pattern that no longer matches fails the check.
NAMES_FOR_ANOTHER_FILE = {
    "app/src/main/java/com/mccal/folio/WeatherModel.kt": (r"fun weatherUrl",
        "builds the forecast address from WEATHER_HOST; WeatherRepository fetches it through NewsHttp, limited to that host"),
}

# Code paths whose host is chosen by the person or by data fetched at run time, so it cannot be listed by name. Each is
# (file, pattern that must still be in it, what it is). Printed on every run so a reviewer sees them; a pattern that no
# longer matches fails the check, so the list cannot go stale.
USER_SUPPLIED = [
    ("app/src/main/java/com/mccal/folio/MarketSources.kt", r'url\.startsWith\("https://"\)',
     "a package's download address: a source's entry may name any https address, or a path on the source itself"),
    ("market/src/main/java/com/mccal/folio/market/SourceStore.kt", r'https://\$owner\.github\.io',
     "a Market source the person adds (a GitHub address becomes its GitHub Pages site); contacted only once added"),
    ("app/src/main/java/com/mccal/folio/MarketImages.kt", r"fun sameHost",
     "pictures of a source's packages, followed only on the source's own host"),
    ("app/src/main/java/com/mccal/folio/SoftwareUpdate.kt", r"browser_download_url",
     "the release APK's address is read from GitHub's (or the worker's) answer; the worker's redirect is followed by hand, "
     "without the supporter code"),
    ("app/src/main/java/com/mccal/folio/NewsPictures.kt", r"NewsHttp\.get\(image",
     "a story's picture: the address comes from the news feed (the outlet's own picture host), fetched only with Feed "
     "pictures on, over public https with at most three redirects"),
    ("app/src/main/java/com/mccal/folio/WebSearch.kt", r"fun customSearchUrl",
     "a web search address the person types in (opened in the browser, not fetched by Folio)"),
]

# Libraries that carry their own network stack, analytics or crash upload. None is used today; one appearing means the
# host list can no longer be trusted until someone has read what it contacts.
NETWORK_LIBS = re.compile(
    r"okhttp|retrofit|ktor|volley|glide|picasso|coil[\w.-]*network|firebase|play-services|crashlytics|sentry|appcenter|"
    r"analytics|amplitude|mixpanel|apollo|androidx\.webkit|androidx\.browser", re.I)

NOT_SEEN = [
    "hosts built at run time from data (a source's package addresses, the release APK address, redirects) are not named; "
    "the USER_SUPPLIED paths above are where they are handled",
    "hosts inside third-party libraries, the Android system and the apps Folio hands a link to are outside this scan",
    "a host written without a scheme (a bare 'example.org/path' or a regular expression) is not recognized as a host",
    "links to other apps (market://, obtainium://, mailto:) are not web hosts and are not listed",
    "whether a contacted host is only contacted when the person asked for it is a promise in the prose, not something a "
    "script can prove",
]

URL = re.compile(r"https?://([^\s\"'\\/?#)<>]*)")
HOST = re.compile(r"^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$")
LIBRARY = re.compile(r'(?:implementation|api|compileOnly|runtimeOnly|ksp|kapt|debugImplementation|releaseImplementation)'
                     r'\s*\(\s*"([^"]+)"')


@dataclass
class Occurrence:
    path: str
    line: int
    shipped: bool
    contacting: bool


@dataclass
class Scan:
    hosts: dict[str, list[Occurrence]] = field(default_factory=dict)
    dynamic: list[tuple[str, int, str]] = field(default_factory=list)
    call_sites: dict[str, list[int]] = field(default_factory=dict)
    libraries: list[tuple[str, str]] = field(default_factory=list)
    stale: list[tuple[str, str]] = field(default_factory=list)
    user_supplied: list[tuple[str, int, str]] = field(default_factory=list)

    def kind(self, host: str) -> str:
        """contacted, opened or dev, from where the host is written."""
        found = self.hosts[host]
        if host in DEV_ONLY_HOSTS or not any(o.shipped for o in found):
            return "dev"
        return "contacted" if any(o.shipped and o.contacting for o in found) else "opened"


def blank(text: str) -> str:
    """The text with everything but line breaks turned into spaces."""
    return re.sub(r"[^\n]", " ", text)


def strip_kotlin_comments(src: str) -> str:
    """Blanks `//` and `/* */` comments (Kotlin nests them; KDoc is one) but keeps strings, templates and line numbers."""
    out: list[str] = []
    stack: list[list] = [["code", None]]  # ["code", braces] inside a ${...}, ["str"], ["raw"]
    i, n = 0, len(src)
    while i < n:
        mode = stack[-1][0]
        c = src[i]
        if mode == "code":
            if src.startswith("//", i):
                j = src.find("\n", i)
                j = n if j < 0 else j
                out.append(blank(src[i:j]))
                i = j
            elif src.startswith("/*", i):
                depth, j = 1, i + 2
                while j < n and depth:
                    if src.startswith("/*", j):
                        depth, j = depth + 1, j + 2
                    elif src.startswith("*/", j):
                        depth, j = depth - 1, j + 2
                    else:
                        j += 1
                out.append(blank(src[i:j]))
                i = j
            elif src.startswith('"""', i):
                stack.append(["raw"])
                out.append('"""')
                i += 3
            elif c == '"':
                stack.append(["str"])
                out.append(c)
                i += 1
            elif c == "'":
                j = i + 1
                while j < n and src[j] != "'" and src[j] != "\n":
                    j += 2 if src[j] == "\\" else 1
                out.append(src[i:j + 1])
                i = j + 1
            else:
                if stack[-1][1] is not None:
                    if c == "{":
                        stack[-1][1] += 1
                    elif c == "}":
                        if stack[-1][1] == 0:
                            stack.pop()
                        else:
                            stack[-1][1] -= 1
                out.append(c)
                i += 1
        elif mode == "str":
            if c == "\\":
                out.append(src[i:i + 2])
                i += 2
            elif c == '"':
                stack.pop()
                out.append(c)
                i += 1
            elif src.startswith("${", i):
                stack.append(["code", 0])
                out.append("${")
                i += 2
            else:
                out.append(c)
                i += 1
        else:  # raw string
            if src.startswith('"""', i):
                stack.pop()
                out.append('"""')
                i += 3
            elif src.startswith("${", i):
                stack.append(["code", 0])
                out.append("${")
                i += 2
            else:
                out.append(c)
                i += 1
    return "".join(out)


def strip_xml_comments(src: str) -> str:
    """Blanks `<!-- -->` comments and namespace declarations (`xmlns:android="http://..."`), which name no server."""
    src = re.sub(r"<!--.*?-->", lambda m: blank(m.group(0)), src, flags=re.S)
    return re.sub(r'xmlns(?::[\w.-]+)?\s*=\s*"[^"]*"', lambda m: blank(m.group(0)), src)


def source_files(root: Path):
    """(path, shipped) for every file whose literals can end up in the app."""
    for module in MODULES:
        base = root / module / "src"
        if not base.is_dir():
            continue
        for variant in sorted(p for p in base.iterdir() if p.is_dir()):
            if variant.name in SHIPPED_SETS:
                shipped = True
            elif variant.name in DEV_SETS:
                shipped = False
            else:
                continue  # test, androidTest, testDebug: fixtures, not the app
            for path in sorted(variant.rglob("*")):
                if path.is_file() and path.suffix in SUFFIXES:
                    yield path, shipped
    for name in GRADLE_FILES:
        if (root / name).is_file():
            yield root / name, True


HOST_CONSTANT = re.compile(r'\bconst\s+val\s+(\w+)\s*=\s*"([a-z0-9][a-z0-9.-]*[a-z0-9])"')
HOST_REFERENCE = re.compile(r"^\$\{?(\w+)\}?$")


def host_constants(root: Path) -> dict[str, str]:
    """Kotlin `const val NAME = "host.name"` in shipped code, so `https://$NAME/...` can be read as the host it holds."""
    found: dict[str, str] = {}
    for path, shipped in source_files(root):
        if shipped and path.suffix == ".kt":
            code = strip_kotlin_comments(path.read_text(encoding="utf-8", errors="replace"))
            for name, host in HOST_CONSTANT.findall(code):
                if "." in host:
                    found.setdefault(name, host)
    return found


def scan(root: Path = ROOT) -> Scan:
    result = Scan()
    constants = host_constants(root)
    for path, shipped in source_files(root):
        rel = path.relative_to(root).as_posix()
        text = path.read_text(encoding="utf-8", errors="replace")
        code = strip_xml_comments(text) if path.suffix == ".xml" else strip_kotlin_comments(text)
        contacting = bool(CONTACTING.search(code)) or rel in NAMES_FOR_ANOTHER_FILE
        for match in re.finditer(CONTACTING.pattern + "|" + BROWSING.pattern, code):
            result.call_sites.setdefault(rel, []).append(code.count("\n", 0, match.start()) + 1)
        for match in URL.finditer(code):
            line = code.count("\n", 0, match.start()) + 1
            authority = match.group(1).rsplit("@", 1)[-1]
            host = re.sub(r":[^:]*$", "", authority).lower() if not authority.startswith("[") else authority.lower()
            if not host:
                continue  # a bare "https://" prefix check
            reference = HOST_REFERENCE.match(authority)
            if reference and reference.group(1) in constants:
                host = constants[reference.group(1)]
            if "$" in host or "{" in host:
                result.dynamic.append((rel, line, match.group(0)))
                continue
            if not HOST.match(host) or host in ALLOWED:
                continue
            result.hosts.setdefault(host, []).append(Occurrence(rel, line, shipped, contacting))
        if path.suffix == ".kts":
            for lib in LIBRARY.findall(code):
                if NETWORK_LIBS.search(lib):
                    result.libraries.append((rel, lib))
    for rel, (pattern, _what) in NAMES_FOR_ANOTHER_FILE.items():
        path = root / rel
        if not (path.is_file() and re.search(pattern, path.read_text(encoding="utf-8", errors="replace"))):
            result.stale.append((rel, pattern))
    for rel, pattern, what in USER_SUPPLIED:
        path = root / rel
        text = path.read_text(encoding="utf-8", errors="replace") if path.is_file() else ""
        match = re.search(pattern, text)
        if match:
            result.user_supplied.append((rel, text.count("\n", 0, match.start()) + 1, what))
        else:
            result.stale.append((rel, pattern))
    return result


def documented(text: str) -> dict[str, dict[str, int]]:
    """The hosts in each of PRIVACY.md's three tables: the backticked names in the first column of each row."""
    tables: dict[str, dict[str, int]] = {CONTACT_HEADING: {}, OPEN_HEADING: {}, DEV_HEADING: {}}
    current = None
    for number, line in enumerate(text.splitlines(), 1):
        if line.startswith("#"):
            title = line.lstrip("#").strip()
            current = title if title in tables else None
        elif current and line.startswith("| `"):
            for host in re.findall(r"`([^`]+)`", line.split("|")[1]):
                tables[current].setdefault(host.strip().lower(), number)
    return tables


def compare(found: Scan, tables: dict[str, dict[str, int]]) -> list[str]:
    problems: list[str] = []
    contact, opened, dev = tables[CONTACT_HEADING], tables[OPEN_HEADING], tables[DEV_HEADING]
    for title, rows in tables.items():
        for host, number in rows.items():
            if not HOST.match(host):
                problems.append(f"PRIVACY.md line {number}: '{host}' under '{title}' is not a plain host name")
    seen: dict[str, str] = {}
    for title, rows in tables.items():
        for host in rows:
            if host in seen:
                problems.append(f"{host} is listed under both '{seen[host]}' and '{title}' in PRIVACY.md")
            seen.setdefault(host, title)

    for host in sorted(found.hosts):
        kind, where = found.kind(host), found.hosts[host][0]
        place = f"{where.path}:{where.line}"
        if kind == "contacted":
            if host in contact:
                continue
            problems.append(
                f"{host} is contacted by Folio's code ({place}) but is not a row of '{CONTACT_HEADING}' in PRIVACY.md"
                + (f" (it is listed under '{OPEN_HEADING}', which is for links only)" if host in opened else ""))
        elif kind == "opened":
            if host not in opened and host not in contact:
                problems.append(f"{host} is a link Folio opens ({place}) but is not a row of '{OPEN_HEADING}' in PRIVACY.md")
            elif host in contact:
                pass  # over-declared is honest; a stale row is caught below only when the host is gone from the code
        else:
            if host not in dev and host not in contact and host not in opened:
                problems.append(f"{host} is only in Folio Dev or debug code ({place}) but is not a row of "
                                f"'{DEV_HEADING}' in PRIVACY.md")

    for host, number in sorted(contact.items()):
        if host not in found.hosts:
            problems.append(f"{host} has a row in PRIVACY.md (line {number}) but no code names it any more")
        elif found.kind(host) == "opened":
            problems.append(f"{host} is listed as contacted (PRIVACY.md line {number}) but the code only opens it as a "
                            f"link; move it to '{OPEN_HEADING}'")
        elif found.kind(host) == "dev":
            problems.append(f"{host} is listed as contacted (PRIVACY.md line {number}) but only Folio Dev code names it; "
                            f"move it to '{DEV_HEADING}'")
    for host, number in sorted(opened.items()):
        if host not in found.hosts:
            problems.append(f"{host} has a row in PRIVACY.md (line {number}) but no code names it any more")
        elif found.kind(host) == "contacted":
            problems.append(f"{host} is listed as a link only (PRIVACY.md line {number}) but Folio's code contacts it; "
                            f"move it to '{CONTACT_HEADING}'")
        elif found.kind(host) == "dev":
            problems.append(f"{host} is listed as a link (PRIVACY.md line {number}) but only Folio Dev code names it")
    for host, number in sorted(dev.items()):
        if host not in found.hosts:
            problems.append(f"{host} has a row in PRIVACY.md (line {number}) but no code names it any more")
        elif found.kind(host) != "dev":
            problems.append(f"{host} is listed as Folio Dev only (PRIVACY.md line {number}) but shipped code names it "
                            f"({found.hosts[host][0].path}:{found.hosts[host][0].line})")

    for rel, lines in sorted(found.call_sites.items()):
        if rel not in KNOWN_CALL_SITES and rel.startswith(tuple(f"{m}/src/main" for m in MODULES)):
            problems.append(f"{rel}:{lines[0]} opens connections or embeds a page but is not in KNOWN_CALL_SITES in "
                            f"tools/check-network-hosts.py; read it, make sure PRIVACY.md covers what it contacts, then add it")
    for rel in sorted(KNOWN_CALL_SITES):
        if rel not in found.call_sites:
            problems.append(f"{rel} is in KNOWN_CALL_SITES but no longer opens connections; remove it from the list")
    for rel, lib in found.libraries:
        problems.append(f"{rel} depends on {lib}, a library with its own network or analytics code; read what it contacts "
                        f"and list it in PRIVACY.md before it ships")
    for rel, pattern in found.stale:
        problems.append(f"NAMES_FOR_ANOTHER_FILE or USER_SUPPLIED in tools/check-network-hosts.py points at {rel} ({pattern}), which no longer "
                        f"matches; update the entry")
    return problems


def report(found: Scan, tables: dict[str, dict[str, int]]) -> str:
    lines = []
    for label, kind in (("contacted", "contacted"), ("opened in the browser", "opened"), ("Folio Dev only", "dev")):
        hosts = sorted(h for h in found.hosts if found.kind(h) == kind)
        lines.append(f"{label} ({len(hosts)}):")
        for host in hosts:
            first = found.hosts[host][0]
            more = len(found.hosts[host]) - 1
            lines.append(f"  {host}  {first.path}:{first.line}" + (f" (+{more})" if more else ""))
    lines.append("user-supplied or run-time hosts, not listed by name:")
    for rel, line, what in found.user_supplied:
        lines.append(f"  {rel}:{line}  {what}")
    handled = {(rel, line) for rel, line, _ in found.user_supplied}
    for rel, line, text in found.dynamic:
        if (rel, line) not in handled:
            lines.append(f"  {rel}:{line}  built from a variable, not covered by USER_SUPPLIED: {text}")
    lines.append("cannot see:")
    lines.extend(f"  {note}" for note in NOT_SEEN)
    return "\n".join(lines)


def main() -> int:
    if not DOC.is_file():
        print("PRIVACY.md not found")
        return 1
    found = scan()
    if not found.hosts:
        print("No hosts found under app/src and market/src; have the source folders moved?")
        return 1
    tables = documented(DOC.read_text(encoding="utf-8"))
    for title, rows in tables.items():
        if not rows and title != DEV_HEADING:
            print(f"PRIVACY.md has no '{title}' table (a heading with that name, then rows that start with `host`).")
            return 1
    problems = compare(found, tables)
    print(report(found, tables))
    print()
    if problems:
        print("PRIVACY.md and the code disagree about the servers Folio contacts:")
        for problem in problems:
            print(f"  {problem}")
        return 1
    contacted = sum(1 for h in found.hosts if found.kind(h) == "contacted")
    print(f"PRIVACY.md names exactly the {contacted} servers Folio's code contacts, and lists every link it opens "
          f"({len(tables[OPEN_HEADING])}) and Folio Dev only host ({len(tables[DEV_HEADING])}). "
          f"{len(found.user_supplied)} user-supplied code paths are not listed by name (above).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
