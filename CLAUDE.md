# CLAUDE.md — MedicRx

Working notes for Claude. Read this first; it keeps decisions from earlier sessions. README.md describes features for users,
docs/ARCHITECTURE.md the code, CHANGELOG.md every release.

## The project

**MedicRx** (name by the user, 2026-12-28; repo `stephenjoy98/medic-rx`, renamed by the user from `medication` on 2026-12-28; the old
address forwards, so 0.1.1 and older still find updates: never make a new repo called `medication`): an Android app that tracks medicine packages at
home: scan, count, expiry and refill reminders. Same owner and **same rules as heat-map, mycopi, recipes, toolkit, waypoint and
pulse** (read heat-map's CLAUDE.md and app-common's): mockup first, before/after pictures, SemVer, beta/stable CI, wide dialogs,
Material Round icons from app-common, M3 Expressive springs, haptics, the settings tree, dock and About page.

- Owner **@stephenjoy98** (Canada). Public repo, default branch `main`. GPL-3.0-or-later. Commit trailers from the session's system
  reminder; no model names in commits or code.
- Package `io.github.stephenjoy98.medicrx`, single `app` module, APK `medicrx-X.Y.Z.apk`. Toolchain as the other apps, plus KSP
  2.2.21-2.0.5, Room 2.8.4, CameraX 1.5.3, ML Kit bundled models.
- Version only in `gradle.properties` → `appVersion` (currently **0.11.0**), with a CHANGELOG entry.
- Signing: `app/signing/dev.keystore` (pkcs12, alias `dev`, password `medicrxdev`), debug and release. SHA-1
  `26:D9:78:36:7C:75:E9:C9:4B:F2:AA:84:60:A1:4E:C8:3C:B1:08:C0`, SHA-256
  `BF:F9:0F:94:73:6C:67:CE:EA:B1:A1:B4:E7:06:E4:A9:CB:F6:0F:02:CD:D8:99:6F:8C:56:90:01:23:F3:8B:A0`.
- Not in app-common's apps list: work in progress, as with Cookbook Recipes. Ask before adding it.

## Working with the other chats (user, 2026-12-29)

The chat named "app-common" is the leader: it looks after app-common, all versions and the messages between chats. How it works is in
app-common's `docs/ROLLOUT.md`; every app's version is in `python3 -I app-common/tools/app_versions.py`. This chat looks after MedicRx only.

- Message only the leader. If another chat writes here, tell the leader.
- Never push to app-common, or open or merge pull requests there, though older notes say to. Something shared that's missing or wrong: send the leader what and why,
  the file, and the code if it was tried here. No copy of it in this app meanwhile. Unfinished work there is handed over.
- When the leader says a shared change is ready, that is the user's request. Without asking: move the submodule to the commit it names, make the
  changes it lists, version, CHANGELOG, README, About, this file, all tests, pull request. When every check passes and the pictures have
  been looked at: merge and release as a beta.
- Ask the user first for a stable release, a new design (mockup), anything that deletes data or changes who can see it, and anything more
  the leader asks for.
- After each release, and when starting or finishing something big, tell the leader: version, beta tag, app-common commit, what changed, what
  was left out and why, problems in shared code.

## The user's rules for this app (brief, 2026-12)

- **Never look up pharmacy Rx barcodes or send them anywhere. Ask for the DIN instead.** `Code.Private` holds no number on purpose.
- **Always show a confirm screen before saving. Never guess an expiry.** An expiry date is required to save (as in the mockup).
- **No dosing advice.** **Keep API keys out of the app and the repo**; barcode services sit behind `ProductLookup`.
- Expired, within 60 days (default) and low stock are flagged; the list goes by expiry unless another order is picked (0.4.5); the same UPC can have several packages.
- Test case: UPC 062600388926 = Maximum Strength Pepcid AC, 80 tablets, famotidine 20 mg, DIN 02273357 (Health Canada, checked).
  UPCitemdb doesn't know that UPC (asked by CI, 2026-12-28), so its name comes from the DIN and its size from the camera reading the box
  (since 0.1.2), or typed in.

## Design

- `docs/design/medication-1.0-mockup.png` (`mock.py`, `mock.js`): **approved** by the user (2026-12-28).
- **Icon**: the user's picture `docs/design/logo-source.png`, a *temporary* icon "until a better one is finalized", with their
  changes: a score line on both round pills, and the round pills slightly bigger. `tools/make_launcher_icon.py` redraws it as
  vectors and makes `icon-options.png` with two suggestions. **The user picked B, the framed capsule** (2026-12-28); it's the launcher icon.
