# Releases standard (`REL`)

How work reaches a phone: branches, the changelog, version numbers, betas and what goes out beside a build.

The short version:

> **`main` is always releasable, notes are written where the work lands, and a version number means one build
> everywhere it appears.**

This standard exists because 0.6.7 nearly went out twice. A branch held `0.6.7-beta.2` and gave supporters four
features; `main` separately gained seven fixes and claimed the same number. Since the updater orders
`0.6.7-beta.2 < 0.6.7`, the fix-only build would have been offered to supporters as an update that quietly removed
what they were testing. Every rule below is aimed at that shape of mistake.

## Rules

### Branches

- **REL-1 MUST** keep `main` releasable. Every change lands as a topic branch and a squashed pull request, and
  `main` is the only branch anything is ever built from.
- **REL-2 MUST NOT** let a topic branch live long enough to hold a release. A branch that cannot merge within about
  two working days is too big: split it, or merge the finished part behind a gate that is closed (REL-4a). The limit
  was a week; on 6 Oct 2026 sixteen branches of one session were all more than a day old, three were stacked on each
  other, and `main` moved under them twice, which cost a day of rebasing that landing each one would not have.
- **REL-2a MUST NOT** hold more than five open topic branches at once in one session (a person, or an agent working
  in its own worktree). Three is the number the DORA research associates with teams that ship fast; five is the
  most this project can review. At the limit, land one, or park one (delete the branch after writing down what is
  left) before starting another. `bash tools/check-branches.sh` counts them and lists what has already landed.
- **REL-3 MUST** bring a topic branch up to date with `main` whenever `main` moves, not once at the end, and MUST
  NOT leave one behind `main` by ten commits or more: update it or close it. A branch that is both ahead and behind
  by double figures is a merge nobody can review. A stack of branches is at most two deep, and the lower one lands
  first.
- **REL-3a MAY** build a throwaway integration branch that merges several topic branches, to check they work
  together. It MUST NOT be built, tagged, published or handed out (REL-4), it is deleted once its topic branches land
  or after two days, and topic branches never wait for it: each lands on `main` on its own, behind its own gate.
- **REL-4 MUST NOT** build, tag or publish anything from a topic branch. If supporters need it, it goes to `main`
  first. There is no stable branch and no beta branch: one trunk, and the two audiences are separated by a gate in the
  build ([ADR 0007](../adr/0007-release-trains.md)).
- **REL-4a MUST** gate a feature that is not ready for everyone on the `beta` scope rather than holding it on a
  branch. A supporter sees it the day it merges; opening the gate is what shipping it means. Gate it at the entry
  point, not only in the UI, so hidden work costs nobody battery.
- **REL-4b** A stable release ships the same app as the beta before it, with gates open: the same code and resources
  under `app/` and `market/`, the same built-in Market source (`docs/sdk/source`, which the APK bundles) and the same
  Gradle setup, with only the version, the roadmap and the notes moved
  (REL-13). Nothing is ported, cherry-picked or rebuilt between the two. Docs, tools and tests may change in between,
  since nobody installs them. (Until 2 Oct 2026 this said "the same tree", which held a fix to a tool or a note back a
  whole release.)
- **REL-4c** A `hotfix/x.y.z.n` branch from a tag is the last resort. It is allowed in two cases: a breaking migration
  is mid-flight on `main`, or the bug is in the stable build's own update or supporter path, so only a new stable can
  show the person what is wrong (0.6.9.1, 10 Nov 2026). The pull request says which, carries the `release-exception`
  label, and the same fix goes on `main` for the next beta. It ships and merges back the same day.
- **REL-4d MUST** merge a hotfix back through its own branch off `main` (`merge-back-x.y.z.n`), not by merging `main`
  into the hotfix. The hotfix branch stays at the commit the tag names, and the merge-back gets CI, which GitHub does
  not run on a pull request that conflicts. Keep `main`'s version. `CHANGELOG.md` has different line endings on `main`
  and on a tag, so a hand merge conflicts on every line: take `main`'s file and insert the hotfix's section.
- **REL-5 MUST** name branches after the change, never after the agent, the session or the tool. No AI attribution
  in branch names, commit messages, pull request text or code comments.
