# MedicRx

An Android app that keeps track of the medicine you have at home: what it is, how much is left and when it expires. Scan the
box, check what it read, and it tells you before something expires or runs low.

It counts packages. It doesn't say what to take, how much or when: for that, read the label and ask your pharmacist.

## Features

- **Scan a package**: the barcode says what it is (UPC-A, UPC-E, EAN-13, EAN-8, Code 128 and Data Matrix), then the camera
  reads one thing at a time: the DIN, then the lot and expiry date, then how many there are. A box on the words is green while
  they're read, yellow when something is in the way ("Blurry: hold still"), and red when they can't be read. It asks before it takes a number for the lot, and a tap corrects a misread one. A GS1 Data Matrix gives the expiry date and lot by itself,
  also in white on a colour.
- **Medical devices** such as glucose sensors and pump pods: when a box has symbols instead of EXP, it asks whether the later date is the expiry date.
- **Boxes of pens and vials**: "5 x 3 mL pens" are 5 pens, with "3 mL each" in the notes.
- **Stamped lots and dates**, in ink dots or pressed into the box, are read by a second reader made for them, on the phone. If the two readers see
  different dates, neither is filled in and you pick the date.
- **Check before saving**: each value says where it came from. Nothing is saved until you tap Save, and an expiry date that
  could be read two ways ("03/04/2028") is left for you to pick. Boxes that need a look are yellow.
- **The MedicRx list**: products other people have checked against their box are filled in at once. Signed in, what you check
  helps the next person; one person can't change the list for everybody, a second has to agree.
- **A username** (optional), one for all my apps. Put it on the products you check, or stay anonymous: you choose each time, and can take
  it off again. Whoever scans the product sees how many people checked it, not who.
- **Every code on the box**: for a product nobody has scanned yet, the other codes can give the expiry date and lot.
- **New name, new box or a new version?** Suggest it on the package's page, and be told when others did.
- **Look up by DIN** in Health Canada's Drug Product Database for every ingredient with its strength. A product can
  have one, several or none, like needles.
- **Soonest expiry first**, or by name or date added, each both ways, with marks for expired, expiring soon (30, 60 or 90 days) and running low. Search and filter.
- **Count what's left**: swipe a card to note how much you used and when, or put the count right. Every change can be undone.
- **Several packages of the same medicine** on one card, added up, each with its own expiry date and count inside. Low stock is about all of them together.
- **Several boxes in one go**: say how many there are, and only the lot and expiry date are read from each.
- **Scan to use some**: scan a box you have, and say how many you used from it.
- **History**: everything you used, by day, with one tap to correct a time or take it back.
- **Asks when it's too soon**: you confirm the hours between two and the most in 24 hours from your own box, which the scanner can read. MedicRx has no dosing data and never says
  how much to take; ask a pharmacist or doctor.
- **My stats**: what you used, how often, and for pods, sensors, vials and pens a timeline, how long each one lasts, and how long by lot.
- **Reminders** before a package expires, once it has expired and when it runs low, at the time you choose. Names stay off the
  lock screen unless you allow them.
- **Discard** what has expired with one red button, after it asks. What you used of it can stay in My stats.
- **A picture for each package**: a photo, one found on Google Images, or one of 12 drawn icons in any colour.
- **Backup** (optional): sign in with Google and your packages, history and pictures are backed up to a folder in your own Google Drive that only
  MedicRx can open, by hand or by themselves, and can be restored on a new phone. Google asks you once, right after you sign in; a backup from before 0.11.0 then moves there by itself.
- **Type it in** without the camera, with notes.
- **Dates your way**: 2028-01-31, or one of five others in Settings → Localization. My other apps on the same phone take over your choice, as
  soon as they can do this too; one switch turns that off.
- Light and dark themes, colours from your wallpaper, Material expressive, a winter theme, and a different vibration for each
  kind of action: the same look as the owner's other apps.
- Updates itself from GitHub releases (stable, new features only, or beta).

## Privacy

