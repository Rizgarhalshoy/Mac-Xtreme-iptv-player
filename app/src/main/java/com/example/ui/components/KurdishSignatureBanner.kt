package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.VazirmatnFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val DEVELOPER_PROFILE_URL = "https://heylink.me/rizgarkurdish"

private val FlagRed = Color(0xFFED2024)
private val FlagWhite = Color(0xFFFFFFFF)
private val FlagGreen = Color(0xFF278E43)
private val FlagGold = Color(0xFFFEBD11)

private val GlowBlueLight = Color(0xFF38BDF8)
private val GlowBlueCore = Color(0xFF3B82F6)
private val GlowBlueDeep = Color(0xFF1D4ED8)
private val GlowBlueIce = Color(0xFF93C5FD)

/**
 * Animated top signature bar featuring:
 * - Waving Kurdistan flag (authentic red/white/green + rotating 21-ray sun)
 * - "Created by Rizgar kurdish" in clean normal font with animated blue shimmer effects
 * - Glowing Greater Kurdistan map silhouette blended with the Kurdistan flag
 */
@Composable
fun KurdishSignatureBanner(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    val transition = rememberInfiniteTransition(label = "kurdish_banner_anim")

    val wavePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "flag_wave",
    )

    val sunRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sun_spin",
    )

    val shimmerOffset by transition.animateFloat(
        initialValue = -320f,
        targetValue = 980f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "text_shimmer",
    )

    val pulseScale by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "map_pulse",
    )

    val glowAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.90f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "border_glow",
    )

    val floatY by transition.animateFloat(
        initialValue = -1.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "text_float",
    )

    val containerBg = if (isDark) Color(0xFF090C12) else Color(0xFF0F172A)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = containerBg,
            border = BorderStroke(
                width = 1.25.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        GlowBlueDeep.copy(alpha = glowAlpha),
                        GlowBlueLight.copy(alpha = glowAlpha),
                        GlowBlueIce.copy(alpha = glowAlpha * 0.85f),
                        GlowBlueCore.copy(alpha = glowAlpha),
                    )
                ),
            ),
            shadowElevation = 6.dp,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(DEVELOPER_PROFILE_URL))
                        )
                    }
                }
                .testTag("top_kurdish_signature_banner"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                GlowBlueDeep.copy(alpha = 0.28f),
                                Color(0xFF0B1426).copy(alpha = 0.94f),
                                GlowBlueCore.copy(alpha = 0.16f),
                                Color(0xFF0B1426).copy(alpha = 0.94f),
                                GlowBlueDeep.copy(alpha = 0.28f),
                            )
                        )
                    ),
            ) {
                // Subtle animated blue hairline across the bottom edge
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    GlowBlueDeep.copy(alpha = glowAlpha),
                                    GlowBlueLight.copy(alpha = glowAlpha),
                                    GlowBlueIce.copy(alpha = glowAlpha),
                                    GlowBlueLight.copy(alpha = glowAlpha),
                                    GlowBlueDeep.copy(alpha = glowAlpha),
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Left: Waving authentic Kurdistan flag with rotating 21-ray sun
                    WavingKurdishFlag(
                        wavePhase = wavePhase,
                        sunRotation = sunRotation,
                        modifier = Modifier
                            .size(width = 40.dp, height = 27.dp)
                            .border(
                                width = 0.8.dp,
                                color = GlowBlueLight.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(5.dp),
                            ),
                    )

                    // Center: Clean normal font animated text with blue shimmer effect
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer { translationY = floatY },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "Created by Rizgar kurdish",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            style = TextStyle(
                                fontFamily = VazirmatnFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = 0.25.sp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        GlowBlueCore,
                                        GlowBlueIce,
                                        Color(0xFFFFFFFF),
                                        GlowBlueLight,
                                        GlowBlueDeep,
                                        GlowBlueLight,
                                    ),
                                    start = Offset(shimmerOffset - 220f, 0f),
                                    end = Offset(shimmerOffset + 240f, 0f),
                                ),
                            ),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 10.dp, height = 2.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(GlowBlueCore)
                            )
                            Text(
                                text = "KURDISTAN",
                                maxLines = 1,
                                style = TextStyle(
                                    fontFamily = MonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 8.sp,
                                    letterSpacing = 1.6.sp,
                                    color = GlowBlueLight.copy(alpha = 0.92f),
                                ),
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 10.dp, height = 2.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(GlowBlueLight)
                            )
                        }
                    }

                    // Right: Glowing Greater Kurdistan Map emblem blended with Kurdish flag
                    KurdishMapFlagEmblem(
                        pulseScale = pulseScale,
                        glowAlpha = glowAlpha,
                        modifier = Modifier.size(width = 40.dp, height = 40.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun KurdishMapFlagEmblem(
    pulseScale: Float,
    glowAlpha: Float,
    modifier: Modifier = Modifier,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_kurdish_map_flag_1798829910043)
    } else null

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF090C12))
            .border(
                width = 1.dp,
                brush = Brush.sweepGradient(
                    listOf(
                        GlowBlueDeep.copy(alpha = glowAlpha),
                        GlowBlueLight.copy(alpha = glowAlpha),
                        GlowBlueIce.copy(alpha = glowAlpha),
                        GlowBlueCore.copy(alpha = glowAlpha),
                        GlowBlueDeep.copy(alpha = glowAlpha),
                    )
                ),
                shape = RoundedCornerShape(10.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = R.drawable.img_kurdish_map_flag_1798829910043,
            contentDescription = "Kurdistan map",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pulseScale * 1.18f
                    scaleY = pulseScale * 1.18f
                },
        )
    }
}

