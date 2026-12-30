package com.arobapos.stockvalidator

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class DockTab { SCAN, ADD, PRODUCTS, SYNC }

/** Tactile press-scale feedback where clickable sits outside scale so the hit-box never shrinks on tap. */
fun Modifier.bouncilyClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "pressScale",
    )
    this
        .clickable(
            interactionSource = interactionSource,
            indication = ripple(),
            enabled = enabled,
            onClick = onClick,
        )
        .scale(scale)
}

/** Smoothly rotating vector chevron for collapsible cards (replaces ASCII ▲/▼). */
@Composable
fun ExpandChevron(expanded: Boolean, tint: Color = AppColors.TextSecondary) {
    val angle by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(220),
        label = "chevronAngle",
    )
    Icon(
        imageVector = AppIcons.ChevronDown,
        contentDescription = if (expanded) "Collapse" else "Expand",
        tint = tint,
        modifier = Modifier.size(18.dp).rotate(angle),
    )
}

/**
 * Sticky Coast & Calm top header:
 * Ocean gradient icon tile + crisp modern title & subtitle on the left,
 * SyncChip + 38dp rounded-xl Dark/Light toggle on the right.
 */
@Composable
fun CoastalTopBar(
    title: String,
    subtitle: String,
    icon: ImageVector,
    catalog: CatalogDb,
    refresh: Any,
    onSyncSettings: () -> Unit,
) {
    val ctx = LocalContext.current
    val dark = ThemePrefs.darkMode
    Surface(color = AppColors.Background) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .shadow(4.dp, RoundedCornerShape(12.dp), ambientColor = Color(0x22000000))
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.HeroBrush),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = AppColors.Ivory, modifier = Modifier.size(19.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        letterSpacing = (-0.3).sp,
                        color = AppColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SyncChip(catalog, refresh, onSyncSettings)
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AppColors.Border.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .bouncilyClickable { ThemePrefs.setDark(ctx, !dark) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (dark) AppIcons.Sun else AppIcons.Moon,
                            contentDescription = "Toggle theme",
                            tint = if (dark) AppColors.Sand else AppColors.OceanDeep,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.65f))
        }
    }
}

/** Sub-screen Coastal header with 38dp rounded-xl Back button and crisp title. */
@Composable
fun CoastalSubTopBar(
    title: String,
    onBack: () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Surface(color = AppColors.Background) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = AppColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AppColors.Border.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .bouncilyClickable(onClick = onBack),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(AppIcons.Back, contentDescription = "Back", tint = AppColors.TextPrimary, modifier = Modifier.size(19.dp))
                    }
                }
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = (-0.3).sp,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                trailing()
            }
            HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.65f))
        }
    }
}

/**
 * Floating Pill Bottom Navigation Dock inspired by Workspace 5:
 * Rounded-[26dp] translucent pill with Ocean gradient active indicator and tactile press feedback.
 */
@Composable
fun CoastalFloatingDock(
    active: DockTab,
    onScan: () -> Unit,
    onAddNew: () -> Unit,
    onProducts: () -> Unit,
    onSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = AppColors.DockBackground,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, AppColors.Border.copy(alpha = 0.8f)),
            shadowElevation = 14.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DockItem("Scan", AppIcons.Barcode, active == DockTab.SCAN, onScan, Modifier.weight(1f))
                DockItem("Add New", AppIcons.Plus, active == DockTab.ADD, onAddNew, Modifier.weight(1f))
                DockItem("Products", AppIcons.ListIcon, active == DockTab.PRODUCTS, onProducts, Modifier.weight(1f))
                DockItem("Sync", AppIcons.Settings, active == DockTab.SYNC, onSync, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DockItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(999.dp))
                .then(if (selected) Modifier.background(AppColors.HeroBrush) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) AppColors.Ivory else AppColors.TextSecondary,
                modifier = Modifier.size(19.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = if (selected) AppColors.TextPrimary else AppColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** Signature Workspace 5 Ocean-gradient rounded-3xl hero card with soft Sand & Ocean ambient orbs. */
@Composable
fun CoastalHeroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x3319232C), spotColor = Color(0x5519232C))
            .clip(RoundedCornerShape(24.dp))
            .background(AppColors.HeroBrush),
    ) {
        // Warm Sand highlight orb (top-right)
        Box(
            modifier = Modifier
                .size(160.dp)
                .align(Alignment.TopEnd)
                .offset(x = 46.dp, y = (-46).dp)
                .background(
                    Brush.radialGradient(listOf(Color(0x40C8B39B), Color.Transparent)),
                    CircleShape,
                ),
        )
        // Soft Ocean light orb (bottom-left)
        Box(
            modifier = Modifier
                .size(130.dp)
                .align(Alignment.BottomStart)
                .offset(x = (-36).dp, y = 42.dp)
                .background(
                    Brush.radialGradient(listOf(Color(0x28A4BACD), Color.Transparent)),
                    CircleShape,
                ),
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            content = content,
        )
    }
}

/** High-contrast Coast & Calm switch colors so both ON and OFF states have a clearly visible thumb circle. */
@Composable
fun coastalSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = AppColors.Ivory,
    checkedTrackColor = AppColors.OceanPrimary,
    checkedBorderColor = AppColors.OceanPrimary,
    uncheckedThumbColor = if (AppColors.isDark) Color(0xFFD6C3AC) else Color(0xFF4B6275),
    uncheckedTrackColor = if (AppColors.isDark) Color(0xFF253341) else Color(0xFFE5D7C6),
    uncheckedBorderColor = if (AppColors.isDark) Color(0xFF5D768B) else Color(0xFFB59B7E),
)

/** Tactile gradient primary button with spring press feedback. */
@Composable
fun CoastalGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    brush: Brush = AppColors.HeroBrush,
    contentColor: Color = AppColors.Ivory,
    heightDp: Int = 54,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(heightDp.dp)
            .then(if (enabled) Modifier.shadow(6.dp, shape, ambientColor = Color(0x22000000)) else Modifier)
            .clip(shape)
            .then(
                if (enabled) Modifier.bouncilyClickable(onClick = onClick).background(brush)
                else Modifier.background(AppColors.SurfaceHighlight)
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) contentColor else AppColors.TextMuted,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = if (enabled) contentColor else AppColors.TextMuted,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.1).sp,
                maxLines = 1,
            )
        }
    }
}
