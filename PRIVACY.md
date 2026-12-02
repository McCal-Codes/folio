# Data and permissions

Folio stores settings, Home layout, widget placement, and selected wallpaper locally. It has no account system, advertising, analytics SDK, or automatic crash reporting, and no backend except the small worker supporters' beta updates go through (see Supporter codes below).

## Data used on your device

- Installed app names, icons, launch activities, and eligible work-profile entries populate Home and the App Library.
- Widget providers control their content, accounts, and network activity; Android hosts their widgets.
- Battery, Wi-Fi, cellular signal, and airplane-mode readings populate the Home status bar while visible. Signal display does not require location access.
- Selecting a photo creates a local preview. Apply commits it; cancel preserves the previous background. Android's picker grants access to chosen images only.
- Sunrise/sunset appearance stores coordinates you enter or explicitly request through approximate location. Times are calculated locally. There is no background location tracking, and Clear location removes the stored coordinates.

## Optional access

The “Folio gestures & overlays” accessibility service opens notifications or Quick Settings in response to your gesture. If you turn them on, it also draws Folio’s dock handle and Dynamic Island over other apps, launches your dock apps and performs Home. When you ask for one, it runs the other Android global actions too: Back, Recents, lock screen, screenshot, the power menu, split screen, play/pause, closing the shade and the accessibility All Apps menu. It cannot retrieve window contents or perform gesture injection and unsubscribes from accessibility events when connected. You can disable it in Android Accessibility settings and continue using the launcher. One exception: when Folio’s panels open over another app and Blur is on, it takes a single screenshot only to blur it behind the panel. The picture is shrunk at once, kept in memory, never saved, logged or sent, and dropped when the panel closes; setting Blur to zero or turning on Reduce Transparency stops it.

Notification access (optional) lets the Dynamic Island and Notification Center show music, calls, timers, navigation, progress and your notifications. Other apps' notifications only pop up in the island if you turn on Dynamic Island › Other notifications and leave that app switched on; the list of apps there is built from notifications you've received and isn't saved, except for the apps you turn off. Notification content is kept only in memory while shown and is cleared when access is turned off; it is never stored or sent anywhere. When you use quick reply or Mark as Read, Folio passes your text to that notification’s own reply action inside the messaging app (the same thing the system notification shade does); Folio itself sends nothing over the network. Spotlight’s Message button opens your texting app, or OpenBubbles/BlueBubbles if you choose one, with the contact’s number or email.

Contacts (optional) are searched on the device from Spotlight only. When Bluetooth headphones or a speaker connects, its name is shown on Home or in the island; the name comes from Android's list of audio devices, needs no permission and isn't stored. Folio remembers the last apps you launched on the device to suggest them in Spotlight, and learns how fast you open and close the phone to pace the fold animation; both stay in Folio’s private storage.

AirPods battery with root (optional, System Bridge, off until you turn it on) reads Android's own Bluetooth record of the AirPods paired with this phone, only when you ask or the headphones card shows. It does not scan, so nothing about anyone else's devices is seen. The reading is kept in memory only and never sent; the report you can copy to the clipboard replaces Bluetooth addresses and shortens device names unless you choose to include them.

Private While Recording (optional, off by default, Android 15 and later) uses the normal DETECT_SCREEN_RECORDING permission, which Android grants with the app and never asks about. It tells Folio only whether its own windows are visible in a screen recording or share, and Folio then switches Home to the private view. It does not read what is recorded, and nothing leaves the phone. Widgets, Today View and Spotlight suggestions are not hidden during a recording.

AirPods battery without root (optional, off until you turn it on in Settings › Dynamic Island, and only with the Nearby devices permission) listens for a few seconds to the battery message AirPods broadcast, only while your AirPods are connected and an AirPods battery card is on screen. A Bluetooth scan can hear other people's AirPods nearby: Folio keeps only the strongest one close to the phone, refuses to guess when two are equally close, and drops every other one the moment it arrives. It never stores, logs or sends a Bluetooth address or the broadcast's bytes, and it is not used for location. The reading (battery, charging, model) stays in memory; the report you can copy holds only those values and the time they were read.

Android controls widget-binding approval and Home-app selection. Providers can require separate setup or permissions.

## The Market (0.6.6, for supporters)

- **Folio's own packages need no network at all.** The themes and tweaks in the store ship inside the app.
- **A source is only contacted once you add it.** Folio reads static files over HTTPS — a signed entry file, the
  package list, an optional revocation list, and any package you choose to get. It never calls a repository API.
