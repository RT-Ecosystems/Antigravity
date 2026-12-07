package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.EngineStatus
import com.example.ui.theme.LocalAntigravityColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stage 1: Animated Splash & Engine Boot Screen.
 * Renders a smooth Canvas circular orbital ring loader with a minimal monochrome emblem
 * and streams live ARM64 proot boot status from EngineStateBus.
 */
@Composable
fun SplashBootScreen(
    engineStatus: EngineStatus,
    modifier: Modifier = Modifier
) {
    val extColors = LocalAntigravityColors.current
    val infiniteTransition = rememberInfiniteTransition(label = "splash_orbital")

    val primaryOrbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "primary_orbit"
    )

    val secondaryOrbitAngle by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "secondary_orbit"
    )

    val emblemPulse by infiniteTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "emblem_pulse"
    )

    val statusText = when (engineStatus) {
        is EngineStatus.Stopped -> stringResource(R.string.splash_init_linux)
        is EngineStatus.Bootstrapping -> engineStatus.stage
        is EngineStatus.Booting -> stringResource(R.string.splash_starting_engine)
        is EngineStatus.Ready -> stringResource(R.string.splash_engine_ready)
        is EngineStatus.Error -> stringResource(R.string.splash_continuing_setup)
    }

    val subCaption = when (engineStatus) {
        is EngineStatus.Bootstrapping -> "${(engineStatus.progress * 100).toInt()}% · arm64-v8a"
        is EngineStatus.Booting -> "127.0.0.1:${engineStatus.port}"
        is EngineStatus.Ready -> "127.0.0.1:${engineStatus.port}"
        else -> "arm64-v8a · proot"
    }

    val hairlineColor = extColors.hairline
    val accentColor = extColors.accent
    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("splash_boot_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            // Smooth Canvas orbital ring loader + minimal monochrome center emblem
            Canvas(
                modifier = Modifier
                    .size(132.dp)
                    .testTag("splash_orbital_canvas")
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerRadius = size.minDimension * 0.45f
                val innerRadius = size.minDimension * 0.34f

                // Outer hairline orbital track
                drawCircle(
                    color = hairlineColor,
                    radius = outerRadius,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx())
                )

                // Inner ultra-subtle track
                drawCircle(
                    color = hairlineColor.copy(alpha = 0.55f),
                    radius = innerRadius,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                // Primary rotating crisp white sweep arc
                drawArc(
                    color = primaryColor.copy(alpha = 0.92f),
                    startAngle = primaryOrbitAngle,
                    sweepAngle = 78f,
                    useCenter = false,
                    topLeft = Offset(center.x - outerRadius, center.y - outerRadius),
                    size = Size(outerRadius * 2f, outerRadius * 2f),
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                )

                // Counter-rotating subtle ice-blue inner arc
                drawArc(
                    color = accentColor.copy(alpha = 0.72f),
                    startAngle = secondaryOrbitAngle,
                    sweepAngle = 56f,
                    useCenter = false,
                    topLeft = Offset(center.x - innerRadius, center.y - innerRadius),
                    size = Size(innerRadius * 2f, innerRadius * 2f),
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                )

                // Subtle ice-blue orbital dot tracking the outer ring tip
                val tipRadians = ((primaryOrbitAngle + 78f) * PI / 180.0)
                val dotCenter = Offset(
                    x = center.x + (outerRadius * cos(tipRadians)).toFloat(),
                    y = center.y + (outerRadius * sin(tipRadians)).toFloat()
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.25f),
                    radius = 5.5.dp.toPx(),
                    center = dotCenter
                )
                drawCircle(
                    color = accentColor,
                    radius = 2.2.dp.toPx(),
                    center = dotCenter
                )

                // Minimal monochrome Antigravity emblem centered inside the rings
                drawMonochromeEmblem(
                    center = center,
                    emblemSize = size.minDimension * 0.24f,
                    color = primaryColor.copy(alpha = emblemPulse)
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            AnimatedContent(
                targetState = statusText,
                transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(200)) },
                label = "boot_status_text"
            ) { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("splash_status_text")
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = subCaption,
                style = MaterialTheme.typography.labelSmall,
                color = extColors.textMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Shared minimal monochrome Antigravity prism-chevron + cursor underscore emblem.
 */
internal fun DrawScope.drawMonochromeEmblem(
    center: Offset,
    emblemSize: Float,
    color: Color
) {
    val half = emblemSize / 2f
    val strokePx = (emblemSize * 0.095f).coerceAtLeast(1.8.dp.toPx())

    val chevron = Path().apply {
        moveTo(center.x - half * 0.72f, center.y + half * 0.34f)
        lineTo(center.x, center.y - half * 0.74f)
        lineTo(center.x + half * 0.72f, center.y + half * 0.34f)
    }
    drawPath(
        path = chevron,
        color = color,
        style = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )

    // Minimal terminal underscore cursor beneath the prism apex
    drawLine(
        color = color.copy(alpha = 0.85f),
        start = Offset(center.x - half * 0.36f, center.y + half * 0.74f),
        end = Offset(center.x + half * 0.36f, center.y + half * 0.74f),
        strokeWidth = strokePx,
        cap = StrokeCap.Round
    )
}
