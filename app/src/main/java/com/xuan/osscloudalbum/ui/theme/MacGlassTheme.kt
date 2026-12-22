package com.xuan.osscloudalbum.ui.theme

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class AdaptiveLayoutInfo(
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val isLandscape: Boolean,
    val isNarrowPhone: Boolean,
    val isCompactWidth: Boolean,
    val isExpandedWidth: Boolean,
    val gridMinCellSize: Dp,
    val maxContentWidth: Dp,
    val maxHeaderContentWidth: Dp,
    val maxDockWidth: Dp,
    val bucketPillMaxWidth: Dp,
)

@Composable
fun rememberAdaptiveLayoutInfo(): AdaptiveLayoutInfo {
    val cfg = LocalConfiguration.current
    val widthDp = cfg.screenWidthDp.coerceAtLeast(280)
    val heightDp = cfg.screenHeightDp.coerceAtLeast(280)
    val isLandscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE
    return remember(widthDp, heightDp, isLandscape) {
        val gridMin = when {
            widthDp < 375 -> 76.dp   // Small 320-360dp phones: keep crisp 4 columns
            widthDp < 600 -> 82.dp   // Standard 380-430dp phones (e.g. vivo X200s): 4 columns
            widthDp < 900 -> 102.dp  // Unfolded foldables & landscape phones: 6-7 columns
            else -> 120.dp           // Tablets: comfortable gallery tiles
        }
        val pillMax = when {
            widthDp < 375 -> 114.dp
            widthDp < 600 -> 146.dp
            else -> 220.dp
        }
        AdaptiveLayoutInfo(
            screenWidthDp = widthDp,
            screenHeightDp = heightDp,
            isLandscape = isLandscape,
            isNarrowPhone = widthDp < 375,
            isCompactWidth = widthDp < 440,
            isExpandedWidth = widthDp >= 600,
            gridMinCellSize = gridMin,
            maxContentWidth = 640.dp,
            maxHeaderContentWidth = 820.dp,
            maxDockWidth = 390.dp,
            bucketPillMaxWidth = pillMax,
        )
    }
}

/**
 * Applies horizontal-only display cutout insets so landscape camera punch-holes never overlap UI
 * without double-counting vertical statusBar insets in portrait mode.
 */
@Composable
fun Modifier.horizontalSafeCutoutPadding(): Modifier =
    this.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))

// Classic macOS Sonoma / Sequoia System Palette
val MacBlueLight = Color(0xFF007AFF)
val MacBlueDark = Color(0xFF0A84FF)
val MacGreen = Color(0xFF34C759)
val MacRed = Color(0xFFFF3B30)
val MacOrange = Color(0xFFFF9500)
val MacIndigo = Color(0xFF5856D6)

@Immutable
data class MacGlassColors(
    val isDark: Boolean,
    val accent: Color,
    val success: Color,
    val danger: Color,
    val warning: Color,
    val cardFillTop: Color,
    val cardFillBottom: Color,
    val barFillTop: Color,
    val barFillBottom: Color,
    val borderHighlight: Color,
    val borderSubtle: Color,
    val pillFill: Color,
    val pillActiveFill: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val divider: Color,
    val shadowAmbient: Color,
)

val LocalMacGlass = staticCompositionLocalOf {
    MacGlassColors(
        isDark = false,
        accent = MacBlueLight,
        success = MacGreen,
        danger = MacRed,
        warning = MacOrange,
        cardFillTop = Color.White.copy(alpha = 0.76f),
        cardFillBottom = Color.White.copy(alpha = 0.56f),
        barFillTop = Color.White.copy(alpha = 0.86f),
        barFillBottom = Color.White.copy(alpha = 0.74f),
        borderHighlight = Color.White.copy(alpha = 0.92f),
        borderSubtle = Color.White.copy(alpha = 0.35f),
        pillFill = Color.White.copy(alpha = 0.62f),
        pillActiveFill = MacBlueLight,
        textPrimary = Color(0xFF121826),
        textSecondary = Color(0xFF526075),
        textTertiary = Color(0xFF8896AB),
        divider = Color(0x180F172A),
        shadowAmbient = Color(0x160B1A33),
    )
}

private val LightColorScheme = lightColorScheme(
    primary = MacBlueLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF002D66),
    secondary = MacIndigo,
    secondaryContainer = Color(0xFFE5EAFF),
    onSecondaryContainer = Color(0xFF1C274C),
    background = Color(0xFFF0F4FA),
    surface = Color(0xFFF7FAFF),
    surfaceVariant = Color(0xFFE4ECF7),
    onSurface = Color(0xFF121826),
    onSurfaceVariant = Color(0xFF526075),
    error = MacRed,
    outline = Color(0xFF98A6BA),
)