- **REL-6 MUST** check [docs/in-flight.md](../in-flight.md), the other worktrees and the open pull requests before
  editing a file more than one change is likely to touch, and add a row there when starting on one: `CHANGELOG.md`, `app/src/main/assets/roadmap.json`, `strings.xml`, `app/build.gradle.kts`.
  Several sessions work on Folio at once.
- **REL-6a SHOULD** run `bash tools/check-branches.sh` at the start and the end of a working session: at the start to
  see what is already open before adding to it, at the end to delete the branches and worktrees that have landed.

### The changelog

- **REL-7 MUST** keep the notes for the next release on `main`, in a `## [x.y.z] - Unreleased` section, and add each
  change's line in the same pull request as the change.
- **REL-8 MUST NOT** accumulate release notes on a feature branch. Two branches each growing their own section for
  the same version is how a release ends up meaning two different things.
- **REL-9 MUST** write each line as what a person sees, not what the code does, and punctuate without em dashes.
  One line per user-visible change; invisible work gets no line.
- **REL-10 MUST** date the section in the version-bump commit, not before. `Unreleased` is the truth until then.
- **REL-39 SHOULD** write a change's lines as a file of its own, `changelog.d/<branch-with-slashes-as-dashes>.md`,
  holding the same lines under the same `### Added`, `### Changed` or `### Fixed` headings
  ([ADR 0014](../adr/0014-changelog-fragments.md)), so two branches never edit the same lines. A line added straight
  to the Unreleased section still counts for REL-7. `python3 tools/changelog.py check` must pass, and
  `tools/check-release-rules.sh` runs it. Never edit another branch's note; a dev build shows the notes waiting on its
  branch in What's New.
- **REL-40 MUST** fold the waiting notes into `CHANGELOG.md` with `python3 tools/changelog.py collect` before every
  version bump, beta or stable, so the tag's `CHANGELOG.md` holds every line: the site and Mr Folio read only that file.
  `collect` deletes the note files in the same commit. REL-13 fails a bump while a note still waits.

### Files and merges

- **REL-37 MUST** keep every tracked text file stored with LF. [.gitattributes](../../.gitattributes) makes git store and
  check out text as LF on every OS (`.bat` and `.cmd` keep CRLF in the working tree), so a tool that rewrites a file with
  CRLF cannot turn a 117-line change into an 11,850-line one. A path whose exact bytes are hashed or signed is marked
  `-text` there instead, so git never touches it. If you must convert a file, do it in a commit of line endings only
  (`git add --renormalize .`) and add that commit to [.git-blame-ignore-revs](../../.git-blame-ignore-revs).
  `tools/check-release-rules.sh` fails a pull request that stores a text file with CRLF.
- **REL-38 MUST** read a merge of `CHANGELOG.md`, `docs/in-flight.md` or `docs/dev-notes.md` before committing it. These
  three are append-only and every branch adds a line, so `.gitattributes` merges them with git's union driver, which keeps
  both sides and never stops with a conflict. The cost: when both sides change the same line, both versions stay, so a
  duplicate or stale line can appear. Remove it by hand; the same script fails an Unreleased changelog that holds one bullet twice.
- **REL-45 MUST** keep every relative link in the repository's Markdown pointing at a file that exists, and every
  rule ID a document cites defined in a standard. `tools/check-docs.py` checks both in CI. When a file moves or a rule
  is dropped, fix what points at it in the same pull request. On 6 Dec 2026 a merge dropped REL-44 and REL-44a and two
  pages went on citing them for two weeks.
- **REL-46 MUST** keep out of main a merge conflict marker, a note in capitals saying a change isn't ready (the script lists them), an em dash in text people
  read (strings, the app's JSON, Folio's packages, changelog notes, store metadata) and store text over its limit.
  `tools/check-text.py` checks them in CI; a store file published longer before the check keeps its length and no more.
- **REL-47 MUST** update `app/src/main/assets/roadmap.json` in the pull request that adds, opens, moves or drops a
  feature gate, and name the gate in the row's `gates`. `tools/check-roadmap.py` fails a gated row in the wrong release,
  under Later, or still Planned, and a gate for an unreleased version that no row names. Read the whole page against
  the changelog at every beta's candidate as well: rows with no gate (a change to the Market's own pages, say) can
  only be checked by reading. On 24 Dec 2026 the page had not been touched since beta 5.

### Versions

