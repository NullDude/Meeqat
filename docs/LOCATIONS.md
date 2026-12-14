# Meeqat location system (version 1.2.0)

Everything here was verified by downloading the data on 2026-12-02, not copied from READMEs.

## 1. Source and licence chain

| Link | What | Licence / terms |
|---|---|---|
| Central Agency for Public Mobilization and Statistics (CAPMAS), Egypt | original administrative data | stated by OCHA as the dataset source |
| **OCHA COD-AB Egypt v01** on HDX (`https://data.humdata.org/dataset/cod-ab-egy`), contributed by OCHA ROMENA, valid 2017-04-21, reviewed 2024-12-19 | 27 governorates, 365 admin-2 units, 5,716 admin-3 units with polygons and centroids | **CC BY-IGO** (HDX licence id `cc-by-igo`, deed https://creativecommons.org/licenses/by/3.0/igo/). Caveat from HDX: "Adm3 covers towns, districts and neighborhoods", partial coverage; 23 English admin-2 names map to several Arabic names; 19 duplicate English admin-2 names along the Nile |
| `open-admin-data/egypt-administrative-divisions` (GitHub, one author, 3 stars, README cites OCHA COD-AB on openadmindata.org) | the same 5,716 admin-3 units with a point per unit (= COD `center_lat/lon` rounded to 3 decimals) | re-licensed by its author as CC BY 4.0. That cannot replace the upstream terms, so Meeqat follows the **stricter upstream CC BY-IGO**. Verified: its admin-3 ids, names and counts equal the COD-AB v01 layer |
| GeoNames Egypt dump (`https://download.geonames.org/export/dump/EG.zip`) | 12,087 populated places + other features, alternate names | CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/), credit GeoNames when used |
| HOT / OpenStreetMap "Populated Places Egypt" (HDX `hotosm_egy_populated_places`) | 1,504 Arabic-named village/town/city points | **ODbL**. Used ONLY by `tools/build_places.py` to print a verification statistic. **No OSM data is in the app or its database.** If it is ever merged, ODbL share-alike and "© OpenStreetMap contributors" attribution must be assessed first |

CC BY-IGO terms that apply: redistribution and adaptation allowed, commercial use allowed, **attribution required** (creator, copyright/licence notice, link, indication that changes were made), must not suggest OCHA, CAPMAS or the UN endorse Meeqat, no extra legal restrictions or technical protection on the data, no warranty, disputes with an intergovernmental licensor go to mediation/arbitration. Derived data (our TSV and shapes) may be redistributed under the same attribution. The UN/OCHA emblem and logos are not used.

