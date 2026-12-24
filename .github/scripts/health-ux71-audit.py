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




def rect(n): return tuple(map(int,re.findall(r"\d+",n.attrib["bounds"])))
def root_title(title):
    t=dump()
    nodes=[n for n in t.iter("node") if n.get("package")==PACKAGE and n.get("text")==title]
    assert nodes, f"Missing stable heading {title}"
    return min(nodes,key=lambda n:rect(n)[1])
def calendar_positions(title,prefix):
    h=root_title(title)
    tree=dump()
    ranges=[n for n in tree.iter("node") if n.get("content-desc","").startswith(prefix)]
    assert len(ranges)==1, [n.attrib for n in ranges]
    y=rect(ranges[0])[1]
    dates=[n for n in tree.iter("node") if n.get("package")==PACKAGE and n.get("text","").isdigit() and rect(ranges[0])[3]<=rect(n)[1]<rect(ranges[0])[3]+150 and 1<=int(n.get("text"))<=31]
    assert dates, "Calendar number row not found beneath range"
    assert len(dates) >= (4 if size()[0] == 640 else 7), [n.attrib for n in dates]
    return (rect(h)[1],y,y-rect(h)[3])
def open_tab(labels):
    tap(*labels,seconds=12)
    time.sleep(.8)
    for _ in range(2):swipe("up")
def check_all(ru=False):
    tabs = [
        (("Питание","Еда") if ru else ("Nutrition","Food"), "Питание" if ru else "Nutrition", "Выбрать дату:" if ru else "Choose date:"),
        (("Спорт","Тренировки") if ru else ("Workouts","Sport"), "Тренировки" if ru else "Workouts", "Дата тренировки:" if ru else "Workout date:"),
    ]
    if args.edition=="full":
        tabs.insert(0,(("Главная","Дом") if ru else ("Home",), "Главная" if ru else "Home", "Выбрать дату:" if ru else "Choose date:"))
    suffix="ru_large" if ru else "en"
    positions=[]
    for labels,title,prefix in tabs:
        open_tab(labels)
        position=calendar_positions(title,prefix)
        positions.append(position)
        save_step(f"{title}_{suffix}_today")
        tap("Предыдущая неделя" if ru else "Previous week")
        assert calendar_positions(title,prefix)[0]==position[0], f"Heading moved for {title}"
        save_step(f"{title}_{suffix}_past")
        tap("Сегодня" if ru else "Today")
        assert calendar_positions(title,prefix)==position, f"Heading or calendar changed on return: {title}"
    print("HEADER GEOMETRY",suffix,positions,flush=True)
    for i in range(3):
        assert max(p[i] for p in positions)-min(p[i] for p in positions)<=4, (suffix,i,positions)
    remaining = [
        (("Вес",) if ru else ("Weight",), "Вес" if ru else "Weight"),
        (("Профиль","Я") if ru else ("Profile","Me"), "Профиль" if ru else "Profile"),
    ] if args.edition=="nutrition" else [
        (("Динамика","График") if ru else ("Trends","Stats"), "Динамика" if ru else "Trends"),
        (("Устройства","Связь") if ru else ("Devices","Gear"), "Устройства" if ru else "Devices"),
    ]
    for labels,title in remaining:
        open_tab(labels)
        y=rect(root_title(title))[1]
        assert abs(y-positions[0][0])<=4, (title,y,positions)
        save_step(f"{title}_{suffix}_header")

def open_water():
    nutrition()
    tap("Water",scroll=8)
    find("Water log")
def row_action(title,action):
    tree=dump()
    parents={child:parent for parent in tree.iter("node") for child in list(parent)}
    for node in tree.iter("node"):
        if not match(node,(title,)):continue
        parent=node
        while parent in parents:
            candidates=[n for n in parent.iter("node") if n.get("content-desc")==action and n.get("enabled")=="true"]
            if len(candidates)==1:
                x,y=center(candidates[0]);shell("input","tap",str(x),str(y));time.sleep(.6);return
            parent=parents[parent]
    raise AssertionError(f"Missing action {action} for {title}")