- **REL-48 MUST** keep `app/src/main/assets/what-to-test.json` for the beta being built: its `release` is the app's
  current `versionName` or the next beta (so the list can be prepared ahead), never an earlier one. A stable keeps its
  last beta's list, since REL-4b ships that beta's app unchanged. The bump commit to a
  beta updates the list to that beta's changes, within the page's item cap, and rewrites `docs/dev-notes.md` for the work
  since the last beta. Folio Dev's New build page shows only the dev notes added since the last release tag, and its beta
  lines come with `changelog.d/` folded in, so neither goes stale between a stable and the next beta. The words are the
  owner's to edit (REL-25). `tools/check-what-to-test.py` checks the release, the
  cap and empty titles in CI. On 24 Dec 2026 the list still said beta 8, and beta 9 shipped with it. The app shows the
  list only when its `release` is the build's `versionName` without build metadata, or the next beta; any other list is
  treated as none (`WhatToTest.fresh`), so Folio Dev at `0.7.1-beta.1+1425` never shows 0.7.0 beta 10's list.
- **REL-11 MUST** follow semver in `folioVersion`, and derive `versionCode` from it rather than writing it by hand,
  with REL-12's formula. Every new code must be larger than the last, whatever the formula was when the last one
  shipped. `folioVersion` is the version last cut, and a release build's `versionName` is exactly that. Folio Dev (the
  debug and `fast` builds) is named for the version it is working toward, with the build number as SemVer build
  metadata: `0.7.1-beta.1+1425`. Until tag `v<folioVersion>` exists, or at that tag's commit, it is `folioVersion`;
  after it, a beta's next beta, or a stable's or hotfix's next version from CHANGELOG.md's `Unreleased` heading
  (patch + 1 without one) as its first beta. Its `versionCode` comes from that name. The build number is
  `git rev-list --count HEAD`, left out in a shallow clone, and every build shows it in Settings > Software Update:
  "0.7.1-beta.1 (1425)". Anything that reads a `versionName` drops the `+` part before comparing.
