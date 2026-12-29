# The developer's own switches

One build, three faces: what a stranger sees, what a supporter sees, and what the developer sees. It exists so a
gated feature can be checked without three phones and three codes, and so a bug reported against an older Folio can
be reproduced without installing that older Folio.

**It cannot be reached from a build anyone else has.** Two locks, both of which have to be open:

1. The package id ends in `.dev`. A release build's doesn't.
2. `BetaKeys.TEST` holds a development public key, and a code signed with its private half has been pasted in
   Settings › Supporter. The private half lives in `~/.folio/folio-dev-key.pem`, mode 600, never committed.

A release build refuses the development key outright: the check is on the package name, so `com.mccal.folio` will not
open these switches whatever code is pasted into it.

## Which Folio is on the phone

Three builds, and the phone should never leave you guessing which one you are looking at.

| Build | App id | Name on the phone | Icon |
|---|---|---|---|
| `release` | `com.mccal.folio` | Folio | teal |
| `fast` | `com.mccal.folio.dev` | Folio Dev | amber |
| `debug` | `com.mccal.folio.dev` | Folio Debug | amber |

`fast` and `debug` share the app id on purpose, so installing one over the other keeps the layout and settings you
have been testing with. Only the name differs, and it has to: a debug build is far slower than `fast`, so a frame
measurement taken on one means nothing beside a number from the other.

**One id for dev builds, always.** Never mint a new package for a one-off test build. On 23 Sep 2026 the phone had
five Folios on it (`com.mccal.folio`, `.dev`, `.fix067`, `.profile`, `.baselineprofile`), the `.dev` one was running
`0.7.0-beta.1` from a line that had been abandoned, and that number read as *newer* than the real Folio's 0.6.6. The
throwaway ids were deleted and the rule is this table.

The baseline profile is the one exception: `:baselineprofile` needs its own id to drive the app under test. Uninstall
it when a run is finished, since it is rebuilt whenever the next run needs it.

## Starting the test states from a PC

The `fast` and `debug` builds listen for six adb commands, so the Island tester states and the "New build" page do not
need the tap path through Settings. The receiver is not in the release build, and it only accepts senders that hold
`android.permission.DUMP`, which the adb shell has.

```bash
# any state on the Island tester page, or clear
adb shell am broadcast -n com.mccal.folio.dev/com.mccal.folio.DevCommands -a com.mccal.folio.dev.ISLAND --es kind countdown

# mark this build's "New build" page as seen
adb shell am broadcast -n com.mccal.folio.dev/com.mccal.folio.DevCommands -a com.mccal.folio.dev.MARK_SEEN

# name each composable that recomposes in a system trace, until Folio restarts
adb shell am broadcast -n com.mccal.folio.dev/com.mccal.folio.DevCommands -a com.mccal.folio.dev.COMPOSE_TRACE
adb shell atrace -t 3 view -a com.mccal.folio.dev

# hold StandBy off for 10 minutes (at most 120; 0 lets it come on again), so a phone on its charger or a stand shows Home
adb shell am broadcast -n com.mccal.folio.dev/com.mccal.folio.DevCommands -a com.mccal.folio.dev.STANDBY_PAUSE --ei minutes 10

# act like a Fold without a hinge sensor until Folio restarts, to test the tent card and Read it with Shizuku
# (forget also drops a tent already read through Shizuku; --ez on false uses the sensor again)
adb shell am broadcast -n com.mccal.folio.dev/com.mccal.folio.DevCommands -a com.mccal.folio.dev.SENSORLESS --ez forget true

# copy every saved crash report where adb can read it, then pull them (a Fast build isn't debuggable, so run-as can't)
adb shell am broadcast -n com.mccal.folio.dev/com.mccal.folio.DevCommands -a com.mccal.folio.dev.EXPORT_CRASHES
adb pull /sdcard/Android/data/com.mccal.folio.dev/files/crash-reports
```

