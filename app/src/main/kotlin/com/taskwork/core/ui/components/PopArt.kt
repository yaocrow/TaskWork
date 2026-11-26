package com.taskwork.core.ui.components

import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import com.taskwork.core.ui.theme.CoralRed
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taskwork.R
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.PopCyan
import com.taskwork.core.ui.theme.PopInk
import com.taskwork.core.ui.theme.PopPink
import com.taskwork.core.ui.theme.PopShadow
import com.taskwork.core.ui.theme.PopYellow
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** 12-spike comic starburst, kept for legacy callers only. */
object StarburstShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outer = min(size.width, size.height) / 2f
        val inner = outer * 0.78f
        for (i in 0 until 24) {
            val r = if (i % 2 == 0) outer else inner
            val a = -Math.PI / 2 + i * Math.PI / 12
            val x = cx + (r * cos(a)).toFloat()
            val y = cy + (r * sin(a)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

/** Torn paper bottom edge: the generated-illustration hero signature. */
object TornBottomShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = Path()
        val teeth = 14
        val depth = size.height * 0.055f
        p.moveTo(0f, 0f)
        p.lineTo(size.width, 0f)
        p.lineTo(size.width, size.height - depth)
        for (i in teeth downTo 0) {
            val x = size.width * i / teeth
            val y = if (i % 2 == 0) size.height else size.height - depth * 1.8f
            p.lineTo(x, y)
        }
        p.close()
        return Outline.Generic(p)
    }
}

/** Washi paper tag outline: zigzag torn left/right edges, no ink frame. */
object WashiShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = Path()
        val t = size.width * 0.035f
        val steps = 5
        p.moveTo(t, 0f)
        p.lineTo(size.width - t, 0f)
        for (i in 0..steps) {
            val y = size.height * i / steps
            p.lineTo(if (i % 2 == 0) size.width else size.width - t, y)
        }
        p.lineTo(t, size.height)
        for (i in steps downTo 0) {
            val y = size.height * i / steps
            p.lineTo(if (i % 2 == 0) 0f else t, y)
        }
        p.close()
        return Outline.Generic(p)
    }
}

/** Folder tab outline: trapezoid tongue on top of a rounded body. */
object FolderTabShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = Path()
        val h = size.height
        val w = size.width
        p.moveTo(0f, h)
        p.lineTo(0f, h * 0.34f)
        p.lineTo(w * 0.16f, h * 0.34f)
        p.lineTo(w * 0.26f, 0f)
        p.lineTo(w * 0.74f, 0f)
        p.lineTo(w * 0.84f, h * 0.34f)
        p.lineTo(w, h * 0.34f)
        p.lineTo(w, h)
        p.close()
        return Outline.Generic(p)
    }
}

/** Static radial speed rays, locked inside legacy panels only. */
fun Modifier.popRays(): Modifier = this.drawBehind {
    val c = Offset(size.width * 0.72f, size.height * 0.62f)
    val reach = maxOf(size.width, size.height) * 1.6f
    var deg = 0f
    while (deg < 360f) {
        val a0 = Math.toRadians(deg.toDouble())
        val a1 = Math.toRadians((deg + 5f).toDouble())
        val p = Path()
        p.moveTo(c.x, c.y)
        p.lineTo(c.x + (reach * cos(a0)).toFloat(), c.y + (reach * sin(a0)).toFloat())
        p.lineTo(c.x + (reach * cos(a1)).toFloat(), c.y + (reach * sin(a1)).toFloat())
        p.close()
        drawPath(p, Color.White.copy(alpha = 0.14f))
        deg += 12f
    }
}

/** Static halftone dot grid. */
@Composable
fun Modifier.popHalftone(): Modifier {
    val dot = PopInk.copy(alpha = 0.14f)
    return this.drawBehind {
        val step = 10.dp.toPx()
        val r = 1.1.dp.toPx()
        var x = step / 2
        while (x < size.width) {
            var y = step / 2
            while (y < size.height) {
                drawCircle(dot, radius = r, center = Offset(x, y))
                y += step
            }
            x += step
        }
    }
}

/** Candy glaze highlight: the primary-action material (no offset shadow). */
fun Modifier.candyGloss(): Modifier = this.drawBehind {
    drawRoundRect(
        Color.White.copy(alpha = 0.34f),
        topLeft = Offset(size.width * 0.07f, size.height * 0.12f),
        size = Size(size.width * 0.52f, size.height * 0.30f),
        cornerRadius = CornerRadius(size.height * 0.16f)
    )
}