private val DarkColorScheme = darkColorScheme(
    primary = MacBlueDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF0F3460),
    onPrimaryContainer = Color(0xFFD6E7FF),
    secondary = Color(0xFF7D7AFF),
    secondaryContainer = Color(0xFF232D45),
    onSecondaryContainer = Color(0xFFDCE5FF),
    background = Color(0xFF0A0F1A),
    surface = Color(0xFF121A29),
    surfaceVariant = Color(0xFF1C2638),
    onSurface = Color(0xFFF2F6FC),
    onSurfaceVariant = Color(0xFF9AA8BE),
    error = Color(0xFFFF453A),
    outline = Color(0xFF49566B),
)

@Composable
fun MacGlassTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val glass = if (darkTheme) {
        MacGlassColors(
            isDark = true,
            accent = MacBlueDark,
            success = Color(0xFF30D158),
            danger = Color(0xFFFF453A),
            warning = Color(0xFFFF9F0A),
            cardFillTop = Color(0xFF1E293B).copy(alpha = 0.72f),
            cardFillBottom = Color(0xFF151D2C).copy(alpha = 0.58f),
            barFillTop = Color(0xFF1B2436).copy(alpha = 0.86f),
            barFillBottom = Color(0xFF121927).copy(alpha = 0.78f),
            borderHighlight = Color.White.copy(alpha = 0.24f),
            borderSubtle = Color.White.copy(alpha = 0.07f),
            pillFill = Color.White.copy(alpha = 0.10f),
            pillActiveFill = MacBlueDark,
            textPrimary = Color(0xFFF3F6FC),
            textSecondary = Color(0xFF9BA8BE),
            textTertiary = Color(0xFF6B7890),
            divider = Color.White.copy(alpha = 0.08f),
            shadowAmbient = Color.Black.copy(alpha = 0.45f),
        )
    } else {
        MacGlassColors(
            isDark = false,
            accent = MacBlueLight,
            success = MacGreen,
            danger = MacRed,
            warning = MacOrange,
            cardFillTop = Color.White.copy(alpha = 0.78f),
            cardFillBottom = Color.White.copy(alpha = 0.58f),
            barFillTop = Color.White.copy(alpha = 0.88f),
            barFillBottom = Color.White.copy(alpha = 0.76f),
            borderHighlight = Color.White.copy(alpha = 0.95f),
            borderSubtle = Color(0xFFBFD4F2).copy(alpha = 0.42f),
            pillFill = Color.White.copy(alpha = 0.66f),
            pillActiveFill = MacBlueLight,
            textPrimary = Color(0xFF111827),
            textSecondary = Color(0xFF556378),
            textTertiary = Color(0xFF8A97AB),
            divider = Color(0x140F172A),
            shadowAmbient = Color(0x18102A56),
        )
    }

    CompositionLocalProvider(LocalMacGlass provides glass) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            content = content,
        )
    }
}

/**
 * Luminous macOS Sonoma / Sequoia ambient aurora backdrop behind all frosted glass layers.
 */
@Composable
fun MacAmbientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val glass = LocalMacGlass.current
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (glass.isDark) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0A101D),
                            Color(0xFF0E1628),
                            Color(0xFF090D16),
                        )
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF153B73).copy(alpha = 0.46f), Color.Transparent),
                        center = Offset(w * 0.15f, h * 0.12f),
                        radius = w * 0.85f,
                    ),
                    radius = w * 0.85f,
                    center = Offset(w * 0.15f, h * 0.12f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF2B1E5C).copy(alpha = 0.36f), Color.Transparent),
                        center = Offset(w * 0.88f, h * 0.34f),
                        radius = w * 0.78f,
                    ),
                    radius = w * 0.78f,
                    center = Offset(w * 0.88f, h * 0.34f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF0E3D4D).copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(w * 0.45f, h * 0.88f),
                        radius = w * 0.80f,
                    ),
                    radius = w * 0.80f,
                    center = Offset(w * 0.45f, h * 0.88f),
                )
            } else {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFEAF2FF),
                            Color(0xFFF3F6FC),
                            Color(0xFFECF3FA),
                        )
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFB7D6FF).copy(alpha = 0.55f), Color.Transparent),
                        center = Offset(w * 0.12f, h * 0.08f),
                        radius = w * 0.82f,
                    ),
                    radius = w * 0.82f,
                    center = Offset(w * 0.12f, h * 0.08f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFD9CFFF).copy(alpha = 0.44f), Color.Transparent),
                        center = Offset(w * 0.90f, h * 0.26f),
                        radius = w * 0.75f,
                    ),
                    radius = w * 0.75f,
                    center = Offset(w * 0.90f, h * 0.26f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFC2EBFF).copy(alpha = 0.42f), Color.Transparent),
                        center = Offset(w * 0.35f, h * 0.85f),
                        radius = w * 0.85f,
                    ),
                    radius = w * 0.85f,
                    center = Offset(w * 0.35f, h * 0.85f),
                )
            }
        }
        content()
    }
}

