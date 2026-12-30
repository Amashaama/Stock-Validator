# ArobaPOS Stock Validator (Android)

Offline barcode validation + initial-stock capture. Native Kotlin / Jetpack Compose, CameraX + bundled ML Kit
barcode scanner, pre-populated SQLite (`app/src/main/assets/catalog.db`, 7,812 products).

## Rebuild the database from Excel
    pip install openpyxl
    python tools/excel_to_sqlite.py "<catalog.xlsx>"        # writes app/src/main/assets/catalog.db

## Build & install
    gradlew.bat assembleDebug          # -> app/build/outputs/apk/debug/app-debug.apk
    adb install -r app\build\outputs\apk\debug\app-debug.apk
(or copy the APK to the phone and open it; allow "install unknown apps").
Re-installing with `-r` keeps your saved data. Uninstalling DELETES it - export first.

## New products and clones (found in the shop, not in the catalog)
- Scan an unknown barcode -> "Register New Product" (barcode pre-filled) or "Add as Variant of Existing" (pick the product to copy).
- Scan screen "+" icon: register a product without scanning first.
- Barcode not found but the product exists under another barcode: "Same product, correct barcode" replaces the catalog barcode with the scanned one (the old one still finds it). While typing a new product's name, similar catalog products are suggested with a "Same product" button and an "Another size" button (starts a clone with your barcode and name).
- Items you added (New or Clone) can be renamed or deleted from their details screen until the office approves them; a deleted item also leaves the office's waiting list.
- Product details -> "Clone as another size": copies the product, you edit the name (e.g. 50g -> 15g), scan the new barcode and enter its price.
  "Save & Add Another Size" repeats this for a whole range.
- Saved rows are already validated and marked: `barcode_source` = `New - <Staff>` / `Clone - <Staff>`,
  `barcode_status` = `Manual New` / `Manual Clone`, `cloned_from_barcode` = barcode of the product it was copied from.
  The Products screen has an "Added" filter and NEW / CLONE tags.
- `tools/merge_exports.py` copies these new rows from every phone into the merged database.

## Export
On first open the app asks for a short staff name. Files are named `<Name>_<n>` (Nimal_1, Nimal_2, ...);
the name can be changed from the Products screen (numbering restarts at 1).
Products screen -> "Export to Downloads" (Downloads/StockValidator/<Name>_<n>.db + .csv)
or "Export & Share" (Drive/WhatsApp/email). Both contain every product with `validated` and `initial_stock`.

## Sync with the POS server

The **Sync** button is at the top of the first screen and the Products screen: tap = sync now, press and hold = settings. It shows *Sync off*, *Synced*, *N waiting*, *Syncing...* or *No POS*.

Setup (office, once per phone): in the POS open **Settings → Phone Setup**, add the employee (name) and show their own QR; on the phone tap the gear next to Sync -> **Office setup** -> **Scan setup QR**. One scan sets the fixed employee name and key and connects (the phone finds the POS on its own Wi-Fi if the QR has no address). Until the connection is proven the phone shows *Not connected* and only Office setup; then Sync now and Find POS appear. There is no user name or password.

- POS side: every employee has their own key (Admin > Phone Setup; New QR or Disable affects only that person) and the page lists what each added/counted/edited and how many items wait. The items themselves are on **Inventory > Phone Items** (Waiting for approval / Newly added / Cloned / Verified / Rejected). The old shared key can be retired from the same page. `pos.validator.phone-key` still works as an extra accepted key. The key (header `X-Phone-Key`) opens only `/api/validator/...`. Use a staff-only Wi-Fi (plain HTTP).
- Optional: build the key into the APK: `gradlew assembleDebug -PphoneKey=<key>`.
- If the POS computer's address changes, the phone scans its own Wi-Fi network for it (checks `/api/system/info`) and saves the new address. Needs the same Wi-Fi network and the POS port (default 8080) open in the firewall; a fixed IP for the POS computer is still best.
- Verified items (existing products checked on the phones) are added to the POS catalog on demand: **Inventory > Phone Items > Verified > Download Excel** gives a Products workbook in the import layout. **Upload details file** (once, same page) keeps the office's own product workbook (table `validator_reference`, `/api/validator-items/reference`); the download then takes cost, wholesale price, reorder level and the other details from it by barcode (phone values win for name, category, brand, pack, selling price; department and manufacturer code are left blank; if the selling price is not above the cost, the cost is lowered to 86% of the price). Without a details file the cost stays blank and must be filled in before importing. Importing it in **Products > Import** creates only those products, and the phones then pull their official item codes. A workbook with set-up sheets only (suppliers, brands, bins, manufacturers, departments, categories) and an empty Products sheet is accepted by the import.
- A new or cloned item first **waits for approval** (`pos.validator.require-approval`, default true; the phone shows *Waiting*). The inventory employee approves it on **Inventory > Phone Items** (tick rows or select all, Approve selected) or sends it back with a reason (the phone shows *Rejected by the office: reason*; saving it again returns it to Waiting). Approval makes the real product in the POS **Products** list (missing brand/unit are created, the front photo becomes the product picture); "Missing n" there lists the product details still empty (cost, reorder, bin location...). The phone replaces its temporary code (`M-xxxx-0001`) with the official item code. Category is optional on the phone; blank or unknown goes to the POS category **Uncategorized** (code `UNC`) for the office to fix. The phone cannot create categories.
- If the POS cannot add an item (for example its barcode already belongs to another product) the item screen says why; fix it and save to retry.
- Every phone sends and checks every 2 minutes while the app is open (fixed, not a staff setting). It also syncs when you return to the app and when Wi-Fi comes back. Android does not allow faster background syncing.
