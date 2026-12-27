# Retrospectives

One short write-up per beta and per stable: what the release was for, what got past the checks, what was learned,
and what changes because of it. The point is that the same kind of mistake is not found twice. The rule is
[REL-44](../../standards/releases.md#betas).

A retrospective is not the release notes (what a person gets), the runbook (how the build is made, REL-26) or the
tracker (what is open right now). It is the page the next release starts from.

## When

1. **Start it when the release's first candidate is built.** Add a row to "What got past the checks" the day a bug
   is found, while the cause is still fresh. Do not reconstruct it afterwards.
2. **Close the first part before the tag.** Lessons and actions are written, and each action has an owner.
3. **Fill "After it shipped" within a week of the release**, from what testers and supporters reported.
4. **Read the last one before the next release's first branch.** Its open actions are the first rows of the new
   one's "Carried over" table.

## How to write one

- **Blameless.** Say how the bug got in and why nothing caught it. Never say who. A session, a person or a tool
  that made a mistake had a reason that made sense at the time; write the reason down, because the reason is what
  can be fixed.
- **Three questions per bug.** How did it get in? Why did the checks miss it? How was it found? The second answer is
  the valuable one: it names the hole.
- **Name the class, not only the bug.** "The folder was drawn inside the widget" is a bug. "Preview and commit were
  computed by two rules" is a class, and a class can be searched for.
- **Evidence, not memory.** Commit, test name, capture or log for every claim. Use the tracker's words precisely:
  *reported*, *reproduced*, *existing fix verified*, *needs device data*.
- **Every lesson ends somewhere.** One of: a numbered rule in a standard, a test, a tool or CI check, a tracked
  issue with an owner and a target release, or "accepted, no action" with the reason. A lesson that ends nowhere is
  a note, and notes are not read again.
- **Few actions.** Five to seven at most, picked for the classes they close. Prefer one that makes the mistake
  impossible (a shared function, a check that fails the build) over one that asks people to remember.
- **No personal information.** No reporter names, account details or raw support logs. Describe the report.
- **Good things count.** What worked is written down so that it is done again on purpose.

### Action types

| Type | Meaning |
|---|---|
| Prevent | The mistake can no longer be made: one shared rule, a type, a build check |
| Detect | The mistake is caught sooner: a test, a lint rule, a matrix entry, a device step in the runbook |
| Repair | A known instance still in the code is fixed |
| Investigate | The cause is not proven yet; the action is to prove it |
| Process | How the release is run changes: a script, a checklist line, a rule in a standard |

## Template

Copy this into `docs/releases/retrospectives/<version>.md`.

```markdown
# Retrospective: Folio <version>

*Status: open (candidate) | closed before tag | closed after ship. Tag `<tag>`, built from `<commit>`.*

## What it was for

The release's goal in two or three lines, and whether it was met. Link the notes and the tracker.

## What went well

- Worth repeating, with the evidence that it worked.

## What got past the checks

| # | What a person saw | How it got in | Why the checks missed it | How it was found | Class | Fix |
|---|---|---|---|---|---|---|

## What slowed the release down

- Tooling, machine, process. One line each, with what it cost.

## Lessons

- **L1.** One sentence that would still be true in a year. (From #1, #4.)

## Actions

| # | Action | Type | Ends in | Owner | Due | Status |
|---|---|---|---|---|---|---|

## Carried over

| From | Action | What happened to it |
|---|---|---|

## After it shipped

Filled within a week of the release: what testers reported, which reports were new escapes (add them to the table
above), and whether the goal held on real devices.
```

## Index

Newest first.

| Version | Status | Open actions |
|---|---|---|
| [0.7.1-beta.1](0.7.1-beta.1.md) | open (candidate) | none yet |
| [0.7.0](0.7.0.md) | closed before tag | A1, A2 (McCal to accept) |
| [0.7.0-beta.10](0.7.0-beta.10.md) | open (candidate) | none |
| [0.7.0-beta.9](0.7.0-beta.9.md) | closed after ship (written late) | see the page |
| [0.7.0-beta.8](0.7.0-beta.8.md) | open (candidate) | see the page |

## Where the method comes from

- Google's Site Reliability Engineering practice of blameless postmortems: write down causes rather than culprits,
  and treat a postmortem without tracked, owned follow-up as unfinished. The action types above (prevent, detect,
  repair, investigate) follow its action-item categories.
  [Postmortem culture (SRE book)](https://sre.google/sre-book/postmortem-culture/),
  [Postmortem culture (SRE workbook)](https://sre.google/workbook/postmortem-culture/),
  [Postmortem action items](https://research.google/pubs/pub45906/).
- Atlassian's team retrospective and "4 Ls" plays: look at what worked as well as what did not, and leave with a
  small number of actions that each have an owner and a date.
  [Retrospective](https://www.atlassian.com/team-playbook/plays/retrospective),
  [4 Ls](https://www.atlassian.com/team-playbook/plays/4-ls-retrospective-technique).
- Google Play's release guidance: release in stages, watch crashes and ANRs after each stage, and have someone
  accountable for those numbers. Folio's betas are its stages, and "After it shipped" is where that watching is
  written down.
  [Release with confidence](https://play.google.com/console/about/releasewithconfidence/),
  [Android vitals](https://play.google.com/console/about/vitals/).
