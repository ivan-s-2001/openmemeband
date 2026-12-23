#!/usr/bin/env python3
"""Exercise the exact targeted manual-record delete within real SQLite transactions."""
import pathlib
import re
import sqlite3
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/kotlin/club/touchtech/openmemeband/health"
STORE = (SRC / "ManualTrainingStore.kt").read_text()
MEMBERSHIP = (SRC / "GymMembershipStore.kt").read_text()
DELETE = re.search(r'db\.delete\(TABLE, "([^"]+)", arrayOf\("session:\$\{action\.id\}"\)\)', STORE)
assert DELETE is not None, "Session deletion must use the exact prefixed key and a bound parameter"

class HistoryDelete(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        for sql in re.findall(r'db.execSQL\("(CREATE (?:TABLE|INDEX) IF NOT EXISTS manual_training_[^"]+)"\)', STORE):
            self.db.execute(sql)
        for sql in re.findall(r'db.execSQL\("""(CREATE .*?)"""\)', MEMBERSHIP, re.S):
            self.db.execute(sql)
        self.db.execute("CREATE TABLE workouts(start INTEGER PRIMARY KEY, end_ts INTEGER)")
        self.db.execute("INSERT INTO workouts VALUES(10,30)")
        self.db.executemany("INSERT INTO manual_training_records VALUES(?,?,?,?)", [("draft", 1, 2, "draft"), ("session:old", 3, 4, "old"), ("session:other", 5, 6, "other")])
        self.db.executemany("INSERT INTO manual_training_library VALUES(?,?,?)", [("program:a", "program", "plan"), ("appointment:b", "appointment", "snapshot")])
        self.db.execute("INSERT INTO gym_tariffs VALUES(1,'gym','12',2,100000,5)")
        self.db.execute("INSERT INTO gym_terms VALUES(1,1,'gym','12',2,100000,5,10,14)")
        self.db.execute("INSERT INTO gym_visits(term_id,day) VALUES(1,10)")
        self.db.commit()

    def delete(self, session_id):
        return self.db.execute("DELETE FROM manual_training_records WHERE " + DELETE.group(1), ("session:" + session_id,)).rowcount

    def test_removal_preserves_other_facts_and_visits_and_draft(self):
        with self.db:
            self.assertEqual(self.delete("old"), 1)
        self.assertEqual(self.db.execute("SELECT id,payload FROM manual_training_records ORDER BY id").fetchall(), [("draft", "draft"), ("session:other", "other")])
        self.assertEqual(self.db.execute("SELECT payload FROM manual_training_library ORDER BY id").fetchall(), [("snapshot",), ("plan",)])
        self.assertEqual(self.db.execute("SELECT term_id,day,voided_at FROM gym_visits").fetchall(), [(1,10,None)])
        self.assertEqual(self.db.execute("SELECT start,end_ts FROM workouts").fetchall(), [(10,30)])
        self.assertEqual(self.delete("old"), 0)
        self.assertEqual(self.delete("draft"), 0)

    def test_rollback_restores_target_record(self):
        with self.assertRaises(RuntimeError):
            with self.db:
                self.assertEqual(self.delete("old"), 1)
                raise RuntimeError("write transaction interrupted")
        self.assertEqual(self.db.execute("SELECT payload FROM manual_training_records WHERE id=?", ("session:old",)).fetchone(), ("old",))

if __name__ == "__main__":
    unittest.main()
