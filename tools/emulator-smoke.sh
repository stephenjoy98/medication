#!/usr/bin/env bash
# Emulator smoke test, run by CI on a booted emulator: installs the debug APK and taps through the app, saving a
# screenshot of each page, a screen recording, the UI tree where a tap missed, and the logs. An emulator has no camera, so
# the boxes in tools/smoke are read as pictures, with the same readers the camera's frames go through (ui/DebugScan).
# Exits non-zero if the app crashed or a check failed.
#
#   tools/emulator-smoke.sh <debug.apk> <version> [output dir] [suite]
#
# suite = scan, boxes, stamps, medicines, app, backup, shared, together, names, camera (needs an emulator with one: -camera-back emulated) or all (default). backup, shared and names need Firebase's own emulators on this computer:
#   npx firebase-tools emulators:start --only auth,firestore --project demo-medicrx
# CI runs the suites at the same time, each on its own emulator (app-common docs/CI.md); screenshot names don't
# overlap, so they can share one folder.
set -uo pipefail

APK=$1
VERSION=$2
OUT=${3:-emulator-output}
SUITE=${4:-all}
PKG=io.github.stephenjoy98.medicrx
mkdir -p "$OUT"
NOTES="$OUT/steps.txt"
: > "$NOTES"

note() { echo "$*" | tee -a "$NOTES"; }

# Waits (default 2 s, or $2) for the screen to settle, then saves a screenshot. Taps already wait for what
# they tap, so this pause only covers the animation into the new screen.
shot() {
    sleep "${2:-2}"
    adb exec-out screencap -p > "$OUT/$1.png" && note "screenshot $1"
}

