package com.inkreader.app.ui.theme

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import com.inkreader.app.domain.model.EInkTheme

private val PureWhiteEInkColors = lightColorScheme(
    primary = Color(0xFF000000),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEBEBEB),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF222222),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3F3F3),
    onSecondaryContainer = Color(0xFF000000),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFF2F2F2),
    onSurfaceVariant = Color(0xFF222222),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF4F4F4),
    surfaceContainerHigh = Color(0xFFEEEEEE),
    outline = Color(0xFF000000),
    outlineVariant = Color(0xFF333333)
)

private val WarmPaperEInkColors = lightColorScheme(
    primary = Color(0xFF111111),
    onPrimary = Color(0xFFF8F4EA),
    primaryContainer = Color(0xFFE8E0CF),
    onPrimaryContainer = Color(0xFF111111),
    secondary = Color(0xFF2C261F),
    onSecondary = Color(0xFFF8F4EA),
    secondaryContainer = Color(0xFFEFE9DC),
    onSecondaryContainer = Color(0xFF111111),
    background = Color(0xFFF8F4EA),
    onBackground = Color(0xFF111111),
    surface = Color(0xFFF8F4EA),
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFECE6D8),
    onSurfaceVariant = Color(0xFF2C261F),
    surfaceContainerLowest = Color(0xFFF8F4EA),
    surfaceContainerLow = Color(0xFFF4EFE4),
    surfaceContainer = Color(0xFFECE6D8),
    surfaceContainerHigh = Color(0xFFE2DAC8),
    outline = Color(0xFF2A241D),
    outlineVariant = Color(0xFF4A4136)
)

private val NightEInkColors = darkColorScheme(
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF222222),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFDDDDDD),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF1A1A1A),
    onSecondaryContainer = Color(0xFFFFFFFF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF141414),
    onSurfaceVariant = Color(0xFFCCCCCC),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF141414),
    surfaceContainerHigh = Color(0xFF1E1E1E),
    outline = Color(0xFFE0E0E0),
    outlineVariant = Color(0xFF888888)
)

/**
 * Zero-ripple indication for E-Ink displays: eliminates animated circular gray ripple fades
 * that leave persistent ghosting artifacts on Carta 1200 screens.
 */
private object NoRippleIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() {
            drawContent()
        }
    }

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InkReaderTheme(
    einkTheme: EInkTheme = EInkTheme.PURE_WHITE,
    content: @Composable () -> Unit
) {
    val colors = when (einkTheme) {
        EInkTheme.PURE_WHITE -> PureWhiteEInkColors
        EInkTheme.WARM_PAPER -> WarmPaperEInkColors
        EInkTheme.EINK_NIGHT -> NightEInkColors
    }

    MaterialTheme(
        colorScheme = colors,
        typography = Typography()
    ) {
        CompositionLocalProvider(
            LocalRippleConfiguration provides null,
            LocalIndication provides NoRippleIndication,
            LocalOverscrollConfiguration provides null,
            content = content
        )
    }
}
