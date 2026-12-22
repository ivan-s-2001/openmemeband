#!/usr/bin/env python3
"""Exercise the actual Android DDL/read query via SQLite, including v13 existing data."""
import re
import sqlite3
import unittest
from pathlib import Path

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/club/touchtech/openmemeband/health/NutritionInsightStore.kt"


class NutritionInsightsSqlite(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.executescript("""
            CREATE TABLE nutrition_entries (id INTEGER PRIMARY KEY, day TEXT, grams REAL,
                kcal REAL, protein REAL, fat REAL, carbs REAL);
            CREATE TABLE nutrition_day_targets (day TEXT PRIMARY KEY, kcal REAL, protein REAL,
                fat REAL, carbs REAL, water_ml INTEGER);
            INSERT INTO nutrition_entries VALUES(1,'2026-12-01',150,100,10,5,20);
            INSERT INTO nutrition_entries VALUES(2,'2026-12-01',50,200,20,10,40);
            INSERT INTO nutrition_entries VALUES(3,'2026-12-02',100,0,0,0,0);
            INSERT INTO nutrition_day_targets VALUES('2026-12-01',2000,110,60,220,2000);
            INSERT INTO nutrition_day_targets VALUES('2026-12-03',2100,110,70,220,2000);
        """)
        source = SOURCE.read_text()
        self.migration = re.findall(r'db.execSQL\((?:"""(CREATE .*?)"""|"(CREATE [^"]*)")\)', source, re.S)
        self.query = re.search(r'"""(SELECT totals\.day, .*?ORDER BY totals\.day)"""', source, re.S).group(1)
        self.migrate()
        self.db.commit()

    def migrate(self):
        for triple, single in self.migration:
            self.db.execute(triple or single)

    def test_existing_diary_and_targets_remain_unconfirmed(self):
        self.migrate()  # idempotent on a fresh install and repeated guarded migrations
        rows = self.db.execute(self.query, ("2026-12-01", "2026-12-07")).fetchall()
        self.assertEqual(len(rows), 2)
        self.assertEqual(rows[0], ("2026-12-01", 250, 25, 12.5, 50, 0, 2000, 110, 60, 220, 2000))
        self.assertEqual(rows[1], ("2026-12-02", 0, 0, 0, 0, 0, None, None, None, None, None))

    def confirm(self, day):
        self.db.execute("INSERT INTO nutrition_day_complete(day) VALUES(?)", (day,))

    def confirmations(self):
        return [r[0] for r in self.db.execute("SELECT day FROM nutrition_day_complete ORDER BY day")]

    def test_edit_returning_old_and_new_day_invalidates_both(self):
        self.confirm("2026-12-01")
        self.confirm("2026-12-02")
        self.db.execute("UPDATE nutrition_entries SET day='2026-12-02' WHERE id=1")
        self.assertEqual(self.confirmations(), [])
        self.confirm("2026-12-02")
        self.db.execute("UPDATE nutrition_entries SET grams=125 WHERE id=1")
        self.assertEqual(self.confirmations(), [])

    def test_insert_and_delete_do_not_change_unrelated_day(self):
        self.confirm("2026-12-01")
        self.confirm("2026-12-02")
        self.db.execute("INSERT INTO nutrition_entries VALUES(4,'2026-12-01',75,200,20,10,40)")
        self.assertEqual(self.confirmations(), ["2026-12-02"])
        self.db.execute("DELETE FROM nutrition_entries WHERE id=3")
        self.assertEqual(self.confirmations(), [])

    def test_invalidation_rolls_back_with_unsuccessful_diary_change(self):
        self.confirm("2026-12-01")
        self.db.commit()
        with self.assertRaises(RuntimeError):
            with self.db:
                self.db.execute("UPDATE nutrition_entries SET grams=175 WHERE id=1")
                raise RuntimeError("abort diary edit")
        self.assertEqual(self.confirmations(), ["2026-12-01"])
        self.assertEqual(self.db.execute("SELECT grams FROM nutrition_entries WHERE id=1").fetchone()[0], 150)


if __name__ == "__main__":
    unittest.main()
