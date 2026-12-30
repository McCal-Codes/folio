# The Folio source

This is Folio's own source: the themes and tweaks built into the app, written in the package format so the Market
treats them like anything else. It's real content, generated from the app's own `TweakFeatures` and theme presets, and
it doubles as the worked example for authors and as the parsers' test data.

```
index.json                 the package list, with a copy of every manifest
revoked.json               nothing is revoked; the list exists so the format is always there
assets/                    images the index and depictions point at
packages/<name>/
  manifest.json            what the package is and what it may change
  depiction.json           its page in the Market
  tweaks.json              for tweak packages: which built-in tweak to turn on
```

## Where each package is written

The eight tweaks are written in [McCal-Codes/folio-tweaks](https://github.com/McCal-Codes/folio-tweaks), Folio's
first-party source: manifest, page, changelog, pictures and what each one switches on. What is here is a copy of them at
the commit named in [`../tweaks.pin.json`](../tweaks.pin.json). **Don't edit those copies**: CI fails if they differ
from the pin. The themes, the app listings and `revoked.json` are written here.

To bring in a change, merge it in folio-tweaks first, then:

```bash
python3 tools/sync-bundled-tweaks.py update --commit <full folio-tweaks commit id>
python3 tools/sync-bundled-tweaks.py check --upstream
```

`update` copies every package that `index.json` lists and folio-tweaks has a folder for, with the pictures it names,
rewrites those entries in `index.json` and writes the pin. To bundle another one, add its entry to `index.json` first.
The repository it reads is the pin's `repository`. `check` needs no network and runs with the other tool tests; CI also
compares the pin with GitHub. While a folio-tweaks change is still being written, `update --from ../folio-tweaks` copies
its working tree and leaves the commit empty, which CI refuses, so the Folio change can't merge first.

Bundled copies update with a Folio release. A phone gets a newer version between releases from the folio-tweaks source
itself, when it has that source.

## What's here

| Package | Section | Configures |
|---|---|---|
| Cabinet | tweaks | `tweaks.appPanels` |
| Harborline | tweaks | `tweaks.dockMagnify` |
| Roll Call | tweaks | `tweaks.notificationAppRow` |
| Palette | tweaks | `tweaks.tintNotifications` |
| Afterglow | tweaks | `tweaks.tintMedia` |
| Flipbook | tweaks | `tweaks.pageEffects` |
| Duet | tweaks | `tweaks.foldTransition` |
| StandBy 2 | tweaks | `tweaks.standby2` |
| Performatively, Dotto | apps | `externalApp`, from Google Play |
| Classic, Dark, Tinted and Clear themes | themes | `theme` |

These ship inside the app, so their index entries have no `url`, `sha256` or `size`: there's nothing to download.
A hosted source (the Community one, or your own) fills those in, and everything else is identical.

## What the publishing job adds

`entry.json`, `entry.json.sig`, `revoked.json.sig` and `key.pub` are produced when the source is published, so the
signing key never sits in this repository (Phase 8). Until then the files here are the content, not a signed source, and
Folio's built-in copy is used directly.

## Images

The tweaks' icons, page pictures and captures come from folio-tweaks with the packages; their drawings are there too.
The themes' icons are drawn by `assets/icons/generate.py` here. `assets/home-clear.webp` is a real capture of the Clear
theme.