With COMPOSE_TRACE on, each "Compose:recompose" in the trace is followed by sections named after the composables
rebuilt, with file and line (for example `com.mccal.folio.StatusRail (StatusRail.kt:250)`). Use it to find what keeps a
screen redrawing when nothing on it should move.
Each state change made outside a composition also gets a `write ...` section holding its call stack (first 24 frames).
The fast build shrinks names, so map them back with that build's `app/build/outputs/mapping/fast/mapping.txt`. This shows
what set off a recomposition, not only what was rebuilt.
To read a trace saved as text, use `tools/trace-report.py`. `slow` lists the frames over 12 ms with their biggest
sections, `tree` prints the composable tree of one frame, and `under --anchor TEXT` sums the composables below a section.
`writes --mapping mapping.txt` maps the names back and lists the state writes just before each slow frame.

Kinds: `incoming-call`, `ongoing-call`, `countdown`, `alarm`, `alarm-deaf`, `navigation`, `progress`, `music`,
`message`, `other-app`, `long-message`, `notice`, `notice-undo`, `charging`, `silent-on`, `silent-off`, `focus`,
`bluetooth`, `clear`. An unknown kind logs the list under the tag `FolioDevCommands`. The states clear themselves
after a minute, as on the tester page.

## Making the key, once

```bash
mkdir -p ~/.folio && cd ~/.folio
python3 ~/dev/duo-fold-launcher/scripts/beta-code.py newkey --key folio-dev-key.pem
```

It prints the public half. Paste that into `BetaKeys.TEST` (`app/src/main/java/com/mccal/folio/Supporter.kt`). A new
key stops every development code already minted, which matters to nobody but you.

## Minting codes for yourself

```bash
cd ~/.folio
# the unlock: the dev scope, plus every supporter scope so one code does everything
python3 ~/dev/duo-fold-launcher/scripts/beta-code.py mint --key folio-dev-key.pem --scopes dev,beta,look,power,keys --tier 2

# a supporter code to test redeeming, exactly as a supporter's behaves
python3 ~/dev/duo-fold-launcher/scripts/beta-code.py mint --key folio-dev-key.pem --scopes beta,look,power,keys --tier 2

# the same, but one month from the day it is redeemed
python3 ~/dev/duo-fold-launcher/scripts/beta-code.py mint --key folio-dev-key.pem --scopes beta,look,power,keys --tier 2 --months 1
```

The supporter-signed codes in `supporter-codes*.txt` are **not** accepted as an unlock: the dev scope is checked, and
a code handed to a supporter never carries it.

## What the switches do

In Settings › Supporter, on a development build:

- **Behave as** — *Free* is the app as a stranger has it, *Supporter* grants every scope a code can carry without a
  code, *Developer* is that plus anything built for testing. Beta features still need the Beta Updates switch, the
  way they do for a real supporter, so the gate is tested rather than bypassed.
- **Update channel** — *The Beta Updates switch* leaves that switch in charge; *Stable only* and *Betas too* aim
  Software Update regardless of it, so the update path can be walked as a stranger sees it.
- **Features** — each of this release's features can be turned off to see how Folio behaved before it arrived.

**Lock and forget the switches** removes all of it: the unlock, the face, the channel and every feature flag. The
build then behaves exactly like anyone else's.

## Testing a redeem end to end

Install the development build beside the one you use rather than over it — a debug build of an older line is a
downgrade of the newer one, and the newer one is probably your Home app:

```bash
# in a throwaway worktree, so the change never reaches a commit
applicationIdSuffix = ".test.dev"   # still ends in .dev, so the switches still appear
```

Then: paste a supporter code in Settings › Supporter, check the row says when it runs out, force-stop and reopen to
prove it survives, and *Remove code* to prove it goes. A months code re-pasted after its window resumes the window
rather than starting a new one — that is the behaviour worth checking by hand, since no test can see the phone's own
clock.
