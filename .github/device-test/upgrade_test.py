"""
Kharcha upgrade + feature test on an Android emulator (GitHub Actions).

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


def nodes():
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


# ═══════════════════════════════ Phase A: old build ═══════════════════════════════
log("# Kharcha 1.1.0 upgrade and feature test\n")
log("Device: Android " + sh("getprop ro.build.version.release").strip())
sh("settings put global package_verifier_enable 0")
adb("logcat", "-c")

log("\n## A. Old build (what's on your phone now) with real data")
out = adb("install", "-g", OLD_APK, timeout=180)
check("Success" in out, "Old build installs")
sms("5550001", "Sent Rs.25.00 From HDFC Bank A/C *1234 To TEA STALL On 01/12/26 Ref 633512345678 Not You? Call 18002586161")
sms("5550002", "ICICI Bank Acct XX123 debited for Rs 1200.00 on 01-Dec-26; Swiggy credited. UPI:633512345679. Call 18002662 for dispute.")
sms("5550003", "INR 45,000.00 credited to A/c no. XX1234 on 01-12-26 by NEFT from ACME PVT LTD")
launch()
time.sleep(5)
# tag Tea Stall in the old edit screen
scroll_top()
if tap("Tea Stall"):
    tap("Tea & Snacks")
    tap(rid="et_save")
# split Swiggy with Rahul in the old edit screen
launch()
scroll_top()
if tap("Swiggy"):
    tap("Food & Dining")
    tap(rid="et_split")
    tap(rid="et_div2")
    if tap(rid="et_split_person"):
        type_text("Rahul")
    tap(rid="et_save")
# start trip Goa in the old Trips tab, then a spend during it
launch()
if tap(rid="tab_trips", scroll=False):
    if tap(rid="tr_start"):
        type_text("Goa")
        tap("save", exact=True, scroll=False)
sms("5550004", "Rs.150.00 debited from A/c XX1234 to VPA beachshack@ybl UPI Ref 633512345690", wait=6)
launch()
shot("old_build_trips")
old = db("old")
old_counts = {t: q1(old, "SELECT COUNT(*) FROM " + t) for t in ["txns", "tags", "trips", "dues"]}
log("  old data: %s" % old_counts)
check(q1(old, "PRAGMA user_version") == 1, "Old database is version 1")
check(old_counts["txns"] == 4 and old_counts["trips"] == 1 and old_counts["dues"] == 1, "Old build saved spends, a trip and a due")

# ═══════════════════════════════ Phase B: upgrade ═══════════════════════════════
log("\n## B. Update to 1.1.0 over it (like installing the new APK on your phone)")
out = adb("install", "-r", NEW_APK, timeout=180)
log("  adb install -r: " + out.strip().replace("\n", " | "))
check("Success" in out, "New build installs over the old one")
ver = re.search(r"versionName=([^\n]+)", sh("dumpsys package %s" % PKG))
log("  version now: " + (ver.group(1).strip() if ver else "?"))
launch()
time.sleep(3)
shot("after_upgrade_spends")
new = db("after_upgrade")
check(q1(new, "PRAGMA user_version") == 2, "Database upgraded to version 2")
for t, n in old_counts.items():
    check(q1(new, "SELECT COUNT(*) FROM " + t) == n, "Kept all %d rows in %s" % (n, t))
tea = row(new, "Tea Stall")
check(tea is not None and tea[1] == tag_id(new, "Tea & Snacks"), "Tea Stall still tagged Tea & Snacks")
sw = row(new, "Swiggy")
check(sw is not None and abs(sw[2] - 600) < 0.01, "Swiggy split (my share 600) kept")
check(q1(new, "SELECT COUNT(*) FROM dues WHERE person='Rahul' AND amount=600") == 1, "Rahul owes 600 kept")
goa = q1(new, "SELECT id FROM trips WHERE name='Goa'")
bs = row(new, "Beachshack")
check(goa is not None and bs is not None and q1(new, "SELECT mode FROM group_members WHERE group_id=? AND txn_id=?", goa, bs[0]) == 1,
      "Old trip Goa is now a group and still has its spend")
tap(rid="tab_groups", scroll=False)
time.sleep(2)
shot("groups_after_upgrade")

# ═══════════════════════════════ Phase C: new features ═══════════════════════════════
log("\n## C1. Auto-tag: same shop gets the same tag")
sms("5550005", "Sent Rs.30.00 From HDFC Bank A/C *1234 To TEA STALL On 02/12/26 Ref 633512345700 Not You? Call 18002586161", wait=5)
con = db("auto")
r = con.execute("SELECT tag_id, auto_tag FROM txns WHERE merchant='Tea Stall' AND amount=30").fetchone()
check(r is not None and r[0] == tag_id(con, "Tea & Snacks") and r[1] == 1, "New Tea Stall spend auto-tagged Tea & Snacks")
check("like last time" in sh("dumpsys notification --noredact"), "Notification says it was tagged like last time")
launch()
tap(rid="tab_spends", scroll=False)
scroll_top()
sh("input swipe 540 1700 540 900 400")
time.sleep(1)
shot("spends_with_auto_tag")
check(find("(auto)") is not None, "List shows the auto marker")

log("\n## C2. Edit screen: one screen, tag tap saves, no Save button")
scroll_top()
if tap("Swiggy"):
    time.sleep(1)
    shot("edit_screen_one_page")
    check(find(rid="et_save") is None or not find(rid="et_save").get("bounds"), "No Save button on an existing spend")
    chip("Shopping")
    time.sleep(2)
    shot("edit_tag_saved")
    back()
con = db("edit")
check(row(con, "Swiggy")[1] == tag_id(con, "Shopping"), "Tag tap saved without pressing Save")

log("\n## C3. Tagging one spend tags the other untagged spends from that shop")
sms("5550006", "Rs.60.00 spent on HDFC Bank Card x1234 at CHAI POINT on 2026-12-01")
sms("5550007", "Rs.40.00 spent on HDFC Bank Card x1234 at CHAI POINT on 2026-12-02", wait=5)
launch()
scroll_top()
if tap("Chai Point"):
    chip("Tea & Snacks")
    time.sleep(2)
    shot("edit_learned_shop")
    back()
con = db("learn")
n = q1(con, "SELECT COUNT(*) FROM txns WHERE merchant='Chai Point' AND tag_id=?", tag_id(con, "Tea & Snacks"))
check(n == 2, "Both Chai Point spends tagged (found %s)" % n)

log("\n## C4. Select several spends and tag them at once")
sms("5550008", "Rs.340.00 debited from A/c XX1234 to VPA indianoil@ybl UPI Ref 633512345680")
sms("5550009", "Rs.500.00 spent on HDFC Bank Card x1234 at HP PETROL PUMP on 2026-12-02", wait=5)
launch()
scroll_top()
if long_press("Indianoil"):
    tap("Hp Petrol", wait=1)
    shot("bulk_selected")
    check(find("2 selected") is not None, "Selection bar shows 2 selected")
    if tap(rid="sel_tag", scroll=False):
        time.sleep(1.5)
        chip("Fuel")
        time.sleep(2)
con = db("bulk")
fuel = tag_id(con, "Fuel")
check(row(con, "Indianoil")[1] == fuel and row(con, "Hp Petrol")[1] == fuel, "Both tagged Fuel in one go")

log("\n## C5. Group with rules (tag = Fuel, any dates)")
launch()
tap(rid="tab_groups", scroll=False)
if tap(rid="gr_new", scroll=False):
    if tap(rid="ge_name", scroll=False):
        type_text("Fuel tracker")
    tap(rid="ge_use_dates", scroll=False)
    chip("Fuel")
    time.sleep(2)
    shot("group_rules_editor")
    prev = find(rid="ge_preview")
    log("  preview: " + (prev.get("text") if prev is not None else "?"))
    check(prev is not None and "2 spends" in (prev.get("text") or ""), "Live preview finds the 2 fuel spends")
    tap(rid="ge_save", scroll=False)
    time.sleep(3)
    shot("group_detail")
con = db("group")
g = con.execute("SELECT id, use_dates, tag_ids FROM trips WHERE name='Fuel tracker'").fetchone()
check(g is not None and g[1] == 0 and str(fuel) in (g[2] or ""), "Group saved with tag rule and no dates")

log("\n## C6. Add an amount someone else paid (wife)")
if tap(rid="gd_add_amount", scroll=False):
    if tap(rid="da_amount", scroll=False):
        type_text("3000")
    if tap(rid="da_note", scroll=False):
        type_text("Shopping")
    if tap(rid="da_person", scroll=False):
        type_text("Wife")
    tap("add", exact=True, scroll=False)
    time.sleep(2.5)
    shot("group_with_wife_amount")
con = db("addon")
check(q1(con, "SELECT COUNT(*) FROM group_addons WHERE paid_by='Wife' AND amount=3000") == 1, "Wife's 3000 saved in the group")
check(find("Wife") is not None, "Group shows what Wife paid")
my_month = q1(con, "SELECT TOTAL(my_share) FROM txns WHERE direction=0 AND kind=0")
log("  your own spends total: %.0f (must not include the 3000)" % my_month)
check(my_month < 3000, "Wife's amount is not counted in your own spends")

log("\n## C7. Pick a spend by hand, and take one out")
if tap(rid="gd_add_spends", scroll=True):
    time.sleep(2)
    tap("Swiggy", scroll=False)
    shot("pick_spends")
    tap("add", exact=True, scroll=False)
    time.sleep(2.5)
con = db("pick")
gid = g[0] if g else -1
sw = row(con, "Swiggy")
check(q1(con, "SELECT mode FROM group_members WHERE group_id=? AND txn_id=?", gid, sw[0]) == 1, "Swiggy added to the group by hand")
if long_press("Hp Petrol"):
    tap("take out", exact=True, scroll=False)
    time.sleep(2)
con = db("takeout")
hp = row(con, "Hp Petrol")
check(q1(con, "SELECT mode FROM group_members WHERE group_id=? AND txn_id=?", gid, hp[0]) == -1, "HP Petrol taken out of the group")
scroll_top()
shot("group_final")

log("\n## C8. Version shown, data survives restart, no crashes")
back()
launch()
tap(rid="tab_tags", scroll=False)
time.sleep(1)
check(locate("1.1.0") is not None, "Tags tab shows version 1.1.0")
shot("tags_version")
sh("am force-stop %s" % PKG)
launch()
con = db("final")
check(q1(con, "SELECT COUNT(*) FROM txns") >= 9, "All spends still there after restart")
crash = [l for l in adb("logcat", "-d", "-b", "crash").splitlines() if PKG in l or "FATAL" in l]
check(not crash, "No crashes")
for l in crash[:40]:
    log("    " + l)

log("\n## Result: %d passed, %d failed" % (counts["pass"], counts["fail"]))
with open(OUT + "/report.md", "w") as f:
    f.write("\n".join(report))
