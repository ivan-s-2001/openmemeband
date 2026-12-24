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
assert not problems, "\n".join(problems)
assert sum("fun TileCard(" in p.read_text() for p in files) == 1
assert sum("fun FilledField(" in p.read_text() for p in files) == 1
print(f"UI component guard passed: {len(files)} Kotlin files")
