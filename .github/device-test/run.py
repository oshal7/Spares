"""
End-to-end device test for Kharcha, run on an Android emulator in GitHub Actions.
Installs the APK, sends real-format bank SMS, drives the UI, takes screenshots,
pulls the on-device SQLite database and checks what was stored.
Writes results/report.md, screenshots and DB copies. Always exits 0 so results get published.
"""
import os
import re
import sqlite3
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.kharcha.app"
APK = sys.argv[1]
OUT = sys.argv[2]
os.makedirs(OUT + "/shots", exist_ok=True)
report = []
passed = 0
failed = 0
shot_no = 0


def log(s):
    print(s, flush=True)
    report.append(s)


def check(ok, what):
    global passed, failed
    if ok:
        passed += 1
        log("- PASS: " + what)
    else:
        failed += 1
        log("- **FAIL: " + what + "**")
    return ok


def adb(*args, timeout=90):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
        return (r.stdout or "") + (r.stderr or "")
    except Exception as e:  # noqa
        return "ADB ERROR " + str(e)


def sh(cmd, timeout=90):
    return adb("shell", cmd, timeout=timeout)


def shot(name):
    global shot_no
    shot_no += 1
    path = "%s/shots/%02d_%s.png" % (OUT, shot_no, name)
    data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
    with open(path, "wb") as f:
        f.write(data)
    log("  screenshot: shots/%02d_%s.png" % (shot_no, name))


def inbox_count():
    return sh("content query --uri content://sms/inbox --projection address").count("Row:")


def sms(sender, text, wait=4):
    """Sends an SMS and waits until the emulator has actually delivered it (it queues them)."""
    before = inbox_count()
    out = adb("emu", "sms", "send", sender, text)
    t0 = time.time()
    while inbox_count() <= before and time.time() - t0 < 60:
        time.sleep(1)
    log("  SMS from %s delivered after %.0fs: %s" % (sender, time.time() - t0, text[:60]))
    time.sleep(wait)


def wait_for(con_tag, merchant, timeout=30):
    """Polls the on-device database until a spend from this merchant appears."""
    t0 = time.time()
    while time.time() - t0 < timeout:
        con = db(con_tag)
        if con is not None and txn_by(con, merchant) is not None:
            return con
        time.sleep(2)
    return db(con_tag)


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


def find(text=None, rid=None, exact=False):
    for n in nodes():
        if rid and n.get("resource-id") == PKG + ":id/" + rid:
            return n
        if text:
            t = (n.get("text") or "") + " " + (n.get("content-desc") or "")
            t = t.strip().lower()
            want = text.lower()
            if (t == want) if exact else (want in t):
                return n
    return None


def tap(text=None, rid=None, exact=False, scroll=True, wait=1.5):
    for _ in range(6):
        n = find(text, rid, exact)
        if n is not None:
            x, y = center(n)
            sh("input tap %d %d" % (x, y))
            time.sleep(wait)
            return True
        if not scroll:
            break
        sh("input swipe 540 1700 540 900 400")
        time.sleep(1)
    log("  ! could not find on screen: " + (text or rid))
    return False


def scroll_top():
    for _ in range(4):
        sh("input swipe 540 700 540 2000 250")
    time.sleep(0.8)


def type_text(s):
    sh("input text '%s'" % s.replace(" ", "%s"))
    time.sleep(0.8)
    sh("input keyevent 111")  # hide keyboard
    time.sleep(0.8)


def launch():
    sh("am start -W -n %s/.ui.MainActivity" % PKG)
    time.sleep(4)


def db(tag):
    """Copies the live database (and its WAL) off the device and opens it."""
    d = "%s/db_%s" % (OUT, tag)
    os.makedirs(d, exist_ok=True)
    for suffix in ["", "-wal", "-shm"]:
        data = subprocess.run(["adb", "exec-out", "run-as", PKG, "cat", "databases/kharcha.db" + suffix],
                              capture_output=True).stdout
        if data and not data.startswith(b"cat:") and not data.startswith(b"run-as:"):
            with open(d + "/kharcha.db" + suffix, "wb") as f:
                f.write(data)
    path = d + "/kharcha.db"
    if not os.path.exists(path):
        log("  ! no database file found on device")
        return None
    return sqlite3.connect(path)


def txns(con):
    return con.execute("SELECT id, direction, kind, amount, my_share, merchant, tag_id, trip_id, person, source "
                       "FROM txns ORDER BY id").fetchall()


