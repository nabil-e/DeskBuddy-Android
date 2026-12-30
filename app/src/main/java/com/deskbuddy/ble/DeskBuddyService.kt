package com.deskbuddy.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue

@SuppressLint("MissingPermission")
class DeskBuddyService : NotificationListenerService() {

    companion object {
        const val DEVICE_MAC = "DE:9C:61:F1:E6:BC"
        val UUID_UART_SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val UUID_UART_RX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        const val ACTION_TEST_MSG = "com.deskbuddy.ble.TEST_MSG"
    }

    private var bluetoothGatt: BluetoothGatt? = null
    private var rxCharacteristic: BluetoothGattCharacteristic? = null
    private var isConnected = false
    private var isWriting = false
    private val writeQueue = ConcurrentLinkedQueue<String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastSyncedHour = -1
    private var lastNotifText = ""
    private var lastNotifTime = 0L

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_TIME_TICK -> {
                    val cal = Calendar.getInstance()
                    val currentHour = cal.get(Calendar.HOUR_OF_DAY)
                    val currentMinute = cal.get(Calendar.MINUTE)
                    if (currentMinute == 0 && currentHour != lastSyncedHour) {
                        lastSyncedHour = currentHour
                        syncTime()
                    }
                }
                ACTION_TEST_MSG -> {
                    val msg = intent.getStringExtra("msg") ?: return
                    enqueueCommand(msg)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(ACTION_TEST_MSG)
        }
        registerReceiver(systemReceiver, filter, RECEIVER_EXPORTED)
        connectBle()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(systemReceiver)
        bluetoothGatt?.close()
        bluetoothGatt = null
    }

    private fun connectBle() {
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter ?: return
        if (!adapter.isEnabled) return

        val device = adapter.getRemoteDevice(DEVICE_MAC)
        bluetoothGatt = device.connectGatt(this, true, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                isConnected = true
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                isConnected = false
                rxCharacteristic = null
                isWriting = false
                writeQueue.clear()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                val service = gatt.getService(UUID_UART_SERVICE)
                rxCharacteristic = service?.getCharacteristic(UUID_UART_RX)
                if (rxCharacteristic != null) {
                    mainHandler.postDelayed({ syncTime() }, 500)
                }
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            isWriting = false
            mainHandler.postDelayed({ processNextInQueue() }, 80)
        }
    }

    private fun syncTime() {
        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        enqueueCommand("T:$timeStr\n")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.isOngoing) return
        if ((sbn.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0) return

        val now = System.currentTimeMillis()
        if (now - sbn.postTime > 30_000) return

        // Anti-rafale : bloque les mises à jour multiples de Messenger/WhatsApp (< 3s)
        if (now - lastNotifTime < 3_000) return

        val tag = when (sbn.packageName) {
            "com.google.android.apps.messaging", "com.android.mms" -> "S"
            "com.facebook.orca" -> "M"
            "com.whatsapp", "com.whatsapp.w4b" -> "W"
            "com.instagram.android" -> "I"
            "com.linkedin.android" -> "L"
            "com.discord" -> "D"
            else -> return
        }

        val extras = sbn.notification.extras
        val sender = cleanAscii(extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() ?: "")
        val messageBody = cleanAscii(extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString() ?: "")

        if (messageBody.isBlank()) return

        val rawText = if (sender.isNotBlank()) "$tag:$sender-$messageBody" else "$tag:$messageBody"
        val cleanMsg = rawText.take(36)

        if (cleanMsg == lastNotifText && now - lastNotifTime < 15_000) return

        lastNotifText = cleanMsg
        lastNotifTime = now
        enqueueCommand("N:$cleanMsg\n")
    }

    private fun cleanAscii(input: String): String {
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
        return normalized
            .replace("[^\\p{ASCII}]".toRegex(), "")
            .replace("[^a-zA-Z0-9 :.,!?'-]".toRegex(), "")
            .replace("\\s+".toRegex(), " ")
            .trim()
    }

    private fun enqueueCommand(cmd: String) {
        if (!isConnected || rxCharacteristic == null) return
        writeQueue.clear()
        val chunks = cmd.chunked(18)
        for (chunk in chunks) {
            writeQueue.add(chunk)
        }
        processNextInQueue()
    }

    @Synchronized
    private fun processNextInQueue() {
        if (isWriting || !isConnected) return
        val nextCmd = writeQueue.poll() ?: return
        val charac = rxCharacteristic ?: return
        val gatt = bluetoothGatt ?: return

        isWriting = true
        val payload = nextCmd.toByteArray(Charsets.US_ASCII)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(charac, payload, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
        } else {
            @Suppress("DEPRECATION")
            charac.value = payload
            charac.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(charac)
        }
    }
}