# The emulator itself sometimes shows "… isn't responding" (often the launcher); tap Wait so it doesn't block.
dismiss_system_dialogs() {
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    if adb shell cat /sdcard/ui.xml | grep -q "isn't responding\|keeps stopping"; then
        local xy
        xy=$(adb shell cat /sdcard/ui.xml | python3 -I -c "
import re, sys
for m in re.finditer(r'text=\"(Wait|Close app|OK)\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]', sys.stdin.read()):
    x1, y1, x2, y2 = map(int, m.groups()[1:])
    print((x1 + x2) // 2, (y1 + y2) // 2)
    break
")
        if [ -n "$xy" ]; then
            # shellcheck disable=SC2086
            adb shell input tap $xy
            note "dismissed a system 'not responding' dialog"
            sleep 2
        fi
    fi
}

# Taps the centre of the first on-screen element whose text (mode text) or content description (mode desc)
# is exactly $2. Saves the UI tree and notes it if there's no such element.
# A slow emulator can still be drawing (or showing the launcher) at the first look, so it looks again for ~15 s.
tap() {
    local mode=$1 label=$2 xy="" try
    # One UI dump per look (each takes about a second): the same tree is checked for a "not responding" dialog.
    for try in 1 2 3 4 5 6 7 8 9 10; do
    # A failed dump would leave the previous tree behind; start from none.
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/.ui.xml" > /dev/null 2>&1
    if grep -q "isn't responding\\|keeps stopping" "$OUT/.ui.xml" 2> /dev/null; then
        dismiss_system_dialogs
        continue
    fi
    xy=$(python3 -I - "$OUT/.ui.xml" "$mode" "$label" <<'PY'
import re, sys, xml.etree.ElementTree as ET
path, mode, label = sys.argv[1:4]
attr = "text" if mode == "text" else "content-desc"
try:
    root = ET.parse(path).getroot()
except Exception:
    sys.exit(0)
for node in root.iter("node"):
    if node.get(attr) == label:
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
)
    [ -n "$xy" ] && break
    sleep 1
    done
    if [ -n "$xy" ]; then
        # shellcheck disable=SC2086
        adb shell input tap $xy
        note "tapped $mode \"$label\" at $xy"
    else
        local name
        name="missing-$(echo "$label" | tr -c 'A-Za-z0-9' '-')"
        cp "$OUT/.ui.xml" "$OUT/$name.xml" 2>/dev/null
        note "MISSING $mode \"$label\" (UI tree saved as $name.xml)"; FAILED=1
    fi
}

back() { adb shell input keyevent KEYCODE_BACK; sleep "${1:-1}"; }

# Prints "x y" for the centre of the first element whose text is exactly $1 (nothing if there's none).
centre_of() {
    # A look that fails is repeated, and never answered from the one before: that was another page.
    for _ in 1 2 3; do
        adb shell "rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml" > /dev/null 2>&1
        rm -f "$OUT/.ui.xml"
        adb pull /sdcard/ui.xml "$OUT/.ui.xml" > /dev/null 2>&1 && break
    done
    python3 -I - "$OUT/.ui.xml" "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(0)
for node in root.iter("node"):
    if node.get("text") == sys.argv[2]:
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
}

# Centre of the first element whose text starts with $1 (mode "prefix") or whose content-desc is $1 (mode "desc").
centre_match() {
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/.ui.xml" > /dev/null 2>&1
    python3 -I - "$OUT/.ui.xml" "$1" "$2" <<'PY'
import re, sys, xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(0)
mode, want = sys.argv[2], sys.argv[3]
for node in root.iter("node"):
    ok = (node.get("text") or "").startswith(want) if mode == "prefix" else node.get("content-desc") == want
    if ok:
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
}

# Like tap, but scrolls down (up to 5 times) until the element is on screen.
tap_scrolling() {
    local mode=$1 label=$2 attr top
    [ "$mode" = text ] && attr=text || attr=content-desc
    for _ in 1 2 3 4 5; do
        adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
        if adb shell cat /sdcard/ui.xml | grep -q "$attr=\"$label\""; then
            # Half under the dock, a tap would land on the dock: bring it up first.
            top=$(adb shell cat /sdcard/ui.xml | grep -o "$attr=\"$label\"[^>]*bounds=\"\[[0-9]*,[0-9]*" | head -1 | sed 's/.*,//')
            if [ "${top:-0}" -lt 2000 ]; then
                tap "$mode" "$label"
                return
            fi
            adb shell input swipe 540 1700 540 1200 300
            sleep 1
            continue
        fi
        adb shell input swipe 540 1700 540 700 300
        sleep 1
    done
    tap "$mode" "$label"
}

# Brings the app back to the front (on the list if it was closed), so one missed tap can't end the run.
front() {
    adb shell am start -W -n "$PKG/.ui.MainActivity" > /dev/null
    sleep 2
}

adb wait-for-device
note "MedicRx $VERSION on $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r'))"

# -g grants the runtime permissions it asks for (notifications, camera).
adb install -r -g "$APK" | tee -a "$NOTES"

adb logcat -G 16M || true
adb logcat -c
adb shell screenrecord --time-limit 170 --bit-rate 3000000 /sdcard/run.mp4 &
REC=$!

adb shell am start -W -n "$PKG/.ui.MainActivity" | tee -a "$NOTES"
for _ in $(seq 1 20); do
    dismiss_system_dialogs
    adb shell cat /sdcard/ui.xml | grep -q 'text="Medicines"' && break
    sleep 3
done

FAILED=0
adb shell setprop log.tag.Haptics VERBOSE

# Notes whether the screen has a text or description that contains $1 (or, with "not" as $2, that it hasn't).
expect() {
    local want=$1 not=${2:-} found=no try
    # The emulator can be slow: something that should be there gets a few looks, something that shouldn't only one.
    for try in 1 2 3 4 5; do
        adb shell rm -f /sdcard/ui.xml
        adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
        adb shell cat /sdcard/ui.xml | grep -qF -- "$want" && found=yes
        if [ -n "$not" ] || [ $found = yes ]; then break; fi
        sleep 1
    done
    if { [ -z "$not" ] && [ $found = yes ]; } || { [ -n "$not" ] && [ $found = no ]; }; then note "ok: ${not:+$not }\"$want\""
    else note "FAILED: expected ${not:+$not }\"$want\""; FAILED=1; fi
}

# Shows the scanner the box $1 (tools/smoke/$1.png), in $2 pictures (6).
look_at() {
    adb push "tools/smoke/$1.png" "/data/local/tmp/$1.png" > /dev/null
    adb shell "cat /data/local/tmp/$1.png | run-as $PKG sh -c 'cat > files/$1.png'"
    local before now try
    before=$(adb logcat -d -s DebugScan | grep -c "ScanState" || true)
    adb shell am start -n "$PKG/.ui.MainActivity" --es scan_image "$1.png" --ei scan_times "${2:-6}" > /dev/null
    # It logs a line once it has read the picture: a second or two, but the first time on a busy emulator takes far longer.
    for try in $(seq 60); do
        now=$(adb logcat -d -s DebugScan | grep -c "ScanState" || true)
        [ "$now" -gt "$before" ] && break
        sleep 1
    done
    [ "$now" -gt "$before" ] || { note "FAILED: $1.png wasn't read in time"; FAILED=1; }
    sleep 2
    adb logcat -d -s DebugScan | tail -n2 | tee -a "$NOTES"
}

# Fills the app's database with the packages in tools/smoke/seed.py, whose dates are counted from today. $1 = a picture for one, "stats" or "history".
seed() {
    adb shell am force-stop "$PKG"
    adb shell "run-as $PKG sh -c 'cat databases/medicrx.db'" > "$OUT/.db"
    adb shell "run-as $PKG sh -c 'cat databases/medicrx.db-wal'" > "$OUT/.db-wal" 2> /dev/null
    python3 -I tools/smoke/seed.py "$OUT/.db" ${1:+"$1"} | tee -a "$NOTES"
    adb push "$OUT/.db" /data/local/tmp/seed.db > /dev/null
    adb shell "run-as $PKG sh -c 'rm -f databases/medicrx.db-wal databases/medicrx.db-shm; cat /data/local/tmp/seed.db > databases/medicrx.db'"
    adb shell am start -W -n "$PKG/.ui.MainActivity" > /dev/null
    sleep 3
}

# Starts the stand-ins for Health Canada, Google Images and GitHub, once.
fake_services() {
    [ -n "${FAKE:-}" ] && return
    python3 -I tools/fake_health_canada.py 8092 > "$OUT/health-canada.txt" 2>&1 &
    FAKE=$!
    trap 'kill "$FAKE" 2> /dev/null || true' EXIT
    sleep 1
}

# Whether $1 (a kind in app-common's Haptic) was played so far: an emulator can't be felt, but it says so in the log.
felt() {
    local n
    n=$(adb logcat -d -s Haptics:V | grep -c "Haptics *: $1")
    note "felt $1 $n times"
    [ "$n" -gt 0 ] || FAILED=1
}

# Suite scan: a barcode, the date, checking and saving; a date that can't be sure; a pharmacy label; typing in.
suite_scan() {
    shot 01-empty 4
    # Its first answer is an error, so the DIN is only filled in if the form asks again.
    fake_services
    adb shell am start -n "$PKG/.ui.MainActivity" --es drug_api http://10.0.2.2:8092 --ez no_list true > /dev/null
    sleep 1
    tap desc "Scan a package"
    shot 02-scan 4
    look_at barcode
    expect "UPC 062600388926"
    shot 03-barcode-read 4
    tap text "Next: the rest of the box"
    # One thing at a time: the DIN, then the lot and date, then how many.
    expect "1 of 3 · DIN"
    expect "8 digits, on the front"
    expect "Next to LOT, L or BATCH" not
    shot 03b-looking-for 1
    look_at date
    # A number that may be the lot is only used once the person says it is.
    expect "Is this the lot number?"
    expect 'text="K23A17"'
    shot 03c-lot-question 1
    tap text "Yes, that's it"
    shot 04-date-read 3
    expect "2028-09-30"
    expect "Lot K23A17"
    expect "DIN 02273357"
    expect "80 tablets"
    tap text "Check it"
    shot 05-check 3
    expect "Check it against the box"
    expect "Read from the box: 2028 SE"
    expect "Famotidine"
    expect "20 mg"
    adb shell input swipe 540 1700 540 700 300
    shot 06-check-lower 2
    # Read off the box: neither the barcode's answer nor Health Canada's says how many.
    expect 'text="80"'
    tap text "Save"
    shot 07-package 4
    expect "Expires 2028-09-30"

    # A second box of the same: known already, so its details come from the first.
    back
    tap desc "Scan a package"
    look_at barcode
    expect "You have one of these already"
    shot 08-known 2
    tap text "Next: the rest of the box"
    look_at unsure 4
    expect "It goes with (L) on the box"
    expect 'text="B4471"'
    tap text "Yes, that's it"
    # The lot is sure, the date isn't.
    expect "Lot B4471"
    expect "2028" not
    shot 09-unsure 2
    # The size and DIN are known from the first box.
    expect "2 of 3 · Lot and expiry"
    # Not a tap on "Pick the date": the form says what's needed.
    tap text "Type it in"
    expect "never filled in with a guess"
    expect "1 box needs a look"
    # Off without a date: a tap on it must leave the form as it is.
    tap text "Save"
    expect "1 box needs a look"
    shot 10-needs-date 2
    tap desc "Close"
    tap text "Discard"
    sleep 1

    # The date can be read two ways, so it's given up on, and can be picked.
    look_at unsure
    expect "The expiry date can't be read"
    # Year, month, a swipe to the next month, and no day.
    local next=$(($(date +%Y) + 1))
    tap text "Pick the date"
    shot 10b-pick-year 2
    tap text "$next"
    shot 10c-pick-month 1
    tap text "Sep"
    # The days themselves: the month list has every month's name too.
    expect "$next-09-15"
    adb shell input swipe 900 1250 180 1250 250
    sleep 1
    expect "$next-10-15"
    shot 10d-pick-day 1
    tap text "No day on the box"
    # It selects the last day, for OK to take.
    expect 'text="31"'
    shot 10d2-last-day 1
    tap text "OK"
    expect "$next-10-31"
    # Picked, and the scan goes on: nothing is left to look for.
    expect "That's everything"
    tap text "Check it"
    expect "$next-10-31"
    expect "the last day of the month"
    shot 10e-no-day 1
    tap desc "Close"
    tap text "Discard"
    sleep 1
    tap desc "Close"

    # A pharmacy's label: nothing of it may be shown or kept.
    tap desc "Scan a package"
    look_at pharmacy
    expect "This is a pharmacy label"
    expect "1234567" not
    if adb logcat -d | grep -q "RX1234567"; then note "FAILED: the pharmacy's number is in the log"; FAILED=1; else note "ok: the pharmacy's number isn't in the log"; fi
    shot 11-pharmacy 2
    tap text "Type it all in"
    shot 12-type-in 3
    tap text "Add an ingredient"
    tap text "Ingredient"
    adb shell input text "Ibuprofen"
    tap text "Strength"
    adb shell input text "200%smg"
    shot 13-ingredient 2
    tap text "Add"
    expect "Ingredients · 1"
    expect "200 mg"
    expect "3 boxes need a look"
    shot 14-ingredient-added 2

    # Its picture: a drawn icon in a colour of one's own, then one found on the web.
    adb shell input swipe 540 700 540 1700 300
    tap text "Name"
    adb shell input text "Pen%sneedles"
    back
    tap desc "Add a picture"
    shot 15-picture 2
    tap text "Use an icon"
    tap text "Insulin pen"
    tap desc "Green"
    shot 16-icon 2
    tap desc "Your own colour"
    expect "Colour code"
    shot 17-own-colour 2
    local xy
    xy=$(centre_match desc "Hue")
    # A fifth of the way along the rainbow, dragged there.
    # shellcheck disable=SC2086
    [ -n "$xy" ] && adb shell input swipe $xy 280 "${xy#* }" 600
    sleep 1
    expect "#2E9E5B" not
    felt STEP
    shot 18-own-colour-dragged 1
    tap text "Use it"
    shot 19-icon-used 2
    # The real Google Images once, only to look at; what's tested is a page of our own.
    tap desc "Change the picture"
    tap text "Find on Google Images"
    shot 19a-google 6
    tap desc "Back"
    adb shell am start -n "$PKG/.ui.MainActivity" --es image_search "http://10.0.2.2:8092/images?q=" > /dev/null
    sleep 1
    tap desc "Change the picture"
    shot 19b-picture-sheet 1
    tap text "Find on Google Images"
    shot 19c-found 4
    adb shell input swipe 540 1000 540 1000 1500
    expect "Use this picture?"
    # Centred when it opens; dragged off the middle; brought back to about the middle, where it's pulled in.
    shot 19d-fit 1
    adb shell input swipe 540 1500 680 1500 300
    shot 19d2-off-centre 1
    # A slow drag, so the bit lost before it counts as one is always about the same.
    adb shell input swipe 680 1500 560 1500 1200
    shot 19d3-pulled-in 1
    felt DROP
    tap text "Use it"
    shot 19e-found-used 3
    expect "New package"
    tap desc "Change the picture"
    tap text "Remove the picture"
    expect "Add a picture"
    tap desc "Close"
    tap text "Discard"
}

# Drags the card called $1 sideways from x $2 to x $3, slowly enough not to be a fling.
swipe_card() {
    local xy
    xy=$(centre_of "$1")
    if [ -z "$xy" ]; then note "MISSING card \"$1\""; FAILED=1; return; fi
    adb shell input swipe "$2" "${xy#* }" "$3" "${xy#* }" 700
    sleep 1
}

# Suite medicines: a full list, filters, search, using some with undo, correcting, reminders, deleting; light theme.
# Whether the card called $1 is above the one called $2.
above() {
    local a b
    a=$(centre_of "$1"); b=$(centre_of "$2")
    if [ -n "$a" ] && [ -n "$b" ] && [ "${a#* }" -lt "${b#* }" ]; then note "ok: \"$1\" is above \"$2\""
    else note "FAILED: expected \"$1\" ($a) above \"$2\" ($b)"; FAILED=1; fi
}

# The order of the list: a tap picks one, another tap reverses it, and it's remembered.
sorting() {
    tap text "Soonest expiry first"
    expect "Tap the selected one again to reverse it"
    shot 22b-sort 1
    tap text "Name"
    expect "A to Z"
    shot 22c-sort-name 1
    tap text "Name"
    expect "Z to A"
    shot 22d-sort-name-reversed 1
    back
    expect "Name, Z to A"
    above "Vitamin D" "Pepcid AC Maximum Strength"
    shot 22e-list-by-name 1
    adb shell am force-stop "$PKG"
    adb shell am start -W -n "$PKG/.ui.MainActivity" --ez no_list true > /dev/null
    expect "Name, Z to A"
    tap text "Name, Z to A"
    tap text "Date added"
    expect "Newest first"
    back
    expect "Tap the selected one again to reverse it" not
    above "Vitamin D" "Cough Syrup DM"
    shot 22f-list-newest 1
    tap text "Newest first"
    tap text "Expiry date"
    back
    expect "Soonest expiry first"
    above "Ibuprofen Extra Strength" "Cough Syrup DM"
}

# With Android's animations on (they're off for the rest), a card opens and shuts once by itself.
shows_itself() {
    adb shell settings put global animator_duration_scale 1
    adb shell am force-stop "$PKG"
    adb shell am start -W -n "$PKG/.ui.MainActivity" --ez no_list true > /dev/null
    local i
    for i in 1 2 3 4 5 6; do adb exec-out screencap -p > "$OUT/20-shows-itself-$i.png"; done
    sleep 4
    if adb shell "run-as $PKG sh -c 'cat shared_prefs/*.xml'" | grep -q 'swipe_shown" value="true"'; then note "ok: a card has shown itself"
    else note "FAILED: no card has shown itself"; FAILED=1; fi
    adb shell settings put global animator_duration_scale 0
    adb shell am force-stop "$PKG"
}

# Suite boxes: words away from their values, coloured print, blur, several codes, medical devices.
suite_boxes() {
    sleep 3
    fake_services
    # The boxes are of a medicine that's here already.
    seed
    adb shell am start -n "$PKG/.ui.MainActivity" --es drug_api http://10.0.2.2:8092 --ez no_list true > /dev/null
    sleep 1

    # A bottle: how much is in it, and a date and lot printed away from "LOT" and "EXP". That's only asked, never taken.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at bottle
    expect "350 mL"
    look_at away
    expect "Is this the expiry date?"
    expect 'text="09/2027"'
    shot 10h-expiry-question 2
    tap text "Yes, that's it"
    expect 'text="5263181940"'
    tap text "Yes, that's it"
    expect "2027-09-30"
    expect "Lot 5263181940"
    tap text "Check it"
    expect "Read from the box: 09/2027"
    tap desc "Close"
    tap text "Discard"
    sleep 1
    tap desc "Close"

    # Tablets with a name of their own.
    for box in tabs comprimes pink; do
        tap desc "Scan a package"
        look_at barcode
        tap text "Next: the rest of the box"
        look_at $box
        if [ $box = pink ]; then expect "20 tablets"; else expect "120 tablets"; fi
        tap desc "Close"
    done

    # Words in view that can't be read: yellow with what to do, then red after a while, and the date can be picked.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at blurry 3
    expect "Blurry: hold still"
    shot 10k-blurry 0
    for i in 1 2 3 4 5; do
        adb shell uiautomator dump /data/local/tmp/red.xml > /dev/null 2>&1
        adb shell cat /data/local/tmp/red.xml | grep -q "Couldn't read it" && break
        look_at blurry
    done
    expect "The lot can't be read"
    expect "Couldn't read it"
    shot 10l-red 1
    tap text "Try again"
    expect "Couldn't read it" not
    tap text "Skip"
    tap text "Pick the date"
    expect "Year"
    back
    tap desc "Close"

    # A date that has passed is asked about, not taken: a stamped 2028 can be read as 2020.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at passed
    expect "Is this the expiry date?"
    expect "This date has passed."
    expect "2020-01-31"
    shot 10j-passed 2
    tap text "No, it isn't"
    expect "Is this the expiry date?" not
    tap desc "Close"

    # Two Data Matrix codes of the maker's own don't end the search, and one more on another side has the date and lot.
    tap desc "Scan a package"
    look_at own
    expect "This is a pharmacy label" not
    tap text "Next: the rest of the box"
    look_at matrices
    expect "2028-09-30"
    expect "Lot 12K47B"
    tap desc "Close"

    # A medical device: a code in white on green says everything, and when it was made isn't taken for the expiry date.
    tap desc "Scan a package"
    look_at device
    expect "UPC 099999123456"
    shot 10m-device 2
    tap text "Check it"
    expect 'text="2027-10-31"'
    expect 'text="MU4471200"'
    expect 'text="pieces"'
    tap_scrolling text "Unit"
    expect 'text="vials"'
    shot 10n-units 2
    back
    tap desc "Close"
    tap text "Discard"
    sleep 1
    tap desc "Close"

    # A code with the date and lot but not the count: that's read off the box next.
    tap desc "Scan a package"
    look_at pods
    expect "This is a pharmacy label" not
    tap text "Next: the rest of the box"
    tap text "There's no DIN"
    look_at symbols
    expect "2028-06-28"
    expect "Lot MU1C0628"
    expect "10 pods"
    expect "Is this the expiry date?" not
    tap desc "Close"

    # Pens, with what each holds: it goes in the notes.
    tap desc "Scan a package"
    look_at pods
    tap text "Next: the rest of the box"
    tap text "There's no DIN"
    look_at pens
    expect "5 pens"
    expect "3 mL each"
    shot 10p-pens 2
    tap text "Check it"
    expect 'text="pens"'
    expect "Read from the box: 3 mL each"
    shot 10q-pens-form 2
    adb shell input swipe 540 1800 540 500 400
    sleep 1
    expect 'text="3 mL each"'
    shot 10r-pens-notes 1
    tap desc "Close"
    tap text "Discard"
    sleep 1
    tap desc "Close"

    # Two dates with a factory and an hourglass beside them: the later one is asked about, never taken.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at symbols
    expect "Is this the expiry date?"
    expect "the later of two dates"
    expect 'text="2028-06-28"'
    shot 10o-later-date 2
    tap text "Yes, that's it"
    expect 'text="MU1C0628"'
    tap text "Yes, that's it"
    expect "10 pods"
    tap desc "Close"

}

# Suite several: several boxes of one product in one go, then the barcode to use some.
suite_several() {
    sleep 3
    fake_services
    seed
    adb shell am start -n "$PKG/.ui.MainActivity" --es drug_api http://10.0.2.2:8092 --ez no_list true > /dev/null
    sleep 1
    several_boxes
    scan_to_use
}

# Three boxes of the medicine that's here already, each with its own date; they end up on its card.
several_boxes() {
    tap desc "Scan a package"
    look_at barcode
    expect "How many boxes?"
    tap desc "One box more"
    tap desc "One box more"
    shot 11a-how-many 1
    tap text "Next: the first box"
    expect "3 boxes"
    expect "Box 1 of 3"
    look_at date
    tap text "Yes, that's it"
    expect "Box 2 of 3"
    expect "Put it aside, take the next one"
    shot 11b-box-2 1
    # Out of view and back: is it another one? Its lot was confirmed, so that isn't asked again.
    look_at barcode
    look_at date
    expect "Is this another box?"
    expect "Is this the lot number?" not
    shot 11c-again 1
    tap text "It's box 1 again"
    expect "Box 2 of 3"
    look_at barcode
    look_at date
    tap text "Yes, it's box 2"
    expect "Box 3 of 3"
    # One with a date that comes sooner.
    look_at barcode
    look_at sooner
    expect 'text="A1204"'
    tap text "Yes, that's it"
    expect "3 boxes read"
    expect "Sooner"
    shot 11d-all-read 1
    tap text "Check them"
    expect "3 new packages"
    expect "Each box"
    shot 11e-check-all 2
    tap_scrolling desc "Correct box 2"
    expect "Leave this box out"
    shot 11f-correct-box 1
    tap text "Cancel"
    tap text "Save all"
    expect "5 packages"
    expect "372 of 400 tablets"
    tap text "Pepcid AC Maximum Strength"
    expect "Expires 2028-07-31 · Lot A1204"
    shot 11g-one-card 2
}

# The barcode of what was used finds it in the list; one that isn't there can be tied to a medicine that was typed in.
scan_to_use() {
    tap desc "Scan a package"
    tap text "Use"
    expect "Scan what you used"
    shot 12a-use 1
    look_at barcode
    expect "372 left in 5 packages"
    expect "From which one?"
    shot 12b-found 1
    tap text "Save"
    expect "1 tablet of Pepcid AC Maximum Strength used"
    expect "371 of 400 tablets"
    shot 12c-used 1
    tap text "Undo"
    expect "372 of 400 tablets"
    tap desc "Scan a package"
    # Always starts on adding.
    expect "Looking for a barcode"
    tap text "Use"
    look_at device
    expect "This one isn't in your list"
    shot 12d-not-in-list 1
    tap text "Pick from the list"
    shot 12e-pick 1
    tap text "Vitamin D"
    expect "71 of 100 tablets left"
    shot 12f-one 1
    tap desc "Close"
    # Remembered, though nothing was used.
    tap desc "Scan a package"
    tap text "Use"
    look_at device
    expect "Found in your list"
    expect "71 of 100 tablets left"
    tap text "Save"
    expect "1 tablet of Vitamin D used"
    # At the end of the list, below the open card of five: more than one screen down.
    adb shell input swipe 540 1700 540 700 500
    adb shell input swipe 540 1700 540 700 500
    sleep 1
    expect "70 of 100 tablets"
}

# Suite stamps: lots and dates in dots or pressed in, out of line, askew, in letters easily taken for others.
suite_stamps() {
    sleep 3
    fake_services
    # The boxes are of a medicine that's here already.
    seed
    adb shell am start -n "$PKG/.ui.MainActivity" --es drug_api http://10.0.2.2:8092 --ez no_list true > /dev/null
    sleep 1

    # A lot and date stamped out of line with their words, and a big number with small words beside it.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at stamped
    expect "Is this the lot number?"
    expect 'text="497090"'
    tap text "Yes, that's it"
    expect "2028-01-31"
    expect "Lot 497090"
    look_at count
    expect "20 tablets"
    shot 10f-stamped 2
    tap desc "Close"

    # Letters pressed into the box without ink.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at pressed
    expect 'text="10527K"'
    shot 10i-pressed 2
    tap text "Yes, that's it"
    expect "2028-05-31"
    tap desc "Close"

    # A stamp of wide letters whose 9 has a small loop: not an S.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at wide
    expect 'text="497090"'
    tap text "Yes, that's it"
    expect "2028-01-31"
    tap desc "Close"

    # Its O looks like a zero.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at october
    expect 'text="K93095"'
    tap text "Yes, that's it"
    expect "2027-10-31"
    tap desc "Close"

    # As a camera sees such a stamp: separate dots, askew, in the shade.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at askew
    expect 'text="497090"'
    # Correcting it: Cancel changes nothing, and what's typed is taken as it is, from the end of what was read.
    tap text "497090"
    expect "Type it as it is on the box."
    shot 10g-lot-edit 2
    tap text "Cancel"
    expect "Is this the lot number?"
    tap text "497090"
    sleep 1
    adb shell input text "A7"
    shot 10g2-lot-typed 1
    tap text "Use this"
    expect "Lot 497090A7"
    expect "You typed it in"
    expect "2028-01-31"
    shot 10g3-lot-used 2
    tap desc "Close"
}

suite_medicines() {
    seed
    shows_itself
    # Not the real shared list: what people add to it must not change what this sees.
    adb shell am start -n "$PKG/.ui.MainActivity" --ez no_list true > /dev/null
    # Waits for the list, as the app can take a while to start.
    expect "Expired"
    shot 20-list 1
    expect "Swipe a card to use some"
    # Held partly open to either side: Use, or Discard for what has expired. Tapping the card closes it.
    swipe_card "Cough Syrup DM" 200 620
    expect 'text="Use"'
    shot 20b-swiped-right 1
    tap text "Cough Syrup DM"
    expect 'text="Use"' not
    expect "Swipe a card to use some" not
    # Closing it with a long drag mustn't open its other side.
    swipe_card "Cough Syrup DM" 900 480
    expect 'text="Use"'
    swipe_card "Cold and Sinus" 900 480
    swipe_card "Cold and Sinus" 200 1000
    expect 'text="Use"' not
    swipe_card "Cough Syrup DM" 900 480
    shot 20c-swiped-left 1
    tap text "Use"
    expect "How much did you use?"
    shot 20d-use 2
    tap text "Save"
    expect "Undo"
    shot 20e-used 1
    expect "35 of 250 mL"
    swipe_card "Ibuprofen Extra Strength" 900 480
    shot 20f-swiped-expired 1
    tap text "Discard"
    expect "Discard this medication?"
    tap text "Cancel"
    tap text "Ibuprofen Extra Strength"
    expect "Discard medication"
    expect "I used some" not
    shot 20g-expired 2
    tap text "Discard medication"
    shot 20h-discard 2
    tap text "Cancel"
    # On the page, not in the dialog: Back pressed while the dialog is still closing would be lost (see suite_app).
    expect "Correct count"
    back
    tap text "Low · 2"
    shot 21-filter-low 2
    tap text "All · 6"
    tap text "Search name, ingredient or DIN"
    adb shell input text "famo"
    shot 22-search 2
    expect "Ibuprofen Extra Strength" not
    # Back leaves the search box too: the keyboard mustn't come up again when the app does.
    back 1
    adb shell input keyevent KEYCODE_HOME
    sleep 2
    adb shell am start -W -n "$PKG/.ui.MainActivity" > /dev/null
    sleep 2
    if adb shell dumpsys input_method | grep -q "mInputShown=true"; then note "FAILED: the keyboard came up again"; FAILED=1; else note "ok: the keyboard stays away"; fi
    shot 22a-search-left 1
    # A tap brings the keyboard back, and typing goes on where it was.
    tap text "famo"
    sleep 2
    if adb shell dumpsys input_method | grep -q "mInputShown=true"; then note "ok: a tap brings the keyboard back"; else note "FAILED: no keyboard after a tap"; FAILED=1; fi
    adb shell input keyevent KEYCODE_MOVE_END
    adb shell input text "tid"
    expect 'text="famotid"'
    shot 22a2-search-again 1
    back 1
    tap desc "Clear"
    sorting
    # Two packages of one product share a card, which opens to show them.
    expect "132 of 160 tablets"
    expect "2 packages"
    tap text "Pepcid AC Maximum Strength"
    expect "Expires first"
    shot 22g-group-open 2
    swipe_card "Pepcid AC Maximum Strength" 900 480
    tap text "Use"
    expect "From which one?"
    shot 22h-which-one 2
    tap text "Cancel"
    expect "From which one?" not
    tap text "52 of 80 tablets"
    shot 23-package 3
    tap text "I used some"
    tap desc "More"
    shot 24-use 3
    # When: the calendar, then the clock.
    tap text "When"
    expect "Next: the time"
    shot 24b-use-day 2
    tap text "Next: the time"
    expect "At what time?"
    shot 24c-use-time 2
    tap text "OK"
    # Of the two packages together, as on their card.
    expect "50 left in it after this, 130 in all"
    tap text "Save"
    # Undo goes away by itself after 10 s, so first that, then the pictures.
    tap text "Undo"
    shot 26-undone 2
    expect 'text="52"'
    tap text "I used some"
    tap text "Save"
    shot 25-used 1
    # One this time: the first time "More" made it two.
    expect 'text="51"'
    expect "1 tablet used"
    tap text "Correct count"
    shot 27-correct 2
    tap text "Cancel"
    adb shell input swipe 540 1700 540 700 300
    shot 28-package-lower 2
    tap desc "Edit"
    shot 29-edit 3
    tap desc "Close"
    back

    # Reminders, each told once.
    adb shell am start -n "$PKG/.ui.MainActivity" --ez remind true > /dev/null
    sleep 3
    adb shell dumpsys notification --noredact | grep -E "android.title=" | sort | uniq | tee -a "$NOTES"
    adb shell cmd statusbar expand-notifications
    shot 30-notifications 3
    expect "running low"
    adb shell cmd statusbar collapse
    front

    tap desc "Settings"
    tap text "Look and feel"
    tap text "Dark"
    back
    # Another way to write dates: every page follows, and a long one gets a line of its own in the list.
    expect "Dates as 2028-01-31"
    shot 31a-settings-localization 1
    tap_scrolling text "Localization"
    shot 31b-localization 1
    tap text "Date format"
    expect "2028, Jan 31"
    shot 31c-date-formats 1
    tap text "31 January, 2028"
    expect "31 January, 2028"
    back
    expect "Dates as 31 January, 2028"
    back
    # The one that expired 28 days ago (tools/smoke/seed.py).
    expect "Expired $(LC_ALL=C date -d '-28 days' '+%-d %B, %Y')"
    shot 31d-list-long-dates 2
    tap desc "Settings"
    tap_scrolling text "Localization"
    tap text "Date format"
    tap text "2028-01-31"
    # Without these looks, the first Back can still go to the closing dialog, and the test is left in Settings.
    expect "2028-01-31"
    back
    expect "Dates as 2028-01-31"
    back
    shot 31-list-dark 3
    # Its card is still open from before.
    tap text "51 of 80 tablets"
    shot 32-package-dark 3
    tap text "Correct count"
    shot 32a-correct-dark 2
    tap text "Cancel"
    tap desc "Edit"
    shot 32b-edit-dark 3
    tap desc "Close"
    tap desc "More"
    tap text "Delete"
    shot 33-delete 2
    tap text "Delete"
    sleep 2
    expect "All · 5"
    tap text "Ibuprofen Extra Strength"
    tap text "Discard medication"
    tap text "Discard"
    sleep 2
    expect "All · 4"
    shot 34-discarded 1
}

# Suite stats: My stats on each of its tabs, correcting a time, and what's left of a package that's discarded.
suite_stats() {
    sleep 3
    # Nothing yet.
    tap desc "My stats"
    expect "Nothing used yet"
    shot 130-stats-empty 1
    seed stats
    adb shell am start -n "$PKG/.ui.MainActivity" --ez no_list true > /dev/null
    tap desc "My stats"
    expect "counted with MedicRx for"
    expect "pods used"
    expect "1 every 3.1 days"
    expect "From 7 lots"
    shot 131-overview 2
    tap text "Timeline"
    expect "A block is one that you used"
    expect "Day 3"
    expect "in use"
    expect "Nothing noted"
    shot 132-timeline 2
    tap text "2.8 d"
    expect "Example Pod"
    expect "Lot A1204"
    shot 133-block 1
    tap text "Correct the time"
    tap text "Next: the time"
    expect "At what time?"
    tap text "OK"
    expect "Time corrected"
    shot 134-corrected 1
    tap text "Month"
    tap text "Week"
    shot 135-week 2
    tap text "Week"
    tap text "Year"
    shot 136-year 2
    tap text "Year"
    tap text "Month"
    tap text "How long"
    expect "From starting one to starting the next"
    expect "days each"
    shot 137-how-long 2
    tap text "Lots"
    expect "Lot A1204"
    expect "Lot D7720"
    shot 138-lots 2

    # The sensors that expired are discarded, and their lot stays.
    tap desc "Medicines"
    tap text "Expired · 2"
    tap text "Example Sensor"
    tap text "Discard medication"
    expect "Keep it in My stats"
    shot 139-discard-keeping 1
    tap text "Discard"
    expect "Expired · 1"
    tap desc "My stats"
    tap text "Lots"
    expect "Lot D7720"
    shot 140-lot-kept 1

    # Off: the vials go with their history.
    tap desc "Medicines"
    tap text "All · 11"
    tap_scrolling text "Example Vial"
    tap desc "More"
    tap text "Delete"
    tap text "Keep it in My stats"
    expect "and its history"
    shot 141-delete-all-of-it 1
    tap text "Delete"
    sleep 2
    tap desc "My stats"
    tap text "Lots"
    expect "Lot D7720"
    expect "Lot B3318" not
    adb shell cmd uimode night yes > /dev/null
    sleep 2
    shot 142-lots-dark 2
    tap text "Timeline"
    shot 143-timeline-dark 2
    tap text "Overview"
    shot 144-overview-dark 2
    tap text "How long"
    shot 145-how-long-dark 2
}

# Suite history: the time between two read from a box, the question when one is sooner, and the page with everything that was used.
suite_history() {
    fake_services
    sleep 3
    tap desc "History"
    expect "Nothing used yet"
    shot 150-history-empty 1
    adb shell am start -n "$PKG/.ui.MainActivity" --es drug_api http://10.0.2.2:8092 --ez no_list true > /dev/null
    sleep 1
    tap desc "Medicines"
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at date
    tap text "Yes, that's it"
    look_at directions
    expect "How far apart?"
    expect "every 4 to 6 hours"
    expect "At most 8 tablets in 24 hours"
    shot 151-how-far-apart 1
    tap text "That's right"
    tap text "Check it"
    expect "Check it against the box"
    adb shell input swipe 540 1700 540 700 300
    expect "6 hours apart, 8 in 24 hours"
    shot 152-form 1
    tap text "Save"
    expect "At least 6 hours apart"
    expect "0 in the last 24 hours"
    shot 153-package 2

    # The first is only noted; a second right after it is asked about.
    tap text "I used some"
    tap text "Save"
    expect "1 tablet used"
    expect 'text="79"'
    tap text "I used some"
    tap text "Save"
    expect "since the last one"
    expect "6 hours apart from"
    shot 154-too-soon 1
    tap text "Cancel"
    expect 'text="79"'
    tap text "I used some"
    tap text "Save"
    tap text "Use anyway"
    expect 'text="78"'
    expect "2 in the last 24 hours"
    adb shell input swipe 540 1700 540 700 300
    tap text "Show all in History"
    expect "sooner than 6 hours"
    shot 155-one-medicine 2
    back; back

    # Turned on by hand, and off again.
    seed history
    tap_scrolling text "Pain Relief"
    expect "At least 6 hours apart"
    expect "checked by you"
    tap text "I used some"
    tap text "Save"
    expect "Only 3 h"
    # Another medicine with the same ingredient, in the same question.
    expect "Night Cold"
    shot 156-both-questions 1
    tap text "Cancel"
    # The sheet is gone first: Back while it still slides away closes only that.
    expect "checked by you"
    expect 'text="93"'
    back
    tap_scrolling text "Night Cold"
    expect "Ask when it's too soon"
    tap text "I used some"
    tap text "Save"
    expect "This also has acetaminophen"
    shot 157-same-ingredient 1
    tap text "Use anyway"
    expect "5 mL used"
    tap text "Ask when it's too soon"
    tap text "Hours apart, at least"
    adb shell input text 4
    sleep 1
    shot 158-set-by-hand 1
    tap text "Save"
    expect "At least 4 hours apart"
    expect "Set by you"
    back

    tap desc "History"
    expect "sooner than 6 hours"
    expect "which also has acetaminophen"
    shot 159-history 2
    tap text "5 mL"
    expect "From the package that expires"
    shot 160-entry 1
    tap text "Correct the time"
    tap text "Next: the time"
    tap text "OK"
    expect "Time corrected"
    tap text "5 mL"
    tap text "Take it back"
    expect "Taken back"
    expect 'text="5 mL"' not
    tap text "Undo"
    expect 'text="5 mL"'
    adb shell cmd uimode night yes > /dev/null
    sleep 2
    shot 161-history-dark 2
    tap text "Pain Relief"
    shot 162-chip-dark 1
}

# Suite app: Settings and its pages, Updates, About, Changelog, the winter switch.
# A page that was just left is still there for a moment, unseen, over the one it went back to. A tap mustn't land on it: it changed a setting that way
# (found on a phone, 2026-12-29). Only with Android's animations on. Starts and ends on Settings.
taps_after_back() {
    local wait xy
    adb shell settings put global animator_duration_scale 1
    adb shell am force-stop "$PKG"
    # Without the snow: uiautomator waits for a page to be still, and falling snow never is.
    adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs; echo \"<map><boolean name=\\\"on\\\" value=\\\"false\\\" /></map>\" > shared_prefs/app_common_snow.xml'"
    note "snow: $(adb shell "run-as $PKG sh -c 'cat shared_prefs/app_common_snow.xml'")"
    adb shell am start -W -n "$PKG/.ui.MainActivity" --ez no_list true > /dev/null
    tap desc "Settings"
    # Once there and back first: a page's first time takes the emulator up to a second, longer than the waits below.
    tap text "Reminders"
    back
    expect "Expiry 60 days before, low stock"
    for wait in 0.05 0.2 0.35 0.5; do
        tap text "Reminders"
        sleep 1
        xy=$(centre_of "At the level you set on each package")
        [ -n "$xy" ] || { note "FAILED: no low stock switch to tap where it was"; FAILED=1; break; }
        # Where the low stock switch was, Settings has Your data; on the page just left, the tap would turn low stock off. In one call, as each adb takes a while.
        # shellcheck disable=SC2086
        adb shell "input keyevent KEYCODE_BACK; sleep $wait; input tap $xy"
        sleep 1
        if [ -n "$(centre_of "On this phone")" ]; then note "ok: a tap $wait s after Back opened Your data"; back; else note "FAILED: a tap $wait s after Back opened nothing"; FAILED=1; fi
        expect "Expiry 60 days before, low stock"
    done
    # The same with a swipe from the edge, letting go of it as a finger does.
    tap text "Reminders"
    sleep 1
    xy=$(centre_of "At the level you set on each package")
    # shellcheck disable=SC2086
    # 0.3 s from when Android itself is done with the swipe: on a busy emulator that's long after the finger is up.
    adb shell "done_swipes() { logcat -d -s ShellBackPreview | grep -c finishBackNavigation; }; n=\$(done_swipes); input swipe 2 1300 600 1300 200; for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do [ \$(done_swipes) -gt \$n ] && break; sleep 0.1; done; sleep 0.3; input tap $xy"
    sleep 1
    if [ -n "$(centre_of "On this phone")" ]; then note "ok: a tap 0.3 s after a swipe back opened Your data"; back; else note "FAILED: a tap 0.3 s after a swipe back opened nothing"; FAILED=1; fi
    expect "Expiry 60 days before, low stock"
    # A swipe back that's taken back: the page stays, and still takes taps.
    tap text "Reminders"
    sleep 1
    # Held first, for the pictures: the page stays solid, with Settings darkened behind it.
    adb shell "input motionevent DOWN 1078 1300; for x in 1060 1030 1000 970 940; do input motionevent MOVE \$x 1300; done"
    shot 39a-swipe-held 1
    adb shell "for x in 850 750 650 550 450; do input motionevent MOVE \$x 1300; done"
    shot 39b-swipe-held-far 1
    adb shell "for x in 600 800 950 1040 1075; do input motionevent MOVE \$x 1300; done; input motionevent UP 1075 1300"
    sleep 1
    expect "How long before"
    adb shell "input motionevent DOWN 2 1300; for x in 80 200 350 500; do input motionevent MOVE \$x 1300; done; for x in 350 200 80 10; do input motionevent MOVE \$x 1300; done; input motionevent UP 10 1300"
    sleep 1
    expect "How long before"
    tap text "90 days"
    back
    expect "Expiry 90 days before, low stock"
    tap text "Reminders"
    tap text "60 days"
    back
    expect "Expiry 60 days before, low stock"
    adb shell settings put global animator_duration_scale 0
    adb shell am force-stop "$PKG"
    adb shell "run-as $PKG rm -f shared_prefs/app_common_snow.xml"
    adb shell am start -W -n "$PKG/.ui.MainActivity" --ez no_list true > /dev/null
    tap desc "Settings"
}

suite_app() {
    taps_after_back
    shot 40-settings 3
    tap text "Reminders"
    shot 41-reminders 2
    adb shell input swipe 540 1700 540 700 300
    shot 42-reminders-lower 2
    tap text "Time of day: 09:00"
    shot 42b-time-of-day 2
    tap text "Cancel"
    # Back pressed while the dialog is still closing goes to the dialog, and the page stays.
    expect "Sound and pop-ups"
    back
    tap text "Scanning and lookup"
    shot 43-lookup 2
    back
    tap text "Permissions"
    shot 44-permissions 2
    back
    tap text "Your data"
    shot 45-data 2
    back
    tap text "Look and feel"
    tap_scrolling text "Winter"
    shot 46-look 2
    back
    tap_scrolling text "Updates"
    shot 47-updates 4
    fake_services
    adb shell am start -n "$PKG/.ui.MainActivity" --es releases http://10.0.2.2:8092/releases > /dev/null
    tap text "Check now"
    expect "Made-up feature 1"
    shot 47b-update-notes 2
    local xy
    xy=$(centre_match prefix "Made-up feature 1")
    # shellcheck disable=SC2086
    [ -n "$xy" ] && for _ in 1 2 3 4; do adb shell input swipe ${xy% *} "$((${xy#* } + 150))" ${xy% *} "$((${xy#* } - 350))" 300; done
    expect "The last line of the notes."
    shot 47c-update-notes-end 1
    tap text "Download and install"
    shot 47d-downloading 3
    sleep 7
    expect "Couldn't download"
    felt progress
    felt REJECT
    # Found again, it's offered in a sheet back on the first page (see the end).
    tap text "Check now"
    expect "Download and install"
    back
    tap_scrolling text "About MedicRx"
    shot 48-about 3
    xy=$(centre_match prefix "See all")
    if [ -n "$xy" ]; then adb shell input tap $xy; note "tapped See all at $xy"; else note "MISSING \"See all\" features row"; fi
    shot 49-features 2
    back
    tap_scrolling text "Changelog"
    shot 50-changelog 3
    back
    for _ in 1 2 3 4 5; do adb shell input swipe 540 1800 540 400 300; done
    shot 51-about-bottom 2
    back
    back
    expect "A new version is available"
    shot 51b-update-sheet 2
    felt SHEET
    tap text "Later"
    shot 52-home 2
    expect "No medicines yet"
}

# The test's own Firestore, in the suites backup, shared and names.
FIRESTORE='http://127.0.0.1:8080/v1/projects/demo-medicrx/databases/(default)'

# How many documents the test's Firestore has in the collections called $1, asked as its owner.
in_cloud() {
    curl -s -H "Authorization: Bearer owner" -H "Content-Type: application/json" "$FIRESTORE/documents:runQuery" \
        -d "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"$1\",\"allDescendants\":true}],\"select\":{\"fields\":[{\"fieldPath\":\"__name__\"}]}}}" \
        | python3 -I -c 'import json, sys; print(sum("document" in r for r in json.load(sys.stdin)))'
}

# Notes whether the backup has $2 documents in $1.
cloud_has() {
    local n try
    # Backing up takes a moment; what's wrong stays wrong.
    for try in 1 2 3 4 5; do
        n=$(in_cloud "$1")
        [ "$n" = "$2" ] && break
        sleep 2
    done
    if [ "$n" = "$2" ]; then note "ok: $n $1 in the backup"; else note "FAILED: ${n:-no answer} $1 in the backup, not $2"; FAILED=1; fi
}

# The id the test's Firebase gives the made-up person the app signs in as (TestFirebase), whose account this makes if there's none yet.
tester() {
    curl -s "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=made-up" -H "Content-Type: application/json" \
        -d '{"postBody":"providerId=google.com&id_token=%7B%22sub%22%3A%22tester%22%2C%22email%22%3A%22tester%40example.com%22%2C%22email_verified%22%3Atrue%2C%22name%22%3A%22Test%20Person%22%7D","requestUri":"http://localhost","returnSecureToken":true}' \
        | python3 -I -c 'import json, sys; print(json.load(sys.stdin)["localId"])'
}

# Suite backup: signing in, backing up, losing everything, restoring, deleting. All in a Firebase of the test's own.
suite_backup() {
    local code
    curl -s -o /dev/null http://127.0.0.1:8080/ || { note "FAILED: the Firebase emulators aren't running, so the backup wasn't tested"; FAILED=1; return; }
    # Nothing left of an earlier try.
    curl -s -o /dev/null -X DELETE 'http://127.0.0.1:8080/emulator/v1/projects/demo-medicrx/databases/(default)/documents'
    adb push tools/smoke/barcode.png /data/local/tmp/picture.jpg > /dev/null
    adb shell am force-stop "$PKG"
    adb shell "run-as $PKG sh -c 'mkdir -p files/pictures; cat /data/local/tmp/picture.jpg > files/pictures/seed1.jpg; touch files/test-firebase'"
    # One package is in the old backup already, so this is somebody from before 0.11.0, who stays there until they move it (suite drive).
    put_doc "users/$(tester)/packages/seed5" '{"j":{"stringValue":"{}"},"u":{"integerValue":"1"},"b":{"integerValue":"0"}}'
    seed seed1.jpg
    tap desc "Settings"
    expect "Sign in with Google"
    shot 60-signed-out 1
    adb shell am start -n "$PKG/.ui.MainActivity" --ez sign_in true > /dev/null
    tap text "Test Person"
    shot 61-account 2
    tap text "Backup"
    tap text "Back up now"
    expect "6 packages"
    shot 62-backup 2
    cloud_has packages 6
    cloud_has files 1
    # Someone else mustn't get at it.
    code=$(curl -s -o /dev/null -w '%{http_code}' "$FIRESTORE/documents/users/$(tester)/packages")
    if [ "$code" = 403 ]; then note "ok: not readable without signing in"; else note "FAILED: the backup answered $code without signing in"; FAILED=1; fi

    # Everything on the phone goes; the backup must not follow.
    back; back
    tap text "Your data"
    shot 63-data 2
    tap text "Delete everything…"
    expect "Your backup keeps what it has"
    shot 64-delete-everything 1
    tap text "Delete"
    expect "0 packages"
    cloud_has packages 6
    tap text "Backup"
    tap text "Restore…"
    expect "Your backup has 6 packages"
    shot 65-restore 1
    tap text "Restore"
    expect "Restored 6 packages"
    shot 66-restored 1
    back; back; back
    expect "All · 6"
    shot 67-list 2
    tap text "Pepcid AC Maximum Strength"
    tap text "52 of 80 tablets"
    expect "52"
    shot 68-package 2
    adb shell input swipe 540 1700 540 700 300
    adb shell input swipe 540 1700 540 700 300
    sleep 1
    expect "Used 24"
    shot 69-history 1
    adb shell "run-as $PKG sh -c 'cat files/pictures/seed1.jpg'" | cmp -s - tools/smoke/barcode.png && note "ok: the picture is back as it was" || { note "FAILED: the picture isn't as it was"; FAILED=1; }

    # One package deleted here goes from the backup too, with its picture.
    adb shell input swipe 540 700 540 1700 300
    tap desc "More"
    tap text "Delete"
    sleep 1
    # Some of it was used, and that stays for My stats unless it's turned off: in the backup too, without counting as a package.
    expect "Keep it in My stats"
    shot 69a-delete-keeping 1
    tap text "Delete"
    expect "All · 5"
    tap desc "Settings"
    tap text "Test Person"
    tap text "Backup"
    tap text "Back up now"
    expect "5 packages"
    cloud_has packages 6
    cloud_has files 1
    back; back
    tap text "Your data"
    tap text "Delete the history of discarded ones…"
    expect "1 package you discarded"
    shot 69b-forget-history 1
    tap text "Delete"
    expect "That history is deleted"
    tap text "Backup"
    tap text "Back up now"
    cloud_has packages 5
    cloud_has files 0

    tap_scrolling text "Delete the backup…"
    expect "This can't be undone"
    shot 70-delete-backup 1
    tap text "Delete"
    expect "Backup deleted"
    cloud_has packages 0
    # By way of Your data, where this was opened from.
    back; back
    tap text "Test Person"
    tap text "Sign out"
    expect "Not signed in"
    shot 71-signed-out 2
    back
    expect "Sign in with Google"
}

# Writes the document $1 with the fields $2 (Firestore's JSON) as the test database's owner, whom no rules hold back.
put_doc() { curl -s -o /dev/null -X PATCH -H "Authorization: Bearer owner" -H "Content-Type: application/json" "$FIRESTORE/documents/$1" -d "{\"fields\": $2}"; }

# Waits (up to 40 s, as sending waits for Android's scheduler) until the document $1 contains $2.
doc_has() {
    local try got
    for try in $(seq 20); do
        got=$(curl -s -H "Authorization: Bearer owner" "$FIRESTORE/documents/$1" | tr -d '\n')
        case "$got" in *"$2"*) note "ok: $1 has $2"; return ;; esac
        sleep 2
    done
    note "FAILED: $1 hasn't $2: $(echo "$got" | tr -s ' ' | cut -c1-900)"; FAILED=1
}

# Asks or tells the stand-in for Google Drive.
fake_drive() { curl -s "http://127.0.0.1:8093/$1"; }

# Waits until the stand-in for Google Drive holds $2 files whose names start with $1.
drive_has() {
    local n try
    for try in 1 2 3 4 5 6 7 8; do
        n=$(fake_drive "count?$1")
        [ "$n" = "$2" ] && break
        sleep 2
    done
    if [ "$n" = "$2" ]; then note "ok: $n $1 in Drive"; else note "FAILED: ${n:-no answer} $1 in Drive, not $2"; FAILED=1; fi
}

# Scrolls to the top, and then down by $1 swipes.
scrolled() {
    adb shell input swipe 540 700 540 1900 200; adb shell input swipe 540 700 540 1900 200
    for _ in $(seq "$1"); do adb shell input swipe 540 1700 540 700 300; done
    sleep 1
}

# Suite drive: the backup moves from Firestore to the person's Google Drive, comes back from there, and what can go wrong there. Both are the test's own.
suite_drive() {
    local old leaked
    curl -s -o /dev/null http://127.0.0.1:8080/ || { note "FAILED: the Firebase emulators aren't running, so the move to Drive wasn't tested"; FAILED=1; return; }
    curl -s -o /dev/null -X DELETE 'http://127.0.0.1:8080/emulator/v1/projects/demo-medicrx/databases/(default)/documents'
    python3 -I tools/fake_drive.py 8093 > "$OUT/drive.txt" 2>&1 &
    FAKE=$!
    trap 'kill "$FAKE" 2> /dev/null || true' EXIT
    adb push tools/smoke/barcode.png /data/local/tmp/picture.jpg > /dev/null
    adb shell am force-stop "$PKG"
    adb shell "run-as $PKG sh -c 'mkdir -p files/pictures; cat /data/local/tmp/picture.jpg > files/pictures/seed1.jpg; touch files/test-firebase'"
    # As a version from before database version 4 wrote it, and not on this phone.
    old='{\"id\":\"old\",\"name\":\"Example Older\",\"ingredients\":[],\"din\":\"\",\"upc\":\"\",\"size\":100,\"left\":40,\"unit\":\"tablets\",\"expiry\":\"2031-05-31\",\"lot\":\"\",\"lowAt\":10,\"notes\":\"\",\"createdAt\":1,\"updatedAt\":3,\"uses\":[{\"amount\":60,\"at\":2}]}'
    put_doc "users/$(tester)/packages/old" "{\"j\":{\"stringValue\":\"$old\"},\"u\":{\"integerValue\":\"3\"},\"b\":{\"integerValue\":\"0\"}}"
    # What everyone shares isn't part of anybody's backup.
    put_doc products/062600388926 '{"name":{"stringValue":"Maximum Strength Pepcid AC"},"n":{"integerValue":"4"},"s":{"mapValue":{}}}'
    seed seed1.jpg
    adb shell am start -n "$PKG/.ui.MainActivity" --ez sign_in true > /dev/null
    sleep 3
    tap desc "Settings"
    tap text "Test Person"
    tap text "Backup"
    expect "Move to Drive"
    shot 140-drive-offer 1
    tap text "Back up now"
    cloud_has packages 7
    drive_has package 0

    # Without a connection to Drive the old backup goes on, and the move says why it didn't happen.
    fake_drive broken > /dev/null
    scrolled 0
    tap text "Move to Drive"
    expect "It wasn't moved"
    shot 141-drive-not-moved 1
    fake_drive allow > /dev/null
    fake_drive slow > /dev/null
    tap text "Try again"
    shot 142-drive-moving 2
    fake_drive quick > /dev/null
    expect "Backing up to your Google Drive"
    drive_has package 7
    drive_has picture 1
    drive_has moved 1
    cloud_has packages 7
    shot 143-drive-moved 2
    # Nothing about a medicine may be in a name or a property.
    leaked=$(fake_drive outside | grep -iE "pepcid|famotidine|ibuprofen|cough|syrup|vitamin|example|tablets|062600388926|02273357|K23A17" || true)
    if [ -z "$leaked" ]; then note "ok: no medicine in Drive's names and properties"; else note "FAILED: in Drive's names or properties: $leaked"; FAILED=1; fi
    scrolled 2
    expect "Delete the old backup…"
    expect "Products you checked"
    shot 144-drive-storage 1

    # Everything on the phone goes; the backup must not follow, and brings all of it back.
    back; back
    tap text "Your data"
    tap text "Delete everything…"
    tap text "Delete"
    expect "0 packages"
    tap text "Backup"
    tap text "Back up now"
    sleep 2
    drive_has package 7
    tap text "Restore…"
    expect "Your backup has 7 packages"
    shot 145-drive-restore 1
    tap text "Restore"
    expect "Restored 7 packages"
    adb shell "run-as $PKG sh -c 'cat files/pictures/seed1.jpg'" | cmp -s - tools/smoke/barcode.png && note "ok: the picture is back as it was" || { note "FAILED: the picture isn't as it was"; FAILED=1; }
    back; back; back
    expect "All · 7"
    tap_scrolling text "Example Older"
    expect "Correct count"
    expect "Used 60"
    shot 146-older-restored 1
    # One deleted here goes from Drive too.
    tap desc "More"
    tap text "Delete"
    tap text "Keep it in My stats"
    tap text "Delete"
    sleep 1
    # The list is still where it was scrolled to, past the counts.
    scrolled 0
    expect "All · 6"
    tap desc "Settings"
    tap text "Test Person"
    tap text "Backup"
    tap text "Back up now"
    drive_has package 6

    # Google's storage is full, then Drive isn't allowed any more.
    back; back; back
    fake_drive full > /dev/null
    tap_scrolling text "Vitamin D"
    tap text "I used some"
    tap text "Save"
    expect "Correct count"
    back
    tap desc "Settings"
    tap text "Test Person"
    tap text "Backup"
    tap text "Back up now"
    expect "Your Google storage is full"
    shot 147-drive-full 2
    fake_drive room > /dev/null
    tap text "Try again"
    sleep 3
    expect "Your Google storage is full" not
    # Google deletes the folder when somebody takes the access away.
    fake_drive forbid > /dev/null
    back
    tap text "Backup"
    sleep 2
    expect "Google Drive isn't allowed any more"
    shot 148-drive-not-allowed 1
    back
    expect "Stopped: Google Drive isn't allowed any more"
    shot 149-account-stopped 1
    tap text "Backup"
    tap text "Allow again"
    # All six of this phone's, and the one that was only left in the old backup.
    drive_has package 7

    # The old backup goes only when asked to, and what's shared stays.
    tap_scrolling text "Delete the old backup…"
    expect "older versions only know the old backup"
    shot 150-delete-old 1
    tap text "Delete"
    cloud_has packages 0
    cloud_has files 0
    cloud_has products 1
    drive_has package 7
    tap_scrolling text "Delete the backup…"
    tap text "Delete"
    expect "Your backup is deleted"
    drive_has "" 0

    # Somebody new: nothing anywhere, and Drive not allowed yet.
    fake_drive forbid > /dev/null
    adb shell pm clear "$PKG" > /dev/null
    adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
    adb shell am start -W -n "$PKG/.ui.MainActivity" > /dev/null
    sleep 5
    adb shell "run-as $PKG sh -c 'mkdir -p files; touch files/test-firebase'"
    seed
    adb shell am start -n "$PKG/.ui.MainActivity" --ez sign_in true > /dev/null
    sleep 3
    tap desc "Settings"
    tap text "Test Person"
    expect "Allow Google Drive to back up"
    tap text "Backup"
    expect "Allow Google Drive"
    shot 151-drive-new 1
    tap text "Continue"
    expect "Backed up: 6 packages"
    drive_has package 6
    drive_has moved 1
    cloud_has packages 0
    shot 152-drive-first 1

    # Somebody on a new phone with an old backup: signing in, and a yes to Google's question, and it moves by itself. Nothing is put on the phone unasked.
    fake_drive forbid > /dev/null
    put_doc "users/$(tester)/packages/old" "{\"j\":{\"stringValue\":\"$old\"},\"u\":{\"integerValue\":\"3\"},\"b\":{\"integerValue\":\"0\"}}"
    adb shell pm clear "$PKG" > /dev/null
    adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
    adb shell am start -W -n "$PKG/.ui.MainActivity" > /dev/null
    sleep 5
    adb shell "run-as $PKG sh -c 'mkdir -p files; touch files/test-firebase'"
    adb shell am force-stop "$PKG"
    adb shell am start -W -n "$PKG/.ui.MainActivity" --ez sign_in true --ez ask_drive true > /dev/null
    drive_has moved 1
    drive_has package 1
    cloud_has packages 1
    tap desc "Settings"
    tap text "Test Person"
    tap text "Backup"
    expect "Backing up to your Google Drive"
    expect "1 package"
    shot 153-drive-by-itself 1
}

# Suite shared: the shared product list, in a Firebase of the test's own: found in it, corrected, first to scan, suggesting, agreeing.
suite_shared() {
    local code other
    local P=products/062600388926 facts
    curl -s -o /dev/null http://127.0.0.1:8080/ || { note "FAILED: the Firebase emulators aren't running, so the shared list wasn't tested"; FAILED=1; return; }
    curl -s -o /dev/null -X DELETE 'http://127.0.0.1:8080/emulator/v1/projects/demo-medicrx/databases/(default)/documents'
    facts='"parts":{"stringValue":"[{\"name\":\"Famotidine\",\"strength\":\"20 mg\"}]"},"size":{"stringValue":"80 tablets"},"din":{"stringValue":"02273357"},"n":{"integerValue":"4"}'
    put_doc $P "{\"name\":{\"stringValue\":\"Maximum Strength Pepcid AC\"},$facts,\"s\":{\"mapValue\":{}}}"
    fake_services
    adb shell am force-stop "$PKG"
    adb shell "run-as $PKG sh -c 'mkdir -p files; touch files/test-firebase'"
    adb shell am start -W -n "$PKG/.ui.MainActivity" --es drug_api http://10.0.2.2:8092 > /dev/null

    # Asking needs no account.
    tap desc "Scan a package"
    look_at barcode
    expect "4 people checked it against their box"
    expect "Famotidine 20 mg · 80 tablets"
    shot 80-from-the-list 2
    tap desc "Close"
    adb shell am start -n "$PKG/.ui.MainActivity" --ez sign_in true > /dev/null
    sleep 3

    # A name put right is only suggested.
    tap desc "Scan a package"
    look_at barcode
    tap text "Next: the rest of the box"
    look_at date
    tap text "Yes, that's it"
    tap text "Check it"
    expect "MedicRx list"
    shot 81-check 2
    adb shell input swipe 540 1700 540 700 300
    tap_scrolling text "Help others who scan this"
    expect "Your change to" not
    # That tap turned it off; on again.
    tap text "Help others who scan this"
    shot 82-help 2
    adb shell input swipe 540 700 540 1700 300
    adb shell input swipe 540 700 540 1700 300
    tap text "Maximum Strength Pepcid AC"
    adb shell input keyevent KEYCODE_MOVE_END
    adb shell input text "%sNew"
    back
    expect "You changed this"
    shot 83-corrected 1
    adb shell input swipe 540 1700 540 500 300
    adb shell input swipe 540 1700 540 500 300
    expect "Your change to the name is suggested to others"
    shot 84-suggested 1
    tap text "Save"
    expect "Expires 2028-09-30"
    doc_has $P/ideas "Maximum Strength Pepcid AC New"
    doc_has $P '"stringValue": "Maximum Strength Pepcid AC"'
    doc_has $P '"integerValue": "4"'
    # Nothing of the package itself, and nobody's name.
    other=$(curl -s -H "Authorization: Bearer owner" "$FIRESTORE/documents/$P"; curl -s -H "Authorization: Bearer owner" "$FIRESTORE/documents/$P/ideas")
    if echo "$other" | grep -q "K23A17\|2028\|tester"; then note "FAILED: the list has the lot, the date or the person"; FAILED=1; else note "ok: no lot, date or person in the list"; fi
    code=$(curl -s -o /dev/null -w '%{http_code}' "$FIRESTORE/documents/products")
    if [ "$code" = 403 ]; then note "ok: nobody can list the products"; else note "FAILED: listing the products answered $code"; FAILED=1; fi

    # Someone else's suggestion, agreed with: that makes two.
    other=$(printf 'name|maximumstrengthpepcidacplus' | sha256sum | cut -c1-32)
    put_doc "$P/ideas/$other" '{"f":{"stringValue":"name"},"v":{"stringValue":"Maximum Strength Pepcid AC Plus"},"n":{"integerValue":"1"}}'
    tap_scrolling text "Suggest a change"
    expect "What changed?"
    expect "New name: Maximum Strength Pepcid AC Plus"
    shot 85-suggest 2
    adb shell input swipe 540 1700 540 700 300
    expect "1 person says so, you too"
    tap text "Mine too"
    shot 86-agreed 1
    doc_has $P '"stringValue": "Maximum Strength Pepcid AC Plus"'
    # Back on the package: the list's new name is offered, not taken over by itself.
    back
    back
    tap text "Maximum Strength Pepcid AC New"
    expect "Now called Maximum Strength Pepcid AC Plus"
    shot 87-now-called 2
    tap text "Use the new one"
    expect "Also called Maximum Strength Pepcid AC New"
    expect "Now called" not
    shot 88-renamed 2

    # A suggestion of one's own.
    tap_scrolling text "Suggest a change"
    tap text "It has a new name"
    tap text "New name"
    adb shell input text "Pepcid%sNow"
    back
    shot 89-new-name 2
    adb shell input swipe 540 1700 540 900 300
    tap text "The barcode is the same"
    expect "The new barcode"
    shot 90-new-barcode 1
    tap text "The barcode is the same"
    adb shell input swipe 540 900 540 1700 300
    tap text "Send"
    expect "Suggested. The list takes it"
    shot 91-sent 1
    doc_has $P/ideas "Pepcid Now"
    tap text "A detail is wrong"
    shot 92-detail 2
    tap desc "Close"
    back
    expect "Pepcid Now"
    back

    # The first to scan one: every other code on the box, then it's in the list, under its carton's number too.
    tap desc "Scan a package"
    look_at first
    expect "You're the first to scan this one."
    shot 93-first 4
    tap text "Scan the other codes"
    look_at codes
    expect "4 codes found"
    expect "Expiry 2028-09-30 · Lot K23A17"
    expect "example.ca · not opened"
    expect "found by this one too"
    shot 94-codes 2
    tap text "Done"
    # No DIN and no count on this box: both steps are left out.
    expect "2028-09-30"
    tap text "There's no DIN"
    expect "3 of 3 · Quantity"
    tap text "Skip"
    tap text "Check it"
    tap text "Name"
    adb shell input text "Cold%sand%ssinus"
    back
    tap_scrolling text "In the package"
    adb shell input text "40"
    back
    tap text "Save"
    expect "Expires 2028-09-30"
    doc_has products/099999123456 "Cold and sinus"
    doc_has products/10099999123453 "40 tablets"
    back
    tap text "Search name, ingredient or DIN"
    adb shell input text "AC%sNew"
    expect "Pepcid Now"
    shot 95-found-by-old-name 1
    back
    tap desc "Clear"

    tap desc "Settings"
    tap text "Scanning and lookup"
    expect "Help others who scan the same"
    shot 96-settings 2
    adb shell input swipe 540 1700 540 700 300
    shot 97-settings-lower 1
}

# Starts the second app (tools/twin) afresh with these extras; it takes over what's newer, then shows what it has.
twin() { adb shell am start -S -W -n io.github.stephenjoy98.twin/.TwinActivity "$@" > /dev/null; sleep 2; }

# Suite together: the date format is the same in two apps on one phone.
suite_together() {
    local apk=twin/twin-debug.apk
    [ -f "$apk" ] || apk=tools/twin/build/outputs/apk/debug/twin-debug.apk
    tap desc "Settings"
    tap_scrolling text "Localization"
    expect "Same in all my apps"
    expect "No other app here shares yet"
    shot 110-alone 1

    # Nothing chosen in either: neither's default goes to the other. The pattern goes through the phone's shell, hence the quotes.
    adb install "$apk" > /dev/null && note "installed the second app"
    twin
    expect "Twin has nothing chosen"
    expect "With MedicRx"
    front
    expect "With Twin"
    shot 111-with-twin 1

    # Chosen here, then the other opens; and the other way round.
    tap text "Date format"
    tap text "31 January, 2028"
    twin
    expect "Twin has d MMMM, yyyy"
    shot 112-twin-took-it 1
    twin --es set "'yyyy, MMM dd'"
    expect "Twin has yyyy, MMM dd"
    front
    expect "2028, Jan 31"
    shot 113-medicrx-took-it 1

    # A value MedicRx doesn't know is ignored, though it's the newest.
    twin --es set rubbish
    expect "Twin has rubbish"
    front
    expect "2028, Jan 31"

    # Switched off: it gives nothing and takes nothing.
    tap text "Same in all my apps"
    expect "Only in MedicRx"
    shot 114-off 1
    twin --es set "'MMM dd, yyyy'"
    expect "Switched off in the others"
    front
    expect "2028, Jan 31"
    tap text "Date format"
    tap text "31 Jan, 2028"
    twin
    expect "Twin has MMM dd, yyyy"
    # On again: it takes what the others have, though its own choice is newer.
    front
    tap text "Same in all my apps"
    expect "Jan 31, 2028"
    expect "With Twin"

    # The other switched off.
    twin --ez same false
    expect "Only in Twin"
    front
    expect "Switched off in the others"

    # Without the other app the choice stays; installed again, it starts with it.
    adb uninstall io.github.stephenjoy98.twin > /dev/null && note "removed the second app"
    back
    front
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    front
    expect "Dates as Jan 31, 2028"
    adb install "$apk" > /dev/null
    twin
    expect "Twin has MMM dd, yyyy"
    shot 115-installed-later 1
    front
    adb uninstall io.github.stephenjoy98.twin > /dev/null
    update_from_last_release
}

# What was chosen under Localization is still there after an update: the last release's APK (CI downloads it), then this one over it.
update_from_last_release() {
    local old was
    old=$(find previous -name "*.apk" 2> /dev/null | head -n1)
    [ -n "$old" ] || { note "FAILED: no last release in previous/ to update from"; FAILED=1; return; }
    adb uninstall "$PKG" > /dev/null
    adb install -g "$old" > /dev/null
    was=$(adb shell dumpsys package "$PKG" | grep -m1 -o "versionName=[^ ]*" | tr -d '\r' | cut -d= -f2)
    note "installed the last release, $was"
    front
    tap desc "Settings"
    tap_scrolling text "Localization"
    tap text "Date format"
    tap text "2028, January 31"
    tap text "Same in all my apps"
    expect "Only in MedicRx"
    shot 116-last-release 1
    adb install -r -g "$APK" > /dev/null && note "updated to $VERSION"
    front
    if [ "$was" != "$VERSION" ]; then shot 117-whats-new 2; tap text "Got it"; fi
    tap desc "Settings"
    tap_scrolling text "Localization"
    expect "2028, January 31"
    expect "Only in MedicRx"
    # Both were used before the update, so neither is new.
    expect "NEW" not
    shot 118-after-the-update 1
}

# Fails unless the made-up usernames service says $1 has the names $2 (as JSON).
named_on() {
    local got=''
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        got=$(curl -s -H "Authorization: Bearer test" "http://127.0.0.1:8092/v1/credits/medicrx/$1")
        case "$got" in *"$2"*) note "ok: $1 has $2"; return ;; esac
        sleep 2
    done
    note "FAILED: $1 has $got, not $2"
    FAILED=1
}

