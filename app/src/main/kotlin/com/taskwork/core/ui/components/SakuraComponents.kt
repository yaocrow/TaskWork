package com.taskwork.core.ui.components

import com.taskwork.core.ui.theme.PopInk
import com.taskwork.core.ui.theme.PopShadow
import com.taskwork.core.ui.theme.PopPink
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.view.HapticFeedbackConstants
import com.taskwork.R
import com.taskwork.core.ui.theme.CreamBackground
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.GradientEnd
import com.taskwork.core.ui.theme.GradientMid
import com.taskwork.core.ui.theme.GradientStart
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.LavenderSoft
import com.taskwork.core.ui.theme.SakuraPinkSoft
import com.taskwork.core.ui.theme.SkyBlueSoft
import com.taskwork.core.ui.theme.SoftOutline

/** Warm coral-to-apricot signature used by primary actions and selected states. */
fun brandBrush(
    start: Color = GradientStart,
    mid: Color = GradientMid,
    end: Color = GradientEnd
): Brush = Brush.linearGradient(listOf(start, mid, end))

/** Paper-like anime backdrop with quiet colour fields and a subtle dot grid. */
@Composable
fun AnimeBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CreamBackground)
    ) {
        val dotColor = PopInk.copy(alpha = 0.03f)
        Canvas(Modifier.fillMaxSize()) {
            val step = 34.dp.toPx()
            val radius = 0.8.dp.toPx()
            var x = step / 2
            while (x < size.width) {
                var y = step / 2
                while (y < size.height) {
                    drawCircle(dotColor, radius = radius, center = androidx.compose.ui.geometry.Offset(x, y))
                    y += step
                }
                x += step
            }
        }
        Box(modifier = Modifier.fillMaxSize()) { content() }
    }
}

@Composable
private fun Blob(modifier: Modifier, color: Color) {
    Box(
        modifier = modifier.background(
            Brush.radialGradient(
                listOf(color.copy(alpha = 0.82f), color.copy(alpha = 0.22f), Color.Transparent)
            )
        )
    )
}

@Composable
private fun Modifier.animatedClickable(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "press-scale"
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick
    )
}

/** Sticker-like white card. Supplying onClick adds ripple and spring press feedback. */
@Composable
fun SakuraCard(
    modifier: Modifier = Modifier,
    corner: Dp = 16.dp,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(corner)
    Box(modifier = modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().offset(x = 5.dp, y = 5.dp).background(PopShadow, shape))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(CreamCard)
                .then(if (onClick != null) Modifier.animatedClickable(onClick = onClick) else Modifier)
                .border(2.dp, PopInk, shape)
                .padding(contentPadding)
        ) {
        // Cards receive several sibling composables (title, description, badges, actions).
        // A Box would stack them on top of each other; a Column preserves their reading order.
            content()
        }
    }
}

/** Full-width gradient primary button with tactile press feedback. */
@Composable
fun GradientButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val view = LocalView.current
    val btnShape = CircleShape
    Box(modifier = modifier.fillMaxWidth().heightIn(min = 50.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(btnShape)
            .background(if (enabled) PopPink else MaterialTheme.colorScheme.surfaceVariant)
            .then(if (enabled) Modifier.candyGloss() else Modifier)
            .border(2.dp, if (enabled) PopInk else SoftOutline, btnShape)
            .animatedClickable(enabled = enabled, onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            })
            .padding(vertical = 14.dp, horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            leadingIcon?.invoke()
            if (leadingIcon != null) Box(Modifier.size(8.dp))
            Text(
                text,
                color = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
        }
        }
    }
}

/**
 * Shared top bar for secondary screens. A 48dp back target keeps the destructive
 * "leave without saving" path reachable without forcing users to hit a text glyph.
 */
@Composable
fun TaskWorkTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    horizontalPadding: Dp = 20.dp,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {}
) {
    val view = LocalView.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(CreamCard)
                    .border(2.dp, PopInk, CircleShape)
                    .clickable(role = Role.Button) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        onBack()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = InkPrimary
                )
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            subtitle?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(2.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = com.taskwork.core.ui.theme.InkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        actions()
    }
}

/** Compact pill badge with a softly tinted surface. */
@Composable
fun PillBadge(text: String, color: Color, container: Color = color.copy(alpha = 0.13f)) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(container)
            .border(2.dp, PopInk, CircleShape)
            .padding(horizontal = 11.dp, vertical = 5.dp)
    ) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun MascotAvatar(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    expression: MascotExpression? = null,
    contentDescription: String? = "TaskWork 红发猫耳AI 搭档"
) {
    if (expression == null) {
        Image(
            painter = painterResource(R.drawable.mascot_avatar),
            contentDescription = contentDescription,
            modifier = modifier.size(size).clip(CircleShape).border(2.dp, PopInk, CircleShape),
            contentScale = ContentScale.Crop
        )
        return
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(SakuraPinkSoft.copy(alpha = 0.38f)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(expression.drawableRes),
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
fun MascotFullBody(
    modifier: Modifier = Modifier,
    expression: MascotExpression? = null,
    contentDescription: String? = "TaskWork 红发猫耳 AI 搭档陪伴形象"
) {
    Image(
        painter = painterResource(expression?.drawableRes ?: R.drawable.mascot_full),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}
