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
            processNextInQueue()
        }
    }

    private fun syncTime() {
        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        enqueueCommand("T:$timeStr\n")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.isOngoing) return

        val now = System.currentTimeMillis()
        // Ignore les anciennes notifications déjà présentes dans la barre d'état (> 30 secondes)
        if (now - sbn.postTime > 30_000) return

        val pkg = sbn.packageName

        val appTag = when (pkg) {
            "com.google.android.apps.messaging", "com.android.mms" -> "SMS"
            "com.facebook.orca" -> "Messenger"
            "com.whatsapp", "com.whatsapp.w4b" -> "WhatsApp"
            "com.instagram.android" -> "Insta"
            "com.linkedin.android" -> "LinkedIn"
            "com.discord" -> "Discord"
            else -> return
        }

        val extras = sbn.notification.extras
        val sender = extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() ?: ""
        val messageBody = extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString() ?: ""

        if (messageBody.isBlank()) return

        val rawText = if (sender.isNotBlank()) "[$appTag] $sender: $messageBody" else "[$appTag] $messageBody"
        val cleanMsg = cleanAscii(rawText).take(60)
        val now = System.currentTimeMillis()

        if (cleanMsg.isEmpty() || (cleanMsg == lastNotifText && now - lastNotifTime < 10_000)) return

        lastNotifText = cleanMsg
        lastNotifTime = now
        enqueueCommand("N:$cleanMsg\n")
    }

    private fun cleanAscii(input: String): String {
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
        return normalized.replace("[^\\p{ASCII}]".toRegex(), "").trim()
    }

    private fun enqueueCommand(cmd: String) {
        if (!isConnected || rxCharacteristic == null) return
        val chunks = cmd.chunked(18)
        for (chunk in chunks) {
            if (writeQueue.size > 15) writeQueue.poll()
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
        val payload = nextCmd.toByteArray(Charsets.UTF_8)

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
