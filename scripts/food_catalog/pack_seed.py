"""Pack the SQLite database into deterministic gzip segments smaller than 512 KiB."""
from pathlib import Path
import gzip
import hashlib
import json

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/src/main/assets/food_catalog"
source = ASSETS / "off_ru_v1.sqlite"
data = source.read_bytes()
compressed = gzip.compress(data, compresslevel=9, mtime=0)
parts = []
for pattern in ("part-*.bin", "part-*.gz"):
    for path in ASSETS.glob(pattern): path.unlink()
for offset in range(0,len(compressed),512*1024):
    name=f"part-{len(parts):02}.bin"
    (ASSETS/name).write_bytes(compressed[offset:offset+512*1024])
    parts.append(name)
manifest={
    "format":1,
    "databaseBytes":len(data),
    "sha256":hashlib.sha256(data).hexdigest(),
    "compressedBytes":len(compressed),
    "parts":parts,
    "source":"Open Food Facts",
    "sourceUrl":"https://world.openfoodfacts.org/data",
    "sourceSnapshot":"2026-12-23T10:06:37Z",
    "sourceVersionId":"VmpqOOUXlLofdNTQ4ihIqIpbOONPLfub",
    "sourceSha256":"713700e3dad99eeb36ea993a37bc3ef1bff2f18bce684fcd965c7c4c7feeef2b",
    "databaseLicense":"ODbL-1.0",
    "contentsLicense":"Database Contents License 1.0",
}
(ASSETS/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
source.unlink()
print(manifest)