- **A refresh is at most five requests, no more often than every six hours**, and it sends `If-None-Match` so an
  unchanged source answers with nothing. Background refreshing is **off** until you turn it on (in Market settings, or by answering the one question the first time the Market opens). Once on, it asks sources you added once a day at most, and waits
  for Wi-Fi unless you say otherwise. A source is only contacted once you add it. Update notices are off until you turn them on, and Android asks for permission to show them. With the beta feature on, a newer version of a package you installed from a source is also downloaded in the background, checked against the source's checksum and the author's signature, and installed when it changes none of your settings; its switch is off until you turn it on, and a source is never asked more often than before.
- **Nothing identifies you.** Requests carry `User-Agent: Folio` and nothing else: no account, no id, no cookies. A
  source can see that some copy of Folio asked for a file, the way any web server can.
- **A package is data, not code.** It configures things Folio already does; it gets no Android permissions, and it
  can't reach your apps, notifications, contacts, calendar or the network. Each package's page lists what it changes
  before you get it.
- **Removing a source forgets it**, along with its pinned key and its cached list.

## Google and other apps

Discover widget (optional, for supporters on the beta). The card reads one news source at a time, chosen in its News feed menu: Google News (the default; news.google.com), BBC News (feeds.bbci.co.uk) or The Guardian (www.theguardian.com). Only the source you chose is ever asked, and only for its public news feed (RSS), never for an article page. While Home is open, the card asks that feed for the headlines of the section you chose, no more often than every twenty minutes. Picking a source, a section or a picture choice, or tapping the updated line (at most once every thirty seconds), can ask once sooner. Every request is https only, goes to that source's host and follows no redirect to any other host, and carries only the address and the generic name "Folio": no account, cookie, identifier or advertising id. Only the Google News address carries your phone's language and region (for example en-US) so the stories are in your language; BBC News and The Guardian get neither. The source can see your phone's internet address and which section you asked for, as with any news reader; the sources you did not choose see nothing. To spare the source, Folio keeps the ETag or Last-Modified value a server sent with a feed and sends it back, in the standard If-None-Match and If-Modified-Since headers and nothing else, so the server can answer "unchanged"; it is kept on the phone only. When a source answers "too many requests" or an error of its own (429 or 5xx), Folio leaves that source alone for twenty minutes, doubling for each failure in a row up to six hours, or as long as the server asks (up to a day), and does not ask it even when you tap refresh. Folio keeps the last headlines of each section of each source, your chosen source, section and style on the phone so the card can draw at once and work offline; they are not sent anywhere and clear with Folio's data. It also keeps, on the phone only, the outlets you chose to show less of, and a short code for each story you opened in the last day (not its address), so the card can leave those outlets out and dim stories you have read. A story you tap opens in your browser, and that site's own policy applies from there. Share and Copy link only hand a story's link to Android's share sheet or clipboard; Folio sends nothing itself.

