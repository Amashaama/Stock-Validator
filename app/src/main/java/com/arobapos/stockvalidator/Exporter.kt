package com.arobapos.stockvalidator

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/** Staff nickname + running export number, kept in SharedPreferences. */
object StaffPrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("staff", Context.MODE_PRIVATE)

    fun name(ctx: Context): String = p(ctx).getString("name", "") ?: ""

    /** Letters/digits only (spaces become `_`), 2-12 chars. Returns null if invalid. */
    fun clean(raw: String): String? {
        val s = raw.trim().replace(Regex("\\s+"), "_")
        return if (s.length in 2..12 && s.all { it.isLetterOrDigit() || it == '_' } && s.any { it.isLetterOrDigit() }) s else null
    }

    /** Saves the name and restarts numbering at 1 (only if the name actually changed). */
    fun setName(ctx: Context, name: String) {
        val e = p(ctx).edit().putString("name", name)
        if (name != name(ctx)) e.putInt("next", 1)
        e.apply()
    }

    fun nextNumber(ctx: Context): Int = p(ctx).getInt("next", 1)
    fun advance(ctx: Context) { p(ctx).edit().putInt("next", nextNumber(ctx) + 1).apply() }
}

/** Short random id of this phone, and the temporary item codes (`M-<id>-0001`) it gives to items it creates. */
object DeviceInfo {
    private fun p(ctx: Context) = ctx.getSharedPreferences("device", Context.MODE_PRIVATE)

    fun id(ctx: Context): String {
        p(ctx).getString("id", null)?.let { return it }
        val id = java.util.UUID.randomUUID().toString().replace("-", "").take(4).uppercase()
        p(ctx).edit().putString("id", id).apply()
        return id
    }

    /** The code the next new item will get (the counter only moves when [advance] is called after a successful save). */
    fun nextItemCode(ctx: Context): String = "M-${id(ctx)}-${"%04d".format(p(ctx).getInt("code", 1))}"
    fun advance(ctx: Context) { p(ctx).edit().putInt("code", p(ctx).getInt("code", 1) + 1).apply() }
}

object Exporter {
    /** Writes <cache>/exports/<Name>_<n>.db and .csv (all products, all columns incl. validated + initial_stock). */
    fun build(ctx: Context, catalog: CatalogDb): List<File> {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val safeName = StaffPrefs.name(ctx).replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').ifEmpty { "staff" }
        val base = "${safeName}_${StaffPrefs.nextNumber(ctx)}"
        val dbOut = File(dir, "$base.db")
        catalog.file.copyTo(dbOut, overwrite = true)
        val csv = File(dir, "$base.csv")
        csv.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write("\uFEFF") // BOM so Excel shows Sinhala/Tamil correctly
            catalog.allRows { c ->
                w.write(c.columnNames.joinToString(",") { esc(it) }); w.write("\r\n")
                while (c.moveToNext()) {
                    w.write((0 until c.columnCount).joinToString(",") { i -> esc(if (c.isNull(i)) "" else c.getString(i)) })
                    w.write("\r\n")
                }
            }
        }
        StaffPrefs.advance(ctx)
        return listOf(dbOut, csv)
    }

    private fun esc(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** Copies files to Downloads/StockValidator (visible in the Files app / over USB). */
    fun saveToDownloads(ctx: Context, files: List<File>): String {
        for (f in files) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(MediaStore.Downloads.MIME_TYPE, mime(f))
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/StockValidator")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                ?: error("Could not create ${f.name} in Downloads")
            ctx.contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        }
        return "Downloads/StockValidator"
    }

    fun share(ctx: Context, files: List<File>) {
        val uris = ArrayList<Uri>(files.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", it) })
        val i = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, "Export stock data"))
    }

    private fun mime(f: File) = if (f.extension == "csv") "text/csv" else "application/octet-stream"
}
