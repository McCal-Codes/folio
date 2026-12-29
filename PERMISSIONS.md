# What Folio asks for, and why

A launcher sees a lot of your phone, so here is every permission Folio declares, what uses it, and what happens if you
say no. You can check this list against `app/src/main/AndroidManifest.xml`; nothing is hidden behind a marketing word.

**Most of these are optional.** Folio's Home screen works with none of them granted.

| Permission | What it's for | If you don't grant it |
|---|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Checking for Folio updates, the roadmap, the Supporters list, and the Market sources you add. `ACCESS_NETWORK_STATE` also tells the status area and Control Center whether Wi-Fi is connected, and lets the update and Market refresh jobs wait for a network (`SoftwareUpdate.kt`, `MarketRefreshJob.kt`, `DeviceStatus.kt`) | Nothing to grant: Android gives both with the app, no prompt. With Software Update on Manual and no Market sources, Folio goes online only when you open Software Update, the Roadmap or the Supporters list |
| `POST_NOTIFICATIONS` | Telling you a Folio update is ready, and that Market packages you installed have updates, if you turn those notices on (`SoftwareUpdate.kt`, `MarketUpdateNotice.kt`) | No update notices |
| `PACKAGE_USAGE_STATS` | App suggestions, how often you open apps, for sorting, and today's screen time in Cabinet's panel if you turn that on (`Suggestions.kt`, `LayoutHistory.kt`, `Cabinet.kt`). You grant it on a separate system screen | Suggestions are off; nothing else changes |
| `MANAGE_EXTERNAL_STORAGE` | Only Duet's Wallpaper blur (Duet settings, with Duo Clip and Android's wallpaper): Android lets an app read the phone's wallpaper image only with All files access, and Folio reads nothing else with it. It reads the wallpaper to blur it with the fold, keeps nothing and sends nothing (`PhoneWallpaperCopy.kt`). You grant it on a separate system screen | Duo Clip still darkens the wallpaper but cannot blur it; choosing Folio background in Wallpaper blurs without it |
| `READ_CONTACTS` | People in Spotlight search (`Spotlight.kt`) | Search covers apps and settings only |
| `SET_ALARM` (`com.android.alarm.permission.SET_ALARM`) | Spotlight timers and alarms: typing "timer 10 min" or "alarm 7:30" shows a row that hands the timer or alarm to your clock app (`ClockHandoff.kt`). Folio never skips the clock app's screen, so the clock app shows it and you confirm it there; Folio sets nothing on its own. While an alarm of Samsung's Clock rings, Snooze and Stop in StandBy ask it to snooze or dismiss that alarm, and Stop asks it to dismiss a timer that ran out, without opening the Clock (`StandByAlarm.kt`). The row appears only when a clock app answers. Android gives it with the app, no prompt | Nothing to grant. Without it some clock apps refuse the hand-off, and the row does nothing |
| `READ_CALENDAR` | The next event in Up Next and Smart Stacks (`UpNext.kt`) | Those widgets say there's nothing to show |
| `ACCESS_COARSE_LOCATION` | Switching the appearance between light and dark at your local sunrise and sunset, if you pick that (`MainActivity.kt`) | Folio follows the system light/dark setting |
| `ACCESS_WIFI_STATE` | Whether Wi-Fi is connected, and its signal, in the status area and Control Center (`DeviceStatus.kt`). The network's name needs `ACCESS_FINE_LOCATION`, below | Nothing to grant: Android gives it with the app, no prompt |
| `ACCESS_FINE_LOCATION` | Showing the Wi-Fi network's name under the Wi-Fi mark and in Connectivity (`DeviceStatus.kt`). Android gives a network name only to apps with precise location, so the only place Folio asks is Settings › Notifications & Control Center › Show Wi-Fi network name. Folio reads just the name, once per network, and never your position; the name stays on the phone | The rail and Connectivity say Wi-Fi, as before |
| `ACCESS_NOTIFICATION_POLICY` | Turning Do Not Disturb on and off with a Focus, the Do Not Disturb control in Control Center, and the Do Not Disturb actions (`Focus.kt`, `TopPanels.kt`, `FolioActions.kt`). You grant it on Android's Do Not Disturb access screen | Focus changes everything except Do Not Disturb, the Control Center button opens that access screen, and the actions don't run |
| `WRITE_SETTINGS` | The brightness slider, rotation lock and screen timeout in Control Center (`TopPanels.kt`) | Those three controls are off |
| `WRITE_SECURE_SETTINGS` | Only the Night Light tile in Control Center, and only when it has been granted: it switches Night Light in one tap, and without the grant the tile opens Night Light's own page. Android lets an app change its protected settings only after it is granted once from a computer (`adb shell pm grant`), or, on a rooted phone, by the optional System Bridge: with root tested and your approval switched on in Settings › Advanced › System Bridge, a button there runs the same `pm grant` on Folio through root (`RootSettingsGrant.kt`). That page says whether it is on. It is declared so a later feature that changes a setting can work without Shizuku running | Nothing changes. It stays off, as it is for every app, until you grant it |
| `USE_BIOMETRIC` | Unlocking Hidden Apps with your fingerprint or face, or your screen lock (`CustomizationSheet.kt`). On a phone with no screen lock there is nothing to ask, so Hidden Apps opens straight away | Nothing to grant: Android gives it with the app, no prompt |
| `DETECT_SCREEN_RECORDING` | Knowing, on Android 15 and later, when Folio's own windows are in a screen recording or share, so Private While Recording (Settings › General › Advanced, off until you turn it on) can swap the apps you chose in Swap Apps and hide notification text, badge numbers and Hidden Apps until the recording stops (`MainActivity.kt`, `PrivateRecording.kt`). Android says only whether Folio's windows are in a recording, not what is recorded or by which app, and Folio stores and sends nothing about it | Nothing to grant: Android gives it with the app, no prompt. Below Android 15 the switch is not shown |
| `REQUEST_DELETE_PACKAGES` | Delete App (an app's menu › Remove App, or Delete App in the App Library) asks Android to uninstall that app (`AppRemoval.kt`). Android shows its own "uninstall?" confirmation every time, and nothing is deleted without it. Granted with the app, no prompt | Nothing to grant: without it, delete apps from Android's Settings |
| `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION` | Installing a Folio update you asked for (`SoftwareUpdate.kt`), and an app from a Market source if you turn that on (`MarketApkInstall.kt`) | Update the APK yourself, and Market apps can't be installed |
| `BLUETOOTH_SCAN` | AirPods battery without root, only if you turn on "AirPods battery (uses Bluetooth scan)" in Settings › Dynamic Island (for supporters and Folio Dev first). Android calls it Nearby devices and asks you when you turn the switch on. While AirPods are your connected headphones and the headphones card, that Settings card or the System Bridge AirPods card is on screen, Folio scans for at most 5 seconds, at most once every 30 seconds, filtered to the battery message AirPods broadcast, and stops at once when the card goes away, the screen turns off, Bluetooth turns off or the permission is taken back. It is declared `neverForLocation`, so Folio gets no location from it and asks for no location permission. Other people's AirPods are dropped as they arrive; nothing is stored, logged or sent (`AirPodsBle.kt`) | No AirPods battery from the broadcast; the headphones card shows what it showed before |
| `BIND_APPWIDGET` | Declared the way launchers do. Android never grants it to an app like Folio: adding a widget still asks you each time (`WidgetController.kt`) | No difference |

**Notification access** (the separate "Notification access" screen, not a manifest permission) is what lets the Dynamic
Island, Notification Center, badges, Cabinet and Lock Cover show notifications. Without it those features are empty;
Folio keeps working.

**Folio's accessibility service** (`SystemShadeAccessibilityService`, off until you turn it on) is how Android lets any
app open the system notifications and Quick Settings panels: there is no other way for an app to do it. It also shows
Folio's dock handle and Dynamic Island over other apps, if you turn those on. While an alarm rings and StandBy is up, it draws
StandBy above Android's pop-up for that alarm, never over another app (`StandByCover.kt`). And it runs Android's "global actions"
when you ask for one: Back, Home and Recents (Big Buttons and the dock), lock screen, screenshot, the power menu, split
screen, play/pause, closing the shade, and Android's accessibility All Apps menu, from Control Center, Folio's
actions and any Icon Action you set, each once, when you trigger it (`EverywhereOverlay.kt`, `ActionSpecs.kt`, `FolioActions.kt`, `TopPanels.kt`). It observes no events, cannot read the text or structure of other apps' windows, and cannot tap or type for you
(`SystemShadeController.kt`; `canRetrieveWindowContent` and `canPerformGestures` are off in `system_shade_accessibility_service.xml`).
It does hold Android's `canTakeScreenshot` capability, and a screenshot is of the whole display, not only Folio's own windows.
Folio asks for one in a single case: Folio's panels open over another app, Blur is on, Reduce Transparency is off, and the phone does not blur windows itself (One UI
turns that off). The picture behind the panels is then taken before the panel appears, shrunk at once to a few hundred pixels and blurred (`FrostBlur.kt`), and the
full-size picture is dropped as soon as it has been shrunk. The small blurred picture is shown behind the panels, kept only in memory, never saved, logged or sent, and
let go of when the panels close (`EverywhereOverlay.kt`). Settings › Blur at zero, or Reduce Transparency, stops it, and without it the panels sit on Folio's frosted
glass instead. Without the service, Home's swipe-down gestures use Folio's own Notification Center and Control Center, and Icon Actions that need it say so instead of failing. Two launchable entries, Folio Notification Shade and Folio Quick Settings
(`ShadeShortcutNotifications` and `ShadeShortcutQuickSettings`), use the same service so a button or gesture action on your phone that opens an app can pull the
shade down over another app; they ask for nothing new, show nothing, and do nothing without the service.

