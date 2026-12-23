# Offline Russian packaged food snapshot

Independent derived database from **Open Food Facts** contributors, [official data exports](https://world.openfoodfacts.org/data). Source snapshot 2026-12-23 10:06:37 UTC, official [CSV object](https://openfoodfacts-ds.s3.eu-west-3.amazonaws.com/en.openfoodfacts.org.products.csv.gz), S3 version `VmpqOOUXlLofdNTQ4ihIqIpbOONPLfub`.

Database licensed under [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/); individual database contents under [Database Contents License 1.0](https://opendatacommons.org/licenses/dbcl/1-0/). The included SQLite derivative (reconstructible from its gzip parts) is distributed under these same database terms. The app code and personal food diary are separate. No retailer catalogue, images, descriptions, prices, personal data or closed API was copied. The API lookup and the independently licensed Stebi generic reference remain separate sources.

## Build

1. Download the official CSV dump (about 1.58 GB compressed) from the above documented public download.
2. Run `python scripts/food_catalog/build_seed.py /path/to/official.csv.gz`.
3. Run `python scripts/food_catalog/pack_seed.py`; the compressed pieces collectively contain an ordinary single gzip stream of the independent database. Parts use the `.bin` extension to prevent Android Gradle from decompressing individual fragments during the asset merge.
4. Run `python scripts/test_offline_food_catalog.py`.

The extract requires explicit Russia country tag, nonempty real label, supported checksum-valid product code, and all four numeric nutrient values (kcal can be converted from OFF's declared kJ). Reject volume-labelled/liquid category rows rather than treating per-100ml as per-100g, incomplete macros, and clear energy/mass contradictions; no missing macros are assigned zero. A code checksum confirms only its syntax, not global uniqueness or freshness (some store-specific/internal codes may occur in OFF). Every product is still offered as a draft for label confirmation. Source records can be inaccurate or obsolete; this offline catalogue is not a trusted medical reference or live retail assortment.

## Actual snapshot coverage

- 38,214 products with an explicit Russia tag in source.
- 10,018 unique accepted codes and complete plausible nutrient data, 9,042 with a brand, 8,708 Cyrillic labels.
- Rejected: 16,582 incomplete data; 5,074 invalid/unsupported barcode; 4,356 missing real name; 2,094 volume/no-nutrition; 90 implausible macros.
- 646 retained records have an explicit contributor-entered stores field. Normalized exact store tags: Пятёрочка 109, Магнит 91, Дикси 48, Лента 14, ВкусВилл 71, Перекрёсток 36, Чижик 0, Высшая Лига 0. Multiple tags may overlap. These are contributor reports, not current local availability.

Retail private-brand context, verified separately using public official retailer information; counts below are exact normalized OFF brand-field matches, **not** retailer assortment totals:

| Chain | Brand labels in snapshot | Records |
|---|---|---|
| Пятёрочка | Красная цена, Global Village, Селяночка, Рестория | 78, 27, 16, 2 |
| Магнит | Моя цена, М Кухня | 36, 2 |
| Чижик | Светаево, Щедрый год, Вернер, Дикое море | 23, 13, 5, 2 |

Brand context: [X5 presentation of Пятёрочка brands](https://x5.ru/ru/publication/mihail-yarczev-pyatyorochka-o-repoziczionirovanii-razvitii-stm-i-planah-na-2023-god/); [Магнит official private-brand announcement](https://www.magnit.com/ru/media/press-releases/magnit-obnovil-sobstvennye-torgovye-marki-m-kukhnya-i-moya-tsena); Чижик official examples [brand labels](https://chizhik.club/catalog/vsyo-dlya-novogo-goda--264C71842/) and [Щедрый год](https://chizhik.club/catalog/krupy-i-makarony--264C39160/). [Высшая Лига official site](https://vliga.com/about/history/) describes retail presence and special offers, but no open machine-readable nutrition/barcode dataset with redistribution rights was identified. No guarantee that a given product is available today in Рыбинск or that a third-party brand is exclusive to a chain.

Examples (declared OFF data, kcal / protein / fat / carbohydrate per 100 g):
- 4606038061967 Global Village, Рис басмати: 340 / 9.5 / 0.2 / 75.
- 2010001895022 Моя цена, Фасоль красная: 113 / 7 / 0.5 / 20.
- 4602048004345 Светаево, Творог обезжиренный: 89.7 / 18 / 0.5 / 3.3.
- 4606038075087 Вернер, Карбонад Юбилейный Вернер: 177 / 15 / 13 / 0.

6,705,152 bytes independent SQLite, 2,063,751 bytes compressed, four segments. The app lazily extracts on first local lookup to its no-backup directory; no import into the personal database. Index reads are bounded and seed results are merged with live APIs and user's existing products through the common matcher.
