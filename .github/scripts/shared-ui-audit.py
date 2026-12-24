#!/usr/bin/env python3
"""Real ADB smoke: a disposable emulator with a freshly installed debug APK only."""
import argparse
import datetime as dt
import sqlite3
import json
import re
import subprocess
import struct
import zlib
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ALLOWED = {
    "full": "app.falseheat.openmemeband.debug",
    "nutrition": "app.falseheat.openmemeband.nutrition.debug",
}
ACTIVITY = "club.touchtech.openmemeband.MainActivity"
parser = argparse.ArgumentParser()
parser.add_argument("--package", required=True)
parser.add_argument("--edition", required=True, choices=ALLOWED)
parser.add_argument("--output", required=True, type=Path)
args = parser.parse_args()
assert args.package == ALLOWED[args.edition], "Only our debug package is allowed"
PACKAGE = args.package
OUT = args.output
OUT.mkdir(exist_ok=True, parents=True)
checks = []
serials = subprocess.check_output(["adb", "devices"], text=True).splitlines()[1:]
active = [line.split()[0] for line in serials if line.endswith("\tdevice")]
assert len(active) == 1 and active[0].startswith("emulator-"), "Never run on a physical phone"
ADB = ["adb", "-s", active[0]]

def adb(*cmd, timeout=30, check=True):
    # Retry only diagnostic reads (never replay a tap or edit after transport loss).
    read_only = cmd[:2] in (("exec-out", "screencap"), ("exec-out", "cat"),
                           ("shell", "dumpsys"), ("shell", "pidof"),
                           ("shell", "uiautomator"), ("shell", "wm"),
                           ("shell", "settings")) and not (
                               cmd[:2] == ("shell", "settings") and cmd[2:3] != ("get",)
                           ) and not (cmd[:2] == ("shell", "wm") and len(cmd) > 3)
    attempts = 3 if read_only and check else 1
    for attempt in range(attempts):
        try:
            return subprocess.run(ADB + list(cmd), capture_output=True, timeout=timeout, check=check)
        except subprocess.CalledProcessError:
            if attempt + 1 == attempts:
                raise
            time.sleep(1)
            subprocess.run(ADB + ["wait-for-device"], capture_output=True, timeout=12, check=True)

def shell(*cmd, timeout=30, check=True):
    return adb("shell", *cmd, timeout=timeout, check=check).stdout.decode(errors="replace").strip()

def dump():
    for _ in range(3):
        try:
            shell("uiautomator", "dump", "/sdcard/omb-audit.xml", timeout=15)
            raw = adb("exec-out", "cat", "/sdcard/omb-audit.xml").stdout
            tree = ET.fromstring(raw)
            (OUT / "last.xml").write_bytes(raw)
            return tree
        except (ET.ParseError, subprocess.SubprocessError):
            time.sleep(1)
    raise AssertionError("Could not obtain UI hierarchy")

def size():
    png = adb("exec-out", "screencap", "-p").stdout
    assert png[:8] == b"\x89PNG\r\n\x1a\n", "No screen image"
    return struct.unpack(">II", png[16:24])

def rotate(landscape):
    # Lock actual window-manager display rotation, not just the Settings value.
    shell("wm", "fixed-to-user-rotation", "enabled")
    shell("wm", "user-rotation", "lock", "1" if landscape else "0")
    deadline = time.monotonic() + 15
    while time.monotonic() < deadline:
        w, h = size()
        if (w > h) == landscape:
            time.sleep(.8)
            w, h = size()
            if (w > h) == landscape:
                return
        time.sleep(.5)
    raise AssertionError(f"Display failed to rotate: {size()}, landscape={landscape}")

def center(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.attrib["bounds"]))
    return (x1 + x2) // 2, (y1 + y2) // 2

def match(node, labels, field=False):
    a = node.attrib
    if a.get("package") != PACKAGE or a.get("enabled") == "false":
        return False
    if field and a.get("class") != "android.widget.EditText":
        return False
    # Compose exposes the label as a separate child View inside the real EditText.
    # This relationship was observed in the API 35 artifact, not guessed from coordinates.
    sources = node.iter("node") if field else (node,)
    values = {
        part.strip().casefold()
        for source in sources
        for key in ("text", "content-desc")
        for part in source.get(key, "").splitlines()
    }
    return any(label.casefold() in values for label in labels)

def swipe(direction, tree=None):
    w, h = size()
    tree = dump() if tree is None else tree
    # The visible Compose list may end well above the fixed validation/footer.
    # Start inside the largest vertical scroll region, not over that footer.
    regions = []
    for node in tree.iter("node"):
        if node.get("package") != PACKAGE or node.get("scrollable") != "true":
            continue
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
        if y2 - y1 >= max(100, h * .22) and x2 - x1 >= w * .40:
            regions.append((x1, y1, x2, y2))
    if regions:
        x1, top, x2, bottom = max(regions, key=lambda b: (b[2]-b[0])*(b[3]-b[1]))
        x = (x1 + x2) // 2
        y1, y2 = int(top + (bottom-top)*.80), int(top + (bottom-top)*.18)
    else:
        x = w // 2
        y1, y2 = int(h * .65), int(h * .30)
    if direction == "up":
        y1, y2 = y2, y1
    shell("input", "swipe", str(x), str(y1), str(x), str(y2), "450")
    time.sleep(.25)

