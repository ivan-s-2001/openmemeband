#!/usr/bin/env python3
"""Exercise the additive Android plan DDL and equivalent confirmation transactions in SQLite."""
import re
import sqlite3
import tempfile
import unittest
from pathlib import Path

HEALTH = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/club/touchtech/openmemeband/health"


class Planner(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.path = Path(self.temp.name) / "health.db"
        self.db = sqlite3.connect(self.path)
        # Existing v13 tables, from the actual application DDL.
        for filename in ["NutritionStore.kt", "PreparedDishStore.kt", "FutureMealPlanStore.kt"]:
            for sql in re.findall(r'execSQL\("""(CREATE TABLE IF NOT EXISTS .*?)"""\)', (HEALTH / filename).read_text(), re.S):
                self.db.execute(sql)
        self.db.execute("INSERT INTO nutrition_batches (id,recipe_id,name,created_at,raw_grams,cooked_units,remaining_units,kcal,protein,fat,carbs) VALUES (9,2,'Dish',0,400,400000,400000,200,10,5,20)")
        self.db.commit()

    def tearDown(self):
        self.db.close()
        self.temp.cleanup()

    def plan(self, day, kind="BATCH", quantity=300):
        with self.db:
            return self.db.execute(
                """INSERT INTO nutrition_future_plan(day,meal,name,kind,quantity,kcal,protein,fat,carbs,recipe_id)
                VALUES (?,'LUNCH','Plan',?,?,100,10,5,20,2)""",
                (day, kind, quantity),
            ).lastrowid

    def counts(self):
        return tuple(self.db.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0] for table in
                     ("nutrition_future_plan", "nutrition_entries", "nutrition_batch_entries"))

    def remaining(self):
        return self.db.execute("SELECT remaining_units FROM nutrition_batches WHERE id=9").fetchone()[0]

    def confirm(self, plan_id, today, grams, fail_after_log=False):
        # Equivalent writer path: select current plan and real stock, record actual snapshot and
        # remove plan as one transaction. Not an Android runtime integration test.
        with self.db:
            item = self.db.execute("SELECT day,meal,kind,recipe_id FROM nutrition_future_plan WHERE id=?", (plan_id,)).fetchone()
            if item is None or item[0] > today:
                raise ValueError("Missing or future item")
            day, meal, kind, recipe = item
            if kind == "PRODUCT":
                entry = self.db.execute(
                    "INSERT INTO nutrition_entries(day,meal,name,grams,kcal,protein,fat,carbs) VALUES(?,?,'Actual product',?,100,10,5,20)",
                    (day, meal, grams),
                ).lastrowid
            else:
                units = int(grams * 1000)
                count = self.db.execute(
                    "UPDATE nutrition_batches SET remaining_units=remaining_units-? WHERE id=9 AND recipe_id=? AND remaining_units>=?",
                    (units, recipe, units),
                ).rowcount
                if count != 1:
                    raise ValueError("Insufficient stock")
                entry = self.db.execute(
                    """INSERT INTO nutrition_entries(day,meal,name,grams,kcal,protein,fat,carbs)
                    SELECT ?,?,name,?,kcal,protein,fat,carbs FROM nutrition_batches WHERE id=9""",
                    (day, meal, grams),
                ).lastrowid
                self.db.execute("INSERT INTO nutrition_batch_entries(entry_id,batch_id,units) VALUES(?,9,?)", (entry, units))
            if fail_after_log:
                raise RuntimeError("Simulated interruption before commit")
            assert self.db.execute("DELETE FROM nutrition_future_plan WHERE id=?", (plan_id,)).rowcount == 1

    def test_create_and_edit_persist_without_stock_or_diary(self):
        plan = self.plan("2026-12-24", quantity=500)
        with self.db:
            self.db.execute("UPDATE nutrition_future_plan SET quantity=550 WHERE id=?", (plan,))
        self.db.close()
        self.db = sqlite3.connect(self.path)
        self.assertEqual(self.db.execute("SELECT quantity FROM nutrition_future_plan WHERE id=?", (plan,)).fetchone()[0], 550)
        self.assertEqual(self.counts(), (1, 0, 0))
        self.assertEqual(self.remaining(), 400000)

    def test_future_confirmation_and_remove_never_touch_stock(self):
        plan = self.plan("2026-12-24")
        with self.assertRaises(ValueError):
            self.confirm(plan, "2026-12-23", 200)
        with self.db:
            self.db.execute("DELETE FROM nutrition_future_plan WHERE id=?", (plan,))
        self.assertEqual(self.counts(), (0, 0, 0))
        self.assertEqual(self.remaining(), 400000)

    def test_actual_deduction_only_once_and_rejects_overdraw(self):
        first = self.plan("2026-12-23")
        second = self.plan("2026-12-23")
        self.confirm(first, "2026-12-23", 300)
        with self.assertRaises(ValueError):
            self.confirm(first, "2026-12-23", 300)
        with self.assertRaises(ValueError):
            self.confirm(second, "2026-12-23", 300)
        self.assertEqual(self.remaining(), 100000)
        self.assertEqual(self.counts(), (1, 1, 1))
        self.confirm(second, "2026-12-23", 100)
        self.assertEqual(self.remaining(), 0)
        self.assertEqual(self.counts(), (0, 2, 2))
        self.assertEqual(self.db.execute("SELECT SUM(grams*kcal/100) FROM nutrition_entries").fetchone()[0], 800)

    def test_failed_confirmation_preserves_plan_and_stock(self):
        plan = self.plan("2026-12-23")
        with self.assertRaises(RuntimeError):
            self.confirm(plan, "2026-12-23", 300, fail_after_log=True)
        self.assertEqual(self.counts(), (1, 0, 0))
        self.assertEqual(self.remaining(), 400000)

    def test_actual_product_does_not_change_stock(self):
        plan = self.plan("2026-12-23", kind="PRODUCT")
        self.confirm(plan, "2026-12-23", 120)
        self.assertEqual(self.counts(), (0, 1, 0))
        self.assertEqual(self.remaining(), 400000)
        self.assertEqual(self.db.execute("SELECT grams FROM nutrition_entries").fetchone()[0], 120)


if __name__ == "__main__":
    unittest.main()
