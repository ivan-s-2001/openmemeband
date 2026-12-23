#!/usr/bin/env python3
"""V21 nullable columns on all factual snapshots and future plan baselines."""
import pathlib
import re
import sqlite3
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
HEALTH = ROOT / "app/src/main/kotlin/club/touchtech/openmemeband/health"
SOURCE = (HEALTH / "NutritionExtrasStore.kt").read_text()
FIELDS = re.findall(r'"([a-z_]+)"', re.search(r"private val extraColumns = listOf\((.*?)\)", SOURCE).group(1))
TABLES = re.findall(r'"([a-z_]+)"', re.search(r"val tables = listOf\((.*?)\)", SOURCE, re.S).group(1))


class NutrientMigrationTest(unittest.TestCase):
    def migrate(self, db):
        for table in TABLES:
            prefix = "estimate_" if table == "nutrition_recipe_slots" else ""
            existing = {row[1] for row in db.execute(f"PRAGMA table_info({table})")}
            for field in FIELDS:
                column = prefix + field
                if column not in existing:
                    db.execute(f"ALTER TABLE {table} ADD COLUMN {column} REAL")

    def test_v21_additive_and_idempotent(self):
        db = sqlite3.connect(":memory:")
        for table in TABLES:
            db.execute(f"CREATE TABLE {table}(id INTEGER PRIMARY KEY, kcal REAL)")
            db.execute(f"INSERT INTO {table}(id,kcal) VALUES (9,120)")
        self.migrate(db)
        self.migrate(db)
        for table in TABLES:
            prefix = "estimate_" if table == "nutrition_recipe_slots" else ""
            columns = ", ".join(prefix + field for field in FIELDS)
            self.assertEqual((9,120.0,None,None,None,None), db.execute(f"SELECT id,kcal,{columns} FROM {table}").fetchone())
            db.execute(f"UPDATE {table} SET {prefix}fiber=0, {prefix}salt=0.25 WHERE id=9")
            self.assertEqual((0.0,None,0.25,None), db.execute(f"SELECT {columns} FROM {table}").fetchone())

    def test_migration_registered_and_snapshot_writes(self):
        health = (HEALTH / "HealthStore.kt").read_text()
        self.assertIn("if (oldVersion < 21) addNutritionExtraColumns(db)", health)
        self.assertEqual(2, health.count("addNutritionExtraColumns(db)"))
        self.assertEqual(7, len(TABLES))
        for flavor in ("main", "nutrition"):
            manifest = (ROOT / f"app/src/{flavor}/AndroidManifest.xml").read_text()
            self.assertIn('android:pathPrefix="/v1/"', manifest)
            self.assertIn('android:pathPrefix="/v2/"', manifest)
        self.assertIn("putNutritionExtras(facts.per100)", (HEALTH / "NutritionStore.kt").read_text())
        self.assertIn("putNutritionExtras(facts.per100)", (HEALTH / "PreparedDishStore.kt").read_text())


if __name__ == "__main__":
    unittest.main()
