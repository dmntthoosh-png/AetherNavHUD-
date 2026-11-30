package com.azayo.aethernav

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLng

class RouteDeviationMonitor(
    private val routingEngine: FreeRoutingEngine,
    private val navCore: NavigationCore,
    private val btHub: BluetoothHardwareHub
) {
    private var lastRecalculationTime = 0L
    private var offRouteCounter = 0
    private var isRecalculating = false
    private var monitorJob: Job? = null

    private val maxDeviationKm = 0.045
    private val cooldownMillis = 10_000L

    fun evaluatePosition(
        currentLat: Double,
        currentLon: Double,
        speedKmh: Float,
        bearing: Float,
        activeAvatar: AvatarEntity,
        currentRoute: NavigationRoute,
        scope: CoroutineScope,
        onNewRouteCalculated: (NavigationRoute) -> Unit
    ) {
        if (isRecalculating || currentRoute.polylinePoints.isEmpty()) return

        val minDistanceToRouteKm = currentRoute.polylinePoints.minOf { point ->
            calculateHaversineKm(currentLat, currentLon, point.latitude, point.longitude)
        }

        val nextStep = currentRoute.steps.firstOrNull()
        btHub.sendTelemetryFrame(
            speedKmh = speedKmh.toInt(),
            nextArrow = nextStep?.maneuverType ?: "STRAIGHT",
            distanceMeters = nextStep?.distanceMeters?.toInt() ?: 0,
            bearing = bearing.toInt(),
            activeAvatar = activeAvatar.title
        )

        if (minDistanceToRouteKm > maxDeviationKm) {
            offRouteCounter++
            val now = System.currentTimeMillis()
            if (offRouteCounter >= 3 && (now - lastRecalculationTime) > cooldownMillis) {
                isRecalculating = true
                offRouteCounter = 0
                lastRecalculationTime = now

                navCore.speakCompanion("Desvío detectado. Recalculando ruta.")
                monitorJob?.cancel()
                monitorJob = scope.launch {
                    val destination: LatLng = currentRoute.polylinePoints.last()
                    val recalculated = routingEngine.calculateRoute(
                        startLat = currentLat,
                        startLon = currentLon,
                        endLat = destination.latitude,
                        endLon = destination.longitude,
                        isWalking = !activeAvatar.isVehicle
                    )
                    if (recalculated != null) {
                        val firstInstruction = recalculated.steps.firstOrNull()?.instruction ?: ""
                        navCore.speakCompanion("Nueva ruta lista. $firstInstruction")
                        onNewRouteCalculated(recalculated)
                    }
                    delay(1500)
                    isRecalculating = false
                }
            }
        } else {
            offRouteCounter = 0
        }
    }
}
