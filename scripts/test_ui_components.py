#!/usr/bin/env python3
"""Guard the common UI primitives against new screen-local copies."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/club/touchtech/openmemeband/ui"
files = list(root.rglob("*.kt"))
problems = []
for p in files:
    text = p.read_text()
    rel = p.relative_to(root)
    if p.name != "TileCard.kt":
        if re.search(r"\bfun\s+(?:[\w.]+\.)?(?:TileCard|TileTitle|TileChevron|TileHeading|Tile)\s*\(", text):
            problems.append(f"{rel}: duplicate common tile component")
        if re.search(r"\.clip\(OmbShapes\.tile\)\s*\.background\(", text):
            problems.append(f"{rel}: use TileCard or ombSurface instead of a private tile surface")
    if re.search(r"\bOutlinedTextField\s*\(", text):
        problems.append(f"{rel}: use shared FilledField")
    if p.name != "Format.kt" and "TextStyle.NARROW" in text:
        problems.append(f"{rel}: use localizedWeekdayLabel")
# Calendar order has one owner; direct local date-row implementations drifted before.
for rel in ("today/RollingWeekStrip.kt", "workouts/TrainingCalendar.kt"):
    t = (root / rel).read_text()
    if "CalendarWeekLayout(navigation = {" not in t:
        problems.append(f"{rel}: use shared week layout")
# These three screens used hard-sized copies that cut long Russian labels.
for rel in ("alerts/AppRulesScreen.kt", "bandsettings/AodCard.kt", "bandsettings/DisplayLockScreen.kt"):
    t = (root / rel).read_text()
    if "Segmented(" not in t or "height(44.dp).clip(CircleShape)" in t:
        problems.append(f"{rel}: use shared adaptive selector")
# Every meal action has its own theme accent, not an arbitrary neutral surface.
tiles = (root / "nutrition/NutritionDiaryTiles.kt").read_text()
methods = tiles.split("internal fun AddFoodMethods(", 1)[1].split("/** Live portion", 1)[0]
pairs = re.findall(r"c\.(\w+Container), c\.(on\w+Container), modifier,", methods)
if len(pairs) != 6 or len(set(pairs)) != 6:
    problems.append("nutrition: six distinct semantic action color pairs required")
def luminance(rgb):
    components = [int(rgb[i:i+2],16)/255 for i in (0,2,4)]
    linear = [v/12.92 if v <= .04045 else ((v+.055)/1.055)**2.4 for v in components]
    return sum(a*b for a,b in zip(linear,(.2126,.7152,.0722)))
theme = (root / "theme/Theme.kt").read_text()
for variant in ("Light", "Dark"):
    body = theme.split(f"val {variant}OmbColors = OmbColors(",1)[1].split("\n)",1)[0]
    colors = dict(re.findall(r"(\w+) = Color\(0xFF([0-9A-F]{6})\)", body))
    for bg, fg in pairs:
        contrast = (max(luminance(colors[bg]),luminance(colors[fg]))+.05)/(min(luminance(colors[bg]),luminance(colors[fg]))+.05)
        if contrast < 4.5: problems.append(f"nutrition: {variant} {bg}/{fg} contrast {contrast:.2f}")
assert not problems, "\n".join(problems)
assert sum("fun TileCard(" in p.read_text() for p in files) == 1
assert sum("fun FilledField(" in p.read_text() for p in files) == 1
print(f"UI component guard passed: {len(files)} Kotlin files")
