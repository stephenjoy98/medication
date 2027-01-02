# How MedicRx fits together

One Android module (`app`), package `io.github.stephenjoy98.medicrx`, in Kotlin with Jetpack Compose and Material 3. No
dependency injection and no navigation library: a small page stack, and singletons (`object`s) that hold state as `StateFlow`s.

```
app/src/main/java/io/github/stephenjoy98/medicrx/
├── MedicRxApp.kt   Application: starts the settings, the store and the background jobs
├── scan/           Codes (barcodes, GS1, what's private), LabelText (print → date, lot, DIN), Layout (which
│                   value belongs to which word, by where it's printed), ScanSession (one scan)
├── lookup/         ProductLookup (barcode services, swappable), UpcItemDb, HealthCanada, Titles, Facts (what the shared list may know)
├── store/          MedPackage and Use (Room entities), Meds (database, pictures), Pictures (resizing, loading),
│                   Kind (the drawn icons), PackageJson (a package as text, for the backup),
│                   Group (packages of one product), Stats (what My stats shows, worked out from the uses),
│                   Spacing (what's too soon)
├── cloud/          FirebaseGate (is it set up?), Account (Google sign-in), Backup (backing up, restoring, moving), BackupStore (a place for it, and
│                   what goes where), DriveStore and FirestoreStore (the two places), DriveAccess (Google's permission), SyncWorker (by itself),
│                   SharedList (the products everyone shares), ShareWorker (sends to it), Names (the username)
├── remind/         Reminders (what's due, notifications), ReminderWorker, LaterReceiver
├── data/           Prefs (settings)
├── update/         Self-update from GitHub releases
└── ui/             Screens; Draft (a package being checked); Theme feeds the settings to app-common's AppTheme

app/src/debug/      DebugScan: reads pictures in place of the camera, for the smoke test (release has an empty one);
                    TestFirebase: a Firebase of the test's own
app-common/         Git submodule, Gradle module :common: theme, tiles, About parts, dock, haptics, every ic_* icon
```

## Pages

`ui/MainActivity.kt` keeps a stack of `Page`s, saved as text keys. `open(page)` pushes, back pops (predictive back). To add one:
add it to `Page`, give it a key in `PLAIN`, and draw it in the `when`. Notifications open pages by the same keys
(`openIntent(context, "package:<id>")`).

## Scanning

1. `ScanScreen` sends camera frames to ML Kit, one at a time, on the phone. Step 1 looks for barcodes, step 2 for words.
2. `Codes.read` decides what a barcode is. **Only a `Code.Product` can be looked up.** Code 128 and Data Matrix are what
   pharmacies print too, so those count only when they follow GS1 to their last character and hold a valid GTIN. Everything else,
   and numbers GS1 leaves to shops, becomes `Code.Private`, which doesn't carry the number at all.
3. When a word such as LOT or EXP has nothing beside it, there may be a stamp of separate dots, which ML Kit doesn't see. `Stamp`
   (pure Kotlin) cuts out what's beside the words, sets it straight, joins the dots and draws its rows apart; ML Kit reads that
   picture, and what it finds goes back to its place on the box. `Readers` in `ui/ScanScreen.kt` runs these steps off the main thread.
   `Layout.text` puts values stamped away from their words back with them, then `LabelText.read` finds the date. It must follow a word such as EXP, and be readable in one way only. Two frames in a row must
   agree before `ScanSession` takes it.
   `Stamp` closes only the gaps between dots, so the loops of a 4 or 9 stay open, and draws the letters with more than one `Pen` (one way for each picture, in turn, as reading takes time): ML Kit takes a 9
   for an S now and then, but seldom in every drawing. `Stamp.raised` brings out letters pressed in without ink. Until the count is known, every other
   picture is also read by its red alone: pink on purple has no contrast without its colour. `LotVote` asks about a lot once enough readings agree. A date printed away
   from its EXP (`Layout.away`) is only a question, `ScanState.expiryAsk`. A date with only a month means its last day, as does day 00 in GS1.
   Medical devices have a factory and an hourglass instead of words, which the reader doesn't see: `Layout.later` makes the later of two dates a question too.
   Every other picture is also searched for light codes on a dark box (`Readers.inverse`).
   What may be a lot goes to `ScanState.lotAsk` and becomes the lot only through `onLot(true)`; left unanswered, the form shows it in
   yellow. `ScanState.at` is the step the scan is at (`Look.step`: DIN, lot and date, quantity); a question about
   the lot or date waits for its step.
   `Layout.seen` says where the words for each thing are, and `Sight.problem` what's in the way of reading them (dark, small, glare, blurred).
   `ScanSession.onView` gets both for each picture and gives up on something (`ScanState.failed`) once it has been in view for `PATIENCE`. `Boxes` in
   `ui/ScanScreen.kt` draws them over the camera, which works because the preview and the pictures have the same shape.