def water_journey():
    open_water()
    find("No water logged")
    tap("Set water goal")
    find("Daily goal")
    fill(("Amount, ml",),"1200")
    tap("Save")
    find("0/1200 ml")
    save_step("water_goal")
    tap("+250 ml")
    tap("+500 ml")
    find("750/1200 ml")
    find("250 ml");find("500 ml")
    save_step("water_log_individual")
    tap("250 ml")
    find("Edit entry")
    fill(("Amount, ml",),"200")
    tap("Save")
    find("700/1200 ml")
    row_action("500 ml","Delete")
    find("Delete 500 ml from the diary?")
    tap("Delete")
    find("200/1200 ml")
    assert find("500 ml",seconds=3,optional=True) is None
    tap("Other amount")
    fill(("Amount, ml",),"123")
    tap("Add")
    find("323/1200 ml")
    save_step("water_edited_deleted_custom")
    tap("Back")
    nutrition()
    tap("Previous week")
    tap("Water",scroll=8)
    find("No water logged")
    tap("Set water goal")
    find("Goal for this day")
    fill(("Amount, ml",),"900")
    tap("Save")
    find("0/900 ml")
    save_step("water_day_goal_independent")
    tap("Back")
    nutrition()
    tap("Today")
    tap("Water",scroll=8)
    find("323/1200 ml")
    save_step("water_today_preserved")
    tap("Back")

def carousel_swipe():
    # The visible carousel action supplies the y coordinate; no guessed screen region.
    node=find("Barcode","Prepared dishes","Saved meals","Recipes","Штрихкод","Готовые блюда","Сохранённые приёмы","Рецепты","Быстрая запись","Мои продукты","Quick entry","My foods",seconds=10)
    y=center(node)[1]
    w,h=size()
    shell("input","swipe",str(int(w*.85)),str(y),str(int(w*.15)),str(y),"500")
    time.sleep(.5)

def meal_journey():
    nutrition()
    breakfast()
    tap("Add food","Add",scroll=3)
    initial=dump()
    first_positions = [rect(find(label))[1] for label in ("Barcode","Prepared dishes","Saved meals")]
    assert max(first_positions)-min(first_positions)<=2,first_positions
    assert not any(match(n,("Basket","Enter macros","Manage products")) for n in initial.iter("node"))
    save_step("meal_first_three")
    carousel_swipe()
    last_positions = [rect(find(label))[1] for label in ("Recipes","Quick entry","My foods")]
    assert max(first_positions+last_positions)-min(first_positions+last_positions)<=2,(first_positions,last_positions)
    save_step("meal_actions_scroll")
    tap("Quick entry")
    find("Quick entry")
    tap("Back")
    tap("New product")
    fill(("Name",),"OMB70_TEST_PRODUCT")
    fill(("Calories",),"350")
    fill(("Protein",),"12")
    fill(("Fat",),"6")
    fill(("Carbs",),"62")
    tap("Save",scroll=5)
    find("Add and choose more",scroll=5)
    tap("Add and choose more")
    find("Review · 1")
    save_step("meal_staged_automatically")
    tap("Quick entry",scroll=2)
    fill(("Name",),"OMB70_QUICK")
    fill(("Actual portion weight, g",),"100")
    fill(("Calories",),"100")
    fill(("Protein",),"10")
    fill(("Fat",),"0")
    fill(("Carbs",),"15")
    tap("Add",scroll=3)
    tap("Review · 2")
    find("OMB70_TEST_PRODUCT",scroll=3)
    find("OMB70_QUICK",scroll=3)
    save_step("meal_two_selected")
    tap("Record · 2")
    find("OMB70_TEST_PRODUCT",scroll=5)
    find("OMB70_QUICK",scroll=5)
    save_step("meal_two_recorded")

