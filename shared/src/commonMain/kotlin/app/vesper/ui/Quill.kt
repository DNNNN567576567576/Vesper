package app.vesper.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.sin

// Quill mode (3.7.0): one toggle per brain; on, every thing trembles and wears a pen (rename) and a flame (burn). A burn waits
// [UNDO_MS] under an ember bar before the row really goes, so nothing reaches the database (or sync) until then.

// ---------------------------------------------------------------------------------------------
// Burn with undo (pure, tested in QuillTest)
// ---------------------------------------------------------------------------------------------

/** A thing burned but not yet deleted: [key] hides it everywhere ("idea:uid", "goal:uid", "card:uid", "link:uid"); [commit] deletes it. [at] (root px) is where its ash falls. */
internal class Burn(val key: String, val name: String, val at: Rect = Rect.Zero, val commit: () -> Unit)

/**
 * At most one burn waits at a time. A new burn commits the one before; [undo] drops it unharmed; [commit] deletes it, once. The ember
 * bar ([BurnLayer]) commits it after [UNDO_MS], when its card or world closes, and when the app stops.
 */
internal class BurnHolder {
    var pending by mutableStateOf<Burn?>(null)
        private set

    fun burn(b: Burn) { commit(); pending = b }
    fun undo() { pending = null }
    fun commit() { val b = pending ?: return; pending = null; b.commit() }
    /** Commits [b] only if it is still the one waiting (its timer may lose to an undo or a newer burn). */
    fun commitIf(b: Burn) { if (pending === b) commit() }
    fun hides(key: String) = pending?.key == key
}

internal val Burns = BurnHolder()

internal const val UNDO_MS = 5000L
private const val ASH_MS = 650

/** The items of [list] still shown: all but the one waiting to burn. */
internal fun <T> List<T>.unburned(key: (T) -> String): List<T> {
    val k = Burns.pending?.key ?: return this
    return filterNot { key(it) == k }
}

/** What a tap on an item's body does: nothing in quill mode (its badges rename and burn), else [act]. */
internal fun quillTap(quill: Boolean, act: () -> Unit): () -> Unit = if (quill) NO_TAP else act
private val NO_TAP: () -> Unit = {}

/** A trembling thing's tilt (degrees) [t] seconds in: a slow, small rock, each [seed] on its own beat. */
internal fun quillWobble(t: Float, seed: Int): Float = sin(t * 5.2f + (seed and 0xFFFF) / 65536f * TAU) * 2.2f

/** Rocks gently while [on]; the clock is only read (so only redraws the layer) while on. */
internal fun Modifier.quillTremble(on: Boolean, time: () -> Float, seed: Int): Modifier =
    if (!on) this else graphicsLayer { rotationZ = quillWobble(time(), seed) }

// ---------------------------------------------------------------------------------------------
// Art: the quill, the pen and the flame, drawn in code (purple, black and white only)
// ---------------------------------------------------------------------------------------------

// W white, L lavender, S the dark shaft
private val QUILL = listOf(
    "......LWW",
    ".....LWWW",
    "....LWWWL",
    "...LWWWL.",
    "..LWWWL..",
    "..WWWL...",
    ".SWL.....",
    ".S.......",
    "S........",
)
private val PEN = listOf(
    "....LW",
    "...LWL",
    "..LWL.",
    ".LWL..",
    "WWL...",
    "W.....",
)
private val FLAME = listOf(
    "...L...",
    "..LL...",
    "..LWL..",
    ".LWWL..",
    ".LWWWL.",
    "LWWWWL.",
    "LWWWWL.",
    ".LLLL..",
)

/** [rows] centred on [c], [u] px a pixel; [w], [l], [s] the colours of W, L and S. */
private fun DrawScope.grid(rows: List<String>, c: Offset, u: Float, w: Color, l: Color, s: Color) {
    val x0 = floor(c.x - rows[0].length * u / 2f); val y0 = floor(c.y - rows.size * u / 2f)
    for (y in rows.indices) {
        val row = rows[y]
        for (x in row.indices) {
            val col = when (row[x]) { 'W' -> w; 'L' -> l; 'S' -> s; else -> continue }
            drawRect(col, Offset(x0 + x * u, y0 + y * u), Size(u, u))
        }
    }
}

private val BadgeFill = Color(0xF00D0618)
private val Ember = Color(0xFFB69AFF)

/** A quill badge round [c], [r] px: a dark disc in a lavender ring with a white pen, or a white and lavender [flame]. */
internal fun DrawScope.quillBadge(c: Offset, r: Float, flame: Boolean) {
    drawCircle(BadgeFill, r, c)
    drawCircle(Ember, r, c, style = Stroke(1.5f * density))
    val u = floor(r * 1.25f / 8f).coerceAtLeast(1f)
    grid(if (flame) FLAME else PEN, c, u, Color.White, Ember, Ember)
}


/** The visible badge's radius and its touch reach (dp): 26 dp to see, 36 dp to hit. */
internal const val BADGE_R = 13f
internal const val BADGE_HIT = 18f

