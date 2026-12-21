package app.vesper.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vesper.data.Goal
import app.vesper.data.GoalLog
import app.vesper.daysSinceLabel
import app.vesper.forgottenFirst
import app.vesper.isForgotten
import app.vesper.keepOrder
import app.vesper.lastLearned
import app.vesper.learnStep
import app.vesper.learnedPerDay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sin

private val CardPurple = Color(0xFF9C84FF)
private val NameInk = Color(0xFFE6DCFF)
private val NameDim = Color(0xFF8F82A8)
/** A day's fill by [learnStep]: none, one, two, three or more goals learned. Dark to light purple. */
internal val LEARN_FILLS = listOf(Color(0xFF1C1230), Color(0xFF3E2A78), Color(0xFF6F55C8), Color(0xFFC9B6FF))
private val DarkInk = Color(0xFF1A0E33)

/**
 * The learn brain opened: a card grown from [from] (px in the root) with a month of days, each as light as the
 * goals learned that day, and the goals, the longest left alone first. A tap on a past day or today selects it; a tap on a goal marks it
 * learned or not on that day ([onToggle]); a long press on a goal gives rename and delete ([onGoalMenu], with where it was pressed, px in the root);
 * the + in the header adds a goal ([onAdd]). The quill in the header (3.7.0) makes the rows tremble and wear a pen
 * ([onRename]) and a flame ([onBurn], with the row's place in the root); a tap then marks nothing. Back, CLOSE, a tap outside or
 * [closeSignal] closes it.
 */
@Composable
internal fun LearnCard(
    goals: List<Goal>,
    log: List<GoalLog>,
    from: Offset,
    closeSignal: Int,
    onToggle: (Goal, Boolean, LocalDate) -> Unit,
    onGoalMenu: (Goal, Offset) -> Unit,
    onAdd: () -> Unit,
    onClosed: () -> Unit,
    onRename: (Goal) -> Unit = {},
    onBurn: (Goal, androidx.compose.ui.geometry.Rect) -> Unit = { _, _ -> },
) {
    var quill by remember { mutableStateOf(false) }
    val p = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(300, easing = CubicBezierEasing(0.34f, 1.35f, 0.64f, 1f))) }
    fun close() {
        if (closing) return
        closing = true
        scope.launch { p.animateTo(0f, tween(220, easing = FastOutSlowInEasing)); onClosed() }
    }
    var seenSignal by remember { mutableIntStateOf(closeSignal) }
    LaunchedEffect(closeSignal) { if (closeSignal != seenSignal) { seenSignal = closeSignal; close() } }
    BackHandler(true, ::close)

    val today = remember { LocalDate.now() }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf(today) }
    val perDay = remember(goals, log) { learnedPerDay(goals, log) }
    val last = remember(log) { lastLearned(log) }
    // sorted when the card opens and when the day or month changes, never on a tap: a row lit under the finger stays put
    val frozen = remember(selected, month) { forgottenFirst(goals, last, today).map { it.uid } }
    val order = remember(frozen, goals) { keepOrder(frozen, goals) }
    val doneOnSel = remember(log, selected) { log.filter { it.done && it.date == selected.toString() }.mapTo(HashSet()) { it.goalUid } }
    val time = rememberRotTime()
    val shape = RoundedCornerShape(14.dp)
    val font = PageFont
    val pixel = TextStyle(fontFamily = PixelFont, fontSize = 9.sp, color = Px.Lavender)

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = p.value.coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) { detectTapGestures { close() } })
        // anchored at the top (3.7.0): the card only grows downward, so the header (quill, CLOSE) never moves under the finger
        Box(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 56.dp, bottom = 24.dp), contentAlignment = Alignment.TopCenter) {
            Box(
                Modifier.widthIn(max = 380.dp).fillMaxWidth()
                    .growFrom(from, { p.value })
                    .clip(shape).background(CardBg).border(1.5.dp, CardPurple, shape)
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
            Column(Modifier.padding(bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("learn", Modifier.weight(1f), style = TextStyle(fontFamily = TitleFont, fontSize = 30.sp, color = Px.Lavender, shadow = Shadow(Px.Lavender.copy(alpha = 0.6f), blurRadius = 12f)))
                    AddButton { onAdd() }; QuillButton(quill) { quill = !quill }
                    Text("CLOSE", Modifier.clickable(onClick = ::close).padding(10.dp), style = pixel)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
                    val canNext = month < YearMonth.from(today)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Text("<", Modifier.semantics { contentDescription = "Previous month" }.clickable { month = month.minusMonths(1) }.padding(12.dp), style = pixel)
                        Text(monthTitle(month), Modifier.width(170.dp), style = pixel.copy(textAlign = TextAlign.Center))
                        Text(">", Modifier.semantics { contentDescription = "Next month" }.clickable(enabled = canNext) { month = month.plusMonths(1) }.padding(12.dp),
                            style = pixel.copy(color = if (canNext) Px.Lavender else Px.Border))
                    }
                    MonthGrid(month, today, selected, perDay) { selected = it }
                    Spacer(Modifier.height(10.dp))
                    val n = order.count { it.uid in doneOnSel }
                    Text(
                        selected.dayOfWeek.getDisplayName(DateTextStyle.FULL, Locale.ENGLISH) + " " + selected.dayOfMonth + ": " + n + " learned",
                        Modifier.padding(start = 6.dp, bottom = 4.dp),
                        style = TextStyle(fontFamily = font, fontSize = 20.sp, color = NameInk),
                    )
                    for (g in order) {
                        val lit = g.uid in doneOnSel
                        val lastDay = last[g.uid]
                        GoalRow(
                            g.name, lit, daysSinceLabel(lastDay, today), isForgotten(lastDay, today), font, { time.floatValue }, quillTap(quill) { onToggle(g, !lit, selected) }, { at -> onGoalMenu(g, at) },
                            quill = quill, seed = g.uid.hashCode(), onRename = { onRename(g) }, onBurn = { r -> onBurn(g, r) },
                        )
                    }
                }
            }
            BurnLayer(Modifier.matchParentSize())
            }
        }
    }
}

