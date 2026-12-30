package com.arobapos.stockvalidator

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Where the phone syncs to, and how often. Kept in SharedPreferences (the app has backups switched off). */
object SyncPrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("sync", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = p(ctx).getBoolean("enabled", false)
    fun address(ctx: Context) = p(ctx).getString("address", "") ?: ""
    /** The secret phone key: typed once in Office setup, or built into the APK (gradle -PphoneKey=...). */
    fun key(ctx: Context) = (p(ctx).getString("key", "") ?: "").ifEmpty { BuildConfig.PHONE_KEY }
    fun keyIsSet(ctx: Context) = key(ctx).isNotEmpty()
    // The same timing on every phone, so changes show up everywhere at about the same time
    const val SYNC_MINUTES = 2
    @Suppress("UNUSED_PARAMETER") fun pushMinutes(ctx: Context) = SYNC_MINUTES
    @Suppress("UNUSED_PARAMETER") fun pullMinutes(ctx: Context) = SYNC_MINUTES

    /** True once Test connection or a sync has worked with the current address and key. */
    fun verified(ctx: Context) = p(ctx).getBoolean("verified", false)
    fun setVerified(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("verified", v).apply()
    fun cursor(ctx: Context) = p(ctx).getLong("cursor", 0)
    fun lastSync(ctx: Context) = p(ctx).getString("last", "") ?: ""

    fun save(ctx: Context, enabled: Boolean, address: String, key: String) {
        val was = enabled(ctx)
        // A different address or key has to be proven again
        val changed = address.trim() != address(ctx) || key.trim() != key(ctx)
        p(ctx).edit().putBoolean("enabled", enabled).putString("address", address.trim()).putString("key", key.trim())
            .putBoolean("verified", p(ctx).getBoolean("verified", false) && !changed).apply()
        // The first time sync is on, everything counted so far on this phone is sent once
        if (enabled && !was && !p(ctx).getBoolean("initialSent", false)) p(ctx).edit().putBoolean("initialMarked", false).apply()
    }

    fun setCursor(ctx: Context, v: Long) = p(ctx).edit().putLong("cursor", v).apply()
    fun setAddress(ctx: Context, v: String) = p(ctx).edit().putString("address", v).apply()
    fun setEnabled(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("enabled", v).apply()
    fun setLast(ctx: Context, v: String) = p(ctx).edit().putString("last", v).apply()
    fun initialMarked(ctx: Context) = p(ctx).getBoolean("initialMarked", false)
    fun setInitialMarked(ctx: Context) = p(ctx).edit().putBoolean("initialMarked", true).putBoolean("initialSent", true).apply()
    // The first upload of everything counted before sync existed: the POS does not credit it to the person
    fun initialPending(ctx: Context) = p(ctx).getBoolean("initialPending", false)
    fun setInitialPending(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("initialPending", v).apply()

    // Photos already uploaded, so they are not sent again
    fun uploaded(ctx: Context): Set<String> = p(ctx).getStringSet("uploaded", emptySet()) ?: emptySet()
    fun addUploaded(ctx: Context, key: String) = p(ctx).edit().putStringSet("uploaded", uploaded(ctx) + key).apply()

    // Dropdown lists from the server (categories, brands, units)
    fun saveMasters(ctx: Context, json: JSONObject) = p(ctx).edit().putString("masters", json.toString()).apply()
    private fun masters(ctx: Context): JSONObject = try { JSONObject(p(ctx).getString("masters", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
    fun masterCategories(ctx: Context): List<CategoryOpt> = masters(ctx).optJSONArray("categories").let { a ->
        if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) }
            .filter { it.optString("prefix").isNotBlank() && !it.optString("prefix").equals("UNC", true) }.map { CategoryOpt(it.optString("name"), it.optString("prefix")) }
    }
    fun masterBrands(ctx: Context): List<String> = masters(ctx).optJSONArray("brands").let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) } }
    fun masterUoms(ctx: Context): List<String> = masters(ctx).optJSONArray("uoms").let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it).optString("code") } }
}