4. `ScanSession` first looks among the packages already here, then asks `SharedList`, and `Lookups.products` and `HealthCanada` only for what that doesn't have. A list that can't be
   reached is passed over without a word.
   While the words are read, every barcode in view is too (`ScanSession.onBarcodes`): one for the same product gives the date and lot. A maker's
   own Data Matrix doesn't end the search for the product's barcode.
   For a product the list doesn't have, `ScanStep.CODES` reads every other code on the box. Only a code with the same number, or a carton's
   number for it (`Codes.sameItem`), may give the date and lot; any other number is used only if the person says so.
5. `ScanSession.draft()` makes a `Draft` that says where each value is from; `FormScreen` shows it. `Draft.needs` are the boxes shown in yellow, and
   `Draft.canSave` is false without an expiry date. Only Save calls `Meds.save`.

### Several boxes, and scanning to use

`ScanState.boxes` is how many there are to add. The first is read as any package; `ScanSession.nextBox` then moves its date and lot to `read` and only looks for
those of the next. In between, `aside` keeps the box that's done from being read as the next one: it ends when nothing of a lot or date was in view for a
moment, when another date is, or after twice `PATIENCE`. A box with the same lot and date as an earlier one is asked about (`again`). A lot that was confirmed once isn't
asked about again. `Draft.boxes` has each box's own values, and `Draft.toPackages` makes a package of each.

With `ScanState.using` the scanner looks for what was used: nothing is looked up, and `inList` finds the barcode among the groups below. `UseCard` is the same card as on
the list and a package's page. `Meds.addCode` ties a barcode to a package that was typed in.

### Stamps

Lots and dates stamped with ink dots or pressed in are read a second time, by a small network of our own. `StampRows` finds the rows beside "LOT" and "EXP"
from the text reader's words, `StampNet` reads them (`assets/stamps.bin`, which holds its letters too; plain Kotlin, on a thread of its own, one picture at
a time), and `ScanSession.onStamp` decides. It's surer about stamps than the text reader, so its lot goes first, and is still asked. A date counts only when
it's found twice in a row and neither reader saw another one; otherwise it's left to pick. `StampNetTest` checks it against the Python that trained it.
A lot where a 0 could be a Q isn't sure
(`Line.doubt`). `tools/bench` reads 330 made-up boxes with the whole app on emulators. How long a stamp takes on a phone: `adb logcat -s Readers` while scanning a box,
which logs "Stamp read in … ms" and never what was read.

## Pictures

`PictureSheet` offers the four ways. The sheet, the camera, the photo picker, the Google Images page and the colour mixer are app-common's (`pictures/`,
`ui/ColourMixer`); `ui/PictureSheets.kt` gives them this app's words, and `Fitted` saves the square that comes out. An icon is a `Kind` drawn in a colour (`IconScreen`). All of them end as a JPEG in `cache/drafts/`, `Draft.picture`, so the database doesn't know
the difference.

## Swiping

`SwipeCard` holds a card open at 104 dp on either side: it gets narrower and one button stands beside it. The swipe never acts by itself. Screen readers get the
button as an action of the card. `Pull` (`PullTest`) is how far the card follows the finger: a bit less than the finger, much less once the button is in view, and
one drag only ever opens one side. The snow of the first card lies over it and fades while it moves, as snow on a card that changes its width starts anew. Once
(`swipe_shown`), and only with Android's animations on, a card opens and shuts by itself; the tip above the list stays until the first swipe (`swipe_tried`).

## One card per product

`store/Group` (`GroupTest`) puts packages together that have a barcode number in common, or DIN and size, and the same unit. Expired ones are a group of their
own. Nothing of it is stored. Low stock is about a group: `Reminders.due` tells it for the package that expires first and marks the others as told.

## The list's order

`store/Order` (`OrderTest`) sorts the packages by expiry, name or `created_at`, each both ways, and is kept as text in the setting `order`. Among equals the soonest
expiry comes first in every order. app-common's `SearchField` leaves the box when the keyboard goes.

## Swapping the barcode service

Implement `ProductLookup` and set it in `Lookups.products`. **No API key may be in the app or this repo**: an APK can be unpacked.
A service with a key needs a small server of ours in between that holds it.

| | UPCitemdb (used) | Go-UPC |
| --- | --- | --- |
| Key | None on its free plan | Required, so it needs our own server |
| Free use | About 100 lookups a day for each network address | Check its current plans |
| Tried with Pepcid AC (062600388926) | Not confirmed: the daily limit was already used up where it was tried | Not tried: no key |