def txn_by(con, merchant_part):
    for r in txns(con):
        if r[5] and merchant_part.lower() in r[5].lower():
            return r
    return None


def dump_table(con, title):
    log("\n<details><summary>%s</summary>\n\n```" % title)
    log("id dir kind amount my_share merchant tag trip person src")
    for r in txns(con):
        log(" ".join(str(x) for x in r))
    for row in con.execute("SELECT id, person, amount, direction, settled, txn_id FROM dues"):
        log("due " + " ".join(str(x) for x in row))
    for row in con.execute("SELECT id, name, start_ts, end_ts FROM trips"):
        log("trip " + " ".join(str(x) for x in row))
    log("```\n</details>\n")


def crashes():
    out = adb("logcat", "-d", "-b", "crash")
    return [l for l in out.splitlines() if PKG in l or "FATAL EXCEPTION" in l]


# ───────────────────────────────────────────────────────────────────────────
log("# Kharcha device test\n")
log("Device: " + sh("getprop ro.product.model").strip() + ", Android " + sh("getprop ro.build.version.release").strip()
    + " (API " + sh("getprop ro.build.version.sdk").strip() + ")\n")
sh("settings put global package_verifier_enable 0")
adb("logcat", "-c")

log("## 1. Install")
out = adb("install", "-r", "-g", APK, timeout=180)
log("  adb install: " + out.strip().replace("\n", " | "))
check("Success" in out, "APK installs")
info = sh("dumpsys package %s" % PKG)
ver = re.search(r"versionName=(\S+)", info)
log("  versionName: " + (ver.group(1) if ver else "?"))
check("android.permission.READ_SMS: granted=true" in info, "READ_SMS granted")
check("android.permission.RECEIVE_SMS: granted=true" in info, "RECEIVE_SMS granted")

log("\n## 2. SMS already in the inbox before the app is first opened")
sms("5550001", "Sent Rs.25.00 From HDFC Bank A/C *1234 To TEA STALL On 01/12/26 Ref 633512345678 Not You? Call 18002586161")
sms("5550002", "ICICI Bank Acct XX123 debited for Rs 1200.00 on 01-Dec-26; Swiggy credited. UPI:633512345679. Call 18002662 for dispute.")
sms("5550003", "INR 45,000.00 credited to A/c no. XX1234 on 01-12-26 by NEFT from ACME PVT LTD")
sms("5550004", "Your OTP for txn of Rs.500 at AMAZON is 482910. Do not share.")
sms("5550005", "You have paid Rs.500.00 to Ramesh Kumar via PhonePe")
sms("5550006", "Rs.2000.00 debited from A/c XX1234 to VPA brother@okaxis UPI Ref 633512345681")
inbox = sh("content query --uri content://sms/inbox --projection address")
log("  emulator inbox rows: %d" % inbox.count("Row:"))

log("\n## 3. First launch reads the inbox")
launch()
time.sleep(6)
shot("spends_first_open")
con = db("after_first_open")
if con:
    rows = txns(con)
    log("  rows saved: %d" % len(rows))
    check(len(rows) == 5, "5 transactions saved from inbox (OTP skipped)")
    check(txn_by(con, "Tea Stall") is not None and txn_by(con, "Tea Stall")[3] == 25.0, "Tea Stall Rs 25 spend saved")
    check(txn_by(con, "Swiggy") is not None, "Swiggy Rs 1200 spend saved")
    sal = txn_by(con, "Acme")
    check(sal is not None and sal[1] == 1, "Salary saved as money IN")
    check(not any(r[3] == 500.0 and r[5] and "amazon" in r[5].lower() for r in rows), "OTP message ignored")
    tags = con.execute("SELECT COUNT(*) FROM tags").fetchone()[0]
    check(tags == 15, "15 default tags created (found %d)" % tags)

log("\n## 4. Live SMS while the app is open")
sms("5550007", "Rs.340.00 debited from A/c XX1234 to VPA indianoil@ybl UPI Ref 633512345680", wait=6)
con = wait_for("after_live_open", "Indianoil")
shot("spends_live_update")
check(con is not None and txn_by(con, "Indianoil") is not None, "Live SMS saved while app open")
notif = sh("dumpsys notification --noredact")
check("Indianoil" in notif or "340" in notif, "Quick-tag notification posted")

sh("cmd statusbar expand-notifications")
time.sleep(3)
n = find("Indianoil")
if n is not None and find("Tea & Snacks") is None:
    x, y = center(n)
    sh("input swipe %d %d %d %d 300" % (x, y, x, y + 400))  # pull down on it to expand
    time.sleep(2)