# Suite names: a username made, put on a product or not, taken off, changed and deleted. Against tools/fake_health_canada.py, never the
# real service, which TestFirebase sees to.
suite_names() {
    local P=products/062600388926 facts
    curl -s -o /dev/null http://127.0.0.1:8080/ || { note "FAILED: the Firebase emulators aren't running, so usernames weren't tested"; FAILED=1; return; }
    curl -s -o /dev/null -X DELETE 'http://127.0.0.1:8080/emulator/v1/projects/demo-medicrx/databases/(default)/documents'
    facts='"parts":{"stringValue":"[{\"name\":\"Famotidine\",\"strength\":\"20 mg\"}]"},"size":{"stringValue":"80 tablets"},"din":{"stringValue":"02273357"},"n":{"integerValue":"4"}'
    put_doc $P "{\"name\":{\"stringValue\":\"Maximum Strength Pepcid AC\"},$facts,\"s\":{\"mapValue\":{}}}"
    fake_services
    # Nothing left of an earlier try.
    curl -s -o /dev/null -X DELETE -H "Authorization: Bearer test" http://127.0.0.1:8092/v1/me
    adb shell am force-stop "$PKG"
    adb shell "run-as $PKG sh -c 'mkdir -p files; touch files/test-firebase'"
    adb shell am start -W -n "$PKG/.ui.MainActivity" --es drug_api http://10.0.2.2:8092 --ez sign_in true > /dev/null
    sleep 3

    tap desc "Settings"
    tap text "Test Person"
    expect "One name for all apps by @stephenjoy98"
    shot 100-account 2
    tap text "Create a username"
    expect "Good to know"
    adb shell input text "maplefox"
    expect "Somebody has this one"
    shot 101-taken 1
    adb shell input text "y"
    expect "Nobody has this one"
    shot 102-free 1
    tap text "Create"
    expect "Your username in all the apps"
    shot 103-account-with-name 1
    tap text "@maplefoxy"
    expect "What MedicRx starts with"
    expect "0 products. Take your name off any of them."
    shot 104-username 2
    back
    back

    # Named: the list says whose name is on it already, and the page what naming gives away.
    tap desc "Scan a package"
    look_at barcode
    expect "4 people checked it against their box."
    expect "@maplefox" not
    shot 105-among-them 1
    tap text "Next: the rest of the box"
    look_at date
    tap text "Yes, that's it"
    tap text "Check it"
    expect "MedicRx list"
    adb shell input swipe 540 1700 540 500 300
    adb shell input swipe 540 1700 540 500 300
    expect "Nobody sees that it was you."
    shot 106-anonymous 1
    tap text "@maplefoxy"
    expect "MedicRx doesn't show @maplefoxy when someone scans it"
    shot 107-named 1
    tap text "Save"
    expect "Expires 2028-09-30"
    named_on 062600388926 '"maplefoxy"'
    doc_has $P '"integerValue": "5"'
    back

    # The same product again, anonymously: the name comes off.
    tap desc "Scan a package"
    look_at barcode
    expect "You have one of these already."
    tap text "Next: the rest of the box"
    look_at date
    tap text "Yes, that's it"
    tap text "Check it"
    expect "New package"
    adb shell input swipe 540 1700 540 500 300
    adb shell input swipe 540 1700 540 500 300
    expect "Nobody sees that it was you."
    tap text "Save"
    expect "Expires 2028-09-30"
    named_on 062600388926 '["maplefox"]'
    back

    # On again behind the app's back, to take it off in the list.
    curl -s -o /dev/null -X PUT -H "Authorization: Bearer test" http://127.0.0.1:8092/v1/mine/062600388926
    tap desc "Settings"
    tap text "Test Person"
    tap text "@maplefoxy"
    expect "1 product. Take your name off any of them."
    tap text "Shared as @maplefoxy"
    expect "Barcode 062600388926"
    shot 108-shared-as 2
    tap desc "Take your name off Maximum Strength Pepcid AC"
    expect "Nothing has your name on it"
    named_on 062600388926 '["maplefox"]'
    shot 109-none 1
    back

    tap text "Change it"
    expect "Nobody else can take @maplefoxy for 30 days"
    shot 110-change 1
    adb shell input keyevent KEYCODE_MOVE_END
    adb shell input text "2"
    expect "Nobody has this one"
    tap text "Change"
    expect "Shared as @maplefoxy2"
    tap text "Delete it"
    expect "Delete @maplefoxy2?"
    shot 111-delete 1
    tap text "Delete"
    expect "One name for all apps by @stephenjoy98"
    shot 112-deleted 1

    # Signed out it's the same.
    # Started afresh, as a barcode of one's own packages is never asked about.
    adb shell pm clear "$PKG" > /dev/null
    adb shell pm grant "$PKG" android.permission.CAMERA
    adb shell "run-as $PKG sh -c 'mkdir -p files; touch files/test-firebase'"
    adb shell am start -W -n "$PKG/.ui.MainActivity" --es drug_api http://10.0.2.2:8092 > /dev/null
    sleep 3
    tap desc "Scan a package"
    look_at barcode
    expect "5 people checked it against their box."
    expect "@maplefox" not
    shot 113-signed-out 1
}

