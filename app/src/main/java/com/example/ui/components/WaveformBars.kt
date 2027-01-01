package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun WaveformBars(
    rmsDb: Float,
    isListening: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val weights = listOf(0.45f, 0.78f, 1.0f, 0.68f, 0.92f, 0.55f, 0.84f)
    val normalized = if (isListening) (rmsDb / 10f).coerceIn(0.18f, 1.0f) else 0.14f

    Row(
        modifier = modifier.height(28.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        weights.forEachIndexed { idx, w ->
            val target = if (isListening) {
                (normalized * w + ((idx % 2) * 0.12f)).coerceIn(0.18f, 1f)
            } else {
                0.18f + (idx % 3) * 0.08f
            }
            val animated by animateFloatAsState(
                targetValue = target,
                animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
                label = "wave_$idx",
            )
            Canvas(
                modifier = Modifier
                    .width(4.dp)
                    .height(28.dp),
            ) {
                val barHeight = size.height * animated
                val top = (size.height - barHeight) / 2f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, barHeight),
                    cornerRadius = CornerRadius(size.width / 2f, size.width / 2f),
                )
            }
        }
    }
}
