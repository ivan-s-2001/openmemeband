#!/usr/bin/env python3
"""Exercise the Android quick-log DDL and equivalent SQLite diary transactions."""
import re
import sqlite3
import unittest
from pathlib import Path

STORE = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/club/touchtech/openmemeband/health/NutritionStore.kt"
TEXT = STORE.read_text()

class QuickDiary(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.executescript("""
        CREATE TABLE nutrition_foods(id INTEGER PRIMARY KEY, name TEXT, cooked_grams REAL);
        CREATE TABLE nutrition_entries(id INTEGER PRIMARY KEY, day TEXT, meal TEXT, food_id INTEGER,
            name TEXT, grams REAL CHECK(grams>0),kcal REAL,protein REAL,fat REAL,carbs REAL);
        CREATE TABLE nutrition_batches(id INTEGER PRIMARY KEY, remaining_units INTEGER);
        CREATE TABLE nutrition_batch_entries(entry_id INTEGER PRIMARY KEY, batch_id INTEGER, units INTEGER);
        INSERT INTO nutrition_foods VALUES(4,'curd',NULL);
        INSERT INTO nutrition_entries VALUES(1,'2026-12-22','DINNER',4,'curd',150,100,10,5,6);
        INSERT INTO nutrition_entries VALUES(2,'2026-12-22','DINNER',NULL,'soup',300,50,5,2,4);
        INSERT INTO nutrition_entries VALUES(3,'2026-12-20','LUNCH',4,'curd',70,100,10,5,6);
        INSERT INTO nutrition_batches VALUES(9,100000);
        INSERT INTO nutrition_batch_entries VALUES(2,9,300000);
        """)
        start = TEXT.index("internal fun createNutritionPreferenceTables")
        end = TEXT.index("internal fun HealthStore.nutritionProductPreferences", start)
        ddl = TEXT[start:end]
        for sql in re.findall(r'execSQL\("""(CREATE .*?)"""\)', ddl, re.S):
            self.db.execute(sql)
        for sql in re.findall(r'execSQL\("(CREATE .*?)"\)', ddl):
            self.db.execute(sql)
        self.db.commit()

    def test_existing_diary_survives_additive_schema_and_favorites_round_trip(self):
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM nutrition_entries").fetchone()[0], 3)
        self.db.execute("INSERT INTO nutrition_product_preferences(food_id,favorite,piece_grams) VALUES(4,1,55.0)")
        self.assertEqual(self.db.execute("SELECT favorite,piece_grams,package_grams FROM nutrition_product_preferences").fetchone(), (1,55.0,None))

    def test_last_actual_portion_by_entry_identity_not_calendar_date(self):
        start = TEXT.index("internal fun HealthStore.lastNutritionPortions")
        end = TEXT.index("/** Recently logged", start)
        query = re.search(r'rawQuery\("""(SELECT .*?)""", null\)', TEXT[start:end], re.S).group(1)
        self.assertEqual(self.db.execute(query).fetchall(), [(4,70.0)])

    def test_move_retains_same_batch_and_stock(self):
        with self.db:
            count = self.db.execute("UPDATE nutrition_entries SET day=?,meal=? WHERE id=? AND day=? AND meal=?",
                ("2026-12-23","LUNCH",2,"2026-12-22","DINNER")).rowcount
            self.assertEqual(count,1)
        self.assertEqual(self.db.execute("SELECT day,meal,kcal FROM nutrition_entries WHERE id=2").fetchone(), ("2026-12-23","LUNCH",50))
        self.assertEqual(self.db.execute("SELECT * FROM nutrition_batch_entries").fetchall(), [(2,9,300000)])
        self.assertEqual(self.db.execute("SELECT remaining_units FROM nutrition_batches").fetchone(), (100000,))

    def test_copy_does_not_add_link_or_deduct_again_and_failed_copy_rolls_back(self):
        with self.db:
            self.db.execute("""INSERT INTO nutrition_entries(day,meal,food_id,name,grams,kcal,protein,fat,carbs)
                SELECT '2026-12-23','DINNER',NULL,name,150,kcal,protein,fat,carbs FROM nutrition_entries WHERE id=2""")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM nutrition_batch_entries").fetchone(), (1,))
        self.assertEqual(self.db.execute("SELECT remaining_units FROM nutrition_batches").fetchone(), (100000,))
        with self.assertRaises(sqlite3.IntegrityError):
            with self.db:
                self.db.execute("INSERT INTO nutrition_entries(day,grams) VALUES('2026-12-23',150)")
                self.db.execute("INSERT INTO nutrition_entries(day,grams) VALUES('2026-12-23',0)")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM nutrition_entries").fetchone(), (4,))

if __name__ == "__main__":
    unittest.main()
