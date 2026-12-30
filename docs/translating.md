# Translating Folio

Folio follows your phone's language. On Android 13 and later you can also pick Folio's language on its own, in
Android Settings › Apps › Folio › Language. Every word Folio shows lives in one file per language, so a translation
is a single file.

| Language | File | State |
|---|---|---|
| English | `app/src/main/res/values/strings.xml` | the source |
| Korean | `app/src/main/res/values-b+ko/strings.xml` | beta: a community translation, with newer lines waiting for a native speaker's review |
| Simplified Chinese | `app/src/main/res/values-b+zh+Hans/strings.xml` | beta: drafted, waiting for a native speaker's review |

`python3 tools/check-translations.py --report` shows how complete each language is.

## Correcting a translation

Open an issue with the **Translation / correction** form, or send a pull request that edits the language's
`strings.xml`. Say what the English means where it isn't obvious; the English file is the reference.

## Adding a language

1. Copy `values/strings.xml` to `values-b+<language>/strings.xml`, for example `values-b+zh+Hant` or `values-b+es`.
2. Translate the text between the tags. Leave the `name="…"` attributes alone. A line you aren't sure about can be
   left out while the language is new: English shows in its place.
3. Keep every placeholder exactly: `%1$s` is text, `%1$d` is a number, and the number says which one, so they can move
   within a sentence. `\n` is a line break.
4. Escape an apostrophe as `\'` and a straight double quote as `\"`. Curly quotes (“ ” 「 」) need nothing.
5. A plural has one `<item>` per form the language uses. Chinese and Japanese use only `other`.
6. Leave product names as they are: Folio, Market, Keyd, Ko-fi, and the tweak names (Cabinet, Harborline, Roll Call,
   Palette, Colored Albums).
7. Where Folio borrows an iOS idea, follow Apple's own wording in that language, even where Apple keeps the English:
   Apple's Korean says Dynamic Island and Spotlight but 제어 센터 for Control Center; its Simplified Chinese says 灵动岛,
   聚焦搜索 and 控制中心. Each language's file lists the terms it uses at the top.

The build checks that every placeholder in a translation matches the English, so a slip there fails before it ships.
Android builds the language list from the `values-*` folders, so a new folder is all it takes for Folio to appear in
Android 13's per-app language picker. Right-to-left languages are welcome, but Folio hasn't been checked in RTL yet:
please report layout problems rather than working around them in the translation.

## When a language ships

Every language in the app shows in that picker, so a new one is merged once it is about 95% done (`SHIP_AT` in
`tools/check-translations.py`). Until it is complete it is listed in `PARTIAL_LOCALES` in the same file: its missing
lines show in English, and they don't fail other people's pull requests. A language that is complete is not on that
list, and every change that adds English text adds it there too (CI checks).

Before the first partial language is merged, Android lint's MissingTranslation check needs to skip it as well. That is
not set up yet.
