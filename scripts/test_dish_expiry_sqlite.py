"""Verify actual additive local expiry DDL and selection/reservation, with no stock mutation."""
import re
import sqlite3
import unittest
from pathlib import Path

HEALTH = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/club/touchtech/openmemeband/health"

class DishExpiry(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        source = (HEALTH / "PreparedDishStore.kt").read_text()
        ddl = re.search(r'execSQL\("""(CREATE TABLE IF NOT EXISTS nutrition_batches .*?)"""\)', source, re.S).group(1)
        self.db.execute(ddl)
        self.db.execute("ALTER TABLE nutrition_batches ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
        self.add(1, 200000)
        expiry = (HEALTH / "DishExpiryStore.kt").read_text()
        for sql in re.findall(r'execSQL\("(ALTER TABLE .*?)"\)', expiry):
            self.db.execute(sql)
        self.due = re.search(r'private const val DUE = "(.*?)"', expiry).group(1)
        self.db.execute("CREATE TABLE stock_events (id INTEGER)")
        self.db.execute("CREATE TRIGGER stock_only AFTER UPDATE OF remaining_units ON nutrition_batches BEGIN INSERT INTO stock_events VALUES(NEW.id); END;")

    def add(self, i, remaining):
        self.db.execute("INSERT INTO nutrition_batches(id,recipe_id,name,created_at,raw_grams,cooked_units,remaining_units,kcal,protein,fat,carbs) VALUES(?,2,'dish',1,400,400000,?,100,10,5,20)", (i,remaining))

    def select(self, tomorrow):
        return [r[0] for r in self.db.execute(f"SELECT id FROM nutrition_batches WHERE {self.due} ORDER BY id", (tomorrow,))]

    def reserve(self, tomorrow):
        return self.db.execute(f"UPDATE nutrition_batches SET expiry_reminded_on=expires_on WHERE {self.due}", (tomorrow,)).rowcount

    def test_existing_rows_keep_null_and_stock(self):
        self.assertEqual(self.db.execute("SELECT expires_on,expiry_reminded_on,remaining_units FROM nutrition_batches").fetchone(),(None,None,200000))
        self.assertEqual(self.select("2026-12-24"),[])

    def test_reservation_once_aggregates_only_active_due(self):
        for i, grams, date, archive in [(2,200000,"2026-12-24",0),(3,200000,"2026-12-23",0),(4,0,"2026-12-22",0),(5,300000,"2026-12-24",1),(6,400000,"2026-12-25",0),(7,100000,"2026-12-22",0)]:
            self.add(i,grams)
            self.db.execute("UPDATE nutrition_batches SET expires_on=?, archived=? WHERE id=?",(date,archive,i))
        self.assertEqual(self.select("2026-12-24"),[2,3,7])
        self.assertEqual(self.reserve("2026-12-24"),3)
        self.assertEqual(self.reserve("2026-12-24"),0)
        self.assertEqual(self.select("2026-12-23"),[])  # time zone went backward
        self.assertEqual(self.select("2027-01-01"),[6])
        self.assertEqual(self.db.execute("SELECT count(*) FROM stock_events").fetchone()[0],0)
        self.assertEqual(self.db.execute("SELECT remaining_units FROM nutrition_batches WHERE id=2").fetchone()[0],200000)

    def test_date_edit_clear_and_consumed_during_reservation(self):
        self.db.execute("UPDATE nutrition_batches SET expires_on='2026-12-23' WHERE id=1")
        self.assertEqual(self.reserve("2026-12-24"),1)
        self.db.execute("UPDATE nutrition_batches SET expires_on='2027-01-02',expiry_reminded_on=NULL WHERE id=1")
        self.assertEqual(self.select("2026-12-24"),[])
        self.assertEqual(self.select("2027-01-02"),[1])
        self.db.execute("UPDATE nutrition_batches SET remaining_units=0 WHERE id=1")
        self.assertEqual(self.reserve("2027-01-02"),0)
        self.db.execute("UPDATE nutrition_batches SET remaining_units=1000 WHERE id=1")
        self.assertEqual(self.reserve("2027-01-02"),1)
        self.db.execute("UPDATE nutrition_batches SET expires_on=NULL,expiry_reminded_on=NULL WHERE id=1")
        self.assertEqual(self.select("2027-12-31"),[])

if __name__ == "__main__":
    unittest.main()
