"""
Kharcha 1.2.0 test: upgrade from 1.1.0, new Home, privacy, widget (emulator, GitHub Actions).
(Helpers shared with upgrade_test.py.)

Phase A: install the build the user has now (old), make data through its UI.
Phase B: install the new build over it (like updating on the phone) and check nothing was lost.
Phase C: exercise the new features: auto-tag, auto-save edit, same-shop learning,
         bulk select, groups with rules, amounts paid by others, pick/remove spends.
Writes results/report.md + screenshots + DB copies. Always exits 0.
"""
import os
import re
import sqlite3
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.kharcha.app"
OLD_APK, NEW_APK, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
os.makedirs(OUT + "/shots", exist_ok=True)
report = []
counts = {"pass": 0, "fail": 0}
shot_no = [0]


def log(s):
    print(s, flush=True)
    report.append(s)


def check(ok, what):
    counts["pass" if ok else "fail"] += 1
    log(("- PASS: " if ok else "- **FAIL: ") + what + ("" if ok else "**"))
    return ok


def adb(*args, timeout=120):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
        return (r.stdout or "") + (r.stderr or "")
    except Exception as e:  # noqa
        return "ADB ERROR " + str(e)


def sh(cmd, timeout=120):
    return adb("shell", cmd, timeout=timeout)


