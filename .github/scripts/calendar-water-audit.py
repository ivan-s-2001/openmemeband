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
    "nutrition": "app.falseheat.openmemeband.nutrition.debug",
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



def desc(prefix):
    nodes=[n for n in dump().iter("node") if n.get("content-desc","").casefold().startswith(prefix.casefold()) and n.get("package")==PACKAGE]
    assert nodes, prefix
    return nodes[0]

def today_shortcut(label, choose):
    y=center(choose)[1]
    matches=[n for n in dump().iter("node") if n.get("content-desc")==label and abs(center(n)[1]-y)<50]
    return matches

def choose_previous_day(today):
    last=today-dt.timedelta(days=1)
    choose=desc("Choose date:")
    candidates=[n for n in dump().iter("node") if n.get("text")==str(last.day) and center(n)[1]<center(choose)[1] and n.get("package")==PACKAGE]
    assert len(candidates)==1, [n.attrib for n in candidates]
    x,y=center(candidates[0]);shell("input","tap",str(x),str(y));time.sleep(.6)

def check_calendar(label, prefix, previous, next_label, allow_future=False):
    first=desc(prefix)
    prev=desc(previous)
    # Check that actual date numbers sit above the range, and range center equals screen center.
    x,y=center(first)
    assert abs(x-size()[0]/2)<4, (x,size())
    assert abs(center(prev)[1]-y)<50
    assert not today_shortcut(label,first), "Today shortcut visible at today"
    today=dt.date.fromisoformat(shell("date","+%F"))
    assert any(n.get("text")==str(today.day) and center(n)[1]<y for n in dump().iter("node"))
    tap(previous)
    second=desc(prefix)
    assert abs(center(second)[0]-x)<4, (center(second),x)
    assert len(today_shortcut(label,second))==1
    save_step("centered_previous_"+args.edition)
    click=today_shortcut(label,second)[0];xx,yy=center(click);shell("input","tap",str(xx),str(yy));time.sleep(.6)
    assert not today_shortcut(label,desc(prefix))
    save_step("centered_today_"+args.edition)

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
    if args.edition=="full":
        if find(*NUT,seconds=4,optional=True) is None:
            tap("Continue without a band","Без браслета",scroll=5)
        check_calendar("Today","Choose date:","Previous week","Next week")
    nutrition()
    check_calendar("Today","Choose date:","Previous week","Next week")
    today=dt.date.fromisoformat(shell("date","+%F"))
    choose_previous_day(today)
    save_step("unselected_today_gray")
    n=today_shortcut("Today",desc("Choose date:"))[0];x,y=center(n);shell("input","tap",str(x),str(y));time.sleep(.6)
    find("Daily nutrition")
    assert not any(match(n,("Water","Recipes","Dishes","Shopping")) for n in dump().iter("node")), "Shortcuts exposed above diary"
    find("Diary",scroll=4)
    find("Snack",scroll=5)
    find("Water",scroll=5)
    save_step("shortcuts_after_diary")
    tap("Water")
    find("+250 ml")
    find("Other amount")
    save_step("water_screen_open")
    tap("+250 ml")
    find("250 ml")
    tap("Other amount")
    tap("330 ml")
    tap("Add 330 ml")
    find("580 ml")
    save_step("water_custom_amount")
    tap("Correct water total")
    fill(("Total consumed, ml",),"123")
    tap("Save")
    find("123 ml")
    save_step("water_corrected")
    tap("Back")
    nutrition()
    tap("Previous week")
    tap("Water",scroll=7)
    find("0 ml")
    save_step("water_historical_independent")
    tap("Back")
    nutrition()
    n=today_shortcut("Today",desc("Choose date:"))[0];x,y=center(n);shell("input","tap",str(x),str(y));time.sleep(.6)
    tap("Water",scroll=7)
    find("123 ml")
    save_step("water_current_still_saved")
    tap("Back")
    shell("am","force-stop",PACKAGE)
    shell("cmd","locale","set-app-locales",PACKAGE,"--user","0","--locales","ru-RU")
    shell("cmd","uimode","night","yes")
    shell("wm","size","640x1280")
    shell("settings","put","system","font_scale","1.5")
    launch()
    time.sleep(2)
    nutrition()
    check_calendar("Сегодня","Выбрать дату:","Предыдущая неделя","Следующая неделя")
    find("Дневник",scroll=5)
    tap("Вода",scroll=8)
    find("123 мл")
    save_step("water_narrow_russian_dark")
    print("CHECKS",len(checks),checks,flush=True)
finally:
    (OUT/"checks.json").write_text(json.dumps(checks))
    (OUT/"final.png").write_bytes(adb("exec-out","screencap","-p").stdout)
