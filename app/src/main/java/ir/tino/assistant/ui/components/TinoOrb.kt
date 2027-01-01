package ir.tino.assistant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ir.tino.assistant.assistant.AssistantStatus
import ir.tino.assistant.ui.theme.LocalIsDark
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TinoOrb(
    status: AssistantStatus,
    amplitude: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val isDark = LocalIsDark.current
    val infiniteTransition = rememberInfiniteTransition(label = "tino_orb")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rotation"
    )
    val active = status == AssistantStatus.LISTENING ||
        status == AssistantStatus.SPEAKING ||
        status == AssistantStatus.PROCESSING
    val animatedAmplitude by animateFloatAsState(
        targetValue = if (status == AssistantStatus.LISTENING) amplitude.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "orb_amplitude"
    )

    val orbColor = when (status) {
        AssistantStatus.LISTENING -> colors.primary
        AssistantStatus.STANDBY -> colors.primary
        AssistantStatus.SPEAKING -> colors.secondary
        AssistantStatus.PROCESSING -> colors.tertiary
        AssistantStatus.ERROR -> colors.error
        AssistantStatus.IDLE -> colors.primary
    }
    val glowAlpha = when (status) {
        AssistantStatus.LISTENING -> 0.36f
        AssistantStatus.STANDBY -> 0.22f
        AssistantStatus.SPEAKING -> 0.34f
        AssistantStatus.PROCESSING -> 0.28f
        AssistantStatus.ERROR -> 0.16f
        AssistantStatus.IDLE -> 0.20f
    }
    val scaleBase = when (status) {
        AssistantStatus.STANDBY -> 0.88f
        AssistantStatus.IDLE -> 0.94f
        else -> 0.98f + animatedAmplitude * 0.10f
    }
    val scale = scaleBase * (1f + (pulse - 1f) * if (active) 1.35f else 0.7f)

    val icon = when (status) {
        AssistantStatus.LISTENING -> Icons.Rounded.Mic
        AssistantStatus.STANDBY -> Icons.Rounded.MicNone
        AssistantStatus.SPEAKING -> Icons.Rounded.GraphicEq
        AssistantStatus.PROCESSING -> Icons.Rounded.AutoAwesome
        AssistantStatus.ERROR -> Icons.Rounded.MicOff
        AssistantStatus.IDLE -> Icons.Rounded.Mic
    }
    val iconTint = if (isDark) Color(0xFF041A18) else Color.White
    val description = when (status) {
        AssistantStatus.LISTENING, AssistantStatus.PROCESSING, AssistantStatus.SPEAKING -> "توقف گفتگو با تینو"
        else -> "شروع گفتگو با تینو"
    }
    val clock = rotation / 360f

    Box(
        modifier = modifier
            .size(236.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f

            // Soft outer glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        orbColor.copy(alpha = glowAlpha),
                        orbColor.copy(alpha = glowAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )

            // Static rings
            drawCircle(
                color = orbColor.copy(alpha = 0.22f),
                radius = radius * 0.82f,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )
            drawCircle(
                color = orbColor.copy(alpha = if (active) 0.18f else 0.10f),
                radius = radius * 0.68f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // Rotating arcs while Tino is active
            if (active) {
                val arcRadius = radius * 0.82f
                val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                drawArc(
                    color = orbColor.copy(alpha = 0.65f),
                    startAngle = rotation,
                    sweepAngle = 76f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = orbColor.copy(alpha = 0.35f),
                    startAngle = rotation + 180f,
                    sweepAngle = 52f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Orbiting particles
            for (index in 0 until 3) {
                val direction = if (index == 1) -1f else 1f
                val angle = Math.toRadians(((clock * 360f * direction) + index * 120f).toDouble())
                val rail = radius * 0.91f
                val particleCenter = Offset(
                    x = center.x + cos(angle).toFloat() * rail,
                    y = center.y + sin(angle).toFloat() * rail
                )
                drawCircle(
                    color = orbColor.copy(alpha = if (active) 0.85f else 0.45f),
                    radius = (if (index == 0) 3.6.dp else 2.2.dp).toPx(),
                    center = particleCenter
                )
            }

            // Core sphere
            val coreRadius = radius * 0.46f * scale
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        lerp(orbColor, Color.White, 0.36f),
                        orbColor,
                        lerp(orbColor, Color.Black, 0.34f)
                    ),
                    center = Offset(center.x - coreRadius * 0.32f, center.y - coreRadius * 0.38f),
                    radius = coreRadius * 1.75f
                ),
                radius = coreRadius,
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.24f),
                radius = coreRadius * 0.28f,
                center = Offset(center.x - coreRadius * 0.34f, center.y - coreRadius * 0.42f)
            )
        }

        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(42.dp)
        )
    }
}