**Folio's Smart clock ink service** (`SmartInkService`, a second accessibility service, off until you turn it on in Android Settings ›
Accessibility) can take a picture of the screen, and does nothing else: it observes no events, cannot inspect windows and
cannot tap or type. Folio uses it only when Android's own wallpaper is behind Home, to choose light or dark text from what is
really behind it: for the Big Clock, and for Home's text (labels, status and page controls) when Customize › Text color is
Automatic. It is used only while Folio's Home is in front. The picture is measured beside the clock and behind Home's text and
thrown away at once, at most one every two seconds. For Home's text Folio asks for a picture only shortly after Home comes to
the front, when the wallpaper changes or Home's text starts following it, and once more a few seconds later to confirm a change; the Big Clock's pictures are
measured for it too. Only a few brightness numbers are kept in memory, nothing is saved or
sent (`SmartInkService.kt`, `SmartClockInk.kt`, `HomeInk.kt`). With Text color set to Light or Dark, the measurement is not
used for Home's text. It is a separate switch from the gestures service above. Both hold the
screenshot capability; the gestures service uses its own only for the panel blur described there. Without it, the clock's and Home's text color come from Android's wallpaper colors, as before.

**AirPods battery with root** (optional, System Bridge, for supporters and Folio Dev first) asks Android for no permission
at all. On a phone where you have tested root in Settings › Advanced › System Bridge, with Advanced options on, Folio runs
one fixed command as root, `dumpsys bluetooth_manager`, and reads the AirPods battery that Android's Bluetooth service
already holds. It runs only when you tap Refresh there, or when the headphones card appears with "Show on the headphones
card" turned on (off to start with), at most once every 30 seconds (`AirPodsBattery.kt`). Nothing is kept or sent; the
report you can copy replaces Bluetooth addresses and shortens device names. Turning system access off or Safe Mode stops it.

