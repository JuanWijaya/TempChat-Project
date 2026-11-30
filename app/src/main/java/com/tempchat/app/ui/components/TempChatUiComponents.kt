package com.tempchat.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tempchat.app.R
import com.tempchat.app.ui.theme.TempChatThemeTokens
import kotlin.math.cos
import kotlin.math.sin

/**
 * Airy pastel ambient backdrop shared across TempChat screens.
 */
@Composable
fun TempChatBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val baseBg = MaterialTheme.colorScheme.background
    val extended = TempChatThemeTokens.extended

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radiusPrimary = size.maxDimension * 0.62f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        extended.ambientPeach.copy(alpha = 0.72f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.14f, size.height * 0.24f),
                    radius = radiusPrimary,
                ),
                center = Offset(size.width * 0.14f, size.height * 0.24f),
                radius = radiusPrimary,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        extended.ambientLavender.copy(alpha = 0.78f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.68f),
                    radius = radiusPrimary,
                ),
                center = Offset(size.width * 0.88f, size.height * 0.68f),
                radius = radiusPrimary,
            )
        }
        content()
    }
}

@Composable
fun CircleIconButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
    enabled: Boolean = true,
    size: Dp = 44.dp,
    icon: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 2.dp,
        modifier = modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Box(contentAlignment = Alignment.Center) {
            icon()
        }
    }
}

@Composable
fun TopNavigationHeader(
    title: String,
    subtitle: String? = null,
    onBackClick: (() -> Unit)? = null,
    backDescription: String = "Kembali",
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (onBackClick != null) {
            CircleIconButton(
                contentDescription = backDescription,
                onClick = onBackClick,
            ) {
                BackArrowGlyph(color = MaterialTheme.colorScheme.onSurface)
            }
        } else {
            Spacer(modifier = Modifier.width(44.dp))
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        if (trailingContent != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                content = trailingContent,
            )
        } else {
            Spacer(modifier = Modifier.width(44.dp))
        }
    }
}

