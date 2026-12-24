#!/usr/bin/env python3
"""Exercise recap range boundaries and confirmed diary aggregation using the app query."""
import pathlib
import re
import sqlite3

root = pathlib.Path(__file__).resolve().parents[1]
src = (root / "app/src/main/kotlin/club/touchtech/openmemeband/health/RecapStore.kt").read_text()
query = re.search(r'"""(SELECT e.day, COUNT\(\*\).*?ORDER BY e.day)"""', src, re.S).group(1)
db = sqlite3.connect(":memory:")
db.execute("CREATE TABLE nutrition_entries(day TEXT, kcal REAL, grams REAL)")
db.execute("CREATE TABLE nutrition_day_complete(day TEXT PRIMARY KEY)")
db.executemany("INSERT INTO nutrition_entries VALUES(?,?,?)", [
    ("2026-12-20", 100, 100), ("2026-12-21", 200, 200),
    ("2026-12-21", 100, 50), ("2026-12-24", 300, 100), ("2026-12-25", 900, 100),
])
db.execute("INSERT INTO nutrition_day_complete VALUES('2026-12-21')")
rows = db.execute(query, ("2026-12-21", "2026-12-25")).fetchall()
assert rows == [("2026-12-21", 2, 450.0, 1), ("2026-12-24", 1, 300.0, 0)]
assert sum(row[2] for row in rows if row[3]) == 450
print("Recap calendar range, confirmed days and no synthetic zero days: OK")