/**
 * Classic macOS frosted glass card with specular 1px rim light and diffused elevation.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalMacGlass.current
    val shape: Shape = RoundedCornerShape(cornerRadius)

    Column(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = glass.shadowAmbient,
                spotColor = glass.shadowAmbient,
            )
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(glass.cardFillTop, glass.cardFillBottom)
                )
            )
            .border(
                width = 0.85.dp,
                brush = Brush.linearGradient(
                    colors = listOf(glass.borderHighlight, glass.borderSubtle),
                ),
                shape = shape,
            )
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            )
            .padding(contentPadding),
        content = content,
    )
}

/**
 * Translucent frosted bar surface used for floating top headers and bottom docks.
 */
@Composable
fun GlassBarSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    shadowElevation: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val glass = LocalMacGlass.current
    Box(
        modifier = modifier
            .then(
                if (shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElevation,
                        shape = shape,
                        ambientColor = glass.shadowAmbient,
                        spotColor = glass.shadowAmbient,
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(glass.barFillTop, glass.barFillBottom)
                )
            )
            .border(
                width = 0.85.dp,
                brush = Brush.linearGradient(
                    colors = listOf(glass.borderHighlight, glass.borderSubtle),
                ),
                shape = shape,
            ),
        content = content,
    )
}

@Composable
fun GlassIconCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalMacGlass.current.textPrimary,
) {
    val glass = LocalMacGlass.current
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(glass.pillFill)
            .border(0.75.dp, glass.borderHighlight.copy(alpha = 0.55f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun GlassPillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
) {
    val glass = LocalMacGlass.current
    val bg by animateColorAsState(
        targetValue = if (selected) glass.pillActiveFill else glass.pillFill,
        animationSpec = tween(180),
        label = "chip_bg",
    )
    val fg = if (selected) Color.White else glass.textPrimary
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(
                width = 0.75.dp,
                color = if (selected) Color.White.copy(alpha = 0.3f) else glass.borderHighlight.copy(alpha = 0.6f),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = fg,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun GlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isDestructive: Boolean = false,
    isSecondary: Boolean = false,
    enabled: Boolean = true,
) {
    val glass = LocalMacGlass.current
    val shape = RoundedCornerShape(14.dp)
    val bgColor = when {
        !enabled -> glass.pillFill.copy(alpha = 0.4f)
        isDestructive -> glass.danger
        isSecondary -> glass.pillFill
        else -> glass.accent
    }
    val fgColor = when {
        !enabled -> glass.textTertiary
        isSecondary -> glass.textPrimary
        else -> Color.White
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(
                width = 0.75.dp,
                color = if (isSecondary) glass.borderHighlight else Color.White.copy(alpha = 0.25f),
                shape = shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(17.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = fgColor,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * macOS System Settings style colored squircle icon badge.
 */
@Composable
fun MacSettingIconBadge(
    icon: ImageVector,
    tintColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(tintColor.copy(alpha = 0.92f), tintColor)
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(17.dp),
        )
    }
}

data class MacDockItem(
    val label: String,
    val icon: ImageVector,
)

/**
 * Classic floating macOS Dock pill hovering above the bottom edge.
 */
@Composable
fun MacFloatingDock(
    items: List<MacDockItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalMacGlass.current
    val adaptive = rememberAdaptiveLayoutInfo()
    val dockShape = RoundedCornerShape(28.dp)
    val horizontalOuterPad = if (adaptive.isNarrowPhone) 16.dp else 28.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .horizontalSafeCutoutPadding()
            .padding(horizontal = horizontalOuterPad, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassBarSurface(
            shape = dockShape,
            shadowElevation = 18.dp,
            modifier = Modifier
                .widthIn(max = adaptive.maxDockWidth)
                .fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { idx, item ->
                    val selected = idx == selectedIndex
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) {
                            glass.accent.copy(alpha = if (glass.isDark) 0.24f else 0.15f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(200),
                        label = "dock_pill",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) glass.accent else glass.textSecondary,
                        animationSpec = tween(200),
                        label = "dock_fg",
                    )

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(22.dp))
                            .background(pillBg)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelect(idx) },
                            )
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(if (adaptive.isNarrowPhone) 4.dp else 6.dp))
                        Text(
                            text = item.label,
                            color = contentColor,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GlassSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val glass = LocalMacGlass.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = glass.textSecondary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (trailing != null) {
            Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
    }
}

@Composable
fun GlassDivider() {
    val glass = LocalMacGlass.current
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.7.dp)
            .background(glass.divider),
    )
}
