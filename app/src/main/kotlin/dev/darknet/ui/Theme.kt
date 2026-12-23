package dev.darknet.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

enum class Accent(val primary: Color, val light: Color, val secondary: Color) {
    VIOLET(Color(0xFF9B8CFF), Color(0xFFD2C8FF), Color(0xFF44D7F0)),
    CYAN(Color(0xFF42B8F7), Color(0xFF94D8FF), Color(0xFF9B8CFF)),
    GREEN(Color(0xFF31AD94), Color(0xFF86E2CD), Color(0xFF44D7F0)),
    PINK(Color(0xFFF26FAA), Color(0xFFFFB2D4), Color(0xFF9B8CFF)),
    ORANGE(Color(0xFFFF984A), Color(0xFFFFCD9C), Color(0xFFF26FAA));

    companion object {
        fun fromName(name: String): Accent =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: VIOLET
    }
}

data class Palette(
    val isDark: Boolean,
    val accent: Accent,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val glow: Color
) {
    val accentPrimary: Color get() = accent.primary
    val accentText: Color get() = if (isDark) accent.light else accent.primary
    val accentSecondary: Color get() = accent.secondary
    val ok: Color get() = Color(0xFF34D399)
    val warn: Color get() = Color(0xFFFBBF24)
    val error: Color get() = Color(0xFFF87171)

    companion object {
        fun build(accent: Accent, dark: Boolean): Palette = if (dark) {
            Palette(
                isDark = true,
                accent = accent,
                background = Color(0xFF070E18),
                surface = Color(0xFF101E2E),
                surfaceHigh = Color(0xFF182C40),
                border = Color(0xFF274054),
                text = Color(0xFFF3F8FF),
                muted = Color(0xFFB2C7DC),
                glow = Color(0xFF102B44)
            )
        } else {
            Palette(
                isDark = false,
                accent = accent,
                background = Color(0xFFEDF4FA),
                surface = Color(0xFFFFFFFF),
                surfaceHigh = Color(0xFFEAF1FB),
                border = Color(0xFFD0DFEC),
                text = Color(0xFF0B2038),
                muted = Color(0xFF42596D),
                glow = Color(0xFFD9EAFF)
            )
        }
    }
}

val LocalPalette = staticCompositionLocalOf { Palette.build(Accent.VIOLET, true) }

object DnType {
    @Composable
    fun title(): TextStyle {
        val p = LocalPalette.current
        return TextStyle(color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    }

    @Composable
    fun heading(): TextStyle {
        val p = LocalPalette.current
        return TextStyle(color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }

    @Composable
    fun section(): TextStyle {
        val p = LocalPalette.current
        return TextStyle(color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }

    @Composable
    fun body(): TextStyle {
        val p = LocalPalette.current
        return TextStyle(color = p.text, fontSize = 14.sp)
    }

    @Composable
    fun muted(): TextStyle {
        val p = LocalPalette.current
        return TextStyle(color = p.muted, fontSize = 13.sp)
    }

    @Composable
    fun label(): TextStyle {
        val p = LocalPalette.current
        return TextStyle(color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
    }
}

/**
 * Native Jetpack Compose touch feedback indication replacing the fragile post-R8 reflection
 * Window.Callback overlay. Draws a smooth accent press tint and border glow with zero reflection.
 */
data class DarkNetIndication(
    private val primary: Color,
    private val secondary: Color
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        DarkNetIndicationNode(interactionSource, primary, secondary)
}

private class DarkNetIndicationNode(
    private val interactionSource: InteractionSource,
    private val primary: Color,
    private val secondary: Color
) : Modifier.Node(), DrawModifierNode {
    private val pressAlpha = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collectLatest { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        pressAlpha.animateTo(1f, tween(110))
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        pressAlpha.animateTo(0f, tween(260))
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = pressAlpha.value
        if (a > 0.005f) {
            val radius = (minOf(size.width, size.height) * 0.5f).coerceAtMost(22.dp.toPx())
            val corner = CornerRadius(radius, radius)
            drawRoundRect(
                color = primary.copy(alpha = 0.14f * a),
                cornerRadius = corner
            )
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(primary.copy(alpha = 0.72f * a), secondary.copy(alpha = 0.72f * a)),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                ),
                cornerRadius = corner,
                style = Stroke(width = 1.6.dp.toPx())
            )
        }
    }
}

@Composable
fun DarkNetTheme(
    themeMode: String,
    accentName: String,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val accent = Accent.fromName(accentName)
    val palette = Palette.build(accent, isDark)
    val scheme = if (isDark) {
        darkColorScheme(
            primary = accent.primary,
            secondary = accent.secondary,
            background = palette.background,
            surface = palette.surface,
            surfaceVariant = palette.surfaceHigh,
            onPrimary = Color.Black,
            onBackground = palette.text,
            onSurface = palette.text,
            outline = palette.border
        )
    } else {
        lightColorScheme(
            primary = accent.primary,
            secondary = accent.secondary,
            background = palette.background,
            surface = palette.surface,
            surfaceVariant = palette.surfaceHigh,
            onPrimary = Color.White,
            onBackground = palette.text,
            onSurface = palette.text,
            outline = palette.border
        )
    }

    val indication = DarkNetIndication(accent.primary, accent.secondary)
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalIndication provides indication
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    highlight: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(22.dp)
    val borderColor = highlight?.copy(alpha = 0.45f) ?: p.border
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surface)
            .border(BorderStroke(1.dp, borderColor), shape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text = text, style = DnType.section(), modifier = modifier)
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = text,
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalPalette.current
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for ((value, label) in options) {
            val isSel = value == selected
            val shape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(if (isSel) p.accentPrimary.copy(alpha = 0.22f) else p.surfaceHigh)
                    .border(
                        width = 1.dp,
                        color = if (isSel) p.accentPrimary else p.border,
                        shape = shape
                    )
                    .clickable { onSelect(value) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = label,
                    color = if (isSel) p.accentText else p.muted,
                    fontSize = 13.sp,
                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = DnType.body(),
                fontWeight = FontWeight.Medium,
                color = if (enabled) p.text else p.muted
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(text = subtitle, style = DnType.muted())
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = p.accentPrimary,
                uncheckedTrackColor = p.surfaceHigh,
                uncheckedBorderColor = p.border
            )
        )
    }
}
