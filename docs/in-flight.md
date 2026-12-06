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

| Branch | What it changes | Files it holds |
|---|---|---|
| `test/screenshot-matrix` | UI matrix tests (Roborazzi PNGs, 200% text, en-XA and ar-XB) and pseudolocales in the debug build; test-only, no app code | app/build.gradle.kts (debug build type, test dependencies), .github/workflows/ci.yml, docs/standards/testing.md, docs/standards/accessibility.md |
| `fix/home-page-level-after-hinge-nudge` | Home pages that fit their pane no longer scroll by the 8 dp room under the last row, so a short upward drag cannot leave the right page 8 dp above the left. | `HomeWorkspace.kt`, `HomePageBottomRoomTest.kt`, `CHANGELOG.md`, `docs/dev-notes.md`, this file |
| `fix/home-edit-idle-under-sheets` | Home's edit wiggle pauses while a full-screen page (Settings, Market) covers Home (PR not opened yet) | CHANGELOG.md, Jiggle.kt, LauncherScreen.kt (the ProvideJiggle call only), docs/dev-notes.md |
| folder-size-by-count | Folders open at the size of their apps; the resize mark shows only in Home edit mode | CHANGELOG.md, docs/in-flight.md, docs/dev-notes.md, FolderPanel.kt, FolderSizing.kt, LauncherScreen.kt (one argument at the FolderPanel call) |
| `fix/large-text-rtl-polish` | Large text and right-to-left polish: menus size to their labels, Settings rows put the value under a long label, right-to-left text direction and number pairs. Cut from `feat/app-library-revamp`. | `CHANGELOG.md`, `AppContextMenu.kt`, `LauncherActionSheet.kt`, `IosControls.kt`, `MenuWidth.kt`, `Theme.kt`, `LauncherScreen.kt` |
| `feat/app-library-revamp` | App Library revamp behind the `LIBRARY_REVAMP` gate: editable categories (Change Category), Recently Added, small categories folded into Other, hold on tile icons; later slices add drag, the letter index, the Settings Categories page and the Hidden tile. Large-text and right-to-left fixes from the 30 Nov emulator pass (new `WordFit.kt`). Local only, not pushed. | `CHANGELOG.md`, `strings.xml` (en, ko, zh), `AppLibrary.kt`, `LibraryCategories.kt`, new `LibraryOrganizer.kt`, `AppContextMenu.kt`, `LibraryCategoriesPage.kt`, `WordFit.kt`, `LauncherModel.kt` (schema 12, `libraryOrganization`), `LayoutBackup.kt`, `LauncherScreen.kt` (menu call and library `onActions`), `HomeWorkspace.kt`, `HomeOverlays.kt`, `FeatureGate.kt`, `docs/standards/state-data.md`, this file |
| `simple-mode-combined` | Simple Mode preview behind the closed `SIMPLE_MODE` gate (beta scope sees it): the #372 and #431 designs in one, with people to call from the contact picker. Merge after the beta 2 build is cut so it ships in beta 3. | `CHANGELOG.md`, `strings.xml` (en, ko, zh), `SimpleHome.kt`, `SimpleSettings.kt`, `SimpleMode.kt`, this file |
| `release-070-beta2` | Bump to 0.7.0-beta.2: Dynamic Island app palette tint & rolling ticker, app shortcut menu palette tint, seamless unfolded two-page spacing, Nixie & Minimal StandBy clocks, interactive 4-card widget stack, dual-screen ambient lamp, left-screen widget stabilization. | `app/build.gradle.kts`, `CHANGELOG.md`, `docs/releases/0.7.0-beta.2.md`, this file |
| `icon-actions-picker` | Icon Actions picker for 0.7.0, behind `ICON_ACTIONS`: the catalog, the editor in Edit Icon and Settings › Gestures & Actions, menu rows, and the accessibility service description and PERMISSIONS.md paragraph (PRV-18). | `ActionCatalog.kt`, `IconActionsEditor.kt`, `IconActionsSettings.kt`, `IconEditor.kt`, `AppContextMenu.kt`, `LauncherScreen.kt`, `CustomizationSheet.kt`, `LauncherModel.kt` (`setAllIconActions`), `PERMISSIONS.md`, strings |
| cc-two-pane-editor | Control Center editor in two panes on wide windows (PR 664) | CHANGELOG.md, TopPanels.kt (ControlCenter's root and the gallery call only), CcControlGallery.kt, FeatureGate.kt, CcTwoPane.kt |
| beta4-cc-customize | Control Center and Home editing, Tips page, panel fold padding, crash reports (PR 656) | CHANGELOG.md, strings.xml (and values-b+ko, values-b+zh+Hans), app/build.gradle.kts, CustomizationSheet.kt, ControlCenterSettings.kt, FoldAvoidance.kt |
| better-bug-reports | Bug report form arrives with Screen picked and a short summary; Home state and Market packages in the full report; optional screenshots (PR not opened yet) | CHANGELOG.md, strings.xml (and values-b+ko, values-b+zh+Hans), what-to-test.json, BugReport.kt, Diagnostics.kt, HomeStateReport.kt, ReportAttach.kt, CustomizationSheet.kt (Help report dialog and Crash Reports card only), WhatToTestPage.kt, LauncherScreen.kt (one status hook), bug_report.yml |
| backup-everything | Back up everything (settings, theme, wallpaper, Market sources) and Import from Nova Launcher, for beta 7 (PR 701) | CHANGELOG.md, strings.xml (and values-b+ko, values-b+zh+Hans), LauncherModel.kt (restore and its Undo), LauncherScreen.kt (the restore message), CustomizationSheet.kt (Backup rows), Appearance.kt, BackupController.kt, LayoutBackup.kt, LayoutRestorePreview.kt, MarketSources.kt, MarketSession.kt, new SetupBackup.kt and NovaImport.kt, PRIVACY.md, docs/architecture.md, docs/standards/state-data.md, docs/sdk/threat-model.md |
| feat/wallpaper-customize-smoother | Wallpaper preview Customize: side panel on the open Fold, tighter bottom panel on the cover, animated toggle, smoother slider drags (stacked on fix/wallpaper-preview-pages, PR 705) | CHANGELOG.md, WallpaperPreview.kt, WallpaperTweakPanel.kt, HillsPattern.kt, CustomizationSheet.kt (wallpaper preview call only), docs/dev-notes.md |
| discover-widget | Discover widget: a Home card that opens the Discover feed, behind the closed `DISCOVER_WIDGET` gate (PR not opened yet) | CHANGELOG.md, strings.xml (and values-b+ko, values-b+zh+Hans), FeatureGate.kt, LauncherScreen.kt (opener and one preview label only), HomeWidgets.kt, WidgetPicker.kt, WidgetSizing.kt, LayoutBackup.kt, SmartWidgets.kt, DiscoverAvailability.kt, DiscoverWidget.kt |
| `fix/discover-page-controls-clear` | Google Discover's frame beside Home ends above the page controls and a bottom dock bar, and short of the side Back to Home and Search column; on Discover the bottom strip shows no Discover button or page list, one Back to Home | `CHANGELOG.md`, `LauncherScreen.kt` (Discover frame placement, rail column bounds, bottom strip on Discover), `LayoutModel.kt`, `HomeStrip.kt`, `docs/dev-notes.md`, this file |
| page-overview | Page overview: hide, show and reorder Home pages (PR 656) | CHANGELOG.md, strings.xml (and values-b+ko, values-b+zh+Hans), what-to-test.json, LauncherModel.kt, LauncherScreen.kt (dots, Edit menu, one overlay), LauncherActionSheet.kt, Focus.kt, new HomePages.kt and PageOverview.kt |
| dev-build-share-diagnostics | Share Diagnostics button on Folio Dev's build page | CHANGELOG.md, docs/dev-notes.md, DevBuild.kt, this file |
| `feat/cc-toggle-page-direction` | Control Center edit: a held toggle at the bottom edge carries to the next page, the top edge to the page before | CHANGELOG.md, docs/dev-notes.md, CcDrag.kt, CcSlotGrid.kt, CcDragTest.kt |
| `feat/closing-motion-batch` | Closing motion for the Home Edit menu, the app panel and the wallpaper preview (beta 7) | CHANGELOG.md, SurfaceExit.kt, LauncherActionSheet.kt (HomeEditMenu), AppPanel.kt, WallpaperPreview.kt (WallpaperPreviewDialog), LauncherScreen.kt (two open counters and the two call sites), StatusRail.kt (RequestFastFrames internal), SurfaceExitTest.kt, docs/dev-notes.md, this file |
| feat/home-drop-empty-pages | Leaving Home's edit mode drops empty Home pages, middle ones too; page looks, hidden pages and Focus pages follow (not pushed) | CHANGELOG.md, HomePages.kt, LauncherModel.kt (`dropEmptyPages`), LauncherScreen.kt (edit mode `around` hook, page overview open), new HomePagesPruneTest.kt, this file, docs/dev-notes.md |
| widget-picker-rounded | Widgets page (the widget picker) reaches the screen edges with rounded top corners and a soft, padded bottom edge; behind FeatureGate.WIDGET_SHEET it is a half or full height sheet over a dimmed Home (Lab option A) | CHANGELOG.md, docs/dev-notes.md, WidgetPicker.kt, new PickerSheet.kt, FeatureGate.kt (one gate), strings.xml (and values-b+ko, values-b+zh+Hans), LauncherScreen.kt (one inset hoisted, one argument), PickerBleedTest.kt, new PickerSheetTest.kt, this file |
| fix/home-ink-on-light-wallpaper | Text color on Automatic follows Smart clock ink's measurement behind Home's text (hysteresis, 10 s hold, fade); PERMISSIONS.md and PRIVACY.md wording, Customize hint | CHANGELOG.md, PERMISSIONS.md, PRIVACY.md, strings.xml (and values-b+ko, values-b+zh+Hans), HomeInk.kt, SmartClockInk.kt, ClockStyle.kt (`luminance` made internal), LauncherScreen.kt (one line), CustomizationSheet.kt (Text color hint), SmartHomeInkTest.kt, this file |
| `feat/b8-widget-resize` | Beta 8 workstream C (integration owner for `LauncherScreen.kt`): the widget resize preview is the frame Apply commits (shared `widgetFrame`), the handle follows the finger across the widget and app rows, edits commit with the rows of the screen Home is on, footprint and reason beside the handle, "Widget resized" and "Folder created" on the Undo pill, one provider sizing for the gallery and Add to Home Screen, folder dwell rules independent of the motion pass | `LauncherScreen.kt` (resize overlay, Undo pill, folder rules line, screen and grid publishing, two `homeWidgetGrid` calls), `WidgetResize.kt`, `HomeWorkspace.kt` (widget frame only), `HomeEditing.kt` (`widgetsOverlap`), `LauncherModel.kt` (`screen`, edit rows), `WidgetSizing.kt`, `WidgetController.kt` (`providerSizing`), `PinWidgetActivity.kt`, `FolderOrRoom.kt`, `strings.xml` (en, ko, zh: seven strings), new `WidgetResizePreviewTest.kt`, `changelog.d/feat-b8-widget-resize.md`, this file |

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