/** The month, Monday first: one cell per day, shaded by how many goals were learned; days to come are dim and can't be picked. */
@Composable
private fun MonthGrid(month: YearMonth, today: LocalDate, selected: LocalDate, perDay: Map<String, Int>, onPick: (LocalDate) -> Unit) {
    val first = month.atDay(1)
    val lead = first.dayOfWeek.value - 1
    val weeks = (lead + month.lengthOfMonth() + 6) / 7
    val cell = RoundedCornerShape(3.dp)
    val dim = TextStyle(fontFamily = PixelFont, fontSize = 7.sp, color = Px.TextDim, textAlign = TextAlign.Center)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (d in listOf("M", "T", "W", "T", "F", "S", "S")) Text(d, Modifier.weight(1f).padding(vertical = 2.dp), style = dim)
        }
        for (w in 0 until weeks) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (c in 0 until 7) {
                val day = first.plusDays((w * 7 + c - lead).toLong())
                if (day.month != month.month) { Spacer(Modifier.weight(1f).height(34.dp)); continue }
                val future = day.isAfter(today)
                val count = perDay[day.toString()] ?: 0
                val step = learnStep(count)
                val m = Modifier.weight(1f).height(34.dp).clip(cell)
                    .background(if (future) LEARN_FILLS[0].copy(alpha = 0.35f) else LEARN_FILLS[step])
                    .then(when {
                        day == selected -> Modifier.border(2.dp, Color.White, cell)
                        day == today -> Modifier.border(1.5.dp, CardPurple, cell)
                        else -> Modifier
                    })
                    .then(if (future) Modifier else Modifier.clickable(role = Role.Button) { onPick(day) })
                    .semantics { contentDescription = "${day.dayOfMonth}: $count learned" }
                Box(m, contentAlignment = Alignment.Center) {
                    Text(
                        day.dayOfMonth.toString(),
                        style = TextStyle(fontFamily = PixelFont, fontSize = 8.sp, color = when {
                            future -> Px.Border
                            step == 3 -> DarkInk
                            else -> NameInk
                        }),
                    )
                }
            }
        }
    }
}

/** One goal: its moon lit or dark for the selected day, its name, how long since it was learned (blinking slowly when forgotten); a tap marks it, a long press ([onLong], where) asks rename or delete. */
@Composable
private fun GoalRow(
    name: String, lit: Boolean, since: String, forgotten: Boolean, font: androidx.compose.ui.text.font.FontFamily, time: () -> Float, onTap: () -> Unit, onLong: (Offset) -> Unit,
    quill: Boolean = false, seed: Int = 0, onRename: () -> Unit = {}, onBurn: (androidx.compose.ui.geometry.Rect) -> Unit = {},
) {
    // lit after the card opened: one soft flare, as a Daily candle's
    val flare = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(lit) }
    LaunchedEffect(lit) {
        if (lit == seen) return@LaunchedEffect
        seen = lit
        if (lit) { flare.snapTo(0f); flare.animateTo(1f, tween(420)) }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var rowSize by remember { mutableStateOf(Size.Zero) }
    Row(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { origin = it.positionInRoot(); rowSize = Size(it.size.width.toFloat(), it.size.height.toFloat()) }
            .quillTremble(quill, time, seed)
            // keyed on lit and quill: the gesture block keeps its first onTap, which would toggle to the same state again
            .pointerInput(lit, quill) { detectTapGestures(onLongPress = { onLong(origin + it) }) { onTap() } }
            .semantics(mergeDescendants = true) { role = Role.Checkbox; stateDescription = if (lit) "learned" else "not learned" }
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val density = LocalDensity.current
        val px = with(density) { 2.dp.toPx().roundToInt().coerceAtLeast(1) }.toFloat()
        Canvas(Modifier.size(with(density) { (11 * px).toDp() })) {
            val h = hump(flare.value)
            if (h > 0f) {
                val c = Offset(size.width / 2f, size.height / 2f); val r = size.width * (0.6f + 0.6f * h)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFB69AFF).copy(alpha = 0.7f * h), Color.Transparent), c, r), radius = r, center = c)
            }
            MOON_ROWS.forEachIndexed { y, row ->
                row.forEachIndexed { x, ch ->
                    val rgb = moonRgb(ch)
                    if (rgb >= 0) drawRect(if (lit) Color(0xFF000000.toInt() or rgb) else Color(0xFF2A1A48), Offset(x * px, y * px), Size(px, px))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = font, fontSize = 20.sp, color = if (lit) NameInk else NameDim))
        Text(
            since,
            Modifier.padding(start = 8.dp).graphicsLayer { alpha = if (forgotten) 0.7f + 0.3f * sin(time() * 2.2f) else 1f },
            style = TextStyle(fontFamily = PixelFont, fontSize = 8.sp, color = if (forgotten) Px.Lavender else Px.TextDim),
        )
        if (quill) { Spacer(Modifier.width(6.dp)); QuillBadges(name, onRename) { onBurn(androidx.compose.ui.geometry.Rect(origin, rowSize)) } }
    }
}
