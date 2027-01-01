# 0015: Tweaks that ship code are their own apps, linked to Folio by one small versioned contract

- **Status:** proposed, 2026-12-28, for McCal to accept
- **Answers:** the open line in [0004](0004-declarative-first.md), "separate-APK extensions over IPC are left for a later
  decision". **Extends:** [0008](0008-platform-architecture.md) (the extension platform layer),
  [0011](0011-system-bridge.md) (the broker and a version handshake) and [0013](0013-package-compatibility-fields.md)
  (`requires.features`, `slot`). Replaces none of them.

## Context

The owner's goal (10, 12 and 16 Dec 2026): Folio is a bare launcher, everything else is a tweak, and tweaks are developed
and updated apart from Folio, the way Cydia and Sileo work. Today a package is data. The StandBy 2, Duet, Cabinet and
Harborline packages only switch on code that is compiled into Folio, so a new StandBy feature needs a new Folio. Two
things already update alone: page effects (data) and Fold Live (an app of its own).

Folio already serves one link to another app: the Home picture link (`link.homeSnapshot`). `HomeSnapshotProvider` hands
Fold Live pictures of Home, and `FoldLiveAccess` checks the caller's signing certificate. There, who the caller is and
what it may read are one list.

A Cydia tweak's code is loaded into the running home screen. Folio can't do that: ADR 0004 keeps downloaded code out of
Folio's process, a crash in loaded code is a crash of Home, and since Android 14 code an app loads at run time must sit
in read-only files. Android's own unit of separately shipped code is an app.

The 0.8 extension research set eight principles the owner adopted on 12 Dec 2026:
shared code, not a shared service (P1); the Market never in the live path (P2); one owner per kind of state (P3); a
small versioned interface (P4); identity, compatibility and permission as three checks (P5); connection loss as normal
(P6); one owner per exclusive surface per display (P7); limits in the contract (P8). It also named five demonstrations to
pass before the ecosystem grows. This record turns those into decisions.

## Decision

### 1. Three kinds of tweak, and code only in one of them

| Kind | What the package holds | Where it runs | Updates apart from Folio |
|---|---|---|---|
| **Looks** | Data: clock faces, colors, curves, presets | Folio draws it | Yes |
| **Own app** | An Android app the Market installs | Its own process | Yes |
| **Part of Home** | Nothing new: the code stays in Folio | Folio | Its looks do; its code needs a Folio release |

**Anything that draws Home while it is touched, or animates every frame, stays Part of Home** (Duet, Flipbook,
Harborline, Palette, Cabinet, Roll Call). Asking another process for every frame is slower and breaks more (P8). Those
tweaks grow through Looks packages.

### 2. An Own-app tweak owns its whole window; Folio decides when it has the screen

- **No remote UI inside Folio's window in version 1.** A full-screen surface (StandBy, a desk clock) is the tweak's own
  activity. Folio starts it on the display Folio chose (`ActivityOptions.setLaunchDisplayId`) when its conditions hold
  (pose, charging, idle), and takes the screen back when they end or the tweak stops.
- **Folio is the one arbiter of exclusive surfaces, per display** (P7). A built-in surface and a tweak that replaces it
  share a 0013 `slot`, so only one is ever on.
- **The tweak owns its settings** (P3) and shows them on its own screen; Folio's Settings row opens that screen. Folio
  owns the layout of Home.
- **Embedded cards come later, through their own contract**: Android's app widgets first, and `SurfaceControlViewHost`
  (which draws another app's UI inside a window without a message per frame) only if widgets can't do the job.

### 3. One link, served by Folio, with three separate checks on every call

- Folio exports one bound service, the **Tweak Link**, with an AIDL interface. **Tweaks bind to Folio; Folio never
  binds into a tweak.** The caller is known from the binder (calling uid, then package, then signing certificate), never
  from anything it says about itself.
- **Identity:** the certificate matches the one the source that installed the package pins for that package id. Trust
  follows the sources a person adds, as in Sileo. Installing from a file or an unknown source works after one warning,
  and the package is marked as such.
- **Compatibility:** the tweak names the link versions it supports; Folio offers one integer `LINK_VERSION`, separate
  from Folio's own version. Outside the range the page says "Needs a newer Folio" or "Needs an update" and nothing else
  happens. The installed version is left alone.
- **Permission:** each kind of data is a capability id the package lists in `requires.features`, as 0013 already works:
  `link.posture`, `link.theme`, `link.media`, `link.alarms`, `link.notifications.count`, `link.notifications.content`.
  The broker derives the tier. Anything that carries personal content is asked per tweak and is off by default. Grants are
  checked on every call and every delivery, not only when the tweak connects, so revoking one stops delivery at once.
- **One link, not two.** The Home picture link comes under the same rules: `FoldLiveAccess`'s certificate check becomes
  the identity check, and `link.homeSnapshot` is its capability. A new capability is added the way that one was: the
  Market's capability list (`PackageManifest.kt`), `capability-access.json`, the manifest schema and the format docs.
- **A tweak never gets Folio's elevated access.** No Shizuku, root or accessibility pass-through, ever (0008: packages
  never inherit privilege; 0011: no shell for packages).

### 4. Snapshot first, then updates, and a lost connection is normal