/** White halftone dots over magenta: the selected comic-panel cell. */
fun Modifier.comicDots(): Modifier = this.drawBehind {
    val dot = Color.White.copy(alpha = 0.30f)
    val step = 6.dp.toPx()
    val r = 0.9.dp.toPx()
    var x = step / 2
    while (x < size.width) {
        var y = step / 2
        while (y < size.height) {
            drawCircle(dot, radius = r, center = Offset(x, y))
            y += step
        }
        x += step
    }
}

/** Yellow/ink hazard stripe progress bar: the baseline POP signature, kept. */
@Composable
fun HazardBar(progress: Float, modifier: Modifier = Modifier) {
    val stripeYellow = PopYellow
    val stripeInk = PopInk
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(CircleShape)
            .background(CreamCard)
            .border(2.dp, PopInk, CircleShape)
    ) {
        Canvas(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
        ) {
            drawRect(stripeYellow)
            val step = 9.dp.toPx()
            var x = -size.height
            while (x < size.width + size.height) {
                drawLine(
                    stripeInk,
                    start = Offset(x, size.height),
                    end = Offset(x + size.height, 0f),
                    strokeWidth = 3.dp.toPx()
                )
                x += step
            }
        }
    }
}

/** Ink-ringed pill badge with a star: quiet replacement of the starburst sticker. */
@Composable
fun StickerBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = PopYellow,
    rotate: Float = -2f
) {
    Box(
        modifier = modifier
            .graphicsLayer { rotationZ = rotate }
            .clip(CircleShape)
            .background(CreamCard)
            .border(2.dp, PopInk, CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("★", color = color, fontSize = 10.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(4.dp))
            Text(text, color = PopInk, fontSize = 10.sp, fontWeight = FontWeight.Black)
        }
    }
}

/** Companion avatar: ink ring + cream ground + one small star, no burst. */
@Composable
fun PopFace(size: Dp, modifier: Modifier = Modifier, burstColor: Color = PopYellow) {
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(R.drawable.mascot_avatar),
            contentDescription = "TaskWork 知性猫耳搭档",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(CreamCard)
                .border(2.5.dp, PopInk, CircleShape)
        )
        val starInk = PopInk
        Canvas(Modifier.align(Alignment.BottomEnd).size(size * 0.30f)) {
            val p = Path()
            val w = this.size.width
            val h = this.size.height
            val m = min(w, h)
            val cx = w / 2
            val cy = h / 2
            for (i in 0 until 8) {
                val r = if (i % 2 == 0) m / 2 else m * 0.20f
                val a = -Math.PI / 2 + i * Math.PI / 4
                val x = cx + (r * cos(a)).toFloat()
                val y = cy + (r * sin(a)).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            drawPath(p, burstColor)
            drawPath(p, starInk, style = Stroke(width = 1.2.dp.toPx()))
        }
    }
}

/** Candy-glaze capsule primary button. */
@Composable
fun PopButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    bg: Color = PopPink,
    fg: Color = Color.White
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(CircleShape)
            .background(bg)
            .candyGloss()
            .border(2.dp, PopInk, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Black)
    }
}

/** Duty ticket: yellow stub with vertical status text + perforation + body (K signature). */
@Composable
fun PopTicket(
    stubText: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    stubColor: Color = PopYellow,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val perfInk = PopInk
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(shape)
                .background(CreamCard)
                .border(2.dp, PopInk, shape)
                .then(
                    if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick)
                    else Modifier
                )
        ) {
            Box(
                modifier = Modifier.width(52.dp).fillMaxHeight().background(stubColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stubText.map { it }.joinToString("\n"),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = PopShadow,
                    textAlign = TextAlign.Center
                )
            }
            Canvas(Modifier.width(3.dp).fillMaxHeight()) {
                drawLine(
                    perfInk,
                    start = Offset(size.width / 2, 0f),
                    end = Offset(size.width / 2, size.height),
                    strokeWidth = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(6.dp.toPx(), 5.dp.toPx())
                    )
                )
            }
            Column(
                modifier = Modifier.weight(1f).padding(12.dp),
                content = content
            )
        }
    }
}