shot("notification_with_tag_buttons")
tapped = tap("Tea & Snacks", scroll=False)
if not tapped:
    tapped = tap("Food & Dining", scroll=False)
sh("cmd statusbar collapse")
time.sleep(2)
if tapped:
    con = db("after_notif_tag")
    r = txn_by(con, "Indianoil")
    check(r is not None and r[6] in (1, 2), "Tag button on notification tagged the spend (tag_id=%s)" % (r[6] if r else None))

log("\n## 5. Live SMS while the app is CLOSED (process killed)")
sh("input keyevent 3")
time.sleep(2)
sh("am kill %s" % PKG)
time.sleep(2)
pid = sh("pidof %s" % PKG).strip()
log("  app process after kill: '%s'" % pid)
sms("5550008", "Rs.60.00 spent on HDFC Bank Card x1234 at CHAI POINT on 2026-12-01", wait=3)
con = wait_for("after_closed", "Chai Point")
check(con is not None and txn_by(con, "Chai Point") is not None, "SMS captured while app was closed")
notif = sh("dumpsys notification --noredact")
check("Chai Point" in notif, "Notification shown for spend captured while closed")

log("\n## 6. Tag-now sheet (chain mode)")
launch()
shot("spends_reopen")
if tap("need a tag"):
    shot("quick_tag_sheet")
    tap("Food & Dining")
    time.sleep(1.5)
    shot("quick_tag_next")
    tap(rid="qt_close", scroll=False)
    con = db("after_chain")
    tagged = con.execute("SELECT COUNT(*) FROM txns WHERE direction=0 AND kind=0 AND tag_id=2").fetchone()[0]
    check(tagged >= 1, "Tag-now sheet tagged a spend as Food & Dining")

log("\n## 7. Split a group payment (Swiggy Rs 1200, my share half, Rahul owes)")
launch()
scroll_top()
if tap("Swiggy"):
    shot("edit_swiggy")
    tap("Food & Dining", scroll=True)
    tap(rid="et_split")
    tap(rid="et_div2")
    if tap(rid="et_split_person"):
        type_text("Rahul")
    shot("edit_swiggy_split")
    tap(rid="et_save")
    time.sleep(2)
    con = db("after_split")
    r = txn_by(con, "Swiggy")
    check(r is not None and abs(r[4] - 600) < 0.01, "My share saved as Rs 600 (got %s)" % (r[4] if r else None))
    due = con.execute("SELECT person, amount FROM dues WHERE settled=0 AND person='Rahul'").fetchone()
    check(due is not None and abs(due[1] - 600) < 0.01, "Rahul owes Rs 600 created")

log("\n## 8. Mark money lent (Ramesh) and a transfer as not a spend (brother)")
launch()
scroll_top()
if tap("Ramesh"):
    tap(rid="et_k_lent")
    if tap(rid="et_lent_person"):
        type_text("Ramesh")
    shot("edit_lent")
    tap(rid="et_save")
    time.sleep(2)
launch()
scroll_top()
if tap("Brother"):
    tap(rid="et_k_excl")
    shot("edit_not_a_spend")
    tap(rid="et_save")
    time.sleep(2)
con = db("after_lent_excl")
r = txn_by(con, "Ramesh")
check(r is not None and r[2] == 2, "Ramesh spend marked as lent")
r = txn_by(con, "Brother")
check(r is not None and r[2] == 1, "Brother transfer marked not a spend")

log("\n## 9. Spends screen and Money flow totals")
launch()
scroll_top()
shot("spends_after_edits")
sh("input swipe 540 1700 540 700 400")
time.sleep(1)
shot("spends_list")
tap(rid="tab_flow", scroll=False)
time.sleep(2)
shot("money_flow")
sh("input swipe 540 1700 540 700 400")
time.sleep(1)
shot("money_flow_dues")
con = db("totals")
my = con.execute("SELECT TOTAL(my_share) FROM txns WHERE direction=0 AND kind=0").fetchone()[0]
log("  my spend in DB: %.2f (expected 25 + 600 + 340 + 60 = 1025)" % my)
check(abs(my - 1025) < 0.01, "My spend total is Rs 1,025")
owed = con.execute("SELECT TOTAL(amount) FROM dues WHERE settled=0 AND direction=0").fetchone()[0]
check(abs(owed - 1100) < 0.01, "Owed to you is Rs 1,100 (Rahul 600 + Ramesh 500), got %.2f" % owed)

