package com.taskwork.core.ui.components

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.SakuraPinkSoft
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * In-app draggable companion. It intentionally needs no system overlay permission.
 *
 * The floating face is a real companion surface, not a static shortcut: it greets according
 * to the time of day, blinks on its own, and cycles local mood beats when tapped. The copy
 * stays local and never claims a task action or verification.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompanionWidget(
    modifier: Modifier = Modifier,
    /** Keep the avatar above bottom bars, composers and other primary controls. */
    bottomReserved: Dp = 112.dp,
    /**
     * Whether the companion may open her greeting bubble on her own. Screens whose feed runs
     * underneath the avatar (Home) pass false: the bubble then only appears after an explicit
     * tap / double tap / long press, so it never covers a task card or badge uninvited.
     */
    autoGreeting: Boolean = true,
    /**
     * Home parks the avatar in a reserved band under the feed. In that mode the line is drawn
     * beside her inside the band instead of above her, so even an explicit tap cannot cover
     * a card.
     */
    bubbleInDock: Boolean = false
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val haptics = LocalHapticFeedback.current
        // Landscape and split-screen windows cannot give the character a usable drag area.
        // Keep the UI unobstructed instead of pinning her under the top controls.
        val tooShort = maxHeight < bottomReserved + 120.dp
        val compact = maxWidth < 420.dp
        val animationsEnabled = remember(context) {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        }
        val maxX = with(density) { (maxWidth - 70.dp).toPx() }.coerceAtLeast(0f)
        val maxY = with(density) {
            (maxHeight - bottomReserved - 64.dp).toPx()
        }.coerceAtLeast(0f)
        val x = remember { Animatable(0f) }
        val y = remember { Animatable(0f) }
        // Coordinates are intentionally not saveable: Animatable values restart at zero after
        // a configuration change. Marking only this flag as saveable used to skip the initial
        // placement and leave the avatar stuck in the top-left corner.
        var positioned by remember { mutableStateOf(false) }
        var dragging by remember { mutableStateOf(false) }
        val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
        val minute = remember { Calendar.getInstance().get(Calendar.MINUTE) }
        val moments = remember(hour, minute) { MascotPersona.companionMoments(hour, minute) }
        var momentIndex by rememberSaveable { mutableIntStateOf(-1) }
        var userRequestedBubble by rememberSaveable { mutableStateOf(false) }
        var patMoment by remember { mutableStateOf<CompanionMoment?>(null) }
        var patTick by remember { mutableIntStateOf(0) }
        var doubleTapTick by remember { mutableIntStateOf(0) }
        var blinking by remember { mutableStateOf(false) }
        val activeMoment = moments[momentIndex.coerceIn(0, moments.lastIndex)]
        val shownMoment = patMoment ?: activeMoment
        val shownExpression = if (animationsEnabled && blinking) {
            MascotExpression.WINK
        } else {
            shownMoment.expression
        }

        LaunchedEffect(maxX, maxY) {
            if (!positioned) {
                x.snapTo(maxX)
                y.snapTo(maxY)
                positioned = true
            } else {
                x.snapTo(x.value.coerceIn(0f, maxX))
                y.snapTo(y.value.coerceIn(0f, maxY))
            }
        }
        LaunchedEffect(tooShort, autoGreeting) {
            if (!tooShort && autoGreeting && momentIndex < 0) {
                delay(1_200)
                if (momentIndex < 0) momentIndex = 0
            }
        }
        LaunchedEffect(momentIndex) {
            if (momentIndex >= 0) {
                delay(4_200)
                momentIndex = -1
            }
        }
        LaunchedEffect(patMoment) {
            if (patMoment != null) {
                delay(2_800)
                patMoment = null
            }
        }
        LaunchedEffect(momentIndex, patMoment) {
            if (momentIndex < 0 && patMoment == null) userRequestedBubble = false
        }
        LaunchedEffect(animationsEnabled) {
            if (!animationsEnabled) {
                blinking = false
                return@LaunchedEffect
            }
            while (true) {
                delay(Random.nextLong(5_000L, 9_000L))
                blinking = true
                delay(360)
                blinking = false
            }
        }

        val bobTransition = rememberInfiniteTransition(label = "companion-bob")
        val bobRaw by bobTransition.animateFloat(
            initialValue = 0f,
            targetValue = with(density) { (-4).dp.toPx() },
            animationSpec = infiniteRepeatable(
                animation = tween(1_600),
                repeatMode = RepeatMode.Reverse
            ),
            label = "companion-bob-offset"
        )
        val bob = if (animationsEnabled) bobRaw else 0f
        val swayRaw by bobTransition.animateFloat(
            initialValue = -1.1f,
            targetValue = 1.1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2_800),
                repeatMode = RepeatMode.Reverse
            ),
            label = "companion-sway"
        )
        val sway = if (animationsEnabled) swayRaw else 0f
        val breathRaw by bobTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.014f,
            animationSpec = infiniteRepeatable(
                animation = tween(2_000),
                repeatMode = RepeatMode.Reverse
            ),
            label = "companion-breath"
        )
        val breath = if (animationsEnabled) breathRaw else 1f

        AnimatedVisibility(
            visible = !tooShort && (patMoment != null || (momentIndex >= 0 && (!compact || userRequestedBubble))),
            modifier = if (bubbleInDock) {
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 82.dp, bottom = bottomReserved - 2.dp)
            } else {
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = if (compact) 14.dp else 22.dp, bottom = bottomReserved + 66.dp)
            },
            enter = fadeIn(tween(if (animationsEnabled) 180 else 0)) +
                scaleIn(
                    animationSpec = tween(if (animationsEnabled) 180 else 0),
                    initialScale = 0.92f
                ),
            exit = fadeOut(tween(if (animationsEnabled) 150 else 0)) +
                scaleOut(
                    animationSpec = tween(if (animationsEnabled) 150 else 0),
                    targetScale = 0.95f
                )
        ) {
            SakuraCard(
                modifier = Modifier.widthIn(
                    max = when {
                        bubbleInDock -> 360.dp
                        compact -> 228.dp
                        else -> 268.dp
                    }
                ),
                corner = 20.dp,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 15.dp,
                    vertical = 11.dp
                ),
                onClick = {
                    momentIndex = -1
                    patMoment = null
                    userRequestedBubble = false
                }
            ) {
                Text(
                    shownMoment.text,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (!tooShort && positioned) {
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x.value.roundToInt(),
                            (y.value + if (dragging) 0f else bob).roundToInt()
                        )
                    }
                    .size(64.dp)
                    .shadow(10.dp, CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(CreamCard)
                    .border(3.dp, Color.White, CircleShape)
                    .background(SakuraPinkSoft.copy(alpha = 0.65f))
                    .combinedClickable(
                        onClickLabel = "换表情和台词",
                        onLongClickLabel = "摸摸头",
                        role = Role.Button,
                        onDoubleClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                            userRequestedBubble = true
                            doubleTapTick += 1
                            patMoment = MascotPersona.doubleTapReaction(doubleTapTick)
                            momentIndex = -1
                        },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            userRequestedBubble = true
                            patTick += 1
                            patMoment = MascotPersona.patReaction(patTick)
                            momentIndex = -1
                        },
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                            userRequestedBubble = true
                            patMoment = null
                            momentIndex = if (momentIndex < 0) {
                                1
                            } else {
                                (momentIndex + 1) % moments.size
                            }
                        }
                    )
                    .pointerInput(maxX, maxY) {
                        detectDragGestures(
                            onDragStart = {
                                dragging = true
                                scope.launch {
                                    x.stop()
                                    y.stop()
                                }
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                scope.launch {
                                    x.snapTo((x.value + amount.x).coerceIn(0f, maxX))
                                    y.snapTo((y.value + amount.y).coerceIn(0f, maxY))
                                }
                            },
                            onDragEnd = {
                                dragging = false
                                scope.launch {
                                    x.animateTo(
                                        if (x.value < maxX / 2f) 0f else maxX,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                            },
                            onDragCancel = { dragging = false }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Crossfade(
                    targetState = shownExpression,
                    animationSpec = tween(if (animationsEnabled) 220 else 0),
                    label = "companion-face"
                ) { expression ->
                    MascotAvatar(
                        modifier = Modifier
                            .offset(y = 2.dp)
                            .graphicsLayer {
                                rotationZ = sway
                                scaleX = breath
                                scaleY = breath
                            },
                        size = 62.dp,
                        expression = expression,
                        contentDescription = "可拖动的 TaskWork AI 搭档，点击换表情和台词，双击逗她一下，长按摸摸头"
                    )
                }
            }
        }
    }
}
