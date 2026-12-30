package com.arobapos.stockvalidator

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

data class Product(
    val id: Long,
    val barcode: String,
    val name: String,
    val price: Double,
    val discountPct: Double,
    val brand: String?,
    val department: String?,
    val weightItem: Boolean,
    val validated: Boolean,
    val initialStock: Double,
    val origPrice: Double,
    val origDiscountPct: Double,
    val source: String? = null,
    val allowMinusBilling: Boolean = false,
    val itemCode: String? = null,
    val imageFront: String? = null,
    val imageBack: String? = null,
    val packSize: Double = 0.0,
    val uom: String? = null,
    val categoryPrefix: String? = null,
    val manufacturer: String? = null,
    val syncStatus: String? = null,
    val syncNote: String? = null,
    val hasFront: Boolean = false,
    val hasBack: Boolean = false,
) {
    /** "NEW" / "CLONE" for products added by staff in the shop, else null. */
    val addedTag: String?
        get() = when {
            source?.startsWith("New - ") == true -> "NEW"
            source?.startsWith("Clone - ") == true -> "CLONE"
            else -> null
        }
}

data class Stats(val total: Int, val validated: Int, val rev: Int = 0)

/** Everything the "register new / clone" form collects. */
data class NewProduct(
    val sourceId: Long?, val staff: String, val itemCode: String, val barcode: String, val name: String,
    val brand: String, val department: String, val categoryPrefix: String, val uom: String, val packSize: Double,
    val price: Double, val stock: Double, val weight: Boolean, val manufacturer: String, val minusBilling: Boolean,
    val imageFront: String?, val imageBack: String?,
)

/** A category the user can pick: department + its prefix code. */
data class CategoryOpt(val department: String, val prefix: String) {
    val label: String get() = if (prefix.isBlank()) department else "$department · $prefix"
}

enum class Filter { ALL, VALIDATED, NOT_VALIDATED, ADDED, ADDED_NEW, ADDED_CLONE, ADDED_WAITING, ADDED_APPROVED }

val Filter.isAdded get() = this == Filter.ADDED || this == Filter.ADDED_NEW || this == Filter.ADDED_CLONE || this == Filter.ADDED_WAITING || this == Filter.ADDED_APPROVED

/** Wraps the bundled, pre-populated SQLite catalog (assets/catalog.db copied to app storage on first run). */
class CatalogDb(private val ctx: Context) {
    val file: File = ctx.getDatabasePath("catalog.db")
    private val db: SQLiteDatabase

