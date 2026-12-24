# 0014: Release notes are written as one file per change in changelog.d/, folded into CHANGELOG.md at release time

- **Status:** accepted by McCal, 2026-12-01 ("changelog fragments"). Built on `chore/changelog-fragments`.
- **Extends:** [0007](0007-release-trains.md) (one trunk; betas are tags) and the changelog rules REL-7 to REL-10,
  REL-35 and REL-36 in [the releases standard](../standards/releases.md). It changes where a line is written, not what a
  line says.

## Context

Every change that ships adds a line to the same place: the top of `### Added`, `### Changed` or `### Fixed` in the
`## [x.y.z] - Unreleased` section of `CHANGELOG.md` (REL-7). Several sessions work on Folio at once, each on its own
branch, so almost every pair of branches edits the same few lines. In the week this was written those conflicts were
resolved by hand about a dozen times, and when two branches edited the same line, both versions survived the merge and
the duplicate had to be found and deleted.

The well-known remedy is news fragments (towncrier's model, also called `changelog.d`): each change writes its own
small file, and a tool assembles them, so two branches never edit the same file.

Everything that reads `CHANGELOG.md` today, and what each needs:

| Reader | What it reads | What it needs from this change |
|---|---|---|
| `app/build.gradle.kts`, `bundleChangelog` | copies the file into the APK's assets | the waiting notes too, so a dev build from a branch shows its note |
| `WhatsNew.notes` (What's New sheet, Version History; on a dev build the whole release) | the bundled asset | nothing, once the bundle carries the notes |
| `TipsPage` (Tips cards from `### Added`) | the bundled asset, through `WhatsNew.notes` | nothing, as above |
| `WhatsNewTest` (newest section matches the version, Added titles of 40 characters or fewer, every Unreleased line has a beta tag) | the repository file | the same text the phone sees |
| `tools/check-release-rules.sh` REL-7 | counts lines in the Unreleased section at the merge base and at HEAD | count notes too, and check them |
| `tools/check-release-rules.sh` REL-13 | `CHANGELOG.md` is allowed in the version bump | allow `changelog.d/`, and refuse a bump that leaves notes waiting |
| `tools/check-release-notes.py` | lines added to `CHANGELOG.md` since the last tag | the waiting notes too, in case it runs before `collect` |
| `scripts/release-signed.sh` (signed, not changed) | the version has a section; a stable is not still `Unreleased` | nothing: `collect` runs before the bump |
| foliolauncher.com (folio-site repo) | `CHANGELOG.md` at the latest release tag | nothing: the tag's file holds every line after `collect` |
| Mr Folio (`tools/folio-bot/sources.mjs`) | released sections of `CHANGELOG.md` on `main` | nothing: it reads only dated sections, which `collect` has filled |
| People: the pull request template, CONTRIBUTING.md, the releases standard, README's link | the file on GitHub | the new way explained; the file stays the record |
| About 70 unit tests | `CHANGELOG.md` only as the marker of the repository root | nothing: the file stays |

Not readers, checked: `tools/announce-release.mjs` reads the GitHub release body, `scripts/publish-beta.ps1` reads
`docs/releases/<version>.md`, `tools/dev-builds.py` and the Folio Dev welcome page read `dev-build.json` (commits and
`docs/dev-notes.md`), and `fastlane/metadata/android/*/changelogs/` are written by hand per `versionCode`.

## Decision

1. **A note is one file per change**, `changelog.d/<branch-with-slashes-as-dashes>.md`. It holds the lines a person
   would have added to `CHANGELOG.md`, under the same `### Added`, `### Changed` or `### Fixed` headings, each ending in
   its `<!-- beta N -->`. It may hold several lines. The branch name keeps two branches from choosing the same file.
2. **Both ways count, with no flag day.** A line added straight to the Unreleased section of `CHANGELOG.md` still
   satisfies REL-7, so the open pull requests and local branches written the old way need nothing. REL-7 counts the
   Unreleased lines in both places at the merge base and at HEAD, and passes when the total grew.
3. **`CHANGELOG.md` stays the published record.** At release time, before the version bump, `python3 tools/changelog.py
   collect` folds every note into the Unreleased section and deletes the note files in the same commit. REL-13 refuses
   a version bump while a note is still waiting, so every tag's `CHANGELOG.md` is complete and the site, Mr Folio and
   `release-signed.sh` keep reading one file.
4. **Builds and tests read one generated file.** The `bundleChangelog` task writes
   `app/build/generated/changelog/CHANGELOG.md`: the repository's file with the waiting notes folded in by the same rule
   as `collect`. The app bundles it, and `WhatsNewTest` reads it, so a dev build from a branch that has only a note
   shows that note in What's New, and the tests check the text the phone sees.
5. **One tool owns the format.** `tools/changelog.py` has `check` (each note is well formed: a bold title of 40
   characters or fewer, a beta tag, no em dash, no line already written in `CHANGELOG.md` or another note), `preview`
   (the Unreleased section as it will read), `collect`, and `count`. `check-release-rules.sh` and
   `check-release-notes.py` call it instead of parsing lines themselves.

Added 4 Dec 2026 (McCal: notes in the app are short and to the point, the full changelog keeps the detail). `check` also
holds a note's first sentence to 90 characters, because What's New shows a line as its title and that sentence (REL-41),
and `lead` moves up to four named Added lines to the top after `collect`, because the sheet leads with the first four in
file order (REL-42). A separate short-summary field was not added: one text is written once, and any new hidden comment
would be posted as typed by Mr Folio, which strips only the beta tag.

The folding rule, the same in `tools/changelog.py` and in the Gradle task: notes are read in file-name order; each
heading's lines go straight under that heading in the Unreleased section, so they read newest first like a line added
by hand; a heading the section lacks is added at its end, Added, Changed and Fixed first.

### Why folding at release time, rather than something simpler

The simplest coexisting option is to never fold: keep notes in `changelog.d/` for good and teach every reader to look
there. That moves the cost to every reader, including two outside this repository (the site and Mr Folio) and one in
the signed release script, and it leaves `CHANGELOG.md` on GitHub missing the newest lines. Folding at release time
keeps all of those readers unchanged; only the build step, one test class and the two checks learn about notes.

## Consequences

- Two branches that each add a note never conflict over it. Two branches that each add a line the old way still can,
  until the old way falls out of use.
- The release manager has one more step: `collect` before the bump, which REL-13 enforces.
- The Gradle task repeats the folding rule in Kotlin (about 25 lines), because the Android build should not need
  Python. `tools/test_changelog.py` pins the rule in Python, and `WhatsNewTest` checks that every waiting note's line
  is in the bundled section, so a drift between the two shows up as a failing test.
- A note shows up in What's New on every dev build of its branch, under the Unreleased version, before it is merged.
- `changelog.d/README.md` explains the folder on GitHub; it is not a note, and `collect` leaves it.

### With the union merge on `chore/gitattributes`

That branch (not merged when this was written) marks `CHANGELOG.md`, `docs/in-flight.md` and `docs/dev-notes.md`
with `merge=union` as a stopgap. The two fit together: union merge takes the sting out of the old way while open
branches still write to `CHANGELOG.md`, and notes remove the shared edit for new work. Once the old way is out of use,
the union attribute on `CHANGELOG.md` is harmless (only `collect` writes to it then) and can be dropped. Union merge
alone is not enough, for the reason below.

## Rejected

- **Union merge alone** (`CHANGELOG.md merge=union`). It never reports a conflict, which is the problem: two edits of
  the same line both survive, which is exactly the duplicate this week's merges left behind, and lines from two branches
  can land in an order neither wrote. It hides the collision instead of removing it.
- **A custom merge driver** that understands the changelog's sections. It has to be installed in every clone and
  worktree (`git config` is not versioned), GitHub's merge button ignores it, and it is more code to trust than
  separate files that cannot collide.
- **A changelog generated from commit subjects.** Folio's lines are written for people (REL-9) and carry a beta tag
  (REL-36); commit subjects are written for developers, and a squashed pull request has one subject for what may be
  several lines or none. The bold title What's New shows (REL-35) has nowhere to live in a subject.