/** Red double-ring rubber stamp, rotated, semi-transparent ink. */
@Composable
fun RubberStamp(text: String, modifier: Modifier = Modifier, color: Color = CoralRed, rotate: Float = -14f) {
    Box(
        modifier = modifier
            .size(64.dp)
            .graphicsLayer { rotationZ = rotate; alpha = 0.88f },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(color, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(width = 2.dp.toPx()))
            drawCircle(color, radius = size.minDimension / 2 - 5.dp.toPx(), style = Stroke(width = 1.2.dp.toPx()))
        }
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Black)
    }
}

/** Deterministic barcode strip for the duty ticket. */
@Composable
fun BarcodeStrip(modifier: Modifier = Modifier) {
    val ink = PopInk
    Canvas(modifier = modifier.fillMaxWidth().height(14.dp)) {
        var x = 0f
        var i = 0
        while (x < size.width) {
            val w = if (i % 3 == 0) 3.dp.toPx() else if (i % 3 == 1) 1.5.dp.toPx() else 2.2.dp.toPx()
            drawRect(ink, topLeft = Offset(x, 0f), size = Size(w, size.height))
            x += w + 2.dp.toPx()
            i++
        }
    }
}

/** Comic glyph tab icons: 0 starburst, 1 speech bubble, 2 gear. */
@Composable
fun PopGlyph(kind: Int, tint: Color, modifier: Modifier = Modifier) {
    val glyphInk = PopInk
    val glyphCard = CreamCard
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val m = min(w, h)
        when (kind) {
            0 -> {
                val p = Path()
                val cx = w / 2
                val cy = h / 2
                for (i in 0 until 16) {
                    val r = if (i % 2 == 0) m / 2 else m * 0.24f
                    val a = -Math.PI / 2 + i * Math.PI / 8
                    val x = cx + (r * cos(a)).toFloat()
                    val y = cy + (r * sin(a)).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                drawPath(p, tint)
            }
            1 -> {
                val p = Path()
                p.addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        androidx.compose.ui.geometry.Rect(w * 0.08f, h * 0.14f, w * 0.92f, h * 0.68f),
                        CornerRadius(4.dp.toPx())
                    )
                )
                p.moveTo(w * 0.3f, h * 0.66f)
                p.lineTo(w * 0.26f, h * 0.9f)
                p.lineTo(w * 0.5f, h * 0.66f)
                p.close()
                drawPath(p, tint)
            }
            else -> {
                val cx = w / 2
                val cy = h / 2
                for (i in 0 until 8) {
                    val a = i * Math.PI / 4
                    val tx = cx + (m * 0.36f * cos(a)).toFloat()
                    val ty = cy + (m * 0.36f * sin(a)).toFloat()
                    drawCircle(tint, radius = m * 0.11f, center = Offset(tx, ty))
                }
                drawCircle(tint, radius = m * 0.3f, center = Offset(cx, cy))
                drawCircle(glyphCard, radius = m * 0.12f, center = Offset(cx, cy))
            }
        }
    }
}

/** Seven-day duty streak stars. */
@Composable
fun StreakStars(
    filled: Int,
    modifier: Modifier = Modifier,
    total: Int = 7,
    starSize: Dp = 18.dp,
    gap: Dp = 6.dp
) {
    val starOn = PopYellow
    val starInk = PopInk
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        repeat(total) { idx ->
            Canvas(Modifier.size(starSize)) {
                val p = Path()
                val cx = size.width / 2
                val cy = size.height / 2
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) size.minDimension / 2 else size.minDimension * 0.22f
                    val a = -Math.PI / 2 + i * Math.PI / 5
                    val x = cx + (r * cos(a)).toFloat()
                    val y = cy + (r * sin(a)).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                val on = idx < filled
                drawPath(p, if (on) starOn else Color(0xFFE4DCC8))
                if (on) drawPath(p, starInk, style = Stroke(width = 1.dp.toPx()))
            }
            if (idx < total - 1) Spacer(Modifier.width(gap))
        }
    }
}

