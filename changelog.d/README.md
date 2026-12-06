# Release notes waiting for the next release

How to add a note (ADR 0014, REL-39):

1. Make a file here named after your branch, with `/` as `-`: `feat/big-clock` writes `changelog.d/feat-big-clock.md`.
2. Put the line under its heading, exactly as it would read in CHANGELOG.md: `### Added`, then `- **Title of 40 characters or fewer:** One sentence of 90 characters or fewer. <!-- beta 8 -->`
3. Write the first sentence for the person using Folio (REL-41). What's New in the app shows the title and that sentence and nothing more, so it has to stand alone: short, plain, about what they will see. More sentences may follow; they are for the full changelog, which What's New links to.
4. A line only a tester needs, such as a Folio Dev page or what a bug report holds, goes under `### For testers`. What's New leaves it out, except on Folio Dev (REL-43).
5. One file per change; it may hold several lines and several headings. Never edit another branch's file.
6. Check it with `python3 tools/changelog.py check`, and see the section with `python3 tools/changelog.py preview`.
7. A line added straight to CHANGELOG.md's Unreleased section still counts; at release time `collect` folds these in and deletes them, and `lead` puts the four features What's New leads with first (REL-42).

## The same fix, written well and overexplained

Written well: the first sentence says what changed for the person, in 80 characters. The cause comes after it, for the full changelog.

```
- **Home pages stay level:** A short upward drag no longer leaves one Home page higher than the one beside it. It happened unfolded, on a page whose rows fill the screen. <!-- beta 8 -->
```

Overexplained: the first sentence is 175 characters of how it happened, with a measurement nobody using Folio needs. `check` refuses it.

```
- **Home pages stay level:** unfolded, a short upward drag on a Home page whose rows fill the screen could scroll that page by a small step, leaving it 8 dp above the page beside it until Folio restarted. <!-- beta 8 -->
```

Things that belong after the first sentence, or nowhere: frame rates, dp and millisecond values, the name of a class or a setting key, which helper screen was the wrong size, and a caveat that applies to one phone in a hundred.

This README is not a note; `collect` leaves it.