Discover pictures (the Pictures setting in the Discover card's menu, with two choices). **Text only is the default and stays so until you pick the other: nothing extra is ever fetched, and the card shows headlines only, from whichever source you chose.** Feed pictures fetches nothing by itself when you choose it; the next refresh does. Folio uses only the pictures a news feed already carries for a story (a thumbnail, media or image attachment in the feed itself) and downloads each one (at most 1.5 MB) from the address the feed names, which is that outlet's own picture host: with BBC News today ichef.bbci.co.uk, with The Guardian i.guim.co.uk. No article page is opened and nothing is looked up about a story: Folio asks no website anything beyond the source's feed and the pictures that feed names. Each refresh looks at the first six stories the card can show that have no picture yet, never one from an outlet you chose to show less of. Every request is https only, follows at most three redirects that must each stay on a public https address (an address on your own network is refused), and carries only the address it fetches and the generic name "Folio": no account, cookie, identifier or advertising id. The picture host can see your phone's internet address and that this picture was fetched, as with any reader's browser. Only on Wi-Fi is on until you turn it off, so pictures download on unmetered Wi-Fi or Ethernet only. Pictures are shrunk and kept on the phone only until their story leaves the saved lists (at most 40 are kept); going back to Text only deletes every one of them at once. A story with no picture, or whose fetch fails, stays text only with no empty box and is tried again after thirty minutes (a failed request) or six hours (no picture found). Google News carries no pictures in its feed, so with it Feed pictures fetches nothing. Nothing is sent to anyone but the servers named here.

Discover and Google search use the installed Google app. Apps, search results, articles, and widgets may use their providers' network services and accounts. Those apps' policies and settings apply; Folio does not proxy their traffic or collect their content.

## Every server, in one place

This is the whole list. `tools/check-network-hosts.py` runs in CI and fails unless the first table names every server Folio's own code contacts, and every row still matches the code, so this page cannot drift from the app. Every request carries `User-Agent: Folio` and no cookies, account or id, so a server learns what any web server learns: that some copy of Folio asked for a file, and from which network address.

### Servers Folio contacts

| Host | What for | When | What it can see |
|---|---|---|---|
| `api.github.com` | Software Update: the newest release (or the recent list, for Beta Updates), and the release tags for the Beta Updates preview | About once a day (Automatic Updates: Automatic or Notify Me), when you open Software Update or tap Check for Updates, and each time you open Beta Updates without a supporter code. Manual checks only when you open the page or tap the button | A plain request for public data. Nothing about you or your phone |
| `raw.githubusercontent.com` | The Roadmap file, the Supporters list file, and the newest beta's public release notes for the Beta Updates preview | When you open Settings › Roadmap or the Supporters list (each at most every six hours), and each time you open Beta Updates without a supporter code | A plain request for a public file. Nothing about you or your phone |
| `folio-supporter-codes.mccal.workers.dev` | Folio's supporter worker: supporters' beta releases and downloads, and Renew automatically | Only with Beta Updates on, when Software Update checks; and only if you turn on Renew automatically, at most once a day in the last week of your code or after it ends | Your supporter code, in an `Authorization: Bearer` header, so the worker can check it. Nothing else; see Supporter codes below for what the worker keeps |
| `mccal-codes.github.io` | Folio's supporter Market source (`/folio-keyd/`), added when you redeem your first code, and Folio Community Tweaks (`/folio-tweaks/`), only if you add it | Like any Market source: only once it is added, at most five requests per refresh and no more often than every six hours; background refreshing stays off until you turn it on | Static files requested with `If-None-Match`. Nothing identifies you |

Not on this list because only you choose them: Market sources you add, and the addresses their packages name (pictures only ever come from the source's own host); Folio contacts a source only once you add it. The release download address comes from GitHub's own answer, and a widget's network use is its provider's. The checker prints these code paths on every run so a reviewer can see them.

### Links Folio opens in your browser

Folio hands these to your browser or another app when you tap them. Your browser contacts the site, not Folio, and that site's own policy applies.

| Host | Where it comes from |
|---|---|
| `github.com` | Report a Bug, Suggest a Feature, Help Translate, Known Issues and a Market package's issue link open GitHub's pages. Wallpaper credits also record GitHub addresses; Folio does not fetch them |
| `ko-fi.com` | The Ko-fi row on the Supporter page, and the supporter reminder notification |
| `f-droid.org` | A Market app that is published on F-Droid opens its F-Droid page |
| `www.google.com`, `noai.duckduckgo.com`, `www.bing.com`, `search.brave.com`, `www.ecosia.org`, `www.startpage.com`, `www.qwant.com`, `kagi.com` | The search engine you pick for Spotlight's web search, when you search the web. The text you searched for is in the address your browser opens |
| `chatgpt.com`, `claude.ai`, `www.perplexity.ai` | Ask ChatGPT, Ask Claude and Perplexity in Spotlight, when you tap one. The text you typed is in the address your browser opens |
| `unsplash.com`, `www.loc.gov`, `natlib.govt.nz` | The place a bundled wallpaper came from, recorded with its credit. Folio does not fetch them |

### Folio Dev builds only

Folio Dev, the build for people who write Market sources, can also read a source served from the phone itself. It never leaves the phone.

| Host | What for |
|---|---|
| `localhost`, `127.0.0.1` | A Market source served from this phone over `adb reverse`, in plain HTTP |

## Export, reports, and removal

A layout export is created only when you choose Save in Backup and select a destination. It can reveal installed apps, folder names, profile metadata, and layout preferences. Since 0.7.0 beta 7 it also holds your Folio settings (tweaks, theme mode and accent, Control Center, island, dock, Focus modes and the other switches in Settings), which wallpaper you use, the photo behind Home when one is set and the file stays under 8 MB, and the addresses of Market sources you added by hand (a source whose address has a user name or anything after its path stays out, and sign-in tokens are removed from a custom search address). Settings can name apps you picked, such as apps whose island alerts are off. A backup never holds supporter codes or renewal data, passwords, keys or tokens, Market source keys, the Hidden Apps list, your location for Sunrise and Sunset, Simple Mode's people to call, badge counts, Spotlight history, AirPods addresses or Diagnostics; Folio also ignores those if a file it is given contains them. Review a backup before sharing it, especially one with your photo in it.

**Import from Nova Launcher** (Settings › Backup) reads a `.novabackup` file you pick. Folio copies only its `nova.db` into its own cache, reads where your apps, folders, dock and widgets were, and deletes the copy before the review opens. Nova's settings are not read, nothing is sent anywhere, and nothing changes until you choose Restore.

**Software Update** (Settings › Software Update) contacts GitHub's public releases API (api.github.com) about once a day (Automatic Updates: Automatic, the default, or Notify Me), when you open Software Update, and when you tap Check for Updates. Choose Manual to only check when you open the page or tap the button. It downloads the release APK from GitHub, verifies its SHA-256 and signing key on your phone, and hands it to Android's installer; nothing about you or your phone is sent. Folio asks for "Install unknown apps" only to install its own updates.

**Supporter codes.** A code is checked on the phone when you redeem it; nothing is sent. If the code includes betas, Beta Updates turns on, and Software Update then also asks Folio's own supporter worker, `folio-supporter-codes.mccal.workers.dev` (on Cloudflare), for beta releases and their downloads. It sends your code as an `Authorization: Bearer` header, so the worker can check it before reading the private beta releases; the download itself then comes from GitHub without the code. Turn Beta Updates off and the worker is never asked. If you support through a Ko-fi membership you can turn on Renew automatically (Settings › Supporter; it is off until you do, and removing your code turns it off). Then, at most once a day, in the last week of your code or after it ends, Folio asks the worker for the code your newest monthly payment earned, so you do not have to open the email; it sends the code Folio already holds and nothing else. To make that possible, the worker keeps a one-way keyed hash of the email address Ko-fi sends with each membership payment, next to the code it handed out. It is not your address and cannot be turned back into one without a secret that only the worker has; the address itself is used to send the email and is not kept. One-off tips and shop orders keep no such hash. Redeeming your first code also adds Folio's supporter Market source, `mccal-codes.github.io/folio-keyd`, by itself; it is read like any source you add, and removing the code removes it.

Opening Settings › Roadmap fetches Folio's roadmap file from GitHub (raw.githubusercontent.com) at most every six hours, and opening the Supporters list fetches its file the same way; each is a plain request for a public file and sends nothing about you beyond what any web request does. Opening Settings › Software Update › Beta Updates without a supporter code shows what the newest beta adds: it reads GitHub's list of release tags (api.github.com) and that beta's public release notes (raw.githubusercontent.com), each time you open the page, and sends no code, because there is none. There is no automatic diagnostic upload. Folio keeps a few local problem reports (crashes, freezes, being closed by Android, or the phone restarting while Folio was on screen) with your phone model, screen settings and the last few Folio events, such as "Home shown" or "Control Center open"; no notification content, messages or app lists. Report a Bug › Copy Diagnostics and Advanced › Share Diagnostics also include Folio's own recent log lines; you see and choose where they go. Settings › Help › Report a Bug opens GitHub's bug form in your browser with the Folio version, phone model and Android version in the link; nothing is sent unless you submit the form, and GitHub's privacy policy applies to what you post there. Screenshots and logs you manually attach to issues may contain personal information, widget content, account names, or work data. Review them first.

Uninstalling or clearing storage removes Folio's local settings, photos, and widget bindings. Exported files remain where you saved them. Android and device vendors may provide their own diagnostics independently of Folio.

## Banking apps and the gestures service

If you turn on Smart clock ink (a second accessibility service, off until you do), Folio takes a picture of your Home screen while it is in front, measures the part beside the Big Clock, and, when Text color is Automatic, the parts behind Home's text, to choose light or dark text, and throws the picture away at once. Only a few brightness numbers stay in memory. Nothing is saved or sent, and it only happens while Folio's Home is in front. Anything drawn on top of Home at that moment, such as a floating window, can be in the picture.

Some banking apps refuse to run while any accessibility service is enabled, Folio's included. That is their own
check against screen-reading malware, and nothing Folio can change from its side: Android doesn't let an app say
"I only use this for gestures."

Folio's gestures service is optional. Without it you lose the pull-down Notification Center and Control Center, the
dock and island over other apps, and Big Buttons; everything else (Home, layouts, folders, the App Library,
Spotlight, themes, the island on Home) works exactly the same. Turn it off in Android's Settings › Accessibility
› Installed apps whenever a banking app objects.
