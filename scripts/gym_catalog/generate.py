"""Generate offline catalogue and pose packs using a checked-out, pinned Workout Guide.
Curated names are local translations, metadata mapped to supported app vocabulary.
Existing identities, pack media and units never rewritten.
"""
import json
import hashlib
import io
import subprocess
import sys
import re
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile, ZIP_STORED
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SRC = Path(sys.argv[1]).resolve()
COMMIT = "aac599224bb9780305239607ef98540b7e0ce389"
assert subprocess.check_output(["git", "-C", str(SRC), "rev-parse", "HEAD"], text=True).strip() == COMMIT
SRC /= "packages/workout-guide"
M = {x["slug"]: x for x in json.loads((SRC / "manifest.json").read_text())}
NAMES = dict(line.split("\t") for line in Path(__file__).with_name("ru_names.tsv").read_text().splitlines() if line)
BASE = ROOT / "app/src/main/kotlin/club/touchtech/openmemeband"
ART = ROOT / "app/src/main/assets/gym_art"
PROVENANCE = ART / "provenance.json"
manifest = json.loads(PROVENANCE.read_text())
assert manifest["commit"] == COMMIT
legacy = [x for x in manifest["entries"] if int(x["pack"][5:7]) < 13]
existing = {x["slug"] for x in legacy}
# Generic legacy names remain available. No duplicate aliases masquerading as variants.
EXCLUDE = {"wide-grip-lat-pulldown", "machine-shoulder-press", "seated-leg-curl"}
OVERRIDE = {"shrug": "barbell_shrug", "wrist-curl": "barbell_wrist_curl", "russian-twist": "bodyweight_russian_twist"}
CATEGORY = {"Quads":"LEGS","Glutes":"LEGS","Hamstrings":"LEGS","Legs":"LEGS","Calves":"LEGS","Adductors":"LEGS","Hips":"LEGS","Back":"BACK","Lats":"BACK","Upper Back":"BACK","Lower Back":"BACK","Posterior Chain":"BACK","Chest":"CHEST","Shoulders":"SHOULDERS","Rear Delts":"SHOULDERS","Triceps":"ARMS","Biceps":"ARMS","Forearms":"ARMS","Core":"CORE","Mobility":"UNKNOWN"}
# Only anatomical groups available in the existing model; unsupported labels omitted,
# not invented. Broad source muscle names stay broad.
MUSCLE = {"Quads":["QUADS"],"Glutes":["GLUTES"],"Hamstrings":["HAMSTRINGS"],"Legs":["QUADS","HAMSTRINGS","GLUTES"],"Calves":["CALVES"],"Adductors":["ADDUCTORS"],"Hips":[],"Back":["LATS","UPPER_BACK"],"Lats":["LATS"],"Upper Back":["UPPER_BACK"],"Lower Back":["CORE"],"Posterior Chain":["GLUTES","HAMSTRINGS"],"Chest":["CHEST"],"Shoulders":["SHOULDERS"],"Rear Delts":["SHOULDERS"],"Triceps":["TRICEPS"],"Biceps":["BICEPS"],"Forearms":["FOREARMS"],"Core":["CORE"],"Mobility":[],"Cardio":[],"Grip":["FOREARMS"],"Groin":["ADDUCTORS"]}
EQUIPMENT = {"Bodyweight":["BODYWEIGHT"],"Dumbbell":["DUMBBELL"],"Machine":["MACHINE"],"Barbell":["BARBELL"],"Cable":["CABLE"],"Resistance Band":["BAND"],"Cardio":["OTHER"],"Pull-up Bar":["BODYWEIGHT","OTHER"],"Wall":["BODYWEIGHT","OTHER"],"Towel":["OTHER"],"Plate":["OTHER"],"Kettlebell":["KETTLEBELL"],"Doorway":["OTHER"],"Box":["OTHER"],"Bench":["BENCH"],"Chair":["OTHER"],"Stability Ball":["OTHER"]}
MEASURE = {"weight_reps":"LOAD","bodyweight_reps":"REPS","duration":"DURATION","distance_duration":"DURATION","assisted_bodyweight":"ASSISTANCE"}
CARDIO = {"burpee","half-burpee","squat-thrust","high-knees","jumping-jack","skater-hop","lateral-shuffle","fast-feet","sprawl","seal-jack"}
def q(s): return json.dumps(s, ensure_ascii=False).replace("$", "\\$")
def enum_set(kind, values): return "setOf(" + ", ".join(kind + "." + x for x in sorted(set(values))) + ")" if values else "emptySet()"
def xml_label(s): return s.replace("&", "&amp;").replace("'", "\\'").replace("<", "&lt;").replace(">", "&gt;")
data, index, strings, added = [], [], [], []
seen = set()
for slug, ru in NAMES.items():
    if slug in EXCLUDE: continue
    e = M[slug]
    assert slug not in existing
    id = OVERRIDE.get(slug, slug.replace("-", "_"))
    assert id not in seen; seen.add(id)
    category = "MOBILITY" if e["isStretch"] or slug in {"arm-circles","leg-swings-stretch","torso-twist-stretch"} else "CARDIO" if e["equipment"] == "Cardio" or slug in CARDIO else "STRENGTH"
    primary = MUSCLE[e["primaryMuscle"]]
    secondary = sorted({m for ms in e["secondaryMuscles"] for m in MUSCLE[ms]} - set(primary))
    broad = "CARDIO" if category=="CARDIO" else CATEGORY[e["primaryMuscle"]]
    equipment = EQUIPMENT[e["equipment"]]
    if slug in {"incline-bench-press","decline-dumbbell-press","smith-machine-bench-press","seated-dumbbell-press","incline-dumbbell-curl","spider-curl","incline-cable-fly","dumbbell-hip-thrust"}:
        equipment = equipment + ["BENCH"]
    if slug in {"weighted-pull-up","weighted-chin-up","neutral-grip-pull-up","hanging-leg-raise","weighted-dip"}:
        equipment = equipment + ["OTHER"]
    data.append(f'    GymExercise({q(id)}, GymMuscle.{broad}, GymMeasure.{MEASURE[e["exerciseType"]]}, category = GymCategory.{category},\n        equipment = {enum_set("GymEquipment",equipment)}, primaryMuscles = {enum_set("TrainingMuscle",primary)}, secondaryMuscles = {enum_set("TrainingMuscle",secondary)}),')
    strings.append((id, ru, e["name"]))
    pack = 13 + len(added)//6
    frame_entries = []
    with ZipFile(ART/f"pack-{pack:02}.zip", "a" if len(added)%6 else "w", compression=ZIP_STORED) as z:
        for frame in e["frames"]:
            assert frame["attribution"]["license"] == "CC BY-SA 4.0"
            i = frame["index"]
            path = f"assets/{slug}/frame-{i}.png"
            img = Image.open(SRC/path).convert("RGBA").resize((256,256), Image.Resampling.LANCZOS)
            buf = io.BytesIO()
            img.save(buf, format="WEBP", lossless=True, method=6)
            raw = buf.getvalue()
            file = f"{id}/{i}.webp"
            z.writestr(file, raw)
            frame_entries.append({"index":i,"file":file,"sourcePng":path,"attribution":frame["attribution"],"sha256":hashlib.sha256(raw).hexdigest()})
    index.append((id,pack))
    added.append({"exerciseId":id,"slug":slug,"name":e["name"],"pack":f"pack-{pack:02}.zip","frames":frame_entries})