# Suite camera: a photo with the phone's own camera app, and one of the phone's own pictures, for a package's picture (app-common's PictureSheet).
suite_camera() {
    adb shell pm grant com.android.camera2 android.permission.CAMERA 2> /dev/null
    adb shell pm grant com.android.camera2 android.permission.ACCESS_FINE_LOCATION 2> /dev/null
    adb shell pm grant com.android.camera2 android.permission.ACCESS_COARSE_LOCATION 2> /dev/null
    # Saying no to the camera the first time: the sheet says why there's no photo. Taking the permission away stops the app.
    adb shell pm revoke "$PKG" android.permission.CAMERA
    sleep 1
    adb shell am start -W -n "$PKG/.ui.MainActivity" > /dev/null
    sleep 2
    tap text "Type it in"
    tap desc "Add a picture"
    tap text "Take a photo"
    shot 119-camera-asked 3
    tap text "Don’t allow"
    expect "The camera is off for MedicRx, in Android's settings"
    shot 119b-camera-refused 1
    adb shell pm grant "$PKG" android.permission.CAMERA
    adb shell am force-stop "$PKG"
    adb shell am start -W -n "$PKG/.ui.MainActivity" > /dev/null
    sleep 2
    tap desc "Scan a package"
    # The empty list has a button called that too, and the scanner takes a moment: the tap would land where the first one was.
    expect "Point at the barcode on the box"
    tap text "Type it in"
    tap desc "Add a picture"
    tap text "Take a photo"
    shot 120-camera-app 6
    adb shell input keyevent KEYCODE_CAMERA
    shot 121-photo-taken 5
    tap desc "Done"
    expect "Use this picture?"
    shot 122-photo-fit 1
    tap text "Use it"
    sleep 2
    expect "Change the picture"
    shot 123-photo-used 1
    # Nothing of the photo stays behind but the square.
    note "left in the camera's folder: $(adb shell "run-as $PKG ls cache/common-pictures" 2> /dev/null | tr -d '\r' | wc -w)"
    tap desc "Change the picture"
    # One of the phone's own photos, which lies on its side with a note to turn it, as phones save them.
    adb push tools/smoke/turned.jpg /sdcard/Pictures/turned.jpg > /dev/null
    adb shell content call --uri content://media/ --method scan_volume --arg external_primary > /dev/null 2>&1
    tap text "Choose from your photos"
    shot 124-photo-picker 4
    local xy
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb shell cat /sdcard/ui.xml > "$OUT/.ui.xml"
    xy=$(python3 -I - "$OUT/.ui.xml" <<'PY'
import re, sys
for tag in re.findall(r"<node [^>]*>", open(sys.argv[1], errors="replace").read()):
    if re.search(r'content-desc="[^"]*(Photo taken|Media taken)', tag):
        a, b, c, d = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag).groups())
        print((a + c) // 2, (b + d) // 2); break
PY
)
    if [ -z "$xy" ]; then note "FAILED: no photo in the photo picker"; FAILED=1; cp "$OUT/.ui.xml" "$OUT/missing-photo.xml"; return; fi
    # shellcheck disable=SC2086
    adb shell input tap $xy
    expect "Use this picture?"
    shot 125-turned-fit 2
    tap text "Use it"
    sleep 2
    shot 126-turned-used 1
    # What was kept has to be upright: red above blue.
    adb exec-out "run-as $PKG sh -c 'cat \$(ls -t cache/drafts/square-*.jpg | head -n1)'" > "$OUT/127-turned-kept.jpg"
    if python3 -I - "$OUT/127-turned-kept.jpg" <<'PY'