/** [network] = the POS could not be reached at all (as opposed to the POS refusing something). */
const val NO_POS = "Can't reach the POS. Check the phone is on the shop Wi-Fi and the POS computer is switched on."

class SyncException(message: String, val network: Boolean = false) : Exception(message)

/** Talks to the POS server over HTTP with the secret phone key. No libraries: HttpURLConnection and org.json. */
class SyncClient(private val ctx: Context) {
    private val base: String
        get() {
            var a = SyncPrefs.address(ctx).trim().trimEnd('/')
            if (a.isNotEmpty() && !a.startsWith("http://") && !a.startsWith("https://")) a = "http://$a"
            return a
        }

    private fun open(path: String, method: String): HttpURLConnection {
        if (base.isEmpty()) throw SyncException("Enter the POS server address first.")
        return (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 8000; readTimeout = 30000
            SyncPrefs.key(ctx).takeIf { it.isNotEmpty() }?.let { setRequestProperty("X-Phone-Key", it) }
        }
    }

    private fun failure(code: Int, body: String): SyncException {
        if (code == 401) return SyncException("This phone is not allowed by the POS. Ask the office to check the phone key.")
        val msg = try { JSONObject(body).optString("message") } catch (e: Exception) { "" }
        return SyncException(if (msg.isNotBlank()) msg else "The POS gave an unexpected answer ($code). Please tell the office.")
    }

