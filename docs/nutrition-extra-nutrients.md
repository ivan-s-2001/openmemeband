# Optional nutrients: v21

Fiber, sugars, salt and saturated fat are optional **grams**, per 100 g on a
product snapshot and absolute grams for portions. Missing differs from explicit
zero. V21 adds nullable columns to local foods, entry snapshots, recipe ingredient
snapshots, recipe estimates, cooked batches and batch ingredients, and future
meal plan baselines. No rows are backfilled. V20 expiry migration must run first
on an integrated release.

Open Food Facts standard nutrient keys: fiber_100g, sugars_100g, salt_100g and
saturated-fat_100g. Reference and offline seed fiber uses the existing value
only; no synthetic other fields. Volume and unavailable nutrition retain the
existing catalog guard. https://openfoodfacts.github.io/documentation/docs/Product-Opener/schemas/schemas/product_nutrition/

Manual label editor and local OCR review offer optional fields. OCR only
suggests a named, explicit grams value on a separate line; inequalities,
unclear types, added sugars, sodium and competing columns are not mapped.
Portion, recipe and cooked-yield arithmetic scales the known fields, but a
missing ingredient makes that aggregate's corresponding extra unknown.
Day/meal/period reports show the sum of *known recorded* entries and a per-field
entry count, not a full total or dietary target. No new target calculation.

Nutrition QR v2 is emitted only when extra data is known, and reads all existing
v1 links. Local named meal snapshots and cooking draft savers retain extra fields,
with legacy readers in the new app. v1 output is still available through
includeExtras=false. Old family protocol, request digests, stock receipts and
authentication remain unchanged: family transfer intentionally carries the
existing core four nutrients only until a future negotiated upgrade. On that
legacy wire omitted extras are unknown, never zero; local product/recipe/batch
facts keep their values. Locally persisted FamilyProduct blobs can retain the
new fields while reading old blobs. QR import never overwrites a conflicting
known value, and may enrich an otherwise identical local label with previously
unknown values; past diary entries remain immutable.
