#!/usr/bin/env python3
"""Real ADB smoke: a disposable emulator with a disposable emulator, isolated test APK only."""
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
    "nutrition": "app.falseheat.openmemeband.nutrition",
}
ACTIVITY = "club.touchtech.openmemeband.MainActivity"
parser = argparse.ArgumentParser()
parser.add_argument("--package", required=True)
parser.add_argument("--edition", required=True, choices=ALLOWED)
parser.add_argument("--output", required=True, type=Path)
args = parser.parse_args()
assert args.package == ALLOWED[args.edition], "Only our test packages are allowed"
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


def assert_selected(label):
    tree = dump()
    parents = {child:parent for parent in tree.iter("node") for child in list(parent)}
    for node in tree.iter("node"):
        if not match(node,(label,)): continue
        while node is not None:
            if node.get("selected") == "true" or node.get("checked") == "true":
                return
            node = parents.get(node)
    raise AssertionError(f"Not selected: {label}")

def next_enabled(label):
    tree=dump()
    parents={child:parent for parent in tree.iter("node") for child in list(parent)}
    nodes=[n for n in tree.iter("node") if n.get("content-desc")==label]
    assert nodes, f"Missing next-week button {label}"
    for node in nodes:
        chain=[node]
        while node in parents:
            node=parents[node]
            chain.append(node)
            if node.get("clickable")=="true" or node.get("enabled")=="false":break
        if not any(n.get("enabled")=="false" for n in chain):
            if any(n.get("clickable")=="true" for n in chain):return True
    return False

def calendar_ru():
    find("Предыдущая неделя",scroll=-5)
    assert not next_enabled("Следующая неделя")
    values=" ".join(n.get("text","")+" "+n.get("content-desc","") for n in dump().iter("node"))
    assert all(day in values.split() for day in ("ПН","ВТ","СР","ЧТ","ПТ","СБ","ВС")), values
    tap("Предыдущая неделя")
    assert next_enabled("Следующая неделя")
    save_step("week_back_ru")
    tap("Следующая неделя")
    assert not next_enabled("Следующая неделя")
    save_step("current_week_ru")
    tap_prefix("Выбрать дату:")
    save_step("date_picker_ru")
    back()

try:
    shell("svc","wifi","disable")
    shell("svc","data","disable")
    shell("cmd","connectivity","airplane-mode","enable",check=False)
    shell("wm","size","800x1440")
    shell("wm","density","320")
    shell("settings","put","system","font_scale","1.0")
    shell("cmd","locale","set-app-locales",PACKAGE,"--user","0","--locales","en-US")
    launch()
    time.sleep(2)
    nutrition()
    recipes=find("Recipes",scroll=-4)
    dishes=find("Dishes")
    shopping=find("Shopping")
    summary=find("Daily nutrition",scroll=1)
    assert max(center(x)[1] for x in (recipes,dishes,shopping)) < center(summary)[1]
    save_step("compact_pills")
    for chip,page in (("Recipes","Recipes"),("Dishes","Prepared dishes"),("Shopping","Shopping list")):
        tap(chip,scroll=-4)
        find(page)
        save_step("route_"+chip.lower())
        back()
    find("Diary",scroll=5)
    current=dump()
    assert not any(match(n,("Products","Meal plan")) for n in current.iter("node"))
    for meal in ("Breakfast","Lunch","Dinner","Snack"):
        find(meal,scroll=5)
    current=dump()
    assert not any(match(n,("Snack 2","Snack 3","Meal plan")) for n in current.iter("node"))
    save_step("four_meals")
    tap("Breakfast",scroll=-5)
    tap("Add food","Add",scroll=4)
    find("Manage products",scroll=-4)
    tap("Manage products")
    find("Products")
    save_step("product_management")
    # Product library is a nested panel. Exercise the visible toolbar rather than
    # sending Android Back repeatedly, which can close the activity after leaving a route.
    for _ in range(3):
        if not tap("Back",optional=True,seconds=2): break
    # Start independent profile/calendar journey from a known fresh root.
    shell("am","force-stop",PACKAGE)
    launch()
    time.sleep(2)
    if args.edition=="nutrition":
        tap("Profile","Me")
        find("Theme",scroll=12)
        tap("Dark")
        assert_selected("Dark")
        save_step("theme_inside_profile")
        find("OpenMemeBand 0.0.67",scroll=6)
        find("Check automatically",scroll=4)
        save_step("updates_inside_profile")
        tap("Check",scroll=-3,seconds=60)
        find("Couldn’t check for updates",seconds=60)
        save_step("offline_manual_update")
        find("Data & backups",scroll=6)
        tap("Data & backups")
        find("Backup","Backup & restore","Back up","Restore",scroll=2)
        save_step("backup_route")
        back()
        find("Theme",scroll=-6)
        assert_selected("Dark")
    shell("am","force-stop",PACKAGE)
    shell("cmd","locale","set-app-locales",PACKAGE,"--user","0","--locales","ru-RU")
    launch()
    time.sleep(2)
    if args.edition=="full":
        tap("Главная","Сегодня")
        calendar_ru()
    nutrition()
    calendar_ru()
    shell("wm","size","640x1280")
    shell("settings","put","system","font_scale","1.5")
    time.sleep(2)
    find("Рецепты",scroll=-4)
    find("Блюда",scroll=2)
    save_step("compact_large_russian")
    if args.edition=="nutrition":
        tap("Профиль")
        find("Тема",scroll=12)
        save_step("profile_ru_large")
        find("OpenMemeBand 0.0.67",scroll=6)
        save_step("updates_ru_large")
    print("CHECKS",len(checks),checks,flush=True)
finally:
    (OUT/"checks.json").write_text(json.dumps(checks))
    (OUT/"final.png").write_bytes(adb("exec-out","screencap","-p").stdout)
    shell("logcat","-d",check=False)
