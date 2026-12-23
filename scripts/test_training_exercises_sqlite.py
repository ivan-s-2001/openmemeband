#!/usr/bin/env python3
"""Schema 17 exercise definitions: migrate keys, retain prior aggregate records, archive, rollback."""
import base64
import json
import pathlib
import re
import sqlite3

root = pathlib.Path(__file__).resolve().parents[1]
src = root / "app/src/main/kotlin/club/touchtech/openmemeband/health"
source = (src / "GymExerciseStore.kt").read_text()
health = (src / "HealthStore.kt").read_text()
assert "if (oldVersion < 17) createTrainingExerciseTable(db)" in health
statements = re.findall(r'db.execSQL\("(CREATE (?:TABLE|INDEX) IF NOT EXISTS training_exercise[^"]+)"\)', source)
assert len(statements) == 2

db = sqlite3.connect(":memory:")
db.execute("CREATE TABLE manual_training_library (id TEXT PRIMARY KEY, kind TEXT NOT NULL, payload TEXT NOT NULL)")
db.execute("CREATE TABLE manual_training_records (id TEXT PRIMARY KEY, started_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
legacy = "custom:legacy-1:CHEST:LOAD:VGVzdA"
data = json.dumps({"id": legacy})
db.execute("INSERT INTO manual_training_library VALUES (?,?,?)", ("exercise:" + legacy, "exercise", data))
db.execute("INSERT INTO manual_training_library VALUES ('program:old','program','snapshot')")
historical = json.dumps({"exercise_id": legacy, "value": {"reps": 12, "grams": 5000}})
db.execute("INSERT INTO manual_training_records VALUES ('session:old',100,200,?)", (historical,))
db.commit()

# Exercise the exact new SQL schema. The separate Kotlin codec replay verifies the legacy decoder.
for sql in statements:
    db.execute(sql)
id_, payload = db.execute("SELECT id,payload FROM manual_training_library WHERE kind='exercise'").fetchone()
key = json.loads(payload)["id"]
_, _, muscle, measure, encoded = key.split(":")
label = base64.urlsafe_b64decode(encoded + "=" * (-len(encoded) % 4)).decode()
definition = {"id": key, "name": label, "muscle": muscle, "measure": measure, "category": "STRENGTH"}
with db:
    db.execute("INSERT INTO training_exercises VALUES (?,?,?,?,?,?,?,?,?,?,?)", (key,label,"STRENGTH",measure,muscle,"USER",None,0,100,100,json.dumps(definition)))
    db.execute("DELETE FROM manual_training_library WHERE id=? AND kind='exercise'", (id_,))
assert db.execute("SELECT id,name FROM training_exercises").fetchone() == (legacy, "Test")
assert db.execute("SELECT payload FROM manual_training_records").fetchone()[0] == historical
assert db.execute("SELECT payload FROM manual_training_library").fetchone()[0] == "snapshot"
# Changing metadata and archiving keeps identity and does not change workout history.
with db:
    db.execute("UPDATE training_exercises SET name=?, archived=1, updated_at=200 WHERE id=?", ("Новый жим", legacy))
assert db.execute("SELECT id,name,archived,created_at FROM training_exercises").fetchone() == (legacy, "Новый жим", 1, 100)
assert db.execute("SELECT payload FROM manual_training_records").fetchone()[0] == historical
# Transaction rollback must leave the archive record and facts untouched.
try:
    with db:
        db.execute("UPDATE training_exercises SET archived=0 WHERE id=?", (legacy,))
        db.execute("INSERT INTO training_exercises VALUES (?,?,?,?,?,?,?,?,?,?,?)", (legacy, "dup", "STRENGTH", "LOAD", "CHEST","USER",None,0, 100, 100, "{}"))
except sqlite3.IntegrityError:
    pass
else:
    raise AssertionError("Expected duplicate identity error")
assert db.execute("SELECT archived FROM training_exercises WHERE id=?", (legacy,)).fetchone()[0] == 1
assert db.execute("SELECT payload FROM manual_training_records").fetchone()[0] == historical
print("Training exercises schema 17 migration preserves opaque legacy identity, aggregate history, archive and rollback: OK")
