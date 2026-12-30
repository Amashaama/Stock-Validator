package com.arobapos.stockvalidator

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Scan : Screen
    /** [back] is where Back returns to: "scan" or "products" (the screen it was opened from). */
    data class SyncSettings(val back: String = "scan") : Screen
    /** [pickBarcode] != null = "pick the product to copy" mode for a scanned, unknown barcode. */
    data class Products(val pickBarcode: String? = null, val fixBarcode: Boolean = false) : Screen
    data class Details(val id: Long, val fromProducts: Boolean = false) : Screen
    /**
     * New product ([cloneFromId] = null), clone of an existing one, or editing an unapproved added item ([editId] != null).
     * [back] encodes the caller screen so Back returns to where the user came from.
     */
    data class AddProduct(
        val barcode: String = "",
        val cloneFromId: Long? = null,
        val name: String = "",
        val editId: Long? = null,
        val fromProducts: Boolean = false,
        val back: String = "scan",
    ) : Screen
}

/** Type-safe Bundle saver (avoids delimiter/escaping bugs on barcodes or names containing '|'). */
val ScreenSaver = listSaver<Screen, Any?>(
    save = {
        when (it) {
            Screen.Scan -> listOf("scan")
            is Screen.SyncSettings -> listOf("sync", it.back)
            is Screen.Products -> listOf("products", it.pickBarcode, it.fixBarcode)
            is Screen.Details -> listOf("details", it.id, it.fromProducts)
            is Screen.AddProduct -> listOf("add", it.barcode, it.cloneFromId, it.name, it.editId, it.fromProducts, it.back)
        }
    },
    restore = { list ->
        when (list.firstOrNull() as? String) {
            "sync" -> Screen.SyncSettings(list.getOrNull(1) as? String ?: "scan")
            "products" -> Screen.Products(
                pickBarcode = (list.getOrNull(1) as? String)?.ifEmpty { null },
                fixBarcode = list.getOrNull(2) as? Boolean ?: false,
            )
            "details" -> {
                val id = (list.getOrNull(1) as? Number)?.toLong()
                if (id != null) Screen.Details(id, list.getOrNull(2) as? Boolean ?: false) else Screen.Scan
            }
            "add" -> Screen.AddProduct(
                barcode = list.getOrNull(1) as? String ?: "",
                cloneFromId = (list.getOrNull(2) as? Number)?.toLong(),
                name = list.getOrNull(3) as? String ?: "",
                editId = (list.getOrNull(4) as? Number)?.toLong(),
                fromProducts = list.getOrNull(5) as? Boolean ?: false,
                back = list.getOrNull(6) as? String ?: "scan",
            )
            else -> Screen.Scan
        }
    },
)

private fun resolveBackTarget(back: String): Screen = when {
    back == "products" -> Screen.Products()
    back.startsWith("sync:") -> Screen.SyncSettings(back.removePrefix("sync:").ifEmpty { "scan" })
    back.startsWith("details:") -> {
        val parts = back.removePrefix("details:").split(":")
        val id = parts.getOrNull(0)?.toLongOrNull()
        val fromProducts = parts.getOrNull(1) == "true"
        if (id != null) Screen.Details(id, fromProducts = fromProducts) else Screen.Scan
    }
    back.startsWith("pick:") -> Screen.Products(pickBarcode = back.removePrefix("pick:"))
    else -> Screen.Scan
}

class MainActivity : ComponentActivity() {
    private lateinit var catalog: CatalogDb
    private var stopNetworkWatch: (() -> Unit)? = null
    private var lastRun = 0L

    private fun sync() {
        lastRun = System.currentTimeMillis()
        lifecycleScope.launch { SyncManager.syncNow(applicationContext, catalog, quiet = true) }
    }

    override fun onResume() {
        super.onResume()
        if (SyncPrefs.enabled(this)) sync()
    }

    override fun onStart() {
        super.onStart()
        stopNetworkWatch = SyncManager.watchNetwork(applicationContext) { if (SyncPrefs.enabled(this)) sync() }
    }

    override fun onStop() {
        stopNetworkWatch?.invoke(); stopNetworkWatch = null
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemePrefs.init(applicationContext)
        catalog = CatalogDb(applicationContext)
        // While the app is open: send changes every few minutes and check for other phones' changes
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(15_000)
                    if (!SyncPrefs.enabled(this@MainActivity)) continue
                    val age = System.currentTimeMillis() - lastRun
                    val pushDue = catalog.dirtyCount() > 0 && age >= SyncPrefs.pushMinutes(this@MainActivity) * 60_000L
                    if (pushDue || age >= SyncPrefs.pullMinutes(this@MainActivity) * 60_000L) sync()
                }
            }
        }
        setContent {
            val dark = ThemePrefs.darkMode
            LaunchedEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            StockValidatorTheme(darkTheme = dark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = AppColors.Background,
                ) {
                    App(catalog)
                }
            }
        }
    }
}

