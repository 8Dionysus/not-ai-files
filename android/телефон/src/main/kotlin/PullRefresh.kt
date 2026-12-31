package work.maister.polka.local

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private class PullGesture {
    var raw by mutableFloatStateOf(0f)
    var displacement by mutableFloatStateOf(0f)
    var refreshing by mutableStateOf(false)
    var settling = false
    var fromTop = false
    var verticalDown = false
    var released = false
    var sequence = 0
}

/**
 * Only a fresh, single-finger vertical gesture starting on the top edge may pull.
 * The child keeps its lazy state; we translate the content without changing its item measurement.
 */
@Composable
internal fun PullRefreshPane(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    atTop: () -> Boolean,
    refresh: suspend () -> Unit,
    deepAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val t = LocalTones.current
    val density = LocalDensity.current
    val visualGate = with(density) { 72.dp.toPx() }
    val resting = with(density) { 48.dp.toPx() }
    val rawGate = PullMath.threshold(visualGate)
    val g = remember { PullGesture() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val active by rememberUpdatedState(enabled)
    val top by rememberUpdatedState(atTop)
    val action by rememberUpdatedState(refresh)
    val deep by rememberUpdatedState(deepAction)

    fun update(raw: Float) {
        val before = PullMath.intent(g.raw, visualGate, deep!=null)
        g.raw = raw.coerceIn(0f, rawGate * 5f)
        g.displacement = PullMath.displacement(g.raw, visualGate, deep!=null)
        val after=PullMath.intent(g.raw,visualGate,deep!=null)
        if(after.ordinal>before.ordinal)haptic.performHapticFeedback(if(after==PullIntent.Vault) HapticFeedbackType.LongPress else HapticFeedbackType.SegmentTick)
    }
    suspend fun moveTo(target: Float) {
        animate(g.displacement, target, animationSpec = spring(dampingRatio = .85f, stiffness = 460f)) { value, _ ->
            g.displacement = value.coerceAtLeast(0f)
        }
    }
    fun settle(trigger: Boolean) {
        if (g.settling || g.raw <= 0f) return
        val next = if (trigger && g.released && active && g.fromTop && g.verticalDown && top())
            PullMath.intent(g.raw,visualGate,deep!=null) else PullIntent.None
        val open=deep
        g.settling = true
        g.raw = 0f
        g.fromTop = false
        g.refreshing = next==PullIntent.Refresh
        scope.launch {
            try {
                if (next==PullIntent.Vault) open?.invoke()
                else if (next==PullIntent.Refresh) coroutineScope {
                    val work = async { action() }
                    moveTo(resting)
                    work.await()
                }
            } finally {
                try { moveTo(0f) } finally { g.refreshing=false;g.displacement=0f;g.settling=false }
            }
        }
    }
    val connection = remember(visualGate, resting) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || g.settling || g.raw <= 0f) return Offset.Zero
                if (!active || !g.fromTop) { settle(false); return Offset.Zero }
                if (available.y >= 0f) return Offset.Zero
                val take = minOf(g.raw, -available.y)
                update(g.raw - take)
                return Offset(0f, -take)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || !active || !g.fromTop || !g.verticalDown || g.settling ||
                    !top() || available.y <= 0f || abs(available.x) >= available.y) return Offset.Zero
                update(g.raw + available.y)
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (g.raw <= 0f || g.settling) return Velocity.Zero
                settle(true)
                return Velocity(0f, available.y.coerceAtLeast(0f))
            }
        }
    }
    LaunchedEffect(enabled) { if (!enabled && !g.settling) settle(false) }
    val observer = Modifier.pointerInput(visualGate) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            val seq=++g.sequence
            g.fromTop=active&&!g.settling&&top()
            g.verticalDown=false
            g.released=false
            var decided=false
            do {
                val event=awaitPointerEvent(PointerEventPass.Initial)
                if(event.changes.count{it.pressed}>1){
                    g.fromTop=false;decided=true
                    if(g.raw>0f)settle(false)
                }
                val change=event.changes.firstOrNull{it.id==down.id}
                if(!decided&&change!=null){
                    val delta=change.position-down.position
                    if(maxOf(abs(delta.x),abs(delta.y))>=viewConfiguration.touchSlop){
                        decided=true
                        g.verticalDown=delta.y>abs(delta.x)
                        if(!g.verticalDown)g.fromTop=false
                    }
                }
                if(event.changes.none{it.pressed}&&change?.previousPressed==true)g.released=true
            }while(event.changes.any{it.pressed})
            // A canceled drag may not report a fling. Clear it, never refresh on cancellation.
            scope.launch {
                delay(100)
                if (seq == g.sequence && !g.settling && g.raw > 0f) settle(false)
            }
        }
    }
    Box(modifier.clipToBounds().then(observer).nestedScroll(connection)) {
        if (g.displacement > 1f || g.refreshing) {
            val intent=PullMath.intent(g.raw,visualGate,deep!=null)
            val armed=intent!=PullIntent.None
            val vault=intent==PullIntent.Vault
            val progress=(g.raw/rawGate).coerceIn(0f,1f)
            Row(Modifier.align(Alignment.TopCenter).height(48.dp).graphicsLayer {
                translationY = (g.displacement - resting) / 2f
                alpha = (g.displacement / resting).coerceIn(0f,1f)
            }.padding(horizontal=12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                if (g.refreshing) CircularProgressIndicator(Modifier.size(19.dp), color = t.accent, strokeWidth = 2.dp)
                else Icon(if(vault)Icons.lock else Icons.refresh, null, Modifier.size(22.dp).graphicsLayer { rotationZ = if(vault)0f else progress * 180f }, tint = if (armed) t.accent else t.soft)
                Text(if (g.refreshing) "Обновляю…" else if (vault) "Отпустите, чтобы открыть личную папку" else if (armed) "Отпустите, чтобы обновить" else "Потяните, чтобы обновить",
                    color = if (armed || g.refreshing) t.accent else t.soft, fontSize = 13.sp, maxLines = 1)
            }
        }
        Box(Modifier.matchParentSize().graphicsLayer { translationY = g.displacement }) { content() }
    }
}
