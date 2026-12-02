package com.azayo.aethernav

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.PI



@Composable
fun TacticalRadarOverlay(bearing: Float, modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "radar")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing)),
        label = "sweep"
    )

    Canvas(modifier = modifier.size(200.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2.2f
        val neonGreen = Color(0xFF00FF66)
        val cyberCyan = Color(0xFF00E5FF)

        drawCircle(color = Color(0xCC03140A), radius = radius, center = center)
        listOf(0.35f, 0.65f, 1.0f).forEach { factor ->
            drawCircle(color = neonGreen.copy(alpha = 0.45f), radius = radius * factor, center = center, style = Stroke(width = 2f))
        }
        drawLine(neonGreen.copy(alpha = 0.4f), Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), 1.5f)
        drawLine(neonGreen.copy(alpha = 0.4f), Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), 1.5f)

        rotate(sweepAngle, pivot = center) {
            drawArc(
                brush = Brush.sweepGradient(0.0f to Color.Transparent, 0.85f to neonGreen.copy(alpha = 0.05f), 1.0f to neonGreen.copy(alpha = 0.55f), center = center),
                startAngle = 0f,
                sweepAngle = 60f,
                useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2)
            )
        }

        rotate(-bearing, pivot = center) {
            for (deg in 0 until 360 step 15) {
                val rad = Math.toRadians(deg.toDouble())
                val startR = if (deg % 45 == 0) radius * 0.82f else radius * 0.90f
                val p1 = Offset(center.x + cos(rad).toFloat() * startR, center.y + sin(rad).toFloat() * startR)
                val p2 = Offset(center.x + cos(rad).toFloat() * radius, center.y + sin(rad).toFloat() * radius)
                drawLine(color = if (deg == 0) Color.Red else cyberCyan, start = p1, end = p2, strokeWidth = if (deg % 45 == 0) 3.5f else 1.5f)
            }
        }
    }
}

@Composable
fun WireframeTerrainAndGlobeLayer(isGlobeMode: Boolean, speedKmh: Float, modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "terrain")
    val waveShift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 40f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
        label = "wave"
    )
    Canvas(modifier = modifier.fillMaxSize()) {
        val cyan = Color(0xFF00F0FF)
        val amber = Color(0xFFFFAB00)

        if (isGlobeMode) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val globeRadius = size.minDimension * 0.34f
            drawCircle(cyan.copy(alpha = 0.25f), globeRadius, center, style = Stroke(2f))
            for (i in -3..3) {
                val offset = i * (globeRadius / 3.5f)
                drawOval(
                    color = cyan.copy(alpha = 0.35f),
                    topLeft = Offset(center.x - globeRadius, center.y - globeRadius + abs(offset) * 0.4f),
                    size = Size(globeRadius * 2, (globeRadius - abs(offset) * 0.4f) * 2),
                    style = Stroke(1.5f)
                )
            }
            rotate(-22f, pivot = center) {
                drawArc(
                    color = amber,
                    startAngle = 10f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(center.x - globeRadius * 1.3f, center.y - globeRadius * 0.45f),
                    size = Size(globeRadius * 2.6f, globeRadius * 0.9f),
                    style = Stroke(width = 8f)
                )
            }
        } else {
            val rows = 14
            val cols = 20
            val stepX = size.width / cols
            val stepY = (size.height * 0.45f) / rows
            val startY = size.height * 0.55f

            for (r in 0 until rows) {
                val path = Path()
                for (c in 0..cols) {
                    val x = c * stepX
                    val elevation = sin((c * 0.5f) + (r * 0.6f) + (waveShift * 0.1f)) * 22f
                    val y = startY + (r * stepY) - elevation
                    if (c == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = cyan.copy(alpha = 0.35f), style = Stroke(width = 1.8f))
            }
        }
    }
}

