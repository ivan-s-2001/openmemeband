"""Validate the actual V22 additive DDL and read/write isolation from prior meal plans."""
import re
import sqlite3
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
HEALTH = ROOT / "app/src/main/kotlin/club/touchtech/openmemeband/health"

class ManualShopping(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        plan = (HEALTH / "FutureMealPlanStore.kt").read_text()
        ddl = re.search(r'execSQL\("""(CREATE TABLE IF NOT EXISTS nutrition_future_plan .*?)"""\)', plan,re.S).group(1)
        self.db.execute(ddl)
        self.db.execute("INSERT INTO nutrition_future_plan(day,meal,name,kind,quantity) VALUES('2027-01-01','LUNCH','Old lunch','RECIPE',50)")
        source = (HEALTH / "ManualShoppingStore.kt").read_text()
        self.db.execute(re.search(r'execSQL\("""(CREATE TABLE IF NOT EXISTS nutrition_shopping_notes .*?)"""\)',source,re.S).group(1))
        self.db.execute(re.search(r'execSQL\("(CREATE INDEX IF NOT EXISTS nutrition_shopping_notes_.*?)"\)',source).group(1))

    def add(self,name,amount=None):
        keys = (name.lower().strip(), (amount or "").lower().strip())
        if self.db.execute("SELECT 1 FROM nutrition_shopping_notes WHERE purchased=0 AND name_key=? AND amount_key=?",keys).fetchone():
            return
        self.db.execute("INSERT INTO nutrition_shopping_notes(name,amount,name_key,amount_key) VALUES(?,?,?,?)",(name,amount,*keys))

    def test_existing_plan_preserved_and_no_auto_import(self):
        self.assertEqual(self.db.execute("SELECT name,quantity FROM nutrition_future_plan").fetchone(),("Old lunch",50))
        self.assertEqual(self.db.execute("SELECT count(*) FROM nutrition_shopping_notes").fetchone()[0],0)
        self.add("Молоко","2 пачки")
        self.assertEqual(self.db.execute("SELECT count(*) FROM nutrition_future_plan").fetchone()[0],1)

    def test_bought_repeat_and_independent_free_text_quantities(self):
        self.add("Молоко","2 пачки")
        self.add("молоко","2 пачки")
        self.add("Молоко","1 литр")
        self.assertEqual(self.db.execute("SELECT count(*) FROM nutrition_shopping_notes").fetchone()[0],2)
        self.db.execute("UPDATE nutrition_shopping_notes SET purchased=1 WHERE id=1")
        self.add("Молоко","2 пачки")
        self.assertEqual(self.db.execute("SELECT count(*) FROM nutrition_shopping_notes").fetchone()[0],3)

    def test_edit_preserves_checkbox_and_remove_is_local(self):
        self.add("Яйца")
        self.db.execute("UPDATE nutrition_shopping_notes SET purchased=1 WHERE id=1")
        self.db.execute("UPDATE nutrition_shopping_notes SET name='Яйца С0',amount='10 шт',name_key='яйца с0',amount_key='10 шт' WHERE id=1")
        self.assertEqual(self.db.execute("SELECT name,amount,purchased FROM nutrition_shopping_notes").fetchone(),("Яйца С0","10 шт",1))
        self.db.execute("DELETE FROM nutrition_shopping_notes WHERE id=1")
        self.assertEqual(self.db.execute("SELECT count(*) FROM nutrition_shopping_notes").fetchone()[0],0)
        self.assertEqual(self.db.execute("SELECT count(*) FROM nutrition_future_plan").fetchone()[0],1)

if __name__ == "__main__":
    unittest.main()