Your medicines stay on your phone. These are the only things that leave it:

- **A product's barcode number**, sent to the MedicRx list (this app's Google Firebase project) when you scan it and when you open
  its package, to see what others found and if it changed. No sign-in is needed for that.
- **The same number**, sent to [UPCitemdb](https://www.upcitemdb.com) for its name, size and picture if the list doesn't have it. The picture is
  downloaded from the shop's site that has it.
- **A DIN**, sent to [Health Canada](https://health-products.canada.ca/api/documentation/dpd-documentation-en.html) for the
  ingredient and strength.
- **A product's name and package size**, sent to Google, only when you open "Find on Google Images" to choose a picture. It opens Google's
  own page, which can see and keep what any visit to it can.
- **Product details you checked, only if you sign in and "Help others" is on**: name, ingredients, strength, size and DIN, and a
  picture only if you suggest one. Never the expiry date, lot, count, notes or your name. So that each person counts once, the
  list keeps a scrambled mark for each account and product. No app can read those marks, but whoever runs the project could, with
  effort, find out if a certain account added a certain product.
- **Your username, if you make one**, and the barcode numbers of the products you put it on. They're kept by my own
  [usernames service](https://github.com/stephenjoy98/app-common/tree/main/server), with your Google account's id scrambled, never your email or real name. MedicRx doesn't show names
  to people who scan a product, and the service no longer tells anyone who asks it (0.5.0 did show them). Whoever runs the service can see in its database which products a username is on. While you're signed in, the app asks the service if you have a username.
- **Your backup, only if you sign in and allow it**: your packages with their history, notes and pictures, kept in your own Google Drive, in a hidden folder
  that only MedicRx can open. It asks Google for that folder alone and can't see your other files; the room it takes is yours. Names of medicines and barcodes are only ever
  inside the files, not in their names. Google can technically read what's in your Drive; I can't. Signed out, nothing is backed up.
- **A backup from before 0.11.0** is in this app's Google Firebase project under your account, until you move it to Drive and delete the old one on the Backup page. Its
  [rules](firestore.rules) let nobody else's account read it. It isn't end-to-end encrypted, so whoever runs the project could technically see it.
- Any app on the phone can read which date format you chose, unless "Same in all my apps" is off. It stays on the phone.
- Checks for updates, and the list of my other apps, from GitHub.

Settings → Scanning and lookup turns the lookups off. **A pharmacy's label is never looked up, saved or sent**: a barcode that
isn't surely a product's is dropped as soon as it's read, and the app asks for the DIN instead. While scanning, the
camera's pictures are read on the phone and not kept.

## Install

Download `medicrx-X.Y.Z.apk` from [Releases](https://github.com/stephenjoy98/medic-rx/releases) and open it. Android 8.0 or
newer.

## Build

```sh
git clone --recurse-submodules https://github.com/stephenjoy98/medic-rx
cd medic-rx
./gradlew assembleDebug testDebugUnitTest
```

JDK 17 and the Android SDK (platform 36). No API keys are needed.

Sign-in, backup and the shared list need a Firebase project of your own; without one the app builds and says so on the Backup page. Add an
Android app `io.github.stephenjoy98.medicrx` with your signing key's SHA-1, turn on Authentication → Google, create a Firestore
database, publish [`firestore.rules`](firestore.rules), and save the downloaded `google-services.json` in `app/` (git ignores
it) or, for CI, as the repository secret `GOOGLE_SERVICES_JSON`. For backups, also switch on the Google Drive API in the same Google Cloud project and
add the scope `https://www.googleapis.com/auth/drive.appdata` to its consent screen.

- [How it fits together](docs/ARCHITECTURE.md)
- [Contributing](CONTRIBUTING.md)
- [Changelog](CHANGELOG.md)
- [Third-party notices](THIRD_PARTY_NOTICES.md)

## Licence

GPL-3.0-or-later, with an exception for linking Google's libraries: see [LICENSE](LICENSE) and [NOTICE](NOTICE).
