package com.azayo.aethernav

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.North
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maplibre.android.geometry.LatLng
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.*

@Composable
fun ActiveRouteHudPanel(
    route: NavigationRoute,
    destinationName: String,
    currentLat: Double,
    currentLon: Double,
    speedKmh: Float,
    onCancelRoute: () -> Unit,
    modifier: Modifier = Modifier
) {
    val destinationPoint = route.polylinePoints.lastOrNull() ?: LatLng(currentLat, currentLon)
    val remainingKm = remember(currentLat, currentLon, route) {
        calculateHaversineKm(currentLat, currentLon, destinationPoint.latitude, destinationPoint.longitude)
    }

    val effectiveSpeed = if (speedKmh > 10f) speedKmh else 35f
    val remainingMinutes = remember(remainingKm, effectiveSpeed) {
        max(1, ((remainingKm / effectiveSpeed) * 60).roundToInt())
    }

    val etaClockString = remember(remainingMinutes) {
        val cal = Calendar.getInstance()
        cal.add(Calendar.MINUTE, remainingMinutes)
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(cal.time)
    }

    val currentStep = route.steps.firstOrNull()
    val arrowCode = currentStep?.maneuverType ?: "STRAIGHT"
    val nextInstruction = currentStep?.instruction ?: "Continúa hacia el destino"

    Row(
        modifier = modifier
            .fillMaxWidth(0.76f)
            .background(Color(0xEE031622), RoundedCornerShape(16.dp))
            .border(2.dp, Color(0xFF00E5FF), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1.4f)) {
            Box(
                modifier = Modifier.size(48.dp).background(Color(0xFF06283D), RoundedCornerShape(10.dp)).border(1.5.dp, Color(0xFF00FF66), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                val iconVector = when (arrowCode) {
                    "LEFT" -> Icons.Default.TurnLeft
                    "RIGHT" -> Icons.Default.TurnRight
                    "ARRIVE" -> Icons.Default.Flag
                    else -> Icons.Default.North
                }
                Icon(imageVector = iconVector, contentDescription = arrowCode, tint = Color(0xFF00FF66), modifier = Modifier.size(32.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(text = destinationName.uppercase(), color = Color(0xFFFFAB00), fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text = nextInstruction, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(modifier = Modifier.weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = String.format(Locale.US, "%.1f KM", remainingKm), color = Color(0xFF00F0FF), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                Text(text = "RESTANTE", color = Color.LightGray, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            }
            Box(modifier = Modifier.width(1.dp).height(28.dp).background(Color(0xFF00E5FF).copy(alpha = 0.4f)))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = "$remainingMinutes MIN", color = Color(0xFF00FF66), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                Text(text = "ETA $etaClockString", color = Color(0xFFFFAB00), fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
        }

        Box(
            modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0xFFD50000)).border(1.5.dp, Color.White, CircleShape).clickable { onCancelRoute() },
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = Icons.Default.Close, contentDescription = "Cancelar Ruta", tint = Color.White, modifier = Modifier.size(26.dp))
        }
    }
}

fun calculateHaversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return r * 2 * atan2(sqrt(a), sqrt(1 - a))
}
