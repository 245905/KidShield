package com.dominik.control.kidshield.ui.controller

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PermissionStatus {
    GRANTED,
    DENIED,
    DENIED_PERMANENTLY
}

data class PermissionState(
    val fineLocation: PermissionStatus,
    val backgroundLocation: PermissionStatus,
    val activityRecognition: PermissionStatus,
    val usageStats: PermissionStatus,
    val notifications: PermissionStatus,
    val batteryOptimizationIgnored: PermissionStatus
) {
    val canTrackBackground: Boolean =
        fineLocation == PermissionStatus.GRANTED &&
                backgroundLocation == PermissionStatus.GRANTED

    val isBatteryUnrestricted: Boolean =
        batteryOptimizationIgnored == PermissionStatus.GRANTED

    val canReadAppUsage: Boolean =
        usageStats == PermissionStatus.GRANTED
}

class PermissionManager(
    private val host: ComponentActivity
) {

    private val _state = MutableStateFlow(readCurrentState())
    val state: StateFlow<PermissionState> = _state.asStateFlow()

    // ---------- launchers ----------

    private val foregroundLauncher =
        host.registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { updateState() }

    private val backgroundLauncher =
        host.registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { updateState() }

    private val activityLauncher =
        host.registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { updateState() }

    private val notificationLauncher =
        host.registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { updateState() }

    // Handles both the direct battery dialog and the settings screen fallback
    private val batteryOptimizationLauncher =
        host.registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { updateState() }

    // ---------- public API ----------

    fun requestForegroundLocation() {
        foregroundLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun requestBackgroundLocation() {
        backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }

    fun requestActivityRecognition() {
        activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
    }

    fun requestPostNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations() {
        if (isIgnoringBatteryOptimizations(host)) {
            updateState()
            return
        }

        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.fromParts("package", host.packageName, null)
        }

        try {
            batteryOptimizationLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            openBatteryOptimizationSettings()
        }
    }

    fun openBatteryOptimizationSettings() {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        try {
            batteryOptimizationLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            openAppSettings()
        }
    }

    fun openUsageStatsSettings() {
        host.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    fun openAppSettings() {
        host.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", host.packageName, null)
            }
        )
    }

    fun refresh() {
        updateState()
    }

    // ---------- internals ----------

    private fun updateState() {
        _state.value = readCurrentState()
    }

    private fun readCurrentState(): PermissionState {
        return PermissionState(
            fineLocation = permissionStatus(Manifest.permission.ACCESS_FINE_LOCATION),
            backgroundLocation = permissionStatus(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            activityRecognition = permissionStatus(Manifest.permission.ACTIVITY_RECOGNITION),
            usageStats = usageStatsStatus(),
            notifications = notificationStatus(),
            batteryOptimizationIgnored = batteryOptimizationStatus()
        )
    }

    private fun permissionStatus(permission: String): PermissionStatus {
        val granted = ContextCompat.checkSelfPermission(
            host,
            permission
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) return PermissionStatus.GRANTED

        val canAskAgain =
            ActivityCompat.shouldShowRequestPermissionRationale(host, permission)

        return if (canAskAgain)
            PermissionStatus.DENIED
        else
            PermissionStatus.DENIED_PERMANENTLY
    }

    private fun notificationStatus(): PermissionStatus {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionStatus(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            if (NotificationManagerCompat.from(host).areNotificationsEnabled()) {
                PermissionStatus.GRANTED
            } else {
                PermissionStatus.DENIED
            }
        }
    }

    private fun usageStatsStatus(): PermissionStatus {
        return if (hasUsageStatsPermission(host)) {
            PermissionStatus.GRANTED
        } else {
            PermissionStatus.DENIED
        }
    }

    private fun batteryOptimizationStatus(): PermissionStatus {
        return if (isIgnoringBatteryOptimizations(host)) {
            PermissionStatus.GRANTED
        } else {
            PermissionStatus.DENIED
        }
    }

    private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    private fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }
}