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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.VazirmatnFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val DEVELOPER_PROFILE_URL = "https://heylink.me/rizgarkurdish"

private val FlagRed = Color(0xFFED2024)
private val FlagWhite = Color(0xFFFFFFFF)
private val FlagGreen = Color(0xFF278E43)
private val FlagGold = Color(0xFFFEBD11)

/**
 * Animated top signature bar featuring a waving Kurdistan flag (with rotating 21-ray sun)
 * and shimmering "Created by Rizgar kurdish" rendered in Pacifico script font.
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
            animation = tween(durationMillis = 18_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sun_spin",
    )

    val shimmerOffset by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "text_shimmer",
    )

    val glowAlpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "border_glow",
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ObsidianSurface.copy(alpha = 0.94f),
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        FlagRed.copy(alpha = glowAlpha),
                        FlagGold.copy(alpha = glowAlpha),
                        FlagGreen.copy(alpha = glowAlpha),
                    )
                ),
            ),
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(14.dp))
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
                                FlagRed.copy(alpha = 0.14f),
                                Color.Transparent,
                                FlagGold.copy(alpha = 0.10f),
                                Color.Transparent,
                                FlagGreen.copy(alpha = 0.14f),
                            )
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WavingKurdishFlag(
                        wavePhase = wavePhase,
                        sunRotation = sunRotation,
                        modifier = Modifier.size(width = 36.dp, height = 24.dp),
                    )

                    Text(
                        text = "Created by Rizgar kurdish",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            fontFamily = VazirmatnFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.5.sp,
                            letterSpacing = 0.2.sp,
                            brush = Brush.linearGradient(
                                colors = if (isDark) {
                                    listOf(
                                        Color(0xFFFFFFFF),
                                        FlagGold,
                                        Color(0xFFFFFFFF),
                                        Color(0xFF4ADE80),
                                        Color(0xFFFFFFFF),
                                    )
                                } else {
                                    listOf(
                                        Color(0xFF0F172A),
                                        Color(0xFFC8102E),
                                        Color(0xFF0F172A),
                                        Color(0xFF15803D),
                                        Color(0xFF0F172A),
                                    )
                                },
                                start = Offset(shimmerOffset - 200f, 0f),
                                end = Offset(shimmerOffset + 220f, 0f),
                            ),
                        ),
                    )

                    WavingKurdishFlag(
                        wavePhase = wavePhase + 1.1f,
                        sunRotation = -sunRotation,
                        modifier = Modifier.size(width = 36.dp, height = 24.dp),
                    )
                }
            }
        }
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
            .clip(RoundedCornerShape(4.dp)),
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
        val outerR = usableH * 0.34f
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
                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.2f), Color.Transparent),
                startX = sheenX - w * 0.22f,
                endX = sheenX + w * 0.22f,
            ),
        )
    }
}
