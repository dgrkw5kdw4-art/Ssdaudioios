package com.ssdaudio.android.player

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * 블루투스 오디오(이어버드 · 헤드셋 · 차량 헤드유닛) 연결을 감지해 "자동 이어 듣기"를 트리거한다.
 *
 * - 1차: [AudioDeviceCallback] (API 23+, 권한 불필요). 블루투스 A2DP/SCO/BLE 오디오 기기가 새로 연결되면
 *   콜백이 불린다. Android 12+ `BLUETOOTH_CONNECT` 권한이 없어도 동작하며 예외를 모두 격리한다.
 * - 2차: `BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED` 브로드캐스트(권한이 있을 때만 등록, 실패는 무시).
 *
 * 어떤 경우에도 앱이 크래시 나지 않도록 모든 시스템 호출을 runCatching 으로 감싼다.
 */
class BluetoothAutoResumeMonitor(
    context: Context,
    private val onBluetoothAudioConnected: () -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var registeredAudioCallback = false
    private var registeredReceiver = false
    private var lastTriggerAtMs = 0L

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            val devices = addedDevices ?: return
            if (devices.any { isBluetoothAudioType(it.type) }) {
                triggerOnce()
            }
        }
    }

    private val a2dpReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothA2dp.EXTRA_STATE, -1)
            if (state == BluetoothA2dp.STATE_CONNECTED) {
                triggerOnce()
            }
        }
    }

    fun start() {
        val audioManager = runCatching {
            appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        }.getOrNull()
        if (audioManager != null && !registeredAudioCallback) {
            runCatching {
                audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
                registeredAudioCallback = true
            }
        }
        registerA2dpReceiverSafely()
    }

    fun stop() {
        if (registeredAudioCallback) {
            runCatching {
                val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback)
            }
            registeredAudioCallback = false
        }
        if (registeredReceiver) {
            runCatching { appContext.unregisterReceiver(a2dpReceiver) }
            registeredReceiver = false
        }
    }

    private fun registerA2dpReceiverSafely() {
        if (registeredReceiver) return
        // Android 12+ 에서는 BLUETOOTH_CONNECT 권한이 없으면 등록이 SecurityException 으로 막힌다.
        // (AudioDeviceCallback 이 1차 감지 경로라서 브로드캐스트는 보조 수단일 뿐이다.)
        val permissionOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        if (!permissionOk) return
        runCatching {
            val filter = IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            appContext.registerReceiver(a2dpReceiver, filter)
            registeredReceiver = true
        }
    }

    /** A2DP 콜백과 브로드캐스트가 거의 동시에 올 수 있어 3초 안의 중복 트리거를 묶는다. */
    private fun triggerOnce() {
        val now = System.currentTimeMillis()
        if (now - lastTriggerAtMs < DEDUPE_WINDOW_MS) return
        lastTriggerAtMs = now
        runCatching { onBluetoothAudioConnected() }
    }

    companion object {
        private const val DEDUPE_WINDOW_MS = 3_000L

        fun isBluetoothAudioType(type: Int): Boolean {
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            ) return true
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                type == AudioDeviceInfo.TYPE_BLE_BROADCAST
        }
    }
}
