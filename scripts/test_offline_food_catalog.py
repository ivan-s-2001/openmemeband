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
        rows = self.db.execute("SELECT code,gtin,kcal,protein,fat,carbs,market_ru FROM products").fetchall()
        self.assertEqual(len(rows), 10018)
        self.assertEqual(len({r[1] for r in rows}), len(rows))
        for code,gtin,kcal,p,f,c,ru in rows:
            self.assertTrue(len(code) in (8,12,13,14) and re.fullmatch("[0-9]+",code))
            self.assertEqual(sum(int(x)*(3 if i%2 else 1) for i,x in enumerate(reversed(code)))%10,0)
            self.assertEqual(gtin,code.zfill(14))
            self.assertTrue(0<=kcal<=950 and all(0<=v<=100 for v in (p,f,c)) and p+f+c<=105 and ru==1)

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

if __name__ == "__main__":
    unittest.main()
