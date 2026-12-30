# Folio Package Format v1

Status: **draft**, first shipped in Folio 0.6.6. Fields marked *(0.7.x)* are reserved: parsers accept them, but Folio doesn't act on them yet. Kinds marked *(reserved)* are read but refused: the Market shows a package of one as needing a newer Folio and won't install it.

This page is the reference for packages and sources. The machine-readable versions are the JSON Schemas in
[`schema/v1/`](schema/v1/). Folio's parser and the `folio-pkg` tool are both tested against these schemas.

## Principles

- **Declarative first.** A package is data: JSON and images. No package runs code: Folio never downloads or loads DEX, JAR or native code, and the `script` kind is reserved and refused. A script is code, a higher trust class than data, and would need process isolation and its own store label before it could ship. See [ADR 0004](../adr/0004-declarative-first.md).
- **Signed sources, verified files.** A source signs its entry file, the entry file pins the index's hash, and the index pins every package's hash. See [ADR 0001](../adr/0001-repo-format.md).
- **Permissions are the source of truth.** Everything a package can do maps to a permission it declares. Folio shows those permissions before install, builds the privacy label from them, and enforces them at runtime.
- **Local-first.** Folio only goes online for sources the user adds.

## Package: `.foliopkg`

A `.foliopkg` file is a zip archive:

```
manifest.json      required
depiction.json     optional, the package page
assets/            optional, png, webp or jpg
script.js          reserved: a package whose kind includes "script" is refused
```

Limits:
- **Size:** at most 20 MB compressed and 50 MB uncompressed. An `externalApp` listing's APK (`size` in the index) may be up to 100 MB; nothing else may pass 20 MB.
- **Entries:** at most 500.
- **Names:** relative paths with `/` separators; no `..`, no absolute paths, no symlinks.
- **Rejected on sight:** anything that breaks these rules, plus files with extensions other than `.json`, `.png`, `.webp`, `.jpg`, `.jpeg` and `.js`.

### `manifest.json`

