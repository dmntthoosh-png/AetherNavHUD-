package com.azayo.aethernav

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.OutputStream
import java.util.UUID

class BluetoothHardwareHub(private val context: Context) {

    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val btAdapter: BluetoothAdapter? = btManager?.adapter
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var sppSocket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null

    private val _pairedDevices = MutableStateFlow<List<BluetoothDevice>>(emptyList())
    val pairedDevices: StateFlow<List<BluetoothDevice>> = _pairedDevices

    private val _esp32ConnectedName = MutableStateFlow<String?>(null)
    val esp32ConnectedName: StateFlow<String?> = _esp32ConnectedName

    @SuppressLint("MissingPermission")
    fun refreshPairedDevices() {
        val bonded = btAdapter?.bondedDevices?.toList() ?: emptyList()
        _pairedDevices.value = bonded
    }

    @SuppressLint("MissingPermission")
    fun connectToExternalDisplay(device: BluetoothDevice, onResult: (Boolean, String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                sppSocket?.close()
                val socket = device.createRfcommSocketToServiceRecord(sppUuid)
                btAdapter?.cancelDiscovery()
                socket.connect()

                sppSocket = socket
                outputStream = socket.outputStream
                _esp32ConnectedName.value = device.name ?: device.address
                onResult(true, "Pantalla conectada")
            } catch (e: Exception) {
                _esp32ConnectedName.value = null
                onResult(false, "Error: ${e.message}")
            }
        }
    }

    fun sendTelemetryFrame(speedKmh: Int, nextArrow: String, distanceMeters: Int, bearing: Int, activeAvatar: String) {
        val stream = outputStream ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val packet = "<VEL:$speedKmh|DIR:$nextArrow|DIST:$distanceMeters|BRG:$bearing|AVT:$activeAvatar>\n"
                stream.write(packet.toByteArray(Charsets.UTF_8))
                stream.flush()
            } catch (e: Exception) {
                _esp32ConnectedName.value = null
            }
        }
    }

    fun requestNavigationAudioFocus() {
        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .build()
        audioManager.requestAudioFocus(focusRequest)
    }

    fun disconnectDisplay() {
        try {
            outputStream?.close()
            sppSocket?.close()
        } catch (_: Exception) {
        } finally {
            _esp32ConnectedName.value = null
        }
    }
}
