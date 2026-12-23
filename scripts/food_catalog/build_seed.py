"""Reproducibly extract a compact, independent ODbL database from official OFF TSV.gz.
Usage: python scripts/food_catalog/build_seed.py downloaded-off-products.csv.gz
No network, no retailer APIs, no product descriptions or images. Source facts only.
"""
import csv
import gzip
import hashlib
import html
import json
import math
import re
import sqlite3
import sys
import unicodedata
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEST = ROOT / "app/src/main/assets/food_catalog"
DEST.mkdir(parents=True, exist_ok=True)
OUT = DEST / "off_ru_v1.sqlite"
# This checked-in version is a pinned snapshot. Refresh provenance explicitly for a new dump.
with open(sys.argv[1], "rb") as source:
    if hashlib.file_digest(source, "sha256").hexdigest() != "713700e3dad99eeb36ea993a37bc3ef1bff2f18bce684fcd965c7c4c7feeef2b":
        raise SystemExit("Unexpected source snapshot; refresh provenance before rebuilding")
OUT.unlink(missing_ok=True)
db = sqlite3.connect(OUT)
db.executescript("""
PRAGMA journal_mode=OFF;
PRAGMA synchronous=OFF;
CREATE TABLE products (
    id INTEGER PRIMARY KEY, code TEXT NOT NULL, gtin TEXT NOT NULL UNIQUE,
    name TEXT NOT NULL, brand TEXT, kcal REAL NOT NULL, protein REAL NOT NULL,
    fat REAL NOT NULL, carbs REAL NOT NULL, quantity TEXT, serving_size TEXT,
    categories TEXT, kj REAL, fiber REAL, polyols REAL, alcohol REAL,
    stores TEXT, market_ru INTEGER NOT NULL, updated INTEGER NOT NULL
);
CREATE INDEX products_code ON products(code);
CREATE VIRTUAL TABLE search USING fts4(label, tokenize=unicode61, prefix='2,3');
CREATE TABLE gram (token TEXT NOT NULL, id INTEGER NOT NULL, PRIMARY KEY(token,id)) WITHOUT ROWID;
""")
# Strong checksum + supported lengths; preserve original code and never coerce to numeric.
def gtin(code):
    if not code.isascii() or not code.isdigit() or len(code) not in (8,12,13,14): return None
    if sum(int(c)*(3 if i%2 else 1) for i,c in enumerate(code[::-1])) % 10: return None
    return code.zfill(14)

def label(x, limit):
    for _ in range(2): x = html.unescape(x)
    return "".join(c for c in x if not unicodedata.category(c).startswith("C")).strip()[:limit]

def words(x):
    return re.findall(r"[^\W_]+", x.lower().replace("ё","е"), flags=re.UNICODE)

def num(x,maximum):
    try:
        v=float(x)
        return v if math.isfinite(v) and 0<=v<=maximum else None
    except (ValueError,TypeError): return None

def fts_text(name,brand):
    return " ".join(words(name+" "+(brand or "")))

def grams(x):
    return {f"{word[i:i+3]}" for word in words(x) if len(word)>=3 for i in range(len(word)-2)}

def volume(quantity, categories):
    return bool(re.search(r"(?iu)[0-9]\s*(?:ml|cl|dl|l|мл|л)(?:$|[^\w])",quantity)) or any(x in categories for x in ("en:beverages","en:liquid-foods"))

stats=Counter()
stores=Counter()
rows={}
# Fields are the official CSV export names, with empty nutrition fields preserved as missing.
with gzip.open(sys.argv[1],"rt",encoding="utf-8",newline="") as stream:
    reader=csv.reader(stream,delimiter="\t")
    csv.field_size_limit(16*1024*1024)
    header=next(reader); ix={name:i for i,name in enumerate(header)}
    for row in reader:
        if len(row)!=len(header):
            stats["malformed_rows"]+=1
            continue
        def v(key): return row[ix[key]] if key in ix else ""
        country="en:russia" in v("countries_tags").split(",")
        if not country: continue
        stats["russia_tagged"]+=1
        code=v("code"); key=gtin(code)
        if key is None:
            stats["invalid_gtin"]+=1; continue
        name=label(v("product_name"),120)
        if not name or not any(c.isalpha() for c in name) or name.lower() in ("unknown","null","неизвестно","product","продукт"):
            stats["no_name"]+=1; continue
        brand=label(v("brands"),100) or None
        quantity=label(v("quantity"),80)
        cats=v("categories_tags").split(",")
        if volume(quantity,cats) or v("no_nutrition_data").lower() in ("1","on","true","yes"):
            stats["volume_or_no_nutrition"]+=1; continue
        kj=num(v("energy-kj_100g"),4184)
        kcal=num(v("energy-kcal_100g"),1000)
        if kcal is None:
            kcal=(kj if kj is not None else num(v("energy_100g"),4184))
            kcal=kcal/4.184 if kcal is not None else None
        protein=num(v("proteins_100g"),100)
        fat=num(v("fat_100g"),100)
        carbs=num(v("carbohydrates_100g"),100)
        if None in (kcal,protein,fat,carbs):
            stats["incomplete"]+=1; continue
        fiber=num(v("fiber_100g"),100); polyols=num(v("polyols_100g"),100); alcohol=num(v("alcohol_100g"),100)
        mass=protein+fat+carbs
        minimum=4*protein+9*fat+(4*max(0,carbs-fiber-polyols) if fiber is not None and polyols is not None else 0)
        maximum=4*protein+9*fat+4*carbs+max(0,100-mass)*(7 if alcohol else 3)
        if mass>105 or kcal>950 or (kj is not None and abs(kj/4.184-kcal)>max(45,max(kj/4.184,kcal)*.18)) or kcal<minimum-max(35,minimum*.15) or kcal>maximum+max(35,maximum*.15):
            stats["implausible"]+=1; continue
        if not (v("last_modified_t") or "").isdigit(): updated=0
        else: updated=int(v("last_modified_t"))
        # Country and actual store text are retained as evidence, not market availability.
        candidate=(code,key,name,brand,kcal,protein,fat,carbs,quantity,label(v("serving_size"),80),",".join(cats)[:1000],kj,fiber,polyols,alcohol,label(v("stores"),160),1,updated)
        old=rows.get(key)
        if old is not None:
            stats["duplicate_gtin"]+=1
            if old[-1]>updated: continue
        rows[key]=candidate
for r in sorted(rows.values(),key=lambda x:x[1]):
    cursor=db.execute("INSERT INTO products(code,gtin,name,brand,kcal,protein,fat,carbs,quantity,serving_size,categories,kj,fiber,polyols,alcohol,stores,market_ru,updated) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",r)
    i=cursor.lastrowid
    db.execute("INSERT INTO search(docid,label) VALUES(?,?)",(i,fts_text(r[2],r[3])))
    db.executemany("INSERT INTO gram(token,id) VALUES(?,?)",((g,i) for g in sorted(grams(r[2]+" "+(r[3] or "")))))
    for store in set(re.split(r"[,;]",r[15].lower().replace("ё","е"))):
        if store.strip(): stores[store.strip()]+=1
db.commit()
db.execute("VACUUM")
db.close()
stats.update({"retained":len(rows),"named_brands":sum(r[3] is not None for r in rows.values()),"cyrillic_names":sum(bool(re.search("[А-Яа-яЁё]",r[2])) for r in rows.values())})
print(json.dumps({"stats":stats,"store_tags":stores.most_common(100),"bytes":OUT.stat().st_size},ensure_ascii=False,indent=2))
