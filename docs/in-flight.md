# In flight

Who is holding which files right now. Several sessions work on Folio at once, and the three-way edits to the
changelog, the roadmap and `strings.xml` that produced [the releases standard](standards/releases.md) all came from
nobody knowing what else was open (REL-6).

**Before editing a file more than one change is likely to touch, look here.** The list below is a courtesy, not a
lock: the real state is `gh pr list` and `git worktree list`. Keep it honest rather than complete.

## How to use it

- **Starting something that touches a shared file?** Add a row. Shared means `CHANGELOG.md`,
  `app/src/main/assets/roadmap.json`, `strings.xml`, `app/build.gradle.kts`, or a screen someone else is clearly in
  (`LauncherScreen.kt`, `CustomizationSheet.kt`, `MarketScreen.kt`, `LauncherModel.kt`, `MainActivity.kt`).
- **Finished, merged or abandoned?** Delete your row in that same pull request. A stale row is worse than no row.
- **Found a row that collides with your work?** Say so to that session before you start, or split the change so the
  overlap is one file rather than five.
- **A row is not a claim on a file.** Two changes to one file are fine when both know. What is not fine is finding
  out at merge time.

## Now

Refreshed 23 Dec 2026 from `gh pr list` and the remote branches; the beta 2 to beta 8 rows that were here had
all landed or closed (their history is in git).

| Branch | What it changes | Files it holds |
|---|---|---|
| `feat/island-motion` (PR 862) | Island grows out of the camera and shrinks back, calls over apps, full Samsung widgets unfolded | CutoutIsland.kt, EverywhereOverlay.kt, FolioTokens.kt, HomeSnapshotProvider.kt, island tests |
| `feat/tent-cover-lamp` (PR 863, draft) | Tent light in every tent, parked as work in progress since 21 Dec | DevCommands.kt, FoldBridgeActivity.kt, FoldTransition.kt, LightFades.kt, StandBy files |
| `dev/b10-crash-export` (PR 867) | Folio Dev copies its saved crash reports out for `adb pull` | DevCommands.kt (app/src/dev), DevCommandsTest.kt, docs/dev-mode.md |
| `fix/island-motion-review` (no PR, 21 Dec) | Island exit timing and private content; 7 commits not on `main` or in PR 862 | island files (check before touching CutoutIsland.kt) |
| `fix/b9-fold-live-followup` (no PR, 10 Dec) | Fold Live Home pictures and a radio group; 3 commits not on `main` | Fold Live files |
| `feat/071-shizuku-device-state` (no PR yet, on `feat/071-tent-fallback`) | Your tent card reads the tent's device-state ids once through Shizuku | ShizukuDeviceState.kt, IFolioShellService.aidl, DeviceStateTent.kt, StandByStands.kt, SystemBridge.kt, CapabilityBroker.kt, app/build.gradle.kts, AndroidManifest.xml, strings.xml |
| Older drafts: PRs 788, 784, 782, 711, 694, 481, 431, 372, 756 | Alarm ETA logic, Spotlight keyboard, Home swipe, network hosts check, Android look, plans | 782 holds LauncherScreen.kt and LayoutModel.kt; 784 Spotlight.kt; the rest are small or docs |

Dependabot's open bumps are left out: they touch only `gradle/libs` or `build.gradle.kts`, and
[REL-27](standards/releases.md) says when to take them.

## Worth knowing without a row

- **The Mockup Lab** (`docs/mockups/lab/`) is git-excluded from this repository and has its own private one,
  `folio-mockups`, cloned only inside the `folio-0.7.0` checkout. Commit lab work there the day it is made; its rules
  are in the lab's `STANDARDS.md` (`LAB-1` and on). The parity tests (`LabParityTest`, `LabSettingsParityTest`) skip
  unless Gradle's `folio.labDir` property points at the lab.
- **`docs/update-map.md`, `docs/plan.md` and `CLAUDE.md`** are excluded too, and have no history to fall back on: check
  the file times before you edit and back a file up first.
- **A squash merge changes patch ids**, so `git branch --merged` and `git cherry` both lie about whether a branch
  landed. Compare trees instead: `git merge-tree --write-tree origin/main <branch>` against `main`'s tree.
