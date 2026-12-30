package com.arobapos.stockvalidator

import android.media.AudioManager
import android.media.ToneGenerator
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

fun money(v: Double) = "Rs. " + "%,.2f".format(v)
fun qty(v: Double): String {
    if (v == floor(v)) return v.toLong().toString()
    return "%.3f".format(v).trimEnd('0').trimEnd('.')
}

// ---------------------------------------------------------------- SCAN
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(
    catalog: CatalogDb,
    stats: Stats,
    hasCamera: Boolean,
    onRequestCamera: () -> Unit,
    onFound: (Product) -> Unit,
    onProducts: () -> Unit,
    onRegisterNew: (String) -> Unit,
    onAddAsVariant: (String) -> Unit,
    onFixBarcode: (String) -> Unit = {},
    onSyncSettings: () -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    var notFound by rememberSaveable { mutableStateOf<String?>(null) }
    var showManualDialog by rememberSaveable { mutableStateOf(false) }
    var torch by rememberSaveable { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(true) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }

    val ctx = LocalContext.current
    val staffName = StaffPrefs.name(ctx).ifEmpty { "Not set up" }
    val dark = ThemePrefs.darkMode
    val progressTarget = if (stats.total == 0) 0f else stats.validated.toFloat() / stats.total
    val progress by animateFloatAsState(targetValue = progressTarget, animationSpec = tween(450), label = "scanProgress")
    val remaining = (stats.total - stats.validated).coerceAtLeast(0)
    val pct = if (stats.total == 0) 0 else ((stats.validated * 100f) / stats.total).roundToInt()

    val hudBg = if (dark) Color(0xE616202B) else Color(0xF5FFFFFF)
    val hudBorder = if (dark) Color.White.copy(alpha = 0.14f) else AppColors.Border
    val pillBg = if (dark) Color(0xE016202B) else Color(0xF2FFFFFF)

    Box(Modifier.fillMaxSize().background(if (hasCamera) Color.Black else AppColors.Background)) {
        // 1. Full-bleed edge-to-edge camera viewfinder
        if (hasCamera) {
            CameraScanner(
                modifier = Modifier.fillMaxSize(),
                paused = notFound != null || showManualDialog,
                torch = torch,
                onHasFlash = { hasFlash = it },
                onBarcode = { code ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val p = catalog.findByBarcode(code)
                    if (p != null) {
                        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
                        onFound(p)
                    } else {
                        tone?.startTone(ToneGenerator.TONE_PROP_NACK, 400)
                        notFound = code
                    }
                },
            )
            ScannerViewfinderOverlay(Modifier.fillMaxSize())

            // Subtle helper pill directly under the scan box
            Surface(
                color = pillBg,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, hudBorder),
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = 104.dp),
            ) {
                Text(
                    text = "Align barcode inside frame",
                    color = AppColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(AppColors.HeroBrush),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppIcons.Barcode, contentDescription = null, tint = AppColors.Ivory, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "Camera access required",
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                    color = AppColors.TextPrimary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Allow camera permission to scan product barcodes, or enter barcodes manually below.",
                    color = AppColors.TextSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                CoastalGradientButton(
                    text = "Allow Camera",
                    onClick = onRequestCamera,
                    heightDp = 46,
                )
            }
        }

        // 2. Single sleek floating Top HUD (adapts cleanly between Dark Ocean Night & Light Ivory Breeze)
        Surface(
            color = hudBg,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, hudBorder),
            shadowElevation = 10.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(AppColors.HeroBrush),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.Barcode, contentDescription = null, tint = AppColors.Ivory, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Stock Validator",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            letterSpacing = (-0.2).sp,
                            color = AppColors.TextPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = staffName,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SyncChip(catalog, stats, onSyncSettings)
                    Surface(
                        color = AppColors.SurfaceElevated,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, AppColors.Border.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .clickable { ThemePrefs.setDark(ctx, !dark) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (dark) AppIcons.Sun else AppIcons.Moon,
                                contentDescription = "Toggle theme",
                                tint = if (dark) AppColors.Sand else AppColors.OceanDeep,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Compact live progress bar integrated inside the Top HUD
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Validated ${stats.validated} / ${stats.total}",
                            color = AppColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "$remaining left · $pct%",
                            color = AppColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        color = if (dark) AppColors.Sand else AppColors.OceanPrimary,
                        trackColor = AppColors.SurfaceHighlight,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                }
            }
        }

        // 3. Thumb-zone bottom controls (Enter Code + Torch right above the floating dock)
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp)
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = pillBg,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, hudBorder),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { showManualDialog = true },
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    ) {
                        Icon(AppIcons.Keyboard, contentDescription = null, tint = AppColors.TextPrimary, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("Enter Code", color = AppColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (hasCamera && hasFlash) {
                    Surface(
                        color = if (torch) AppColors.AmberContainer else pillBg,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, if (torch) AppColors.Amber else hudBorder),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { torch = !torch },
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.Torch,
                                contentDescription = "Toggle torch",
                                tint = if (torch) AppColors.Amber else AppColors.TextPrimary,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = if (torch) "Torch ON" else "Torch",
                                color = if (torch) AppColors.Amber else AppColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            CoastalFloatingDock(
                active = DockTab.SCAN,
                onScan = {},
                onAddNew = { onRegisterNew("") },
                onProducts = onProducts,
                onSync = onSyncSettings,
            )
        }
    }

    notFound?.let { code ->
        AlertDialog(
            onDismissRequest = { notFound = null },
            containerColor = AppColors.SurfaceElevated,
            titleContentColor = AppColors.TextPrimary,
            textContentColor = AppColors.TextSecondary,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Barcode Not Found", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This barcode is not in the catalog database:")
                    Surface(
                        color = AppColors.Background,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AppColors.Border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = code,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.Amber,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    CoastalGradientButton(
                        text = "Register New Product",
                        icon = AppIcons.Plus,
                        heightDp = 50,
                        onClick = { notFound = null; onRegisterNew(code) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Surface(
                        onClick = { notFound = null; onFixBarcode(code) },
                        color = AppColors.Surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AppColors.OceanBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text("Fix Existing Barcode", color = AppColors.OceanText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Same product, replace wrong catalog barcode", color = AppColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                    Surface(
                        onClick = { notFound = null; onAddAsVariant(code) },
                        color = AppColors.Surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AppColors.Border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text("Add as Another Size", color = AppColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Copy details from an existing product", color = AppColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { notFound = null }) {
                            Text("Scan Again", color = AppColors.TextSecondary)
                        }
                        TextButton(onClick = { notFound = null; onProducts() }) {
                            Text("Search by Name", color = AppColors.OceanText, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
        )
    }

    if (showManualDialog) {
        ManualBarcodeDialog(
            catalog = catalog,
            onDismiss = { showManualDialog = false },
            onFound = { product ->
                showManualDialog = false
                onFound(product)
            },
            onNotFound = { code ->
                showManualDialog = false
                notFound = code
            },
            onBrowseProducts = {
                showManualDialog = false
                onProducts()
            },
        )
    }
}

@Composable
private fun ManualBarcodeDialog(
    catalog: CatalogDb,
    onDismiss: () -> Unit,
    onFound: (Product) -> Unit,
    onNotFound: (String) -> Unit,
    onBrowseProducts: () -> Unit,
) {
    var code by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun lookup() {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return
        val product = catalog.findByBarcode(trimmed)
        if (product != null) {
            onFound(product)
        } else {
            onNotFound(trimmed)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.SurfaceElevated,
        titleContentColor = AppColors.TextPrimary,
        textContentColor = AppColors.TextSecondary,
        shape = RoundedCornerShape(20.dp),
        title = { Text("Enter Barcode", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Type a barcode when a label is damaged or unreadable.", fontSize = 13.sp)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it; error = null },
                    singleLine = true,
                    isError = error != null,
                    placeholder = { Text("e.g. 4792024001234", color = AppColors.TextMuted) },
                    trailingIcon = {
                        if (code.isNotEmpty()) {
                            IconButton(onClick = { code = ""; error = null }) {
                                Icon(AppIcons.Close, contentDescription = "Clear", tint = AppColors.TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Search,
                    ),
                    keyboardActions = KeyboardActions(onSearch = { lookup() }),
                    shape = RoundedCornerShape(12.dp),
                    colors = darkInputColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, color = AppColors.Danger, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { lookup() },
                enabled = code.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.OceanPrimary,
                    contentColor = AppColors.Ivory,
                ),
            ) { Text("Find", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onBrowseProducts) {
                    Text("Search Name", color = AppColors.OceanText, fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = AppColors.TextSecondary)
                }
            }
        },
    )
}

@Composable
private fun ScannerViewfinderOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val boxWidth = size.width * 0.82f
        val boxHeight = 148.dp.toPx().coerceAtMost(size.height * 0.42f)
        val left = (size.width - boxWidth) / 2f
        val top = (size.height - boxHeight) / 2f
        val right = left + boxWidth
        val bottom = top + boxHeight
        val radius = 20.dp.toPx()

        val cutout = Path().apply {
            addRoundRect(RoundRect(Rect(left, top, right, bottom), CornerRadius(radius, radius)))
        }
        clipPath(cutout, clipOp = ClipOp.Difference) {
            drawRect(Color(0x94121B22))
        }

        // Crisp Warm Sand corner brackets (Coast & Calm)
        val cornerLen = 28.dp.toPx()
        val stroke = 3.5.dp.toPx()
        val c = Color(0xFFE5D7C6)

        // Top-left
        drawLine(c, Offset(left, top + cornerLen), Offset(left, top + radius * 0.4f), stroke, StrokeCap.Round)
        drawLine(c, Offset(left + radius * 0.4f, top), Offset(left + cornerLen, top), stroke, StrokeCap.Round)
        // Top-right
        drawLine(c, Offset(right - cornerLen, top), Offset(right - radius * 0.4f, top), stroke, StrokeCap.Round)
        drawLine(c, Offset(right, top + radius * 0.4f), Offset(right, top + cornerLen), stroke, StrokeCap.Round)
        // Bottom-left
        drawLine(c, Offset(left, bottom - cornerLen), Offset(left, bottom - radius * 0.4f), stroke, StrokeCap.Round)
        drawLine(c, Offset(left + radius * 0.4f, bottom), Offset(left + cornerLen, bottom), stroke, StrokeCap.Round)
        // Bottom-right
        drawLine(c, Offset(right - cornerLen, bottom), Offset(right - radius * 0.4f, bottom), stroke, StrokeCap.Round)
        drawLine(c, Offset(right, bottom - radius * 0.4f), Offset(right, bottom - cornerLen), stroke, StrokeCap.Round)
    }
}

@Composable
fun ProgressHeader(stats: Stats) {
    val progress = if (stats.total == 0) 0f else stats.validated.toFloat() / stats.total
    val remaining = (stats.total - stats.validated).coerceAtLeast(0)
    val pct = if (stats.total == 0) 0 else ((stats.validated * 100f) / stats.total).roundToInt()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.Surface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Validated ${stats.validated} / ${stats.total}",
                color = AppColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "$remaining left · $pct%",
                color = AppColors.TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { progress },
            color = AppColors.OceanPrimary,
            trackColor = AppColors.SurfaceHighlight,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
        )
    }
}

// ---------------------------------------------------------------- DETAILS
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsScreen(
    catalog: CatalogDb,
    id: Long,
    fromProducts: Boolean,
    onBack: () -> Unit,
    onSavedNext: () -> Unit,
    onClone: () -> Unit,
    onEditAdded: () -> Unit = {},
) {
    var reloadTick by remember { mutableStateOf(0) }
    val product = remember(id, SyncState.done, reloadTick) { catalog.get(id) }
    if (product == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var stockText by rememberSaveable(id) {
        mutableStateOf(if (product.validated || product.initialStock > 0) qty(product.initialStock) else "")
    }
    var priceText by rememberSaveable(id) { mutableStateOf(qty2(product.price)) }
    var minus by rememberSaveable(id) { mutableStateOf(product.allowMinusBilling) }
    // The two cards can be folded away; both start folded
    var minusOpen by rememberSaveable(id) { mutableStateOf(false) }
    var shelfOpen by rememberSaveable(id) { mutableStateOf(false) }

    val stockValue = if (stockText.isBlank()) 0.0 else stockText.toDoubleOrNull()
    val priceValue = priceText.toDoubleOrNull()
    val valid = stockValue != null && priceValue != null
    val priceChanged = priceValue != null && priceValue != product.origPrice
    val ctx = LocalContext.current
    // Items added on this phone that the office has not approved yet can still be edited or deleted
    val canEdit = remember(id, SyncState.done, reloadTick) { catalog.canEditAdded(product) }
    var shownName by rememberSaveable(id) { mutableStateOf(product.name) }
    LaunchedEffect(product.name) { shownName = product.name }
    var askRename by rememberSaveable(id) { mutableStateOf(false) }
    var renameText by rememberSaveable(id) { mutableStateOf("") }
    var askDelete by rememberSaveable(id) { mutableStateOf(false) }
    if (askRename) AlertDialog(
        onDismissRequest = { askRename = false },
        containerColor = AppColors.SurfaceElevated,
        titleContentColor = AppColors.TextPrimary,
        textContentColor = AppColors.TextSecondary,
        shape = RoundedCornerShape(20.dp),
        title = { Text("Rename Product", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = renameText,
                onValueChange = { renameText = it },
                singleLine = true,
                label = { Text("Product name (with size)") },
                shape = RoundedCornerShape(12.dp),
                colors = darkInputColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                enabled = renameText.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.OceanPrimary,
                    contentColor = AppColors.Ivory,
                ),
                onClick = {
                    catalog.rename(id, renameText); shownName = renameText.trim(); askRename = false; reloadTick++
                    Toast.makeText(ctx, "Name changed", Toast.LENGTH_SHORT).show()
                },
            ) { Text("Save", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = { askRename = false }) { Text("Cancel", color = AppColors.TextSecondary) } },
    )
    if (askDelete) AlertDialog(
        onDismissRequest = { askDelete = false },
        containerColor = AppColors.SurfaceElevated,
        titleContentColor = AppColors.TextPrimary,
        textContentColor = AppColors.TextSecondary,
        shape = RoundedCornerShape(20.dp),
        title = { Text("Delete this item?", fontWeight = FontWeight.SemiBold) },
        text = { Text("$shownName will be removed from this phone and from the office's waiting list.") },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.Danger,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                onClick = {
                    askDelete = false
                    if (catalog.deleteAdded(id)) { Toast.makeText(ctx, "Deleted", Toast.LENGTH_SHORT).show(); onBack() }
                },
            ) { Text("Delete", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Keep it", color = AppColors.TextSecondary) } },
    )

    fun adjustStock(delta: Double) {
        val current = stockValue ?: 0.0
        val next = max(0.0, current + delta)
        stockText = qty(next)
    }

    fun validateNow() {
        if (!valid) return
        catalog.save(id, stockValue!!, priceValue!!, true, minus)
        Toast.makeText(ctx, "Validated", Toast.LENGTH_SHORT).show()
        onSavedNext()
    }

    Scaffold(
        containerColor = AppColors.Background,
        topBar = {
            CoastalSubTopBar(
                title = "Validate Product",
                onBack = onBack,
                trailing = {
                    if (product.validated) {
                        val (pillText, pillFg, pillBg) = if (product.addedTag != null) {
                            val (st, fg, bg) = addedStyle(product)
                            Triple("${addedKind(product)} · $st", fg, bg)
                        } else {
                            Triple("Validated", AppColors.EmeraldBright, AppColors.EmeraldContainer)
                        }
                        Surface(
                            color = pillBg,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, pillFg.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                if (product.syncStatus != "ERROR" && product.syncStatus != "PENDING") {
                                    Icon(AppIcons.Check, contentDescription = null, tint = pillFg, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(
                                    text = pillText,
                                    color = pillFg,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = AppColors.Surface) {
                Column {
                    HorizontalDivider(color = AppColors.Divider)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        CoastalGradientButton(
                            text = if (fromProducts) "Validate & Save" else "Validate & Scan Next",
                            icon = AppIcons.Check,
                            enabled = valid,
                            brush = AppColors.HeroBrush,
                            contentColor = AppColors.Ivory,
                            heightDp = 56,
                            onClick = { validateNow() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Product Identity Card
            Surface(
                color = AppColors.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, AppColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = shownName,
                            fontSize = 20.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = if (canEdit) AppColors.OceanContainer else AppColors.SurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (canEdit) AppColors.OceanBorder else AppColors.Border),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .bouncilyClickable { if (canEdit) onEditAdded() else { renameText = shownName; askRename = true } },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Icon(AppIcons.Edit, contentDescription = null, tint = AppColors.OceanText, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (canEdit) "Edit" else "Rename",
                                    color = AppColors.OceanText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        product.itemCode?.takeIf { it.isNotBlank() }?.let { MetaPill(text = it, mono = true) }
                        MetaPill(text = product.barcode, mono = true)
                        product.brand?.takeIf { it.isNotBlank() }?.let { MetaPill(text = it) }
                        product.department?.takeIf { it.isNotBlank() }?.let { MetaPill(text = it) }
                        if (product.weightItem) {
                            Surface(
                                color = AppColors.AccentBlueContainer,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = "Weight (kg)",
                                    color = AppColors.AccentBlue,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Sync status banner (for items awaiting office approval or rejected)
            product.syncStatus?.let { st ->
                if (st == "ERROR") {
                    Surface(
                        color = AppColors.DangerContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AppColors.DangerBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (product.syncNote?.startsWith("Rejected by the office") == true) {
                                "${product.syncNote}. Fix it and save again to send it back."
                            } else {
                                "Not added to the POS: ${product.syncNote ?: "unknown reason"}. Fix it and save again to retry."
                            },
                            color = AppColors.Danger,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
                if (st == "PENDING") {
                    Surface(
                        color = AppColors.AmberContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AppColors.AmberBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Waiting for the office to approve it. It becomes an official product once approved.",
                            color = AppColors.Amber,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
            val showFront = !product.imageFront.isNullOrBlank() || product.hasFront
            val showBack = !product.imageBack.isNullOrBlank() || product.hasBack
            if (showFront || showBack) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("front" to (product.imageFront to showFront), "back" to (product.imageBack to showBack)).forEach { (slot, p) ->
                        val (img, show) = p
                        if (show) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, AppColors.Border),
                                modifier = Modifier.weight(1f).height(144.dp),
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    if (!img.isNullOrBlank()) LocalPhoto(img, Modifier.fillMaxSize())
                                    else RemotePhoto(product.barcode, slot, Modifier.fillMaxSize())
                                    Surface(
                                        color = Color(0xB30E1117),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                                    ) {
                                        Text(
                                            text = if (slot == "front") "Front" else "Back",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Selling Price Card (Warm Sand Coast & Calm Accent)
            val sandAccent = if (AppColors.isDark) AppColors.Sand else AppColors.SandDeep
            Surface(
                color = AppColors.SandContainer,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.2.dp, AppColors.SandBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Selling Price",
                                color = sandAccent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "Compare with shelf tag and edit if different",
                                color = AppColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        if (priceChanged) {
                            TextButton(
                                onClick = { priceText = qty2(product.origPrice) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text("Reset", color = AppColors.OceanText, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { if (isDecimal(it)) priceText = it },
                        singleLine = true,
                        isError = priceValue == null,
                        prefix = {
                            Text(
                                "Rs. ",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.TextSecondary,
                            )
                        },
                        trailingIcon = {
                            if (priceText.isNotEmpty()) {
                                IconButton(onClick = { priceText = "" }) {
                                    Icon(AppIcons.Close, contentDescription = "Clear price", tint = AppColors.TextSecondary)
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        textStyle = TextStyle(
                            fontSize = 30.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppColors.TextPrimary,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        colors = darkInputColors(focusedBorder = AppColors.Amber),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Database price: ${money(product.origPrice)}",
                            color = AppColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                        if (priceChanged) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                color = AppColors.DangerContainer,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, AppColors.DangerBorder),
                            ) {
                                Text(
                                    text = "Changed",
                                    color = AppColors.Danger,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Minus billing flag
            Surface(
                color = AppColors.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, AppColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { minusOpen = !minusOpen },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Allow minus billing",
                            color = AppColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (!minusOpen) {
                            Surface(
                                color = if (minus) AppColors.EmeraldContainer else AppColors.SurfaceElevated,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = if (minus) "Yes" else "No",
                                    color = if (minus) AppColors.EmeraldBright else AppColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        ExpandChevron(expanded = minusOpen)
                    }
                    AnimatedVisibility(
                        visible = minusOpen,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(color = AppColors.Divider)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Can be sold at the till when stock is zero (supervisor PIN)",
                                    color = AppColors.TextSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(10.dp))
                                Switch(checked = minus, onCheckedChange = { minus = it }, colors = coastalSwitchColors())
                            }
                        }
                    }
                }
            }

            // Shelf Quantity Card with Stepper + Quick Chips
            Surface(
                color = AppColors.Surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, AppColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { shelfOpen = !shelfOpen },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (product.weightItem) "Shelf Quantity (kg)" else "Shelf Quantity",
                                color = AppColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (product.weightItem) "Decimals allowed (e.g. 2.5)" else "Enter counted stock on shelf",
                                color = AppColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        if (!shelfOpen) {
                            Surface(
                                color = AppColors.SurfaceElevated,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = stockText.ifEmpty { "0" },
                                    color = AppColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        } else if (stockText.isNotEmpty()) {
                            TextButton(
                                onClick = { stockText = "" },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Clear", color = AppColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        ExpandChevron(expanded = shelfOpen)
                    }
                    AnimatedVisibility(
                        visible = shelfOpen,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HorizontalDivider(color = AppColors.Divider)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val step = if (product.weightItem) 0.5 else 1.0
                        StepperButton(
                            label = "−",
                            onClick = { adjustStock(-step) },
                            enabled = (stockValue ?: 0.0) > 0.0,
                        )
                        OutlinedTextField(
                            value = stockText,
                            onValueChange = { if (isDecimal(it)) stockText = it },
                            placeholder = {
                                Text(
                                    "0",
                                    fontSize = 26.sp,
                                    color = AppColors.TextMuted,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            },
                            singleLine = true,
                            isError = stockValue == null,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (product.weightItem) KeyboardType.Decimal else KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { validateNow() }),
                            textStyle = TextStyle(
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                color = AppColors.TextPrimary,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = darkInputColors(),
                            modifier = Modifier.weight(1f),
                        )
                        StepperButton(
                            label = "+",
                            onClick = { adjustStock(step) },
                            enabled = true,
                        )
                    }

                    // Quick increment chips for one-handed counting
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val presets = if (product.weightItem) {
                            listOf("+0.5" to 0.5, "+1" to 1.0, "+5" to 5.0)
                        } else {
                            listOf("+1" to 1.0, "+5" to 5.0, "+10" to 10.0, "+25" to 25.0)
                        }
                        presets.forEach { (label, delta) ->
                            Surface(
                                onClick = { adjustStock(delta) },
                                color = AppColors.SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, AppColors.Border),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = label,
                                    color = AppColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                        }
                    }
                    }
                    }
                }
            }

            // Secondary actions kept in the scrollable area so the sticky bottom bar stays compact
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "More Actions",
                    color = AppColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
                OutlinedButton(
                    onClick = onClone,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, AppColors.OceanBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.OceanText),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(AppIcons.Copy, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Clone as another size", fontWeight = FontWeight.SemiBold)
                }
                if (product.validated) {
                    OutlinedButton(
                        onClick = {
                            catalog.unvalidate(id)
                            Toast.makeText(ctx, "Validation removed", Toast.LENGTH_SHORT).show()
                            onSavedNext()
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AppColors.DangerBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Danger),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("Remove Validation", fontWeight = FontWeight.Medium)
                    }
                }
                if (canEdit) {
                    OutlinedButton(
                        onClick = { askDelete = true },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AppColors.DangerBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Danger),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(AppIcons.Trash, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Delete this item", fontWeight = FontWeight.Medium)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun StepperButton(label: String, onClick: () -> Unit, enabled: Boolean) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = AppColors.SurfaceElevated,
            contentColor = AppColors.TextPrimary,
            disabledContainerColor = AppColors.Surface,
            disabledContentColor = AppColors.TextMuted,
        ),
        border = BorderStroke(1.dp, if (enabled) AppColors.Border else Color.Transparent),
        modifier = Modifier.size(54.dp),
    ) {
        Text(label, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MetaPill(text: String, mono: Boolean = false) {
    Surface(
        color = AppColors.SurfaceElevated,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = text,
            color = AppColors.TextSecondary,
            fontSize = 12.sp,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

private fun isDecimal(v: String) = v.all { it.isDigit() || it == '.' } && v.count { it == '.' } <= 1
fun qty2(v: Double) = if (v == floor(v)) v.toLong().toString() else v.toString()

// ---------------------------------------------------------------- PRODUCTS (search + filter)
/** Confirms that [newBarcode] is the real barcode of [product]: it replaces the catalog one, which stays as an extra barcode. */
@Composable
fun BarcodeFixDialog(catalog: CatalogDb, product: Product, newBarcode: String, onDone: (Long) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = AppColors.SurfaceElevated,
        titleContentColor = AppColors.TextPrimary,
        textContentColor = AppColors.TextSecondary,
        shape = RoundedCornerShape(20.dp),
        title = { Text("Use the new barcode?", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(product.name, color = AppColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Surface(
                    color = AppColors.Background,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AppColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("New: $newBarcode", color = AppColors.OceanText, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("Old: ${product.barcode}", color = AppColors.TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    }
                }
                Text("The new barcode replaces the old one on this product. Scanning the old one still finds it.", fontSize = 13.sp)
                error?.let { Text(it, color = AppColors.Danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.OceanPrimary,
                    contentColor = AppColors.Ivory,
                ),
                onClick = {
                    val err = catalog.changeBarcode(product.id, newBarcode, StaffPrefs.name(ctx))
                    if (err == null) { Toast.makeText(ctx, "Barcode changed", Toast.LENGTH_SHORT).show(); onDone(product.id) } else error = err
                },
            ) { Text("Use New Barcode", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel", color = AppColors.TextSecondary) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductsScreen(
    catalog: CatalogDb,
    stats: Stats,
    pickBarcode: String? = null,
    fixBarcode: Boolean = false,
    onBack: () -> Unit,
    onAddNew: () -> Unit = {},
    onOpen: (Product) -> Unit,
    onFixed: (Long) -> Unit = {},
    onSync: () -> Unit = {},
    initialFilter: Filter = Filter.ALL,
    initialQuery: String = "",
    initialScroll: Int = 0,
    onState: (Filter, String) -> Unit = { _, _ -> },
    onScroll: (Int) -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    // Remember where the list was, so coming back from a product shows the same filter, search and position
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialScroll)
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(filter, query) {
        onState(filter, query)
        if (initialized) listState.scrollToItem(0) else initialized = true
    }
    LaunchedEffect(listState) { snapshotFlow { listState.firstVisibleItemIndex }.collect { onScroll(it) } }
    val items = remember(query, filter, stats) { catalog.list(query, filter) }
    val ctx = LocalContext.current
    val staffName = StaffPrefs.name(ctx).ifEmpty { "Not set up" }
    // "Same product, correct barcode": the picked product gets the scanned barcode after a confirmation
    var confirmFix by remember { mutableStateOf<Product?>(null) }
    confirmFix?.let { p ->
        BarcodeFixDialog(catalog, p, pickBarcode ?: "", onDone = { confirmFix = null; onFixed(it) }, onCancel = { confirmFix = null })
    }
    val progress = if (stats.total == 0) 0f else stats.validated.toFloat() / stats.total
    val remaining = (stats.total - stats.validated).coerceAtLeast(0)
    val pct = if (stats.total == 0) 0 else ((stats.validated * 100f) / stats.total).roundToInt()

    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        Column(Modifier.fillMaxSize()) {
            if (pickBarcode != null) {
                CoastalSubTopBar(
                    title = if (fixBarcode) "Fix Barcode" else "Copy From Product",
                    onBack = onBack,
                )
            } else {
                CoastalTopBar(
                    title = "Products",
                    subtitle = staffName,
                    icon = AppIcons.ListIcon,
                    catalog = catalog,
                    refresh = stats,
                    onSyncSettings = onSync,
                )
            }

            if (pickBarcode != null) {
                Surface(
                    color = AppColors.AmberContainer,
                    border = BorderStroke(1.dp, AppColors.AmberBorder),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (fixBarcode) "Tap the product this barcode belongs to" else "Tap the product to copy details from",
                            color = AppColors.Amber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                        Text(
                            text = "Barcode: $pickBarcode",
                            color = AppColors.TextSecondary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }

            // Search box (Workspace 5 rounded-2xl input)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Search name, barcode, or brand", color = AppColors.TextMuted) },
                leadingIcon = {
                    Icon(AppIcons.Search, contentDescription = null, tint = AppColors.TextMuted, modifier = Modifier.size(19.dp))
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(AppIcons.Close, contentDescription = "Clear search", tint = AppColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = AppColors.Surface,
                    unfocusedContainerColor = AppColors.Surface,
                    focusedBorderColor = AppColors.OceanPrimary,
                    unfocusedBorderColor = AppColors.Border,
                    focusedTextColor = AppColors.TextPrimary,
                    unfocusedTextColor = AppColors.TextPrimary,
                    cursorColor = AppColors.OceanPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )

            // Primary filter chips (Workspace 5 Ocean pill style)
            val addedN = remember(stats) { catalog.addedCounts() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProductFilterChip("All (${stats.total})", filter == Filter.ALL) { filter = Filter.ALL }
                ProductFilterChip("Validated (${stats.validated})", filter == Filter.VALIDATED) { filter = Filter.VALIDATED }
                ProductFilterChip("Pending ($remaining)", filter == Filter.NOT_VALIDATED) { filter = Filter.NOT_VALIDATED }
                ProductFilterChip("Added (${addedN[0]})", filter.isAdded) { filter = Filter.ADDED }
            }

            // Smoothly animated sub-filter strip when viewing Added items
            AnimatedVisibility(
                visible = filter.isAdded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, AppColors.Border),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AddedSubChip("All Added (${addedN[0]})", filter == Filter.ADDED, AppColors.TextPrimary, AppColors.SurfaceHighlight) { filter = Filter.ADDED }
                        AddedSubChip("New (${addedN[1]})", filter == Filter.ADDED_NEW, AppColors.AccentBlue, AppColors.AccentBlueContainer) { filter = Filter.ADDED_NEW }
                        AddedSubChip("Clone (${addedN[2]})", filter == Filter.ADDED_CLONE, AppColors.AccentPurple, AppColors.AccentPurpleContainer) { filter = Filter.ADDED_CLONE }
                        AddedSubChip("Waiting (${addedN[3]})", filter == Filter.ADDED_WAITING, AppColors.Amber, AppColors.AmberContainer) { filter = Filter.ADDED_WAITING }
                        AddedSubChip("Approved (${addedN[4]})", filter == Filter.ADDED_APPROVED, AppColors.EmeraldBright, AppColors.EmeraldContainer) { filter = Filter.ADDED_APPROVED }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${items.size} shown", color = AppColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                if (filter.isAdded && addedN[3] > 0) {
                    Spacer(Modifier.weight(1f))
                    Text("${addedN[3]} waiting for office", color = AppColors.Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            val animatedProgress by animateFloatAsState(targetValue = progress, animationSpec = tween(500), label = "listProgress")

            if (items.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp).padding(bottom = 84.dp), contentAlignment = Alignment.Center) {
                    Surface(
                        color = AppColors.Surface,
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, AppColors.Border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(AppIcons.Search, contentDescription = null, tint = AppColors.TextMuted, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (query.isNotBlank()) "No products match \"$query\"" else "No products in this filter",
                                color = AppColors.TextSecondary,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center,
                            )
                            if (query.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                TextButton(onClick = { query = "" }) {
                                    Text("Clear Search", color = AppColors.OceanText, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).imePadding().navigationBarsPadding(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 4.dp,
                        bottom = if (pickBarcode != null) 24.dp else 108.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Scrollable Workspace 5 Ocean-gradient Hero Card (scrolls away cleanly as you browse!)
                    if (pickBarcode == null && query.isBlank()) {
                        item(key = "__hero__") {
                            CoastalHeroCard(modifier = Modifier.padding(bottom = 2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Stock Validation", color = Color(0xFFE5D7C6), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "${stats.validated} / ${stats.total}",
                                            color = AppColors.Ivory,
                                            fontSize = 26.sp,
                                            letterSpacing = (-0.5).sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                    Surface(
                                        color = Color.White.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            text = "$pct% done",
                                            color = AppColors.Ivory,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                LinearProgressIndicator(
                                    progress = { animatedProgress },
                                    color = Color(0xFFE5D7C6),
                                    trackColor = Color.White.copy(alpha = 0.18f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                )
                                Spacer(Modifier.height(12.dp))
                                HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                Spacer(Modifier.height(10.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column {
                                        Text("Remaining", color = Color(0xFFD6C3AC), fontSize = 11.sp)
                                        Text(
                                            text = "$remaining",
                                            color = AppColors.Ivory,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("Added on Phone", color = Color(0xFFD6C3AC), fontSize = 11.sp)
                                        Text(
                                            text = "${addedN[0]}",
                                            color = AppColors.Ivory,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("Waiting Office", color = Color(0xFFD6C3AC), fontSize = 11.sp)
                                        Text(
                                            text = "${addedN[3]}",
                                            color = if (addedN[3] > 0) Color(0xFFFCD34D) else Color(0xFF6EE7B7),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    items(items, key = { it.id }) { p ->
                        ProductListCard(product = p, onClick = { if (fixBarcode && pickBarcode != null) confirmFix = p else onOpen(p) })
                    }
                    if (items.size >= 200) {
                        item {
                            Text(
                                text = "Showing first 200 products — refine your search to narrow results.",
                                color = AppColors.TextMuted,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        }

        if (pickBarcode == null) {
            CoastalFloatingDock(
                active = DockTab.PRODUCTS,
                onScan = onBack,
                onAddNew = onAddNew,
                onProducts = {},
                onSync = onSync,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun ProductFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = if (selected) AppColors.OceanPrimary else AppColors.Surface,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, if (selected) AppColors.OceanPrimary else AppColors.Border),
    ) {
        Text(
            text = label,
            color = if (selected) AppColors.Ivory else AppColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun AddedSubChip(label: String, selected: Boolean, accent: Color, activeBg: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = if (selected) activeBg else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (selected) accent.copy(alpha = 0.55f) else AppColors.Border.copy(alpha = 0.6f)),
    ) {
        Text(
            text = label,
            color = if (selected) accent else AppColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun SmallBadge(text: String, fg: Color, bg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(text, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** "New" or "Clone": how an item added on a phone came about. */
private fun addedKind(p: Product): String = if (p.addedTag?.startsWith("Clone", ignoreCase = true) == true) "Clone" else "New"

/** What the office has done with an added item. Approved = the POS made it and gave it its official item code. */
private fun addedState(p: Product): String = when {
    p.syncStatus == "ERROR" -> "Needs attention"
    p.syncStatus == "PENDING" -> "Waiting for office"
    (p.itemCode ?: "").startsWith("M-") -> "Not sent yet"
    else -> "Approved"
}

@Composable
private fun addedStyle(p: Product): Triple<String, Color, Color> = when (val s = addedState(p)) {
    "Approved" -> Triple(s, AppColors.EmeraldBright, AppColors.EmeraldContainer)
    "Waiting for office" -> Triple(s, AppColors.Amber, AppColors.AmberContainer)
    "Needs attention" -> Triple(s, AppColors.Danger, AppColors.DangerContainer)
    else -> Triple(s, AppColors.TextSecondary, AppColors.SurfaceElevated)
}

@Composable
private fun ProductListCard(product: Product, onClick: () -> Unit) {
    val initials = remember(product.name) {
        val parts = product.name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first()}${parts[1].first()}".uppercase()
        }
    }
    val (avatarBg, avatarFg) = when {
        product.syncStatus == "ERROR" -> AppColors.DangerContainer to AppColors.Danger
        product.syncStatus == "PENDING" -> AppColors.AmberContainer to AppColors.Amber
        product.validated -> AppColors.EmeraldContainer to AppColors.EmeraldBright
        else -> AppColors.SurfaceElevated to AppColors.TextSecondary
    }

    Surface(
        color = AppColors.Surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, if (product.validated) AppColors.EmeraldBorder.copy(alpha = 0.7f) else AppColors.Border.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .bouncilyClickable(onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Workspace 5-style circular tinted monogram/status avatar
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(avatarBg),
                    contentAlignment = Alignment.Center,
                ) {
                    if (product.validated && product.syncStatus != "ERROR" && product.syncStatus != "PENDING") {
                        Icon(AppIcons.Check, contentDescription = null, tint = avatarFg, modifier = Modifier.size(18.dp))
                    } else {
                        Text(initials, color = avatarFg, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = product.name,
                        color = AppColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (product.addedTag != null || product.syncStatus == "PENDING" || product.syncStatus == "ERROR") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (product.addedTag != null) {
                                val clone = addedKind(product) == "Clone"
                                SmallBadge(if (clone) "CLONE" else "NEW", if (clone) AppColors.AccentPurple else AppColors.AccentBlue, if (clone) AppColors.AccentPurpleContainer else AppColors.AccentBlueContainer)
                                val (text, fg, bg) = addedStyle(product)
                                SmallBadge(text, fg, bg)
                            } else if (product.syncStatus == "PENDING") SmallBadge("Waiting for office", AppColors.Amber, AppColors.AmberContainer)
                            else if (product.syncStatus == "ERROR") SmallBadge("Needs attention", AppColors.Danger, AppColors.DangerContainer)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = money(product.price),
                        color = if (product.price != product.origPrice) AppColors.Danger else AppColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    if (product.validated) {
                        Text(
                            text = "Qty ${qty(product.initialStock)}",
                            color = AppColors.EmeraldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    } else {
                        Text(
                            text = "Pending",
                            color = AppColors.TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Icon(AppIcons.ChevronRight, contentDescription = null, tint = AppColors.TextMuted, modifier = Modifier.size(16.dp))
            }

            HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.55f))

            val subtitle = buildString {
                append(product.barcode)
                if (!product.brand.isNullOrBlank()) {
                    append("  •  ")
                    append(product.brand)
                }
            }
            Text(
                text = subtitle,
                color = AppColors.TextSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------- ADD PRODUCT (new item or clone of an existing one)
/** Pick-list entry that leaves the category empty: the POS files the item under "Uncategorized" for the office to fix later. */
private const val NO_CATEGORY = "Not sure - leave for the office"

/** Text field with a scrollable, searchable list. [allowNew]: any typed text is accepted ("Add ..."); otherwise pick-only. */
@Composable
fun SearchableDropdown(
    label: String, value: String, options: List<String>, allowNew: Boolean,
    onChange: (String) -> Unit, error: Boolean = false, modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null, onNext: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf<String?>(null) } // text being typed in pick-only mode
    val shown = if (allowNew) value else (query ?: value)
    val filterText = (if (allowNew) value else (query ?: "")).trim()
    val matches = remember(options, filterText) {
        options.filter { filterText.isEmpty() || it.contains(filterText, ignoreCase = true) }.take(60)
    }
    val exact = options.any { it.equals(filterText, ignoreCase = true) }
    Box(modifier) {
        OutlinedTextField(
            value = shown,
            onValueChange = { if (allowNew) onChange(it) else query = it; expanded = true },
            label = { Text(label) },
            singleLine = true,
            isError = error,
            keyboardOptions = KeyboardOptions(imeAction = if (onNext != null) ImeAction.Next else ImeAction.Done),
            keyboardActions = KeyboardActions(onNext = { expanded = false; onNext?.invoke() }),
            trailingIcon = {
                IconButton(onClick = { expanded = !expanded }) {
                    ExpandChevron(expanded = expanded)
                }
            },
            shape = RoundedCornerShape(12.dp),
            colors = darkInputColors(),
            modifier = Modifier.fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { if (it.isFocused) expanded = true else query = null },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            properties = PopupProperties(focusable = false),
            containerColor = AppColors.SurfaceElevated,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.heightIn(max = 280.dp),
        ) {
            if (allowNew && filterText.isNotEmpty() && !exact) {
                DropdownMenuItem(
                    text = { Text("Add \"$filterText\"", color = AppColors.OceanText, fontWeight = FontWeight.Bold) },
                    onClick = { onChange(filterText); expanded = false },
                )
            }
            matches.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt, color = AppColors.TextPrimary) },
                    onClick = { onChange(opt); query = null; expanded = false },
                )
            }
            if (matches.isEmpty() && !(allowNew && filterText.isNotEmpty())) {
                DropdownMenuItem(text = { Text("No match", color = AppColors.TextMuted) }, onClick = {}, enabled = false)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddProductScreen(
    catalog: CatalogDb,
    hasCamera: Boolean,
    initialBarcode: String,
    cloneFromId: Long?,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onOpenExisting: (Long) -> Unit = {},
    initialName: String = "",
    onCloneFrom: (Long, String, String) -> Unit = { _, _, _ -> },
    editId: Long? = null,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val editing = remember(editId) { editId?.let { catalog.get(it) } }
    if (editId != null && (editing == null || !catalog.canEditAdded(editing))) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val isEdit = editing != null
    val source = remember(cloneFromId) { if (isEdit) null else cloneFromId?.let { catalog.get(it) } }
    val isClone = source != null
    val cats = remember { catalog.categories() }
    val uoms = remember { catalog.uoms() }
    val brands = remember { catalog.brands() }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }

    val base = editing ?: source
    val initialCatLabel = remember(base, cats) {
        base?.let { CategoryOpt(it.department ?: "", it.categoryPrefix ?: "").label }
            ?.takeIf { l -> cats.any { it.label == l } } ?: ""
    }
    val origFront = editing?.imageFront
    val origBack = editing?.imageBack
    val origPackText = if (isEdit && editing!!.packSize > 0) qty2(editing.packSize) else ""
    val origPriceText = if (isEdit && editing!!.price > 0) qty2(editing.price) else ""
    val origStockText = if (isEdit && editing!!.initialStock > 0) qty(editing.initialStock) else ""

    var itemCode by rememberSaveable { mutableStateOf(editing?.itemCode?.takeIf { it.isNotBlank() } ?: DeviceInfo.nextItemCode(ctx)) }
    var barcode by rememberSaveable { mutableStateOf(editing?.barcode ?: initialBarcode) }
    val startName = when {
        isEdit -> editing!!.name
        isClone -> initialName.ifBlank { source!!.name }
        else -> initialName
    }
    var baselineBarcode by rememberSaveable { mutableStateOf(editing?.barcode ?: initialBarcode) }
    var baselineName by rememberSaveable { mutableStateOf(startName) }
    var name by rememberSaveable { mutableStateOf(startName) }
    var catOpen by rememberSaveable { mutableStateOf(false) }
    var catLabel by rememberSaveable { mutableStateOf(initialCatLabel) }
    var brand by rememberSaveable { mutableStateOf(base?.brand ?: "") }
    var uom by rememberSaveable { mutableStateOf(base?.uom ?: "") }
    var packSizeText by rememberSaveable { mutableStateOf(origPackText) }   // empty on clone: staff must type the new size
    var priceText by rememberSaveable { mutableStateOf(origPriceText) }     // empty on clone: sizes differ in price
    var manufacturer by rememberSaveable { mutableStateOf(base?.manufacturer ?: "") }
    var stockText by rememberSaveable { mutableStateOf(origStockText) }
    var weight by rememberSaveable { mutableStateOf(base?.weightItem ?: false) }
    var minus by rememberSaveable { mutableStateOf(base?.allowMinusBilling ?: false) }
    var front by rememberSaveable { mutableStateOf(origFront) }
    var back by rememberSaveable { mutableStateOf(origBack) }
    var frontCleared by rememberSaveable { mutableStateOf(false) }
    var backCleared by rememberSaveable { mutableStateOf(false) }
    var showMore by rememberSaveable { mutableStateOf(false) }
    var nameTouched by rememberSaveable { mutableStateOf(false) }
    var brandTouched by rememberSaveable { mutableStateOf(false) }
    var packSizeTouched by rememberSaveable { mutableStateOf(false) }
    var uomTouched by rememberSaveable { mutableStateOf(false) }
    var scanTorch by rememberSaveable { mutableStateOf(false) }
    var scanHasFlash by remember { mutableStateOf(true) }
    var autoOpenedScanner by rememberSaveable { mutableStateOf(!isEdit && initialBarcode.isBlank() && hasCamera) }
    var scanning by rememberSaveable { mutableStateOf(!isEdit && initialBarcode.isBlank() && hasCamera) }
    var hideSimilar by rememberSaveable { mutableStateOf(false) }
    var fixFor by remember { mutableStateOf<Product?>(null) }
    var added by rememberSaveable { mutableStateOf(0) }

    val hasRemoteFront = isEdit && editing!!.hasFront && front.isNullOrBlank() && !frontCleared
    val hasRemoteBack = isEdit && editing!!.hasBack && back.isNullOrBlank() && !backCleared

    // ---- photos
    var capturing by rememberSaveable { mutableStateOf<String?>(null) }
    fun takePhoto(slot: String) {
        if (!hasCamera) { Toast.makeText(ctx, "Allow camera permission first", Toast.LENGTH_LONG).show(); return }
        capturing = slot
    }
    fun photoTaken(slot: String, f: File) {
        val old = if (slot == "front") front else back
        val orig = if (slot == "front") origFront else origBack
        // Only delete temporary photos taken in this session; keep saved originals until Save succeeds
        if (old != null && old != f.name && old != orig) Photos.file(ctx, old).delete()
        if (slot == "front") { front = f.name; frontCleared = false } else { back = f.name; backCleared = false }
        capturing = null
    }
    fun discardPhotos() {
        front?.takeIf { it != origFront }?.let { Photos.file(ctx, it).delete() }
        back?.takeIf { it != origBack }?.let { Photos.file(ctx, it).delete() }
    }
    // The keyboard's Next button goes to the next thing still to fill: name, barcode, brand, package size, UOM, price, front photo
    val focusManager = LocalFocusManager.current
    val nameFocus = remember { FocusRequester() }; val barcodeFocus = remember { FocusRequester() }
    val brandFocus = remember { FocusRequester() }; val packFocus = remember { FocusRequester() }
    val uomFocus = remember { FocusRequester() }; val priceFocus = remember { FocusRequester() }
    val hasFrontPhoto = front != null || hasRemoteFront
    fun goNext(from: Int) {
        var i = from + 1
        while (i <= 6) {
            when (i) {
                1 -> if (barcode.isBlank()) { if (hasCamera) { focusManager.clearFocus(); autoOpenedScanner = false; scanning = true } else barcodeFocus.requestFocus(); return }
                2 -> if (brand.isBlank()) { brandFocus.requestFocus(); return }
                3 -> if (packSizeText.isBlank()) { packFocus.requestFocus(); return }
                4 -> if (uom.isBlank()) { uomFocus.requestFocus(); return }
                5 -> if (priceText.isBlank()) { priceFocus.requestFocus(); return }
                6 -> { focusManager.clearFocus(); if (!hasFrontPhoto) takePhoto("front"); return }
            }
            i++
        }
    }
    // Leaving throws unsaved changes away, so ask first when something was edited or a new photo was taken
    var askDiscard by rememberSaveable { mutableStateOf(false) }
    val started = if (isEdit) {
        name != startName || brand != (editing!!.brand ?: "") || uom != (editing.uom ?: "") ||
            packSizeText != origPackText || priceText != origPriceText || stockText != origStockText ||
            catLabel != initialCatLabel || manufacturer != (editing.manufacturer ?: "") ||
            weight != editing.weightItem || minus != editing.allowMinusBilling ||
            front != origFront || back != origBack || frontCleared || backCleared
    } else {
        front != null || back != null || priceText.isNotBlank() || stockText.isNotBlank() ||
            barcode != baselineBarcode || name != baselineName || packSizeText.isNotBlank() ||
            brand != (base?.brand ?: "") || uom != (base?.uom ?: "") ||
            catLabel != initialCatLabel || manufacturer != (base?.manufacturer ?: "") ||
            weight != (base?.weightItem ?: false) || minus != (base?.allowMinusBilling ?: false)
    }
    fun leave() { if (started) askDiscard = true else { discardPhotos(); onBack() } }
    BackHandler(enabled = !scanning && capturing == null) { leave() }
    if (askDiscard) AlertDialog(
        onDismissRequest = { askDiscard = false },
        containerColor = AppColors.SurfaceElevated,
        titleContentColor = AppColors.TextPrimary,
        textContentColor = AppColors.TextSecondary,
        shape = RoundedCornerShape(20.dp),
        title = { Text(if (isEdit) "Discard changes?" else "Discard this item?", fontWeight = FontWeight.SemiBold) },
        text = { Text(if (isEdit) "Your unsaved edits will be lost." else "What you typed and the photos will be lost.") },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.Danger,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                onClick = { askDiscard = false; discardPhotos(); onBack() },
            ) { Text("Discard", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = { askDiscard = false }) { Text("Keep Editing", color = AppColors.TextSecondary) } },
    )

    // ---- validation
    val existing = remember(barcode, isEdit) { if (isEdit) null else barcode.trim().takeIf { it.length >= 4 }?.let { catalog.findByBarcode(it) } }
    val packSize = packSizeText.toDoubleOrNull()
    val priceValue = priceText.toDoubleOrNull()
    val stockValue = if (stockText.isBlank()) 0.0 else stockText.toDoubleOrNull()
    val cat = cats.firstOrNull { it.label == catLabel }
    val identical = remember(isClone, name, packSize, uom, brand, manufacturer) {
        if (isClone && packSize != null) catalog.findIdentical(name, packSize, uom, brand, manufacturer) else null
    }
    val missing = buildList {
        if (barcode.trim().length < 4) add(if (barcode.isBlank()) "Barcode" else "Barcode (min 4 chars)")
        if (name.isBlank()) add("Name")
        if (isClone && name.isNotBlank() && name.trim().equals(source!!.name.trim(), ignoreCase = true)) add("Change the size in the name")
        if (uom.isBlank()) add("UOM")
        if (packSize == null || packSize <= 0) add("Package size")
        if (brand.isBlank()) add("Brand")
        if (priceValue == null || priceValue <= 0) add("Selling price")
        if (!hasFrontPhoto) add("Front photo")
    }
    val canSave = missing.isEmpty() && existing == null && identical == null && stockValue != null

    fun save(another: Boolean) {
        if (!canSave) return
        try {
            val payload = NewProduct(
                sourceId = cloneFromId, staff = StaffPrefs.name(ctx).ifEmpty { "staff" }, itemCode = itemCode,
                barcode = barcode.trim(), name = name.trim(), brand = brand.trim(), department = cat?.department ?: "Uncategorized",
                categoryPrefix = cat?.prefix ?: "UNC", uom = uom.trim(), packSize = packSize!!, price = priceValue!!,
                stock = stockValue!!, weight = weight, manufacturer = manufacturer.trim(), minusBilling = minus,
                imageFront = front, imageBack = back,
            )
            if (isEdit) {
                if (!catalog.updateAddedProduct(editId!!, payload)) {
                    discardPhotos()
                    Toast.makeText(ctx, "Item was already approved and can no longer be edited.", Toast.LENGTH_LONG).show()
                    onBack()
                    return
                }
                Toast.makeText(ctx, "Updated: ${name.trim()}", Toast.LENGTH_SHORT).show()
                onDone()
            } else {
                catalog.addProduct(payload)
                DeviceInfo.advance(ctx)
                Toast.makeText(ctx, "Saved & validated: ${name.trim()}", Toast.LENGTH_SHORT).show()
                if (another && isClone) {
                    added++
                    itemCode = DeviceInfo.nextItemCode(ctx)
                    barcode = ""; baselineBarcode = ""
                    name = source!!.name; baselineName = source.name
                    packSizeText = ""; priceText = ""; stockText = ""
                    front = null; back = null; frontCleared = false; backCleared = false
                    nameTouched = false; brandTouched = false; packSizeTouched = false; uomTouched = false
                    autoOpenedScanner = hasCamera; scanning = hasCamera
                } else onDone()
            }
        } catch (e: Exception) {
            Toast.makeText(ctx, "Could not save: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = AppColors.Background,
            topBar = {
                CoastalSubTopBar(
                    title = when {
                        isEdit -> "Edit Product Details"
                        isClone -> "Clone as another size"
                        else -> "Register New Product"
                    },
                    onBack = { leave() },
                )
            },
            bottomBar = {
                Surface(color = AppColors.Surface) {
                    Column {
                        HorizontalDivider(color = AppColors.Divider)
                        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            if (missing.isNotEmpty()) {
                                Text(
                                    text = "Missing (${missing.size}): ${missing.joinToString(" · ")}",
                                    color = AppColors.Amber,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            CoastalGradientButton(
                                text = if (isEdit) "Save Changes" else "Save & Validate",
                                icon = AppIcons.Check,
                                enabled = canSave,
                                brush = AppColors.HeroBrush,
                                contentColor = AppColors.Ivory,
                                heightDp = 56,
                                onClick = { save(false) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (isClone && !isEdit) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { save(true) },
                                    enabled = canSave,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, AppColors.OceanBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.OceanText),
                                    modifier = Modifier.fillMaxWidth().height(46.dp),
                                ) { Text("Save & Add Another Size", fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            },
        ) { pad ->
            Column(
                modifier = Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (isClone) {
                    Surface(
                        color = if (identical != null) AppColors.DangerContainer else AppColors.AccentBlueContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (identical != null) AppColors.DangerBorder else AppColors.AccentBlue.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (identical != null) "Already exists — change size, name, or brand"
                            else "Cloning: ${source!!.name}" + if (added > 0) "  ·  $added added" else "",
                            color = if (identical != null) AppColors.Danger else AppColors.AccentBlue,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                val sec1Done = barcode.trim().length >= 4 && existing == null && name.isNotBlank() &&
                    !(isClone && name.trim().equals(source!!.name.trim(), ignoreCase = true))
                val sec2Done = brand.isNotBlank() && packSize != null && packSize > 0 && uom.isNotBlank()
                val sec3Done = priceValue != null && priceValue > 0
                val sec4Done = hasFrontPhoto

                // Section 1: item code, name, barcode
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, if (sec1Done) AppColors.EmeraldBorder else AppColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader("1. Product & Barcode", done = sec1Done)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Temporary code", color = AppColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            MetaPill(text = itemCode, mono = true)
                        }
                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                nameTouched = true
                                if (it.isBlank()) hideSimilar = false
                            },
                            label = { Text("Product name (with size) *") },
                            isError = nameTouched && name.isBlank(),
                            trailingIcon = {
                                if (name.isNotEmpty()) {
                                    IconButton(onClick = { name = ""; hideSimilar = false }) {
                                        Icon(AppIcons.Close, contentDescription = "Clear name", tint = AppColors.TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { goNext(0) }),
                            shape = RoundedCornerShape(12.dp),
                            colors = darkInputColors(),
                            modifier = Modifier.fillMaxWidth().focusRequester(nameFocus),
                        )
                        // The catalog may already have this product under another barcode: offer to give it the scanned one
                        val similar = remember(name, barcode, hideSimilar, isEdit) {
                            if (isEdit || isClone || hideSimilar || barcode.trim().length < 4 || existing != null) emptyList() else catalog.similar(name, barcode.trim())
                        }
                        if (similar.isNotEmpty()) {
                            Surface(
                                color = AppColors.AmberContainer,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, AppColors.AmberBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = "Similar in catalog (${similar.size})",
                                                color = AppColors.Amber,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "Same item with a different barcode, or another size?",
                                                color = AppColors.TextSecondary,
                                                fontSize = 11.sp,
                                            )
                                        }
                                        Surface(
                                            onClick = { hideSimilar = true },
                                            color = AppColors.Surface.copy(alpha = 0.7f),
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(
                                                text = "Dismiss",
                                                color = AppColors.TextSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                    Surface(
                                        color = AppColors.Surface,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, AppColors.Border),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column {
                                            similar.forEachIndexed { idx, p ->
                                                if (idx > 0) HorizontalDivider(color = AppColors.Border)
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            text = p.name,
                                                            color = AppColors.TextPrimary,
                                                            fontSize = 13.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(
                                                            text = money(p.price),
                                                            color = AppColors.Amber,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                        )
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        Text(
                                                            text = p.barcode,
                                                            color = AppColors.TextSecondary,
                                                            fontSize = 11.sp,
                                                            fontFamily = FontFamily.Monospace,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        if (p.addedTag != null) {
                                                            SmallBadge("On phone", AppColors.AccentBlue, AppColors.AccentBlueContainer)
                                                        }
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                                        Surface(
                                                            onClick = { if (p.addedTag != null) { discardPhotos(); onOpenExisting(p.id) } else fixFor = p },
                                                            color = AppColors.OceanContainer,
                                                            shape = RoundedCornerShape(8.dp),
                                                            border = BorderStroke(1.dp, AppColors.OceanBorder),
                                                            modifier = Modifier.weight(1f).height(34.dp),
                                                        ) {
                                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                                Text(
                                                                    text = if (p.addedTag != null) "Open It" else "Same Product",
                                                                    color = AppColors.OceanText,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    maxLines = 1,
                                                                    softWrap = false,
                                                                )
                                                            }
                                                        }
                                                        Surface(
                                                            onClick = { discardPhotos(); onCloneFrom(p.id, barcode.trim(), name.trim()) },
                                                            color = AppColors.SurfaceElevated,
                                                            shape = RoundedCornerShape(8.dp),
                                                            border = BorderStroke(1.dp, AppColors.Border),
                                                            modifier = Modifier.weight(1f).height(34.dp),
                                                        ) {
                                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                                Text(
                                                                    text = "Another Size",
                                                                    color = AppColors.TextPrimary,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    maxLines = 1,
                                                                    softWrap = false,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        fixFor?.let { p ->
                            BarcodeFixDialog(catalog, p, barcode.trim(), onDone = { id -> fixFor = null; discardPhotos(); onOpenExisting(id) }, onCancel = { fixFor = null })
                        }
                        Text("Barcode *", color = AppColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        if (isEdit) {
                            Surface(
                                color = AppColors.Background,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, AppColors.Border),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = barcode,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.TextPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text("Locked", color = AppColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = barcode,
                                    onValueChange = { barcode = it.filter { c -> !c.isWhitespace() } },
                                    singleLine = true,
                                    placeholder = { Text("Scan or type", color = AppColors.TextMuted) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                    keyboardActions = KeyboardActions(onNext = { goNext(1) }),
                                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = darkInputColors(),
                                    modifier = Modifier.weight(1f).focusRequester(barcodeFocus),
                                )
                                if (hasCamera) {
                                    Button(
                                        onClick = { autoOpenedScanner = false; scanning = true },
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = AppColors.OceanPrimary,
                                            contentColor = AppColors.Ivory,
                                        ),
                                        modifier = Modifier.height(56.dp),
                                    ) {
                                        Icon(AppIcons.Barcode, contentDescription = "Scan barcode", modifier = Modifier.size(22.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Scan", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        if (existing != null) {
                            Surface(
                                color = AppColors.DangerContainer,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, AppColors.DangerBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Barcode already exists", color = AppColors.Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(existing.name, color = AppColors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (!isClone) {
                                        Spacer(Modifier.width(8.dp))
                                        Surface(
                                            onClick = { discardPhotos(); onOpenExisting(existing.id) },
                                            color = AppColors.OceanContainer,
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, AppColors.OceanBorder),
                                        ) {
                                            Text(
                                                "Open It",
                                                color = AppColors.OceanText,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Required details: brand, UOM, package size
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, if (sec2Done) AppColors.EmeraldBorder else AppColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader("2. Brand & Size", done = sec2Done)
                        SearchableDropdown("Brand *", brand, brands, allowNew = true, onChange = { brand = it; brandTouched = true }, error = brandTouched && brand.isBlank(),
                            focusRequester = brandFocus, onNext = { goNext(2) })
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = packSizeText, onValueChange = { if (isDecimal(it)) { packSizeText = it; packSizeTouched = true } },
                                label = { Text("Package size *") }, singleLine = true,
                                placeholder = { source?.takeIf { it.packSize > 0 }?.let { Text("was ${qty2(it.packSize)} ${it.uom ?: ""}".trim(), color = AppColors.TextMuted) } },
                                isError = packSizeTouched && (packSize == null || packSize <= 0),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                keyboardActions = KeyboardActions(onNext = { goNext(3) }),
                                shape = RoundedCornerShape(12.dp), colors = darkInputColors(), modifier = Modifier.weight(1f).focusRequester(packFocus),
                            )
                            SearchableDropdown("UOM *", uom, uoms, allowNew = true, onChange = { uom = it; uomTouched = true }, error = uomTouched && uom.isBlank(), modifier = Modifier.weight(1f),
                                focusRequester = uomFocus, onNext = { goNext(4) })
                        }
                    }
                }

                // Price (Warm Sand Coast & Calm card)
                val addSandAccent = if (AppColors.isDark) AppColors.Sand else AppColors.SandDeep
                Surface(
                    color = AppColors.SandContainer,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.2.dp, if (sec3Done) AppColors.EmeraldBorder else AppColors.SandBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader("3. Selling Price", done = sec3Done, titleColor = addSandAccent)
                        OutlinedTextField(
                            value = priceText,
                            onValueChange = { if (isDecimal(it)) priceText = it },
                            singleLine = true,
                            placeholder = { Text("0", fontSize = 26.sp, color = AppColors.TextMuted) },
                            prefix = { Text("Rs. ", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextSecondary) },
                            trailingIcon = {
                                if (priceText.isNotEmpty()) {
                                    IconButton(onClick = { priceText = "" }) {
                                        Icon(AppIcons.Close, contentDescription = "Clear price", tint = AppColors.TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { goNext(5) }),
                            textStyle = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.TextPrimary),
                            shape = RoundedCornerShape(14.dp),
                            colors = darkInputColors(focusedBorder = AppColors.OceanPrimary),
                            modifier = Modifier.fillMaxWidth().focusRequester(priceFocus),
                        )
                    }
                }

                // Photos
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, if (sec4Done) AppColors.EmeraldBorder else AppColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader("4. Product Photos", done = sec4Done)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PhotoTile(
                                label = "Front *",
                                fileName = front,
                                remoteBarcode = if (hasRemoteFront) barcode else null,
                                remoteSlot = "front",
                                modifier = Modifier.weight(1f),
                                required = true,
                                onRemove = {
                                    front?.takeIf { it != origFront }?.let { Photos.file(ctx, it).delete() }
                                    front = null
                                    frontCleared = true
                                },
                            ) { takePhoto("front") }
                            PhotoTile(
                                label = "Back (optional)",
                                fileName = back,
                                remoteBarcode = if (hasRemoteBack) barcode else null,
                                remoteSlot = "back",
                                modifier = Modifier.weight(1f),
                                required = false,
                                onRemove = {
                                    back?.takeIf { it != origBack }?.let { Photos.file(ctx, it).delete() }
                                    back = null
                                    backCleared = true
                                },
                            ) { takePhoto("back") }
                        }
                    }
                }

                // Category is optional, so it sits folded; the header shows what will be saved
                Surface(color = AppColors.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, AppColors.Border), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth().clickable { catOpen = !catOpen }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Category (optional)", color = AppColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(if (catLabel.isBlank()) "Not set - the office will fill it in" else catLabel, color = AppColors.TextSecondary, fontSize = 12.sp)
                            }
                            ExpandChevron(expanded = catOpen)
                        }
                        AnimatedVisibility(
                            visible = catOpen,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HorizontalDivider(color = AppColors.Divider)
                                SearchableDropdown("Category", catLabel, listOf(NO_CATEGORY) + cats.map { it.label }, allowNew = false, onChange = { catLabel = if (it == NO_CATEGORY) "" else it })
                            }
                        }
                    }
                }

                // Optional details
                Surface(color = AppColors.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, AppColors.Border), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth().clickable { showMore = !showMore }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("More details (optional)", color = AppColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                val summary = buildList {
                                    if (manufacturer.isNotBlank()) add(manufacturer.trim())
                                    if (weight) add("Weight (kg)")
                                    if (minus) add("Minus billing")
                                    if (stockText.isNotBlank()) add("Qty: $stockText")
                                }.joinToString(" · ")
                                if (!showMore && summary.isNotEmpty()) {
                                    Text(summary, color = AppColors.OceanText, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                } else if (!showMore) {
                                    Text("Manufacturer, weight item, minus billing, shelf stock", color = AppColors.TextSecondary, fontSize = 12.sp)
                                }
                            }
                            ExpandChevron(expanded = showMore)
                        }
                        AnimatedVisibility(
                            visible = showMore,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(color = AppColors.Divider)
                            OutlinedTextField(
                                value = manufacturer, onValueChange = { manufacturer = it },
                                label = { Text("Manufacturer / Dealer") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                shape = RoundedCornerShape(12.dp), colors = darkInputColors(), modifier = Modifier.fillMaxWidth(),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Sold by weight (kg)", color = AppColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                Switch(checked = weight, onCheckedChange = { weight = it }, colors = coastalSwitchColors())
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Allow minus billing", color = AppColors.TextPrimary, fontSize = 14.sp)
                                    Text("Can be sold at the till when stock is zero (supervisor PIN)", color = AppColors.TextSecondary, fontSize = 11.sp)
                                }
                                Switch(checked = minus, onCheckedChange = { minus = it }, colors = coastalSwitchColors())
                            }
                            Text(if (weight) "Shelf quantity (kg)" else "Shelf quantity", color = AppColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                val step = if (weight) 0.5 else 1.0
                                StepperButton(label = "−", onClick = { stockText = qty(max(0.0, (stockValue ?: 0.0) - step)) }, enabled = (stockValue ?: 0.0) > 0.0)
                                OutlinedTextField(
                                    value = stockText,
                                    onValueChange = { if (isDecimal(it)) stockText = it },
                                    placeholder = { Text("0", fontSize = 26.sp, color = AppColors.TextMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = if (weight) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { save(false) }),
                                    textStyle = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = AppColors.TextPrimary),
                                    shape = RoundedCornerShape(12.dp), colors = darkInputColors(), modifier = Modifier.weight(1f),
                                )
                                StepperButton(label = "+", onClick = { stockText = qty((stockValue ?: 0.0) + step) }, enabled = true)
                            }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        capturing?.let { slot -> PhotoCapture(slot, onUse = { photoTaken(slot, it) }, onCancel = { capturing = null }) }
        if (scanning) {
            fun handleScannerBack() {
                scanTorch = false
                if (autoOpenedScanner && !started && barcode.isBlank()) {
                    discardPhotos()
                    onBack()
                } else {
                    autoOpenedScanner = false
                    scanning = false
                }
            }
            BackHandler { handleScannerBack() }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                CameraScanner(
                    modifier = Modifier.fillMaxSize(),
                    paused = false,
                    torch = scanTorch,
                    onHasFlash = { scanHasFlash = it },
                    onBarcode = { code ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
                        barcode = code.trim()
                        autoOpenedScanner = false
                        scanning = false
                        scanTorch = false
                        // Registering something the phone already has: go to that product instead (clones keep the form)
                        if (!isClone) catalog.findByBarcode(barcode)?.let { discardPhotos(); onOpenExisting(it.id) }
                    },
                )
                ScannerViewfinderOverlay(Modifier.fillMaxSize())
                Surface(
                    color = Color(0xCC19232C),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.align(Alignment.Center).offset(y = 104.dp),
                ) {
                    Text(
                        text = "Scan the new product's barcode",
                        color = AppColors.Ivory,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }

                // Top-start: Back button (exits straight to previous screen when auto-opened)
                Surface(
                    onClick = { handleScannerBack() },
                    color = Color(0xCC19232C),
                    shape = androidx.compose.foundation.shape.CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(14.dp).size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(AppIcons.Back, contentDescription = "Back", tint = AppColors.Ivory, modifier = Modifier.size(20.dp))
                    }
                }

                // Top-end: Torch pill (only when device has flash)
                if (scanHasFlash) {
                    Surface(
                        onClick = { scanTorch = !scanTorch },
                        color = if (scanTorch) Color(0xE6362E22) else Color(0xCC19232C),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, if (scanTorch) Color(0xFFFCD34D) else Color.White.copy(alpha = 0.2f)),
                        modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Icon(AppIcons.Torch, contentDescription = "Toggle torch", tint = if (scanTorch) Color(0xFFFCD34D) else AppColors.Ivory, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (scanTorch) "Torch ON" else "Torch", color = if (scanTorch) Color(0xFFFCD34D) else AppColors.Ivory, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Bottom: Type Barcode Manually pill so staff can open the form without scanning
                Surface(
                    onClick = {
                        autoOpenedScanner = false
                        scanning = false
                        scanTorch = false
                    },
                    color = Color(0xD919232C),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Icon(AppIcons.Keyboard, contentDescription = null, tint = AppColors.Ivory, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Type Barcode Manually", color = AppColors.Ivory, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, done: Boolean, titleColor: Color = AppColors.TextPrimary) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = titleColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Surface(
            color = if (done) AppColors.EmeraldContainer else AppColors.SurfaceElevated,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, if (done) AppColors.EmeraldBorder else AppColors.Border),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                if (done) {
                    Icon(AppIcons.Check, contentDescription = null, tint = AppColors.EmeraldBright, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                }
                Text(
                    text = if (done) "Done" else "Required",
                    color = if (done) AppColors.EmeraldBright else AppColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun PhotoTile(
    label: String,
    fileName: String?,
    modifier: Modifier,
    required: Boolean = true,
    remoteBarcode: String? = null,
    remoteSlot: String = "front",
    onRemove: () -> Unit,
    onClick: () -> Unit,
) {
    val hasImage = fileName != null || remoteBarcode != null
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            Surface(
                onClick = onClick,
                color = AppColors.SurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, when {
                    hasImage -> AppColors.EmeraldBorder
                    required -> AppColors.SandBorder
                    else -> AppColors.Border
                }),
                modifier = Modifier.fillMaxWidth().height(130.dp),
            ) {
                when {
                    fileName != null -> LocalPhoto(fileName, Modifier.fillMaxSize())
                    remoteBarcode != null -> RemotePhoto(remoteBarcode, remoteSlot, Modifier.fillMaxSize())
                    else -> Box(contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(AppIcons.Plus, contentDescription = null, tint = AppColors.OceanText, modifier = Modifier.size(28.dp))
                            Text("Take photo", color = AppColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (fileName != null) {
                // Small red close button in the corner: removes the local photo
                Surface(
                    onClick = onRemove,
                    color = AppColors.Danger,
                    shape = androidx.compose.foundation.shape.CircleShape,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(AppIcons.Close, contentDescription = "Remove photo", tint = MaterialTheme.colorScheme.onError, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Text(if (hasImage) "$label · tap to retake" else label, color = AppColors.TextSecondary, fontSize = 12.sp)
    }
}

@Composable
private fun darkInputColors(focusedBorder: Color = AppColors.OceanPrimary) = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = AppColors.Background,
    unfocusedContainerColor = AppColors.Background,
    errorContainerColor = AppColors.Background,
    focusedBorderColor = focusedBorder,
    unfocusedBorderColor = AppColors.Border,
    errorBorderColor = AppColors.Danger,
    focusedLabelColor = AppColors.OceanText,
    unfocusedLabelColor = AppColors.TextSecondary,
    focusedTextColor = AppColors.TextPrimary,
    unfocusedTextColor = AppColors.TextPrimary,
    cursorColor = focusedBorder,
)
