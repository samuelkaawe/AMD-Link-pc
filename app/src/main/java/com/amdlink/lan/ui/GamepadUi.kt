package com.amdlink.lan.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amdlink.lan.data.PadElement
import com.amdlink.lan.data.PadProfile
import com.amdlink.lan.data.PadTypes
import com.amdlink.lan.net.GamepadSender
import com.amdlink.lan.ui.theme.Brand
import kotlin.math.roundToInt

/**
 * Desenha os controles do perfil. No modo edição os controles ficam "mortos" e podem ser arrastados/selecionados;
 * no modo normal cada controle trata seus próprios toques (multitoque independente).
 */
@Composable
fun GamepadLayer(
    profile: PadProfile,
    sender: GamepadSender,
    editMode: Boolean,
    selected: String?,
    onSelect: (String?) -> Unit,
    onElementChange: (PadElement) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        profile.elements.forEach { el ->
            if (el.visible || editMode) {
                key(el.type) {
                    val cur by rememberUpdatedState(el)
                    val (bw, bh) = PadTypes.baseSize(el.type)
                    val wDp = bw * el.size
                    val hDp = bh * el.size
                    val wE = with(density) { wDp.dp.toPx() }
                    val hE = with(density) { hDp.dp.toPx() }
                    var m: Modifier = Modifier
                        .offset { IntOffset((el.x * wPx - wE / 2f).roundToInt(), (el.y * hPx - hE / 2f).roundToInt()) }
                        .size(wDp.dp, hDp.dp)
                        .alpha(if (el.visible) profile.opacity else 0.25f)
                    if (editMode) {
                        m = m
                            .pointerInput(wPx, hPx) { detectTapGestures(onTap = { onSelect(cur.type) }) }
                            .pointerInput(wPx, hPx) {
                                detectDragGestures(onDragStart = { onSelect(cur.type) }) { change, drag ->
                                    change.consume()
                                    onElementChange(
                                        cur.copy(
                                            x = (cur.x + drag.x / wPx).coerceIn(0.03f, 0.97f),
                                            y = (cur.y + drag.y / hPx).coerceIn(0.05f, 0.95f),
                                        ),
                                    )
                                }
                            }
                        if (selected == el.type) m = m.border(2.dp, Brand.Orange, RoundedCornerShape(12.dp))
                    }
                    Box(m) { ControlView(el.type, !editMode, sender) }
                }
            }
        }
    }
}

@Composable
private fun ControlView(type: String, live: Boolean, sender: GamepadSender) {
    when (type) {
        "STICK_L" -> StickView(live) { x, y -> sender.setLeftStick(x, y) }
        "STICK_R" -> StickView(live) { x, y -> sender.setRightStick(x, y) }
        "DPAD" -> DpadView(live) { u, d, l, r ->
            sender.setButton("up", u)
            sender.setButton("down", d)
            sender.setButton("left", l)
            sender.setButton("right", r)
        }
        "A" -> PadButton("A", Color(0xFF2ECC71), true, live) { sender.setButton("a", it) }
        "B" -> PadButton("B", Color(0xFFED1C24), true, live) { sender.setButton("b", it) }
        "X" -> PadButton("X", Color(0xFF3B82F6), true, live) { sender.setButton("x", it) }
        "Y" -> PadButton("Y", Color(0xFFF5C542), true, live) { sender.setButton("y", it) }
        "LB" -> PadButton("LB", Brand.Muted, false, live) { sender.setButton("lb", it) }
        "RB" -> PadButton("RB", Brand.Muted, false, live) { sender.setButton("rb", it) }
        "LT" -> PadButton("LT", Brand.Muted, false, live) { sender.setTrigger(true, if (it) 1f else 0f) }
        "RT" -> PadButton("RT", Brand.Muted, false, live) { sender.setTrigger(false, if (it) 1f else 0f) }
        "START" -> PadButton("START", Brand.Muted, false, live) { sender.setButton("start", it) }
        "BACK" -> PadButton("BACK", Brand.Muted, false, live) { sender.setButton("back", it) }
        "L3" -> PadButton("L3", Brand.Muted, false, live) { sender.setButton("ls", it) }
        "R3" -> PadButton("R3", Brand.Muted, false, live) { sender.setButton("rs", it) }
    }
}

