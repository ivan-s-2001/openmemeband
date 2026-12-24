"""V24 actual migration SQL and aggregate/entry concurrency and rollback contracts."""
import re
import sqlite3
import tempfile
import threading
import unittest
from pathlib import Path

HEALTH = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/club/touchtech/openmemeband/health"
SOURCE = (HEALTH / "WaterDiaryStore.kt").read_text()
DDL = re.findall(r'db.execSQL\((?:"""(.*?)"""|"([^"]+)")\)', SOURCE, re.S)
DAY = "2026-12-24"
OLD = "2026-12-20"


class WaterDiary(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.path = Path(self.temp.name) / "health.db"
        self.db = sqlite3.connect(self.path, isolation_level=None)
        self.db.execute("CREATE TABLE nutrition_water(day TEXT PRIMARY KEY, ml INTEGER NOT NULL)")
        self.db.execute("CREATE TABLE nutrition_targets(id INTEGER PRIMARY KEY, kcal REAL, protein REAL, fat REAL, carbs REAL, water_ml INTEGER, mode TEXT, strategy TEXT)")
        self.db.execute("CREATE TABLE nutrition_day_targets(day TEXT PRIMARY KEY, kcal REAL, protein REAL, fat REAL, carbs REAL, water_ml INTEGER)")
        self.db.execute("INSERT INTO nutrition_water VALUES(?, 500)", (OLD,))
        self.db.execute("INSERT INTO nutrition_water VALUES('2026-12-21', 0)")
        self.db.execute("INSERT INTO nutrition_targets VALUES(1, 2000, 100, 60, 200, 1800, 'ESTIMATED', 'BALANCED')")
        self.db.execute("INSERT INTO nutrition_day_targets VALUES(?, 1600, 85, 50, 180, 1600)", (OLD,))
        self.migrate()

    def tearDown(self):
        self.db.close()
        self.temp.cleanup()

    def migrate(self):
        for multiline, single in DDL:
            self.db.execute(multiline or single)

    def verify_total(self, day, expected):
        row = self.db.execute("SELECT ml FROM nutrition_water WHERE day=?", (day,)).fetchone()
        ledger = self.db.execute("SELECT COALESCE(SUM(ml),0) FROM nutrition_water_entries WHERE day=?", (day,)).fetchone()[0]
        self.assertEqual(row[0] if row else 0, expected)
        self.assertEqual(ledger, expected)

    def mutation(self, db, day, ml, old=None, crash=False):
        db.execute("BEGIN IMMEDIATE")
        try:
            row = db.execute("SELECT ml FROM nutrition_water WHERE day=?", (day,)).fetchone()
            current = row[0] if row else 0
            if old:
                ident, old_ml = old
                total = current-old_ml+ml
                if ml:
                    n = db.execute("UPDATE nutrition_water_entries SET ml=? WHERE id=? AND day=? AND ml=?", (ml, ident, day, old_ml)).rowcount
                else:
                    n = db.execute("DELETE FROM nutrition_water_entries WHERE id=? AND day=? AND ml=?", (ident, day, old_ml)).rowcount
                if n != 1:
                    raise ValueError("stale")
            else:
                total = current+ml
                if ml <= 0:
                    raise ValueError("amount")
                db.execute("INSERT INTO nutrition_water_entries(day,ml,recorded_at) VALUES(?,?,123456789)", (day,ml))
            if not 0 <= total <= 20000 or crash:
                raise ValueError("range or interrupted")
            db.execute("INSERT OR REPLACE INTO nutrition_water VALUES(?,?)", (day,total))
            db.execute("COMMIT")
        except Exception:
            db.execute("ROLLBACK")
            raise

    def test_migration_preserves_old_days_without_timestamp(self):
        self.assertEqual(self.db.execute("SELECT day,ml,recorded_at FROM nutrition_water_entries").fetchall(), [(OLD,500,None)])
        self.migrate()
        self.verify_total(OLD,500)
        self.verify_total("2026-12-21",0)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM nutrition_water_entries").fetchone()[0],1)

    def test_same_amount_distinct_entries_and_stale_edits(self):
        self.mutation(self.db, DAY, 250)
        self.mutation(self.db, DAY, 250)
        rows=self.db.execute("SELECT id,ml FROM nutrition_water_entries WHERE day=?", (DAY,)).fetchall()
        self.assertEqual(len(rows),2)
        self.mutation(self.db, DAY, 500, rows[0])
        with self.assertRaises(ValueError):
            self.mutation(self.db, DAY, 0, rows[0])
        self.mutation(self.db, DAY, 0, rows[1])
        self.verify_total(DAY,500)
        self.verify_total(OLD,500)

    def test_different_days_and_atomic_rollback(self):
        self.mutation(self.db, OLD, 125)
        self.verify_total(OLD,625)
        with self.assertRaises(ValueError): self.mutation(self.db, DAY, 500, crash=True)
        self.verify_total(DAY,0)
        self.mutation(self.db, DAY, 20000)
        with self.assertRaises(ValueError): self.mutation(self.db, DAY, 1)
        self.verify_total(DAY,20000)

    def test_concurrent_adds_not_lost(self):
        failures=[]
        def writer():
            db=sqlite3.connect(self.path, isolation_level=None,timeout=10)
            try:
                for _ in range(20): self.mutation(db, DAY, 100)
            except Exception as e: failures.append(e)
            finally: db.close()
        a,b=threading.Thread(target=writer),threading.Thread(target=writer)
        a.start();b.start();a.join();b.join()
        self.assertFalse(failures)
        self.verify_total(DAY,4000)

    def test_goal_write_preserves_other_targets_and_history(self):
        with self.db:
            self.db.execute("UPDATE nutrition_targets SET water_ml=2100 WHERE id=1")
            self.db.execute("UPDATE nutrition_day_targets SET water_ml=NULL WHERE day=?", (OLD,))
        self.assertEqual(self.db.execute("SELECT kcal,protein,fat,carbs,water_ml,mode,strategy FROM nutrition_targets").fetchone(),(2000,100,60,200,2100,"ESTIMATED","BALANCED"))
        self.assertEqual(self.db.execute("SELECT kcal,protein,fat,carbs,water_ml FROM nutrition_day_targets WHERE day=?", (OLD,)).fetchone(),(1600,85,50,180,None))
        self.verify_total(OLD,500)


if __name__ == "__main__":
    unittest.main()
