"""Convert the ArobaPOS product Excel catalog into the SQLite DB bundled in the app.

Usage:  python tools/excel_to_sqlite.py <catalog.xlsx> [out.db]
Default out: app/src/main/assets/catalog.db

* Every column of the `Products` sheet is kept (same names).
* The three formula columns (duplicate_status, tamil_/sinhala_description_status)
  are evaluated here so real values are stored instead of formula text.
* Adds: id, validated (0), initial_stock (0), validated_at, original_selling_price / original_max_discount_pct
  (reference copies; selling_price and max_discount_pct are editable in the app).
* Original Excel `barcode_validated` column is kept untouched; the in-store audit
  uses the new `validated` column.
"""
import os, re, sqlite3, sys
from collections import Counter
import openpyxl

src = sys.argv[1]
out = sys.argv[2] if len(sys.argv) > 2 else os.path.join(
    os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "assets", "catalog.db")

wb = openpyxl.load_workbook(src, read_only=True, data_only=False)
rows = wb["Products"].iter_rows(values_only=True)
header = [str(h).strip() for h in next(rows)]
data = [list(r) for r in rows if any(c not in (None, "") for c in r)]
ix = {h: i for i, h in enumerate(header)}

TEXT_COLS = {"name", "generic_name", "sinhala_name", "tamil_name", "department", "category_prefix",
             "brand", "manufacturer_code", "bin_code", "barcode", "other_barcodes", "pack_unit",
             "inventory_type", "weight_item", "automate_batch_price", "duplicate_status",
             "tamil_description_status", "sinhala_description_status", "barcode_status",
             "barcode_source", "barcode_validated"}

def clean(v, col):
    if isinstance(v, str):
        v = v.strip()
        return v or None
    if v is None:
        return None
    if col in TEXT_COLS:           # e.g. barcode stored as number
        return str(int(v)) if isinstance(v, float) and v.is_integer() else str(v)
    return v

for r in data:
    for h in header:
        r[ix[h]] = clean(r[ix[h]], h)

# Evaluate formula columns
name_c = Counter(r[ix["name"]] for r in data)
bc_c = Counter(r[ix["barcode"]] for r in data if r[ix["barcode"]])
for r in data:
    n, b = r[ix["name"]], r[ix["barcode"]]
    dn, db = name_c[n] > 1, bool(b) and bc_c[b] > 1
    r[ix["duplicate_status"]] = ("Duplicate Name & Barcode" if dn and db else
                                 "Duplicate Name" if dn else "Duplicate Barcode" if db else "Unique")
    for col, key in (("tamil_description_status", "tamil_name"), ("sinhala_description_status", "sinhala_name")):
        v = r[ix[key]]
        r[ix[col]] = "Missing" if not v else "OK"
cnt = {k: Counter(r[ix[k]] for r in data if r[ix[k]]) for k in ("tamil_name", "sinhala_name")}
for r in data:
    for col, key in (("tamil_description_status", "tamil_name"), ("sinhala_description_status", "sinhala_name")):
        v = r[ix[key]]
        if v and cnt[key][v] > 1:
            r[ix[col]] = "Duplicate"

def sqltype(h):
    if h in TEXT_COLS: return "TEXT"
    vals = [r[ix[h]] for r in data if r[ix[h]] is not None]
    if vals and all(isinstance(v, int) for v in vals): return "INTEGER"
    if vals and all(isinstance(v, (int, float)) for v in vals): return "REAL"
    return "TEXT"

os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
if os.path.exists(out): os.remove(out)
con = sqlite3.connect(out)
cols = ", ".join(f'"{h}" {sqltype(h)}' for h in header)
con.execute(f"""CREATE TABLE products (
  id INTEGER PRIMARY KEY AUTOINCREMENT, {cols},
  original_selling_price REAL,
  original_max_discount_pct REAL,
  validated INTEGER NOT NULL DEFAULT 0,
  initial_stock REAL NOT NULL DEFAULT 0,
  validated_at TEXT)""")
q = ",".join("?" * len(header))
con.executemany(f'INSERT INTO products ({",".join(chr(34)+h+chr(34) for h in header)}) VALUES ({q})', data)
con.execute("UPDATE products SET original_selling_price = selling_price, original_max_discount_pct = max_discount_pct")
con.execute("CREATE INDEX idx_products_barcode ON products(barcode)")
con.execute("CREATE INDEX idx_products_name ON products(name COLLATE NOCASE)")
con.execute("CREATE INDEX idx_products_validated ON products(validated)")
con.commit()
n = con.execute("select count(*) from products").fetchone()[0]
nb = con.execute("select count(*) from products where barcode is not null").fetchone()[0]
dup = con.execute("select count(*) from (select barcode from products where barcode is not null group by barcode having count(*)>1)").fetchone()[0]
ob = con.execute("select count(*) from products where other_barcodes is not null").fetchone()[0]
con.execute("VACUUM"); con.close()
print(f"{n} products -> {out}\n  with barcode: {nb}, duplicate barcodes: {dup}, rows with other_barcodes: {ob}")
print("  columns:", len(header), "+ id, validated, initial_stock, validated_at")
