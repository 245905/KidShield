package com.dominik.control.kidshield.data.core.providers

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.util.Log
import com.dominik.control.kidshield.data.repository.SensorInfoRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import jakarta.inject.Inject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SensorProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: SensorInfoRepository
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("sensor", "Coroutine error in SensorProvider", throwable)
    }
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val stepSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val sigMotionSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)

    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
                val stepsSinceBoot = event.values[0].toLong()
                Log.d("sensor", "Step counter event: $stepsSinceBoot")
                scope.launch {
                    repository.saveStepCount(stepsSinceBoot, System.currentTimeMillis())
                }
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val sigMotionListener = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent) {
            Log.d("sensor", "Significant motion triggered")
            scope.launch {
                repository.saveSignificantMotion(System.currentTimeMillis())
            }
            reRegisterSigMotion()
        }
    }

    fun start() {
        if (!scope.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)
        }

        if (stepSensor == null) {
            Log.w("sensor", "TYPE_STEP_COUNTER not available on device")
        } else {
            val registered = sensorManager.registerListener(
                stepListener,
                stepSensor,
                SensorManager.SENSOR_DELAY_NORMAL,
                60_000_000
            )
            Log.d("sensor", "Step counter registered=$registered")
        }

        reRegisterSigMotion()
    }

    fun stop() {
        sensorManager.flush(stepListener)
        sensorManager.unregisterListener(stepListener)
        sigMotionSensor?.let {
            sensorManager.cancelTriggerSensor(sigMotionListener, it)
        }
        scope.cancel()
    }

    private fun reRegisterSigMotion() {
        if (sigMotionSensor == null) {
            Log.w("sensor", "TYPE_SIGNIFICANT_MOTION not available on device")
            return
        }
        val requested = sensorManager.requestTriggerSensor(sigMotionListener, sigMotionSensor)
        Log.d("sensor", "Significant motion requested=$requested")
    }
}