## Storage

- `databases/medicrx.db` (Room): `packages`, one row per package at home, and `uses`, every change to a count. Expiry dates are
  ISO text (`2028-09-30`). A package with `gone` above 0 was discarded with its history kept: `MedDao.all` and `list` leave it out, so only My stats
  (`everything`) and the backup (`listAll`) ever see it. Each version's shape is in `app/schemas`. Raise the version with a migration, never a destructive one.
- `files/pictures/`: one JPEG per package that has a picture. `cache/drafts/`: pictures not saved yet, emptied at start.
- Preferences `medicrx`: settings.

## My stats

`Stats` turns the packages and uses into what `StatsScreen` shows, with no state of its own. Pods, sensors, vials and pens (`Stats.LASTING`) are used
one at a time, so each lasts from its use until the next of the same product (`Group.products`); everything else is only counted. One that lasted
far longer than the median is `unsure`: one in between probably wasn't noted, so it's left out of the averages and the rest of its time is hatched. Several at once
have no length either. Corrections of a count aren't uses.

## History, and when it's too soon

`HistoryScreen` lists every `Use`. `Spacing.check` compares one with the time between two (`MedPackage.apart`, in hours) and the most in 24 hours (`most`),
which are only ever what the person confirmed from the box (`LabelText.apart` reads "every 4 to 6 hours", `ApartCard` asks) or typed in (`ApartDialog`). They belong to the product: `Meds.save`
and `Meds.setApart` write them to all its boxes. Not set means no question; the app has no dosing data of its own and must not get any by guessing. `UseCard` is the
one place that notes a use, so it asks there (`TooSoonDialog`), for the list, a package's page and the scanner alike. A medicine with the same ingredient counts for as long as
either one's own rule reaches. The marks in History are worked out from the times each time, not stored, so correcting a time corrects them.

## Backup

Optional: only in a build with `app/google-services.json`, and only once signed in. Since 0.11.0 it's in the person's own Google Drive; app-common's `DriveBackup` knows where
somebody's is (`find()`): `DRIVE`, `OLD` (Firestore, from before, and it goes on there until they move it), or `NOWHERE` (new, and Drive isn't allowed yet: nothing is backed up). What goes
where is decided by `BackupSync`, which only knows `BackupStore`s, so `DriveStoreTest` tries it all in memory.

**Drive** (`DriveStore`), the app's hidden folder, scope `drive.appdata` only:

- `package-<id>.json`: the package with its history (`PackageJson`), with the properties `u` when it last changed, `p` its picture, `g` "1" for a discarded one.
- `picture-<name>`, with the property `r`, its package. Drive's own MD5 is compared instead of reading pictures back.
- `moved` is app-common's. That and any name it doesn't know are left alone. Two files of one name can happen: the newest counts, the others go when it's next written.
- **Names and properties never say anything about a medicine**: they're random ids and times. Nothing of it is logged either.

**The move** (`Backup.move`) starts from the Backup page, after a yes to Google's question right after signing in (`AskDrive`; not when signing in only to share), or by itself after a
backup to Firestore when Google lets the app in already (`mayMoveQuietly`): everything in Firestore that Drive doesn't have as new, then what's newer on the phone, then all of it read back and compared. Only then does `DriveBackup` switch
over. Firestore isn't touched; "Delete the old backup…" (`deleteOld`) empties `packages` and `files`, never the shared list. It can be cut off and started again: without the `moved` marker, what's in Drive is only left over, and what was deleted from Firestore since goes there too. Without Wi-Fi it stops if
pictures have to wait for that. If Google has deleted the folder (access taken away) and the old backup is still there, the next backup puts that back first, as the phone may have less.

**Firestore** (`FirestoreStore`), all under `users/{uid}`, which `firestore.rules` opens to that person alone:

- `packages/{id}`: `j` the package with its history (`PackageJson`), `u` when it last changed, `p` the picture the backup has, `b` its size, `g` true for one that's discarded and only
  kept for My stats. Versions before 0.9.0 don't know `gone` and would restore those as packages.
- `files/{picture}__{n}`: pictures in parts of up to 900 KB, since a document can be 1 MiB at most and Cloud Storage isn't free.

`Backup.backUp` reads what there is and sends what's newer here; a picture goes before its package, and an old one is removed last.
Packages deleted here are remembered (`Prefs.pendingDeletes`) and deleted there next time. It's a backup, not a sync: what's
newer in the cloud only comes here by restoring, and `Meds.deleteAll` doesn't touch the cloud. `SyncWorker` runs at the chosen frequency, 20 s
after a change, and when the app opens, and doesn't try again when Drive is full or not allowed (`DriveProblem`). Reading is always from the server, as Firestore's cache may be empty without a connection.

