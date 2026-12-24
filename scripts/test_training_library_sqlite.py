#!/usr/bin/env python3
"""Exercise the additive training library migration against a real SQLite database."""
import pathlib
import re
import sqlite3

root = pathlib.Path(__file__).resolve().parents[1]
src = root / "app/src/main/kotlin/club/touchtech/openmemeband/health"
store = (src / "ManualTrainingStore.kt").read_text()
health = (src / "HealthStore.kt").read_text()
assert "if (oldVersion < 16) createTrainingLibraryTable(db)" in health
statements = re.findall(r'db.execSQL\("(CREATE (?:TABLE|INDEX) IF NOT EXISTS manual_training_[^"]+)"\)', store)
assert len(statements) == 3
db = sqlite3.connect(":memory:")
for sql in statements[:2]:
    db.execute(sql)
db.execute("INSERT INTO manual_training_records VALUES ('session:old', 100, 200, 'old history')")
db.execute("INSERT INTO manual_training_records VALUES ('draft', 300, 400, 'old draft')")
for sql in statements:
    db.execute(sql)
assert db.execute("SELECT payload FROM manual_training_records ORDER BY started_at").fetchall() == [('old history',), ('old draft',)]
db.execute("INSERT INTO manual_training_library VALUES ('program:a', 'program', 'plan')")
db.execute("INSERT INTO manual_training_library VALUES ('appointment:a', 'appointment', 'snapshot')")
db.execute("DELETE FROM manual_training_library WHERE kind='program'")
assert db.execute("SELECT payload FROM manual_training_library").fetchall() == [('snapshot',)]
assert db.execute("SELECT COUNT(*) FROM manual_training_records").fetchone()[0] == 2
print("Training library schema 16 migration, independent history and appointment snapshot: OK")

# Personal aliases share the existing library table, but are never deleted by a program save.
assert 'delete(LIBRARY, "kind IN (?, ?)", arrayOf("program", "appointment"))' in store
assert 'delete(LIBRARY, "kind = ?", arrayOf("alias"))' in store
db.execute("INSERT INTO manual_training_library VALUES ('alias:squat', 'alias', 'names')")
db.execute("DELETE FROM manual_training_library WHERE kind IN ('program','appointment')")
db.execute("INSERT INTO manual_training_library VALUES ('program:b', 'program', 'new plan')")
assert db.execute("SELECT payload FROM manual_training_library WHERE kind='alias'").fetchone() == ('names',)
db.execute("DELETE FROM manual_training_library WHERE kind='alias'")
assert db.execute("SELECT payload FROM manual_training_library WHERE kind='program'").fetchone() == ('new plan',)
assert db.execute("SELECT COUNT(*) FROM manual_training_records").fetchone()[0] == 2
print("Personal exercise names, programs and history remain independent: OK")