- **REL-12** A fix on top of a release is a four-part version, `x.y.z.n`, and `versionCode` leaves eight slots per
  release for them (digit 9 is a rollback build's, REL-34): `(MAJOR * 10000 + MINOR * 100 + PATCH) * 10 + HOTFIX` ([ADR 0007](../adr/0007-release-trains.md)).
  A fix release never has to consume the number a feature release wanted, which is what went wrong on 23 Sep 2026.
- **REL-13 MUST** make the version bump its own commit, the last one before the tag, touching only the version, the
  changelog date, the roadmap's statuses for that release and its release doc.
- **REL-49 MUST** mark a version's release candidate, the beta meant to ship unchanged as the stable (REL-4b), with
  `val folioReleaseCandidate = true` beside `folioVersion` in `app/build.gradle.kts`: set in that beta's bump and set
  back to `false` in the stable's. `FeatureGateTest` then fails while a gate for that version is still shut, so a
  promise is kept before the stable bump rather than found by it, and fails on a stable still marked. REL-4b lets the
  stable differ from its beta in that line. On 25 Dec 2026 the 0.7.0 bump itself found Weather still shut.
- **REL-14 MUST** give every release a section in `app/src/main/assets/roadmap.json` matching its version, so
  `RoadmapTest` passes and Settings › Roadmap agrees with What's New. A stable's own section has no item still
  Building or Planned: each is marked done, or moved to the release it now belongs to, in the bump
  (`tools/check-release-rules.sh`, REL-14b). A section may carry an optional `subtitle`, its theme.
- **REL-15 MUST NOT** publish a stable release carrying less than a beta of the same version. Either the stable
  includes everything its betas had, or the beta line is renumbered before the stable goes out.
- **REL-16** A version number means one build. If what ships has to change after a beta, the number moves; the
  contents of a number never do.

### Betas

- **REL-17 MUST** cut betas from `main`, tagged `vX.Y.Z-beta.N`, published as pre-releases on the private
  `McCal-Codes/folio-beta` repository. A beta is a tag, never a branch.
- **REL-17a** Betas are not on a calendar: one goes out when there is something worth testing. That means anything
  touching how Folio updates, installs or checks a supporter code, since those paths cannot be tested any other way,
  and any feature a supporter would want to try (McCal, 23 Sep 2026).
- **REL-18 MUST** sign every build, beta included, with the release keystore. A different signer does not install
  over what is already on the phone, and Android's message for that says almost nothing useful.
- **REL-19** `versionCode` is the same across `beta.1`, `beta.2` and the stable, because neither the patch number nor
  the hotfix digit has changed. That is fine: Android refuses only a *lower* versionCode, and `SoftwareUpdate.isNewer` orders by the
  version name, so `beta.1 < beta.2 < x.y.z`.
- **REL-20 MUST** ship a beta first for anything that changes how Folio updates, installs or checks a supporter
  code, and let it sit with supporters for at least a day. Those paths cannot be tested any other way.
- **REL-20a** A hotfix cannot wait a day in a beta, so for one that touches an update or supporter path REL-20 is met
  by the same fix riding the next beta from `main`. Keep such a hotfix to what the person is told where it can be,
  and name any change to what is checked or sent in the pull request.
- **REL-21 SHOULD** say in the beta's notes what is worth trying, most-likely-broken first, and ask for the device,
  the screen and the version from Settings › What's New.
- **REL-44 MUST** keep a retrospective for every beta and every stable in `docs/releases/retrospectives/<version>.md`,
  from the template in [that folder](../releases/retrospectives/README.md). It is started when the first candidate is
  built, its lessons and actions are written before the tag, and what testers reported is added within a week of the
  release. It is blameless: for each bug it says how the bug got in, why the checks missed it and how it was found,
  never who. Every lesson ends in a numbered rule in a standard, a test, a tool or CI check, a tracked issue with an
  owner and a target release, or "accepted, no action" with the reason. `tools/check-release-rules.sh` fails a version
  bump while the previous version has no retrospective.
- **REL-44a MUST** read the last retrospective before the first branch of the next release, and open the new one with
  what happened to each action the last one left open. An action carried over twice is either done in that release
  or closed as accepted, with the reason.

### Updating

- **REL-33 MUST** make an update or supporter check say why when it leaves something out. "Folio is up to date" is
  only true when nothing was left out: an ended or unrecognized code, Early access or Beta Updates off, and a beta
  server that refused or could not be reached each get their own line, and a test covers every outcome (0.6.9.1, where
  all of them read as "up to date").
- **REL-34** Going back to an older version is a roll-forward. Android refuses a lower `versionCode`, so the older
  build is republished under a higher version (REL-16 still holds: the number means that one build), and the app
  lists it under Software Update › Older versions, never as an update, after offering a backup. A rollback build takes the top `versionCode` of the
  release family it is installed into (7009 in 0.7.x), so the hotfix digit runs 1 to 8 and 9 is reserved for it. It also
  means a hotfix or the final release of that family cannot install over a rollback: Folio offers only a release with a
  higher `versionCode`, which is the next family (`SoftwareUpdate.offerable`). The steps are in [the rollback runbook](../releases/rollback.md).
- **REL-35 MUST** open each line under Added in the Unreleased changelog with a bold title of 40 characters or fewer: What's New
  shows the title as the line. `WhatsNewTest` fails the build otherwise. REL-41 extends this to every heading for lines
  written from 0.7.0 beta 8 on.
- **REL-36 MUST** end every line in the Unreleased changelog with a hidden `<!-- beta N -->`, where N is the beta that first
  ships it (the one being written, until its bump). A beta's What's New shows only the lines tagged with its own number and
  keeps the earlier betas under Version History; the stable shows the whole release. Never retag a line when a later beta
  edits it, and never edit the tag of a shipped one. `WhatsNewTest` fails the build when a line is untagged.
- **REL-41 MUST** keep what Folio shows of the notes short: every line, under every heading, opens with a bold title of 40
  characters or fewer and a first sentence of 90 characters or fewer as read (a link counts as its words). What's New
  shows a line as that title and that sentence wherever it appears (features, Fixes and Improvements, Version History)
  and never cuts one with an ellipsis; the sentences after the first are for the full changelog, which the sheet's Full
  Changelog row opens. Write the first sentence about what the person will see, with no measurements and no cause.
  `python3 tools/changelog.py check` fails a note that breaks this, and `WhatsNewTest` fails the build for a line added
  straight to `CHANGELOG.md`. The 240 lines of 0.7.0 betas 1 to 7 were written before the rule and are not rewritten:
  What's New shows their title, and their first sentence only where it already fits.
- **REL-42 SHOULD** choose the four features What's New leads with, at release time, after `collect`:
  `python3 tools/changelog.py lead "Title" "Title" ...` moves the named Added lines to the top in the order given. The
  sheet leads with the first four Added lines of a beta in file order, so without this step it is whichever notes sort
  first by file name.
- **REL-43 SHOULD** put a line only a tester needs (a Folio Dev page, what a bug report holds) under `### For testers`.
  `CHANGELOG.md` keeps it; What's New leaves the heading out, except on Folio Dev. REL-9 still holds: work nobody can
  see gets no line at all.

### Building a signed beta on Windows

Learned shipping 0.7.0-beta.4 on 14 Nov 2026, where several of these each cost a failed run or a rewritten page. The
order is chosen so the release notes are written and checked once, before anything is tagged, and nothing after the
tag edits a file in the repository:

1. **Land the work.** The feature pull request keeps `folioVersion` at the previous beta (REL-13 fails a pull request
   that moves it and changes code) and adds its changelog line (REL-7), as a note in `changelog.d/` (REL-39) or a
   line in `CHANGELOG.md`. `main` squashes every pull request.
2. **Collect, then write and check the notes before the bump.** Run `python3 tools/changelog.py collect` on a branch
   from `main` and commit `CHANGELOG.md` with the deleted notes (REL-40); it can ride in the docs pull request below.
   Then name the four features What's New leads with: `python3 tools/changelog.py lead "Title" ...` (REL-42).
   Open a docs pull request with `docs/releases/<version>.md` and its row
   in `docs/releases/README.md` (REL-13 keeps the catalog out of the bump). Check every claim against
   `git diff v<previous> origin/main -- CHANGELOG.md app/src/main/AndroidManifest.xml` and `FeatureGate.kt` for what is
   early access. The notes carry no hash, no "draft" and no date that has not happened: they have the intro paragraph,
   `## What's new`, `## Fixed`, `## Please try first`, `## About the betas` and `## Verify it`, which points at
   `SHA256SUMS.txt` on the release. `scripts/publish-beta.ps1` adds the hashes, the version and the `versionCode` from
   the build itself. Run `python tools/check-release-notes.py <version>` from `main`: it fails on a missing section, a
   hash, DRAFT or a missing catalog row, and warns about changelog lines the notes never mention and about notes
   whose lead words appear nowhere in the changelog, the signature of the invented claims in beta 4's first draft.
3. **Bump in its own one-line pull request, and tag only after its CI run is green.** Wait until every job of the CI
   run on the bump's merge commit has passed, beta or stable; checks run locally are not enough (on 25 Dec 2026
   `v0.7.0` was tagged before GitHub had run the unit tests on the stable version, and had to be made again). Then
   run `tools/launch-check-fast.sh emulator-5554` from that merge commit (REL-32), tag it `vX.Y.Z-beta.N`
   (annotated) and push the tag.