    /** Sends one request and returns the parsed JSON body. */
    private fun json(method: String, path: String, body: JSONObject? = null): JSONObject {
        val c = try { open(path, method) } catch (e: java.net.MalformedURLException) { throw SyncException("The POS address does not look right. It should be like 192.168.1.20:8080.") }
        try {
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code >= 400) throw failure(code, text)
            return if (text.startsWith("{")) JSONObject(text) else JSONObject().put("_list", if (text.startsWith("[")) JSONArray(text) else JSONArray())
        } catch (e: java.io.IOException) {
            throw SyncException(NO_POS, network = true)
        } finally { c.disconnect() }
    }

    fun test(): String { json("GET", "/api/validator/masters"); SyncPrefs.setVerified(ctx, true); return "Connected to the POS." }

    /**
     * The POS computer's address changes when the network reconnects. Looks for it on this phone's own Wi-Fi network
     * (same first three numbers, same port) by asking each address for the open /api/system/info, and returns "ip:port".
     */
    fun findServer(): String? {
        val saved = SyncPrefs.address(ctx).trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val port = saved.substringAfterLast(':', "").toIntOrNull() ?: 8080
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val mine = cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.map { it.address }
            ?.firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress }?.hostAddress ?: return null
        val prefix = mine.substringBeforeLast('.')
        fun isPos(host: String): Boolean = try {
            val c = URL("http://$host:$port/api/system/info").openConnection() as HttpURLConnection
            c.connectTimeout = 500; c.readTimeout = 1500
            try { c.responseCode == 200 && c.inputStream.bufferedReader().use { it.readText() }.contains("toggles") } finally { c.disconnect() }
        } catch (e: Exception) { false }
        val first = saved.substringBeforeLast(':').takeIf { it.isNotEmpty() && it != prefix && it.startsWith("$prefix.") }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(48)
        try {
            val hosts = ((listOfNotNull(first)) + (1..254).map { "$prefix.$it" }).distinct().filter { it != mine }
            val results = pool.invokeAll(hosts.map { h -> java.util.concurrent.Callable { if (isPos(h)) h else null } })
            return results.firstNotNullOfOrNull { it.get() }?.let { "$it:$port" }
        } finally { pool.shutdownNow() }
    }

    fun push(items: List<JSONObject>): JSONObject =
        json("POST", "/api/validator/push", JSONObject().put("deviceId", DeviceInfo.id(ctx)).put("initial", SyncPrefs.initialPending(ctx)).put("items", JSONArray(items)))

    fun pull(since: Long): JSONObject = json("GET", "/api/validator/pull?since=$since&limit=500")
    fun masters(): JSONObject = json("GET", "/api/validator/masters")

    fun uploadPhoto(barcode: String, slot: String, file: File) {
        val boundary = "----aroba" + System.currentTimeMillis()
        val c = open("/api/validator/images/" + java.net.URLEncoder.encode(barcode, "UTF-8") + "/" + slot, "POST")
        try {
            c.doOutput = true; c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            c.outputStream.use { o ->
                o.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
                file.inputStream().use { it.copyTo(o) }
                o.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = c.responseCode
            if (code >= 400) throw failure(code, c.errorStream?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: java.io.IOException) { throw SyncException(NO_POS, network = true) } finally { c.disconnect() }
    }

    /** Downloads another phone's photo into the app's cache and returns it, or null if there is none. */
    fun downloadPhoto(barcode: String, slot: String): File? {
        val out = File(File(Photos.dir(ctx), "remote").apply { mkdirs() }, "${barcode.filter { it.isLetterOrDigit() }}_$slot.jpg")
        // A photo kept for 10 minutes; after that it is fetched again, so a retaken photo shows up on other phones
        val fresh = out.exists() && out.length() > 0 && System.currentTimeMillis() - out.lastModified() < 10 * 60_000L
        if (fresh) return out
        val c = open("/api/validator/images/" + java.net.URLEncoder.encode(barcode, "UTF-8") + "/" + slot, "GET")
        try {
            if (c.responseCode != 200) return out.takeIf { it.exists() && it.length() > 0 }
            val tmp = File(out.path + ".tmp")
            c.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(out)
            return out
        } catch (e: Exception) { return out.takeIf { it.exists() && it.length() > 0 } } finally { c.disconnect() }
    }
}

/** What the screens show about sync. */
object SyncState {
    var running by mutableStateOf(false)
    var message by mutableStateOf("")
    /** Goes up after every sync, so the screens know to reload what they show. */
    var done by mutableStateOf(0)
    /** True when the last try could not reach the POS or was refused. */
    var failed by mutableStateOf(false)
}

/** Push (changed items and photos) and pull (everybody's changes since the last cursor), one at a time. */
object SyncManager {
    private val lock = Mutex()
    private val handler = Handler(Looper.getMainLooper())

    private fun stamp() = java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ')

    private var lastFind = 0L

    /** Looks for the POS on this Wi-Fi and remembers its new address. Returns a one-line result. */
    suspend fun findPos(ctx: Context): String = withContext(Dispatchers.IO) {
        lastFind = System.currentTimeMillis()
        val found = try { SyncClient(ctx).findServer() } catch (e: Exception) { null }
        if (found == null) "Could not find the POS on this Wi-Fi. Check the phone is on the shop Wi-Fi and the POS computer is on."
        else {
            SyncPrefs.setAddress(ctx, found)
            // Prove the new address and key together; when it works, sync is switched on
            try { SyncClient(ctx).test(); SyncPrefs.setEnabled(ctx, true); "POS found at $found and connected." }
            catch (e: SyncException) { "POS found at $found, but: ${e.message}" } catch (e: Exception) { "POS found at $found, but the connection test failed." }
        }
    }

    /** Runs a full push + pull. If the POS cannot be reached it looks for the POS's new address once, then tries again. */
    suspend fun syncNow(ctx: Context, catalog: CatalogDb, quiet: Boolean = false, force: Boolean = false): String {
        if (!force && !SyncPrefs.enabled(ctx)) return "Sync is off."
        if (!lock.tryLock()) return "Already syncing."
        SyncState.running = true
        try {
            return withContext(Dispatchers.IO) {
                fun attempt(): String {
                    val client = SyncClient(ctx)
                    if (!SyncPrefs.initialMarked(ctx)) { catalog.markValidatedDirty(); SyncPrefs.setInitialMarked(ctx); SyncPrefs.setInitialPending(ctx, true) }
                    val sent = push(ctx, catalog, client)
                    val got = pull(ctx, catalog, client)
                    runCatching { SyncPrefs.saveMasters(ctx, client.masters()) }
                    val note = if (problems > 0) " $problems item${if (problems == 1) "" else "s"} could not be added to the POS (open the item to see why)." else ""
                    SyncPrefs.setLast(ctx, "Last sync ${stamp()} · sent $sent, received $got")
                    SyncState.failed = false
                    SyncPrefs.setVerified(ctx, true)
                    return "Synced: sent $sent, received $got.$note"
                }
                try {
                    try { attempt() } catch (e: SyncException) {
                        if (!e.network || System.currentTimeMillis() - lastFind < 120_000) throw e
                        // The POS computer may have a new address after the network reconnected
                        lastFind = System.currentTimeMillis()
                        val found = SyncClient(ctx).findServer() ?: throw e
                        SyncPrefs.setAddress(ctx, found)
                        attempt()
                    }
                } catch (e: SyncException) { SyncState.failed = true; e.message ?: "Sync failed." }
                catch (e: Exception) { SyncState.failed = true; "Something went wrong while syncing. Please try again." }
            }.also { SyncState.message = it }
        } finally { SyncState.running = false; SyncState.done++; lock.unlock() }
    }

    private var problems = 0

    private fun push(ctx: Context, catalog: CatalogDb, client: SyncClient): Int {
        var sent = 0
        problems = 0
        while (true) {
            val batch = catalog.syncDirty(100)
            if (batch.isEmpty()) { SyncPrefs.setInitialPending(ctx, false); break }
            val before = catalog.dirtyCount()
            val r = client.push(batch)
            // Items the server kept (its copy was newer, or already reviewed) are taken back by the next pull
            for (o in batch) {
                if (o.optString("status") == "DELETED") catalog.syncDeleted(o.getString("barcode"))
                else catalog.syncSent(o.getString("barcode"), o.getString("updatedAt"))
            }
            val ok = r.optJSONArray("accepted") ?: JSONArray()
            for (i in 0 until ok.length()) {
                // A new or cloned item is now a real POS product: take its official item code
                val a = ok.getJSONObject(i)
                // The office has to approve a new or cloned item before it becomes a product (no official code until then)
                if (a.optString("approval") == "PENDING") catalog.syncPending(a.getString("barcode"))
                else a.optString("itemCode").takeIf { it.isNotBlank() && it != "null" }?.let { catalog.syncOfficialCode(a.getString("barcode"), it) }
            }
            val bad = r.optJSONArray("errors") ?: JSONArray()
            for (i in 0 until bad.length()) {
                val e = bad.getJSONObject(i)
                catalog.syncError(e.getString("barcode"), e.optString("message"))
                problems++
            }
            sent += ok.length()
            if (batch.size < 100 || catalog.dirtyCount() >= before) break
        }
        // Photos go after their item exists on the server
        val done = SyncPrefs.uploaded(ctx)
        for ((barcode, slot, name) in catalog.syncPhotos()) {
            val key = "$barcode|$slot|$name"
            if (key in done) continue
            val f = Photos.file(ctx, name)
            if (!f.exists()) continue
            // A photo the POS did not take must never stop the rest of the sync; only a missing network does
            try { client.uploadPhoto(barcode, slot, f); SyncPrefs.addUploaded(ctx, key) } catch (e: SyncException) { if (e.network) throw e }
        }
        return sent
    }

    private fun pull(ctx: Context, catalog: CatalogDb, client: SyncClient): Int {
        var received = 0
        var since = SyncPrefs.cursor(ctx)
        while (true) {
            val r = client.pull(since)
            val items = r.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) { catalog.syncApply(items.getJSONObject(i)); received++ }
            since = r.optLong("next", since)
            SyncPrefs.setCursor(ctx, since)
            if (!r.optBoolean("hasMore")) break
        }
        return received
    }

    /** Starts over: the next pull fetches everything the server has. */
    fun resetCursor(ctx: Context) = SyncPrefs.setCursor(ctx, 0)

    /** Calls [action] about five seconds after the network comes back (several callbacks in a row count as one). */
    fun watchNetwork(ctx: Context, action: () -> Unit): () -> Unit {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val run = Runnable { action() }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { handler.removeCallbacks(run); handler.postDelayed(run, 5000) }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
        return { runCatching { cm.unregisterNetworkCallback(cb) }; handler.removeCallbacks(run) }
    }
}
