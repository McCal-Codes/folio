# Panels standard (`PNL`)

Control Center and Notification Center are the two surfaces people pull down all day, over Home and over other apps. This
standard keeps them fitting, readable, truthful and calm. It builds on [Design](design.md), [Dynamic UI](dynamic-ui.md),
[Interaction](interaction.md), [Adaptive layout](adaptive-layout.md), [Accessibility](accessibility.md) and
[Privacy](privacy-permissions.md); where they disagree about a panel, this one is more specific.

> **A panel fits its window, says only what Android lets it say, and never makes the person work to reach a control.**

(McCal, 25 Oct 2026: "you shouldn't have to scroll in it", "don't overlap things", "it shouldn't look choppy, but better
than Apple", "there should be some standards for the control center and notification center too".)

## Rules

### Fit

- **PNL-1 MUST** keep the Controls pages of Control Center free of scrolling. What does not fit goes to another page (the
  page strip counts it), never to a scroll. Lists, such as the notification list, scroll: that is what a list is for.
- **PNL-2 MUST NOT** overlap: the header, the pages, the page strip, the plate, the system bars, the camera cutout and the
  hinge never cover one another. When a window is too short, first move the chrome (the page strip goes into the header),
  then paginate; do not shrink a tile below its floor. Adding a control never shrinks a tile: the height is fitted to what must stand
  on the first page (the sliders and the modules), so the same window and size give the same cells and the rest paginate.
- **PNL-3 MUST** work the size of every cell, gap and column out of the window and the size the person chose
  (`controlCenterGrid`), never out of a device name ([ADP](adaptive-layout.md)). No fixed ceiling on a list's height; a card
  is at most two thirds of the window.
- **PNL-4 MUST** prove PNL-1 and PNL-2 by test: every screen in `screen-matrix.json`, both orientations and as a split
  half, at each size, with the starting controls and with all of them (`ControlCenterFitTest`). The test covers every
  option that changes the layout (the page rail is off by default, so it needs its own case: `CcRailTest`), every text
  size up to 2.0, and everything the layout draws: a part added to a panel updates the height model in the same change,
  and a model the layout relies on is held to the drawn Compose by a Robolectric test with
  `GraphicsMode.NATIVE` (the legacy mode fakes text sizes; `CcRailDrawnTest`). Two parts that share a box are placed
  against each other's measured size, never aligned independently. (The beta 6 rail overlap: the Wi-Fi and cellular
  marks were drawn but left out of the model, and the page buttons were centered without regard to them.)

### Readability

- **PNL-5 MUST** give a tile a 48 dp touch target ([A11Y](accessibility.md)); its picture may be smaller but not under 40 dp.
- **PNL-6 MUST** keep white text on the starting look at 4.5:1 or better over any wallpaper or app (WCAG 1.4.3), measured, not
  judged. Measured on the Lab's backdrop: Clear glass 3.5:1, Frosted 9.3:1 (dark tiles, no plate), Solid 10.6:1. Clear glass, the start, adapts: the dim and the tiles darken only as far as the
  backdrop's brightness needs to keep 4.5:1 (`ccClearTone`), so a dark wallpaper stays light and a bright one gets a stronger dim.
- **PNL-7 MUST** take every color and radius from `FolioColors`, `FolioGlass` and `FolioRadius`; no new raw values.

### Backdrop and motion