**Reading the tent through Shizuku** (optional, only for people who run [Shizuku](https://shizuku.rikka.app/)) asks
Android for no permission. Folio includes Shizuku's library and its provider (`rikka.shizuku.ShizukuProvider`, which
only Shizuku can reach, because it needs `INTERACT_ACROSS_USERS_FULL`, a permission Android gives only to the system and
the shell). Nothing happens unless Shizuku is running, you allow Folio in Shizuku's own prompt, and you tap Read it with
Shizuku on Settings › Fold & Displays › Your tent. Then Folio starts its own code as the shell user once, reads the
device state service's list of states (what `dumpsys device_state` prints), keeps only which state numbers are named
TENT, and lets go; Shizuku need not stay running after that (`ShizukuDeviceState.kt`). There is no command string
anywhere. The numbers are kept on this phone, never sent, and a setup backup leaves them out. Turning system access off
or Safe Mode stops it. Shizuku's library also adds `moe.shizuku.manager.permission.API_V23` to the built app, the way
Shizuku versions before 11 recognized an app; Folio does not use those versions, and the permission grants nothing else.

**Banking and payment apps** sometimes warn you, refuse to open, or ask you to turn off accessibility services while
any accessibility service is on, whichever app it belongs to. That is the bank's own fraud check, and it cannot tell a
service that reads nothing from one that reads everything. If a bank app does it, turning Folio's service off in
Android Settings › Accessibility is safe: Folio keeps working, and you can turn it back on afterwards.

## What Folio shares with Fold Live

Fold Live is a separate fold-animation app. Through a read-only provider (`HomeSnapshotProvider.kt`) it reads a picture
of the settled Home, Folio's own background, the rounded-corner setting and whether StandBy 2 is on. Pictures are kept
in Folio's cache, only while Fold Live is the chosen fold animation and is on, and are deleted when it is not.

Fold Live is signed with its own key, so the provider has no manifest permission: on every request it asks Android which
app is calling and lets in only a short list of package name and signing certificate SHA-256 (`FoldLiveAccess.kt`), or a
Fold Live build signed with the same key as this Folio. Any other app is refused, and so is everyone while Fold Live is
not chosen.

## What Folio never does

- **No ads, no analytics, no tracking, no accounts.** Nothing about you leaves the phone.
- **Network only for what you can see and switch off.** Software Update checks GitHub once a day by default
  (Automatic); set it to Notify Me to only be told, or Manual to check only when you ask. Beyond that, the roadmap and
  Supporters pages when you open them, and the sources you add, nothing else. Requests carry a plain `User-Agent: Folio`
  and no identifiers (a supporter's beta check also sends their code, see [PRIVACY.md](PRIVACY.md)), and everything is HTTPS ([`network_security_config.xml`](app/src/main/res/xml/network_security_config.xml)).
- **Contacts, calendar and notifications stay on the phone.** They're read to draw a screen and never uploaded.
- **Market packages get no Android permissions.** A package is data: it configures things Folio already does, and its
  page lists exactly what it may change. Folio never runs code from a source
  ([ADR 0004](docs/adr/0004-declarative-first.md)).
- **An app from a source is Android's to install.** Some listings are apps of their own, like a keyboard. Folio only
  downloads one if you turn on Settings › Market › Installing apps, checks it against the checksum the source
  signed, and then hands it to Android, which asks you before installing it and names the app.

## Checking a build yourself

Every release lists the APK's SHA-256. To check the file you downloaded:

```bash
shasum -a 256 Folio-<version>.apk
```

Every release is signed with the same key, and its SHA-256 is on [foliolauncher.com/download](https://foliolauncher.com/download/)
(some releases also attach it as `signing-certificate.txt`), so you can check it's the key that signed the last one.
Android won't let a build signed by anyone else update the Folio you already have.

An unsigned or sideloaded launcher deserves suspicion. If anything here doesn't match what you see in the code, please
[open an issue](https://github.com/McCal-Codes/folio/issues/new). That's a bug worth fixing.