@Composable
fun VoiceWaveformBars(
    progress: Float,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
) {
    val heights = WAVEFORM_WEIGHTS
    val clampedProgress = progress.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .height(26.dp)
            .fillMaxWidth(),
    ) {
        val barCount = heights.size
        val step = size.width / barCount
        val barWidth = (step * 0.52f).coerceIn(2.dp.toPx(), 4.dp.toPx())
        val activeCutoff = (barCount * clampedProgress)

        for (i in 0 until barCount) {
            val fraction = heights[i]
            val barHeight = (size.height * fraction).coerceAtLeast(4.dp.toPx())
            val top = (size.height - barHeight) / 2f
            val left = i * step + (step - barWidth) / 2f
            val barColor = if (i < activeCutoff) activeColor else inactiveColor
            drawRoundRect(
                color = barColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
fun BackArrowGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val stroke = 2.dp.toPx()
        drawLine(
            color = color,
            start = Offset(size.width * 0.78f, size.height * 0.5f),
            end = Offset(size.width * 0.24f, size.height * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        val path = Path().apply {
            moveTo(size.width * 0.46f, size.height * 0.26f)
            lineTo(size.width * 0.22f, size.height * 0.5f)
            lineTo(size.width * 0.46f, size.height * 0.74f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun ForwardArrowGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val stroke = 1.9.dp.toPx()
        drawLine(
            color = color,
            start = Offset(size.width * 0.2f, size.height * 0.5f),
            end = Offset(size.width * 0.78f, size.height * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        val path = Path().apply {
            moveTo(size.width * 0.56f, size.height * 0.26f)
            lineTo(size.width * 0.80f, size.height * 0.5f)
            lineTo(size.width * 0.56f, size.height * 0.74f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun PlusGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val stroke = 2.dp.toPx()
        drawLine(
            color = color,
            start = Offset(size.width * 0.5f, size.height * 0.2f),
            end = Offset(size.width * 0.5f, size.height * 0.8f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.2f, size.height * 0.5f),
            end = Offset(size.width * 0.8f, size.height * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun MicGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val stroke = 1.9.dp.toPx()
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.36f, h * 0.14f),
            size = Size(w * 0.28f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = Stroke(width = stroke),
        )
        val arcPath = Path().apply {
            moveTo(w * 0.24f, h * 0.48f)
            cubicTo(w * 0.24f, h * 0.74f, w * 0.76f, h * 0.74f, w * 0.76f, h * 0.48f)
        }
        drawPath(
            path = arcPath,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.68f),
            end = Offset(w * 0.5f, h * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.36f, h * 0.86f),
            end = Offset(w * 0.64f, h * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun SendGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(19.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.22f)
            lineTo(w * 0.86f, h * 0.5f)
            lineTo(w * 0.16f, h * 0.78f)
            lineTo(w * 0.30f, h * 0.54f)
            lineTo(w * 0.62f, h * 0.5f)
            lineTo(w * 0.30f, h * 0.46f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
fun PlayGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.26f, h * 0.18f)
            lineTo(w * 0.82f, h * 0.5f)
            lineTo(w * 0.26f, h * 0.82f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
fun PauseGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val barW = w * 0.22f
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.22f, h * 0.2f),
            size = Size(barW, h * 0.6f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.56f, h * 0.2f),
            size = Size(barW, h * 0.6f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )
    }
}

@Composable
fun BluetoothGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.9.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.28f, h * 0.32f)
            lineTo(w * 0.72f, h * 0.68f)
            lineTo(w * 0.50f, h * 0.86f)
            lineTo(w * 0.50f, h * 0.14f)
            lineTo(w * 0.72f, h * 0.32f)
            lineTo(w * 0.28f, h * 0.68f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun ShieldGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.14f)
            lineTo(w * 0.82f, h * 0.26f)
            lineTo(w * 0.82f, h * 0.52f)
            cubicTo(w * 0.82f, h * 0.72f, w * 0.66f, h * 0.82f, w * 0.5f, h * 0.88f)
            cubicTo(w * 0.34f, h * 0.82f, w * 0.18f, h * 0.72f, w * 0.18f, h * 0.52f)
            lineTo(w * 0.18f, h * 0.26f)
            close()
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun CameraGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.14f, h * 0.28f),
            size = Size(w * 0.72f, h * 0.52f),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            style = Stroke(width = stroke),
        )
        drawCircle(
            color = color,
            radius = w * 0.15f,
            center = Offset(w * 0.5f, h * 0.54f),
            style = Stroke(width = stroke),
        )
        drawLine(
            color = color,
            start = Offset(w * 0.36f, h * 0.28f),
            end = Offset(w * 0.42f, h * 0.18f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.58f, h * 0.18f),
            end = Offset(w * 0.64f, h * 0.28f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.42f, h * 0.18f),
            end = Offset(w * 0.58f, h * 0.18f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun FileGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.26f, h * 0.14f)
            lineTo(w * 0.58f, h * 0.14f)
            lineTo(w * 0.76f, h * 0.32f)
            lineTo(w * 0.76f, h * 0.86f)
            lineTo(w * 0.26f, h * 0.86f)
            close()
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        drawLine(
            color = color,
            start = Offset(w * 0.38f, h * 0.52f),
            end = Offset(w * 0.64f, h * 0.52f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.38f, h * 0.68f),
            end = Offset(w * 0.58f, h * 0.68f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun SmileGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        drawCircle(
            color = color,
            radius = w * 0.40f,
            center = Offset(w * 0.5f, h * 0.5f),
            style = Stroke(width = stroke),
        )
        drawCircle(
            color = color,
            radius = w * 0.05f,
            center = Offset(w * 0.38f, h * 0.42f),
        )
        drawCircle(
            color = color,
            radius = w * 0.05f,
            center = Offset(w * 0.62f, h * 0.42f),
        )
        val smilePath = Path().apply {
            moveTo(w * 0.33f, h * 0.58f)
            quadraticTo(w * 0.5f, h * 0.74f, w * 0.67f, h * 0.58f)
        }
        drawPath(
            path = smilePath,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun GalleryGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.14f, h * 0.16f),
            size = Size(w * 0.72f, h * 0.68f),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            style = Stroke(width = stroke),
        )
        drawCircle(
            color = color,
            radius = w * 0.07f,
            center = Offset(w * 0.34f, h * 0.36f),
        )
        val mountains = Path().apply {
            moveTo(w * 0.18f, h * 0.72f)
            lineTo(w * 0.42f, h * 0.46f)
            lineTo(w * 0.60f, h * 0.64f)
            lineTo(w * 0.70f, h * 0.54f)
            lineTo(w * 0.82f, h * 0.72f)
        }
        drawPath(
            path = mountains,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun ContactGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        drawCircle(
            color = color,
            radius = w * 0.20f,
            center = Offset(w * 0.5f, h * 0.34f),
            style = Stroke(width = stroke),
        )
        val shoulders = Path().apply {
            moveTo(w * 0.22f, h * 0.82f)
            quadraticTo(w * 0.26f, h * 0.58f, w * 0.5f, h * 0.58f)
            quadraticTo(w * 0.74f, h * 0.58f, w * 0.78f, h * 0.82f)
        }
        drawPath(
            path = shoulders,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun AudioGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        drawCircle(
            color = color,
            radius = w * 0.10f,
            center = Offset(w * 0.34f, h * 0.72f),
        )
        drawCircle(
            color = color,
            radius = w * 0.10f,
            center = Offset(w * 0.70f, h * 0.62f),
        )
        drawLine(
            color = color,
            start = Offset(w * 0.42f, h * 0.72f),
            end = Offset(w * 0.42f, h * 0.26f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.78f, h * 0.62f),
            end = Offset(w * 0.78f, h * 0.16f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.42f, h * 0.26f),
            end = Offset(w * 0.78f, h * 0.16f),
            strokeWidth = stroke * 1.8f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun ThemeToggleButton(
    isDarkTheme: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(
        if (isDarkTheme) R.string.action_toggle_theme_light else R.string.action_toggle_theme_dark
    )
    CircleIconButton(
        contentDescription = label,
        onClick = onToggle,
        modifier = modifier,
    ) {
        if (isDarkTheme) {
            SunGlyph(color = MaterialTheme.colorScheme.primary)
        } else {
            MoonGlyph(color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun TempChatAppLogo(
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(15.dp),
        color = Color(0xFF6B4CE6),
        shadowElevation = 4.dp,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            // Back lavender bubble
            drawRoundRect(
                color = Color(0xFFD8CEFF),
                topLeft = Offset(w * 0.36f, h * 0.22f),
                size = Size(w * 0.44f, h * 0.34f),
                cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            )
            // Front crisp white chat bubble with tail
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(w * 0.20f, h * 0.34f),
                size = Size(w * 0.48f, h * 0.38f),
                cornerRadius = CornerRadius(w * 0.13f, w * 0.13f),
            )
            val tail = Path().apply {
                moveTo(w * 0.30f, h * 0.70f)
                lineTo(w * 0.26f, h * 0.82f)
                lineTo(w * 0.42f, h * 0.70f)
                close()
            }
            drawPath(path = tail, color = Color.White)
        }
    }
}

@Composable
fun SunGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val stroke = 1.8.dp.toPx()
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val innerR = size.minDimension * 0.20f
        drawCircle(
            color = color,
            radius = innerR,
            center = center,
            style = Stroke(width = stroke),
        )
        val rayStart = size.minDimension * 0.31f
        val rayEnd = size.minDimension * 0.41f
        for (i in 0 until 8) {
            val angle = Math.toRadians(i * 45.0)
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            drawLine(
                color = color,
                start = Offset(center.x + dx * rayStart, center.y + dy * rayStart),
                end = Offset(center.x + dx * rayEnd, center.y + dy * rayEnd),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun MoonGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(19.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.56f, h * 0.16f)
            cubicTo(w * 0.30f, h * 0.18f, w * 0.18f, h * 0.42f, w * 0.22f, h * 0.62f)
            cubicTo(w * 0.26f, h * 0.80f, w * 0.46f, h * 0.88f, w * 0.66f, h * 0.82f)
            cubicTo(w * 0.76f, h * 0.79f, w * 0.82f, h * 0.72f, w * 0.84f, h * 0.66f)
            cubicTo(w * 0.64f, h * 0.72f, w * 0.46f, h * 0.58f, w * 0.46f, h * 0.38f)
            cubicTo(w * 0.46f, h * 0.28f, w * 0.50f, h * 0.21f, w * 0.56f, h * 0.16f)
            close()
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun GroupGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        // Primary front user head + shoulders
        drawCircle(
            color = color,
            radius = w * 0.14f,
            center = Offset(w * 0.38f, h * 0.34f),
            style = Stroke(width = stroke),
        )
        val frontBody = Path().apply {
            moveTo(w * 0.14f, h * 0.80f)
            cubicTo(w * 0.14f, h * 0.58f, w * 0.62f, h * 0.58f, w * 0.62f, h * 0.80f)
        }
        drawPath(
            path = frontBody,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        // Secondary user head + shoulder arc
        drawCircle(
            color = color,
            radius = w * 0.11f,
            center = Offset(w * 0.68f, h * 0.38f),
            style = Stroke(width = stroke),
        )
        val backBody = Path().apply {
            moveTo(w * 0.62f, h * 0.58f)
            cubicTo(w * 0.78f, h * 0.58f, w * 0.88f, h * 0.66f, w * 0.88f, h * 0.80f)
        }
        drawPath(
            path = backBody,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

private val WAVEFORM_WEIGHTS = floatArrayOf(
    0.26f, 0.42f, 0.65f, 0.88f, 0.52f, 0.94f,
    0.72f, 0.38f, 0.80f, 0.96f, 0.60f, 0.44f,
    0.75f, 0.88f, 0.50f, 0.34f, 0.68f, 0.82f,
    0.45f, 0.62f, 0.35f, 0.50f, 0.28f, 0.22f,
)
