"""Verify the shipped independent OFF database, not a mock provider."""
import gzip
import hashlib
import json
import re
import sqlite3
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/food_catalog"

class OfflineFoodCatalogTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        m = json.loads((ASSETS / "manifest.json").read_text())
        cls.manifest = m
        pieces = [ASSETS / name for name in m["parts"]]
        assert all(p.stat().st_size <= 512*1024 for p in pieces)
        zipped = b"".join(p.read_bytes() for p in pieces)
        assert len(zipped) == m["compressedBytes"]
        data = gzip.decompress(zipped)
        assert len(data) == m["databaseBytes"]
        assert hashlib.sha256(data).hexdigest() == m["sha256"]
        path = Path(cls.tmp.name) / "seed.sqlite"
        path.write_bytes(data)
        cls.db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)

    @classmethod
    def tearDownClass(cls):
        cls.db.close()
        cls.tmp.cleanup()

    def test_records_and_integrity(self):
        self.assertEqual(self.db.execute("PRAGMA integrity_check").fetchone()[0], "ok")
        self.assertEqual(self.manifest["databaseLicense"], "ODbL-1.0")
        rows = self.db.execute("SELECT code,gtin,kcal,protein,fat,carbs,market_ru,sugars,salt,saturated_fat,fiber FROM products").fetchall()
        self.assertEqual(self.manifest["format"], 2)
        self.assertEqual(len(rows), self.manifest["records"])
        self.assertGreater(len(rows), 10018)
        self.assertLessEqual(len(rows), 80000)
        self.assertEqual(len({r[1] for r in rows}), len(rows))
        complete = sum(all(n is not None for n in r[2:6]) for r in rows)
        self.assertEqual(complete, self.manifest["completeCore"])
        self.assertGreater(complete, 10000)
        self.assertEqual(sum(r[6] for r in rows), self.manifest["marketRussia"])
        self.assertGreater(sum(r[6] for r in rows), 10000)
        self.assertEqual(self.manifest["optionalKnown"],
                         {name:sum(r[index] is not None for r in rows) for name,index in
                          (("sugars",7),("salt",8),("saturatedFat",9),("fiber",10))})
        self.assertTrue(all(v>0 for v in self.manifest["optionalKnown"].values()))
        self.assertTrue(any(r[2] is None for r in rows))  # incomplete identity is not fabricated as zero
        for code,gtin,kcal,p,f,c,ru,sugars,salt,sat,fiber in rows:
            self.assertTrue(len(code) in (8,12,13,14) and re.fullmatch("[0-9]+",code))
            self.assertEqual(sum(int(x)*(3 if i%2 else 1) for i,x in enumerate(reversed(code)))%10,0)
            self.assertEqual(gtin,code.zfill(14))
            self.assertTrue(kcal is None or 0<=kcal<=950)
            self.assertTrue(all(0<=v<=100 for v in (p,f,c,sugars,salt,sat,fiber) if v is not None))
            self.assertLessEqual(sum(v for v in (p,f,c) if v is not None),100.5)
            if sugars is not None and c is not None: self.assertLessEqual(sugars,c+0.5)
            if sat is not None and f is not None: self.assertLessEqual(sat,f+0.5)
            self.assertIn(ru,(0,1))

    def test_actual_barcode_prefix_and_russian_name(self):
        result = self.db.execute("SELECT name,brand,kcal,protein,fat,carbs FROM products WHERE gtin=?",("4602048004345".zfill(14),)).fetchone()
        self.assertEqual(result,("Творог обезжиренный","Светаево",89.7,18.0,0.5,3.3))
        rows = self.db.execute("SELECT p.name FROM search s JOIN products p ON p.id=s.docid WHERE s.label MATCH ? ORDER BY length(p.name), p.id LIMIT 160",("твор* светаев*",)).fetchall()
        self.assertTrue(any("Творог" in r[0] for r in rows))
        rows = self.db.execute("SELECT code FROM products WHERE code >= ? AND code < ? ORDER BY code LIMIT 100",("46020","46020:")).fetchall()
        self.assertTrue(rows and all(r[0].startswith("46020") for r in rows))

    def test_bounded_fuzzy_candidates(self):
        # A misspelled Russian ingredient is recoverable from the trigram candidates,
        # but final search acceptance remains the existing Kotlin fuzzy ranker.
        word = "светеаво"
        grams = sorted(set(word[i:i+3] for i in range(len(word)-2)))
        q = ",".join("?" for _ in grams)
        rows = self.db.execute(f"SELECT p.brand FROM (SELECT id, count(*) hits FROM gram WHERE token IN ({q}) GROUP BY id ORDER BY hits DESC, id LIMIT 200) g JOIN products p ON p.id=g.id",grams).fetchall()
        self.assertLessEqual(len(rows),200)
        self.assertTrue(any(r[0] and "Светаево" in r[0] for r in rows))

    def test_short_transposition_and_non_full_numeric_prefix(self):
        rows = self.db.execute("SELECT p.name FROM search s JOIN products p ON p.id=s.docid WHERE s.label MATCH ? ORDER BY length(p.name), p.id LIMIT 40",("сыр",)).fetchall()
        self.assertTrue(any("сыр" in r[0].lower() for r in rows))
        prefix = "4602048004"
        rows = self.db.execute("SELECT code FROM products WHERE code >= ? AND code < ? ORDER BY code LIMIT 100",(prefix,prefix+":")).fetchall()
        self.assertTrue(rows and all(r[0].startswith(prefix) for r in rows))

if __name__ == "__main__":
    unittest.main()