4. **Make the release checkout with `git worktree add --detach C:/Users/<you>/dev/folio-<version> v<version>`.** Do not
   remove it with `git worktree remove --force` after a Gradle build: on Windows that can fail halfway, leave a
   folder that is no longer a worktree, and every git command in it then runs against the repository above it (the
   release script reads the wrong tag and the wrong tree). Check `git rev-parse --show-toplevel` before trusting any
   git output there.
5. **Build with `./scripts/release-signed.ps1`.** It runs Git Bash, not the `bash` PowerShell finds first, which is
   WSL's and sees neither the repository nor the signing variables. It checks the tag, the clean tree and the
   keystore, asks for the passwords as hidden input (they never go on a command line, in a file or in a chat), and
   compares the APK's certificate with the one every release carries. It also keeps R8's `mapping.txt` as
   `dist/Folio-<version>-mapping/Folio-<version>-mapping.txt`, beside the release folder so it is never uploaded; keep it for as long
   as testers have that build, since it is the only way to read their stack traces.
6. **Publish with `./scripts/publish-beta.ps1`, dry run first.** It checks the APK against `SHA256SUMS.txt`, the
   certificate and the `versionCode` it reads out of the APK, refuses a debuggable APK or one whose native libraries
   are not aligned for 16 KB memory pages (`zipalign -c -P 16`), refuses notes that still say DRAFT, and writes
   `dist/Folio-<version>/release-body.md`. Read that page, then run it again with `-Publish` and type `publish`: it
   creates the pre-release on `McCal-Codes/folio-beta`, downloads the APK back and compares the hash, and prints the
   catalog row. The date in the notes and the catalog was planned in step 2; if the release slips a day, fix the date
   in a docs pull request.
