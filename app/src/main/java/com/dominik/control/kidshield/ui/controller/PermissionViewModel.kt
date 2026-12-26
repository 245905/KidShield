package com.dominik.control.kidshield.ui.controller

import android.annotation.SuppressLint
import android.content.Context
import androidx.lifecycle.ViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext

@HiltViewModel(assistedFactory = PermissionViewModel.Factory::class)
@SuppressLint("StaticFieldLeak")
class PermissionViewModel @AssistedInject constructor(
    @Assisted val permissionManager: PermissionManager,
    @ApplicationContext private val context: Context
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(permissionManager: PermissionManager): PermissionViewModel
    }

    fun requestActivityRecognition() {
        permissionManager.requestActivityRecognition()
    }

    fun requestBackgroundLocation() {
        permissionManager.requestBackgroundLocation()
    }

    fun requestForegroundLocation() {
        permissionManager.requestForegroundLocation()
    }

    fun requestPostNotificationsSettings() {
        permissionManager.requestPostNotifications()
    }

    fun requestIgnoreBatteryOptimizations() {
        permissionManager.requestIgnoreBatteryOptimizations()
    }

    fun openBatteryOptimizationSettings() {
        permissionManager.openBatteryOptimizationSettings()
    }

    fun openUsageStatsSettings() {
        permissionManager.openUsageStatsSettings()
    }

    fun openAppSettings() {
        permissionManager.openAppSettings()
    }

    fun refreshPermissions() {
        permissionManager.refresh()
    }

    fun areAllPermissionsGranted(): Boolean {
        val state = permissionManager.state.value
        return state.canReadAppUsage &&
                state.canTrackBackground &&
                state.activityRecognition == PermissionStatus.GRANTED &&
                state.isBatteryUnrestricted &&
                state.notifications == PermissionStatus.GRANTED
    }

    fun isPermissionDeniedPermanently(): Boolean {
        val state = permissionManager.state.value
        return state.fineLocation == PermissionStatus.DENIED_PERMANENTLY ||
                state.backgroundLocation == PermissionStatus.DENIED_PERMANENTLY ||
                state.activityRecognition == PermissionStatus.DENIED_PERMANENTLY ||
                state.notifications == PermissionStatus.DENIED_PERMANENTLY
    }

    fun onStartFullControlClicked() {
        val state = permissionManager.state.value
        val started = TrackingController.startFullControlIfAllowed(context, state, startServiceFromUi = true)
    }
}
