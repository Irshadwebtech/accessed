package com.example.service

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

enum class NetworkTransportType {
    WIFI,
    CELLULAR,
    ETHERNET,
    OFFLINE,
    UNKNOWN
}

data class LocalDeviceSnapshot(
    val deviceName: String,
    val model: String,
    val manufacturer: String,
    val androidVersion: String,
    val sdkInt: Int,
    val batteryPercent: Int,
    val networkType: NetworkTransportType,
    val notificationsGranted: Boolean,
    val accessibilityEnabled: Boolean
)

object DeviceTelemetryHelper {

    fun captureSnapshot(context: Context): LocalDeviceSnapshot {
        val model = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Device"
        val manufacturer = Build.MANUFACTURER?.replaceFirstChar { it.uppercase() } ?: "Android"
        val friendlyName = if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model"

        return LocalDeviceSnapshot(
            deviceName = friendlyName.take(80),
            model = model.take(80),
            manufacturer = manufacturer.take(60),
            androidVersion = (Build.VERSION.RELEASE ?: "10+").take(30),
            sdkInt = Build.VERSION.SDK_INT.coerceIn(24, 50),
            batteryPercent = readBatteryPercentage(context),
            networkType = readNetworkType(context),
            notificationsGranted = areNotificationsEnabled(context),
            accessibilityEnabled = isAccessibilityServiceEnabled(context)
        )
    }

    fun readBatteryPercentage(context: Context): Int {
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val prop = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (prop in 0..100) return prop

        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else -1
    }

    fun readNetworkType(context: Context): NetworkTransportType {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkTransportType.UNKNOWN
        val network = cm.activeNetwork ?: return NetworkTransportType.OFFLINE
        val caps = cm.getNetworkCapabilities(network) ?: return NetworkTransportType.OFFLINE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransportType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransportType.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransportType.ETHERNET
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetworkTransportType.UNKNOWN
            else -> NetworkTransportType.OFFLINE
        }
    }

    fun observeNetworkChanges(context: Context): Flow<NetworkTransportType> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(NetworkTransportType.UNKNOWN)
            close()
            return@callbackFlow
        }

        trySend(readNetworkType(context))
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(readNetworkType(context))
            }

            override fun onLost(network: Network) {
                trySend(readNetworkType(context))
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(readNetworkType(context))
            }
        }
        cm.registerDefaultNetworkCallback(callback)
        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, RemoteControlAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentNameString = splitter.next()
            val enabledService = ComponentName.unflattenFromString(componentNameString)
            if (enabledService == expectedComponent) return true
        }
        return false
    }
}