def find(*labels, scroll=0, field=False, optional=False, seconds=12):
    deadline = time.monotonic() + seconds
    while True:
        tree = dump()
        nodes = [n for n in tree.iter("node") if match(n, labels, field)]
        if nodes:
            # Prefer a real accessible control to an unclickable heading.
            return max(nodes, key=lambda n: (n.attrib.get("clickable") == "true", center(n)[1]))
        if scroll:
            swipe("down" if scroll > 0 else "up", tree)
            scroll += -1 if scroll > 0 else 1
        elif time.monotonic() >= deadline:
            if optional:
                return None
            raise AssertionError(f"Visible UI control not found: {labels}")
        else:
            time.sleep(.5)

def tap(*labels, scroll=0, optional=False, seconds=12):
    n = find(*labels, scroll=scroll, optional=optional, seconds=seconds)
    if n is not None:
        x, y = center(n)
        shell("input", "tap", str(x), str(y))
        time.sleep(.5)
    return n is not None

def tap_row(title, detail_tokens, seconds=25, scroll=0):
    """Wait for a clickable result whose own row contains the name AND its metadata.
    Never tap an identical subtitle or the text in the search box."""
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        tree = dump()
        parents = {child: parent for parent in tree.iter("node") for child in list(parent)}
        for node in tree.iter("node"):
            if node.get("class") != "android.widget.TextView" or not match(node, (title,)):
                continue
            ancestor = node
            while ancestor in parents and ancestor.get("clickable") != "true":
                ancestor = parents[ancestor]
            if ancestor.get("clickable") != "true" or ancestor.get("enabled") == "false":
                continue
            if any(child.get("class") == "android.widget.EditText" for child in ancestor.iter("node")):
                continue
            row_text = " ".join(child.get("text", "") for child in ancestor.iter("node")).casefold()
            if not any(token.casefold() in row_text for token in detail_tokens):
                continue
            x, y = center(node)
            shell("input", "tap", str(x), str(y))
            time.sleep(.6)
            return
        if scroll:
            swipe("down" if scroll > 0 else "up", tree)
            scroll += -1 if scroll > 0 else 1
        time.sleep(.3)
    raise AssertionError(f"Clickable row with visible title and facts not found: {title} {detail_tokens}")

def assert_no_covered_tabs():
    tree = dump()
    for label in ("Nutrition", "Питание", "Workouts", "Спорт", "Trends", "Тренды"):
        assert not any(match(n, (label,)) for n in tree.iter("node")), f"Covered tab still exposed: {label}"

def fill(labels, value):
    n = find(*labels, scroll=5, field=True)
    x, y = center(n)
    shell("input", "tap", str(x), str(y))
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    # New form fields are empty; delete ordinary prefilled amounts safely.
    for _ in range(len(n.attrib.get("text", ""))):
        shell("input", "keyevent", "67")
    shell("input", "text", value)
    deadline = time.monotonic() + 8
    while True:
        matches = [node for node in dump().iter("node") if match(node, labels, field=True)]
        if any(node.get("text") == value for node in matches):
            break
        if time.monotonic() >= deadline:
            raise AssertionError(f"Text entry did not reach labeled field {labels}: {value!r}")
        time.sleep(.2)
    ime = shell("dumpsys", "input_method")
    if "mInputShown=true" in ime or "mIsInputViewShown=true" in ime or "mShowRequested=true" in ime:
        shell("input", "keyevent", "BACK")
    time.sleep(.3)

