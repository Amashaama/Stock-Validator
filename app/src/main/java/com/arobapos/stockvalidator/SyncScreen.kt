package com.arobapos.stockvalidator

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun syncInputColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = AppColors.Background,
    unfocusedContainerColor = AppColors.Background,
    focusedBorderColor = AppColors.OceanPrimary,
    unfocusedBorderColor = AppColors.Border,
    focusedLabelColor = AppColors.OceanText,
    unfocusedLabelColor = AppColors.TextSecondary,
    focusedTextColor = AppColors.TextPrimary,
    unfocusedTextColor = AppColors.TextPrimary,
    cursorColor = AppColors.OceanPrimary,
)

/**
 * Small always-visible sync button for the top bars. Tap = sync now (or open setup if sync is not set up yet);
 * long-press = open the sync settings. [refresh] changes whenever the screen's data changes, so "N waiting" stays current.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SyncChip(catalog: CatalogDb, refresh: Any, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val connected = SyncPrefs.verified(ctx) && SyncPrefs.keyIsSet(ctx) && SyncPrefs.address(ctx).isNotBlank()
    val on = connected && SyncPrefs.enabled(ctx)
    val waiting = remember(refresh, SyncState.done, SyncState.running) { catalog.dirtyCount() }
    val (text, tone, bg) = when {
        !connected -> Triple("Setup", AppColors.TextSecondary, AppColors.Surface)
        !on -> Triple("Sync off", AppColors.TextSecondary, AppColors.Surface)
        SyncState.running -> Triple("Syncing…", AppColors.EmeraldBright, AppColors.EmeraldContainer)
        SyncState.failed -> Triple("No POS", AppColors.Danger, AppColors.DangerContainer)
        waiting > 0 -> Triple("$waiting waiting", AppColors.Amber, AppColors.AmberContainer)
        else -> Triple("Synced", AppColors.EmeraldBright, AppColors.EmeraldContainer)
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, tone.copy(alpha = 0.4f)),
        modifier = modifier.combinedClickable(
            onClick = {
                if (!on) onSettings()
                else if (!SyncState.running) scope.launch {
                    Toast.makeText(ctx, SyncManager.syncNow(ctx, catalog), Toast.LENGTH_LONG).show()
                }
            },
            onLongClick = onSettings,
        ),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (SyncState.running && on) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp, color = tone)
                Spacer(Modifier.width(6.dp))
            } else {
                Box(Modifier.size(7.dp).background(tone, CircleShape))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, color = tone, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** Sync & Settings screen styled in Workspace 5 Coast & Calm aesthetic with Dark/Light appearance toggle. */