/** Polaroid duty-log cell: white frame, magenta halftone photo, cyan tape, slight tilt. */
@Composable
fun LogCell(
    time: String,
    title: String,
    modifier: Modifier = Modifier,
    tilt: Float = -1.6f,
    onClick: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(4.dp)
    Box(modifier = modifier.graphicsLayer { rotationZ = tilt }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color.White)
                .border(2.dp, PopShadow, shape)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClickLabel = "查看任务详情",
                            onClick = onClick
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(6.dp)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(PopPink)
                    .comicDots()
                    .border(1.5.dp, PopShadow)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                title,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                color = PopShadow,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "$time · 已完成",
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = PopShadow.copy(alpha = 0.62f),
                maxLines = 1
            )
        }
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-6).dp)
                .graphicsLayer { rotationZ = 2f }
                .width(46.dp)
                .height(12.dp)
                .background(PopCyan.copy(alpha = 0.75f))
        )
        if (onDelete != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(CoralRed)
                    .semantics { contentDescription = "删除值班记录" }
                    .clickable(
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClickLabel = "删除值班记录"
                    ) { onDelete() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/** Yellow/ink hazard stripes fill: kept for legacy primary edges. */
fun Modifier.hazardStripes(): Modifier = this.drawBehind {
    drawRect(Color(0xFFF8D838))
    val ink = Color(0xFF141216)
    val step = 9.dp.toPx()
    var x = -size.height
    while (x < size.width + size.height) {
        drawLine(ink, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 3.dp.toPx())
        x += step
    }
}

/** Candy-glaze capsule CTA (was peeled sticker): gloss carries the emphasis now. */
@Composable
fun PopStickerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    bg: Color = PopPink,
    fg: Color = Color.White,
    rotate: Float = 0f
) {
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(bg)
            .candyGloss()
            .border(2.dp, PopInk, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("★", color = fg, fontSize = 12.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(6.dp))
            Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }
    }
}

/** Candy-glaze circular send / stop fab: no starburst backing. */
@Composable
fun PopSendFab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    kind: Int = 0
) {
    val base = if (kind == 1) CoralRed else PopPink
    val body = if (enabled) base else Color(0xFFC9C3B4)
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(body)
            .candyGloss()
            .border(2.dp, PopInk, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (kind == 1) Icons.Default.Stop else Icons.AutoMirrored.Filled.Send,
            contentDescription = if (kind == 1) "停止生成" else "发送",
            tint = if (enabled) Color.White else InkSecondary.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Rubber-stamp chip: dashed role-color outline, no ground, no shadow. */
@Composable
fun PopChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null
) {
    val role = if (selected) PopPink else InkSecondary
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) PopPink.copy(alpha = 0.10f) else Color.Transparent)
            .drawBehind {
                drawRoundRect(
                    role.copy(alpha = if (selected) 0.95f else 0.60f),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(
                        width = 1.6.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.5.dp.toPx()))
                    )
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides role) { leadingIcon() }
            Spacer(Modifier.width(6.dp))
        }
        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)) {
            CompositionLocalProvider(LocalContentColor provides role) { label() }
        }
    }
}

/** Washi tape paper tag: torn edges, translucent tape, alternating tilt, no ink frame. */
@Composable
fun WashiTag(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    tilt: Float = -1.4f
) {
    Box(modifier = modifier.graphicsLayer { rotationZ = tilt }) {
        Row(
            modifier = Modifier
                .heightIn(min = 38.dp)
                .clip(WashiShape)
                .background(Color(0xFFFFFDF7))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides PopPink) { leadingIcon() }
                Spacer(Modifier.width(6.dp))
            }
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)) {
                CompositionLocalProvider(LocalContentColor provides PopShadow) { label() }
            }
        }
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-5).dp)
                .graphicsLayer { rotationZ = -2f }
                .width(34.dp)
                .height(10.dp)
                .background(PopCyan.copy(alpha = 0.70f))
        )
    }
}

/** Folder tab: trapezoid tongue, selected = yellow ground. */
@Composable
fun FolderTab(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) PopYellow else CreamCard
    val tabInk = if (selected) PopShadow else PopInk
    Box(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(FolderTabShape)
            .background(bg)
            .drawBehind {
                val p = Path()
                val w = size.width
                val h = size.height
                p.moveTo(0f, h)
                p.lineTo(0f, h * 0.34f)
                p.lineTo(w * 0.16f, h * 0.34f)
                p.lineTo(w * 0.26f, 0f)
                p.lineTo(w * 0.74f, 0f)
                p.lineTo(w * 0.84f, h * 0.34f)
                p.lineTo(w, h * 0.34f)
                p.lineTo(w, h)
                drawPath(p, tabInk, style = Stroke(width = 1.8.dp.toPx()))
            }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = tabInk,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.Bold
        )
    }
}