/** The quill toggle: a pixel quill in a ring, lit (filled purple, white quill, a soft glow) while [on]. */
@Composable
internal fun QuillButton(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).semantics { contentDescription = if (on) "Quill mode, on" else "Quill mode: rename and burn" }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(32.dp)) {
            val r = size.width / 2f
            if (on) {
                drawCircle(Ember.copy(alpha = 0.28f), r, center)
                drawCircle(Px.Primary, r * 0.82f, center)
                drawCircle(Color.White, r * 0.82f, center, style = Stroke(1.2f * density))
            } else drawCircle(Px.Border, r * 0.82f, center, style = Stroke(1.2f * density))
            val u = floor(r * 1.15f / 9f).coerceAtLeast(1f)
            if (on) grid(QUILL, center, u, Color.White, Ember, Color(0xFF2A1A48))
            else grid(QUILL, center, u, Px.TextDim, Color(0xFF5A3E8A), Color(0xFF5A3E8A))
        }
    }
}

private val PLUS = listOf(
    "...W...",
    "...W...",
    "...W...",
    "WWWWWWW",
    "...W...",
    "...W...",
    "...W...",
)

/** The add button, left of the [QuillButton]: the same ring and size, a pixel plus in it; not a toggle. [onClick] gets the button's middle (px in the root). */
@Composable
internal fun AddButton(onClick: (Offset) -> Unit) {
    var at by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.size(42.dp).semantics { contentDescription = "Add new" }
            .onGloballyPositioned { at = it.boundsInRoot().center }
            .clickable(role = Role.Button) { onClick(at) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(32.dp)) {
            val r = size.width / 2f
            drawCircle(Px.Border, r * 0.82f, center, style = Stroke(1.2f * density))
            grid(PLUS, center, floor(r * 1.15f / 9f).coerceAtLeast(1f), Px.TextDim, Color(0xFF5A3E8A), Color(0xFF5A3E8A))
        }
    }
}

/** One badge to tap: the pen ([flame] false) renames [name], the flame burns it. 34 dp to hit. */
@Composable
internal fun QuillBadge(flame: Boolean, name: String, onClick: () -> Unit) {
    Canvas(
        Modifier.size(34.dp).semantics { contentDescription = (if (flame) "Burn " else "Rename ") + name }
            .clickable(role = Role.Button, onClick = onClick),
    ) { quillBadge(center, BADGE_R * density, flame) }
}

/** A pen and a flame side by side. */
@Composable
internal fun QuillBadges(name: String, onRename: () -> Unit, onBurn: () -> Unit) {
    Row { QuillBadge(false, name, onRename); QuillBadge(true, name, onBurn) }
}

// ---------------------------------------------------------------------------------------------
// The ember bar
// ---------------------------------------------------------------------------------------------

/**
 * Over a card or a world ([modifier] = its whole area, e.g. matchParentSize): the ash of the thing just burned, and the ember bar
 * "burned pills  undo" with a line draining over [UNDO_MS]. It commits the waiting burn when the time is up, when it leaves (the card
 * or world closed, the window closed) and when the app stops (Android onStop, via the lifecycle).
 */
@Composable
internal fun BurnLayer(modifier: Modifier, bottomInset: androidx.compose.ui.unit.Dp = 0.dp) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) Burns.commit() }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o); Burns.commit() }
    }
    val b = Burns.pending ?: return
    key(b) { EmberBar(b, modifier, bottomInset) }
}

@Composable
private fun EmberBar(b: Burn, modifier: Modifier, bottomInset: androidx.compose.ui.unit.Dp) {
    val ash = remember { Animatable(0f) }
    val drain = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launch { ash.animateTo(1f, tween(ASH_MS, easing = LinearEasing)) }
        launch { drain.animateTo(0f, tween(UNDO_MS.toInt(), easing = LinearEasing)) }
        delay(UNDO_MS) // not the animation's end: with animations off that would come at once
        Burns.commitIf(b)
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        if (b.at != Rect.Zero) Canvas(Modifier.matchParentSize()) {
            val p = ash.value
            if (p < 1f) ashFall(b.at.center - origin, b.at.width, b.at.height, p, floor(3f * density), 40)
        }
        EmberStrip(b, bottomInset, { drain.value })
    }
}

@Composable
private fun BoxScope.EmberStrip(b: Burn, bottomInset: androidx.compose.ui.unit.Dp, left: () -> Float) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.align(Alignment.BottomCenter).padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp + bottomInset).widthIn(max = 460.dp).fillMaxWidth()
            .clip(shape).background(CardBg).border(1.5.dp, Ember, shape)
            .pointerInput(Unit) { detectTapGestures { } }, // taps on the bar never reach what is under it
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "burned " + b.name.ifBlank { "..." }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = PageFont, fontSize = 20.sp, color = Color(0xFFE6DCFF)),
            )
            Text(
                "undo", Modifier.semantics { contentDescription = "Undo burn" }.clickable(role = Role.Button) { Burns.undo() }.padding(horizontal = 16.dp, vertical = 14.dp),
                style = TextStyle(fontFamily = PixelFont, fontSize = 9.sp, color = Px.Lavender),
            )
        }
        Canvas(Modifier.fillMaxWidth().height(2.dp)) { drawRect(Ember, Offset.Zero, Size(size.width * left(), size.height)) }
    }
}