# Keep legacy manifest unchanged apart from appended entries; avoid duplicate pack entries on rerun.
manifest["entries"] = legacy + added
PROVENANCE.write_text(json.dumps(manifest,ensure_ascii=False,separators=(",",":"))+"\n")

# English and Russian are ordinary Android resources. Aliases work regardless of UI locale.
header = "// Generated by scripts/gym_catalog/generate.py from pinned Workout Guide (MIT metadata).\n"
def legacy_names(locale):
    prefix = "gym_exercise_"
    tree = ET.parse(ROOT/f"app/src/main/res/{locale}/strings_manual_training.xml")
    return {element.attrib["name"][len(prefix):]:element.text for element in tree.getroot() if element.attrib["name"].startswith(prefix)}
en = legacy_names("values") | {id: english for id, _, english in strings}
ru = legacy_names("values-ru") | {id: russian for id, russian, _ in strings}
(BASE/"training/GymCatalogExpansion.kt").write_text("package club.touchtech.openmemeband.training\n\n"+header+"internal val expandedGymExercises = listOf(\n"+"\n".join(data)+"\n)\n\ninternal val gymExpansionAliases = mapOf(\n"+"".join(f"    {q(id)} to listOf({q(en[id])}, {q(ru[id])}),\n" for id in sorted((en.keys() & ru.keys()) & (set(re.findall(r'(?:load|cardio|GymExercise)\("([a-z_]+)"', (BASE/"training/TrainingModel.kt").read_text())) | seen)))+")\n")
(BASE/"ui/workouts/GymExpansionNames.kt").write_text("package club.touchtech.openmemeband.ui.workouts\n\nimport club.touchtech.openmemeband.R\n\n"+header+"internal val gymExpansionNames = mapOf(\n"+"".join(f'    "{id}" to R.string.gym_exp_{id},\n' for id,_,_ in strings)+")\n\ninternal fun gymExpansionPackIndex(id: String): Int? = when (id) {\n"+"".join("    "+", ".join(q(i) for i,p in index if p==n)+f" -> {n}\n" for n in sorted({p for _,p in index}))+"    else -> null\n}\n")
for lang, i in [("values",2),("values-ru",1)]:
    path=ROOT/f"app/src/main/res/{lang}/strings_gym_expansion.xml"
    path.write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'+"".join(f'    <string name="gym_exp_{row[0]}">{xml_label(row[i])}</string>\n' for row in strings)+"</resources>\n")
print(len(added),"added exercises;",sum(p.stat().st_size for p in ART.glob("pack-*.zip")),"bytes artwork")