- `docs/design/shared-list-mockup.png` (`mock_shared.py`): sign-in, backup and the shared list, **approved** (2026-12-28).

- `docs/design/suggest-and-codes-mockup.png` (`mock_suggest.py`), **approved** (2026-12-28). The user's asks that day:
  suggest that a product's name or picture changed or that there's a new version (their BD Nano Pro 4 mm pen needles are sold
  under another name now, Embecta by what they wrote); ingredients as a list (one, several, none for supplies); when a barcode isn't
  in the shared list yet, offer to scan every other code on the box. `Codes` reads GS1 Digital Link QR codes already; the camera
  doesn't look for QR until that page is built (a website's QR would now show as a pharmacy label). Links are never opened.

- `docs/design/expiry-picker-mockup.png` (`mock_expiry.py`): the user asked for "the year first, then the month and at last the date" and a button for
  no day (2026-12-28), then "let the user scroll sideways … to change the month when days are being displayed". Built in 0.1.2.
  "When the user clicks no day on the box, select the last date of the month": the button selects it, OK takes it. The package size comes
  from the box ("80 TABLETS", `LabelText`), never from the DIN: Health Canada lists every size a DIN is sold in, or none. Pictures: Health Canada has none (no field in its API, none in its PDFs; checked 2026-12-28).

- `docs/design/swipe-scan-discard-mockup.png` (`mock_swipe.py`), **approved** (2026-12-28), built in 0.2.0: the scanner lists what it looks for, asks
  whether "(L)", LOT or BATCH is the lot, then for the count; boxes that need a look are yellow; swipe a card either way to use some; discard expired medicine.