- Every subscription answers with a snapshot (a session id and the time it was taken), then one-way updates. After any
  reconnect the tweak takes a fresh snapshot.
- **Folio never waits on a tweak.** Calls into a tweak go through the callback it handed over when it subscribed, and
  are `oneway`; calls from tweaks are answered from state Folio already holds; nothing on Folio's main thread blocks on
  the link.
- Folio watches each linked tweak (`linkToDeath`). If one dies while it has a screen, Folio takes the screen back (the
  built-in surface or Home). Three deaths in ten minutes turn that tweak off, with one note and a Turn on again button.
  The rest of Folio is untouched.
- An action a tweak asks Folio for reports accepted, completed, failed or unknown. An unknown result is never retried on
  its own (P6).

### 5. Limits are written into the contract (P8)

- Updates are coalesced to at most about four a second per subscription; events a person must not miss (an alarm going
  off) go at once. Media position travels with the time it was read and the playback speed, so a tweak moves its own
  progress bar without an update every second.
- Pictures go as a content URI with a temporary read grant, never as a bitmap inside a message, and at most 512 px on
  the long side. Strings are capped, lists are paged.
- Work only while needed: a subscription stops publishing while no screen is shown and the tweak has said it is in the
  background. A tweak that fails or floods gets backoff.

### 6. Shared code is a library, not a service (P1)

- **An SDK** (`:sdk:tweak`, MIT like Folio): the AIDL, the message types, a client that connects, agrees on a version,
  reconnects and takes a fresh snapshot, and Folio's design tokens (colors, type sizes, springs, radii) so a tweak looks
  like Folio without asking Folio at run time.
- **Old clients keep working.** Each released link version keeps a frozen test client in Folio's tests, and a change
  that breaks one fails CI. AIDL methods are only added at the end, never moved or removed; every message type carries a
  version and stays readable by older code.

### 7. The Market installs and updates; it is never in the live path (P2)

- The Market installs Own-app tweaks the way it already installs Fold Live, and records which source pinned which
  certificate. Sources gain one field for an Own-app package, its signing certificate's SHA-256, checked before install
  and again by the link (a format change, decided with the field's exact name when step 2 starts). Updates are ordinary app updates (Android already insists on the same certificate). Going back to an
  older version stays a power option, as in Sileo.
- At run time the link reads only what is on the phone: no network, and a source that disappears changes nothing.
- **Safe Mode** starts Folio with the link refusing every bind and every screen taken back. The System Bridge switch
  does not govern the link, because the link holds no elevated access.

## What it costs

- **A tweak with code is an app.** It shows in Android's app list, asks for its own Android permissions, and from 2027
  its developer must be registered under Android's developer verification to install on certified phones. Folio can't
  change that.
- **More moving parts:** a public interface that has to stay compatible, a second process for each running tweak, and
  screens handed between two apps, which a person may see as a short transition.
- **Two StandBys for a while:** Folio's own and the app would live side by side for at least one release.

## Not chosen

- **Loading tweak code into Folio** (a class loader over a downloaded file): a bad tweak would crash or freeze Home, it
  needs read-only code files on Android 14 and later, and it reverses 0004.
- **Scripts** (the reserved `script` kind): may come later for small rules; not a way to draw screens.
- **A tweak's UI drawn inside Home's window every frame:** breaks P8. `SurfaceControlViewHost` stays the candidate for
  embedded cards (decision 2).
- **Folio binding into each tweak's own service:** every bound tweak would be kept running at Home's priority, costing
  memory and battery while nothing shows it (P8), and grants would be spread over many services. One link that Folio
  serves keeps one owner of grants (P3, P5), and a tweak runs only while it needs to.

## Order of work, each step reversible

1. **Separate development, same app** (step 1 of the December plan): StandBy moves into a `:tweaks:standby` module and
   the shared tokens into a `:ui-tokens` module. Nothing changes for people using Folio.
2. **The link in Folio Dev only**, behind a new gate: the service, the three checks, the `link.posture` and `link.theme`
   capabilities, death handling, and the frozen test client.
3. **The first Own-app tweak: the desk games clock (T19).** It needs only the pose, a display and the theme, so it
   tests the link and not StandBy. On a real Fold it must pass the five demonstrations: Home works without it; the Market
   can be offline; the tweak can die without freezing Home; revoking access stops delivery; folding never shows two of
   anything.
4. **StandBy as its own app**, only after step 3 passes and the owner agrees: media, alarms and notification
   capabilities; Folio hands over its saved StandBy settings once and then stops reading them; the screen saver moves to
   the app's own; the cover glow is started from the app. The built-in StandBy stays as the fallback for a release.
5. **Outside authors:** the SDK is published, and code tweaks from any source are allowed with Sileo's one warning,
   only after steps 3 and 4 have shipped in a stable release.

## Open questions for the owner

1. Until step 5, are code tweaks limited to approved developers (as Market approval works today), or allowed from any
   source with the warning from the start?
2. Notifications: one grant for counts and content, or two (counts without asking, content asked)? Two is recommended.
3. Once StandBy is an app, how long does the built-in StandBy stay as the fallback: one release (recommended), or until
   the app does everything the built-in one does?
4. The SDK's license: MIT like Folio (recommended), so authors can license their own tweaks however they like.