## The shared list

`products/{gtin}` in the same Firestore has product facts only (`Facts`): `name`, `parts`, `size`, `din`, `pic`, `next` (the barcode of a newer
version), `n` people who checked it, and `s`, how many agreed on each changed fact. `ideas/` below it has what's suggested, and `by/` an empty
document for each person who counted, named after a SHA-256 of the account and the barcode.

- Anyone may read one product by its number; nobody may list them, or read `by/`. Adding needs an account.
- A fact changes only when a suggestion has two people or more, and more than the last one had. `firestore.rules` enforces all of this, not
  the app; `tools/rules_test.mjs` checks the rules on the local emulator.
- `ShareWorker` keeps what's to be sent in `files/share` until there's a connection. Signing out empties it.
- `SuggestScreens.kt` has the pages for suggestions and `ChangedCard`, which offers a change on a package's page. What was answered is remembered in
  `Prefs.settle`.

## Usernames

One name for all the apps, kept by app-common's `server/` (a Cloudflare Worker), as each app has a Firebase project of its own. The client
and the pages are app-common's `names/`; `cloud/Names` gives it the Firebase sign-in token.

- The shared list never has a name in it. A credit is a separate thing in the service: app, barcode, person.
- `ShareWorker` puts the name on last, and only when `SharedList.check` counted the person: a correction is a suggestion, and those are anonymous.
- Sharing anonymously takes the name off a product that had it. The service is asked what the name is on, so it never hears about
  a product shared anonymously.
- The app never asks whose names are on a product (`Usernames.on`) since 0.5.1: a scan shows only how many people checked it.
- Signing out forgets the name and the choice, so the next person starts anonymous.

## Reminders

`ReminderWorker` runs daily at the chosen time; opening the app catches up if the phone put it off. Low stock is also checked
right after a count changes. `Reminders.due` decides, and `quiet_*` on the package makes each reminder come once: a new date or a
refill resets them. With names hidden, the notifications are `VISIBILITY_SECRET` and only the summary, which has no names, shows
on the lock screen.

## Localization and shared settings

Both are app-common's (`localization/`, `sharing/`), written here first. Every date people see goes through `Dates.show`; `LocalizationTiles` is the
page. `tools/twin`, the second app of the smoke test, is built from app-common's `sharing` alone.

What's chosen under Localization is the same in all of the owner's apps on a phone, unless the one switch is off. Each app keeps its own
copy: `date_format` with `date_format_at`, when it was chosen; no time means never chosen, so a default never overwrites a choice.
`SharedSettings.pull` runs when the app comes to the front and before reminders are written. It finds the other apps by the action
`io.github.stephenjoy98.SHARED_SETTINGS` on their provider, reads their choices and keeps the newest one it knows. Switching it on again takes what the
others have, also when its own choice is newer. The provider is read-only and open to every app, as the signing keys are public: only harmless settings belong in it.
Reading starts an app that isn't running, so never pull from the `Application`: each app would start all the others.

To share another setting: one more `SharedSetting` for `Localization.init` in `Prefs.init`, chosen through `SharedSettings.choose`. The suite `together`
also updates from the last release, to see that the choices stay.

## Adding a feature

1. A mockup, approved, for anything people see.
2. The code, a line in `FEATURES` (`ui/AboutScreen.kt`), a version bump in `gradle.properties` with its CHANGELOG entry, README.
3. New settings go inside a section's page, never on the first one.
4. Taps in the suite of `tools/emulator-smoke.sh` they belong to.

## Tests

`./gradlew testDebugUnitTest` covers barcodes, print, the services' answers, marks and reminders. CI
(`.github/workflows/android.yml`, app-common's `docs/CI.md`) runs fourteen smoke test suites on emulators (scan, boxes, several, stamps, medicines, stats, history, app, backup, drive, shared, together, names, camera) and
puts their pictures on the `ci-screenshots` branch. The smoke test asks UPCitemdb about one ordinary
product, and `tools/fake_health_canada.py` in place of Health Canada, Google Images and GitHub's releases, whose first answer there is an error on purpose. It also stands in for the usernames service (`TestFirebase` sets the address), so no test writes to the real one. The suite `drive` has `tools/fake_drive.py` in place of Google Drive, which can be full, slow, broken or not allowed. The backup, drive, shared and names suites use
Firebase's local emulators with the real `firestore.rules`, never the real project, and the others leave the shared list out (`no_list`): sign-in with a real Google account can only be tried by hand.
`tools/check_firebase.py` checks in CI that the secret fits this app, without printing any of it.