import sys
from PIL import Image
i = Image.open(sys.argv[1]).convert("RGB"); w, h = i.size
(r1, _, b1), (r2, _, b2) = i.getpixel((w // 4, h // 10)), i.getpixel((w // 4, h * 9 // 10))
print("top", r1, b1, "bottom", r2, b2); sys.exit(not (r1 > b1 and b2 > r2))
PY
    then note "ok: the turned photo is kept upright"; else note "FAILED: the turned photo isn't upright"; FAILED=1; fi
}

case "$SUITE" in
    names) suite_names ;;
    camera) suite_camera ;;
    scan) suite_scan ;;
    boxes) suite_boxes ;;
    several) suite_several ;;
    stamps) suite_stamps ;;
    medicines) suite_medicines ;;
    stats) suite_stats ;;
    history) suite_history ;;
    app) suite_app ;;
    backup) suite_backup ;;
    drive) suite_drive ;;
    shared) suite_shared ;;
    together) suite_together ;;
    all) suite_app; suite_scan; suite_boxes; suite_several; suite_stamps; suite_medicines; suite_stats; suite_history ;;
    *) note "Unknown suite: $SUITE"; exit 2 ;;
esac

kill "$REC" 2> /dev/null
sleep 3
adb pull /sdcard/run.mp4 "$OUT/run.mp4" > /dev/null 2>&1 || note "no screen recording"

adb logcat -d > "$OUT/logcat.txt"
adb logcat -d -b crash > "$OUT/crash.txt"
rm -f "$OUT"/.ui.xml "$OUT"/.db*

if grep -q "Process: $PKG" "$OUT/crash.txt"; then
    note "CRASH: see crash.txt"
    exit 1
fi
if ! adb shell pidof "$PKG" > /dev/null; then
    note "The app isn't running at the end of the test"
    exit 1
fi
note "No crashes"
[ "$FAILED" = 0 ] || { note "A check failed"; exit 1; }