7. **Install the published build over the last signed stable, then open the Market with no code.** On a phone with
   tweaks set up, install the signed APK over the signed build of the last stable (for 0.7.1-beta.1, over 0.7.0), and
   check that it installs as an update and keeps Home and the tweaks. Then open the Market on a phone with no supporter
   code. Do it before the release is announced; a signed upgrade is the one path no emulator run covers.
8. **The keystore is `~/folio-release.jks`, alias `folio`, certificate SHA-256
   `bad8e099557b70c690e71a3fffe13561c8662c20612047ce1e2559a1c14d8441`.** `~/folio-release-2026.jks` was 0.6.5's wrong
   signer; an APK signed with it does not install over Folio (REL-18).
9. **`tools/launch-check-fast.sh` needs `MSYS_NO_PATHCONV` unset in Git Bash**, or adb and python receive `/c/...`
   paths they cannot open.

The signing key stays on this PC. Building signed releases in GitHub Actions would mean putting the keystore and its
passwords into the repository's secrets, which puts the one key every install depends on on a server; it was
considered on 14 Nov 2026 and not done.

### What goes out beside a build

- **REL-22 MUST** publish the APK's SHA-256 next to the download, in whatever message carries the link.
- **REL-23 MUST** run each release through VirusTotal, link the report, and say up front that a sideloaded launcher
  holding `REQUEST_INSTALL_PACKAGES` usually collects a heuristic flag or two from small engines.
- **REL-24 MUST** point at [PERMISSIONS.md](../../PERMISSIONS.md), and say when a release asks for something the
  last one didn't.
- **REL-25 MUST** use McCal's own words for anything supporters or users read: release notes, Ko-fi posts, replies
  to whoever reported the bug.
- **REL-26 SHOULD** keep a runbook per release in `docs/releases/`, written before the build, not after.
- **REL-29 MUST** treat a layout change as invalidating published pictures. When a change alters something visible
  in a screenshot that is already out (the site, `~/dev/folio-marketing`, a Ko-fi post, a store listing), list those
  pictures in the release's runbook and re-take them **when that release ships**, not when the change merges.
  Published pictures document what people can download, and the repository runs ahead of that.
- **REL-30 MUST** take a published screenshot from the build being released, or from the Mockup Lab matching it.
  The lab follows `main`, so a lab render is only fit to publish once `main`'s behaviour is the behaviour people have.
- **REL-32 MUST** start the optimized build on an emulator once before tagging, beta or stable, from the commit being
  tagged: `bash tools/launch-check-fast.sh emulator-5554`. It builds `:app:assembleFast` (R8, like the release),
  runs `tools/check-dex-registers.py` on it, installs it as Folio Dev, starts it and fails on a crash or when the
  process is gone. Debug builds and unit tests never run R8, so a fault R8 writes only shows when the optimized build
  starts: on 24 and 27 Oct 2026 the fast build died at launch with a `VerifyError` in Home's content lambda, which had
  grown past 256 Dalvik registers. `scripts/release-signed.sh` runs the register check on the release APK as well and
  stops when a Folio method crosses 256 that is not on the script's known list. A method that fails is split
  (`OwnMethod` in `LauncherScreen.kt`), never added to that list.
  CI's `registers` job runs the same check on the fast build of every push and pull request.


### Dependencies

- **REL-31 MUST** keep the roadmap's marks in step with the tags. A release section whose items are all `done` names a release that has its stable tag, and an item marked `beta` belongs to a release that has a `-beta.N` tag. Every install reads `roadmap.json` from `main`, so "done" for a release nobody can install is a promise the page cannot keep: shipped means tagged, not merged. `tools/check-release-rules.sh` checks it whenever a pull request changes the roadmap; the `release-exception` label waives it.
- **REL-27 MUST NOT** take a dependency bump that reaches the APK into a release already carrying a lot. Test-only
  dependencies (`baselineprofile`, `androidTest`) are safe whenever, because they never ship.
