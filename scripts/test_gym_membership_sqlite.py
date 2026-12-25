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
        # Schema v25 appends tables without rewriting legacy visit history.
        for sql in re.findall(r'db.execSQL\("(CREATE TABLE IF NOT EXISTS gym_.*?)"\)', SOURCE.read_text()):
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

    def test_new_tariff_and_term_commit_together_or_rollback(self):
        self.db.commit()
        with self.assertRaises(sqlite3.IntegrityError):
            with self.db:
                tariff = self.db.execute("INSERT INTO gym_tariffs(gym,name,visits,price_kopecks,days) VALUES('studio','new',2,140000,5)").lastrowid
                self.db.execute("INSERT INTO gym_terms(tariff_id,gym,name,visits,price_kopecks,days,start_day,end_day) VALUES(?,?,?,?,?,?,?,?)",
                    (tariff,'studio','new',2,140000,5,20,19))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_tariffs").fetchone()[0],1)
        with self.db:
            tariff = self.db.execute("INSERT INTO gym_tariffs(gym,name,visits,price_kopecks,days) VALUES('studio','new',2,140000,5)").lastrowid
            self.db.execute("INSERT INTO gym_terms(tariff_id,gym,name,visits,price_kopecks,days,start_day,end_day) VALUES(?,?,?,?,?,?,?,?)",
                (tariff,'studio','new',2,140000,5,20,24))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_tariffs").fetchone()[0],2)
        self.assertEqual(self.db.execute("SELECT gym,visits,price_kopecks,start_day,end_day FROM gym_terms WHERE tariff_id=?",(tariff,)).fetchone(),
            ('studio',2,140000,20,24))

    def _auto_finish(self, session, day):
        # Exercise the store's exact selection and undo predicates against real SQLite.
        location = self.db.execute("SELECT in_gym FROM gym_training_locations WHERE session_id=?", (session,)).fetchone()
        if not location or not location[0]:
            return
        existing_sql = re.search(r'rawQuery\("(SELECT id FROM gym_visits WHERE day=.*?)"', SOURCE.read_text()).group(1)
        existing = self.db.execute(existing_sql, (day,)).fetchone()
        if existing:
            visit = existing[0]
        else:
            term_sql = re.search(r'rawQuery\("""(SELECT t.id FROM gym_terms t WHERE .*?)"""', SOURCE.read_text(), re.S).group(1)
            term = self.db.execute(term_sql, (day,)).fetchone()
            if not term:
                return
            visit = self.visit(term[0], day).lastrowid
            self.db.execute("INSERT INTO gym_automatic_visits VALUES(?)", (visit,))
        self.db.execute("UPDATE gym_training_locations SET visit_id=? WHERE session_id=?", (visit, session))

    def _remove_training(self, session):
        row = self.db.execute("SELECT visit_id FROM gym_training_locations WHERE session_id=?", (session,)).fetchone()
        self.db.execute("DELETE FROM gym_training_locations WHERE session_id=?", (session,))
        if row and row[0]:
            where = re.search(r'"(id=\? AND voided_at IS NULL AND EXISTS\(SELECT 1 FROM gym_automatic_visits.*?\))"', SOURCE.read_text()).group(1)
            self.db.execute("UPDATE gym_visits SET voided_at=1 WHERE " + where, (row[0],) * 3)

    def test_v25_start_finish_cancel_and_delete_same_day(self):
        for session, place in [("gym1", 1), ("home", 0), ("cancelled", 1), ("gym2", 1)]:
            self.db.execute("INSERT INTO gym_training_locations(session_id,in_gym) VALUES(?,?)", (session, place))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits").fetchone()[0], 0)
        self._remove_training("cancelled")
        self._auto_finish("home", 10)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits").fetchone()[0], 0)
        self._auto_finish("gym1", 10)
        self._auto_finish("gym2", 10)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits WHERE voided_at IS NULL").fetchone()[0], 1)
        self._remove_training("gym1")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits WHERE voided_at IS NULL").fetchone()[0], 1)
        self._remove_training("gym2")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits WHERE voided_at IS NULL").fetchone()[0], 0)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits").fetchone()[0], 1)

    def test_manual_visit_survives_training_delete_and_old_pass_survives_migration(self):
        self.visit(1, 10)
        self.db.execute("INSERT INTO gym_training_locations(session_id,in_gym) VALUES('gym',1)")
        self._auto_finish('gym', 10)
        self._remove_training('gym')
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits WHERE voided_at IS NULL").fetchone()[0], 1)
        self.assertEqual(self.db.execute("SELECT gym,name,visits FROM gym_terms").fetchone(), ('gym','12',2))

    def test_expired_or_exhausted_does_not_break_saved_workout(self):
        self.visit(1, 10)
        self.visit(1, 11)
        self.db.execute("INSERT INTO gym_training_locations(session_id,in_gym) VALUES('gym',1)")
        self._auto_finish('gym', 12)
        self.assertIsNone(self.db.execute("SELECT visit_id FROM gym_training_locations WHERE session_id='gym'").fetchone()[0])
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM gym_visits WHERE voided_at IS NULL").fetchone()[0], 2)

if __name__ == "__main__":
    unittest.main()