@Composable
fun App(catalog: CatalogDb, onForceDarkBars: (Boolean) -> Unit = {}) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var screen by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf<Screen>(Screen.Scan) }
    var stats by remember { mutableStateOf(catalog.stats()) }
    // The Products list keeps its filter, search and position while a product is open; a fresh visit from Scan starts clean
    var pFilter by rememberSaveable { mutableStateOf(Filter.ALL.name) }
    var pQuery by rememberSaveable { mutableStateOf("") }
    var pScroll by rememberSaveable { mutableStateOf(0) }
    fun resetProducts() { pFilter = Filter.ALL.name; pQuery = ""; pScroll = 0 }

    LaunchedEffect(screen) { onForceDarkBars(screen is Screen.Scan) }
    // Refresh counters whenever we change screen (a save or unvalidate may have happened)
    LaunchedEffect(screen, SyncState.done) { stats = catalog.stats() }

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    // Re-check camera permission when returning from Android Settings
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCamera = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) permLauncher.launch(Manifest.permission.CAMERA) }

    // Direct switch (no overlapping AnimatedContent) so CameraX SurfaceView & BackHandlers never race
    when (val s = screen) {
        Screen.Scan -> ScanScreen(
            catalog = catalog,
            stats = stats,
            hasCamera = hasCamera,
            onRequestCamera = { permLauncher.launch(Manifest.permission.CAMERA) },
            onFound = { screen = Screen.Details(it.id, fromProducts = false) },
            onProducts = { resetProducts(); screen = Screen.Products() },
            onRegisterNew = { screen = Screen.AddProduct(barcode = it, back = "scan") },
            onAddAsVariant = { resetProducts(); screen = Screen.Products(pickBarcode = it) },
            onFixBarcode = { resetProducts(); screen = Screen.Products(pickBarcode = it, fixBarcode = true) },
            onSyncSettings = { screen = Screen.SyncSettings("scan") },
        )
        is Screen.SyncSettings -> {
            val backTo: Screen = if (s.back == "products") Screen.Products() else Screen.Scan
            SyncSettingsScreen(
                catalog = catalog,
                onBack = { screen = backTo },
                onScan = { resetProducts(); screen = Screen.Scan },
                onProducts = {
                    if (s.back != "products") resetProducts()
                    screen = Screen.Products()
                },
                onAddNew = { screen = Screen.AddProduct(barcode = "", back = "sync:${s.back}") },
            )
        }
        is Screen.Products -> {
            BackHandler { resetProducts(); screen = Screen.Scan }
            ProductsScreen(
                catalog = catalog,
                stats = stats,
                pickBarcode = s.pickBarcode,
                fixBarcode = s.fixBarcode,
                onFixed = { screen = Screen.Details(it, fromProducts = false) },
                initialFilter = runCatching { Filter.valueOf(pFilter) }.getOrDefault(Filter.ALL),
                initialQuery = pQuery,
                initialScroll = pScroll,
                onState = { f, q -> pFilter = f.name; pQuery = q },
                onScroll = { pScroll = it },
                onBack = { resetProducts(); screen = Screen.Scan },
                onAddNew = { screen = Screen.AddProduct(barcode = "", fromProducts = true, back = "products") },
                onOpen = {
                    screen = if (s.pickBarcode != null) {
                        Screen.AddProduct(barcode = s.pickBarcode, cloneFromId = it.id, back = "pick:${s.pickBarcode}")
                    } else {
                        Screen.Details(it.id, fromProducts = true)
                    }
                },
                onSync = { screen = Screen.SyncSettings("products") },
            )
        }
        is Screen.Details -> {
            val returnTarget: Screen = if (s.fromProducts) Screen.Products() else Screen.Scan
            BackHandler { screen = returnTarget }
            DetailsScreen(
                catalog = catalog,
                id = s.id,
                fromProducts = s.fromProducts,
                onBack = { screen = returnTarget },
                onSavedNext = { screen = returnTarget },
                onClone = {
                    screen = Screen.AddProduct(
                        cloneFromId = s.id,
                        fromProducts = s.fromProducts,
                        back = "details:${s.id}:${s.fromProducts}",
                    )
                },
                onEditAdded = {
                    screen = Screen.AddProduct(
                        editId = s.id,
                        fromProducts = s.fromProducts,
                        back = "details:${s.id}:${s.fromProducts}",
                    )
                },
            )
        }
        is Screen.AddProduct -> {
            val backTarget: Screen = if (s.editId != null) {
                Screen.Details(s.editId, fromProducts = s.fromProducts)
            } else {
                resolveBackTarget(s.back)
            }
            // A different register/clone/edit target must start a fresh form
            androidx.compose.runtime.key(s.barcode, s.cloneFromId, s.name, s.editId, s.back) {
                AddProductScreen(
                    catalog = catalog,
                    hasCamera = hasCamera,
                    initialBarcode = s.barcode,
                    cloneFromId = s.cloneFromId,
                    editId = s.editId,
                    initialName = s.name,
                    onBack = { screen = backTarget },
                    onDone = {
                        screen = when {
                            s.editId != null -> backTarget
                            s.back.startsWith("pick:") -> { resetProducts(); Screen.Scan }
                            else -> resolveBackTarget(s.back)
                        }
                    },
                    onOpenExisting = { screen = Screen.Details(it, fromProducts = s.fromProducts) },
                    onCloneFrom = { id, code, typed ->
                        screen = Screen.AddProduct(
                            barcode = code,
                            cloneFromId = id,
                            name = typed,
                            fromProducts = s.fromProducts,
                            back = s.back,
                        )
                    },
                )
            }
        }
    }
}
