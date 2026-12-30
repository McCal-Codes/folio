package com.mccal.folio

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper

/**
 * Says how the phone was left after a fold: opened, closed, or half open. The hinge has to rest for [REST_MS] first, so
 * opening the phone doesn't count as half open on the way. How it first rests is how it already was, not news: Android may
 * hand a new listener an old reading before the real one.
 */
internal class FoldEvents(context: Context, private val onFold: (FoldState) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val hinge = HingeTracker(HingeCapability.POSTURE_ONLY)
    private var left: FoldState? = null
    private var now: FoldState? = null
    private val rested = Runnable {
        val (before, after) = left to now
        left = after
        if (before != null && after != null && after != before) onFold(after)
    }

    fun start() { sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, handler) } }
    fun stop() { sensors?.unregisterListener(this); handler.removeCallbacks(rested) }

    override fun onSensorChanged(event: SensorEvent) {
        hinge.feed(event.values[0], event.timestamp)
        val state = when { hinge.flat -> FoldState.UNFOLDED; hinge.closed -> FoldState.COVER; else -> FoldState.TENT }
        if (state == now) return
        now = state
        handler.removeCallbacks(rested)
        handler.postDelayed(rested, REST_MS)
    }
    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    companion object {
        const val REST_MS = 1_000L

        /** Whether there is a hinge to read. Asked of the sensor itself: a phone can have one without listing the feature. */
        fun available(context: Context) = context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE) != null
    }
}