def meal_carousel_ru():
    nutrition()
    breakfast()
    tap("Добавить продукт","Добавить",scroll=3)
    y1=[rect(find(label))[1] for label in ("Штрихкод","Готовые блюда")]
    save_step("meal_color_first_ru_large")
    # Move one viewport, then record the middle cards before going to the end.
    w,h=size()
    y=center(find("Штрихкод","Готовые блюда"))[1]
    shell("input","swipe",str(int(w*.84)),str(y),str(int(w*.16)),str(y),"500")
    time.sleep(.5)
    middle=[n for n in dump().iter("node") if match(n,("Сохранённые приёмы","Рецепты")) and rect(n)[2]-rect(n)[0]>30]
    if middle:
        assert all(abs(rect(n)[1]-y1[0])<=2 for n in middle)
        save_step("meal_color_middle_ru_large")
    for _ in range(3):
        if find("Мои продукты",optional=True,seconds=2) is not None:
            break
        carousel_swipe()
    y2=[rect(find(label))[1] for label in ("Быстрая запись","Мои продукты")]
    assert max(y1+y2)-min(y1+y2)<=2,(y1,y2)
    save_step("meal_color_last_ru_large")
    back()
    back()

def component_journey():
    shell("am","start","-W","-n",f"{PACKAGE}/club.touchtech.openmemeband.UxAuditActivity","--ez","seed","true")
    find("Проверка компонентов")
    find("Очень длинное название уведомления")
    find("Дополнительная информация остаётся читаемой")
    find("Открыть настройки")
    find("Закрыть подсказку")
    save_step("adaptive_nudge_ru_large")
    find("28 дней",scroll=4)
    find("Продолжительность цикла",scroll=-2)
    tap("Больше","Увеличить","More",scroll=3)
    find("29 дней")
    save_step("full_stepper_ru_large")
    names = ("понедельник","вторник","среда","четверг","пятница","суббота","воскресенье")
    # A UIAutomator node can be present as an 11px sliver at the viewport edge.
    # Scroll the whole row group into the viewport before measuring touch areas.
    rects = []
    for _ in range(5):
        tree = dump()
        nodes = [next((n for n in tree.iter("node") if match(n,(name,))), None) for name in names]
        rects = [rect(n) for n in nodes if n is not None]
        if len(rects) == 7 and all(x2-x1 >= 90 and y2-y1 >= 90 for x1,y1,x2,y2 in rects):
            break
        swipe("down",tree)
    assert len(rects) == 7 and all(x2-x1 >= 90 and y2-y1 >= 90 for x1,y1,x2,y2 in rects),(rects,"48dp targets expected at density 2")
    tap("воскресенье",scroll=3)
    save_step("seven_weekdays_ru_large")
    tap("По расписанию",scroll=4)
    find("Выключено",scroll=3)
    find("Время начала",scroll=4)
    find("Время окончания",scroll=4)
    # The end label can be visible while its value is below the viewport.
    find("22:30",scroll=4)
    save_step("time_fields_ru_large")
    back()
    launch();time.sleep(1)
    if args.edition=="nutrition":
        open_tab(("Вес",))
    else:
        open_tab(("Главная","Дом"))
        tap("Вес",scroll=10)
        find("Последнее измерение",scroll=3)
    find("Динамика",scroll=8)
    # Default metric remains Weight. Opening its dropdown exposes every composition metric.
    tap("Выбрать показатель",scroll=2)
    for label in ("Доля жира","Жировая масса","Костная масса (оценка)","Мягкая безжировая масса (оценка)"):
        find(label,scroll=4)
    save_step("body_metric_options_ru_large")
    tap("Костная масса (оценка)",scroll=-3)
    find("Костная масса (оценка)")
    assert find("За выбранный период нет данных по этому показателю.",seconds=2,optional=True) is None
    save_step("body_bone_trend_ru_large")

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
    if args.edition=="full" and find(*NUT,seconds=4,optional=True) is None:
        tap("Continue without a band","Без браслета",scroll=5)
    check_all()
    water_journey()
    meal_journey()
    shell("am","force-stop",PACKAGE)
    shell("cmd","locale","set-app-locales",PACKAGE,"--user","0","--locales","ru-RU")
    shell("cmd","uimode","night","yes")
    shell("wm","size","640x1280")
    shell("settings","put","system","font_scale","1.5")
    launch();time.sleep(2)
    check_all(True)
    meal_carousel_ru()
    component_journey()
    print("CHECKS",len(checks),checks,flush=True)
finally:
    (OUT/"checks.json").write_text(json.dumps(checks))
    (OUT/"final.png").write_bytes(adb("exec-out","screencap","-p").stdout)