@Composable
fun SyncSettingsScreen(
    catalog: CatalogDb,
    onBack: () -> Unit,
    onScan: () -> Unit = onBack,
    onProducts: () -> Unit = onBack,
    onAddNew: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by rememberSaveable { mutableStateOf(SyncPrefs.enabled(ctx)) }
    var address by rememberSaveable { mutableStateOf(SyncPrefs.address(ctx)) }
    var key by rememberSaveable { mutableStateOf(SyncPrefs.key(ctx)) }
    var verified by remember { mutableStateOf(SyncPrefs.verified(ctx)) }
    var office by rememberSaveable { mutableStateOf(!SyncPrefs.verified(ctx)) }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    val last = remember(SyncState.done, SyncState.message) { SyncPrefs.lastSync(ctx) }
    val waiting = remember(SyncState.running, SyncState.message, SyncState.done) { catalog.dirtyCount() }
    val staffName = StaffPrefs.name(ctx)
    val dark = ThemePrefs.darkMode

    fun store() {
        SyncPrefs.save(ctx, enabled, address, key)
        verified = SyncPrefs.verified(ctx)
    }

    fun refreshConnection() {
        verified = SyncPrefs.verified(ctx)
        address = SyncPrefs.address(ctx)
        enabled = SyncPrefs.enabled(ctx)
    }

    fun findPos() {
        store()
        busy = true
        result = ""
        scope.launch {
            result = SyncManager.findPos(ctx)
            refreshConnection()
            busy = false
        }
    }

    fun applySetupCode(text: String) {
        scanning = false
        val o = try { org.json.JSONObject(text) } catch (e: Exception) { null }
        val a = o?.optString("address").orEmpty().trim()
        val k = o?.optString("key").orEmpty().trim()
        val n = o?.optString("name").orEmpty().trim()
        if (o == null || o.optString("app") != "arobapos-validator" || k.isEmpty()) {
            result = "That is not an ArobaPOS phone setup code. Use the QR in POS Admin > Phone Setup."
            return
        }
        if (n.isEmpty()) {
            result = "This QR has no employee name. Make a new one in POS Admin > Phone Setup."
            return
        }
        val oldName = StaffPrefs.name(ctx)
        busy = true
        result = ""
        scope.launch {
            if (oldName.isNotEmpty() && !oldName.equals(n, ignoreCase = true) && catalog.dirtyCount() > 0) {
                SyncManager.syncNow(ctx, catalog, force = true)
                val left = catalog.dirtyCount()
                if (left > 0) {
                    result = "This phone still has $left change${if (left == 1) "" else "s"} for $oldName that could not be sent. Connect to the POS and sync first, then scan again."
                    busy = false
                    return@launch
                }
            }
            StaffPrefs.setName(ctx, n)
            address = a
            key = k
            store()
            result = if (a.isEmpty()) NO_POS else withContext(Dispatchers.IO) {
                try { SyncClient(ctx).test() }
                catch (e: SyncException) { e.message ?: "Failed" }
                catch (e: Exception) { "Could not connect." }
            }
            if (result == NO_POS) result = SyncManager.findPos(ctx)
            if (SyncPrefs.verified(ctx)) SyncPrefs.setEnabled(ctx, true)
            refreshConnection()
            busy = false
        }
    }

    fun export(share: Boolean) {
        if (exporting) return
        scope.launch {
            exporting = true
            try {
                val files = withContext(Dispatchers.IO) { Exporter.build(ctx, catalog) }
                if (share) {
                    Exporter.share(ctx, files)
                } else {
                    val where = withContext(Dispatchers.IO) { Exporter.saveToDownloads(ctx, files) }
                    Toast.makeText(ctx, "Saved ${files.first().nameWithoutExtension} (.db + .csv) to $where", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Toast.makeText(ctx, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
            exporting = false
        }
    }

    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scanning = true else result = "Allow the camera to scan the setup code."
    }

    fun startScan() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            scanning = true
        } else {
            camLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (scanning) {
        BackHandler { scanning = false }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            CameraScanner(
                modifier = Modifier.fillMaxSize(),
                paused = false,
                torch = false,
                qrOnly = true,
                onBarcode = { applySetupCode(it) },
            )
            QrViewfinderOverlay(Modifier.fillMaxSize())
            Surface(
                color = Color(0xCC19232C),
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            ) {
                Row(
                    modifier = Modifier.statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { scanning = false }) {
                        Icon(AppIcons.Back, contentDescription = "Cancel", tint = AppColors.Ivory)
                    }
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Scan Setup QR", color = AppColors.Ivory, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Open POS Admin > Phone Setup", color = Color(0xFFD6C3AC), fontSize = 12.sp)
                    }
                }
            }
            Surface(
                color = Color(0xCC19232C),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 32.dp),
            ) {
                Text(
                    text = "Point camera at the QR code on POS",
                    color = AppColors.Ivory,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        return
    }

    // Save edited POS address/key on system Back as well as dock navigation
    BackHandler { store(); onBack() }

    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        Column(Modifier.fillMaxSize()) {
            CoastalTopBar(
                title = "Sync & Settings",
                subtitle = staffName.ifEmpty { "Not set up" },
                icon = AppIcons.Settings,
                catalog = catalog,
                refresh = Triple(SyncState.done, enabled, verified),
                onSyncSettings = {},
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .padding(bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Signature Workspace 5 Hero Card for Device & Connection status
                CoastalHeroCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("This Phone", color = Color(0xFFE5D7C6), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = staffName.ifEmpty { "Not set up yet" },
                                color = AppColors.Ivory,
                                fontSize = 24.sp,
                                letterSpacing = (-0.5).sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Surface(
                            color = Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .background(if (verified) Color(0xFF6EE7B7) else Color(0xFFFCD34D), CircleShape)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (verified) "Connected" else "Setup Needed",
                                    color = AppColors.Ivory,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }

                    if (verified) {
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("Waiting to sync", color = Color(0xFFE5D7C6), fontSize = 11.sp)
                                Text(
                                    text = if (waiting > 0) "$waiting change${if (waiting == 1) "" else "s"}" else "All synced",
                                    color = AppColors.Ivory,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                            if (last.isNotBlank()) {
                                Column(Modifier.weight(1.3f), horizontalAlignment = Alignment.End) {
                                    Text("Last sync", color = Color(0xFFE5D7C6), fontSize = 11.sp)
                                    Text(
                                        text = last.removePrefix("Last sync "),
                                        color = Color(0xFFF2E9DE),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                // Appearance & Sync Toggle Card (Workspace 5 divided settings card)
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, AppColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (dark) AppIcons.Moon else AppIcons.Sun,
                                contentDescription = null,
                                tint = if (dark) AppColors.Sand else AppColors.OceanPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Dark Mode", color = AppColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    text = if (dark) "Ocean Night palette" else "Ivory Breeze light palette",
                                    color = AppColors.TextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                            Switch(checked = dark, onCheckedChange = { ThemePrefs.setDark(ctx, it) }, colors = coastalSwitchColors())
                        }

                        if (verified) {
                            HorizontalDivider(color = AppColors.Divider)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(AppIcons.Settings, contentDescription = null, tint = AppColors.OceanPrimary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Auto-sync with POS", color = AppColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(
                                        "Syncs every ${SyncPrefs.SYNC_MINUTES} min while open or when Wi-Fi returns",
                                        color = AppColors.TextSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                                Switch(checked = enabled, onCheckedChange = { enabled = it; store() }, colors = coastalSwitchColors())
                            }
                        }
                    }
                }

                if (!verified) {
                    Surface(
                        color = AppColors.AmberContainer,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, AppColors.AmberBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Not connected to the POS yet", color = AppColors.Amber, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "Scan the setup QR code from POS Admin > Phone Setup below. Once connected, your counts sync automatically.",
                                color = AppColors.TextSecondary,
                                fontSize = 13.sp,
                            )
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { findPos() },
                            enabled = !busy && !SyncState.running,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, AppColors.Border),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = AppColors.Surface,
                                contentColor = AppColors.TextPrimary,
                            ),
                            modifier = Modifier.weight(1f).height(50.dp),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = AppColors.OceanPrimary)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(if (busy) "Looking…" else "Find POS", fontWeight = FontWeight.SemiBold)
                        }
                        CoastalGradientButton(
                            text = if (SyncState.running) "Syncing…" else "Sync Now",
                            onClick = {
                                store()
                                enabled = true
                                SyncPrefs.save(ctx, true, address, key)
                                scope.launch {
                                    result = SyncManager.syncNow(ctx, catalog)
                                    refreshConnection()
                                }
                            },
                            enabled = !SyncState.running && !busy,
                            heightDp = 50,
                            modifier = Modifier.weight(1.2f),
                        )
                    }
                }

                if (result.isNotBlank()) {
                    val ok = result.startsWith("Connected") || result.startsWith("Synced:") ||
                        (result.startsWith("POS found") && result.contains("connected"))
                    Surface(
                        color = if (ok) AppColors.EmeraldContainer else AppColors.AmberContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, if (ok) AppColors.EmeraldBorder else AppColors.AmberBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = result,
                            color = if (ok) AppColors.EmeraldBright else AppColors.Amber,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                // Office Setup & Backup Collapsible Card
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, AppColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { office = !office },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Office Setup & Backup", color = AppColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("QR setup, manual POS address, and file backup", color = AppColors.TextSecondary, fontSize = 12.sp)
                            }
                            ExpandChevron(expanded = office)
                        }

                        AnimatedVisibility(
                            visible = office,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(color = AppColors.Divider)

                            CoastalGradientButton(
                                text = if (busy) "Connecting…" else "Scan Setup QR",
                                icon = AppIcons.Barcode,
                                enabled = !busy,
                                heightDp = 50,
                                onClick = { startScan() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "In POS Admin > Phone Setup, select an employee to display their QR code. Scanning sets up both sync and employee name.",
                                color = AppColors.TextMuted,
                                fontSize = 12.sp,
                            )

                            OutlinedTextField(
                                value = address,
                                onValueChange = { address = it },
                                singleLine = true,
                                label = { Text("POS address") },
                                placeholder = { Text("Filled in by Find POS", color = AppColors.TextMuted) },
                                shape = RoundedCornerShape(14.dp),
                                colors = syncInputColors(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = key,
                                onValueChange = { key = it },
                                singleLine = true,
                                label = { Text("Phone key") },
                                visualTransformation = PasswordVisualTransformation(),
                                shape = RoundedCornerShape(14.dp),
                                colors = syncInputColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                if (!verified) {
                                    OutlinedButton(
                                        onClick = { findPos() },
                                        enabled = !busy && key.isNotBlank(),
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, AppColors.Border),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.TextPrimary),
                                        modifier = Modifier.weight(1f).height(46.dp),
                                    ) { Text(if (busy) "Looking…" else "Find POS") }
                                }
                                CoastalGradientButton(
                                    text = "Test Connection",
                                    enabled = !busy && key.isNotBlank() && address.isNotBlank(),
                                    heightDp = 46,
                                    onClick = {
                                        store()
                                        busy = true
                                        result = ""
                                        scope.launch {
                                            result = withContext(Dispatchers.IO) {
                                                try { SyncClient(ctx).test() }
                                                catch (e: SyncException) { e.message ?: "Failed" }
                                                catch (e: Exception) { "Could not connect." }
                                            }
                                            if (SyncPrefs.verified(ctx)) SyncPrefs.setEnabled(ctx, true)
                                            refreshConnection()
                                            busy = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            HorizontalDivider(color = AppColors.Divider)

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Backup File", color = AppColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    "Save all counts as .db + .csv if Wi-Fi is down or before reinstalling.",
                                    color = AppColors.TextMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { export(false) },
                                    enabled = !exporting,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, AppColors.Border),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.TextPrimary),
                                    modifier = Modifier.weight(1f).height(46.dp),
                                ) {
                                    if (exporting) {
                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = AppColors.OceanPrimary)
                                    } else {
                                        Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (exporting) "Working…" else "Downloads", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { export(true) },
                                    enabled = !exporting,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, AppColors.Border),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.TextPrimary),
                                    modifier = Modifier.weight(1f).height(46.dp),
                                ) {
                                    Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share File", maxLines = 1)
                                }
                            }

                            if (verified) {
                                TextButton(
                                    onClick = {
                                        store()
                                        SyncManager.resetCursor(ctx)
                                        result = "Next sync will fetch everything from the POS again."
                                    },
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                ) {
                                    Text("Reset and fetch everything again", color = AppColors.OceanText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }
                        }
                    }
                }
            }
        }

        CoastalFloatingDock(
            active = DockTab.SYNC,
            onScan = { store(); onScan() },
            onAddNew = { store(); onAddNew() },
            onProducts = { store(); onProducts() },
            onSync = {},
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun QrViewfinderOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val boxSide = (size.width * 0.68f).coerceAtMost(260.dp.toPx())
        val left = (size.width - boxSide) / 2f
        val top = (size.height - boxSide) / 2f
        val right = left + boxSide
        val bottom = top + boxSide
        val radius = 20.dp.toPx()

        val cutout = Path().apply {
            addRoundRect(RoundRect(Rect(left, top, right, bottom), CornerRadius(radius, radius)))
        }
        clipPath(cutout, clipOp = ClipOp.Difference) {
            drawRect(Color(0x9919232C))
        }

        val cornerLen = 30.dp.toPx()
        val stroke = 3.5.dp.toPx()
        val c = Color(0xFFE5D7C6) // Warm Sand viewfinder corners

        drawLine(c, Offset(left, top + cornerLen), Offset(left, top + radius * 0.4f), stroke, StrokeCap.Round)
        drawLine(c, Offset(left + radius * 0.4f, top), Offset(left + cornerLen, top), stroke, StrokeCap.Round)
        drawLine(c, Offset(right - cornerLen, top), Offset(right - radius * 0.4f, top), stroke, StrokeCap.Round)
        drawLine(c, Offset(right, top + radius * 0.4f), Offset(right, top + cornerLen), stroke, StrokeCap.Round)
        drawLine(c, Offset(left, bottom - cornerLen), Offset(left, bottom - radius * 0.4f), stroke, StrokeCap.Round)
        drawLine(c, Offset(left + radius * 0.4f, bottom), Offset(left + cornerLen, bottom), stroke, StrokeCap.Round)
        drawLine(c, Offset(right - cornerLen, bottom), Offset(right - radius * 0.4f, bottom), stroke, StrokeCap.Round)
        drawLine(c, Offset(right, bottom - radius * 0.4f), Offset(right, bottom - cornerLen), stroke, StrokeCap.Round)
    }
}
