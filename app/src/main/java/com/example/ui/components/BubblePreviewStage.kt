package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.AppStrings
import com.example.core.BubbleSettings
import com.example.core.CustomIconStorage
import kotlin.math.roundToInt

/**
 * Interactive preview stage showing how the floating bubble hovers over an active keyboard & chat box.
 * Users can actually drag the bubble freely inside the stage to preview size, opacity, color, and icon!
 */
@Composable
fun BubblePreviewStage(
    settings: BubbleSettings,
    strings: AppStrings,
    modifier: Modifier = Modifier,
    showThemeToggle: Boolean = true,
) {
    var darkBackdrop by remember { mutableStateOf(true) }
    val customBitmap = remember(settings.customIconPath) {
        CustomIconStorage.loadBitmap(settings.customIconPath)
    }

    val backdropColor = if (darkBackdrop) Color(0xFF10191C) else Color(0xFFEAF0F4)
    val cardColor = if (darkBackdrop) Color(0xFF1A282D) else Color.White
    val keyBgColor = if (darkBackdrop) Color(0xFF233339) else Color(0xFFDCE5EB)
    val mutedText = if (darkBackdrop) Color(0xFF9EB4BA) else Color(0xFF4F6469)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenWith,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = strings.previewStageTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (showThemeToggle) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = !darkBackdrop,
                            onClick = { darkBackdrop = false },
                            label = { Text(strings.previewBgLight, style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(Icons.Rounded.LightMode, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            modifier = Modifier.testTag("preview_bg_light"),
                        )
                        FilterChip(
                            selected = darkBackdrop,
                            onClick = { darkBackdrop = true },
                            label = { Text(strings.previewBgDark, style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DarkMode, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            modifier = Modifier.testTag("preview_bg_dark"),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(backdropColor)
                    .border(1.dp, if (darkBackdrop) Color(0xFF283A40) else Color(0xFFD1DDE4), RoundedCornerShape(18.dp)),
            ) {
                val density = LocalDensity.current
                val maxWpx = with(density) { maxWidth.toPx() }
                val maxHpx = with(density) { maxHeight.toPx() }
                val bubblePx = with(density) { settings.bubbleSizeDp.dp.toPx() }

                var offsetX by remember(maxWpx, bubblePx) {
                    mutableFloatStateOf((maxWpx - bubblePx - 28f).coerceAtLeast(16f))
                }
                var offsetY by remember(maxHpx, bubblePx) {
                    mutableFloatStateOf((maxHpx * 0.30f).coerceAtLeast(16f))
                }

                // Simulated app header + message input box + subtle wireframe keyboard
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.66f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(cardColor)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = strings.simulatedKeyboardLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Simulated text box
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(cardColor)
                                .border(1.dp, if (darkBackdrop) Color(0xFF2D434A) else Color(0xFFD8E3E8), RoundedCornerShape(16.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = strings.simulatedInputPlaceholder,
                                style = MaterialTheme.typography.bodySmall,
                                color = mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // Stylized mini keyboard silhouette to emphasize hovering ABOVE keyboards
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (darkBackdrop) Color(0xFF142024) else Color(0xFFD0DBE2))
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val rowCounts = listOf(10, 9, 7)
                        rowCounts.forEach { count ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            ) {
                                repeat(count) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(17.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(keyBgColor),
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(17.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(keyBgColor),
                            )
                            Box(
                                modifier = Modifier
                                    .weight(4f)
                                    .height(17.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(keyBgColor),
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(17.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(settings.bubbleColor.primaryColor.copy(alpha = 0.65f)),
                            )
                        }
                    }
                }

                // Optional mini live pill preview next to the bubble
                val pulseTransition = rememberInfiniteTransition(label = "bubble_pulse")
                val pulseScale by pulseTransition.animateFloat(
                    initialValue = 1.0f,
                    targetValue = 1.18f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1400),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "pulse_scale",
                )

                val clampedX = offsetX.coerceIn(0f, (maxWpx - bubblePx).coerceAtLeast(0f))
                val clampedY = offsetY.coerceIn(0f, (maxHpx - bubblePx).coerceAtLeast(0f))

                // Draggable floating bubble preview
                Box(
                    modifier = Modifier
                        .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                        .size(settings.bubbleSizeDp.dp)
                        .testTag("preview_draggable_bubble")
                        .pointerInput(maxWpx, maxHpx, bubblePx, settings.snapToEdge) {
                            detectDragGestures(
                                onDragEnd = {
                                    if (settings.snapToEdge) {
                                        val center = clampedX + bubblePx / 2f
                                        offsetX = if (center < maxWpx / 2f) {
                                            12f
                                        } else {
                                            (maxWpx - bubblePx - 12f).coerceAtLeast(0f)
                                        }
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    offsetX = (offsetX + dragAmount.x).coerceIn(0f, (maxWpx - bubblePx).coerceAtLeast(0f))
                                    offsetY = (offsetY + dragAmount.y).coerceIn(0f, (maxHpx - bubblePx).coerceAtLeast(0f))
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Soft ambient pulse ring
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(pulseScale)
                            .alpha(0.24f * settings.bubbleOpacity)
                            .clip(CircleShape)
                            .background(settings.bubbleColor.accentColor),
                    )

                    // Bubble circle
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(settings.bubbleOpacity)
                            .shadow(8.dp, CircleShape)
                            .clip(CircleShape)
                            .background(settings.bubbleColor.primaryColor)
                            .border(2.dp, settings.bubbleColor.ringColor, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (customBitmap != null) {
                            Image(
                                bitmap = customBitmap.asImageBitmap(),
                                contentDescription = "Custom bubble icon preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = settings.iconStyle.vector,
                                contentDescription = "Bubble icon preview",
                                tint = Color.White,
                                modifier = Modifier.size((settings.bubbleSizeDp * 0.48f).dp),
                            )
                        }
                    }

                    // Corner language badge
                    if (settings.showLanguageBadge) {
                        val isTiny = settings.bubbleSizeDp < 38f
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = if (isTiny) 5.dp else 3.dp, y = if (isTiny) 4.dp else 2.dp)
                                .alpha(settings.bubbleOpacity.coerceAtLeast(0.55f))
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF102024))
                                .border(1.dp, Color.White, RoundedCornerShape(8.dp))
                                .padding(horizontal = if (isTiny) 3.dp else 4.dp, vertical = if (isTiny) 0.dp else 1.dp),
                        ) {
                            Text(
                                text = settings.speechLocale.shortBadge,
                                color = Color.White,
                                fontSize = if (isTiny) 7.sp else 9.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                // Live transcript pill badge preview
                androidx.compose.animation.AnimatedVisibility(
                    visible = settings.showTranscriptPill,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xCC112023))
                            .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(14.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = Color(0xFF26A69A),
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "${settings.bubbleSizeDp.toInt()}dp · ${(settings.bubbleOpacity * 100).toInt()}%",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
