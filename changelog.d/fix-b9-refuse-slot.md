### Fixed
- **Packages with a slot are refused:** Folio now refuses a package that says only one of its kind can be on at a time. That needs exclusive-slot support, which Folio doesn't have yet. Getting, updating, opening a file and restoring a backup all refuse it in the same words. One already on your phone stays with its settings and says it's refused. <!-- beta 9 -->
- **Try Again checks the package first:** Try Again, Undo and a restore no longer turn on a package Folio refuses. A restored package Folio can't check yet stays off with its settings until its source lists it or you install it again. <!-- beta 9 -->
- **A conflict says what to update:** The Market now names the package to update first when one you have is too old for another. It only says so when one of your sources has that update. <!-- beta 9 -->

### For testers
- **folio-pkg refuses a slot:** `folio-pkg validate` reports `slot` as an error. The field is reserved until switching is built. <!-- beta 9 -->