- `docs/design/product-picture-mockup.png` (`mock_pictures.py`), **approved** (2026-12-28), built in 0.2.0: photo, Google Images (press and hold, as
  Mycopi's `FindOnlineScreen`), the phone's photos, or one of 12 drawn kinds in 15 colours or one
  you mix.

- `docs/design/filled-fields-mockup.png` (`mock_fields.py`): text boxes with a background. **The user picked A, outline and background**
  (2026-12-28), as app-common's default (`AppTextField`), and Waypoint's pill for searches (`SearchField`). Built in 0.1.1. The later
  `filled-fields-label-mockup.png` (labels halfway, no outline) wasn't picked.

## Plan

- **0.1.0**: the approved mockup, on the phone only, with ingredients as a list. "Merge and release as beta once done" (user, 2026-12-28).
- **0.2.0**: the two mockups of 2026-12-28 (swipe, scan list, lot question, yellow boxes, discard, pictures), plus "custom color picker
  with live update to the icons" (user, same day): it sits on the icon page itself, so the preview and all 12 icons follow the finger.
  The icons are saved as ordinary JPEGs; no database change. Merged for a beta the same day (user: "Yes").
- **0.2.1**: app-common of 2026-12-28 (haptics by Google's guides, snow that piles and slides, `UpdateNotes`), haptics where they were missing.
  `snowRoom` isn't needed: the list's first card has the heading above it.
- **Later: a "My stats" page** (user, 2026-12-28, with a video of another diabetes-supplies app): Overview (how long it's been tracked, tiles
  with counts used and scanned), Timeline (a column per product, a block per package from first to last use, Week / Month / 3 months / Year,
  gaps hatched), how long packages last (average, over time) and a list by lot. Layout idea only; needs a mockup. Its body map and
  community figures need data MedicRx doesn't keep. **Discarding or deleting a package now deletes its history**, which such a page
  would want: decide with the user.
- **0.3.0 Google sign-in and backup with Firebase and Firestore** (user, 2026-12-28): app-common's `AccountPage` and `BackupPage`,
  with "Delete the backup…" as in Pulse. The user made the Firebase project and the secret (2026-12-28). The app must build without it. What the backup
  has is read from the backup itself, not remembered on the phone. "Delete everything" leaves the backup alone; deleting one package doesn't.
  `firestore.rules` has to be published by the user, and real Google sign-in can only be tried on their phone.
- **0.3.1** (user's Sleep-Eze box, 2026-12-28): `Layout` puts stamped values with their words by where they're printed, never by the order
  ML Kit reads them in. The user's photos aren't in the repo; `tools/smoke/stamped.png` and `count.png` copy their layout. Dotted
  stamps: ML Kit doesn't see them at all, so `Stamp` redraws them first. Try changes to it on `stamped.png` and `askew.png`: joining the
  dots of a whole picture isn't enough, as two rows that nearly touch get mixed up. Thirds in the
  crop square (user: "Add a grid pattern in the image picker to better align it").
- **0.4.0 shared product list** (user, 2026-12-28: when one user scans a barcode and corrects the data, store it so others get it
  "directly from the file itself rather than searching" the internet, "like a caching server"). Asked first, then the internet.
  Product facts only (name, ingredient, strength, size, unit, DIN), never expiry, counts, lots, notes, or who added it: a list of who
  has which medicine must not exist. The check page always stays. Built 2026-12-28 with suggestions and the
  other codes (`suggest-and-codes-mockup.png`). The user published the new `firestore.rules` (2026-12-29).
- **The picture menu, Google Images page and colour mixer** are app-common's since 0.7.0 (user, 2026-12-31: "Keep the drawn icons for yourself but share the rest").
- **0.4.1 centring a picture** (user, 2026-12-29: "Have a line in the center too … snap towards the center … change the line color to Green if the
  image is properly centered … similar to how Instagram", then "Use a dotted or dashed line for the center lines" and "Add a haptic feedback when the image is centered": `SELECT` one way, `DROP` both). Mockup
  `docs/design/center-lines-mockup.png` (`mock_center.py`). It's the picture's own middle that's centred, not the package in it.
  The picker is app-common's `crop/` since 0.4.7 (`PictureCropSheet`, `CropShape`, `Centring`): square, circle or any rectangle (user: "keep it separate as we will need to
  include different crop styles too", mockup `crop-shapes-mockup.png`, "The mockups look greate", 2026-12-29).
- **0.4.3** (user, 2026-12-29). Mockups `lot-edit-mockup.png`, `date-format-mockup.png`, `date-setting-mockup.png`, approved.
  - "The lot read was wrong, let me edit the lot by clicking on the card": their `497090` was read as `4970SO`. Nothing is swapped by
    itself, as lots can have letters.
  - "Show YYYY-MM-DD by default", with Oracle's formats J to Q as choices: app-common's `localization/DateFormat`. Always write a date people see with
    `showDate` / `Dates.show`. "Printed as" stays as on the box.
  - Under **Localization**, not Look and feel, so that languages and units can go there later. No empty rows for those meanwhile.
  - Stored as `date_format` = the pattern itself, with `date_format_at` = when it was chosen (none = never chosen), for the sharing below.
- **0.4.4 the same settings in all the apps**, on this phone only (user, 2026-12-29: "changing a date format in one of our apps changes all the date
  formats in other apps as well"). The leader passed on: "Let MedicRx work on it, draw the mockup with phone only sharing, and once approved and
  tested, move it to app-common". Mockup `shared-settings-mockup.png` (`mock_shared_settings.py`), **approved** with one switch for all of
  Localization ("just a single toggle for sharing common for all the settings"). In app-common since 0.4.10; `tools/twin` is the second app of the suite
  `together`; docs/ARCHITECTURE.md, "Localization and shared settings".
- **0.4.5: swipe buttons and thinner lines** (user, 2026-12-29, with a screenshot of another app and two videos of theirs). Mockup `swipe-pills-mockup.png`
  (`mock_pills.py`), **approved** together with "Use A" below: a round button beside a card that gets narrower, no white corners when a swipe starts, some resistance, and closing a
  card never opens its other side; closing the keyboard with Back also leaves the search box; crop lines without an edge, thinner through the middle.
  `swipe-hint-mockup.png` (`mock_swipe_hint.py`): "Use A" (user, same day): a card opens and shuts by itself once, with a tip until the first swipe.
- **0.4.5: sorting the list** (user, 2026-12-29: "alphabetical A to z or like most recently added all of them in ascending and descending order"). Mockup
  `sort-mockup.png` (`mock_sort.py`), **approved** as redrawn (2026-12-29): expiry date, name or date added (`created_at`), each both ways. "clicking on the order will change it from
  ascending to descending" (user, same day): no buttons for the two ways; a tap on the selected order reverses it.
  Since 0.4.8 the arrow points down for an order's usual way, up when reversed (user, 2026-12-29: "the arrow faces the down way for the default order").
- **0.4.6** (user, 2026-12-29): app-common eb9a4e0, where a page that's leaving takes no touches (their video: "Something wrong with touch targets?"); the smoke
  test `taps_after_back` fails without it. It needs the winter snow off, or `uiautomator` never finds the page still. Rows of one page go in **one** `SettingsGroup`:
  two without a title have no gap. The shared basics (`MaterialIcon`, `PageScaffold`…) come from app-common; `ui/Common.kt` only has `MedImage`.
- **0.4.7: swiping back** (user, 2026-12-29: "The predictive back gesture is failing too"). The page stays solid and shrinks with the finger, the page behind is darker, as in
  Android's own settings; mockup approved the same day (not in the repo: it's made from their own video). It's app-common's `PredictiveBackPages`, written here. Since 0.4.9 a page held by the gesture takes no taps: Android tells the app a moment after the finger is up. The picker comes from there too (`common.crop`).
- **Approved on their phone** (2026-12-29): "Picture picker works as intended", Localization with its sharing, and swiping back: "swipe back and Localization both work as
  intended, move localization just above Updates" (0.4.9, for every app). All three may move to app-common.
- **0.4.10** (2026-12-30): app-common 4ec5a95 (its #48, approved by the user on 2026-12-29 in the leader's chat): stronger vibrations, `AppSheet` for every
  sheet, `DownloadHaptics`, and its `localization/` and `sharing/` in place of ours. The suite `together` is still the only test with two apps, and updates from the last release too.
- **0.5.0 one username for all the apps** (user, 2026-12-28: "Allow users to contibute data anonymously or with attribution … once a username is
  created, it can be used across all our other apps"). Mockup `docs/design/username-mockup.png` (`mock_username.py`), **approved** (2026-12-29:
  "Approved, build the username pages in MedicRx 0.5.0"). The service is live (app-common's `server/`, a Cloudflare Worker with the Firebase sign-in token; people are
  known by a scrambled Google account id). The pages and the client are app-common's `names/`, in its
  main since 1b2c8fa (its #50, merged and the service updated on 2026-12-30, with the user's yes in the leader's chat). Who may see the names: only people who are signed in, 300 products a day (user,
  2026-12-30, in the leader's chat: "Use 1 as we can later credit the users for contributions, sort of like top contributors"; such a list isn't to be built yet). Suggestions stay
  anonymous. Tests use a made-up service, never the live one. 0.4.0 shares anonymously only.
- **0.5.1** (user, 2026-12-30): "Dont show the username in someone also scanned this product, or someone cross checked": only the count, and the app
  doesn't ask for names. "still facing issues with OCR", with three pictures: a dotted 9 read as S (`4970SO` again), "350 mL" on a bottle, and a date
  and lot printed away from LOT and EXP. `tools/smoke/wide.png`, `bottle.png` and `away.png` copy their layouts, the bottle with other numbers.
  Then three of a Tylenol box: "120 eZ TABS", "120 FaciliT" under "comprimés", and a lot pressed in without ink that lost its last letter
  (`tabs.png`, `comprimes.png`, `pressed.png`; `Stamp.raised`).
  Then a Sleep-Eze box: "2027-0C" with a zero-like O (`october.png`), and a pink 20 on purple that vanishes without its colour (`pink.png`; read by its red).
  "There could also be multiple Data Matrix barcode, so don't dismiss after one": `ScanSession.onBarcodes`; `own.png`, `matrices.png`.
- **0.6.0** (user, 2026-12-30): "have them be scanned in DIN, LOT and Expiry, Quantity order", "a green box displayed as it was being recognized, yellow
  if some issue such as out of focus and then turns to red if not able to determine". Mockup `guided-scan-mockup.png` (`mock_guided.py`), **approved** the same day.
- **ML Kit stays the only text reader** (user, 2026-12-30: "Nope, skip PaddleOCR"), after a comparison with Tesseract (worst on stamps) and PaddleOCR
  (better on some boxes, worse on others, 20-30 MB). Don't propose it again.
- **0.7.0: our own small reader for stamps** (user, 2026-12-30: "can we train the ML based on user submissions? Similar to CAPTCHA?", then
  "Yes" to a first version trained on generated stamps only). It goes in the app only if it beats today's reading, which it did (the user chose the
  version that knows the letter Q, 2026-12-31, in the leader's chat). The Training chat makes the model; `assets/stamps.bin` is its `tools/stamps/stamps.bin` (abdfa8d). A wrong year is the worst mistake: if the two
  readers disagree on a date, neither counts. `scan/StampRows` follows its `read.py`: change both or neither, and measure with `tools/bench` (runs when it or the model changes). Collecting
  crops from people is a later step that needs its own mockup and the user's yes: opt-in, off by default, never pharmacy labels or names.
- **0.7.1: medical devices** (user, 2026-12-31, photos of a Dexcom G7 box, an Omnipod DASH box and one pod: "Can you track these too?", then "Yes, add Vials
  too"). GS1 (11) is when it was made, (30) how many, used only without a DIN. ML Kit can't see the hourglass and factory symbols, so
  `Layout.later` only ever asks about the later of two dates. `Readers.inverse` finds light codes on a dark box. A code's packing digit differs between a box and one
  out of it (`Codes.sameItem`): then the name is known, not the count. `tools/smoke/device.png` and `symbols.png` have made-up numbers.
- **0.7.2** (user, 2027-01-01, screenshot of an insulin box: "5 pen, 3ml each"): `LabelText.packs`; what each holds (`Label.each`) goes in the notes, as
  the database has no field for it. `tools/smoke/pens.png`. "Add backgrounds to these buttons" (user, same day, the calendar and clock of "How many did you use?"): `FilledTonalButton` and `Button`.
- **0.8.0** (user, 2027-01-01 and 02): "Group multiple entries of the same product together. Add scan to use option", then "allow the user to scan all the barcodes just in case, If two of the
  same products have different expiry dates", and "move the add use button to the bottom". Mockups `groups-and-scan-to-use-mockup.png` (`mock_groups.py`) and `several-boxes-mockup.png`
  (`mock_several.py`), **approved** (2027-01-02). Mine: expired packages keep a card of their own, as they're to be discarded and mustn't count as stock. Add / Use had a tick instead
  of the mockup's + and − until 0.9.0 (app-common db0472a, `icons`).
- **0.9.0 My stats** (user, 2026-12-28 and 2027-01-02): mockup `stats-mockup.png` (`mock_stats.py`), **approved** (2027-01-02), including that a discarded package's history stays
  when the switch is on (`MedPackage.gone`). Mine: the same switch when deleting one that was used, as an empty box isn't expired; a tile in Your data that deletes that history. Left out on
  purpose: body map, insulin units, community figures, "ended early" (MedicRx doesn't know how long one should last).
- **0.10.0 History and a question when it's too soon** (user, 2027-01-02: "a separate page for history … a guard of at least 6 hours with an option to override it or cancel the dosage"): mockup
  `history-mockup.png` (`mock_history.py`), **approved** the same day. Health Canada's database has no dosing at all; openFDA has US labels as text, which differ from Canadian boxes (Tylenol: every 6 hours there,
  4 to 6 here) and which it says not to rely on for care. So the time between two comes from the person's own box, confirmed by them: never fill it in from a database, and never suggest an amount. Mine, approved with it: the most
  in 24 hours, and the same-ingredient question. Not as drawn: the scanner doesn't put green boxes round the directions.
- **0.11.0 the backup in the person's own Google Drive** (user, 2027-01-02, in the leader's chat: "Yes, merge it and have the three chats build it"): app-common's `drive/` and its
  `docs/design/google-drive-backup.png`, after Waypoint 1.24.0. **A draft: the user decides when it's merged**, after switching on the Drive API and the scope in the Firebase project. Only the private
  backup moves; the shared list, usernames and `firestore.rules` stay. Medicines are health information: never a name, barcode or note in a Drive file name, property or log. Mine: a tile says that
  products you checked stay in the shared list, as `DrivePart.shared` says "Shared with friends" and wants a size; a folder that Google emptied is filled from the old backup first.
  "Can you make this switch automatic without user input?" (user, same day, in Waypoint's chat): app-common b14ff1d. Signing in on Suggest a change is only for sharing, so it doesn't ask for Drive.

## Gotchas

- Never hand a button a reference to a local function (`tapped(onClick = ::save)`): Compose takes the references as equal and keeps
  the first, with the values it captured then. Save did nothing because of it (0.1.0, found by CI). Write `tapped { save() }`.

## Working here

- Android SDK in `/opt/android-sdk` (cmdline-tools, platform 36, build-tools 35 and 36); `local.properties` has `sdk.dir`.
- No emulator locally: CI's suites (scan, boxes, several, stamps, medicines, stats, history, app, backup, drive, shared, together, names, camera) put pictures on `ci-screenshots`; look at them before saying it works.
  `camera` has the only emulator with a camera. Boxes to "scan" are in `tools/smoke` (made by `make_boxes.py`); `seed.py` fills the database: keep it in step with the schema.
- Chat updates start with a bar of 20 blocks in backticks (not 16, as older notes in other apps say), with times in the user's own
  time zone (user, 2026-12-28): app-common's CLAUDE.md, `TZ=America/Vancouver python3 -I app-common/tools/ci_progress.py`.
- Before adding a control, read app-common's `docs/HAPTICS.md` (2026-12-28) for which buzz fits it.