### Attribution text (in the app: Location screen, bottom card "مصادر بيانات المواقع")
> Administrative divisions and boundaries: OCHA / CAPMAS, COD-AB Egypt v01 (2017), CC BY-IGO, via HDX (https://data.humdata.org/dataset/cod-ab-egy) and open-admin-data (https://github.com/open-admin-data/egypt-administrative-divisions). Changes made by Meeqat: names re-spaced, boundaries simplified, merged with GeoNames. Supplementary places and alternate names: GeoNames (https://www.geonames.org), CC BY 4.0. Not endorsed by OCHA, CAPMAS, the United Nations or GeoNames.

## 2. What the database is (and is not)

* 27 governorates (G), 365 districts / cities / qism (D), 5,716 villages or city quarters (V = COD admin-3), 7,169 supplementary GeoNames places (X): **13,277 rows**.
* **Not covered:** a complete list of hamlets (نجوع), ezab (عزب) and tawabe (توابع). Egypt has far more (about 4,700 villages and tens of thousands of tawabe) than any open dataset lists. The X rows add 7,169 GeoNames places (many named «عزبة ...») where GeoNames has an Arabic name, but this is partial, and nothing in Meeqat claims completeness at that level.
* **A point is not a boundary.** V/D/X rows carry one centroid (~100 m digits, real accuracy unverified, one centroid per unit). V centroids lie inside their own COD polygon for 5,703 of 5,716 units (checked on the full-resolution polygons). The V area has median 4.3 km², 90th percentile 15 km², so a unit's centroid can be kilometres from a given house.
* Boundaries are COD-AB v01 from **2017**; new cities and renamed units after 2017 are missing or approximate.
* Names: ~1,900 COD names have glued words (e.g. «أنشاصالرمل»). We display a re-spaced name (from a GeoNames Arabic spelling when it matches, otherwise a rule: space before «ال» and after common first words such as كفر، ميت، بني، أولاد). The raw name and source id are kept in every row. Rule-based spacing can be wrong; search ignores spaces so the raw spelling still finds the place.
* GeoNames merging rules (script `tools/build_places.py`):
  * only populated places (feature class P) with an Arabic name are considered;
  * governorate must agree with the GeoNames admin1 code (fixed table);
  * a GeoNames place is **linked to** a COD entry only when the normalized Arabic name is identical **and** it is within 3 km; the link adds search spellings and keeps `gn:<geonameid>`; nothing else is merged;
  * look-alikes are never merged: e.g. GeoNames «Inshas» (el-Basal, 30.502,31.564) and «Inshas ar Raml» stay separate from COD «أنشاص الرمل»;
  * the district of an X row is inferred from the COD boundary containing it (6,518 rows), else the nearest COD entry within 3 km in the same governorate (192), else only the governorate (459). X rows are labelled in the app "تبعية المركز مستنتجة";
  * alias-only links (803): other GeoNames features (wadi, station) within 1.5 km sharing the last word of the English name only add spellings (this is how «Inshas el-Raml» finds أنشاص الرمل); they never create a place;
  * 2,764 GeoNames places without an Arabic name and 13 with unknown admin1 are skipped; 25 duplicates inside GeoNames are dropped.
* Source ids kept: COD p-code (`EG130819`) and `gn:<geonameid>`; raw source name kept per row.

## 3. Offline use and size

* Assets in the APK: `egypt_places.tsv` **2,640,175 bytes** (about 704 KB compressed) and `egypt_admin3_shapes.bin` **439,512 bytes** (simplified polygons, Douglas-Peucker 0.0007 degree ≈ 80 m, 5,745 parts). The final APK size is in the release notes of the build.
* Selection, search, GPS naming and prayer times all work offline. Nothing needs internet except the adhan-library downloads.
* Loaded into memory on first opening of the location screen (about 13k rows).

## 4. Behaviour

* **Manual:** Governorate > markaz/city/qism > village/quarter (+ other places). Choosing a place stores its centroid as the coordinates. The district and place id are stored (display only).
* **Search:** Arabic or English, ignores hamza forms, ي/ى, ة/ه, diacritics, spaces and punctuation, accepts alternate spellings from GeoNames. Results show «مركز، محافظة» and the kind.
* **GPS:** the coordinates used for prayer times are always the measured fix. The name is separate: inside a COD boundary → «ضمن حدود X» (not «قرية X» and never "confirmed", because the 2017 simplified boundaries have **not been field-tested**); else the nearest known place within 8 km as «قرب X (حوالي N كم)»; else the nearest city from the older list or the coordinates. A button lets the user pick another displayed name; this changes the name only, never the coordinates.
* **Confidence threshold:** no field testing was possible. Until it is done, the app does not state a village as confirmed. The only test done is consistency: 5,700+ of 5,716 centroids fall inside their own simplified boundary (test `boundaryContainmentConsistentWithCentroidsForNearlyAllUnits`).
* Older saved locations (1.0/1.1, with no district) load unchanged. The previous city list (`EgyptLocations`) remains in the code for compatibility and the default location (Cairo) is unchanged.

## 5. Updating the database
1. Download newer COD-AB (HDX `cod-ab-egy`), the repo data, and `EG.zip` from GeoNames into a folder laid out as described at the top of `tools/build_places.py`.
2. `python3 tools/build_places.py <folder>` rewrites both assets and prints coverage statistics.
3. Run `./gradlew testDebugUnitTest`, bump `versionCode`, build.
New places can be added by appending TSV rows (any kind, with a parent id); the app code needs no change.