- **PNL-8 MUST** draw the backdrop once: one screenshot, shrunk and blurred once off the main thread, drawn as an image at
  full strength (at 94% the sharp screen behind it measured 3.5% through the dim, enough to read a widget's text).
  Never blur per frame and never per tile. Where a picture is not possible (a secure window, the service not allowed, a slow
  phone) the frosted stand-in shows, so the panel never waits on it. Spotlight over Home uses the same picture, under its scrim.
- **PNL-9 MUST** cover every pixel of the window with the dim, edge to edge, including under the cutout and the bars. Check it
  by measuring the dim against Home row by row (it was 0.57 at every row on the Fold 8 cover and the phone emulator).
- **PNL-10 MUST** open and close on springs from `FolioMotion`; the blur and the dim fade in and out rather than pop;
  Reduce Motion fades instead of sliding ([DYN-6, DYN-11](dynamic-ui.md)). Nothing flashes or strobes (WCAG 2.3.1).
- **PNL-11 SHOULD** hold the first frame back rather than show a jump: if the backdrop arrives within about a quarter of a
  second it fades in, and if not the frosted stand-in stays.

### Over other apps

- **PNL-12 MUST** make the panel window touchable only while the panel is open; while it closes, taps go to the app beneath.
- **PNL-13 MUST** cancel any request still waiting (a screenshot, a timer) when the panel is removed, so nothing adds a window
  afterwards (found in review of PR 482: Home coming to the front left an invisible window that swallowed touches).
- **PNL-14 MUST** open through an activity of Folio's own where the phone only blurs behind a window with one in front.

### Truth

- **PNL-15 MUST** show only the states Android gives an app without a special permission: Wi-Fi and Bluetooth on or off, the
  carrier name. The Wi-Fi network name needs the location permission, so the tile says "Connected" unless it is granted. Which
  app is using the location is not readable without a privileged permission: leave that chip out rather than fake it.
- **PNL-16 MUST NOT** claim a switch Folio cannot flip. Where Android has no direct way, the tile opens the system's own
  panel for it, and the shortcut to Android's Quick Settings stays.
- **PNL-17 MUST** list only controls the phone can run (no flashlight tile without a torch).

### Controls and customizing

- **PNL-18 MUST** keep Control Center's layout as one model: each control has a place and a size (`CcSlot`), and the
  sizes a control may take come from one table (`ccAllowedSizes`). Reordering, resizing, adding and removing use that model.
- **PNL-19 MUST** resize from a corner handle as in [INT-20](interaction.md); a drop on a taken place, or a size that does
  not fit, leaves the layout as it was. No control moves by itself.
- **PNL-20 SHOULD** show editing as a still outline with a minus on each removable tile and a gallery to add from, searchable
  by name. Under Reduce Motion nothing moves except the tile being dragged.
- **PNL-21 MUST** put a new setting for either panel in Settings with a search entry, and draw it in the Lab first.

- **PNL-30 MUST** page Control Center vertically: the next page comes with a swipe down and the page strip or dots stand in a column that
  matches, so the direction a finger moves is the direction the pages are laid out. The settle uses a [FolioMotion](../../app/src/main/java/com/mccal/folio/FolioTokens.kt)
  spring (Sheet), a page fades and shrinks only a little as it leaves, and with Reduce Motion it snaps and does not shrink
  ([DYN](dynamic-ui.md)).
- **PNL-31 MUST** let Control Center be swiped away: an upward drag on the first page (the one drag that page cannot use) pulls the
  whole panel up with the finger and closes it past 96 dp or with a quick flick, and otherwise springs back. A drag that started on a
  later page never closes it, and editing never does. Tap outside, a tap on the margins around the grid (not between controls), a
  visible Close button where the header has room, Back and a screen reader's dismiss action close it too, so no closing depends on
  one gesture ([A11Y](accessibility.md)). Letting go past the close point gives a light haptic tick as the pull crosses it.
- **PNL-32 MUST** keep a page's drags for the pager: a page holds a scroll container only when its rows do not fit the window, and
  that container has no edge stretch, because a scroll container that cannot scroll still takes the downward drag at its top. A page
  turns after a drag of a fifth of its height or a flick, never half the screen. Test any change to a page with slow and short drags
  that start on a tile, in a gap and on empty space.

- **PNL-33 MUST** make a drag in Control Center's editor honest about what letting go does: the held control lifts and follows the
  finger with no lag, the place it would take is outlined, a control that would trade places slides into the place it leaves, a drop
  that cannot work or one off the grid returns the control home, and holding a control at a page's edge carries it to the next page
  after a short dwell (`ccPreviewDrop`, `ccEdgeZone`). Every change in an edit session can be undone, and the same moves are TalkBack actions
  that announce where the control went. Under Reduce Motion only the held control moves; nothing flashes ([A11Y](accessibility.md)).

### Notification Center

- **PNL-22 MUST** share one presentation of a notification between the Dynamic Island and Notification Center: a message can
  appear in the island, then wait in the list, and read as the same thing.
- **PNL-23 SHOULD** offer Count, Stack and List styles with conversations and apps grouped, a quiet section folded away
  with its count, and every action (open, snooze, clear) reachable by a visible control as well as a gesture
  ([INT-2](interaction.md)). Clearing a whole group asks first.
- **PNL-24 SHOULD** let a style set per app inherit the global one: a global default, an override per app, the override
  shown beside the default it changes.
- **PNL-25 MUST** keep previews private: they follow the lock state and the preview setting, a protected or sensitive
  notification stays hidden while the screen is locked or recorded, and nothing leaves the phone ([PRV](privacy-permissions.md)).
- **PNL-26 MUST** read notifications only through the system's notification-access setting, and say what it is for.

### Ideas taken from tweaks

- **PNL-27 SHOULD** treat a jailbreak tweak as a reference for behaviour, not code: take the idea (a per-app style with a
  live preview, grouping, a layout of controls), write it on Folio's own model, and never copy source. Many of those tweaks
  are closed source or under licenses Folio cannot use.
- **PNL-28 MUST** apply a changed setting at once and show it in a live preview on the Settings page, with no restart.
- **PNL-29 MUST NOT** let a Market package change either panel with code. A package names the settings it sets
  ([MKT](market.md)); the panel decides what is allowed.
- **PNL-30 MUST** bring a window's dim, its blur of Home and its content in on one clock, and take them away on one clock. A
  dialog window sets its dim before its first frame (a `DisposableEffect`, not a `LaunchedEffect`, which is a frame late and lets
  Android's own dim start first). Blur behind a menu follows the menu's own open and close value (`MenuBlur`, `FolderBlur`),
  never a second spring. Measured on a Fold at 120 Hz for the held-icon menu: the late dim led the menu by 4 to 8 frames, and
  the second spring kept Home blurred about 200 ms after the menu had gone.
- **PNL-31 SHOULD** change one number a frame while a blur fades: the opacity of a blurred picture on a layer of its own.
  Reading the fade inside Home's own drawing redraws Home every frame, and animating the radius blurs again every frame.
- **PNL-32 MUST** time a change to a menu, sheet or panel's opening or closing from a screen recording of a Fold, frame by
  frame, before and after. A screenshot of the open menu shows none of this.

## Where Folio is today

Good:

- `controlCenterGrid` sizes columns, cells and gaps from the window; the three pages and the strip at the edge or under
  the grid; a look setting (Clear glass, Frosted, Solid); one screenshot blur drawn once; the dim covers the window.
- Notification Center takes the room the window has; groups, sections, a Quiet section, actions on each notification.
- `ControlCenterLayout.kt` holds the placement rules (move, resize, snap, add, remove) with tests, not yet drawn.

Not yet:

- 86 of the matrix's window and size combinations would still scroll the Controls page (`ControlCenterFitTest`): short
  landscape windows and split-screen halves, and 15 controls on a small phone. Fix: the strip into the header, then pages.
- The Island and Notification Center use two notification presentations.
- No per-app notification style and no live preview.
- Editing is Home's wiggle with a gallery under the grid, which scrolls.

## References

Outside research, 25 Oct 2026, not all independently verified (pasted by McCal; the sources are named, so check before
relying on a detail):

- Apple's iPhone Duo and iOS 27 layout: the side-mounted controls, two Home pages, the vertical island and the corner status
  circle. Control Center's groups, resizing and navigation (Apple Support).
- Jailbreak tweaks, as ideas only: Velvet 2 (a notification style per app, with a live preview), Grupi (grouping), Prysm
  (organizing controls around frequent use), Axon (the row of app icons that filters notifications, already in Folio),
  Lunar Reborn (clock styles), Griddy and SBTweaker (finer Home placement).
- Android: `NotificationListenerService` (dismiss and snooze), `TileService` (Android's own Quick Settings), `KeyguardManager`
  (cannot replace the secure lock screen), the accessibility screenshot (API 30), cross-window blur (only where the phone
  turns it on).
- WCAG 2.2: 1.4.3 contrast (4.5:1), 1.4.11 non-text contrast (3:1), 2.3.1 three flashes, 2.5.8 target size.
- 60fps.design for motion.
