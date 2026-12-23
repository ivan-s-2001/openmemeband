"""Pack the independently licensed, generated SQLite database into bounded APK assets."""
import gzip
import hashlib
import json
import sqlite3
from pathlib import Path

root = Path(__file__).resolve().parents[2]
assets = root / "app/src/main/assets/food_catalog"
source = assets / "off_ru_v2.sqlite"
manifest = json.loads((assets / "manifest.json").read_text())
raw = source.read_bytes()
assert 0 < len(raw) <= 100_000_000
with sqlite3.connect(f"file:{source}?mode=ro", uri=True) as db:
    assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)
    count, complete, market, sugars, salt, sat, fiber = db.execute("""
        SELECT count(*),sum(kcal IS NOT NULL AND protein IS NOT NULL AND fat IS NOT NULL AND carbs IS NOT NULL),
               sum(market_ru),count(sugars),count(salt),count(saturated_fat),count(fiber) FROM products
    """).fetchone()
    assert count <= 80000 and complete > 10000 and market > 10000
packed = gzip.compress(raw, compresslevel=9, mtime=0)
parts = [packed[i:i+512*1024] for i in range(0,len(packed),512*1024)]
assert len(parts) <= 100
for old in assets.glob("part-*.bin"):
    old.unlink()
names = []
for i,data in enumerate(parts):
    name=f"part-{i:02}.bin"
    (assets/name).write_bytes(data)
    names.append(name)
manifest.update(format=2,databaseBytes=len(raw),sha256=hashlib.sha256(raw).hexdigest(),
                compressedBytes=len(packed),parts=names,records=count,completeCore=complete,marketRussia=market,
                optionalKnown={"sugars":sugars,"salt":salt,"saturatedFat":sat,"fiber":fiber},
                selection="Russia-tagged or Russian GS1 registration prefix or Cyrillic name; max 80,000, prefer tagged and complete")
(assets/"manifest.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n")
source.unlink()
print(json.dumps(manifest,ensure_ascii=False,indent=2))
