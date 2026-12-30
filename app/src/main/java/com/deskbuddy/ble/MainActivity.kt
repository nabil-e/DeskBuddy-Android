package com.deskbuddy.ble

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }

        val title = TextView(this).apply {
            text = "DeskBuddy BLE Bridge\nCible : ${DeskBuddyService.DEVICE_MAC}"
            textSize = 18f
            setPadding(0, 0, 0, 32)
        }

        val btnPerms = Button(this).apply {
            text = "1. Autoriser le Bluetooth"
            setOnClickListener { requestBlePermissions() }
        }

        val btnNotif = Button(this).apply {
            text = "2. Activer l'accès aux Notifications"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        val btnSyncTime = Button(this).apply {
            text = "Tester : Synchroniser l'heure"
            setOnClickListener {
                val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                sendTestCommand("T:$timeStr\n")
            }
        }

        val btnTestNotif = Button(this).apply {
            text = "Tester : Notification (N:Test)"
            setOnClickListener {
                sendTestCommand("N:Test\n")
            }
        }

        layout.addView(title)
        layout.addView(btnPerms)
        layout.addView(btnNotif)
        layout.addView(btnSyncTime)
        layout.addView(btnTestNotif)

        setContentView(layout)
        requestBlePermissions()
    }

    private fun requestBlePermissions() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (perms.any { ActivityCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
            ActivityCompat.requestPermissions(this, perms, 100)
        }
    }

    private fun sendTestCommand(cmd: String) {
        val intent = Intent(DeskBuddyService.ACTION_TEST_MSG).apply {
            putExtra("msg", cmd)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }
}