log("\n## 10. Trips: start one, new spend lands in it")
tap(rid="tab_trips", scroll=False)
time.sleep(1.5)
shot("trips_empty")
if tap(rid="tr_start"):
    type_text("Goa")
    tap("save", exact=True, scroll=False)
    time.sleep(2)
sms("5550009", "Rs.150.00 debited from A/c XX1234 to VPA beachshack@ybl UPI Ref 633512345690", wait=6)
launch()
tap(rid="tab_trips", scroll=False)
time.sleep(2)
shot("trips_goa_on")
con = db("after_trip")
trip = con.execute("SELECT id FROM trips WHERE name='Goa'").fetchone()
r = txn_by(con, "Beachshack")
check(trip is not None, "Goa trip created")
check(trip is not None and r is not None and r[7] == trip[0], "Spend during trip was added to Goa automatically")
if tap("See spends"):
    time.sleep(2)
    shot("trip_detail")
    sh("input keyevent 4")
    time.sleep(1)

log("\n## 11. Past trip with dates")
if tap(rid="tr_past"):
    if tap(rid="dt_name", scroll=False):
        type_text("Gokarna")
    tap(rid="dt_start", scroll=False)
    tap("ok", exact=True, scroll=False)
    tap(rid="dt_end", scroll=False)
    tap("ok", exact=True, scroll=False)
    shot("past_trip_dialog")
    tap("add trip", exact=True, scroll=False)
    time.sleep(4)
    shot("trips_list")
con = db("after_past_trip")
check(con.execute("SELECT COUNT(*) FROM trips WHERE name='Gokarna'").fetchone()[0] == 1, "Past trip Gokarna saved")

log("\n## 12. Tags: create a new tag")
tap(rid="tab_tags", scroll=False)
time.sleep(1.5)
shot("tags")
if tap(rid="tg_add", scroll=False):
    if tap(rid="dg_name", scroll=False):
        type_text("Petrol")
    tap("save", exact=True, scroll=False)
    time.sleep(2)
con = db("after_tag")
check(con.execute("SELECT COUNT(*) FROM tags WHERE name='Petrol'").fetchone()[0] == 1, "New tag Petrol saved")

log("\n## 13. Add a cash spend by hand")
tap(rid="tab_spends", scroll=False)
time.sleep(1)
scroll_top()
if tap(rid="sp_add"):
    if tap(rid="et_amount", scroll=False):
        type_text("80")
    if tap(rid="et_merchant", scroll=False):
        type_text("Auto rickshaw")
    shot("cash_spend")
    tap(rid="et_save")
    time.sleep(2)
con = db("after_cash")
r = txn_by(con, "Auto")
check(r is not None and r[3] == 80 and r[9] == 1, "Manual cash spend Rs 80 saved")

log("\n## 14. Deleted SMS spend stays deleted after a re-scan")
launch()
scroll_top()
if tap("Chai Point"):
    tap(rid="et_delete", scroll=False)
    tap("delete", exact=True, scroll=False)
    time.sleep(2)
    scroll_top()
    tap(rid="sp_refresh", scroll=False)
    time.sleep(5)
con = db("after_delete")
check(txn_by(con, "Chai Point") is None, "Deleted spend did not come back after refresh")

log("\n## 15. Data survives a full app restart")
sh("am force-stop %s" % PKG)
time.sleep(1)
launch()
time.sleep(3)
shot("after_restart")
con = db("final")
check(len(txns(con)) >= 7, "Data still there after restart (%d rows)" % len(txns(con)))
dump_table(con, "Final database contents")

log("\n## 16. Widget registered")
aw = sh("dumpsys appwidget")
check("com.kharcha.app/com.kharcha.app.widget.SpendWidget" in aw or "SpendWidget" in aw, "Home screen widget is offered to the launcher")

log("\n## 17. Crashes")
c = crashes()
check(not c, "No crashes in logcat")
for l in c[:40]:
    log("    " + l)
logcat = adb("logcat", "-d", timeout=120)
with open(OUT + "/logcat.txt", "w") as f:
    f.write("\n".join(l for l in logcat.splitlines() if "Kharcha" in l or PKG in l or "AndroidRuntime" in l))

log("\n## Result: %d passed, %d failed" % (passed, failed))
with open(OUT + "/report.md", "w") as f:
    f.write("\n".join(report))
