# Changelog

Everything that changes in MedicRx, newest first. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and versions follow
[Semantic Versioning](https://semver.org/).

## [0.11.0] - 2027-01-02

### Added

- **Your backup in your own Google Drive**: on the Backup page, "Move to Drive" copies your backup to a folder in your Google storage that only MedicRx can open, and checks
  the copy. MedicRx can't see your other files there. The old backup stays where it is, and keeps working, until you move it and then delete it yourself. New backups go to Drive.
- The Backup page shows how much room you have left at Google, and says so when your storage is full or Drive isn't allowed any more.

### Changed

- Update MedicRx on your other phones too before you delete the old backup: older versions only know that one.

### Fixed

- The clock and the other icons at the top of the screen were black on black with Dark chosen in MedicRx on a phone in light mode.

## [0.10.0] - 2027-01-02

### Added

- **History**, a new page between Medicines and My stats: everything you used, by day, for all your medicines or one of them. Tap one to correct its time, see
  which package it was from, or take it back.
- **A question when it's too soon**: set the hours between two, and the most in 24 hours, as your box says, and MedicRx asks before you note one sooner. Cancel, or
  use it anyway: History then shows how much sooner it was. The scanner reads "every 4 to 6 hours" from the directions on the box, and you pick. Nothing is asked unless you set
  it, and it can be changed or turned off on the medicine's page.
- It also tells you when another medicine you used shortly before has the same ingredient.

## [0.9.0] - 2027-01-02

### Added

- **My stats**, a new page beside Medicines: how long you've counted, what you used of everything, and for pods, sensors, vials and pens a
  timeline of each one, how long they last, and how long by lot. Tap one on the timeline to see its lot or correct its time. A stretch where one
  probably wasn't noted is hatched, and left out of the averages.
- **Keep what you discard in My stats**: discarding or deleting a package now asks whether what you used of it, with its lot, stays. It does unless you
  turn that off. It's in your backup too, and Settings → Your data can delete all of it.

### Changed

- The scanner's Add and Use buttons have a plus and a minus.

## [0.8.0] - 2027-01-02

### Added

- **Scan to use some**: the scanner has Add and Use at the bottom. With Use, the barcode finds the medicine in your list and you say how many you
  used. When you have several packages, the one that expires first is picked, and you can pick another. One you typed in without a barcode can
  be picked from the list, and is found by its barcode from then on.
- **Several boxes in one go**: after the barcode, say how many boxes you have. Then only the lot and expiry date are read from each. A box that
  expires before the others is marked, one that's shown twice is asked about, and all of them are checked and saved together.

### Changed

- **One card for each product**: its packages are added up, with the soonest expiry date. Tap the card to see each package. Expired ones stay on a card of
  their own.
- **Low** is about all packages of a product together, at the highest level you set on any of them, and is told once.

## [0.7.2] - 2027-01-01

### Added

- **Boxes of pens and vials**: "5 x 3 mL pens" is read as 5 pens, and "3 mL each" goes in the notes.

### Changed

- **Choosing when you used some**: the buttons under the calendar and the clock have a background.

## [0.7.1] - 2026-12-31

### Added

- **Vials, sensors and pods** as units.
- **Medical devices**, such as glucose sensors and insulin pump pods: square codes printed in white on a colour are read too, the count comes
  from the code or from words like "10 pods", and a single one out of a box is known by the box you already have.

### Changed

- **Dates without EXP**: when a box has two dates with symbols instead of words, you're asked whether the later one is the expiry date. A date
  printed after "(17)" is read as the expiry date, and the manufacturing date in a code is never offered as one.
- **After a code that has the date but not the count**, the camera goes on to read the rest of the box.
- **Long barcodes with a maker's own number** are less often taken for a pharmacy label.

## [0.7.0] - 2026-12-31

### Added

- **A second reader for stamped lots and dates**, made for numbers stamped in dots or pressed into the box. It runs on your phone, beside the
  one that reads everything else, and nothing is sent anywhere. It learned from made-up stamps only, never from anybody's photos.

### Changed

- **Expiry dates**: when the two readers see different dates, neither is filled in and you pick the date yourself.
- **Lot numbers**: a number that belongs to something else on the box, such as the DIN right above "LOT", isn't offered as the lot.
- **"Blurry: hold still"** has an icon of its own.
- **Sharing with your username** now says that people who scan a product can't look it up either.

## [0.6.0] - 2026-12-30

### Added

- **Coloured boxes on the words** while scanning: green when they're being read, yellow when something is in the way, with what to do ("Blurry:
  hold still", "Too dark: turn on the light", "Too small: move closer"), and red when they can't be read. Each colour has its own icon and words.
- **"There's no DIN"** and **Skip**, for boxes that don't have everything.

### Changed

- **One thing at a time**: after the barcode the scan asks for the DIN, then the lot and expiry date, then the quantity. What's known already is
  skipped, and what's in view early is ticked off too.
- **Picking the expiry date** while scanning goes on with the scan instead of ending it.

## [0.5.1] - 2026-12-30

### Changed

- **No usernames after a scan**: a product from the MedicRx list says how many people checked it, not who. The app doesn't ask for their names any more.
- **A lot number** is read in several ways and from several pictures before you're asked about it.

### Added

- **A date printed away from "EXP"**, as on some bottles, is now shown for you to say whether it's the expiry date.

### Fixed

- **A date that has already passed** is asked about before it's used, as a stamped 2028 can look like 2020.
- **Several Data Matrix codes**: one that isn't a product's no longer ends the search, and the others are read for the date and lot while you
  scan the rest of the box.
- **Lot numbers stamped in dots**: a 9 with a small loop was read as an S.
- **Bottles and tubes**: "350 mL" on the front is read as how much is in it.
- **October and November** on stamps whose letter O looks like a zero ("2027-0C").
- **Pink or red print on a dark box**, such as "20 caplets" on purple, is now seen.
- **Named tablets**: "120 eZ TABS" and "120 FaciliT comprimés" are read as 120 tablets.
- **Lots pressed into the box** without ink are read whole, with the last letter ("10527K").

## [0.5.0] - 2026-12-30

### Added

- **A username**, made under your account. It's the same in all my apps once they have usernames, and you can change or delete it.
- **Share with your name, or anonymously**: with a username, you choose each time you save a new package. It starts with anonymous,
  and the page says what your name gives away: anyone signed in who scans the product can see that you've had it.
- **Who checked it**: when you're signed in and scan something from the MedicRx list, up to three people who chose to be named are shown.
- **What has your name on it**, in a list where you can take it off again.

## [0.4.10] - 2026-12-30

### Changed

- **Vibrations** are stronger, and you feel a sheet sliding up, such as Sort by or the offer of a new version.
- **Downloading an update** is felt from start to end: while it connects, each step, and when it's ready or didn't work.
- **Localization** now comes from the part my apps share. Your date format and the switch stay as you set them.

## [0.4.9] - 2026-12-29

### Changed

- **Settings**: Localization is now just above Updates.

### Fixed

- A page you're swiping away takes no taps any more. A very quick tap after the swipe could still change something on it.

## [0.4.8] - 2026-12-29

### Changed

- **Sort by**: the arrow points down for each order's usual way (soonest, A to Z, newest first) and up once you've reversed it.

## [0.4.7] - 2026-12-29

### Changed

- **Swiping back**: the page stays solid and shrinks evenly with your finger, and the page behind it waits, darkened, as in Android's own settings.

### Fixed

- A tap right after going back works at once, instead of being ignored for a moment.

## [0.4.6] - 2026-12-29

### Changed

- **I used some** is only words now: the minus sign looked like a stray dash and pushed them off the middle.
- Clearer icons for swiping, sorting, sorting by name and "Same in all my apps".

### Fixed

- **A tap right after going back** could press something on the page you had just left, like another reminder time or a switch.
- The two rows in Settings → Localization were stuck together, each with corners of its own.
- "Delete the backup…" buzzed twice.

## [0.4.5] - 2026-12-29

### Added

- **Sort the list** by expiry date, name or date added: tap the line above the cards. Tap the selected one again to reverse it.
- A card shows once that it can be swiped, with a tip until your first swipe.

### Changed

- **Swiping a card** makes it narrower, with a round button beside it. The card pulls back a little, and closing it no longer opens the other side.
- **Fitting a picture**: plain, thinner lines without an edge, and the dashed ones cross right in the middle.

### Fixed

- White corners when a swipe began.
- Going back from the search box left it active, so the keyboard came up again the next time you opened the app.

## [0.4.4] - 2026-12-29

### Added

- **Same in all my apps**, under Settings → Localization: choose a date format in one of my apps and the others on this phone take it over
  when you open them. The newest choice wins. It's on unless you switch it off, needs no account, and nothing leaves the phone.
  MedicRx is the first app that can do it.

## [0.4.3] - 2026-12-29

### Added

- **Correct the lot**: when the camera misread it, tap the number in "Is this the lot number?" and type it as it is on the box.
- **Settings → Localization**: choose how dates are written, out of six ways, like 31 January, 2028 or Jan 31, 2028.

### Changed

- Dates are written as 2028-01-31 everywhere, unless you choose another way. The list shows the day too, not only the month.

## [0.4.2] - 2026-12-29

### Changed

- Fitting a picture works as before, but is now a part of its own that my other apps can use too, also for circles and rectangles.
- A small picture is saved at its own size instead of being enlarged.

## [0.4.1] - 2026-12-29

### Added

- **Dashed lines through the middle** when you fit a picture in the square. Bring the picture close to the middle and it snaps there,
  and the line turns green: one for left and right, one for up and down. You feel a tick for each, and a firmer click once it's
  centred both ways.

### Changed

- A picture smaller than the square can be moved around inside it. It used to stay in the middle.

## [0.4.0] - 2026-12-28

### Added

- **The MedicRx list**: scan something another person has checked, and its name, ingredients, strength, size and DIN are filled in
  at once. You still check it before saving.
- **Help others who scan the same**: signed in, the product details you checked go to the list when you save. Never the expiry
  date, lot, count, notes or who you are. The switch is at the bottom of the page where you check a package.
- **Scan every code on the box**: the first to scan a product can show its other codes too. They can hold the expiry date and
  the lot, and a carton's barcode then finds the same product.
- **Suggest a change** on a package's page: a new name, a new look with a picture, a new version, or a wrong detail. The list takes it
  once a second person agrees.
- **Told when a product changed**: its page shows the new name or box, and you choose to use it or keep the old one. Searching
  finds it by either name.

### Changed

- UPCitemdb is only asked when the list doesn't have the product.

## [0.3.1] - 2026-12-28

### Added

- **A grid to line pictures up by**: when you fit a picture in the square, light lines divide it in thirds. They aren't in the
  saved picture.

### Fixed

- **Stamped dates and lots are read** when they're printed away from "EXP" and "LOT", as on boxes where the stamp isn't level with the words.
- **Stamps made of separate dots are read**, also a little askew or in the shade. The dots used to be too far apart for it.
- **A big number with small words beside it is read as the count**, like "20" next to "coated caplets".
- A date stamped next to "MFG" can no longer be taken for the expiry date when both are on the same box.

## [0.3.0] - 2026-12-28

### Added

- **Back up to your Google account**: sign in under Settings and your packages are backed up with their history and pictures, by
  hand or automatically. Only you can see your backup.
- **Restore** on a new phone, or after deleting something by mistake: it shows what would come back first.
- Pictures can be left out, or wait for Wi-Fi. The backup can be deleted on its page, without changing anything on the phone.

### Changed

- "Delete everything" empties the phone only; your backup keeps what it has until you delete that too.

## [0.2.1] - 2026-12-28

### Changed

- **A new version's notes are easier to read**: they're in a box of their own, with a scrollbar when there's more to read.
- **Better vibrations**: soft ticks as you mix a colour and as something downloads, and saving, using and deleting are felt when
  they're done, not when you tap.
- **Winter theme**: snow piles up slowly on the cards, falls towards whichever side of the phone is down and slides off when you
  tip the phone over.

## [0.2.0] - 2026-12-28

### Added

- **Swipe a medicine to use some**: swipe its card a little to either side and tap Use, then say how much and when. An expired
  one has Discard there instead.
- **Discard expired medicine**: opening it shows when it expired and a red button at the bottom. It asks before anything goes.
- **The scanner says what it looks for**: the expiry date, how many are in the package, the DIN and the lot, where each is
  printed, and what's still missing. Point at them in any order.
- **Lot numbers printed as (L), L, LOT or BATCH**: it asks whether that is the lot before using it.
- **A picture for each package**: take a photo, find one on Google Images and press and hold it, choose one of yours, or use a
  drawn icon. There are 12 kinds, from pill strips to insulin pens, in 15 colours or any colour you mix.
- Pens and needles can be counted too, and a box's "100 pen needles" is read.

### Changed

- **Boxes that need a look are yellow**, with a line at the top that counts them. Save works once the name, expiry date and
  package size are there.
- When you used something has a time as well as a day, in the history too.

## [0.1.2] - 2026-12-28

### Added

- **"No day on the box"** when you pick an expiry date, for boxes with only a month: it selects the last day of that
  month, as that's how long the medicine is good.

- **The number of tablets is read off the box**: show the camera the side that says "80 tablets" while it looks for the date.
  Health Canada can't tell, as one DIN covers every size it's sold in.

### Changed

- **Picking an expiry date starts with the year**, then the month, then the day. Swipe sideways on the days to change the month.
- **MedicRx's page on GitHub has a new address**: github.com/stephenjoy98/medic-rx. Updates and the links in About use it.

### Fixed

- **Ingredients no longer go missing on a slow connection**: if Health Canada hasn't answered when you tap Check it, the next page
  asks again, shows that it's asking, and fills them in. If it can't be reached, it says so.
- The clock for the reminders' time of day is in the middle of its pop-up instead of on the left.
- A product name with a strength, like "20 mg tablets", no longer fills in 20 tablets.

## [0.1.1] - 2026-12-28

### Changed

- **Text boxes have a background** now, in the colour of the cards, on every page and in every pop-up.

### Fixed

- Settings, Scanning and lookup: the line under the switch no longer reads as if lookups were off when they're on.

## [0.1.0] - 2026-12-28

The first version.

### Added

- **Scan a package**: point the camera at the barcode for its name, then at the expiry date. The lot and the DIN are read too.
- **Check before saving**: every value says where it came from, and nothing is saved until you tap Save. An expiry date that
  can't be read for sure is left for you to pick.
- **Look up by DIN** in Health Canada's Drug Product Database for every ingredient with its strength. A product can have one
  ingredient, several, or none, like needles.
- **Your medicines**, soonest expiry first, with marks for expired, expiring soon and running low. Search and filter them.
- **Count what's left**: note what you used, on what day, or put the count right. Every change can be undone.
- **Reminders** before a package expires, once it has expired, and when it runs low.
- **Pharmacy labels stay private**: their barcodes are never looked up, saved or sent.
- **Type it in** without the camera, with a picture and notes.
