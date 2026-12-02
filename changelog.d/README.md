# Release notes waiting for the next release

How to add a note (ADR 0014, REL-39):

1. Make a file here named after your branch, with `/` as `-`: `feat/big-clock` writes `changelog.d/feat-big-clock.md`.
2. Put the line under its heading, exactly as it would read in CHANGELOG.md: `### Added`, then `- **Title of 40 characters or fewer:** what a person sees. <!-- beta 7 -->`
3. One file per change; it may hold several lines and several headings. Never edit another branch's file.
4. Check it with `python3 tools/changelog.py check`, and see the section with `python3 tools/changelog.py preview`.
5. A line added straight to CHANGELOG.md's Unreleased section still counts; at release time `collect` folds these in and deletes them.

This README is not a note; `collect` leaves it.
