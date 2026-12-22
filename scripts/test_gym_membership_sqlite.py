#!/usr/bin/env python3
import re
import sqlite3
import unittest
from pathlib import Path

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/club/touchtech/openmemeband/health/GymMembershipStore.kt"

class Membership(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.execute("CREATE TABLE old_history (id INTEGER PRIMARY KEY)")
        self.db.execute("INSERT INTO old_history VALUES(5)")
        for sql in re.findall(r'db.execSQL\("""(CREATE .*?)"""\)', SOURCE.read_text(), re.S):
            self.db.execute(sql)
        self.db.execute("INSERT INTO gym_tariffs VALUES(1,'gym','12',2,100000,5)")
        self.db.execute("INSERT INTO gym_terms VALUES(1,1,'gym','12',2,100000,5,10,14)")

    def visit(self, term, day):
        return self.db.execute("INSERT INTO gym_visits(term_id,day) VALUES(?,?)",(term,day))

    def test_limit_duplicate_and_correction(self):
        row = self.visit(1,10)
        self.assertRaises(sqlite3.IntegrityError,self.visit,1,10)
        self.visit(1,14)
        self.assertRaises(sqlite3.IntegrityError,self.visit,1,12)
        self.db.execute("UPDATE gym_visits SET voided_at=1 WHERE id=?",(row.lastrowid,))
        self.visit(1,12)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits WHERE voided_at IS NULL").fetchone()[0],2)

    def test_expired_unknown_term_and_migration(self):
        for day in [9,15]:
            self.assertRaises(sqlite3.IntegrityError,self.visit,1,day)
        self.assertRaises(sqlite3.IntegrityError,self.visit,99,10)
        self.assertEqual(self.db.execute("SELECT id FROM old_history").fetchone()[0],5)

    def test_renewal_immutable_tariff_and_unlimited(self):
        self.db.execute("UPDATE gym_tariffs SET visits=NULL,price_kopecks=120000 WHERE id=1")
        self.db.execute("INSERT INTO gym_terms VALUES(2,1,'gym','12',NULL,120000,5,15,19)")
        self.assertEqual(self.db.execute("SELECT visits,price_kopecks FROM gym_terms WHERE id=1").fetchone(),(2,100000))
        for day in range(15,20):
            self.visit(2,day)
        self.assertRaises(sqlite3.IntegrityError,self.visit,2,20)
        self.assertRaises(sqlite3.IntegrityError,self.db.execute,"INSERT INTO gym_terms VALUES(3,1,'gym','12',NULL,120000,5,15,19)")

if __name__ == "__main__":
    unittest.main()