@Composable
fun WavingKurdishFlag(
    wavePhase: Float,
    sunRotation: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp)),
    ) {
        val w = size.width
        val h = size.height
        val amp = h * 0.065f
        val topPad = amp
        val usableH = h - amp * 2f
        val stripeH = usableH / 3f
        val steps = 18

        fun buildStripePath(yStart: Float, yEnd: Float): Path {
            return Path().apply {
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = w * t
                    val dy = sin(t * 2f * PI + wavePhase).toFloat() * amp
                    if (i == 0) moveTo(x, yStart + dy) else lineTo(x, yStart + dy)
                }
                for (i in steps downTo 0) {
                    val t = i.toFloat() / steps
                    val x = w * t
                    val dy = sin(t * 2f * PI + wavePhase).toFloat() * amp
                    lineTo(x, yEnd + dy)
                }
                close()
            }
        }

        // Three authentic Kurdistan flag stripes: Red, White, Green
        drawPath(buildStripePath(topPad, topPad + stripeH), color = FlagRed)
        drawPath(buildStripePath(topPad + stripeH, topPad + stripeH * 2f), color = FlagWhite)
        drawPath(buildStripePath(topPad + stripeH * 2f, topPad + usableH), color = FlagGreen)

        // Centered 21-ray Golden Sun with gentle rotation
        val centerDy = sin(PI + wavePhase).toFloat() * amp
        val cx = w * 0.5f
        val cy = topPad + usableH * 0.5f + centerDy
        val outerR = usableH * 0.35f
        val innerR = usableH * 0.17f
        val rays = 21

        rotate(degrees = sunRotation, pivot = Offset(cx, cy)) {
            val sunPath = Path().apply {
                for (i in 0 until rays * 2) {
                    val angle = (i * PI / rays).toFloat() - (PI / 2f).toFloat()
                    val r = if (i % 2 == 0) outerR else innerR
                    val px = cx + cos(angle) * r
                    val py = cy + sin(angle) * r
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            drawPath(sunPath, color = FlagGold)
        }
        drawCircle(color = FlagGold, radius = innerR * 0.92f, center = Offset(cx, cy))

        // Subtle animated fabric sheen highlight
        val sheenX = ((wavePhase / (2f * PI.toFloat())) * w * 1.4f) - (w * 0.2f)
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent),
                startX = sheenX - w * 0.22f,
                endX = sheenX + w * 0.22f,
            ),
        )
    }
}
