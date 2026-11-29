package com.azayo.aethernav

import android.Manifest
import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        val navCore = NavigationCore(this)
        setContent {
            AetherNavApp(navCore)
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun AetherNavApp(navCore: NavigationCore) {
    val telemetry by navCore.telemetry.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val routingEngine = remember { FreeRoutingEngine() }
    val btHub = remember { BluetoothHardwareHub(context) }
    val deviationMonitor = remember { RouteDeviationMonitor(routingEngine, navCore, btHub) }

    val esp32ConnectedName by btHub.esp32ConnectedName.collectAsState()
    val pairedDevices by btHub.pairedDevices.collectAsState()

    var activeRoute by remember { mutableStateOf<NavigationRoute?>(null) }
    var activeDestinationName by remember { mutableStateOf("") }
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var showAvatarMenu by remember { mutableStateOf(false) }
    var showBtPicker by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            navCore.startRealTimeTracking()
        }
        navCore.checkBluetoothStatus()
        btHub.refreshPairedDevices()
    }

    LaunchedEffect(Unit) {
        val requiredPerms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requiredPerms.add(Manifest.permission.BLUETOOTH_CONNECT)
            requiredPerms.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        permissionLauncher.launch(requiredPerms.toTypedArray())
    }

    LaunchedEffect(telemetry.realLat, telemetry.realLon) {
        val route = activeRoute
        if (route != null && !telemetry.isTeleported) {
            deviationMonitor.evaluatePosition(
                currentLat = telemetry.realLat,
                currentLon = telemetry.realLon,
                speedKmh = telemetry.speedKmh,
                bearing = telemetry.bearing,
                activeAvatar = telemetry.activeAvatar,
                currentRoute = route,
                scope = scope,
                onNewRouteCalculated = { newRoute ->
                    activeRoute = newRoute
                    mapInstance?.getStyle { style ->
                        drawGlowingRouteOnMap(style, newRoute.polylinePoints)
                    }
                }
            )
        } else {
            btHub.sendTelemetryFrame(
                speedKmh = telemetry.speedKmh.toInt(),
                nextArrow = "NONE",
                distanceMeters = 0,
                bearing = telemetry.bearing.toInt(),
                activeAvatar = telemetry.activeAvatar.title
            )
        }
    }

    fun onEsp32ButtonClick() {
        if (esp32ConnectedName != null) {
            btHub.disconnectDisplay()
            navCore.speakCompanion("Pantalla externa desconectada.")
            return
        }
        btHub.refreshPairedDevices()
        val targetDevice = pairedDevices.find {
            it.name?.contains("AETHER-HUD", ignoreCase = true) == true
        }
        if (targetDevice != null) {
            navCore.speakCompanion("Conectando con pantalla holográfica externa.")
            btHub.connectToExternalDisplay(targetDevice) { success, _ ->
                navCore.speakCompanion(if (success) "Enlace con pantalla ESP32 establecido." else "No se pudo conectar la pantalla.")
            }
        } else {
            showBtPicker = !showBtPicker
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF020B12))
            .graphicsLayer {
                scaleX = if (telemetry.isHologramMirrorMode) -1f else 1f
            }
    ) {
        AndroidView(
            factory = { ctx ->
                MapView(ctx).apply {
                    onCreate(null)
                    getMapAsync { map ->
                        mapInstance = map
                        map.setStyle(Style.Builder().fromUri("https://cartocdn.com"))
                        map.uiSettings.isCompassEnabled = false
                        map.uiSettings.isLogoEnabled = false
                    }
                }
            },
            update = { mapView ->
                mapView.getMapAsync { map ->
                    val targetZoom = when (telemetry.activeLayer) {
                        MapLayerMode.ARCHITECTURAL_GLOBE -> 2.2
                        MapLayerMode.ISOMETRIC_3D_CLAY -> 17.5
                        else -> 16.5
                    }
                    val targetTilt = if (telemetry.activeLayer == MapLayerMode.ARCHITECTURAL_GLOBE) 0.0 else 60.0

                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(telemetry.displayLat, telemetry.displayLon))
                        .zoom(targetZoom)
                        .tilt(targetTilt)
                        .bearing(telemetry.bearing.toDouble())
                        .build()

                    activeRoute?.let { route ->
                        map.getStyle { style ->
                            drawGlowingRouteOnMap(style, route.polylinePoints)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (telemetry.activeLayer == MapLayerMode.WIREFRAME_SONAR ||
            telemetry.activeLayer == MapLayerMode.ARCHITECTURAL_GLOBE ||
            telemetry.activeLayer == MapLayerMode.AR_POINT_CLOUD
        ) {
            WireframeTerrainAndGlobeLayer(
                isGlobeMode = (telemetry.activeLayer == MapLayerMode.ARCHITECTURAL_GLOBE),
                speedKmh = telemetry.speedKmh
            )
        }

        HolographicAvatarBeacon(
            avatar = telemetry.activeAvatar,
            speedKmh = telemetry.speedKmh,
            bearing = telemetry.bearing,
            modifier = Modifier
                .align(Alignment.Center)
                .clickable { showAvatarMenu = !showAvatarMenu }
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .background(Color(0xCC041824), RoundedCornerShape(8.dp))
                        .border(1.5.dp, Color(0xFF00E5FF), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("${telemetry.speedKmh.toInt()} KM/H", color = Color(0xFF00F0FF), fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text("${telemetry.bearing.toInt()}°", color = Color(0xFFFFAB00), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text(
                        text = if (telemetry.isBluetoothAudioConnected) "AUDIO:OK" else "AUDIO:--",
                        color = if (telemetry.isBluetoothAudioConnected) Color(0xFF00FF66) else Color.Gray,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .background(
                                if (esp32ConnectedName != null) Color(0xCC004D25) else Color(0xCC06283D),
                                RoundedCornerShape(8.dp)
                            )
                            .border(
                                1.5.dp,
                                if (esp32ConnectedName != null) Color(0xFF00FF66) else Color(0xFF00E5FF),
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { onEsp32ButtonClick() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (esp32ConnectedName != null) "ESP32: ONLINE" else "CONECTAR ESP32",
                            color = if (esp32ConnectedName != null) Color(0xFF00FF66) else Color(0xFF00E5FF),
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(Color(0xCC06283D), RoundedCornerShape(8.dp))
                            .border(1.5.dp, Color(0xFFFFAB00), RoundedCornerShape(8.dp))
                            .clickable { showAvatarMenu = !showAvatarMenu }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("AVATAR ▼", color = Color(0xFFFFAB00), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
            }
            Row(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MapLayerMode.entries.forEach { layer ->
                    val isSelected = telemetry.activeLayer == layer
                    Box(
                        modifier = Modifier
                            .background(if (isSelected) Color(0xFF00E5FF) else Color(0xAA041824), RoundedCornerShape(6.dp))
                            .border(1.dp, Color(0xFF00E5FF), RoundedCornerShape(6.dp))
                            .clickable { navCore.setLayerMode(layer) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = layer.title,
                            color = if (isSelected) Color.Black else Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            if (activeRoute == null) {
                VisualSearchHudBar(
                    currentLat = telemetry.realLat,
                    currentLon = telemetry.realLon,
                    routingEngine = routingEngine,
                    onTeleportToPlace = { place ->
                        navCore.teleportTo(place.lat, place.lon, place.name.substringBefore(","))
                    },
                    onNavigateToPlace = { place ->
                        scope.launch {
                            val route = routingEngine.calculateRoute(
                                startLat = telemetry.realLat,
                                startLon = telemetry.realLon,
                                endLat = place.lat,
                                endLon = place.lon,
                                isWalking = !telemetry.activeAvatar.isVehicle
                            )
                            if (route != null) {
                                activeRoute = route
                                activeDestinationName = place.name.substringBefore(",")
                                navCore.returnFromTeleport()
                                btHub.requestNavigationAudioFocus()
                                val firstStep = route.steps.firstOrNull()?.instruction ?: "Ruta iniciada"
                                navCore.speakCompanion("Destino fijado hacia $activeDestinationName. $firstStep")
                            }
                        }
                    }
                )
            } else {
                ActiveRouteHudPanel(
                    route = activeRoute!!,
                    destinationName = activeDestinationName,
                    currentLat = telemetry.realLat,
                    currentLon = telemetry.realLon,
                    speedKmh = telemetry.speedKmh,
                    onCancelRoute = {
                        activeRoute = null
                        activeDestinationName = ""
                        mapInstance?.getStyle { style ->
                            style.removeLayer("route-glow-layer")
                            style.removeLayer("route-core-layer")
                            style.removeSource("aether-route-source")
                        }
                        navCore.speakCompanion("Navegación cancelada.")
                    }
                )
            }
        }
        if (telemetry.activeLayer == MapLayerMode.TACTICAL_RADAR || telemetry.activeLayer == MapLayerMode.ISOMETRIC_3D_CLAY) {
            TacticalRadarOverlay(package com.azayo.aethernav

import android.Manifest
import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        val navCore = NavigationCore(this)
        setContent {
            AetherNavApp(navCore)
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun AetherNavApp(navCore: NavigationCore) {
    val telemetry by navCore.telemetry.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val routingEngine = remember { FreeRoutingEngine() }
    val btHub = remember { BluetoothHardwareHub(context) }
    val deviationMonitor = remember { RouteDeviationMonitor(routingEngine, navCore, btHub) }

    val esp32ConnectedName by btHub.esp32ConnectedName.collectAsState()
    val pairedDevices by btHub.pairedDevices.collectAsState()

    var activeRoute by remember { mutableStateOf<NavigationRoute?>(null) }
    var activeDestinationName by remember { mutableStateOf("") }
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var showAvatarMenu by remember { mutableStateOf(false) }
    var showBtPicker by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            navCore.startRealTimeTracking()
        }
        navCore.checkBluetoothStatus()
        btHub.refreshPairedDevices()
    }

    LaunchedEffect(Unit) {
        val requiredPerms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requiredPerms.add(Manifest.permission.BLUETOOTH_CONNECT)
            requiredPerms.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        permissionLauncher.launch(requiredPerms.toTypedArray())
    }

    LaunchedEffect(telemetry.realLat, telemetry.realLon) {
        val route = activeRoute
        if (route != null && !telemetry.isTeleported) {
            deviationMonitor.evaluatePosition(
                currentLat = telemetry.realLat,
                currentLon = telemetry.realLon,
                speedKmh = telemetry.speedKmh,
                bearing = telemetry.bearing,
                activeAvatar = telemetry.activeAvatar,
                currentRoute = route,
                scope = scope,
                onNewRouteCalculated = { newRoute ->
                    activeRoute = newRoute
                    mapInstance?.getStyle { style ->
                        drawGlowingRouteOnMap(style, newRoute.polylinePoints)
                    }
                }
            )
        } else {
            btHub.sendTelemetryFrame(
                speedKmh = telemetry.speedKmh.toInt(),
                nextArrow = "NONE",
                distanceMeters = 0,
                bearing = telemetry.bearing.toInt(),
                activeAvatar = telemetry.activeAvatar.title
            )
        }
    }

    fun onEsp32ButtonClick() {
        if (esp32ConnectedName != null) {
            btHub.disconnectDisplay()
            navCore.speakCompanion("Pantalla externa desconectada.")
            return
        }
        btHub.refreshPairedDevices()
        val targetDevice = pairedDevices.find {
            it.name?.contains("AETHER-HUD", ignoreCase = true) == true
        }
        if (targetDevice != null) {
            navCore.speakCompanion("Conectando con pantalla holográfica externa.")
            btHub.connectToExternalDisplay(targetDevice) { success, _ ->
                navCore.speakCompanion(if (success) "Enlace con pantalla ESP32 establecido." else "No se pudo conectar la pantalla.")
            }
        } else {
            showBtPicker = !showBtPicker
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF020B12))
            .graphicsLayer {
                scaleX = if (telemetry.isHologramMirrorMode) -1f else 1f
            }
    ) {
        AndroidView(
            factory = { ctx ->
                MapView(ctx).apply {
                    onCreate(null)
                    getMapAsync { map ->
                        mapInstance = map
                        map.setStyle(Style.Builder().fromUri("https://cartocdn.com"))
                        map.uiSettings.isCompassEnabled = false
                        map.uiSettings.isLogoEnabled = false
                    }
                }
            },
            update = { mapView ->
                mapView.getMapAsync { map ->
                    val targetZoom = when (telemetry.activeLayer) {
                        MapLayerMode.ARCHITECTURAL_GLOBE -> 2.2
                        MapLayerMode.ISOMETRIC_3D_CLAY -> 17.5
                        else -> 16.5
                    }
                    val targetTilt = if (telemetry.activeLayer == MapLayerMode.ARCHITECTURAL_GLOBE) 0.0 else 60.0

                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(telemetry.displayLat, telemetry.displayLon))
                        .zoom(targetZoom)
                        .tilt(targetTilt)
                        .bearing(telemetry.bearing.toDouble())
                        .build()

                    activeRoute?.let { route ->
                        map.getStyle { style ->
                            drawGlowingRouteOnMap(style, route.polylinePoints)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (telemetry.activeLayer == MapLayerMode.WIREFRAME_SONAR ||
            telemetry.activeLayer == MapLayerMode.ARCHITECTURAL_GLOBE ||
            telemetry.activeLayer == MapLayerMode.AR_POINT_CLOUD
        ) {
            WireframeTerrainAndGlobeLayer(
                isGlobeMode = (telemetry.activeLayer == MapLayerMode.ARCHITECTURAL_GLOBE),
                speedKmh = telemetry.speedKmh
            )
        }

        HolographicAvatarBeacon(
            avatar = telemetry.activeAvatar,
            speedKmh = telemetry.speedKmh,
            bearing = telemetry.bearing,
            modifier = Modifier
                .align(Alignment.Center)
                .clickable { showAvatarMenu = !showAvatarMenu }
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .background(Color(0xCC041824), RoundedCornerShape(8.dp))
                        .border(1.5.dp, Color(0xFF00E5FF), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("${telemetry.speedKmh.toInt()} KM/H", color = Color(0xFF00F0FF), fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text("${telemetry.bearing.toInt()}°", color = Color(0xFFFFAB00), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text(
                        text = if (telemetry.isBluetoothAudioConnected) "AUDIO:OK" else "AUDIO:--",
                        color = if (telemetry.isBluetoothAudioConnected) Color(0xFF00FF66) else Color.Gray,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .background(
                                if (esp32ConnectedName != null) Color(0xCC004D25) else Color(0xCC06283D),
                                RoundedCornerShape(8.dp)
                            )
                            .border(
                                1.5.dp,
                                if (esp32ConnectedName != null) Color(0xFF00FF66) else Color(0xFF00E5FF),
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { onEsp32ButtonClick() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (esp32ConnectedName != null) "ESP32: ONLINE" else "CONECTAR ESP32",
                            color = if (esp32ConnectedName != null) Color(0xFF00FF66) else Color(0xFF00E5FF),
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(Color(0xCC06283D), RoundedCornerShape(8.dp))
                            .border(1.5.dp, Color(0xFFFFAB00), RoundedCornerShape(8.dp))
                            .clickable { showAvatarMenu = !showAvatarMenu }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("AVATAR ▼", color = Color(0xFFFFAB00), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
            }
            Row(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MapLayerMode.entries.forEach { layer ->
                    val isSelected = telemetry.activeLayer == layer
                    Box(
                        modifier = Modifier
                            .background(if (isSelected) Color(0xFF00E5FF) else Color(0xAA041824), RoundedCornerShape(6.dp))
                            .border(1.dp, Color(0xFF00E5FF), RoundedCornerShape(6.dp))
                            .clickable { navCore.setLayerMode(layer) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = layer.title,
                            color = if (isSelected) Color.Black else Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            if (activeRoute == null) {
                VisualSearchHudBar(
                    currentLat = telemetry.realLat,
                    currentLon = telemetry.realLon,
                    routingEngine = routingEngine,
                    onTeleportToPlace = { place ->
                        navCore.teleportTo(place.lat, place.lon, place.name.substringBefore(","))
                    },
                    onNavigateToPlace = { place ->
                        scope.launch {
                            val route = routingEngine.calculateRoute(
                                startLat = telemetry.realLat,
                                startLon = telemetry.realLon,
                                endLat = place.lat,
                                endLon = place.lon,
                                isWalking = !telemetry.activeAvatar.isVehicle
                            )
                            if (route != null) {
                                activeRoute = route
                                activeDestinationName = place.name.substringBefore(",")
                                navCore.returnFromTeleport()
                                btHub.requestNavigationAudioFocus()
                                val firstStep = route.steps.firstOrNull()?.instruction ?: "Ruta iniciada"
                                navCore.speakCompanion("Destino fijado hacia $activeDestinationName. $firstStep")
                            }
                        }
                    }
                )
            } else {
                ActiveRouteHudPanel(
                    route = activeRoute!!,
                    destinationName = activeDestinationName,
                    currentLat = telemetry.realLat,
                    currentLon = telemetry.realLon,
                    speedKmh = telemetry.speedKmh,
                    onCancelRoute = {
                        activeRoute = null
                        activeDestinationName = ""
                        mapInstance?.getStyle { style ->
                            style.removeLayer("route-glow-layer")
                            style.removeLayer("route-core-layer")
                            style.removeSource("aether-route-source")
                        }
                        navCore.speakCompanion("Navegación cancelada.")
                    }
                )
            }
        }
        if (telemetry.activeLayer == MapLayerMode.TACTICAL_RADAR || telemetry.activeLayer == MapLayerMode.ISOMETRIC_3D_CLAY) {
            TacticalRadarOverlay(
                bearing = telemetry.bearing,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
            )
        }
        if (showAvatarMenu) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 50.dp, end = 12.dp)
                    .background(Color(0xEE03131E), RoundedCornerShape(10.dp))
                    .border(1.5.dp, Color(0xFF00E5FF), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("SELECCIONAR HOLOGRAMA:", color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                AvatarEntity.entries.forEach { item ->
                    Text(
                        text = "${if (item.isVehicle) "[VEHÍCULO]" else "[CAMINATA]"} ${item.title}",
                        color = if (telemetry.activeAvatar == item) Color(0xFF00FF66) else Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clickable {
                                navCore.setAvatar(item)
                                showAvatarMenu = false
                            }
                            .padding(vertical = 4.dp)
                    )
                }
            }
        }
        if (showBtPicker) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 50.dp, end = 110.dp)
                    .background(Color(0xEE03131E), RoundedCornerShape(10.dp))
                    .border(1.5.dp, Color(0xFF00FF66), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("DISPOSITIVOS VINCULADOS:", color = Color(0xFF00FF66), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                if (pairedDevices.isEmpty()) {
                    Text("Vincula primero AETHER-HUD-DISPLAY en Ajustes Bluetooth", color = Color.White, fontSize = 11.sp)
                } else {
                    pairedDevices.forEach { dev ->
                        Text(
                            text = dev.name ?: dev.address,
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clickable {
                                    btHub.connectToExternalDisplay(dev) { _, _ -> }
                                    showBtPicker = false
                                }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
        Box(modifier = Modifier.align(Alignment.BottomCenter)) {
            IsometricBottomDock(
                isTeleported = telemetry.isTeleported,
                onGlobalViewClick = {
                    val next = if (telemetry.activeLayer == MapLayerMode.ARCHITECTURAL_GLOBE)
                        MapLayerMode.ISOMETRIC_3D_CLAY else MapLayerMode.ARCHITECTURAL_GLOBE
                    navCore.setLayerMode(next)
                },
                onTeleportClick = {
                    if (telemetry.isTeleported) navCore.returnFromTeleport()
                    else navCore.teleportTo(19.4326, -99.1332, "Sector Central")
                },
                onProjectorClick = { navCore.toggleHologramProjector() }
            )
        }
    }
}

fun drawGlowingRouteOnMap(style: Style, routePoints: List<LatLng>) {
    val geoPoints = routePoints.map { Point.fromLngLat(it.longitude, it.latitude) }
    val feature = Feature.fromGeometry(LineString.fromLngLats(geoPoints))
    style.removeLayer("route-glow-layer")
    style.removeLayer("route-core-layer")
    style.removeSource("aether-route-source")
    style.addSource(GeoJsonSource("aether-route-source", feature))
    style.addLayer(
        LineLayer("route-glow-layer", "aether-route-source").withProperties(
            PropertyFactory.lineColor("#00E5FF"),
            PropertyFactory.lineWidth(12f),
            PropertyFactory.lineOpacity(0.35f),
            PropertyFactory.lineBlur(4f)
        )
    )
    style.addLayer(
        LineLayer("route-core-layer", "aether-route-source").withProperties(
            PropertyFactory.lineColor("#FFFFFF"),
            PropertyFactory.lineWidth(4f),
            PropertyFactory.lineOpacity(0.95f)
        )
    )
}
                bearing = telemetry.bearing,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
            )
        }
        if (showAvatarMenu) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 50.dp, end = 12.dp)
                    .background(Color(0xEE03131E), RoundedCornerShape(10.dp))
                    .border(1.5.dp, Color(0xFF00E5FF), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("SELECCIONAR HOLOGRAMA:", color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                AvatarEntity.entries.forEach { item ->
                    Text(
                        text = "${if (item.isVehicle) "[VEHÍCULO]" else "[CAMINATA]"} ${item.title}",
                        color = if (telemetry.activeAvatar == item) Color(0xFF00FF66) else Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clickable {
                                navCore.setAvatar(item)
                                showAvatarMenu = false
                            }
                            .padding(vertical = 4.dp)
                    )
                }
            }
        }
        if (showBtPicker) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 50.dp, end = 110.dp)
                    .background(Color(0xEE03131E), RoundedCornerShape(10.dp))
                    .border(1.5.dp, Color(0xFF00FF66), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("DISPOSITIVOS VINCULADOS:", color = Color(0xFF00FF66), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                if (pairedDevices.isEmpty()) {
                    Text("Vincula primero AETHER-HUD-DISPLAY en Ajustes Bluetooth", color = Color.White, fontSize = 11.sp)
                } else {
                    pairedDevices.forEach { dev ->
                        Text(
                            text = dev.name ?: dev.address,
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clickable {
                                    btHub.connectToExternalDisplay(dev) { _, _ -> }
                                    showBtPicker = false
                                }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
        Box(modifier = Modifier.align(Alignment.BottomCenter)) {
            IsometricBottomDock(
                isTeleported = telemetry.isTeleported,
                onGlobalViewClick = {
                    val next = if (telemetry.activeLayer == MapLayerMode.ARCHITECTURAL_GLOBE)
                        MapLayerMode.ISOMETRIC_3D_CLAY else MapLayerMode.ARCHITECTURAL_GLOBE
                    navCore.setLayerMode(next)
                },
                onTeleportClick = {
                    if (telemetry.isTeleported) navCore.returnFromTeleport()
                    else navCore.teleportTo(19.4326, -99.1332, "Sector Central")
                },
                onProjectorClick = { navCore.toggleHologramProjector() }
            )
        }
    }
}

fun drawGlowingRouteOnMap(style: Style, routePoints: List<LatLng>) {
    val geoPoints = routePoints.map { Point.fromLngLat(it.longitude, it.latitude) }
    val feature = Feature.fromGeometry(LineString.fromLngLats(geoPoints))
    style.removeLayer("route-glow-layer")
    style.removeLayer("route-core-layer")
    style.removeSource("aether-route-source")
    style.addSource(GeoJsonSource("aether-route-source", feature))
    style.addLayer(
        LineLayer("route-glow-layer", "aether-route-source").withProperties(
            PropertyFactory.lineColor("#00E5FF"),
            PropertyFactory.lineWidth(12f),
            PropertyFactory.lineOpacity(0.35f),
            PropertyFactory.lineBlur(4f)
        )
    )
    style.addLayer(
        LineLayer("route-core-layer", "aether-route-source").withProperties(
            PropertyFactory.lineColor("#FFFFFF"),
            PropertyFactory.lineWidth(4f),
            PropertyFactory.lineOpacity(0.95f)
        )
    )
}
