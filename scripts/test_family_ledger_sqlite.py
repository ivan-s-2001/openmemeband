#!/usr/bin/env python3
"""Exercise the actual Android DDL via desktop SQLite; Android integration remains a device test."""
import re
import sqlite3
import unittest
from pathlib import Path

FAMILY = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/club/touchtech/openmemeband/family"

class Ledger(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.executescript("""
        CREATE TABLE nutrition_batches(id INTEGER PRIMARY KEY, cooked_units INTEGER,remaining_units INTEGER
            CHECK(remaining_units >= 0 AND remaining_units <= cooked_units));
        CREATE TABLE nutrition_recipe_templates(id INTEGER PRIMARY KEY, name TEXT);
        CREATE TABLE nutrition_foods(id INTEGER PRIMARY KEY, name TEXT);
        """)
        for filename in ["FamilyStore.kt", "FamilyLedgerStore.kt", "FamilyOperations.kt", "FamilyProductStore.kt"]:
            for sql in re.findall(r'execSQL\("""(CREATE .*?)"""\)', (FAMILY / filename).read_text(), re.S):
                self.db.execute(sql)
        self.db.execute("INSERT INTO nutrition_batches VALUES(1,400000,400000)")
        self.db.execute("INSERT INTO family_objects VALUES('g','batch',1,'b')")
        self.db.commit()

    def deduct(self, peer, op, units):
        # Equivalent owner transaction: immutable digest and applied/rejected receipt.
        with self.db:
            row = self.db.execute("SELECT digest,accepted FROM family_receipts WHERE group_id='g' AND peer=? AND operation=?",(peer,op)).fetchone()
            if row:
                return row[0] == units and row[1] == 1
            accepted = self.db.execute("UPDATE nutrition_batches SET remaining_units=remaining_units-? WHERE id=1 AND remaining_units>=?",(units,units)).rowcount
            self.db.execute("INSERT INTO family_receipts VALUES('g',?,?,?,?)",(peer,op,units,accepted))
            return bool(accepted)

    def test_receipt_replay_overdraw_and_correction(self):
        self.assertTrue(self.deduct("a","op",300000))
        self.assertTrue(self.deduct("a","op",300000)) # lost ack
        self.assertFalse(self.deduct("a","op",200000)) # changed payload
        self.assertFalse(self.deduct("b","op",300000))
        self.assertFalse(self.deduct("b","op",300000)) # retry rejected
        self.assertTrue(self.deduct("b","corrected",100000))
        self.assertEqual(self.db.execute("SELECT remaining_units FROM nutrition_batches").fetchone()[0],0)
        events = self.db.execute("SELECT revision,kind,stock_before,stock_after FROM family_events ORDER BY revision").fetchall()
        self.assertEqual(events,[(1,"SHARE_BATCH",None,400000),(2,"STOCK",400000,100000),(3,"STOCK",100000,0)])

    def test_owner_yield_and_tombstone(self):
        self.assertTrue(self.deduct("a","op",300000))
        with self.db:
            self.db.execute("UPDATE nutrition_batches SET cooked_units=500000,remaining_units=200000 WHERE id=1")
            self.db.execute("DELETE FROM family_objects WHERE group_id='g' AND global_id='b'")
        self.assertEqual(self.db.execute("SELECT kind,stock_before,stock_after FROM family_events ORDER BY revision").fetchall()[-2:],
                         [("YIELD",100000,200000),("UNSHARE_BATCH",None,None)])
        self.assertRaises(sqlite3.IntegrityError,self.db.execute,"UPDATE nutrition_batches SET remaining_units=-1000 WHERE id=1")

    def test_product_revision_and_tombstones(self):
        with self.db:
            self.db.execute("INSERT INTO nutrition_foods VALUES(4,'local')")
            self.db.execute("INSERT INTO family_objects VALUES('g','product',4,'p')")
            self.db.execute("UPDATE nutrition_foods SET name='edited' WHERE id=4")
            self.db.execute("DELETE FROM nutrition_foods WHERE id=4")
            self.db.execute("INSERT INTO family_published_products VALUES('g','remote',X'01',0)")
            self.db.execute("UPDATE family_published_products SET content=X'02' WHERE group_id='g' AND global_id='remote'")
            self.db.execute("UPDATE family_published_products SET removed=1 WHERE group_id='g' AND global_id='remote'")
        self.assertEqual(self.db.execute("SELECT kind FROM family_events ORDER BY revision").fetchall(),
                         [("SHARE_BATCH",),("SHARE_PRODUCT",),("EDIT_PRODUCT",),("UNSHARE_PRODUCT",),
                          ("SHARE_PRODUCT",),("EDIT_PRODUCT",),("UNSHARE_PRODUCT",)])
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM family_published_products WHERE removed=0").fetchone()[0],0)
        self.assertRaises(sqlite3.IntegrityError,self.db.execute,"INSERT INTO family_published_products VALUES('g','remote',X'03',0)")

    def test_recipe_tombstone_survives_pruning_and_old_seed(self):
        with self.db:
            self.db.execute("INSERT INTO nutrition_recipe_templates VALUES(1,'recipe')")
            self.db.execute("INSERT INTO family_objects VALUES('g','recipe',1,'r')")
            self.db.execute("DELETE FROM family_objects WHERE group_id='g' AND global_id='r'")
            for i in range(2200):
                self.db.execute("UPDATE nutrition_batches SET remaining_units=? WHERE id=1",(399999 if i%2==0 else 400000,))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM family_events WHERE global_id='r'").fetchone()[0],0)
        query = re.search(r'db.rawQuery\("""(SELECT 1 FROM family_recipe_tombstones.*?)"""', (FAMILY/"FamilyStore.kt").read_text(), re.S).group(1)
        self.assertIsNotNone(self.db.execute(query,("g","r")*3).fetchone())
        self.assertIsNone(self.db.execute(query,("g","new")*3).fetchone())
        self.assertIsNone(self.db.execute(query,("other","r")*3).fetchone())
        # Migration seeds historical owner unshares still in the old journal.
        self.db.execute("INSERT INTO family_events VALUES('old',1,'old-r','UNSHARE_RECIPE',NULL,NULL)")
        seed = re.search(r'execSQL\("""(INSERT OR IGNORE INTO family_recipe_tombstones.*?NOT EXISTS\(.*?\))"""',
                         (FAMILY/"FamilyLedgerStore.kt").read_text(), re.S).group(1)
        self.db.execute(seed)
        self.assertIsNotNone(self.db.execute(query,("old","old-r")*3).fetchone())

    def test_crash_rolls_back_stock_and_event(self):
        with self.assertRaises(RuntimeError):
            with self.db:
                self.db.execute("UPDATE nutrition_batches SET remaining_units=100000 WHERE id=1")
                raise RuntimeError("crash before commit")
        self.assertEqual(self.db.execute("SELECT remaining_units FROM nutrition_batches").fetchone()[0],400000)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM family_events").fetchone()[0],1)

if __name__ == "__main__":
    unittest.main()