@Composable
private fun StickView(live: Boolean, onMove: (Float, Float) -> Unit) {
    var thumb by remember { mutableStateOf(Offset.Zero) }
    val inputMod = if (live) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val r = size.width / 2f
                val c = Offset(size.width / 2f, size.height / 2f)
                fun update(p: Offset) {
                    var v = (p - c) / r
                    val len = v.getDistance()
                    if (len > 1f) v = v / len
                    thumb = v
                    onMove(v.x, -v.y)
                }
                update(down.position)
                do {
                    val e = awaitPointerEvent()
                    val ch = e.changes.firstOrNull { it.id == down.id }
                    if (ch != null) {
                        if (ch.pressed) update(ch.position)
                        ch.consume()
                    }
                } while (e.changes.any { it.id == down.id && it.pressed })
                thumb = Offset.Zero
                onMove(0f, 0f)
            }
        }
    } else {
        Modifier
    }
    Canvas(Modifier.fillMaxSize().then(inputMod)) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(Color.White.copy(alpha = 0.10f), radius = r, center = c)
        drawCircle(Color.White.copy(alpha = 0.35f), radius = r, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
        drawCircle(Brand.Orange.copy(alpha = 0.85f), radius = r * 0.38f, center = c + thumb * (r * 0.6f))
    }
}

@Composable
private fun DpadView(live: Boolean, onChange: (Boolean, Boolean, Boolean, Boolean) -> Unit) {
    var up by remember { mutableStateOf(false) }
    var down by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    var right by remember { mutableStateOf(false) }
    val inputMod = if (live) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false)
                val r = size.width / 2f
                val c = Offset(r, size.height / 2f)
                fun update(p: Offset) {
                    val v = (p - c) / r
                    val far = v.getDistance() >= 0.2f
                    val nu = far && v.y < -0.33f
                    val nd = far && v.y > 0.33f
                    val nl = far && v.x < -0.33f
                    val nr = far && v.x > 0.33f
                    if (nu != up || nd != down || nl != left || nr != right) {
                        up = nu; down = nd; left = nl; right = nr
                        onChange(nu, nd, nl, nr)
                    }
                }
                update(first.position)
                do {
                    val e = awaitPointerEvent()
                    val ch = e.changes.firstOrNull { it.id == first.id }
                    if (ch != null) {
                        if (ch.pressed) update(ch.position)
                        ch.consume()
                    }
                } while (e.changes.any { it.id == first.id && it.pressed })
                up = false; down = false; left = false; right = false
                onChange(false, false, false, false)
            }
        }
    } else {
        Modifier
    }
    Canvas(Modifier.fillMaxSize().then(inputMod)) {
        val t = size.width / 3f
        val idle = Color.White.copy(alpha = 0.18f)
        val corner = CornerRadius(12f)
        fun arm(active: Boolean, tl: Offset) =
            drawRoundRect(if (active) Brand.Orange else idle, tl, Size(t, t), corner)
        arm(up, Offset(t, 0f))
        arm(down, Offset(t, 2 * t))
        arm(left, Offset(0f, t))
        arm(right, Offset(2 * t, t))
        drawRoundRect(idle, Offset(t, t), Size(t, t), corner)
    }
}

@Composable
private fun PadButton(label: String, color: Color, round: Boolean, live: Boolean, onPress: (Boolean) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val shape = if (round) CircleShape else RoundedCornerShape(10.dp)
    val inputMod = if (live) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pressed = true
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onPress(true)
                do {
                    val e = awaitPointerEvent()
                    e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
                pressed = false
                onPress(false)
            }
        }
    } else {
        Modifier
    }
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(if (pressed) color.copy(alpha = 0.9f) else color.copy(alpha = 0.28f))
            .border(2.dp, color, shape)
            .then(inputMod),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (round) 20.sp else 13.sp)
    }
}
