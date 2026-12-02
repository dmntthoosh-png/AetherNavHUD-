package com.azayo.aethernav

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.google.android.gms.location.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

data class NavTelemetry(
    val realLat: Double = 19.6850,
    val realLon: Double = -99.1280,
    val displayLat: Double = 19.6850,
    val displayLon: Double = -99.1280,
    val speedKmh: Float = 0f,
    val altitude: Double = 0.0,
    val bearing: Float = 0f,
    val accuracy: Float = 0f,
    val isTeleported: Boolean = false,
    val isBluetoothAudioConnected: Boolean = false,
    val isHologramMirrorMode: Boolean = false,
    val activeLayer: MapLayerMode = MapLayerMode.ISOMETRIC_3D_CLAY,
    val activeAvatar: AvatarEntity = AvatarEntity.YOSRAV_CAR
    val preferredWalkerAvatar: AvatarEntity = AvatarEntity.CYBER_REPTILE,
    val preferredVehicleAvatar: AvatarEntity = AvatarEntity.WIREFRAME_COUPE,
    val autoSwitchBySpeed: Boolean = true
)

enum class MapLayerMode(val title: String) {
    ISOMETRIC_3D_CLAY("3D Clay World"),
    WIREFRAME_SONAR("Sonar Wireframe"),
    TACTICAL_RADAR("Tactical Radar"),
    AR_POINT_CLOUD("AR Point Cloud"),
    ARCHITECTURAL_GLOBE("Blueprint Globe")
}

enum class AvatarEntity(
   val title: String,
   val isVehicle: Boolean,
   val drawableRes: Int,
   val glowColorHex: Long
){
   YOSRAV_CAR("YOSRAV Táctico", true, R.drawable.yosrav_car, 0xFF00E5FF)
}
    CYBER_REPTILE("Androide Cibernético", false, R.drawable.avatar_reptile, 0xFF00E5FF),
    NEON_CREATURE("Entidad Energética", false, R.drawable.avatar_neon_creature, 0xFFFF007F),
    MECH_WOLF_RIDER("Lobo Mecánico", false, R.drawable.avatar_mech_wolf, 0xFFFF3D00),
    TACTICAL_MOTO("Moto Táctica", true, R.drawable.vehicle_tactical_moto, 0xFFFFAB00),
    HEX_TANK("Blindado 6x6", true, R.drawable.vehicle_hex_tank, 0xFF00FF66),
    WIREFRAME_COUPE("Coupé Wireframe", true, R.drawable.vehicle_wireframe_coupe, 0xFF00F0FF),
    ARMORED_RIG("Tráiler Blindado", true, R.drawable.vehicle_armored_rig, 0xFFFF5722)
}

class NavigationCore(private val context: Context) : SensorEventListener {

    private val _telemetry = MutableStateFlow(NavTelemetry())
    val telemetry: StateFlow<NavTelemetry> = _telemetry

    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var tts: TextToSpeech? = null

    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)

    init {
        initVirtualCompanion()
        checkBluetoothStatus()
    }

    private fun initVirtualCompanion() {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("es", "MX")
                speakCompanion("Sistema de navegación holográfico en línea.")
            }
        }
    }

    fun speakCompanion(message: String) {
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "COMPANION_ID")
    }

    @SuppressLint("MissingPermission")
    fun checkBluetoothStatus() {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btManager?.adapter
        val a2dpConnected = adapter?.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
        val headsetConnected = adapter?.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
        _telemetry.value = _telemetry.value.copy(isBluetoothAudioConnected = (a2dpConnected || headsetConnected))
    }

    @SuppressLint("MissingPermission")
    fun startRealTimeTracking() {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .build()

        fusedLocationClient.requestLocationUpdates(request, object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                val speedKmh = (loc.speed * 3.6f)
                val current = _telemetry.value

                val resolvedAvatar = if (current.autoSwitchBySpeed) {
                    if (speedKmh > 14f) current.preferredVehicleAvatar else current.preferredWalkerAvatar
                } else {
                    current.activeAvatar
                }

                _telemetry.value = current.copy(
                    realLat = loc.latitude,
                    realLon = loc.longitude,
                    displayLat = if (current.isTeleported) current.displayLat else loc.latitude,
                    displayLon = if (current.isTeleported) current.displayLon else loc.longitude,
                    speedKmh = speedKmh,
                    altitude = loc.altitude,
                    accuracy = loc.accuracy,
                    activeAvatar = resolvedAvatar
                )
            }
        }, Looper.getMainLooper())

        sensorManager.registerListener(this, sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_UI)
        sensorManager.registerListener(this, sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD), SensorManager.SENSOR_DELAY_UI)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) System.arraycopy(event.values, 0, gravity, 0, 3)
        if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) System.arraycopy(event.values, 0, geomagnetic, 0, 3)

        val r = FloatArray(9)
        val i = FloatArray(9)
        if (SensorManager.getRotationMatrix(r, i, gravity, geomagnetic)) {
            val orientation = FloatArray(3)
            SensorManager.getOrientation(r, orientation)
            val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
            val normalizedBearing = (azimuth + 360) % 360
            _telemetry.value = _telemetry.value.copy(bearing = normalizedBearing)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    fun teleportTo(targetLat: Double, targetLon: Double, locationName: String) {
        _telemetry.value = _telemetry.value.copy(displayLat = targetLat, displayLon = targetLon, isTeleported = true)
        speakCompanion("Teletransporte virtual hacia $locationName.")
    }

    fun returnFromTeleport() {
        val current = _telemetry.value
        _telemetry.value = current.copy(displayLat = current.realLat, displayLon = current.realLon, isTeleported = false)
        speakCompanion("Retornando a ubicación GPS real.")
    }

    fun setLayerMode(mode: MapLayerMode) {
        _telemetry.value = _telemetry.value.copy(activeLayer = mode)
    }

    fun setAvatar(avatar: AvatarEntity) {
        val current = _telemetry.value
        _telemetry.value = current.copy(
            activeAvatar = avatar,
            preferredWalkerAvatar = if (!avatar.isVehicle) avatar else current.preferredWalkerAvatar,
            preferredVehicleAvatar = if (avatar.isVehicle) avatar else current.preferredVehicleAvatar
        )
        speakCompanion("Avatar actualizado a ${avatar.title}")
    }

    fun toggleHologramProjector() {
        val nextState = !_telemetry.value.isHologramMirrorMode
        _telemetry.value = _telemetry.value.copy(isHologramMirrorMode = nextState)
        if (nextState) speakCompanion("Modo proyector de holograma activado.")
    }
}
