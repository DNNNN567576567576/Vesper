package app.vesper.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Shared bits: the Bible's header, the pixel lantern's art (drawn in the tasks card) and the pop-in fade.

// ---------------------------------------------------------------------------------------------
// Art
// ---------------------------------------------------------------------------------------------

/**
 * A sky lantern, drawn in code: a paper body lit from inside (W the glowing paper, L its lighter rim, M the purple frame, D the
 * dark ribs) with a small white flame (F) under its open mouth. Purple shades and white only.
 */
internal val LANTERN_ROWS = listOf(
    "...MMMMM...",
    "..MLLLLLM..",
    ".MLWWRWWLM.",
    "MLWWWRWWWLM",
    "MLWRWRWRWLM",
    "MLWRWRWRWLM",
    "MLWRWRWRWLM",
    "MLWRWRWRWLM",
    ".MLRWRWRLM.",
    ".MLWWRWWLM.",
    "..MLWRWLM..",
    "..MDDDDDM..",
    "....DFD....",
    ".....F.....",
)
internal const val LANTERN_W = 11
internal const val LANTERN_H = 14
internal fun lanternRgb(ch: Char): Int = when (ch) {
    'W' -> 0xF3EEFF; 'R' -> 0xD6C8FF; 'L' -> 0xB69AFF; 'M' -> 0x7F66E6; 'D' -> 0x4A3478; 'F' -> 0xFFFFFF; else -> -1
}

/** 8 whole screen pixels per font pixel at this [density] (rounded, at least 1): the pixel font's native grid, never smeared. */
internal fun crispPx(density: Float): Float = 8f * Math.round(density).coerceAtLeast(1)

/** The strip on top of a world: the way back to the map, its name, how many things are in it. */
@Composable
internal fun WorldHeader(
    title: String, count: String, onBack: () -> Unit, below: @Composable () -> Unit = {},
    extra: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().background(Px.Bg.copy(alpha = 0.86f))) {
        Row(Modifier.fillMaxWidth().height(HEADER_H - 2.dp).padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "< BRAIN", Modifier.semantics { contentDescription = "Back to the map" }.clickable(onClick = onBack).padding(end = 14.dp, top = 8.dp, bottom = 8.dp),
                style = TextStyle(fontFamily = PixelFont, fontSize = 9.sp, color = Px.Lavender),
            )
            Text(title, style = TextStyle(fontFamily = TitleFont, fontSize = 30.sp, color = Px.Lavender, shadow = Shadow(Px.Lavender.copy(alpha = 0.6f), blurRadius = 10f)))
            // Press Start 2P is an 8px grid: at a fractional pixel size an 8 smears into an &, so the count is sized in whole pixels
            if (count.isNotEmpty()) Text(count, Modifier.padding(start = 10.dp, top = 6.dp), style = TextStyle(fontFamily = PixelFont, fontSize = with(LocalDensity.current) { crispPx(density).toSp() }, color = Px.TextDim))
            extra()
        }
        below()
        Box(Modifier.fillMaxWidth().height(2.dp).background(Px.Border))
    }
}

/** How opaque a thing is while it pops in at [k] (0.6..1): clear from 0 to full. */
internal fun appearAlpha(k: Float) = ((k - 0.6f) * 2.5f).coerceIn(0f, 1f)