@Composable
fun HolographicAvatarBeacon(avatar: AvatarEntity, speedKmh: Float, bearing: Float, modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "holo")
    val scanLineY by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse),
        label = "scan"
    )
    val stepPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(
                durationMillis = when {
                    avatar.isVehicle -> 240
                    speedKmh < 0.5f -> 1500
                    speedKmh < 6f -> 520
                    speedKmh < 14f -> 380
                    else -> 300
                },
                easing = LinearEasing
            ),
            RepeatMode.Restart
        ),
        label = "step"
    )
    val flicker by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(140, easing = LinearEasing), RepeatMode.Reverse),
        label = "flicker"
    )
    val levitate by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "levitate"
    )
    val pulseRing by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse"
    )

    val isWalking = !avatar.isVehicle && speedKmh >= 0.5f
    val stepAmp = if (isWalking) 7f else 1.5f
    val swayAmp = if (isWalking) 3.5f else 0.5f
    val bobY = -abs(sin(stepPhase * PI.toFloat())) * stepAmp
    val swayX = sin(stepPhase * (2f * PI.toFloat())) * 3f
    val tiltZ = sin(stepPhase * (2f * PI.toFloat())) * swayAmp
    val floatY = sin(levitate * 2f * PI.toFloat()) * 3f
    val totalY = bobY + floatY
    val breathe = 1f + 0.015f * sin(levitate * 2f * PI.toFloat())

    val holoColor = Color(avatar.glowColorHex)
    val fringeCyan = Color(0xFF00E5FF)
    val fringeMagenta = Color(0xFFFF007F)

    Box(modifier = modifier.size(135.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val conePath = Path().apply {
                moveTo(size.width * 0.15f, size.height * 0.78f)
                lineTo(size.width * 0.85f, size.height * 0.78f)
                lineTo(size.width * 0.68f, size.height * 0.06f)
                lineTo(size.width * 0.32f, size.height * 0.06f)
                close()
            }
            drawPath(
                path = conePath,
                brush = Brush.verticalGradient(
                    listOf(holoColor.copy(alpha = 0.20f), holoColor.copy(alpha = 0.02f))
                )
            )
            val pulseSize = 0.80f + 0.25f * pulseRing
            val pulseW = size.width * 0.8f * pulseSize
            val pulseH = size.height * 0.26f * pulseSize
            drawOval(
                color = holoColor.copy(alpha = (1f - pulseRing) * 0.45f),
                topLeft = Offset(size.width * 0.5f - pulseW / 2f, size.height * 0.78f - pulseH / 2f),
                size = Size(pulseW, pulseH),
                style = Stroke(width = 2f)
            )
            drawOval(color = holoColor.copy(alpha = 0.35f), topLeft = Offset(size.width * 0.1f, size.height * 0.65f), size = Size(size.width * 0.8f, size.height * 0.26f))
            drawOval(color = holoColor, topLeft = Offset(size.width * 0.1f, size.height * 0.65f), size = Size(size.width * 0.8f, size.height * 0.26f), style = Stroke(width = 3f))
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.Transparent, holoColor.copy(alpha = 0.25f))),
                topLeft = Offset(size.width * 0.18f, size.height * 0.1f),
                size = Size(size.width * 0.64f, size.height * 0.68f)
            )
        }

        Image(
            painter = painterResource(id = avatar.drawableRes),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(fringeCyan),
            modifier = Modifier.size(105.dp).graphicsLayer {
                translationY = totalY; translationX = swayX - 3f; rotationZ = tiltZ
                scaleX = breathe; scaleY = breathe; alpha = 0.35f
            }
        )
        Image(
            painter = painterResource(id = avatar.drawableRes),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(fringeMagenta),
            modifier = Modifier.size(105.dp).graphicsLayer {
                translationY = totalY; translationX = swayX + 3f; rotationZ = tiltZ
                scaleX = breathe; scaleY = breathe; alpha = 0.35f
            }
        )
        Image(
            painter = painterResource(id = avatar.drawableRes),
            contentDescription = avatar.title,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(105.dp).graphicsLayer {
                translationY = totalY; translationX = swayX; rotationZ = tiltZ
                scaleX = breathe; scaleY = breathe; alpha = 0.90f * flicker
            }
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            var y = size.height * 0.12f
            while (y < size.height * 0.80f) {
                drawLine(
                    color = Color.White.copy(alpha = 0.05f),
                    start = Offset(size.width * 0.15f, y),
                    end = Offset(size.width * 0.85f, y),
                    strokeWidth = 1f
                )
                y += 9f
            }
            val lineY = size.height * (0.12f + 0.65f * scanLineY)
            drawLine(color = Color.White.copy(alpha = 0.85f), start = Offset(size.width * 0.15f, lineY), end = Offset(size.width * 0.85f, lineY), strokeWidth = 2.5f)
        }

        Text(
            text = "${avatar.title} • ${speedKmh.toInt()} KM/H",
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .background(Color(0xCC021019), RoundedCornerShape(4.dp))
                .border(1.dp, holoColor, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun IsometricBottomDock(
    onGlobalViewClick: () -> Unit,
    onTeleportClick: () -> Unit,
    onProjectorClick: () -> Unit,
    isTeleported: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier.size(72.dp).clip(CircleShape).background(Color(0xCC06283D)).border(3.dp, Color(0xFF00E5FF), CircleShape).clickable { onGlobalViewClick() },
                contentAlignment = Alignment.Center
            ) {
                Text("GLOBAL\nVIEW", color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier.size(56.dp).clip(CircleShape).background(if (isTeleported) Color(0xCCFF6D00) else Color(0xCC06283D)).border(2.dp, Color(0xFF00E5FF), CircleShape).clickable { onTeleportClick() },
                contentAlignment = Alignment.Center
            ) {
                Text(if (isTeleported) "EXIT TP" else "TELEPORT", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }

        Box(
            modifier = Modifier.size(72.dp).clip(CircleShape).background(Color(0xCC06283D)).border(3.dp, Color(0xFF00E5FF), CircleShape).clickable { onProjectorClick() },
            contentAlignment = Alignment.Center
        ) {
            Text("HOLO\nPROJ", color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}