def seed_wearable_history():
    """Only our isolated full debug APK. Keep its previously logged synthetic data.
    Copy/checkpoint the actual app SQLite schema and add deterministic wearable rows."""
    assert args.edition == "full" and PACKAGE == ALLOWED["full"]
    shell("am", "force-stop", PACKAGE)
    assert not shell("pidof", PACKAGE, check=False)
    local = OUT / "audit-wearable.sqlite"
    for suffix in ("", "-wal"):
        result = adb("exec-out", "run-as", PACKAGE, "cat", "databases/health.db"+suffix, check=False)
        if suffix == "" or (result.returncode == 0 and result.stdout):
            assert result.returncode == 0 and result.stdout
            Path(str(local)+suffix).write_bytes(result.stdout)
    conn = sqlite3.connect(local)
    assert conn.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
    # All times in the emulator's local zone, not the real user's location.
    offset = shell("date", "+%z")
    tz = dt.timezone(dt.timedelta(minutes=(1 if offset[0] == "+" else -1)*(int(offset[1:3])*60+int(offset[3:5]))))
    now = dt.datetime.fromtimestamp(int(shell("date", "+%s")), tz)
    midnight = now.replace(hour=0, minute=0, second=0, microsecond=0)
    offset_min = int(now.utcoffset().total_seconds() // 60)
    for i in range(45, -1, -1):
        day = midnight - dt.timedelta(days=i)
        ts = int(day.timestamp())
        load = 25 + i % 4 * 5 if i > 0 else 90
        conn.execute("""INSERT OR REPLACE INTO summaries(ts,tz,steps,active_kcal,total_kcal,resting_hr,max_hr,min_hr,avg_hr,
            avg_stress,max_stress,min_stress,standing_mask,max_spo2,min_spo2,avg_spo2,vitality_total,vitality_today,
            load_day,load_week,load_level,recovery_hours,updated_at,vitality_low,vitality_medium,vitality_high)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            (ts,offset_min,6250+i%5*250,400,2100,61+i%4,125,52,72,37,72,20,255,99,94,97,96,12,
             load,240,4 if i == 0 else 2,12,ts+3600,6,4,2))
        end = min(int((day+dt.timedelta(hours=6)).timestamp()),int(now.timestamp())-120)
        start = end - 8*3600
        conn.execute("""INSERT OR REPLACE INTO sleep(start,end_ts,tz,deep_min,light_min,rem_min,awake_min,
             score,avg_hr,avg_spo2,is_nap,file,source) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)""",
             (start,end,offset_min,90,275,95,20,82,60,97,0,"synthetic-audit",3))
        cursor = start
        for stage,minutes in ((1,55),(2,90),(1,100),(3,95),(1,120),(0,20)):
            finish = cursor+minutes*60
            conn.execute("INSERT OR REPLACE INTO sleep_stages(session,start,end_ts,stage) VALUES(?,?,?,?)",(start,cursor,finish,stage))
            cursor=finish
        conn.execute("INSERT OR REPLACE INTO hrv(start,end_ts,tz,rmssd,windows,used,file) VALUES(?,?,?,?,?,?,?)",
             (start,end,offset_min,32.0 if i == 0 else 51.0+i%5,12,12,"synthetic-audit"))
    conn.execute("INSERT OR REPLACE INTO vo2max(ts,value,level) VALUES(?,?,?)",(int(now.timestamp())-1800,42,3))
    conn.commit()
    conn.execute("PRAGMA wal_checkpoint(TRUNCATE)")
    conn.execute("PRAGMA journal_mode=DELETE")
    assert conn.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
    conn.close()
    # Device run-as writes to its own sandbox; never use root or real-phone data.
    shell("run-as",PACKAGE,"rm","-f","databases/health.db-wal","databases/health.db-shm")
    subprocess.run(ADB+["shell","-T",f"run-as {PACKAGE} sh -c 'cat > databases/health.db'"],
                   input=local.read_bytes(),check=True,capture_output=True,timeout=60)
    assert adb("exec-out","run-as",PACKAGE,"cat","databases/health.db").stdout == local.read_bytes()
    # This file is a disposable synthetic fixture, not a release artifact.
    local.unlink()
    for suffix in ("-wal","-shm"):
        Path(str(local)+suffix).unlink(missing_ok=True)

def synthetic_meal_photo():
    # A disposable, non-personal colour grid, never a user photo.
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag+data)&0xffffffff)
    w, h = 96, 72
    pixels = b"".join(b"\x00" + bytes([90, 160, 210]) * w for _ in range(h))
    path = OUT / "OMB_Audit_Meal.png"
    path.write_bytes(b"\x89PNG\r\n\x1a\n" +
                     chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) +
                     chunk(b"tEXt", b"Comment\0OMB_SYNTHETIC_METADATA") +
                     chunk(b"IDAT", zlib.compress(pixels)) + chunk(b"IEND", b""))
    shell("mkdir", "-p", "/sdcard/Pictures")
    adb("push", str(path), "/sdcard/Pictures/OMB_Audit_Meal.png")
    shell("am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
          "-d", "file:///sdcard/Pictures/OMB_Audit_Meal.png")
    time.sleep(2)

def pick_synthetic_photo():
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline:
        tree = dump()
        # Allow only the system photo picker on this isolated emulator, and only its single
        # thumbnail or a document explicitly labelled with our synthetic filename.
        candidates = []
        for n in tree.iter("node"):
            a = n.attrib
            pkg = a.get("package", "")
            if pkg not in ("com.google.android.providers.media.module", "com.android.providers.media.module",
                           "com.google.android.documentsui", "com.android.documentsui"):
                continue
            desc = (a.get("content-desc", "") + " " + a.get("text", "")).lower()
            rid = a.get("resource-id", "").lower()
            if "omb_audit_meal" in desc or ("thumbnail" in rid and a.get("clickable") == "true") or (
                "photo taken" in desc and a.get("clickable") == "true"
            ):
                candidates.append(n)
        if len(candidates) == 1:
            x, y = center(candidates[0])
            shell("input", "tap", str(x), str(y))
            time.sleep(.8)
            return
        time.sleep(.5)
    raise AssertionError("Synthetic photo was not uniquely available in system picker")

def stored_meal_photo():
    files = shell("run-as", PACKAGE, "ls", "no_backup/meal-photos").splitlines()
    jpgs = [f for f in files if f.endswith(".jpg")]
    assert len(jpgs) == 1 and re.fullmatch(r"\d+-BREAKFAST\.jpg", jpgs[0]), files
    data = adb("exec-out", "run-as", PACKAGE, "cat", "no_backup/meal-photos/"+jpgs[0]).stdout
    assert data.startswith(b"\xff\xd8") and data.endswith(b"\xff\xd9") and b"OMB_SYNTHETIC_METADATA" not in data
    return data

def shopping():
    tap("Shopping", "Покупки", "Shopping list", "Список покупок", scroll=5)
    find("What to buy", "Что купить", field=True)

def shopping_checkbox(expected):
    deadline = time.monotonic() + 15
    while time.monotonic() < deadline:
        matches = [n for n in dump().iter("node")
                   if n.attrib.get("package") == PACKAGE
                   and n.attrib.get("class") == "android.widget.CheckBox"
                   and n.attrib.get("checked") == str(expected).lower()
                   and n.attrib.get("enabled") == "true"]
        if len(matches) == 1:
            return matches[0]
        if len(matches) > 1:
            raise AssertionError("Expected exactly one synthetic shopping item")
        time.sleep(.5)
    raise AssertionError(f"Shopping checkbox not found with checked={expected}")

def save_step(label):
    (OUT / f"{label}.png").write_bytes(adb("exec-out", "screencap", "-p").stdout)
    tree = dump()
    (OUT / f"{label}.xml").write_bytes(ET.tostring(tree, encoding="utf-8"))
    assert shell("pidof", PACKAGE), f"No live app process after {label}"
    checks.append(label)
    print("PASS", label, flush=True)

def back():
    shell("input", "keyevent", "BACK")
    time.sleep(.6)

def tap_prefix(*labels, seconds=15):
    until = time.monotonic() + seconds
    while time.monotonic() < until:
        for node in dump().iter("node"):
            a=node.attrib
            if a.get("package")==PACKAGE and a.get("enabled")!="false" and any(
                a.get(k,"").casefold().startswith(prefix.casefold()) for k in ("text","content-desc") for prefix in labels
            ):
                x,y=center(node); shell("input","tap",str(x),str(y)); time.sleep(.6); return
        time.sleep(.4)
    raise AssertionError(f"Missing visible prefix control {labels}")

def launch():
    result = shell("am", "start", "-W", "-n", f"{PACKAGE}/{ACTIVITY}")
    assert "Status: ok" in result and "Error:" not in result, result
    assert shell("pidof", PACKAGE), "App did not launch"

NUT = ("Nutrition", "Питание")
BREAKFAST = ("Breakfast", "Завтрак")
NAME = ("Name", "Название")
SAVE = ("Save", "Сохранить")
ADD = ("Add", "Добавить")
TEST_PRODUCT = "OMB_Audit_Oats"

def nutrition():
    tap(*NUT)
    find("Diary", "Дневник", "Set up my profile", "Настроить профиль",
         "Recipes", "Рецепты", "Breakfast", "Завтрак", scroll=4)
    # Journey starts at top after checking an actual nutrition-only element.
    for _ in range(4):
        swipe("up")

def breakfast():
    tap(*BREAKFAST, scroll=6)
    find("Add food", "Добавить продукт", "Copy meal", "Копировать приём пищи", "Copy meal", scroll=2)

try:
    # Disable all network paths before launching: no product API lookup, links, or sync.
    shell("svc", "wifi", "disable")
    shell("svc", "data", "disable")
    shell("cmd", "connectivity", "airplane-mode", "enable")
    assert shell("settings", "get", "global", "airplane_mode_on") == "1"
    assert shell("settings", "get", "global", "wifi_on") == "0"
    shell("svc", "bluetooth", "disable", check=False)
    shell("wm", "size", "720x1280")
    shell("wm", "density", "320")  # 360 dp
    shell("settings", "put", "system", "font_scale", "1.15")
    shell("settings", "put", "system", "accelerometer_rotation", "0")
    rotate(False)
    adb("logcat", "-c")
    launch()
    if args.edition == "full":
        # Depending on app initialization the first activity is the Today shell
        # (verified in the full emulator artifact), or a setup screen.
        if find(*NUT, seconds=4, optional=True) is None:
            tap("Continue without a band", "Без браслета", scroll=5)
        find("Today", "Сегодня")
        find(*NUT)
    nutrition()
    save_step("fresh_offline_nutrition_360dp")
    tap("Previous week", "Предыдущая неделя")
    find("Next week", "Следующая неделя")
    save_step("diary_previous_week")
    tap("Next week", "Следующая неделя")
    save_step("diary_current_week")
    tap_prefix("Choose date:", "Выбрать дату:")
    save_step("diary_date_picker")
    tap("Cancel", "Отмена")
    nutrition()
    # The water counter must not occupy a full card until explicitly expanded.
    water_labels = ("Water", "Вода")
    water_quick = ("+250 ml", "+250 мл")
    find(*water_labels, scroll=4)
    assert not any(match(n, water_quick) for n in dump().iter("node")), "Water controls visible while collapsed"
    save_step("water_collapsed")
    tap(*water_labels)
    find(*water_quick, scroll=3)
    save_step("water_expanded")
    tap(*water_quick)
    find(*water_labels, scroll=-3)
    find("250 ml", "250 мл", seconds=15)
    tap(*water_labels)
    assert not any(match(n, water_quick) for n in dump().iter("node")), "Water controls remain expanded"
    save_step("water_recollapsed")
    nutrition()
    tap("Set up my profile", "Настроить профиль", "Заполнить профиль", scroll=3)
    find("What is your weight goal?", "Какая у вас цель?", "Your plan", "Ваш план")
    save_step("profile_questionnaire")
    shell("input", "keyevent", "BACK")
    nutrition()
    breakfast()
    save_step("breakfast_empty")
    tap("Add", "Add food", "Добавить продукт", "Добавить", scroll=3)
    tap("New product", "Новый продукт")
    find("Product details", "Данные продукта", "Название", "Name")
    save_step("product_editor")
    if args.edition == "nutrition":
        tap("Scan nutrition label", "Распознать этикетку", scroll=3)
        find("Works offline. The image is not saved or sent anywhere.",
             "Работает без интернета. Снимок не сохраняется и не отправляется.", scroll=3)
        save_step("ocr_camera_entry")
        tap("Cancel", "Отмена", scroll=3)
        find("New product", "Новый продукт", seconds=15)
        save_step("ocr_cancel_returns_to_editor")
    find("Enter a product name", "Введите название продукта")
    fill(NAME, "OMB_Discard_Me")
    back()
    find("Discard changes?", "Discard unsaved changes?", "Отменить изменения?")
    save_step("product_discard_confirmation")
    tap("Continue", "Continue editing", "Продолжить редактирование")
    fill(NAME, TEST_PRODUCT)
    fill(("Calories", "Калории"), "350")
    fill(("Protein", "Белки"), "12")
    fill(("Fat", "Жиры"), "6")
    fill(("Carbs", "Углеводы"), "62")
    save_step("product_editor_fields")
    tap(*SAVE, scroll=5)
    find("Amount", "Количество", "Порция")
    save_step("product_portion")
    tap(*ADD)
    find(TEST_PRODUCT, scroll=5)
    save_step("meal_entry_visible")
    if args.edition == "nutrition":
        synthetic_meal_photo()
        tap("Add photo", "Добавить фото", scroll=3)
        find("Stored only on this phone. Not included in backups, meal copies or family sharing.")
        save_step("meal_photo_privacy")
        tap("Choose from gallery", "Выбрать из галереи")
        pick_synthetic_photo()
        find("Change photo", "Изменить фото", scroll=3, seconds=20)
        original_photo = stored_meal_photo()
        save_step("meal_photo_added")
    # Recovery after process death is meaningful: assert the same synthetic meal row.
    shell("am", "force-stop", PACKAGE)
    launch()
    nutrition()
    breakfast()
    find(TEST_PRODUCT, scroll=4)
    save_step("meal_persisted_after_restart")
    if args.edition == "nutrition":
        find("Change photo", "Изменить фото", scroll=3)
        assert stored_meal_photo() == original_photo
        save_step("meal_photo_persisted")
        tap("Change photo", "Изменить фото")
        tap("Choose from gallery", "Выбрать из галереи")
        back()
        find("Change photo", "Изменить фото", scroll=3)
        assert stored_meal_photo() == original_photo
        save_step("meal_photo_replacement_cancelled")
        tap("Change photo", "Изменить фото")
        tap("Delete photo", "Удалить фото")
        find("Delete this meal photo?", "Удалить фото приёма пищи?")
        tap("Cancel", "Отмена")
        find("Change photo", "Изменить фото", scroll=3)
        assert stored_meal_photo() == original_photo
        save_step("meal_photo_delete_cancelled")
        tap("Change photo", "Изменить фото")
        tap("Delete photo", "Удалить фото")
        find("Delete this meal photo?", "Удалить фото приёма пищи?")
        tap("Delete photo", "Удалить фото")
        find("Add photo", "Добавить фото", scroll=3)
        assert not shell("run-as", PACKAGE, "ls", "no_backup/meal-photos").strip()
        save_step("meal_photo_deleted")
        tap("Add", "Add food", "Добавить", "Добавить продукт", scroll=3)
        tap("Enter macros", "Ввести КБЖУ", scroll=3)
        find("Quick nutrition entry", "Быстрая запись КБЖУ")
        fill(NAME, "OMB_Audit_Quick")
        fill(("Actual portion weight, g", "Вес порции, г"), "100")
        fill(("Calories", "Калории"), "100")
        fill(("Protein", "Белки"), "10")
        fill(("Fat", "Жиры"), "0")
        fill(("Carbs", "Углеводы"), "15")
        save_step("quick_macro_fields")
        tap(*ADD, scroll=3)
        find("OMB_Audit_Quick", scroll=4)
        save_step("quick_macro_saved")
        tap("Copy meal", "Копировать приём пищи", scroll=5)
        tap("Copy from here", "Копировать отсюда", scroll=3)
        tap("Lunch", "Обед", scroll=4)
        find("Food and amounts", "Продукты и количество", "Что перенести?", scroll=5)
        save_step("copy_meal_preview")
        tap("Copy selected", "Копировать выбранное", scroll=4)
        find(TEST_PRODUCT, scroll=4)
        find("OMB_Audit_Quick", scroll=4)
        save_step("meal_copy_lunch_saved")
        back()
        nutrition()
        breakfast()
        find(TEST_PRODUCT, scroll=4)
    # Resize/rotate, retain visible UI and process; no assumptions about scroll position.
    rotate(True)
    time.sleep(2)
    find(TEST_PRODUCT, "Breakfast", "Завтрак", "Nutrition", "Питание", scroll=3)
    save_step("landscape")
    rotate(False)
    time.sleep(2)
    shell("input", "keyevent", "BACK")
    nutrition()
    if args.edition == "nutrition":
        tap("Weight", "Вес")
    else:
        tap("Today", "Сегодня")
        tap("Weight", "Вес", "Weight and body composition", "Вес и состав тела", scroll=8)
    tap("Add measurement", "Добавить измерение", scroll=5)
    tap("Enter manually", "Ввести вручную", "Вручную")
    fill(("Weight (kg)", "Вес (кг)"), "80.5")
    tap(*SAVE)
    find("80.5 kg", "80,5 кг", "80,5", "80.5", scroll=5)
    save_step("manual_weight_saved")
    if args.edition == "nutrition":
        tap("Profile", "Профиль")
        find("Profile", "Профиль")
        save_step("profile_tab")
    else:
        shell("input", "keyevent", "BACK")
    nutrition()
    # Handwritten shopping checklist: exercise actual local state, not the removed meal planner.
    # This is a synthetic item, never a real order or external action.
    shopping()
    find("Write down what you need to buy.", "Запишите, что нужно купить.")
    fill(("What to buy", "Что купить"), "OMB_Audit_Milk")
    fill(("Amount (optional)", "Количество (необязательно)"), "2")
    tap(*ADD)
    find("OMB_Audit_Milk", scroll=4)
    find("To buy", "Купить")
    x, y = center(shopping_checkbox(False))
    shell("input", "tap", str(x), str(y))
    find("Bought", "Куплено")
    shopping_checkbox(True)
    save_step("shopping_item_checked")
    shell("am", "force-stop", PACKAGE)
    launch()
    nutrition()
    shopping()
    find("OMB_Audit_Milk", scroll=3)
    find("Bought", "Куплено")
    shopping_checkbox(True)
    save_step("shopping_item_persisted_after_restart")
    tap("OMB_Audit_Milk")
    find("Edit item", "Изменить покупку")
    fill(("What to buy", "Что купить"), "OMB_Audit_Edited")
    fill(("Amount (optional)", "Количество (необязательно)"), "3")
    tap(*SAVE)
    find("OMB_Audit_Edited", scroll=3)
    shopping_checkbox(True)
    save_step("shopping_item_edited")
    tap("OMB_Audit_Edited")
    tap("Delete", "Удалить", scroll=4)
    find("Write down what you need to buy.", "Запишите, что нужно купить.")
    save_step("shopping_item_deleted")
    back()
    nutrition()
    tap("Recipes", "Рецепты", scroll=4)
    tap("New recipe", "Новый рецепт", scroll=3)
    fill(NAME, "OMB_Audit_Recipe")
    fill(("Ingredient", "Ингредиент"), TEST_PRODUCT)
    fill(("Grams", "Граммы"), "100")
    save_step("recipe_edit_valid")
    tap(*SAVE, scroll=5)
    find("Prepare", "Приготовить", scroll=5)
    save_step("recipe_saved")
    tap("Prepare", "Приготовить", scroll=5)
    find(TEST_PRODUCT, scroll=4)
    save_step("recipe_prepare_ingredient")
    tap_row(TEST_PRODUCT, ("Choose product", "Выбрать продукт"))
    find("Choose product", "Выбрать продукт", seconds=15)
    assert_no_covered_tabs()
    field = ("Find food", "Поиск")
    # Real offline barcode lookup from the bundled SQLite snapshot, then a different
    # query entered in two immediate keyboard events; no remote transport enabled.
    fill(field, "4610093675007")
    deadline = time.monotonic() + 25
    while True:
        tree = dump()
        if any(n.get("class") == "android.widget.TextView" and "4610093675007" in n.get("text", "")
               for n in tree.iter("node")):
            break
        if time.monotonic() >= deadline:
            raise AssertionError("Offline bundled barcode result not visible")
        time.sleep(.5)
    save_step("product_offline_barcode")
    tap("Clear search", "Очистить поиск", scroll=-3)
    n = find(*field, field=True)
    x, y = center(n)
    shell("input", "tap", str(x), str(y))
    shell("input", "text", "OMB_Audit_O")
    shell("input", "text", "ats")
    n = find(*field, field=True)
    assert n.get("text") == TEST_PRODUCT, n.attrib
    ime = shell("dumpsys", "input_method")
    if "mInputShown=true" in ime or "mIsInputViewShown=true" in ime or "mShowRequested=true" in ime:
        back()
    find(TEST_PRODUCT, scroll=4)
    assert not any(n.get("class") == "android.widget.TextView" and "4610093675007" in n.get("text", "")
                   for n in dump().iter("node")), "Previous barcode result persisted after query change"
    save_step("product_rapid_input_latest_query")
    tap_row(TEST_PRODUCT, ("350", "kcal", "ккал"))
    find("Actual ingredient", "Фактический ингредиент", seconds=18)
    save_step("recipe_saved_product_selected")
    tap("Done", "Готово", scroll=4)
    find("Ingredients selected: 1 of 1", "Продукты выбраны: 1 из 1", scroll=-4)
    save_step("recipe_ingredient_confirmed")
    tap("Next · finished weight", "Next · dish weight", "Далее · вес блюда", scroll=5)
    fill(("Dish name", "Название блюда"), "OMB_Audit_Batch")
    fill(("Cooked weight, g", "Cooked weight (g)", "Вес готового блюда, г"), "95")
    save_step("prepared_dish_yield")
    tap("Save prepared dish", "Save dish", "Сохранить блюдо", scroll=4)
    find("OMB_Audit_Batch", scroll=5)
    find("95 g", "95 г", scroll=-4)
    save_step("prepared_dish_saved")
    if args.edition == "nutrition":
        tap("Deduct", "Списать", scroll=4)
        find("Available: 95 g", "Доступно: 95 г")
        fill(("Grams", "Граммы"), "20")
        tap("Remove from stock", "Списать из остатка", "Списать", scroll=3)
        find("75 g", "75 г", scroll=-4)
        save_step("prepared_dish_deduct_persisted")
        tap("Log a portion", "Записать порцию", scroll=-4)
        fill(("Grams", "Граммы"), "25")
        save_step("prepared_dish_portion_preview")
        tap(*ADD, scroll=4)
        find("OMB_Audit_Batch", scroll=5)
        save_step("prepared_dish_portion_logged")
        back()
        nutrition()
        tap("Dishes", "Блюда", "Prepared dishes", "Ready dishes", "Готовые блюда", scroll=4)
        tap_row("OMB_Audit_Batch", ("50 g", "50 г"))
        find("50 g", "50 г", scroll=-4)
        save_step("prepared_dish_stock_after_diary")
    back()
    back()
    nutrition()
    tap("Dishes", "Блюда", "Prepared dishes", "Ready dishes", "Готовые блюда", scroll=4)
    save_step("prepared_stock")
    back()
    nutrition()
    tap("Import nutrition data", "Import nutrition", "Импорт питания", scroll=5)
    find("Scan QR code", "Scan QR", "Сканировать QR", "Paste link", "Вставить ссылку", scroll=4)
    save_step("share_import_entry")
    back()
    if args.edition == "nutrition":
        nutrition()
        tap("Profile", "Профиль")
        tap("Family", "Семья", scroll=6)
        find("Create a family", "Create family", "Создать семью")
        find("Join a family", "Join", "Присоединиться")
        save_step("family_setup")
        back()
        find("Theme", "Тема", scroll=8)
        save_step("nutrition_settings")
        tap("Data & backups", "Data and backups", "Данные и копии", scroll=5)
        save_step("backup_entry")
        back()
        tap("Workouts", "Спорт")
        find("Free workout", "Свободная тренировка", scroll=4)
        find("Programs", "Программы", scroll=3)
        save_step("training_root")
        tap("Programs", "Программы")
        find("New program", "Новая программа", scroll=3)
        save_step("training_programs")
        back()
        tap("Memberships", "Абонементы", scroll=-3)
        find("Add membership", "Добавить абонемент", scroll=3)
        save_step("training_membership_entry")
        back()
        tap("Free workout", "Свободная тренировка", scroll=3)
        find("Add exercises", "Добавить упражнения")
        find("Exercise name", "Название упражнения", field=True)
        save_step("training_phone_active_quick_exercise")
        exercise_field = find("Exercise name", "Название упражнения", field=True)
        x,y=center(exercise_field)
        shell("input", "tap", str(x), str(y))
        shell("input", "text", "lat%spul")
        shell("input", "text", "ldown")
        n = find("Exercise name", "Название упражнения", field=True)
        assert n.get("text") == "lat pulldown", n.attrib
        ime = shell("dumpsys", "input_method")
        if "mInputShown=true" in ime or "mIsInputViewShown=true" in ime or "mShowRequested=true" in ime:
            back()
        tap_row("Lat pulldown", ("Back", "Weight and reps", "Lat pulldown"), scroll=4)
        n = find("Exercise name", "Название упражнения", field=True, scroll=-3)
        assert n.get("text") == "Lat pulldown", n.attrib
        save_step("training_search_select_known")
        fill(("Weight (kg)", "Вес (кг)"), "15")
        fill(("Reps", "Повторы"), "12")
        tap("Add selected", "Добавить выбранное", scroll=4)
        find("Lat pulldown", scroll=5)
        tap("Technique", "Lat pulldown", scroll=-4)
        find("Illustration", "Иллюстрация", scroll=3)
        find("Play", "Воспроизвести", scroll=3)
        save_step("training_in_place_technique")
        back()
        find("Lat pulldown", scroll=4)
        save_step("training_technique_preserves_draft")
        tap("Actions", "Действия")
        # A populated workout first opens its action sheet (observed on API35).
        # Select the actual destructive action before testing the confirmation.
        if find("Discard this unfinished workout?", "Удалить незавершённую тренировку?", "Удалить черновик тренировки?", optional=True, seconds=2) is None:
            tap("Discard draft", "Удалить черновик", scroll=3)
        find("Discard this unfinished workout?", "Удалить незавершённую тренировку?", "Удалить черновик тренировки?", scroll=3)
        save_step("training_discard_confirmation")
        tap("Discard draft", "Удалить черновик", scroll=3)
        # Discard navigates directly to the workouts root. An extra Back leaves the app.
        find("Free workout", "Свободная тренировка", scroll=3)
        save_step("training_discard_returns_to_root")
        nutrition()
        # Complete a synthetic adult maintenance profile. The earlier journey already logged
        # 80.5 kg; verify the wizard reuses that reading instead of creating a second history.
        tap("Set up my profile", "Настроить профиль", scroll=3)
        tap("Maintain weight", "Поддерживать вес")
        tap("Continue", "Продолжить")
        tap("Female", "Женский")
        tap("Continue", "Продолжить")
        fill(("Day", "День"), "15")
        fill(("Month", "Месяц"), "6")
        fill(("Year", "Год"), "1995")
        save_step("profile_birth_completed")
        tap("Continue", "Продолжить")
        fill(("Height (cm)", "Рост (см)"), "170")
        tap("Continue", "Продолжить")
        find("Your existing weight", "Текущий сохранённый вес", "Ваш текущий вес")
        save_step("profile_existing_weight_reused")
        tap("Continue", "Продолжить")
        tap("Sedentary", "Малоподвижная")
        tap("Continue", "Продолжить")
        tap("Balanced", "Сбалансированная")
        tap("Continue", "Продолжить")
        find("Estimated nutrition for this plan", "Расчёт питания по этому плану", scroll=3)
        save_step("profile_estimated_plan_preview")
        tap("Save my plan", "Сохранить мой план", scroll=3)
        nutrition()
        find("Remaining", "Осталось", scroll=3)
        save_step("profile_goal_integrated_diary")
        shell("am", "force-stop", PACKAGE)
        launch()
        nutrition()
        find("Remaining", "Осталось", scroll=3)
        save_step("profile_goal_survived_restart")
        # A second device configuration tests large Russian labels, dark and narrow screen;
        # use system level flags and verify via API dump, independently of the first portrait pass.
        shell("settings", "put", "system", "font_scale", "1.5")
        shell("wm", "size", "640x1280")
        shell("cmd", "uimode", "night", "yes")
        shell("cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", "ru-RU")
        assert "ru-RU" in shell("cmd", "locale", "get-app-locales", PACKAGE, "--user", "0"), "Russian locale not applied"
        shell("am", "force-stop", PACKAGE)
        launch()
        nutrition()
        find("Питание")
        save_step("narrow_large_font_dark_diary")
        find("Дневник", scroll=4)
        assert not any(match(n, ("Продукты",)) for n in dump().iter("node"))
        save_step("narrow_diary_unified_header")
        tap("Вес")
        find("ИМТ 27,9", scroll=8, seconds=25)
        find("Выше диапазона", scroll=1)
        find("Ориентир для взрослых: 18,5–менее 25", scroll=3)
        save_step("narrow_compact_bmi")
        tap("О показателе: Анализ тела", scroll=-4)
        find("ИМТ рассчитывают по росту и весу. Он не показывает жир и мышцы, не определяет идеальный вес и не ставит диагноз.", scroll=3)
        save_step("bmi_detail_optional")
        tap("ОК", "OK")
        nutrition()
        tap("Previous week", "Предыдущая неделя")
        tap("Next week", "Следующая неделя")
        breakfast()
        # Opening a previously visited meal retains its scroll position, including the
        # lower rows seen in the narrow 1.5x-font run. Look upward first for the saved item.
        if find(TEST_PRODUCT, scroll=-5, optional=True, seconds=4) is None:
            find(TEST_PRODUCT, scroll=5)
        save_step("narrow_large_font_dark_meal")
        tap("Add", "Добавить", "Add food", "Добавить продукт", scroll=3)
        save_step("narrow_large_font_dark_picker")
        tap("New product", "Новый продукт", scroll=2)
        save_step("narrow_large_font_dark_editor")
        rotate(True)
        time.sleep(2)
        find("New product", "Новый продукт", "Name", "Название", scroll=3)
        save_step("narrow_large_font_landscape_editor")
        field = find(*NAME, field=True, scroll=3)
        x, y = center(field)
        shell("input", "tap", str(x), str(y))
        shell("input", "text", "OMB_Audit_Landscape")
        # The focus must actually be visible above the keyboard, not just retain text while covered.
        visible_input = find(*NAME, field=True, seconds=10)
        assert visible_input.get("text") == "OMB_Audit_Landscape", visible_input.attrib
        w, h = size()
        assert w > h, f"Keyboard changed orientation: {w}x{h}"
        assert center(visible_input)[1] < h * .38, visible_input.attrib
        save_step("landscape_keyboard_input")
        ime = shell("dumpsys", "input_method")
        if "mInputShown=true" in ime or "mIsInputViewShown=true" in ime or "mShowRequested=true" in ime:
            shell("input", "keyevent", "BACK")
        rotate(False)
        time.sleep(2)
        field = find(*NAME, field=True, scroll=-4)
        assert field.get("text") == "OMB_Audit_Landscape", f"Landscape draft did not survive rotation: {field.get('text')}"
        fill(("Calories", "Калории"), "80")
        fill(("Protein", "Белки"), "5")
        fill(("Fat", "Жиры"), "0")
        fill(("Carbs", "Углеводы"), "15")
        save_step("narrow_russian_editor_valid")
        tap(*SAVE, scroll=5)
        find("Amount", "Количество", "Порция")
        tap(*ADD, scroll=3)
        find("OMB_Audit_Landscape", scroll=5)
        save_step("landscape_product_logged_in_diary")
        back()
        nutrition()
    else:
        nutrition()
        seed_wearable_history()
        shell("settings", "put", "system", "font_scale", "1.5")
        shell("wm", "size", "640x1280")
        shell("cmd", "uimode", "night", "yes")
        shell("cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", "ru-RU")
        launch()
        tap("Сегодня")
        find("Готовность", scroll=10, seconds=25)
        save_step("full_narrow_home_readiness")
        tap("Динамика")
        find("Нагрузка · 7 дней", scroll=20, seconds=30)
        find("Очень высокая", scroll=2)
        save_step("full_narrow_training_load_status")
        tap("О показателе: Тренировочная нагрузка", scroll=-4)
        find("Нагрузка за 7 дней. Браслет учитывает пульс и длительность тренировок.", scroll=3)
        save_step("full_narrow_training_load_help")
        tap("ОК", "OK")
        find("Форма", scroll=6)
        save_step("full_narrow_form")
        find("Ночная ВСР", scroll=8)
        find("Ниже обычной", scroll=2)
        save_step("full_narrow_hrv_status")
        tap("О показателе: Ночная ВСР", scroll=-4)
        find("ВСР (RMSSD) — разница интервалов между ударами сердца во сне. Браслет оценивает её в миллисекундах.", scroll=3)
        save_step("full_narrow_hrv_help")
        tap("ОК", "OK")
        find("Восстановление", scroll=8)
        save_step("full_narrow_recovery")
        nutrition()
    # Monkey is bounded to our package and emits no system keys; external activities forbidden.
    # Run last because randomized edits may change the disposable synthetic dataset.
    monkey = adb("shell", "monkey", "-p", PACKAGE, "--pct-touch", "80",
                 "--pct-motion", "20", "--pct-nav", "0", "--pct-majornav", "0",
                 "--pct-syskeys", "0", "--pct-appswitch", "0", "--pct-anyevent", "0",
                 "-s", "20261223", "--throttle", "120",
                 "80", timeout=60, check=False)
    output = monkey.stdout.decode(errors="replace") + monkey.stderr.decode(errors="replace")
    (OUT / "monkey.txt").write_text(output)
    assert monkey.returncode == 0 and "Events injected: 80" in output and "CRASH:" not in output and "ANR" not in output, output
    launch()
    save_step("bounded_monkey_survived")
except Exception:
    # Expose compact synthetic semantics in the GitHub job log as well as artifacts,
    # including descendants of EditText for diagnosing unsupported selectors.
    try:
        (OUT / "failure.png").write_bytes(adb("exec-out", "screencap", "-p").stdout)
        tree = dump()
        for node in tree.iter("node"):
            a = node.attrib
            if a.get("text") or a.get("content-desc") or a.get("class") in ("android.widget.EditText", "android.widget.CheckBox"):
                print("UI", {key: a.get(key) for key in ("class", "text", "content-desc", "bounds", "checked", "enabled")}, flush=True)
    except Exception as diagnostic_error:
        print("Diagnostic capture failed:", diagnostic_error, flush=True)
    raise
finally:
    logs = adb("logcat", "-d", "-v", "threadtime", timeout=30, check=False).stdout.decode(errors="replace")
    (OUT / "logcat.txt").write_text(logs)
    (OUT / "checks.json").write_text(json.dumps(checks, indent=2))
    fatal = [line for line in logs.splitlines() if
             ("ANR in " + PACKAGE in line or "Process: " + PACKAGE + "," in line or
              ("Fatal signal" in line and PACKAGE in line))]
    assert not fatal, "App fatal/ANR log entries: " + repr(fatal)