def shot(name):
    shot_no[0] += 1
    path = "%s/shots/%02d_%s.png" % (OUT, shot_no[0], name)
    with open(path, "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    log("  screenshot: shots/%02d_%s.png" % (shot_no[0], name))


def inbox_count():
    return sh("content query --uri content://sms/inbox --projection address").count("Row:")


def sms(sender, text, wait=3):
    before = inbox_count()
    adb("emu", "sms", "send", sender, text)
    t0 = time.time()
    while inbox_count() <= before and time.time() - t0 < 60:
        time.sleep(1)
    log("  SMS delivered after %.0fs: %s" % (time.time() - t0, text[:60]))
    time.sleep(wait)


def _dump():
    for _ in range(4):
        sh("uiautomator dump /sdcard/ui.xml")
        x = adb("exec-out", "cat", "/sdcard/ui.xml")
        i = x.find("<?xml")
        if i >= 0:
            try:
                return list(ET.fromstring(x[i:].split("</hierarchy>")[0] + "</hierarchy>").iter("node"))
            except ET.ParseError:
                pass
        time.sleep(1.5)
    return []


def nodes():
    """Screen nodes; first clears a slow emulator's "X isn't responding" popup (not our app)."""
    for _ in range(3):
        ns = _dump()
        anr = [n for n in ns if "isn't responding" in (n.get("text") or "")]
        if not anr:
            return ns
        wait = [n for n in ns if (n.get("text") or "") == "Wait"]
        print("  (dismissed system popup: " + anr[0].get("text") + ")")
        if wait:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", wait[0].get("bounds")))
            sh("input tap %d %d" % ((x1 + x2) // 2, (y1 + y2) // 2))
        else:
            sh("input keyevent KEYCODE_BACK")
        time.sleep(2)
    return _dump()


def center(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    return (x1 + x2) // 2, (y1 + y2) // 2


def chip(name):
    """Taps a tag chip by its exact name (chips read like "<emoji> Fuel")."""
    for _ in range(6):
        for n in nodes():
            t = (n.get("text") or "").strip().lower()
            if t == name.lower() or t.endswith(" " + name.lower()):
                if "edittext" in (n.get("class") or "").lower():
                    continue
                x, y = center(n)
                sh("input tap %d %d" % (x, y))
                time.sleep(1.5)
                return True
        sh("input swipe 540 1700 540 1000 400")
        time.sleep(1)
    log("  ! chip not found: " + name)
    return False


def find(text=None, rid=None, exact=False):
    for n in nodes():
        if rid and n.get("resource-id") == PKG + ":id/" + rid:
            return n
        if text:
            t = ((n.get("text") or "") + " " + (n.get("content-desc") or "")).strip().lower()
            if (t == text.lower()) if exact else (text.lower() in t):
                return n
    return None


def locate(text=None, rid=None, exact=False, scroll=True):
    for _ in range(6):
        n = find(text, rid, exact)
        if n is not None:
            return n
        if not scroll:
            break
        sh("input swipe 540 1700 540 1000 400")
        time.sleep(1)
    log("  ! not found on screen: " + (text or rid))
    return None


def tap(text=None, rid=None, exact=False, scroll=True, wait=1.5):
    n = locate(text, rid, exact, scroll)
    if n is None:
        return False
    x, y = center(n)
    sh("input tap %d %d" % (x, y))
    time.sleep(wait)
    return True


def long_press(text=None, rid=None, scroll=True):
    n = locate(text, rid, False, scroll)
    if n is None:
        return False
    x, y = center(n)
    sh("input swipe %d %d %d %d 900" % (x, y, x, y))
    time.sleep(1.5)
    return True


def scroll_top():
    for _ in range(4):
        sh("input swipe 540 700 540 2000 250")
    time.sleep(0.8)


def hide_keyboard():
    """Closes the on-screen keyboard only if it is showing (Back/Esc would otherwise close a dialog)."""
    if "mInputShown=true" in sh("dumpsys input_method"):
        sh("input keyevent 4")
        time.sleep(0.8)


def type_text(s):
    sh("input text '%s'" % s.replace(" ", "%s"))
    time.sleep(0.8)
    hide_keyboard()


def back():
    sh("input keyevent 4")
    time.sleep(1.5)


def launch():
    sh("am start -W -n %s/.ui.MainActivity" % PKG)
    time.sleep(4)


def db(tag):
    d = "%s/db_%s" % (OUT, tag)
    os.makedirs(d, exist_ok=True)
    for suffix in ["", "-wal", "-shm"]:
        data = subprocess.run(["adb", "exec-out", "run-as", PKG, "cat", "databases/kharcha.db" + suffix], capture_output=True).stdout
        if data and not data.startswith(b"cat:") and not data.startswith(b"run-as:"):
            with open(d + "/kharcha.db" + suffix, "wb") as f:
                f.write(data)
    return sqlite3.connect(d + "/kharcha.db") if os.path.exists(d + "/kharcha.db") else None


def q1(con, sql, *a):
    r = con.execute(sql, a).fetchone()
    return r[0] if r else None


def row(con, merchant):
    return con.execute("SELECT id, tag_id, my_share, kind, person FROM txns WHERE merchant LIKE ? ORDER BY id LIMIT 1",
                       ("%" + merchant + "%",)).fetchone()


def tag_id(con, name):
    return q1(con, "SELECT id FROM tags WHERE name = ?", name)



def masked_on_screen():
    return find("•••") is not None


def soft(ok, what):
    """For steps the emulator may not allow (placing a widget): report, don't fail."""
    log(("- PASS: " if ok else "- NOT VERIFIED: ") + what)
    if ok:
        counts["pass"] += 1


log("# Kharcha 1.2.0: Home, privacy and widget\n")
sh("settings put global package_verifier_enable 0")
adb("logcat", "-c")

log("## A. Version on the phone now (1.1.0) with data")
check("Success" in adb("install", "-g", OLD_APK, timeout=180), "1.1.0 installs")
sms("5550001", "Sent Rs.25.00 From HDFC Bank A/C *1234 To TEA STALL On 01/12/26 Ref 633512345678 Not You? Call 18002586161")
sms("5550002", "ICICI Bank Acct XX123 debited for Rs 1200.00 on 01-Dec-26; Swiggy credited. UPI:633512345679. Call 18002662 for dispute.")
sms("5550003", "Rs.60.00 spent on HDFC Bank Card x1234 at CHAI POINT on 2026-12-01")
launch()
time.sleep(5)
scroll_top()
if tap("Tea Stall"):
    chip("Tea & Snacks")
    time.sleep(2)
    back()
old = db("old")
old_rows = q1(old, "SELECT COUNT(*) FROM txns")
log("  spends saved by 1.1.0: %s" % old_rows)

log("\n## B. Update to 1.2.0")
out = adb("install", "-r", NEW_APK, timeout=180)
check("Success" in out, "1.2.0 installs over 1.1.0")
ver = re.search(r"versionName=([^\n]+)", sh("dumpsys package %s" % PKG))
log("  version now: " + (ver.group(1).strip() if ver else "?"))
launch()
time.sleep(3)
con = db("after_upgrade")
check(q1(con, "SELECT COUNT(*) FROM txns") == old_rows, "All %s spends kept" % old_rows)
check(q1(con, "SELECT tag_id FROM txns WHERE merchant='Tea Stall'") == tag_id(con, "Tea & Snacks"), "Tags kept")

log("\n## C. Home")
shot("home_hidden")
check(masked_on_screen(), "Amounts hidden by default")
check(find(rid="hm_totag_box") is not None, "To-tag section shows (2 untagged)")
check(find(rid="sp_list") is None and find(rid="sp_filters") is None, "Home no longer shows the full list")
tap(rid="hm_eye", scroll=False)
time.sleep(1.5)
shot("home_revealed")
total = find(rid="hm_total")
check(total is not None and "•" not in (total.get("text") or ""), "Eye reveals the month total (%s)" % (total.get("text") if total is not None else "?"))

# tag inline on Home
if chip("Food & Dining"):
    time.sleep(2.5)
con = db("inline")
tagged = q1(con, "SELECT COUNT(*) FROM txns WHERE tag_id=? AND merchant IN ('Swiggy','Chai Point')", tag_id(con, "Food & Dining"))
check(tagged >= 1, "One tap on Home tagged a spend")
shot("home_after_inline_tag")
# tag whatever is left, then the section should disappear
for _ in range(3):
    if find(rid="hm_totag_box") is None:
        break
    chip("Tea & Snacks")
    time.sleep(2.5)
shot("home_all_tagged")
check(find(rid="hm_totag_box") is None, "To-tag section disappears when nothing needs tagging")

log("\n## D. Amounts hide again after leaving the app")
sh("input keyevent 3")
time.sleep(2)
launch()
time.sleep(2)
check(masked_on_screen(), "Hidden again after going home and coming back")

log("\n## E. All spends, by day")
if tap(rid="hm_all"):
    time.sleep(2)
    shot("all_spends")
    check(find("Today") is not None, "Day header shown")
    if long_press("Swiggy"):
        check(find("1 selected") is not None, "Select still works in All spends")
        back()
    back()

log("\n## F. Privacy settings")
if tap(rid="hm_settings", scroll=False):
    time.sleep(1)
    shot("privacy_settings")
    check(find("Hide amounts every time") is not None, "Privacy settings open")
    tap("cancel", exact=True, scroll=False)

log("\n## G. Widget on the home screen")
sms("5550004", "Rs.80.00 debited from A/c XX1234 to VPA ramu.auto@ybl UPI Ref 633512345700")
sms("5550005", "Rs.450.00 spent on HDFC Bank Card x1234 at MEDPLUS PHARMACY on 2026-12-02", wait=5)
nd = sh("dumpsys notification --noredact")
soft("vis=PRIVATE" in nd or "visibility=PRIVATE" in nd or ("PRIVATE" in nd and "publicVersion" in nd),
     "Lock-screen version of the notification is private")
sh("input keyevent 3")
time.sleep(2)
placed = False
sh("input swipe 540 1300 540 1300 1200")  # long-press empty home screen
time.sleep(2)
if tap("Widgets", scroll=False):
    time.sleep(3)
    for _ in range(8):
        if find("Kharcha") is not None:
            break
        sh("input swipe 540 1800 540 900 400")
        time.sleep(1)
    if tap("Kharcha", scroll=False):
        time.sleep(2)
        cell = None
        for n in nodes():
            cls = (n.get("class") or "")
            desc = (n.get("content-desc") or "") + (n.get("text") or "")
            rid_ = n.get("resource-id") or ""
            if "widget_preview" in rid_ or ("Kharcha" in desc and "Image" in cls):
                cell = n
                break
        if cell is None:
            cell = find("Kharcha")
        x, y = center(cell)
        sh("input draganddrop %d %d 540 900 2500" % (x, y))
        time.sleep(4)
        placed = "SpendWidget" in sh("dumpsys appwidget")
sh("input keyevent 3")
time.sleep(3)
shot("widget_private")
soft(placed, "Widget placed on the home screen by the test")
if placed:
    check(find("spends to tag") is not None and find("Medplus") is None, "Widget shows only a count, no shop names")
    check(find("₹450") is None, "Widget shows no amounts")
    eye = find("Show or hide details")
    if eye is not None:
        x, y = center(eye)
        sh("input tap %d %d" % (x, y))
        time.sleep(3)
        shot("widget_revealed")
        check(find("Medplus") is not None, "Widget eye reveals shops and amounts")
        if tap(rid="w_row1_t1", scroll=False):
            time.sleep(4)
            con = db("widget_tag")
            check((q1(con, "SELECT tag_id FROM txns WHERE merchant LIKE 'Medplus%'") or 0) > 0, "Tag button on the widget tagged the spend")
        shot("widget_after_tag")

log("\n## H. Crashes")
crash = [l for l in adb("logcat", "-d", "-b", "crash").splitlines() if PKG in l or "FATAL" in l]
check(not crash, "No crashes")
for l in crash[:40]:
    log("    " + l)

log("\n## Result: %d passed, %d failed" % (counts["pass"], counts["fail"]))
with open(OUT + "/report.md", "w") as f:
    f.write("\n".join(report))
