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
OUT = DEST / "off_ru_v2.sqlite"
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
    name TEXT NOT NULL, brand TEXT, kcal REAL, protein REAL,
    fat REAL, carbs REAL, quantity TEXT, serving_size TEXT,
    categories TEXT, kj REAL, fiber REAL, polyols REAL, alcohol REAL,
    stores TEXT, market_ru INTEGER NOT NULL, updated INTEGER NOT NULL,
    sugars REAL, salt REAL, saturated_fat REAL, product_unit TEXT, serving_unit TEXT, no_nutrition INTEGER NOT NULL, review INTEGER NOT NULL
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
RU_PREFIXES={str(n) for n in range(460,470)}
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
        code=v("code")
        # A GS1 registration prefix and a Cyrillic label expand useful Russian-language
        # coverage. Neither is proof of present Russian retail availability.
        ru_prefix=(code[1:4] if len(code)==14 else code[:3]) in RU_PREFIXES
        raw_name=v("product_name_ru") or v("product_name")
        cyrillic=bool(re.search(r"[А-Яа-яЁё]{3,}",raw_name))
        if not (country or ru_prefix or cyrillic): continue
        stats["relevant_candidates"]+=1
        if country: stats["russia_tagged"]+=1
        if ru_prefix: stats["russia_prefix"]+=1
        if cyrillic: stats["cyrillic"]+=1
        if v("obsolete").lower() in ("1","on","true","yes"): continue
        key=gtin(code)
        if key is None:
            stats["invalid_gtin"]+=1; continue
        name=label(raw_name,120)
        if not name or not any(c.isalpha() for c in name) or name.lower() in ("unknown","null","неизвестно","product","продукт"):
            stats["no_name"]+=1; continue
        brand=label(v("brands"),100) or None
        quantity=label(v("quantity"),80)
        cats=v("categories_tags").split(",")
        product_unit=label(v("product_quantity_unit"),16)
        serving_unit=label(v("serving_quantity_unit"),16)
        by_volume=volume(quantity,cats) or any(u.lower() in ("ml","cl","dl","l","fl oz","мл","л") for u in (product_unit,serving_unit))
        no_nutrition=v("no_nutrition_data").lower() in ("1","on","true","yes")
        if by_volume or no_nutrition: stats["volume_or_no_nutrition"]+=1
        kj=num(v("energy-kj_100g"),4184)
        kcal=num(v("energy-kcal_100g"),1000)
        if kcal is None:
            kcal=(kj if kj is not None else num(v("energy_100g"),4184))
            kcal=kcal/4.184 if kcal is not None else None
        protein=num(v("proteins_100g"),100)
        fat=num(v("fat_100g"),100)
        carbs=num(v("carbohydrates_100g"),100)
        fiber=num(v("fiber_100g"),100); polyols=num(v("polyols_100g"),100); alcohol=num(v("alcohol_100g"),100)
        sugars=num(v("sugars_100g"),100); salt=num(v("salt_100g"),100); sat=num(v("saturated-fat_100g"),100)
        # Retain exact identity if a label is incomplete or contradictory, but never invent,
        # guess per 100 ml as grams, or save a known impossible value as nutritional evidence.
        review=False
        if by_volume or no_nutrition:
            kcal=protein=fat=carbs=kj=fiber=polyols=alcohol=sugars=salt=sat=None
        elif None not in (kcal,protein,fat,carbs):
            mass=protein+fat+carbs
            minimum=4*protein+9*fat+(4*max(0,carbs-fiber-polyols) if fiber is not None and polyols is not None else 0)
            maximum=4*protein+9*fat+4*carbs+max(0,100-mass)*(7 if alcohol else 3)
            if mass>100.5 or kcal>950 or (kj is not None and abs(kj/4.184-kcal)>max(45,max(kj/4.184,kcal)*.18)) or kcal<minimum-max(35,minimum*.15) or kcal>maximum+max(35,maximum*.15):
                review=True
                kcal=protein=fat=carbs=kj=fiber=polyols=alcohol=sugars=salt=sat=None
                stats["implausible_identity_only"]+=1
        else:
            if kcal is not None and kcal>950: kcal=kj=None
            if sum(x for x in (protein,fat,carbs) if x is not None)>100.5:
                review=True;protein=fat=carbs=None
            stats["incomplete"]+=1
        if sugars is not None and carbs is not None and sugars>carbs+0.5: sugars=None
        if sat is not None and fat is not None and sat>fat+0.5: sat=None
        if not (v("last_modified_t") or "").isdigit(): updated=0
        else: updated=int(v("last_modified_t"))
        # Country and actual store text are retained as evidence, not market availability.
        candidate=(code,key,name,brand,kcal,protein,fat,carbs,quantity,label(v("serving_size"),80),",".join(cats)[:1000],kj,fiber,polyols,alcohol,label(v("stores"),160),int(country),updated,sugars,salt,sat,product_unit,serving_unit,int(no_nutrition),int(review))
        old=rows.get(key)
        if old is not None:
            stats["duplicate_gtin"]+=1
            if (sum(x is not None for x in old[4:8]),old[16],old[17])>(sum(x is not None for x in candidate[4:8]),candidate[16],updated): continue
        rows[key]=candidate
stats["unique_before_cap"]=len(rows)
# The bundled core is deliberately bounded for small phones. Complete/relevant labels first;
# all remaining products stay searchable through the live catalog.
selected=sorted(rows.values(),key=lambda r:(r[16],sum(x is not None for x in r[4:8]),bool(r[3]),r[17]),reverse=True)[:80000]
for r in sorted(selected,key=lambda x:x[1]):
    cursor=db.execute("INSERT INTO products(code,gtin,name,brand,kcal,protein,fat,carbs,quantity,serving_size,categories,kj,fiber,polyols,alcohol,stores,market_ru,updated,sugars,salt,saturated_fat,product_unit,serving_unit,no_nutrition,review) VALUES("+",".join("?" for _ in r)+")",r)
    i=cursor.lastrowid
    db.execute("INSERT INTO search(docid,label) VALUES(?,?)",(i,fts_text(r[2],r[3])))
    db.executemany("INSERT INTO gram(token,id) VALUES(?,?)",((g,i) for g in sorted(grams(r[2]+" "+(r[3] or "")))))
    for store in set(re.split(r"[,;]",r[15].lower().replace("ё","е"))):
        if store.strip(): stores[store.strip()]+=1
db.commit()
db.execute("VACUUM")
db.close()
stats.update({"retained":len(selected),"complete_core":sum(all(x is not None for x in r[4:8]) for r in selected),"market_ru":sum(r[16] for r in selected),"named_brands":sum(r[3] is not None for r in selected),"cyrillic_names":sum(bool(re.search("[А-Яа-яЁё]",r[2])) for r in selected),"optional_sugars":sum(r[18] is not None for r in selected),"optional_salt":sum(r[19] is not None for r in selected),"optional_saturated_fat":sum(r[20] is not None for r in selected)})
print(json.dumps({"stats":stats,"store_tags":stores.most_common(100),"bytes":OUT.stat().st_size},ensure_ascii=False,indent=2))
