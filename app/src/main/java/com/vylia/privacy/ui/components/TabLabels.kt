package com.vylia.privacy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Marge intérieure d'un onglet Material 3, de chaque côté du libellé. */
val TabLabelPadding = 16.dp

/**
 * Une seule taille de texte pour tous les onglets d'une barre : la plus grande à laquelle chaque libellé tient sur une
 * ligne dans [labelWidth]. Réduits un par un, les libellés longs passeraient en plus petit que les courts.
 */
@Composable
fun commonTabFontSize(labels: List<String>, labelWidth: Dp, style: TextStyle, min: TextUnit = 10.sp): TextUnit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, labelWidth, style, density) {
        val maxPx = with(density) { labelWidth.roundToPx() }
        var size = style.fontSize.value
        fun fits(value: Float) = labels.all {
            measurer.measure(it, style.copy(fontSize = value.sp), maxLines = 1, softWrap = false).size.width <= maxPx
        }
        while (size > min.value && !fits(size)) size -= 0.5f
        size.coerceAtLeast(min.value).sp
    }
}