    init {
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            ctx.assets.open("catalog.db").use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            check(tmp.renameTo(file)) { "Could not install catalog database" }
        }
        db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        migrate()
    }

    /** Older installs: add columns that keep the ORIGINAL (imported) price/discount for reference. */
    private fun migrate() {
        val have = db.rawQuery("PRAGMA table_info(products)", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
        if ("original_selling_price" !in have) {
            db.execSQL("ALTER TABLE products ADD COLUMN original_selling_price REAL")
            db.execSQL("UPDATE products SET original_selling_price = selling_price")
        }
        if ("original_max_discount_pct" !in have) {
            db.execSQL("ALTER TABLE products ADD COLUMN original_max_discount_pct REAL")
            db.execSQL("UPDATE products SET original_max_discount_pct = max_discount_pct")
        }
        for ((col, type) in listOf(
            "cloned_from_barcode" to "TEXT", "item_code" to "TEXT", "image_front" to "TEXT", "image_back" to "TEXT",
            "allow_minus_billing" to "INTEGER NOT NULL DEFAULT 0", "updated_at" to "TEXT",
            "dirty" to "INTEGER NOT NULL DEFAULT 0", "sync_status" to "TEXT", "sync_note" to "TEXT",
            "has_front" to "INTEGER NOT NULL DEFAULT 0", "has_back" to "INTEGER NOT NULL DEFAULT 0", "previous_barcode" to "TEXT",
        )) if (col !in have) db.execSQL("ALTER TABLE products ADD COLUMN $col $type")
        // Items deleted on this phone that the POS has not been told about yet
        db.execSQL("CREATE TABLE IF NOT EXISTS deleted_items (barcode TEXT PRIMARY KEY, deleted_at TEXT NOT NULL)")
    }

    private val cols =
        "id, barcode, name, selling_price, max_discount_pct, brand, department, weight_item, validated, initial_stock, original_selling_price, original_max_discount_pct, barcode_source, allow_minus_billing, item_code, image_front, image_back, pack_size, pack_unit, category_prefix, manufacturer_code, sync_status, sync_note, has_front, has_back"

    private fun read(c: android.database.Cursor) = Product(
        id = c.getLong(0),
        barcode = c.getString(1) ?: "",
        name = c.getString(2) ?: "",
        price = c.getDouble(3),
        discountPct = c.getDouble(4),
        brand = c.getString(5),
        department = c.getString(6),
        weightItem = c.getString(7) == "Y",
        validated = c.getInt(8) == 1,
        initialStock = c.getDouble(9),
        origPrice = c.getDouble(10),
        origDiscountPct = c.getDouble(11),
        source = c.getString(12),
        allowMinusBilling = c.getInt(13) == 1,
        itemCode = c.getString(14),
        imageFront = c.getString(15),
        imageBack = c.getString(16),
        packSize = c.getDouble(17),
        uom = c.getString(18),
        categoryPrefix = c.getString(19),
        manufacturer = c.getString(20),
        syncStatus = c.getString(21),
        syncNote = c.getString(22),
        hasFront = c.getInt(23) == 1,
        hasBack = c.getInt(24) == 1,
    )

    private fun query(sql: String, args: Array<String>): List<Product> =
        db.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    /** Exact barcode lookup (indexed). Also tries the EAN-13 <-> UPC-A leading-zero variants. */
    fun findByBarcode(raw: String): Product? {
        val code = raw.trim()
        if (code.isEmpty()) return null
        val variants = linkedSetOf(code, code.trimStart('0'), "0$code").filter { it.isNotEmpty() }
        if (variants.isEmpty()) return null
        val marks = variants.joinToString(",") { "?" }
        query("SELECT $cols FROM products WHERE barcode IN ($marks) LIMIT 1", variants.toTypedArray()).firstOrNull()?.let { return it }
        // A corrected product keeps its old barcode as an extra one, so that still finds it
        for (v in variants) {
            query("SELECT $cols FROM products WHERE instr(';' || COALESCE(other_barcodes, '') || ';', ';' || ? || ';') > 0 LIMIT 1", arrayOf(v)).firstOrNull()?.let { return it }
        }
        return null
    }

    /**
     * The shop barcode on the box replaces the catalog barcode of an ordinary catalog product; the old one stays as an extra barcode
     * (it still finds the product) and as [previous_barcode] so the office can match it to its own details. Returns null when done,
     * otherwise the reason it was not changed.
     */
    fun changeBarcode(id: Long, newBarcode: String, staff: String): String? {
        val code = newBarcode.trim()
        if (code.length < 4) return "That barcode is too short."
        val p = get(id) ?: return "Product not found."
        if (p.addedTag != null) return "This item was added on a phone. Delete it and add it again with the right barcode."
        findByBarcode(code)?.let { return if (it.id == id) "This product already has that barcode." else "That barcode already belongs to ${it.name}." }
        var others = ""
        db.rawQuery("SELECT COALESCE(other_barcodes, '') FROM products WHERE id = ?", arrayOf(id.toString())).use { if (it.moveToFirst()) others = it.getString(0) }
        val extra = (others.split(';', ',').map { it.trim() } + p.barcode).filter { it.isNotEmpty() && it != code }.distinct().joinToString(";")
        db.execSQL(
            "UPDATE products SET barcode = ?, other_barcodes = ?, previous_barcode = COALESCE(previous_barcode, ?), barcode_status = ?, dirty = 1, updated_at = ?, " +
                "sync_status = NULL, sync_note = NULL WHERE id = ?",
            arrayOf<Any>(code, extra, p.barcode, "Corrected - ${staff.ifBlank { "staff" }}", java.time.LocalDateTime.now().toString(), id),
        )
        return null
    }

    /**
     * Catalog products that look like the typed name (at least 2 words, 60% of them found), best match first: the product may already
     * be in the list under another barcode. Items added on a phone count too; the product that already has [barcode] is left out.
     */
    fun similar(name: String, barcode: String, limit: Int = 3): List<Product> {
        val split = Regex("[^\\p{L}\\p{N}]+")
        // Single digits count too: "3" and "4" tell Lactogrow 3 from Lactogrow 4
        val words = name.lowercase().split(split).filter { it.length >= 2 || (it.isNotEmpty() && it.all(Char::isDigit)) }.distinct()
        if (words.size < 2) return emptyList()
        val seeds = words.filter { it.length >= 3 }.sortedByDescending { it.length }.take(2)
        if (seeds.isEmpty()) return emptyList()
        val rows = query(
            "SELECT $cols FROM products WHERE (" + seeds.joinToString(" OR ") { "lower(name) LIKE ?" } + ") " +
                "ORDER BY (barcode_source LIKE 'New - %' OR barcode_source LIKE 'Clone - %') DESC LIMIT 80",
            seeds.map { "%$it%" }.toTypedArray(),
        )
        val need = maxOf(2, Math.ceil(words.size * 0.6).toInt())
        return rows.asSequence()
            .filter { it.barcode != barcode }
            .map { p ->
                val tokens = p.name.lowercase().split(split).filter { it.isNotEmpty() }
                // A typed word matches a whole word of the name, or starts it once it is long enough (the last word may still be half typed)
                val hits = words.count { w -> tokens.any { t -> t == w || (w.length >= 3 && t.startsWith(w)) } }
                Triple(p, hits, tokens.size)
            }
            .filter { it.second >= need }
            .sortedWith(compareByDescending<Triple<Product, Int, Int>> { it.second }.thenBy { it.third })
            .take(limit).map { it.first }.toList()
    }

    fun get(id: Long): Product? = query("SELECT $cols FROM products WHERE id = ?", arrayOf(id.toString())).firstOrNull()

    fun list(text: String, filter: Filter, limit: Int = 200): List<Product> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        val t = text.trim()
        if (t.isNotEmpty()) {
            where += "(name LIKE ? OR barcode LIKE ? OR brand LIKE ?)"
            val like = "%$t%"
            args += listOf(like, "$t%", like)
        }
        when (filter) {
            Filter.VALIDATED -> where += "validated = 1"
            Filter.NOT_VALIDATED -> where += "validated = 0"
            Filter.ADDED -> where += "(barcode_source LIKE 'New - %' OR barcode_source LIKE 'Clone - %')"
            Filter.ADDED_NEW -> where += "barcode_source LIKE 'New - %'"
            Filter.ADDED_CLONE -> where += "barcode_source LIKE 'Clone - %'"
            Filter.ADDED_WAITING -> where += "((barcode_source LIKE 'New - %' OR barcode_source LIKE 'Clone - %') AND sync_status = 'PENDING')"
            Filter.ADDED_APPROVED -> where += "((barcode_source LIKE 'New - %' OR barcode_source LIKE 'Clone - %') AND COALESCE(item_code,'') <> '' AND COALESCE(item_code,'') NOT LIKE 'M-%' AND COALESCE(sync_status,'') NOT IN ('PENDING','ERROR'))"
            Filter.ALL -> {}
        }
        val w = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
        val order = if (filter == Filter.VALIDATED || filter.isAdded) "validated_at DESC" else "name COLLATE NOCASE"
        return query("SELECT $cols FROM products $w ORDER BY $order LIMIT $limit", args.toTypedArray())
    }

    fun stats(): Stats = db.rawQuery("SELECT COUNT(*), COALESCE(SUM(validated),0) FROM products", null)
        .use { it.moveToFirst(); Stats(it.getInt(0), it.getInt(1), SyncState.done) }

    fun save(id: Long, stock: Double, price: Double, validated: Boolean, minusBilling: Boolean? = null) {
        val v = ContentValues().apply {
            if (minusBilling != null) put("allow_minus_billing", if (minusBilling) 1 else 0)
            put("updated_at", java.time.LocalDateTime.now().toString()); put("dirty", 1)
            put("sync_status", null as String?); put("sync_note", null as String?)
            put("initial_stock", stock)
            put("selling_price", price)
            put("validated", if (validated) 1 else 0)
            put("validated_at", if (validated) java.time.LocalDateTime.now().toString() else null as String?)
        }
        db.update("products", v, "id = ?", arrayOf(id.toString()))
    }

    /** Changes the name of an item added on this phone. */
    fun rename(id: Long, name: String) {
        // A catalog product that is not validated yet is only sent once validated (saving it then carries the new name)
        val p = get(id)
        val send = p == null || p.validated || p.addedTag != null
        db.execSQL(
            "UPDATE products SET name = ?, dirty = CASE WHEN ? = 1 THEN 1 ELSE dirty END, updated_at = ?, sync_status = NULL, sync_note = NULL WHERE id = ?",
            arrayOf<Any>(name.trim(), if (send) 1 else 0, java.time.LocalDateTime.now().toString(), id),
        )
    }

    /** An item added on this phone that is not a real POS product yet (temporary code), so it may still be renamed or deleted. */
    fun canEditAdded(p: Product): Boolean = p.addedTag != null && (p.itemCode ?: "").startsWith("M-")

    /**
     * Deletes an item added on this phone (never an ordinary catalog product or one the POS already made).
     * The POS is told at the next sync so it also leaves the office's waiting list. Returns false when it may not be deleted.
     */
    fun deleteAdded(id: Long): Boolean {
        val p = get(id) ?: return false
        if (!canEditAdded(p)) return false
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR REPLACE INTO deleted_items (barcode, deleted_at) VALUES (?, ?)", arrayOf<Any>(p.barcode, java.time.LocalDateTime.now().toString()))
            db.delete("products", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        p.imageFront?.takeIf { it.isNotBlank() }?.let { Photos.file(ctx, it).delete() }
        p.imageBack?.takeIf { it.isNotBlank() }?.let { Photos.file(ctx, it).delete() }
        return true
    }

    /** Undo validation only; keeps any entered stock/price. */
    fun unvalidate(id: Long) {
        db.execSQL(
            "UPDATE products SET validated = 0, validated_at = NULL, dirty = 1, updated_at = ?, sync_status = NULL, sync_note = NULL WHERE id = ?",
            arrayOf<Any>(java.time.LocalDateTime.now().toString(), id),
        )
    }

    /** Number of products added in the shop (new or cloned). */
    fun addedCount(): Int = db.rawQuery(
        "SELECT COUNT(*) FROM products WHERE barcode_source LIKE 'New - %' OR barcode_source LIKE 'Clone - %'", null
    ).use { it.moveToFirst(); it.getInt(0) }

    /** Counts for the Added tab: all, new, cloned, waiting for the office, approved. */
    fun addedCounts(): List<Int> = db.rawQuery(
        "SELECT COUNT(*), COALESCE(SUM(barcode_source LIKE 'New - %'),0), COALESCE(SUM(barcode_source LIKE 'Clone - %'),0), " +
            "COALESCE(SUM(sync_status = 'PENDING'),0), COALESCE(SUM(COALESCE(item_code,'') <> '' AND COALESCE(item_code,'') NOT LIKE 'M-%' AND COALESCE(sync_status,'') NOT IN ('PENDING','ERROR')),0) " +
            "FROM products WHERE barcode_source LIKE 'New - %' OR barcode_source LIKE 'Clone - %'", null
    ).use { it.moveToFirst(); List(5) { i -> it.getInt(i) } }

    /** Existing departments, most used first (for quick-pick chips). */
    fun departments(): List<String> = db.rawQuery(
        "SELECT department FROM products WHERE department IS NOT NULL AND department <> '' GROUP BY department ORDER BY COUNT(*) DESC", null
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    /** Categories the phone knows (department + prefix), for the pick-only Category dropdown. */
    fun categories(): List<CategoryOpt> = db.rawQuery(
        "SELECT department, COALESCE(category_prefix,'') FROM products WHERE department IS NOT NULL AND department <> '' AND department <> 'Uncategorized' " +
            "GROUP BY department, category_prefix ORDER BY department, category_prefix", null
    ).use { c -> buildList { while (c.moveToNext()) add(CategoryOpt(c.getString(0), c.getString(1))) } }
        .let { local ->
            // Categories the POS server knows about (after a sync) that this phone has no product in yet
            val known = local.map { it.prefix.lowercase() }.toSet()
            (local + SyncPrefs.masterCategories(ctx).filter { it.prefix.lowercase() !in known }).sortedBy { it.department.lowercase() }
        }

    fun uoms(): List<String> = db.rawQuery(
        "SELECT pack_unit FROM products WHERE pack_unit IS NOT NULL AND pack_unit <> '' GROUP BY pack_unit ORDER BY COUNT(*) DESC", null
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }.let { l -> l + SyncPrefs.masterUoms(ctx).filter { m -> l.none { it.equals(m, true) } } }

    fun brands(): List<String> = db.rawQuery(
        "SELECT brand FROM products WHERE brand IS NOT NULL AND brand <> '' GROUP BY brand ORDER BY brand COLLATE NOCASE", null
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }.let { l -> (l + SyncPrefs.masterBrands(ctx).filter { m -> l.none { it.equals(m, true) } }).sortedBy { it.lowercase() } }

    private fun norm(s: String?) = (s ?: "").trim().lowercase().replace(Regex("\\s+"), " ")

    /** An existing product with the same name + package size + UOM + brand + manufacturer (duplicate check for clones). */
    fun findIdentical(name: String, packSize: Double, uom: String, brand: String, manufacturer: String): Product? =
        db.rawQuery(
            "SELECT $cols FROM products WHERE lower(trim(name)) = ? AND COALESCE(pack_size,0) = CAST(? AS REAL) AND lower(trim(COALESCE(pack_unit,''))) = ? " +
                "AND lower(trim(COALESCE(brand,''))) = ? AND lower(trim(COALESCE(manufacturer_code,''))) = ? LIMIT 1",
            arrayOf(norm(name), packSize.toString(), norm(uom), norm(brand), norm(manufacturer)),
        ).use { c -> if (c.moveToFirst()) read(c) else null }

    /**
     * Adds a product found in the shop. With [NewProduct.sourceId] every other column is copied from that product (clone);
     * otherwise sensible defaults are used. The row is saved already validated, marked with the staff name, and flagged
     * dirty so it is picked up by sync. Returns the new id.
     */
    fun addProduct(n: NewProduct): Long {
        val v = ContentValues()
        var sourceBarcode: String? = null
        if (n.sourceId != null) {
            db.rawQuery("SELECT * FROM products WHERE id = ?", arrayOf(n.sourceId.toString())).use { c ->
                if (c.moveToFirst()) for (i in 0 until c.columnCount) {
                    val col = c.getColumnName(i)
                    if (col == "id") continue
                    when (c.getType(i)) {
                        android.database.Cursor.FIELD_TYPE_NULL -> v.putNull(col)
                        android.database.Cursor.FIELD_TYPE_INTEGER -> v.put(col, c.getLong(i))
                        android.database.Cursor.FIELD_TYPE_FLOAT -> v.put(col, c.getDouble(i))
                        else -> v.put(col, c.getString(i))
                    }
                }
                sourceBarcode = v.getAsString("barcode")
            }
        } else {
            v.put("inventory_type", "STOCKED"); v.put("pack_count", 1); v.put("duplicate_status", "Unique")
            v.put("max_discount_pct", 0)
        }
        val kind = if (n.sourceId != null) "Clone" else "New"
        val now = java.time.LocalDateTime.now().toString()
        v.put("barcode", n.barcode); v.put("name", n.name)
        v.put("brand", n.brand.ifBlank { null }); v.put("department", n.department.ifBlank { null })
        v.put("category_prefix", n.categoryPrefix.ifBlank { null })
        v.put("pack_unit", n.uom.ifBlank { null }); v.put("pack_size", n.packSize)
        v.put("manufacturer_code", n.manufacturer.ifBlank { null })
        v.put("selling_price", n.price); v.put("original_selling_price", n.price)
        v.put("weight_item", if (n.weight) "Y" else "N")
        v.put("initial_stock", n.stock)
        v.put("validated", 1); v.put("validated_at", now)
        v.put("barcode_source", "$kind - ${n.staff}"); v.put("barcode_status", "Manual $kind")
        v.put("cloned_from_barcode", sourceBarcode)
        v.put("item_code", n.itemCode)
        v.put("image_front", n.imageFront); v.put("image_back", n.imageBack)
        v.put("allow_minus_billing", if (n.minusBilling) 1 else 0)
        v.put("updated_at", now); v.put("dirty", 1)
        // A clone has its own photos, barcode history, and sync state (never inherit source's corrected barcodes)
        v.putNull("other_barcodes"); v.putNull("previous_barcode")
        v.put("has_front", 0); v.put("has_back", 0); v.putNull("sync_status"); v.putNull("sync_note")
        db.delete("deleted_items", "barcode = ?", arrayOf(n.barcode))
        return db.insertOrThrow("products", null, v)
    }

    /**
     * Updates an unapproved New or Cloned item added on this phone (keeps barcode, temporary item_code and source).
     * Marks the row dirty and clears sync_status/sync_note so the updated details re-sync to the office waiting list.
     */
    fun updateAddedProduct(id: Long, n: NewProduct): Boolean {
        val p = get(id) ?: return false
        if (!canEditAdded(p)) return false
        val now = java.time.LocalDateTime.now().toString()
        val v = ContentValues().apply {
            put("name", n.name)
            put("brand", n.brand.ifBlank { null })
            put("department", n.department.ifBlank { null })
            put("category_prefix", n.categoryPrefix.ifBlank { null })
            put("pack_unit", n.uom.ifBlank { null })
            put("pack_size", n.packSize)
            put("manufacturer_code", n.manufacturer.ifBlank { null })
            put("selling_price", n.price)
            put("original_selling_price", n.price)
            put("weight_item", if (n.weight) "Y" else "N")
            put("initial_stock", n.stock)
            put("allow_minus_billing", if (n.minusBilling) 1 else 0)
            put("image_front", n.imageFront)
            put("image_back", n.imageBack)
            if (n.imageFront.isNullOrBlank()) put("has_front", 0)
            if (n.imageBack.isNullOrBlank()) put("has_back", 0)
            put("validated", 1)
            put("validated_at", now)
            put("updated_at", now)
            put("dirty", 1)
            putNull("sync_status")
            putNull("sync_note")
        }
        val rows = db.update("products", v, "id = ?", arrayOf(id.toString()))
        if (rows > 0) {
            if (!p.imageFront.isNullOrBlank() && p.imageFront != n.imageFront) Photos.file(ctx, p.imageFront).delete()
            if (!p.imageBack.isNullOrBlank() && p.imageBack != n.imageBack) Photos.file(ctx, p.imageBack).delete()
        }
        return rows > 0
    }

    // ---- sync with the POS server -------------------------------------------------------------------------

    /** Number of changes waiting to be sent. */
    fun dirtyCount(): Int = db.rawQuery("SELECT (SELECT COUNT(*) FROM products WHERE dirty = 1) + (SELECT COUNT(*) FROM deleted_items)", null).use { it.moveToFirst(); it.getInt(0) }

    /** The POS has been told (or refused) about this deletion; stop sending it. */
    fun syncDeleted(barcode: String) {
        db.execSQL("DELETE FROM deleted_items WHERE barcode = ?", arrayOf<Any>(barcode))
    }

    /** The first time sync is switched on, everything already counted on this phone is sent once. */
    fun markValidatedDirty() {
        db.execSQL("UPDATE products SET dirty = 1, updated_at = COALESCE(updated_at, validated_at, ?) WHERE validated = 1 AND dirty = 0",
            arrayOf<Any>(java.time.LocalDateTime.now().toString()))
    }

    /** Up to [limit] changed products as push items: {barcode, status, updatedAt, payload}. */
    fun syncDirty(limit: Int): List<org.json.JSONObject> {
        val out = mutableListOf<org.json.JSONObject>()
        db.rawQuery("SELECT barcode, deleted_at FROM deleted_items LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out += org.json.JSONObject().put("barcode", c.getString(0)).put("status", "DELETED")
                .put("updatedAt", c.getString(1)).put("payload", org.json.JSONObject())
        }
        db.rawQuery("SELECT * FROM products WHERE dirty = 1 AND barcode IS NOT NULL AND barcode <> '' LIMIT ?", arrayOf((limit - out.size).coerceAtLeast(0).toString())).use { c ->
            fun s(n: String) = c.getColumnIndex(n).let { if (it < 0 || c.isNull(it)) null else c.getString(it) }
            fun d(n: String) = c.getColumnIndex(n).let { if (it < 0 || c.isNull(it)) 0.0 else c.getDouble(it) }
            while (c.moveToNext()) {
                val source = s("barcode_source") ?: ""
                val status = when { source.startsWith("New - ") -> "NEW"; source.startsWith("Clone - ") -> "CLONE"; else -> "VALIDATED" }
                val updated = s("updated_at") ?: s("validated_at") ?: java.time.LocalDateTime.now().toString()
                val p = org.json.JSONObject()
                    .put("name", s("name")).put("brand", s("brand") ?: "").put("department", s("department") ?: "")
                    .put("category_prefix", s("category_prefix") ?: "").put("uom", s("pack_unit") ?: "").put("pack_size", d("pack_size"))
                    .put("selling_price", d("selling_price")).put("initial_stock", d("initial_stock"))
                    .put("validated", c.getInt(c.getColumnIndex("validated"))).put("validated_at", s("validated_at") ?: "")
                    .put("weight_item", s("weight_item") ?: "N").put("manufacturer_code", s("manufacturer_code") ?: "")
                    .put("allow_minus_billing", c.getInt(c.getColumnIndex("allow_minus_billing")))
                    .put("item_code", s("item_code") ?: "").put("cloned_from_barcode", s("cloned_from_barcode") ?: "")
                    .put("source", source)
                    .put("previous_barcode", s("previous_barcode") ?: "").put("other_barcodes", s("other_barcodes") ?: "")
                out += org.json.JSONObject().put("barcode", s("barcode")).put("status", status).put("updatedAt", updated).put("payload", p)
            }
        }
        return out
    }

    /** Marks a pushed product as sent, unless it was changed again while the request was running. */
    fun syncSent(barcode: String, updatedAt: String) {
        db.execSQL("UPDATE products SET dirty = 0 WHERE barcode = ? AND COALESCE(updated_at, validated_at, '') = ?", arrayOf<Any>(barcode, updatedAt))
    }

    /** The POS made the product: keep its official item code in place of the temporary one. */
    fun syncOfficialCode(barcode: String, itemCode: String) {
        db.execSQL("UPDATE products SET item_code = ?, sync_status = NULL, sync_note = NULL WHERE barcode = ?", arrayOf<Any>(itemCode, barcode))
    }

    /** The item reached the POS but waits there until the office approves it. */
    fun syncPending(barcode: String) {
        db.execSQL("UPDATE products SET sync_status = 'PENDING', sync_note = 'Waiting for the office to approve it' WHERE barcode = ?", arrayOf<Any>(barcode))
    }

    /** The POS could not add this product (e.g. its barcode belongs to another product). Shown on the item; saving it again retries. */
    fun syncError(barcode: String, message: String) {
        db.execSQL("UPDATE products SET sync_status = 'ERROR', sync_note = ?, dirty = 0 WHERE barcode = ?", arrayOf<Any>(message, barcode))
    }

    /** Photos not yet uploaded: (barcode, slot, file name). */
    fun syncPhotos(): List<Triple<String, String, String>> = buildList {
        db.rawQuery("SELECT barcode, image_front, image_back FROM products WHERE COALESCE(sync_status, '') <> 'ERROR' AND ((image_front IS NOT NULL AND image_front <> '') OR (image_back IS NOT NULL AND image_back <> ''))", null).use { c ->
            while (c.moveToNext()) {
                c.getString(1)?.takeIf { it.isNotBlank() }?.let { add(Triple(c.getString(0), "front", it)) }
                c.getString(2)?.takeIf { it.isNotBlank() }?.let { add(Triple(c.getString(0), "back", it)) }
            }
        }
    }

    /**
     * Applies one item pulled from the server. A product changed on this phone after the server's copy is left for the next push;
     * everything else is taken from the server, including the official item code and review result after promotion.
     */
    fun syncApply(item: org.json.JSONObject) {
        val barcode = item.optString("barcode")
        if (barcode.isBlank()) return
        val p = item.optJSONObject("payload") ?: org.json.JSONObject()
        val status = item.optString("status")
        val updated = item.optString("updatedAt")
        val v = ContentValues()
        fun opt(o: org.json.JSONObject, k: String): String? = if (o.isNull(k) || !o.has(k)) null else o.optString(k).ifBlank { null }
        var existingId: Long? = null; var local = false; var localUpdated = ""; var added = false
        db.rawQuery("SELECT id, dirty, COALESCE(updated_at, validated_at, ''), COALESCE(barcode_source, '') FROM products WHERE barcode = ? LIMIT 1", arrayOf(barcode)).use { c ->
            if (c.moveToFirst()) { existingId = c.getLong(0); local = c.getInt(1) == 1; localUpdated = c.getString(2); c.getString(3).let { added = it.startsWith("New - ") || it.startsWith("Clone - ") } }
        }
        // Another phone corrected the barcode of a product this phone has under the old one: follow it instead of adding a second product
        val previous = opt(p, "previous_barcode")?.takeIf { it != barcode }
        var relink = false
        if (existingId == null && previous != null) {
            db.rawQuery("SELECT id, dirty, COALESCE(updated_at, validated_at, ''), COALESCE(barcode_source, '') FROM products WHERE barcode = ? OR previous_barcode = ? LIMIT 1", arrayOf(previous, previous)).use { c ->
                if (c.moveToFirst()) { existingId = c.getLong(0); local = c.getInt(1) == 1; localUpdated = c.getString(2); c.getString(3).let { added = it.startsWith("New - ") || it.startsWith("Clone - ") }; relink = true }
            }
        }
        if (existingId != null && local && localUpdated > updated) return
        // The office sent an item back: show why on the item (never add one this phone does not have). Saving it again sends it for approval once more.
        if (item.optString("approval") == "REJECTED") {
            if (existingId != null && added) {
                db.execSQL("UPDATE products SET sync_status = 'ERROR', sync_note = ?, dirty = 0 WHERE id = ?",
                    arrayOf<Any>("Rejected by the office: " + (opt(item, "rejectReason") ?: "no reason given"), existingId!!))
            }
            return
        }
        v.put("updated_at", updated); v.put("dirty", 0)
        v.put("selling_price", p.optDouble("selling_price", 0.0)); v.put("initial_stock", p.optDouble("initial_stock", 0.0))
        v.put("validated", p.optInt("validated", 1)); v.put("validated_at", opt(p, "validated_at"))
        v.put("allow_minus_billing", p.optInt("allow_minus_billing", 0))
        opt(p, "item_code")?.let { v.put("item_code", it) }
        if (item.optString("approval") == "PENDING") {
            v.put("sync_status", "PENDING")
            v.put("sync_note", "Waiting for the office to approve it")
        } else {
            v.put("sync_status", null as String?)
            v.put("sync_note", null as String?)
        }
        v.put("has_front", if (item.optBoolean("hasFront")) 1 else 0); v.put("has_back", if (item.optBoolean("hasBack")) 1 else 0)
        // Always propagate catalog product renames from other phones too
        opt(p, "name")?.let { v.put("name", it) }
        if (existingId == null || added) {
            if (opt(p, "name") == null) v.put("name", "(no name)")
            v.put("brand", opt(p, "brand")); v.put("department", opt(p, "department"))
            v.put("category_prefix", opt(p, "category_prefix")); v.put("pack_unit", opt(p, "uom")); v.put("pack_size", p.optDouble("pack_size", 0.0))
            v.put("manufacturer_code", opt(p, "manufacturer_code")); v.put("weight_item", if (p.optString("weight_item") == "Y") "Y" else "N")
        }
        if (existingId != null) {
            if (relink) { v.put("barcode", barcode); v.put("previous_barcode", previous); v.put("other_barcodes", opt(p, "other_barcodes")) }
            db.update("products", v, "id = ?", arrayOf(existingId.toString()))
        } else {
            v.put("barcode", barcode); v.put("original_selling_price", p.optDouble("selling_price", 0.0))
            v.put("inventory_type", "STOCKED"); v.put("pack_count", 1); v.put("duplicate_status", "Unique"); v.put("max_discount_pct", 0)
            val src = opt(p, "source") ?: when (status) { "CLONE" -> "Clone - other phone"; else -> "New - other phone" }
            v.put("barcode_source", src); v.put("barcode_status", if (src.startsWith("Clone")) "Manual Clone" else "Manual New")
            v.put("cloned_from_barcode", opt(p, "cloned_from_barcode"))
            db.insert("products", null, v)
        }
    }

    /** All rows, all columns, for CSV export. */
    fun <T> allRows(block: (android.database.Cursor) -> T): T =
        db.rawQuery("SELECT * FROM products ORDER BY id", null).use(block)
}