| Field | Type | Notes |
|---|---|---|
| `$schema` | string | Optional. `https://folio.mccal.dev/schema/v1/manifest.schema.json` gives editors autocomplete. |
| `format` | integer | Always `1`. |
| `id` | string | Reverse-DNS, lowercase: `dev.maya.sunset-icons`. Unique across all sources. |
| `name` | text | Display name, at most 40 characters. |
| `version` | string | dpkg ordering: `[epoch:]upstream[-revision]`; `~` sorts before release (`1.0~beta1` < `1.0`). |
| `author` | object | `{ "name": text, "url"?: https URL }`. |
| `minFolio` | string | Oldest Folio version it supports, e.g. `0.7.0`. |
| `section` | enum | `themes`, `tweaks`, `layouts`, `wallpapers`, `scripts`, `apps` *(0.7.0)*: an app of its own that the Market lists and points to a store for. |
| `kind` | array of enum | One or more of the kinds below. |
| `permissions` | array of enum | See [Permissions](#permissions). Empty means "appearance only". |
| `screens` | array of enum | `cover`, `inner`. Both if omitted. |
| `devices` *(0.7.0 beta 10)* | array of enum | `foldable`, `phone`: what the page's "Works on" says. Leave it out and Folio works it out: a package that uses the fold (`tweaks.foldTransition`, `fold.state`) or only the inner screen is for foldables, anything else for both. It never blocks an install: a value this Folio doesn't know is skipped, and an older Folio skips the field. |
| `systemAccess` *(0.7.0 beta 10)* | object | `{ "needs"?: […], "supports"?: […] }`, each a list of `shizuku` and `root`. `needs`: it doesn't work without one of these, and any one is enough. `supports`: it does more with one. The page says so, and Packages can show only the packages that use either. It grants nothing and never blocks an install: a value this Folio doesn't know is skipped, and an older Folio skips the field. |
| `depends` | array of string | Package ids, optionally `id (>= 1.2)`. `com.mccal.folio` names Folio itself (0.7.0 beta 9): see [Folio as a package](#folio-as-a-package). |
| `conflicts` | array of string | Same syntax. |
| `icon` | path | `assets/icons/cabinet.png`, square, at least 180 px. Resolved against the **source**, not the package (see Pictures). |
| `depiction` | path | Usually `depiction.json`. |
| `license` | string | SPDX id, e.g. `MIT`. GPL code isn't accepted in the Community source. A license with no SPDX id takes SPDX's own `LicenseRef-` form: `LicenseRef-Unsplash`, `LicenseRef-Pexels`. Public domain is `CC0-1.0` when the holder dedicated it and `CC-PDDC` for a work whose rights have lapsed. Required on a `wallpaper` package, which must also name the artist in `author` (see Wallpapers). |
| `description` | text | One or two sentences, shown under the name. |
| `aiAssisted` | object | Set when something helped make the package: `{ "tools": [1 to 5 tool names, 60 characters each], "note"?: text }`. The note says what it did. Folio 0.6.6 skips it; 0.6.7 shows it on the package page and the install sheet. |
| `provides` *(later)* | array of enum | `iconPack`, `wallpapers`, `widgets`, `folioTheme`: what an external app brings. |
| `via` *(0.6.6)* | array of object | Required with kind `externalApp`: `{ "store": "playStore"\|"fdroid", "id": … }` or `{ "store": "obtainium", "repoUrl": … }`. |
| `requires` | object | `{ "features": [capability ids] }`: the Folio capabilities this package configures. See [Capabilities](#capabilities). |
| `minSdk`, `maxSdk` *(0.7.0)* | integer | Android API levels it works on, 31 to 99. A hard limit. See [Limits and advice](#limits-and-advice). |
| `maxFolio` *(0.7.0)* | string | The newest Folio release line its author tried, like `0.7`. Advice, never a block. |
| `slot` *(reserved)* | capability id | Reserved for exclusive-slot switching; Folio 0.7.0 refuses packages that use it. `folio-pkg validate` reports it as an error. |
| `breaks` *(0.7.0)* | array of string | Installed versions it doesn't work with, in the `depends` syntax: `com.mccal.folio.harborline (<< 1.1)`. |

**Text values:** any *text* field is either a plain string, or an object of language tags with an `en` fallback:
`{ "en": "Sunset Icons", "es": "Iconos Atardecer" }`. Tags look like `en`, `es` or `pt-BR`, there are at most 64 of them, and
two tags that differ only in case are refused. Folio shows the exact tag if it has it, then the bare language, then any
regional variant of it, then `en`. Text is at most 400 characters, except `name` (40) and a `markdown` block (4,000).

**Where Folio records the origin:** `folio-source`, `file`, `play-icon-pack` or `launcher-import` is stored with the
installed package, not in the manifest. Authors never set it, and a manifest that includes it has that field skipped.

**Limits Folio enforces while reading:** `manifest.json` is at most 64 KB and `depiction.json` at most 256 KB; JSON nests
at most 32 levels; `depends`, `conflicts` and `breaks` list at most 32 entries each. Files must be strict JSON (RFC 8259):
comments, unquoted keys, single quotes, trailing commas, trailing text and duplicate keys are all refused.

### Limits and advice

From 0.7.0 ([ADR 0013](../adr/0013-package-compatibility-fields.md)). The manifest decides, the depiction describes, and
the source speaks for what is found later.

- **`minSdk` and `maxSdk`** are the one hard limit. Outside them the package can't be installed, and the store leaves it
  out of the list unless the person asks to see it, because nothing on the phone can change its Android version.
- **`maxFolio`** is advice. On a newer Folio the page says "Not tried on Folio 0.8 yet" and Get stays: most packages keep
  working, and Package Safe Mode turns one off if it makes Folio close.
- **`slot`** is reserved for exclusive-slot switching; Folio 0.7.0 refuses packages that use it. Every way in says so,
  in the same words: Get, an update, a file you open, a backup and Folio's own packages. A later Folio will read it as
  "one at a time": getting a package turns off the other one in the same slot, which stays installed with its settings.
  Until then, `conflicts` is the way to say "these two can never both be on".
- **`breaks`** names installed versions this one doesn't work with. Those have to be updated first; Folio never turns a
  package off to make room for one that breaks it.
- **A package that uses any of these needs `minFolio` 0.7.0 or later.** An older Folio skips a field it doesn't know
  (see [Versioning this format](#versioning-this-format)), so it would install the package while ignoring its limits.
  `folio-pkg validate` refuses one that doesn't.
- **The access a package needs is never declared.** Folio works it out from `requires.features`.

### Folio as a package

From 0.7.0 beta 9. Folio itself is the package `com.mccal.folio`, so a manifest can name the Folio it needs, betas
included, which `minFolio` (three numbers) can't:

```json
"depends": ["com.mccal.folio (>= 0.7.0~beta.9)"]
```

- **It is provided, not installed.** The running Folio declares it, the way dpkg declares `firmware`. It is never
  downloaded, listed, stored or removed, and the dependency planner never looks for a listing of it.
- **Its version is Folio's own in Debian order.** The first `-` becomes `~`, so a prerelease sorts below its release:
  `0.7.0-beta.9` is `0.7.0~beta.9`, which is below `0.7.0`; `0.6.9-rollback.1` is `0.6.9~rollback.1`; a development
  build `0.7.0-dev` is `0.7.0~dev`; a hotfix `0.6.9.2` stays as it is. Write betas as `~beta.N`; `folio-pkg` refuses
  other spellings. Digits compare as numbers, so `~beta.10` is above `~beta.9`.
- **The id is reserved.** A source that lists a package as `com.mccal.folio`, `com.mccal.folio.dev` or
  `com.mccal.folio.profile` is claiming to be Folio: the Market refuses it, as it does a claim on a built-in package's id.
- **What the person sees:** "Needs Folio 0.7.0 beta 9 or later", and Get is off. It is never "install it first".
- **It works on every kind,** including `externalApp`: an app that hooks into Folio says which Folio it needs, and an older
  Folio doesn't hand it to Android.
- **Keep `minFolio`, and while Folio 0.7.0 beta 8 or older matters, also require a capability it doesn't know.** Before
  beta 9 Folio reads `com.mccal.folio` as a package to install first: it refuses the package safely, but it would let a
  copy from Folio's tweaks source stand in for a built-in tweak it then can't install. A capability that older Folio
  doesn't know makes it read the whole manifest as needing a newer Folio instead. `folio-pkg validate` asks for one.

An `externalApp` listing that reads Folio's Home picture link (the `link.homeSnapshot` capability) and needs beta 9:

```json
{
  "format": 1,
  "id": "dev.example.foldlive",
  "name": "Example Fold Live",
  "version": "1.0.0",
  "author": { "name": "Example" },
  "minFolio": "0.7.0",
  "section": "apps",
  "kind": ["externalApp"],
  "permissions": [],
  "via": [{ "store": "obtainium", "repoUrl": "https://github.com/example/foldlive" }],
  "requires": { "features": ["link.homeSnapshot"] },
  "depends": ["com.mccal.folio (>= 0.7.0~beta.9)"]
}
```

**Kinds:**

| Kind | Payload | Applied through |
|---|---|---|
| `theme` | `theme.json` in the same format as `themes/*.json` (`"folioTheme": 1`) | the existing theme importer |
| `layoutPreset` | `layout.json`, a subset of `LayoutPreset` | the layout model, with undo |
| `wallpaper` | images in `assets/` | the wallpaper picker |
| `iconPackLink` | `iconpack.json`: `{ "format": 1, "package": "com.example.icons" }` | the ADW/Nova icon-pack lookup |
| `tweakBundle` | `tweaks.json`: built-in tweak ids and their options | `installTweak` and feature scopes |
| `settingsSchema` *(reserved)* | `settings.json` (see its schema) | none yet: refused |
| `script` *(reserved)* | `script.js` | none: refused (see Declarative first) |
| `externalApp` *(0.6.6)* | a `via` list: `playStore`, `fdroid`, `obtainium`, and optionally a downloadable APK in the index | Get opens the store, or with Installing apps on, Folio hands the checked APK to Android |
| `pageEffect` *(0.6.8)* | `effect.json`: how Home's pages turn as you swipe (see Page effects) | Folio's page-effect engine |

#### Page effects

A page effect package describes how Home's pages turn as you swipe, as four numbers, and from 0.7.0 as curves too
(see Channels). Folio's engine draws it, the same engine that draws the built-in Cube and Carousel, so a page effect is
data and never code (ADR 0004, ADR 0008).

A page effect is an add-on to the Flipbook tweak, the way a script is an add-on to jailbreak Cylinder: the kind says so,
so a package doesn't list it. Folio installs one only where Flipbook is on the phone, whether it was added from the
Market or from Settings › Tweaks; otherwise the Market says the effect works with Flipbook and offers Flipbook first.

```json
{ "maxRotation": 28, "pivot": "center", "shrink": 0.2, "cameraWidths": 3 }
```

| Field | Meaning | Folio holds it to |
|---|---|---|
| `maxRotation` | Degrees a page turns around its vertical axis at one full page out | -90 to 90 |
| `pivot` | `seam`: the edge it shares with the next page (a box); `center`: its middle (cards) | one of the two |
| `shrink` | How much smaller a page is at one full page out | 0 to 0.3 |
| `cameraWidths` | How far the camera sits, in page widths; nearer is stronger perspective | 1.5 to 4 |

Folio clamps every number to its range rather than trusting it: past 90 degrees a page shows its back, and a camera
nearer than 1.5 widths tears the perspective. `folio-pkg validate` warns about a number outside its range. A settled
page is always drawn as it is, and Reduce Motion and Safe Mode turn every effect off. Turning an effect off takes
effect in the first frame; one arriving or changing while a swipe moves the pages (Reduce Motion turned off, another
effect chosen, a package update) waits for the pager to stop, so a page never snaps into its turn mid-swipe. The
package needs `tweaks.pageEffects` in `requires.features`.

##### Channels *(0.7.0)*

`channels` refines the four numbers with curves, and adds ways to move that a straight line from four numbers can't
describe: a drop, a turn in the page's own plane, a sideways shift, a hinge on a page's outer edge. Each channel
replaces the one thing it names; a channel left out still comes from the four numbers, which stay required.

```json
{
  "maxRotation": 0, "pivot": "center", "shrink": 0.15, "cameraWidths": 3,
  "channels": {
    "translateY": { "keys": [{ "at": 0.1, "value": 0 }, { "at": 1, "value": 0.12 }], "ease": "inOut" },
    "scale": { "keys": [{ "at": 1, "value": 0.85 }], "ease": "out" }
  }
}
```

| Channel | Meaning | Mirrored on the left | Folio holds it to |
|---|---|---|---|
| `rotationY` | Degrees around the vertical axis (replaces `maxRotation`) | yes | -90 to 90 |
| `rotationZ` | Degrees in the page's own plane, clockwise for a page on the right | yes | -45 to 45 |
| `translateX` | A sideways shift as a share of the page's travel, outward on the right; -1 keeps a page in place | yes | -1 to 1 |
| `translateY` | A drop, in page heights | no | 0 to 0.25 |
| `scale` | The page's size (replaces `shrink`) | no | 0.6 to 1 |
| `pivotX` | `seam`, `center`, `outer`, or a share from the seam edge (0) to the outer edge (1); replaces `pivot` | yes | 0 to 1 |
| `pivotY` | Where the turn's axis crosses the page, in page heights from the top; 0.5 is the middle, 1.3 is below it | no | 0 to 2 |

Each curve has 1 to 8 `keys`, each a `value` at `at` pages out (0 settled, 1 a full page), every `at` later than the
one before, and an `ease` between keys: `linear` (the default), `in`, `out` or `inOut` (quadratic). Mirrored means a
page on the left does the opposite of a page on the right, so a cube's edges stay met; a drop and a scale are the same
on both sides.

- **A settled page is always at rest.** At 0 every channel is its resting value (no turn, no shift, full size),
  whatever a key there says, and a curve holds its last value past its last key and past a full page out.
- **At rest near a settled page.** Within 0.08 of a page of a settled page every curve is at rest; from there the
  curve is drawn across the rest of the way to a full page out. A flick's landing passes its page by less than that
  and comes back, so it never moves a curve on the page it lands on: a curve that does most of its change in the first
  few hundredths of a page would otherwise blink on every landing. A channel is not held near a full page out, so the
  page beside a settled one keeps moving and no strip of wallpaper opens between them. A channel that moves more than
  a quarter of its range in that last 0.08 of a page changes the strip of the next page that sharply as a swipe lands:
  Flipbook names such an effect in a note, and `folio-pkg validate` warns about it. The four numbers are not affected.
- **Clamped, not trusted.** Folio clamps every value to its range, as it does the four numbers, and bakes each curve
  into 33 samples (every 1/32 of a page) when it reads the effect, so drawing a frame does no curve math. A key
  between two samples has its corner softened across 1/32 of a page.
- **One way, unless the person allows more.** Folio prevents oscillating effect curves. It bakes each curve as it
  draws it (eased, with rest at 0) and checks every sample against its resting value: rotation 0, shift 0 (on both
  sides), scale 1, opacity 1. A curve whose samples turn back toward rest, or cross back past it, as the page moves
  out can pulse or flash (WCAG 2.3.1). Folio draws such a curve held one way: each sample is the farthest it has gone
  so far, so a curve that turns back holds at the farthest it went, and one that ends at rest stays at rest. The
  table still depends only on how far out the page is, so when the finger turns round the value goes back the same
  way. Flipbook marks the effect "May pulse or flash", and choosing it asks first, saying that flashing can affect
  people with photosensitive epilepsy. Only after the person says yes does Folio draw the curves as written. The yes
  is kept for that package and those curves as Folio draws them: an update that changes the curves asks again, and so
  does a Folio that would draw them differently (how it samples, clamps, eases or holds them); other Folio updates keep
  it. Reduce Motion and Safe Mode turn every effect off either way. `folio-pkg validate` warns about such a curve.
  This is not a promise that nothing flashes: a turn, pages overlapping and how much of a page shows still change the
  picture.
- **Transforms only.** No fading, clipping, shadows or blur: each one would cost an extra page-sized buffer per frame.
- **Needs 0.7.0.** A package with `channels` lists `tweaks.pageEffects.channels` in `requires.features` and has
  `minFolio` 0.7.0 or later, so an older Folio says it needs a newer Folio rather than drawing only the four numbers.
  `folio-pkg validate` requires both, refuses keys out of order, and warns about values Folio will clamp.
- **Newer words.** A channel this Folio doesn't know is skipped, like any newer field; an `ease` it doesn't know means
  the package needs a newer Folio.

##### Icons *(0.7.0)*

`icons` moves each app and folder on the page as well, on top of the page's own movement: icons that spin, sink or
fade as the page goes by. Widgets keep the page's movement only. Icons move only on a Home page that the page effect
turns, never in the App Library, on the page left of Home, in edit mode, or while the unfolded screen shows two pages
side by side.

```json
{
  "maxRotation": 0, "pivot": "center", "shrink": 0, "cameraWidths": 3,
  "icons": {
    "translateY": { "keys": [{ "at": 1, "value": 0.6 }], "ease": "in" },
    "alpha": { "keys": [{ "at": 1, "value": 0.35 }], "ease": "in" },
    "stagger": 0.4
  }
}
```

| Field | Meaning | Mirrored on the left | Folio holds it to |
|---|---|---|---|
| `rotationZ` | Degrees in the icon's own plane, around its middle, clockwise on a page to the right | yes | -360 to 360 |
| `scale` | The icon's size, around its middle | no | 0.3 to 1.2 |
| `translateX` | A sideways shift in cell widths, outward on a page to the right | yes | -2 to 2 |
| `translateY` | A vertical shift in cell heights, positive down | no | -2 to 2 |
| `alpha` | How opaque the icon is, 1 fully | no | 0 to 1 |
| `stagger` | The share of a page by which the farthest column lags the first | | 0 to 0.6 |
| `staggerFrom` | Which column moves first: `seam` (the default) or `outer` | | one of the two |

The curves have the same shape as channels: 1 to 8 `keys` with rising `at`, and an `ease`. `icons` needs at least
one curve; a stagger alone moves nothing.

- **How far through its move an icon is.** Without a stagger, an icon's curves read how far out its page is, as the
  page's channels do. With one, each column waits: its distance from the seam edge, 0 for the column at the seam and 1
  for the one at the outer edge (the other way round with `outer`), delays it by up to `stagger` of a page, and it
  makes up the time before the page is a full page out. A page to the right has its seam on its left.
- **A settled page is always at rest.** At 0 every icon is as it sits on Home, whatever a key there says, and
  within 0.08 of a page of it, as for channels. Unlike a channel, an icon is also at its last value within 0.08 of a
  full page out, so no page of a flick's landing moves its icons.
- **One way, unless the person allows more.** Icon curves are judged and drawn as channels are: until the person
  allows the effect, a fade to 0.2 and back to 0.9 stays at 0.2, and a scale of 0.3, 1.2, 0.3, 1.2 only grows, to 1.2.
  A fade that comes back up counts as turning back.
- **Icons hold still when the person didn't swipe.** For a programmatic scroll across several pages (Home pressed on
  a far page, Discover's Home button, a page removed) every icon stays at rest until the pager stops, even if a finger
  catches the scroll or it changes destination. Folio marks such a scroll where it starts one; a swipe, however soon
  it follows another, never holds the icons. Folio starts holding only while the icons are at rest, and lets go only
  once the pager has stopped on a page, so starting or ending the hold never moves an icon from one frame to the
  next. A scroll that starts while icons are moving (Home pressed while a swipe still lands, which the pager refuses
  anyway) doesn't hold them: they go on following the pager.
  In edit mode icons stay at rest; entering it mid-swipe puts them at rest at once, and leaving it mid-swipe waits
  for the pager to stop. Another effect chosen mid-swipe, or a package update, takes over once the pager stops; until
  then the icons go on following the pager with the effect they had.
- **Cost.** Each icon already has its own layer, so turns, shifts and scale add no layer. A faded icon draws through
  a buffer the size of its cell while it is faded. A swipe moves icons without composing the page again; frame time
  on a phone is still to be measured.
- **Clamped, not trusted.** Values out of range are clamped, as for channels, and `folio-pkg validate` warns about them.
- **Needs 0.7.0.** A package with `icons` lists `tweaks.pageEffects.icons` in `requires.features` and has `minFolio`
  0.7.0 or later, so an older Folio says it needs a newer Folio rather than leaving the icons still. A curve this Folio
  doesn't know is skipped; a `staggerFrom` or `ease` it doesn't know means the package needs a newer Folio.

`effect.schema.json` describes the whole file.

#### Tweak options

A `tweaks.json` entry can carry an `options` object with that tweak's own settings. An update can change them, and it
keeps what the person chose: a setting they moved stays theirs, and one they left alone takes the new value. Removing the
package puts back the options it replaced.

Duet (`duet`):

| Key | Type | Meaning |
|---|---|---|
| `style` | `iphone`, `duo`, `classic`, `deep`, `subtle`, `minimal` | Duet's look. `iphone` (the default) follows Apple's iPhone Duo; `duo` is Folio's earlier fold animation; `classic` is Duo Fold Live's Classic Glass. |
| `direction` | `both`, `opening`, `closing` | Which way the animation plays. |
| `intensity` | number, 0.3 to 1.5 | The fold's overall strength (Settings' Intensity slider). |
| `frost`, `darkening` | number, 0 to 2 | Multipliers on the style's own blur and shade. 1 is the style as it comes. |
| `perspective` | number, 0 to 1.33 | Multiplier on how far the moving half tilts. Only `deep` and `classic` tilt. |

```json
{ "format": 1, "tweaks": [{ "id": "duet", "enabled": true, "options": { "style": "deep", "frost": 0.8 } }] }
```

A value outside its range, or a style Folio doesn't have, is refused when the package is read. Keys this Folio doesn't
know are skipped and reported, so a newer package still installs; the schema is stricter and rejects them, so a
misspelled key is caught while you write the package.

The other tweaks (Folio 0.7.0 beta 10) take the settings on their own pages. A switch is `true` or `false`, and anything else is
a string:

| Tweak | Key | Values |
|---|---|---|
| `dockMagnify` | `amount` | `subtle`, `1.3`, `standard`, `1.5`, `strong`, `1.8`, `2`, from small to large |
| | `reach` | `1`, `2`, `3`, `4`: how many apps on each side grow too |
| | `name`, `tick`, `letGo` | switches |
| `appPanels` | `order` | `media`, `notifications`, `shortcuts` and `screenTime`, each once, with commas between |
| | `media`, `notifications`, `shortcuts`, `screenTime`, `flatHalf` | switches |
| `tintMedia` | `look` | `album`, `soft` |
| | `strength` | `40`, `60`, `80`, `100` |
| | `card`, `island`, `cabinet`, `standby` | switches |
| `pageEffects` | `strength` | `40`, `60`, `80`, `100`: how much of the chosen effect Home shows |
| `tintNotifications` | `strength` | `subtle`, `balanced`, `rich` |
| | `colors` | a color for single apps, `com.example.mail=#3366FF`, with commas between, up to 100 |
| | `plain` | package names of apps to leave uncolored, with commas between, up to 100 |
| | `cards`, `appMenu`, `island` | switches |
| `standby2` | `clock` | `thin`, `bold`, `analog`, `numerals`, `flip`, `world`, `solar`, `words`, `stack`, `neon`, `nixie`, `minimal` |
| | `clockColor` | `white`, `amber`, `cyan`, `coral`, `mint`, `purple`, or `#RRGGBB` |
| | `player` | `card`, `compact`, `off` |
| | `tentColor` | `clock`, `album`, `warm`, `white`, `amber`, `coral`, `mint`, `cyan`, `purple`, or `#RRGGBB` |
| | `tentBrightness` | `20`, `40`, `60`, `80`, `100` |
| | `tentOff` | minutes: `0` (never), `15`, `30`, `60`, `120` |
| | `notif` | `colors`, `types`, `count`, `off` |
| | `nightMode` | `schedule`, `room`, `never` |
| | `nightStart`, `nightEnd` | times of day, `22:00` and `06:00` at first, for `nightMode` `schedule` |
| | `cityOne`, `cityTwo` | the World clock's cities, as time zone names like `Asia/Seoul`. An empty `cityTwo` is the one Folio picks |
| | `nightColor` | `red`, `amber`, `blue` |
| | `nightBrightness` | `0`, `20`, `40`, `60`, `80`, `100` |
| | `idle` | what StandBy does when nobody touches it: `bright`, `dim`, `dark` |
| | `idleAfter` | minutes: `1`, `5`, `15`, `30` |
| | `dotMessages`, `dotMail`, `dotCalls`, `dotSocial`, `dotCalendar`, `dotOther`, `dotShapes` | switches, for `notif` `types` |
| | `dimBattery`, `dimAlarm`, `dimMusic` | switches, for `idle` `dim` |
| | `ambientLamp`, `steady`, `tentLight`, `upNext`, `infoCards`, `timers`, `sunrise`, `offCharger`, `amPm`, `nightAlarm` | switches |

```json
{ "format": 1, "tweaks": [{ "id": "standby2", "enabled": true, "options": { "clock": "flip", "upNext": false } }] }
```

A name or value this Folio doesn't have is skipped, so a package can use one that only a newer Folio has. A Folio older
than 0.7.0 beta 10 skips them all and turns the tweak on as it comes; add `"depends": ["com.mccal.folio (>= 0.7.0~beta.10)"]` if the
package is nothing without them.

Only the keys a package sets change. A package that sets `"enabled": false` turns the tweak off and sets no options.

Options configure a built-in tweak that is a setting (Duet's look, StandBy 2's clock). A tweak whose variants are things you add, such as
Flipbook's page effects, takes them as their own package kind instead (see Page effects above). Pick `options` when
the choice is a number or a name from a fixed list, and a kind when it is a file. See
[`examples/duet-deep/`](examples/duet-deep/).

#### Wallpapers

A wallpaper package is **one piece of art**, so the fields a package already has are the credit Folio needs, and
nothing was added to the format for this:

| Field | Carries |
|---|---|
| `name` | The work's title, as its holding collection or its photographer writes it |
| `author` | The artist. `name` is the person, `url` links their page at the museum, on Unsplash, or their own site |
| `license` | The license the art is under, not the license of the package files. Required |
| `description` | The date and the holding collection, e.g. "1857. Brooklyn Museum." |
| `depiction` | The full credit: artist, title, date, collection, and the URL the file came from |

Folio shows the artist and the license wherever the wallpaper is offered, so a package missing either is refused
rather than listed without a credit. This is [DES-2b](../standards/design.md): credit is not a license, and an image
with no author has no license to give. A package that gathers several pictures by different artists cannot state one
artist or one license, so it is not a wallpaper package: ship one per artwork.

The image itself goes under `assets/` with an image extension. Folio takes the largest image there that the
depiction does not already use as its hero or a screenshot, so a package with one picture needs no naming convention,
and a package that also carries a hero or screenshots is still read correctly.

### `depiction.json`

This is the package page. It's a list of blocks, and Folio draws every block with its own components.

```json
{
  "format": 1,
  "tint": "#D85A30",
  "blocks": [
    { "type": "hero", "image": "assets/hero.webp" },
    { "type": "screenshots", "images": ["assets/s1.webp", "assets/s2.webp"],
      "videos": [{ "video": "assets/demo.mp4", "poster": "assets/demo.webp", "seconds": 12 }] },
    { "type": "markdown", "text": "Warm, rounded icons for **2,400** apps." },
    { "type": "featureList", "items": ["Themed icon fallback", "Cover and inner screens"] },
    { "type": "changelog", "entries": [{ "version": "1.2.0", "date": "2026-09-14", "notes": "180 new icons." }] },
    { "type": "link", "title": "Website", "url": "https://example.com" },
    { "type": "donation", "url": "https://ko-fi.com/example" }
  ]
}
```

Block types:
- `hero`
- `screenshots`: the page's media row, `images` first and then, from 0.7.0 beta 10, up to 4 `videos`. A picture may be
  an animated WebP or a GIF. Each video is `{ "video": "assets/demo.mp4", "poster": "assets/demo.webp", "seconds": 12 }`:
  an H.264 `.mp4` of at most 8 MB, `seconds` between 1 and 30 and true to the file, and a `poster` picture that is
  required, so nothing has to be downloaded to see what the clip is. Folio plays a video muted, and downloads nothing
  of it until the person taps play. At least one image is still required, so a Folio from before beta 10, which reads
  the block without `videos`, always has something to show.
  - **Nothing from a source starts by itself.** A moving picture shows its first frame and a clip its poster, each with
    a play button, and anything playing has a pause button. Only Folio's own packages, inside the app, may start on
    their own, and never with Reduce Motion on. A moving picture over 1.5 MB is shown as a still.
  - Tapping an item opens a full-screen viewer to swipe through the row.
- `markdown`: a safe subset; no HTML or images. Blank lines separate paragraphs, lines starting `- ` are
  bullets, `**bold**` and `*italic*` are emphasis, and `[words](https://…)` is a link. From 0.7.0 beta 9 a page can
  also use most of what a Reddit post can:

  | You type | You get |
  |---|---|
  | `# Title` to `###### Title` | A heading |
  | `1. First` | A numbered list |
  | Two spaces before `- ` | A list inside a list, up to three levels in |
  | `> Words` | A quote; `> > ` is a quote inside it |
  | `---` on a line of its own | A dividing line |
  | Three backticks on the lines above and below | A block of code, kept line by line |
  | `` `words` `` | Code inside a sentence |
  | `~~words~~` | Struck through |
  | `^(words)` | Raised, small |
  | `https://…` | A link, without the brackets |
  | `\*` | A plain `*`; the same for the other markers |

  A table is a header row, a row of dashes, then the rows, with `|` between cells (`\|` for a bar inside one).
  `:--`, `:-:` and `--:` in the dashes line a column up left, center or right. No row may have more cells than the header.

  Anything else - HTML, a picture, a Reddit spoiler, an unclosed `*`, a link to anything but https - is drawn as it was
  typed, so a stray marker shows up as a marker instead of swallowing a sentence. Folio before 0.7.0 beta 9 draws the
  newer markers as typed too, so a page that uses them looks rough there.
- `featureList`
- `compatibility`: `screens`, `notes`, and from 0.7.0 `testedOn` (at most 10 of
  `{ "device": text, "android": API level, "folio": "0.7.0", "date": "2026-10-03" }`, shown as written: Folio checks the
  shape, not the claim) and `fallback` (text: what still works without the access the package needs).
- `changelog`
- `link`: https only.
- `donation`: https only.

Folio adds its own rows for privacy, source, "Built from" and Report.

`tint` is the page's color, and `hero` its picture. In the Market's Sileo-style and Material looks (0.7.0), the page
opens on the `hero`, wide, under a shade of `tint`, and the body leaves the hero out so it isn't shown twice; without a
hero the header is the tint alone. In the Classic and iOS-style looks the page is drawn as before.

## Installing

Folio reads a package fully before anything on the Home screen changes, and applies it in one go:

1. **Size and checksum** against the index entry, before the file is opened.
2. **Open** the zip in memory. Nothing is written to disk, so a name inside a package can't reach the file system;
   names must be relative with no `..`, and only `.json`, `.png`, `.webp`, `.jpg`, `.jpeg` and `.js` files are kept.
   At most 500 files, 20 MB packed and 50 MB unpacked.
3. **Read** the manifest, the page and the payload for each kind.
4. **Check** that the id and version match what the source listed, that Folio has every capability the package needs,
   and that it doesn't replace something already installed.
5. **Apply** each change, keeping what it replaced. If one fails, the ones already applied are put back, so a package is
   never half applied.
6. **Record** what was applied, with the previous version kept until Undo is dismissed.

**Undo and Remove** walk the same list backwards, using what each change replaced. What a package changed is stored as
data, so both still work after a restart without the package file.

**If Folio crashes twice within a minute of a package being applied**, that package starts turned off, with its settings
kept. The store offers Try Again, Remove and Details, and everything else keeps working.

## What the store shows before you get a package

All of it comes from the manifest, never from anything the author wrote:

- **A one-line summary:** code (none: no package runs any), network (never), personal data
  (never), and how many things it changes.
- **What it changes:** one line per permission, in Folio's words, from the table in [Permissions](#permissions). A
  package with no permissions says "How Folio looks, and nothing else".
- **What it can't reach:** your apps and their data, notifications, contacts and calendar, the network, and other apps'
  settings. Not promises: a package is data, so it has no way to reach any of them.
- **Where it came from:** built into Folio, or a source you added, with `provenance` and the checksum when the index
  carries them.

Nothing is applied until Get is pressed on that sheet.

## Source: static files

Host a source on any HTTPS server; GitHub Pages is the easy path. The layout:

```
key.pub             the source's public key (base64 SPKI), shown as a fingerprint when the source is added
entry.json          signed pointer to the index
entry.json.sig      detached signature over entry.json's exact bytes
index.json          repo info and package list
revoked.json        signed list of disabled packages (optional)
revoked.json.sig
packages/*.foliopkg
assets/             pictures the index, the manifests and the depictions point at
icon.png
```

### One id, two sources

A package id is its identity: settings, updates and Undo all hang off it, so the same id from two places is two
different things wearing one name. Folio never picks between them quietly.

- **A source using an id that belongs to a package inside Folio** is claiming to be that package. It stays listed,
  says so on its row, and cannot be installed.
- **Two sources the user added, using one id**, are both listed, and each says another source offers the name too.
  Which one they meant is theirs to decide.
- **Folio's own Featured banners only ever resolve to Folio's own packages**, so a source can't put itself in
  Folio's window by reusing an id.
- **A Featured banner with an `image` is that picture and nothing else**: Folio draws it across the card and writes
  no text over it, so the picture carries its own words (Folio reads the `label` and the package's name aloud for
  TalkBack). Make it about twice as wide as it is tall, 1024 x 500 for example, with what matters near the middle,
  because the card crops to the window's width. A banner without an `image` is a color card with the label, name and
  description.

### Who wrote it, and who is handing it over

These are two questions, and a source's signature only answers the second: "this list came from this source,
unchanged". An **author signature** answers the first, and travels with the package rather than the listing.

An index entry may carry one:

```json
{
  "id": "dev.maya.sunset-icons",
  "version": "1.2.0",
  "url": "packages/dev.maya.sunset-icons_1.2.0.foliopkg",
  "sha256": "…",
  "size": 148213,
  "signedBy": {
    "key": "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE…",
    "signature": "MEUCIQ…"
  }
}
```

What is signed binds the package's identity to its bytes:

```
folio-pkg:<id>:<version>:<sha256 of the .foliopkg>
```

so a signature can't be moved onto another package, another version, or altered bytes. ECDSA P-256 with SHA-256,
base64 - the same as source signatures, and the same reader.

**Folio pins the key to the package id**, the way a phone pins an app's signing key. The first signed copy of
`dev.maya.sunset-icons` wins that name; after that:

| What arrives | What Folio does |
|---|---|
| Signed by the key it knows | Installs, and says **signed by its developer** |
| First signed copy ever seen | Installs, and remembers the key for that id |
| No signature, and none ever seen | Installs, and says **nobody signed this package** |
| Signed by a different key | **Refused** - somebody else already publishes under that name |
| Bytes don't match the signature | **Refused** - altered package, or altered listing |
| No signature, but signed copies were seen before | **Refused** - dropping the signature is how you'd get round it |

So a mirror can carry Sunset Icons and Folio still says **published by maya**; the same mirror cannot change a byte
of it, and cannot publish its own package under her name.

#### Approved developers (0.7.0 beta 10)

A release Folio installs only packages an **approved developer** signed. The list of approved author keys, and of
signing certificates for app packages, ships inside Folio, so approving a developer takes a Folio release. A package
with no signature, or one signed by a key not on the list, is refused, whichever way it arrives: from a source, as an
update, in Update All or an automatic update, or as a shared `.foliopkg`. The store marks such a listing
**Not from an approved developer** before anything is downloaded, and the installer checks the signature on the bytes
either way.

- **Folio Dev** has no list. Try unsigned work there: add a local source, or open your `.foliopkg`.
- **Folio's own packages**, the ones inside the app, are part of the signed APK and aren't checked again.
- **Already installed** packages from a developer who isn't approved keep working, but get no updates.
- **A backup** carries no signatures, so a release Folio brings a package from another phone's backup back off. Get it
  again from the Market to turn it on. Packages that were already on this phone come back as they were.

To be approved, sign your packages (above, or `signature.json` below for files) and ask the Folio maintainer to add
your key.

#### A package shared as a file

A `.foliopkg` sent to someone directly has no index to carry a signature, so it carries its own, as
`signature.json` inside the archive:

```json
{
  "format": 1,
  "key": "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE…",
  "signature": "MEUCIQ…"
}
```

It can't sign the archive it lives in, and signing the zip's bytes would be worse than useless - rebuilding a zip
from the same files changes them. It signs the files:

```
folio-pkg-files:<id>:<version>:<sha256 of "<name> <sha256>\n" for every other file, sorted by name>
```

so changing any file in the package breaks it, while repacking the same files doesn't. The same pinning applies: a
file claiming an id that belongs to another key is refused whether it arrived from a source or through a share
sheet, and the confirm sheet says which of the two it is rather than assuming nobody signed it.

Both signatures are worth having. The one in the index means the store can say who wrote a package **before**
downloading it; the one inside the package means the file still proves itself when it arrives another way.

Signing is on the publisher's side: `tools/build.py --author-keys <folder>` in `folio-packages` signs each package
with `<folder>/<package-id>.pem`, inside the archive and in the index. An author key belongs to its author and
never goes in a repo.

### Pictures

Every picture a package names - its `icon`, and a depiction's `hero` and `screenshots` (and a video's `poster`) - and every banner in the
index's `banners` is a **relative path on the source's own host**, resolved against the source's address. `assets/icons/cabinet.png` on
`https://maya.example/folio/` is fetched from `https://maya.example/folio/assets/icons/cabinet.png`.

Two reasons it works that way rather than reading them out of the `.foliopkg`:

- the store shows a package's page **before** it is installed, and downloading a 20 MB package to show a thumbnail
  would be absurd;
- every byte then comes from the one host the user chose to trust, so listing a package can't make their phone call a
  third party. Folio fetches pictures through the same client as everything else: https only, size-capped, no cookies,
  and no redirect off https.

A publishing tool copies these files out of the package when it packs it, so an author keeps them in one place.
Folio's own source is inside the app, so it reads them straight from its assets and makes no request at all.

A **video** is a file in the source the same way, at a relative path ending `.mp4`, and is fetched the same way, but
only after the person taps play. It never goes inside a `.foliopkg` (the zip's list of file kinds is unchanged), so
`.mp4`, and `.gif` for a moving picture, are allowed in a source and not in a package. `folio-pkg validate` checks that
the file is there, is H.264, is under 8 MB, and runs as long as `seconds` says.

Folio's own source is in [`source/`](source/), with the app's real themes and tweaks; it's the worked example.

### `entry.json`

```json
{
  "format": 1,
  "keyId": "7F3A91C25B0ED418",
  "timestamp": 1789660320,
  "maxAge": 1209600,
  "index": { "path": "index.json", "sha256": "…", "size": 18342 }
}
```

The client accepts an entry only when all of these hold:
1. The signature verifies with the pinned key.
2. `timestamp` isn't older than the last one it accepted for this source (rollback protection).
3. `timestamp + maxAge` hasn't passed; `maxAge` is at most 30 days (freeze protection).
4. The downloaded index matches `size` and `sha256`.

Signatures are ECDSA P-256 with SHA-256, over the file's exact bytes, in base64 DER ([ADR 0002](../adr/0002-signing.md)).
The key is pinned the first time the source is added, and Folio won't follow a key change without asking.

**How often Folio asks:** a background refresh waits at least six hours and sends `If-None-Match`, so an unchanged
source answers 304 with no body. When the entry still pins the hash of the list Folio already has, the list isn't
downloaded at all. One refresh is at most five requests: `entry.json`, its signature, the index, `revoked.json` and its
signature. Folio never calls a repository API, which is what keeps it clear of GitHub's 60-requests-an-hour limit.

### `index.json`

```json
{
  "format": 1,
  "name": "Folio packages",
  "description": "Themes and tweaks reviewed by the Folio project.",
  "icon": "icon.png",
  "issuesUrl": "https://github.com/McCal-Codes/folio-packages/issues/new",
  "featured": [{ "package": "dev.maya.sunset-icons", "label": "Theme of the week" }],
  "packages": [
    {
      "id": "dev.maya.sunset-icons",
      "version": "1.2.0",
      "url": "packages/dev.maya.sunset-icons_1.2.0.foliopkg",
      "sha256": "…",
      "size": 1468211,
      "manifest": { "…": "copy of the package's manifest.json" },
      "provenance": { "repo": "maya/sunset-icons", "commit": "3f9c2a1", "workflow": "publish.yml" }
    }
  ]
}
```

- **Package URLs:** relative to the index, or absolute https (for example a GitHub Release asset URL). Folio never calls the GitHub API for each package.
- **`url`, `sha256` and `size` come together**, or not at all. A package built into Folio has none of them, because
  there's nothing to download; a hosted package needs all three, which `folio-pkg index` checks when it builds the list.
- **Consistency:** the manifest copy must match the manifest inside the downloaded file, or the install fails.
- **`banners`** *(0.7.0, optional)*: a carousel for the top of the source's page and Featured, as Sileo shows one. See
  [Banners](#banners) below.
- **An app's identity:** an `externalApp` listing that Folio may install itself names `signerSha256`, the SHA-256
  digests of the certificates its APK is signed with (lowercase hex, as `apksigner verify --print-certs` prints them),
  and may name `versionCode`, the lowest the APK may have. Before Android's install screen, Folio reads the downloaded
  APK and refuses it unless it is a package named in `via`, at least that versionCode, and signed by a listed key. An
  APK signed with a rotated key (APK Signature Scheme v3) is accepted when its current key is listed. Without
  `signerSha256` Folio doesn't install the app itself on first install, and offers the stores in `via` instead.

### Banners

```json
"banners": {
  "itemSize": { "width": 320, "height": 160 },
  "cornerRadius": 14,
  "items": [
    { "image": "assets/banners/cabinet.webp", "title": "Cabinet: a panel on every icon", "package": "com.mccal.folio.cabinet" },
    { "image": "assets/banners/guide.webp", "title": "How to write a tweak", "url": "https://example.com/guide" }
  ]
}
```

A field of `index.json` rather than a file of its own, so it is covered by the source's signature: `entry.json` pins the
index by hash and size, and the banners are fetched, cached and kept fresh with it under the same rules (six hours at
the least, `maxAge` at the most). Modeled on Sileo's `sileo-featured.json`, without its art or its other fields.

- `items`: 1 to 12 banners, in order. Each has an `image` (a picture on the source's own host, see
  [Pictures](#pictures)), a `title` (text or a localized object, read aloud by TalkBack and drawn on the picture), and
  exactly one of `package` (a package **this source lists**) or `url` (an https page, opened in the browser).
- `itemSize` *(optional)*: the banner's shape, `width` 100 to 1200 and `height` 50 to 800. Only the ratio is used, and
  Folio keeps it between 3:2 and 12:5. Without it a banner is 16:9.
- `cornerRadius` *(optional)*: 0 to 48 dp. Without it the look decides.

Folio reads banners leniently, because they are decoration: a broken banner is left out and the rest still show, and a
`banners` field Folio can't read at all shows no carousel. Neither ever turns the source away; both are noted with the
index's other skipped fields. A banner for a package the source doesn't list is not shown, and `folio-pkg validate`
reports it, with a missing picture.

The carousel only shows in the Market's Sileo-style and Material looks; Classic and iOS-style keep the `featured` list.
It never moves by itself: you swipe it.

### `revoked.json`

```json
{ "format": 1, "timestamp": 1789660320, "packages": [{ "id": "dev.bad.pkg", "versions": ["*"], "reason": "Malware" }], "sources": [] }
```

It's signed the same way as `entry.json`. A revoked version can't be installed or updated to. One already on the phone is
turned off the way Package Safe Mode does it, its settings kept, the next time Home starts or the source is refreshed by
hand, and the user is told why; it can be removed but not tried again. Folio's own list speaks for every package, a
source's list for its own, and any source's for a package installed from a file. `"*"` in
`versions` means every version. An unsigned, broken or older revocation list is ignored rather than trusted, so a host
can't un-revoke something by serving an older list. A source can also be listed in a source the user already trusts,
which drops it before Folio calls it at all.

From 0.7.0 the list can also say a version doesn't work with some Folio releases, for breakage found after publishing:

```json
{ "incompatible": [{ "id": "dev.example.swing", "versions": ["1.0"], "folio": "(>= 0.8)", "reason": "The fold stops halfway" }] }
```

`folio` uses the `depends` operators on a Folio release (`0.8` reads as `0.8.0`). A source lists only its own packages.
A matching version is shown as unavailable with the reason, and Folio won't install it, as a new install, an update
(automatic or not) or a shared file. One that is already installed keeps working and can be removed; unlike a pulled one, it
isn't turned off.

### Trust

- **Official key:** the Folio source's key is built into the app.
- **Other sources:** the key fingerprint is shown when the user adds the source, and then pinned. If a source's key changes, Folio stops trusting it until the user confirms.

## Links

| Link | Opens |
|---|---|
| `folio://source/<url-encoded https URL>` | the Add Source sheet, pre-filled |
| `folio://package/<id>` | the package page, if a source the user added lists it |
| a shared `.foliopkg` | the install sheet; unsigned files say "Unknown developer", and a release Folio installs only files an approved developer signed |

## Capabilities

Every feature in Folio belongs to one of three classes:
- **Core:** Folio implements it (folders, dock, status, widgets, search, Focus).
- **Package:** a package configures a Core capability; Cabinet and themes are examples.
- **Integration:** it connects to something outside Folio (icon pack apps).

A package never adds behavior Folio doesn't already have. When you remove a package, the capability returns to its defaults.

`requires.features` lists the capabilities a package configures. Before installing, Folio checks that it has every one. If it doesn't, it shows "Needs a newer Folio" and doesn't install the package.

| Capability id | What Folio implements | Since |
|---|---|---|
| `theme` | Theme presets and theme files (`"folioTheme": 1`) | 0.4.0 |
| `home.layout` | Home grid, dock and layout presets | before 0.7.0 |
| `wallpaper` | Folio's wallpaper | 0.1.0 |
| `icons` | Icon style, shape and tint | before 0.7.0 |
| `icons.packs` | Icon packs found through the ADW/Nova/Lawnchair intents | by 0.4.0 |
| `tweaks.appPanels` | Cabinet (formerly App Panels) | 0.6.0 |
| `tweaks.dockMagnify` | Harborline (formerly Dock Magnification) | 0.6.0 |
| `tweaks.notificationAppRow` | Roll Call (formerly Notification App Row) | 0.6.0 |
| `tweaks.tintNotifications` | Palette (formerly Tinted Notifications) | 0.6.0 |
| `tweaks.tintMedia` | Afterglow (formerly Colored Albums, and before that Album Art Colors) | 0.6.0 |
| `tweaks.pageEffects` | Flipbook: Home pages turn in 3D as you swipe (supporters in 0.6.7, everyone in 0.6.8) | 0.6.7 |
| `tweaks.pageEffects.channels` | Page effect channels: curves, drops, turns in the page's plane and outer-edge hinges in `effect.json` | 0.7.0 |
| `tweaks.pageEffects.icons` | Icon effects: each app and folder turning, moving, scaling and fading as its page goes by, in `effect.json`'s `icons` | 0.7.0 beta 10 |
| `tweaks.foldTransition` | Duet, the fold animation, and its `options` in `tweaks.json` | 0.6.8 |
| `tweaks.standby2` | StandBy 2: clock looks, Now Playing, Up Next, notification glow and dots, and night mode on top of StandBy | 0.7.0 |
| `tweaks.standby2.quietStart` | StandBy waits while a video plays beside Home, and opens already dim in a dark room. StandBy 2 1.1.0 requires it, so a Folio from before 0.7.0 beta 9 keeps 1.0.1 | 0.7.0 beta 9 |
| `link.homeSnapshot` | The Home picture link: pictures of the settled Home and its wallpaper for an app signed with Folio's key (Fold Live), at `<app id>.homesnapshot` | 0.7.0 beta 9 |
| `island.messages` | Messages in the Dynamic Island | 0.7.x |
| `focus.modes` | Switching Home Modes / Focus | 0.7.x |
| `settings.pages` | Settings pages drawn from `settings.json` | 0.7.x |
| `scripts` | Reserved: Folio doesn't run scripts, and a `script` package is refused | Not planned |

"Since" comes from CHANGELOG.md. "Before 0.7.0" means the feature exists today but the changelog doesn't record when it arrived. The 0.1.0 entry is inherited from DuoLauncher, and 0.7.x means planned.

**Packages never get Android permissions.** Folio holds its own permissions (for example Notification access). The permissions below are Folio's rules for what a package may change; they're what the privacy label lists.

## Permissions

| Permission | What it allows | Privacy label wording |
|---|---|---|
| `home.appearance` | Colors, materials, icon style | none (appearance only) |
| `home.layout` | Changing the Home grid and dock | Changes your Home layout |
| `icons` | Replacing app icons | none |
| `wallpaper` | Setting Folio's wallpaper | none |
| `tweaks` | Turning built-in tweaks on or off | Changes Folio tweaks |
| `island.messages` | Showing messages in the Dynamic Island | Shows island messages |
| `focus.switch` | Switching Home Modes / Focus | Switches Home Modes |
| `fold.state` | Reading whether the phone is folded | Reads fold state |
| `time` | Running on a schedule | Runs on a schedule |
| `apps.open` | Opening an app the user picked | Opens apps |

New permissions come with a new format version.

## Versioning this format

- **Additive changes** (new optional fields, new kinds or block types) keep `format: 1`. Older Folio versions ignore what they don't know:
  - An unknown **field** is skipped, and the rest of the file is used. This is how `videos` (beta 10) reaches a Folio
    that predates it: its `screenshots` reader knows `images` only, lists `videos` as ignored and shows the pictures.
  - An unknown **block** in a page is skipped, so the rest of the page still shows.
  - An unknown **kind, permission, section, screen or capability**, or a higher `format`, means the package needs a newer
    Folio. Folio won't install it rather than guess: those values decide what a package may change.
- **Breaking changes** use `format: 2`, with a new schema folder. Folio keeps reading v1.
- **Compatibility:** every v1 package in `market/src/test/resources/corpus/v1/` must keep installing in every future Folio version. They're real packed `.foliopkg` files, and `CompatibilityCorpusTest` installs, applies and removes each one on every run. Entries are added, never changed.
- **Folio's own source** (`source/`) is part of the test suite: its files are checked against these schemas and read by the parsers on every run.