- **REL-28 MUST** bump the Android Gradle plugins together. `com.android.application` and `com.android.library` are
  pinned in the root `build.gradle.kts` and want the same version.

## Where Folio is today

- `main` is protected by CI (build, tests, lint) and every merge is a squash, so the history reads one change per
  line. Good.
- `versionCode` carries REL-12's hotfix digit since 0.6.7 (`app/build.gradle.kts`), checked by `VersionCodeTest`
  against the packaged manifest rather than a copy of the arithmetic, and `RoadmapTest`
  already fails when the app's version has no roadmap section. Good.
- `SoftwareUpdate.isNewer` (`SoftwareUpdate.kt:222`) implements semver ordering including pre-releases, with a test.
  Good.
- **0.6.7 broke REL-4, REL-7 and REL-8 at once**: `folio-beta-source` ran 12 commits ahead and 5 behind `main`,
  published `0.6.7-beta.2` from the branch, and grew its own `## [0.6.7]` section while a second section for the
  same version was written elsewhere. The fix was to merge the two rather than pick one ([#88](https://github.com/McCal-Codes/folio/pull/88)).
- Release runbooks exist for 0.6.5, 0.6.6, 0.6.7-beta.2 and 0.6.7, and they are genuinely written before the build.
  Good.
- Nothing yet connects a layout change to the pictures it makes wrong, which is why REL-29 exists. The Market's pane
  rule (#72, `THREE_PANES_DP`) is on `main` and in no tag, so 0.6.6, which is what the site documents and what people
  download, still draws three panes on a Fold's inner screen. The site's Fold screenshot is a real capture from
  22 Sep and is correct until 0.6.7 ships, at which point it has to be re-taken.
- REL-4b (on the stable's bump), REL-5 (AI credit in commits, the branch name and the description), REL-7, REL-10, REL-13, REL-16, REL-37 and REL-44 (on a bump) are checked by machine now: `tools/check-release-rules.sh` in CI, and guards at
  the top of `scripts/release-signed.sh`. Both name the rule they are enforcing in the failure, so the message is
  useful without opening this file.
- One feature is gated today: the Market, shut since 19 Sep 2026, due to open in 0.7.0.
- Retrospectives start with 0.7.0 beta 8 (REL-44). Before that, what a release taught lived in the tracker's handoff
  log and in session notes, and nothing made the next release start by reading it.
- `docs/in-flight.md` lists what each open branch is holding. It is a courtesy rather than a lock, and it only works
  if a row is deleted in the pull request that finishes the work.

## Gaps

| | What it takes | Size |
|---|---|---|
| 1 | ~~A written claim on shared files for concurrent sessions~~ (done: [docs/in-flight.md](../in-flight.md), named in REL-6) | S |
| 2 | Branch protection on `main` requiring the `release-rules` check, so nothing can be pushed straight to it and the check cannot be skipped by merging early | S |
| 3 | Betas published by CI from a tag, rather than by hand on the Mac, so REL-17 and REL-18 cannot be got wrong | M |

### Done

- REL-7 and REL-13 are enforced by `tools/check-release-rules.sh`, run as the `release-rules` job on every pull
  request. Waivable by labelling the pull request `no-changelog` or `release-exception`, so an exception is visible
  where the change is reviewed rather than in someone's shell.
- REL-12's hotfix digit is in the build, and `VersionCodeTest` checks the packaged manifest against the formula, that
  a fix sorts above its release and below the next one, that a pre-release shares its release's code, and that every
  code already published is below this build's.
- REL-4a's gates are `FeatureGate` (`FeatureGate.kt`), one entry per feature held back, each naming the day it was
  gated and the release it should open in. `FeatureGateTest` fails once that release arrives and the gate is still
  shut, so a finished feature cannot sit hidden and forgotten. The Market is the first entry, and
  `MarketAccess.isOpen` asks the gate now.
- REL-10, REL-16 and a reproducibility check are enforced by `scripts/release-signed.sh`, which refuses to build when
  the version's tag already exists on a different commit (building the tagged commit itself is fine), when the changelog has no section for the version, when a **stable** version's section
  still says `Unreleased` (a beta may be built undated), or when the working tree is dirty. `FOLIO_SKIP_RELEASE_CHECKS=1`
  is the way out for a build that will never be published.
