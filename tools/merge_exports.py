"""Merge the exports (.db) from several phones into ONE database.

Usage:  python tools/merge_exports.py out_folder phone1.db phone2.db [phone3.db ...]

Rule: a product counts if it is validated (validated=1) on any phone. If two phones
validated the same barcode, the most recent validated_at wins and the conflict is listed.
Writes  out_folder/arobapos_merged.db  and  arobapos_merged.csv  (all products, all columns).
"""
import csv, os, shutil, sqlite3, sys

if len(sys.argv) < 3:
    sys.exit(__doc__)
out, inputs = sys.argv[1], sys.argv[2:]
os.makedirs(out, exist_ok=True)
dst = os.path.join(out, "arobapos_merged.db")
shutil.copy(inputs[0], dst)
db = sqlite3.connect(dst)

applied = conflicts = added = 0
base_cols = {r[1] for r in db.execute("PRAGMA table_info(products)")}
src_of = {}   # barcode -> source file that currently holds the validated row
# seed ownership from the base file
for (bc,) in db.execute("SELECT barcode FROM products WHERE validated=1"):
    src_of[bc] = os.path.basename(inputs[0])

for path in inputs[1:]:
    src = sqlite3.connect(path)
    for bc, v, st, pr, at in src.execute(
            "SELECT barcode, validated, initial_stock, selling_price, validated_at FROM products WHERE validated=1"):
        cur = db.execute("SELECT validated, initial_stock, selling_price, validated_at FROM products WHERE barcode=?", (bc,)).fetchone()
        if cur is None:
            # A product registered/cloned in the shop on that phone: copy the whole row into the merged db.
            if "cloned_from_barcode" not in base_cols:
                db.execute("ALTER TABLE products ADD COLUMN cloned_from_barcode TEXT"); base_cols.add("cloned_from_barcode")
            src.row_factory = sqlite3.Row
            row = src.execute("SELECT * FROM products WHERE barcode = ?", (bc,)).fetchone()
            src.row_factory = None
            cols = [k for k in row.keys() if k != "id" and k in base_cols]
            db.execute(f"INSERT INTO products ({','.join(cols)}) VALUES ({','.join('?' * len(cols))})", [row[k] for k in cols])
            src_of[bc] = os.path.basename(path)
            added += 1
            print(f"  added new product from {os.path.basename(path)}: {bc}  {row['name']}")
            continue
        if cur[0] == 1:
            if (cur[1], cur[2]) != (st, pr):
                conflicts += 1
                print(f"  CONFLICT {bc}: {src_of[bc]} stock={cur[1]} price={cur[2]}  vs  {os.path.basename(path)} stock={st} price={pr}")
            if (at or "") <= (cur[3] or ""):
                continue
        db.execute("UPDATE products SET validated=1, initial_stock=?, selling_price=?, validated_at=? WHERE barcode=?",
                   (st, pr, at, bc))
        src_of[bc] = os.path.basename(path)
        applied += 1
    src.close()
db.commit()

total, val = db.execute("SELECT COUNT(*), SUM(validated) FROM products").fetchone()
cur = db.execute("SELECT * FROM products ORDER BY id")
with open(os.path.join(out, "arobapos_merged.csv"), "w", newline="", encoding="utf-8-sig") as f:
    w = csv.writer(f); w.writerow([d[0] for d in cur.description]); w.writerows(cur)
db.execute("VACUUM"); db.close()
print(f"Merged {len(inputs)} files -> {dst}\n  validated: {val} / {total}   (taken from other phones: {applied}, new products added: {added}, conflicts: {conflicts})")
