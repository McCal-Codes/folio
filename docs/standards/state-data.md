# State and data standard (`STA`)

Folio has many kinds of state: installed apps, layout, widgets, appearance, Focus modes, tweaks, Market packages,
system status, and a lot of short-lived interaction state. The rule that holds them together is **one owner per piece
of state**, with every change flowing through that owner.

## State map

Every new piece of state gets a row here (or in its feature's KDoc) before it's built.

| State | Owner | Persistence | Survives |
|---|---|---|---|
| Drag position, magnification, press | The composable doing it | None | Nothing; cancelled on any interruption |
| Open folder, open Settings page, search query | Screen UI (`rememberSaveable`) | Saved instance state | Rotation, fold, process death |
| Installed-app catalog | `LauncherModel` (from `PackageManager` / `LauncherApps`) | `app_catalog` prefs as a cache | Rebuilt from the system |
| Home layout, dock, folders, widget placements | `LauncherModel` | `launcher/state` JSON, schema 11 when Hide in Landscape is also set for the unfolded screen, 10 when icon actions are set and 9 otherwise (`stateSchemaFor`), with migration backups | Everything; exported by Layout Backup |
| Widget bindings | Android (`AppWidgetHost`) + Folio's slot mapping | System + layout JSON | Reconnected on import, not copied |
| Icon actions (a swipe up, swipe down or double tap per app) | `LauncherModel` | `launcher/state` JSON, key `iconActions`, only when some are set | Everything; exported by Layout Backup |
| App Library arrangement (an app's chosen category by package, each category's name, hidden flag and place, the sort, and the Show Hidden in the App Library switch as `hiddenTile`, written only when off; Reset Categories keeps that switch) | `LauncherModel` via `LibraryOrganizer` | `launcher/state` JSON, key `libraryOrganization`, only when arranged; schema 12 then (`stateSchemaFor`), with a one-time `state_v11_backup` before the first such save, so an older Folio refuses it visibly instead of dropping it. Ignored, but kept, while `LIBRARY_REVAMP` is shut | Everything; in Layout Backup (without hidden apps' choices) |
| Appearance | `AppearanceStore` | `appearance` prefs | Everything; theme mode and accent are in a backup's setup section (`SetupPrefs`), the rest is not |
| What is behind Home | `LauncherModel` (see Gap below: three owners today) | `launcher/state` JSON, mirrored to `launcher_background` prefs for the wallpaper service | Everything; the choice and the framed photo are in a backup's setup section (the photo is left out first when the file would pass 8 MB), with the colors of Folio's own art |
| Focus modes and rules | `FocusController` | `focus_rules` prefs | Everything |
| Screenshot Mode's swap list (apps shown as the phone's own apps) | `ScreenshotSwap` | `screenshot_swap` prefs, key `rules`, only when some are set; not in `launcher/state`, so no schema change | Everything; not in Layout Backup (the list is private) |
| Private While Recording (switch) | `PrivateRecording` | `launcher` prefs, boolean `privateWhileRecording`, only the switch; beside `state`, not in it, so no schema change and an older Folio ignores it | Everything; in a backup's setup section (`SetupPrefs`) |
| StandBy 2's clock for each posture (clock, and each clock's color, font and size there) | `LauncherModel` via `StandByProfiles` | `launcher/state` JSON, in `tweakOptions.standby2` under names like `tent.clock` and `tent.bold.font`, only for a posture that was edited. No schema change, as for other tweak options: an older Folio drops these names on its next save and shows the tweak's one clock everywhere | Everything; exported by Layout Backup with the tweak's other options |
| Whether this phone is a Flip | `FlipPhone` | `launcher` prefs, boolean `foldIsFlip`, only once Home has seen a fold in a phone-sized window; beside `state`, so no schema change | Learned again; not in Layout Backup, since it describes this phone |
| Private view (on while Folio's windows are in a recording) | `PrivateRecording` (from the Android 15 recording callback) | None, in memory only, so a crash cannot leave it on | Nothing; read again when Folio starts |
| Dock places beyond six | `LauncherModel` | `launcher` prefs, key `dockMirror` (JSON `head` and `extra`), only when the dock holds more than six; the state's own dock holds six, so no schema change and an older Folio keeps a whole dock and ignores the key. A newer Folio uses it only if the first six are unchanged (`mergeDockMirror`) | Everything; in Layout Backup with the dock |
| Suggestions cutoff (Clear Suggestions History) | `SuggestionsHistory` | `launcher` prefs, long `suggestionsClearedAt`, only after a clear; beside `state`, not in it, so no schema change and an older Folio ignores it | Everything; never moves back; not in Layout Backup |
| Launch log and recent apps (feed Suggestions) | `RecentApps` | `folio` prefs, keys `launch_log` and `recent_apps`; emptied by Clear Suggestions History | Everything; not in Layout Backup |
| Market packages | Market repository | `filesDir/market` + records in layout JSON | Backup keeps records, reapplies changes |
| Market sources added by hand | Market repository | `filesDir/market` | Everything; a backup carries a plain https address and name, never the pinned key, so a restored source is confirmed by its fingerprint again |
| Settings in `launcher/state` that are not layout | `LauncherModel` | `launcher/state` JSON | Everything; in a backup's setup section, by the lists in `SetupBackup.kt` (layout, never, slot-numbered, settings). Hidden Apps, Spotlight's hidden list, badges, the active Focus, Simple Mode and packaged page effects are never in it, and a hidden app is named nowhere in it; a restore keeps this phone's settings for its own hidden apps |
| A backup waiting while a picker or review is open | `BackupController` | `layout_backup_pending` prefs for the step, `filesDir/layout-backup-pending` for the file | Until the restore finishes or is cancelled; a restart part way through a restore does not reopen the review |
| What a running restore replaced | `BackupController` | `filesDir/layout-restore-journal` (the allowlisted preferences, the wallpaper choice, the Home's settings, and a copy of the photo when the restore writes a new one) | Only while the restore runs. If Folio is closed part way, its next start puts the settings, preferences and wallpaper back and deletes it; the restored layout stays, with the one from before in Layout History |
| Hinge posture, window size | WindowManager (`LocalHinge`) | None | Recomputed |
| Battery, signal, ringer | `DeviceStatus` | None | Recomputed on start |
| Control Center volume (music stream) and brightness sliders | `SystemLevels` reads the system, one `LiveLevel` per slider shows it; the system stays the source of truth | None | Read again when the panel opens; observed only while it is composed |
| Island activity | `Island` / `IslandEvents` | None | Recomputed |
| Crash reports | `CrashLog` | `filesDir/crashes`, last 5 | Until shared or rotated |
| Supporter code, early-access switch, badge, Renew automatically switch and the day the worker was last asked | `Supporter` (and `SupporterRenewal` for the ask) | `folio` prefs, keys `supporter_code`, `supporter_beta_on`, `supporter_badge_since`, `supporter_auto_renew` (off by default, cleared with the code) and `supporter_renewal_asked`; the code is checked on the phone, so no account exists | Everything; removed together by Remove code; not in Layout Backup |

## Rules

### Ownership

- **STA-1 MUST** give every piece of state exactly one owner, and change it only through that owner. Other places
  read it or send events.
- **STA-2 MUST NOT** keep a second copy of durable state in a composable, a singleton or a second preference file.
- **STA-3 MUST** classify new state as transient, saveable, durable or system-backed, and put it in the table above.
- **STA-4 MUST NOT** let a missing app, a paused work profile or an unmounted package erase its placements. Missing is
  not deleted.

### Persistence

- **STA-5 MUST** version every saved format (`STATE_SCHEMA`, `LAYOUT_BACKUP_VERSION`, `"folioTheme": 1`) and migrate
  forward with a one-time backup of the old data before the first write.
  A new optional key needs no version bump in a file Folio imports and does not rewrite from its own fields, such as
  Layout Backup, when an older build simply ignores it. In a file Folio rewrites whole, such as `launcher/state`, an older
  build would drop a key it does not know on its next save and lose it without a word, so a save that contains the key is
  written with a newer schema number, and a save without it keeps the old one. An older build then refuses the newer file
  visibly (STA-6) and a phone that does not use the feature stays readable by every older build (`stateSchemaFor`). Both
  need a load test for the older save (STA-7).
- **STA-6 MUST** fail visibly: a layout that can't be read keeps a `state_damaged_backup` and tells the user, never
  silently resets.
- **STA-7 MUST** have a load test for each schema step (`LayoutLoadTest`) when the format changes.
- **STA-8 MUST NOT** load or parse large saved state on the main thread in new code.
- **STA-9 SHOULD** name preference files and keys as constants in one place per feature, not as repeated string
  literals.
- **STA-10 MAY** use `commit()` only where the process is about to die (crash, finish); comment why. Elsewhere use
  `apply()`.

### Backup and portability

- **STA-11 MUST** keep Layout Backup a portable description: widgets are reconnected, not copied; Market packages go in
  as records and reapply their changes. Settings go in only by allowlist (`SetupBackup.kt`), each with the type Folio
  reads, and never a password, token, account data, supporter code, location or private list. The only photo is the
  one behind Home, and it goes first when the file would be too large.
- **STA-12 MUST** keep `android:allowBackup="false"` unless an ADR changes it; the user's own export is the backup.

### Identity

- **STA-13 MUST** include the Android profile in an app's identity, and use the address helpers in `HomeEditing.kt`
  for cells (negative indices are real addresses: the leading workspace and Discover).

## Where Folio is today

Good:

- A single `StateFlow<LauncherState>`, a JSON state with schema 11 (10 or 9 for a phone that uses none of the newer keys), one-time backups per migration step, a damaged
  backup, and `LayoutLoadTest`.
- Profile-aware identities; paused profiles keep placements.
- Layout Backup at version 3 with legacy migrations, Market records reapplied on restore.
- The `commit()` calls are all on process-death paths, each with its reason.

Not yet:

- 18 preference files, many named by string literal (`"folio"` 12 times), 68 `getSharedPreferences` calls in 30 files.
- The layout loads on the main thread during model init (`LauncherModel.kt:227-235`).
- `LauncherState` is one object with about 76 fields.
- Services reach the model through a global weak reference (`FolioTiles.kt:19`).

## Gaps

| # | Work | Size |
|---|---|---|
| 1 | One `FolioPrefs` accessor with named files and keys | S |
| 2 | Load the layout off the main thread, with a placeholder frame (ties to the Doherty target in [PRF](performance.md)) | M |
| 3 | Consider DataStore for new settings (not a migration of the layout JSON, which works) | M |
| 4 | Split `LauncherState` (shared with CMP gap 1) | L |
| 5 | Load tests for schema < 2 and the `statusTop` fallback | S |
| 6 | One owner for what is behind Home. Today it is three: `LauncherState.systemWallpaper` in the layout JSON, `photoEnabled`/`photoId` in the separate `launcher_background` prefs owned by `LauncherBackgroundController`, and a third read path that parses the state JSON directly at `DuneWallpaper.kt:292`. Adding a library of art makes a fourth unless they become one choice (STA-1, STA-2) | M |
