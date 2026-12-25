package io.github.fkequkq.seasonfall

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import kotlin.math.exp
import kotlin.math.hypot

/** Converts device motion to screen axes (x right, y down). Active only between start and stop. */
class MotionInput(context: Context, private val rotation: () -> Int) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val linear = manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val gravity = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)

    /** Strongest acceleration since the last [consume], m/s². */
    private var ax = 0f
    private var ay = 0f
    var tilt = 0f; private set
    private var lastTilt = 0L
    var peak = 0f; private set
    val shake = ShakeDetector()
    var onShake: () -> Unit = {}
    var shakes = 0; private set
    val available get() = linear != null

    fun start() {
        linear?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        // Tilt changes slowly, so a low rate is enough.
        gravity?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        lastTilt = 0L
    }

    fun stop() { manager.unregisterListener(this); shake.reset(); ax = 0f; ay = 0f; tilt = 0f }

    /** Hands over the acceleration since the previous frame and clears it. */
    fun consume(use: (Float, Float) -> Unit) {
        use(ax, ay)
        peak = maxOf(peak * 0.985f, hypot(ax, ay))
        ax = 0f; ay = 0f
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION &&
            shake.add(e.values[0], e.values[1], e.values[2], e.timestamp / 1_000_000)) { shakes++; onShake() }
        val dx = e.values[0]
        val dy = e.values[1]
        // Device axes to screen axes with y up.
        val x: Float
        val y: Float
        when (rotation()) {
            Surface.ROTATION_90 -> { x = -dy; y = dx }
            Surface.ROTATION_180 -> { x = -dx; y = -dy }
            Surface.ROTATION_270 -> { x = dy; y = -dx }
            else -> { x = dx; y = dy }
        }
        if (e.sensor.type == Sensor.TYPE_GRAVITY) {
            // The sensor reports the reaction force, so gravity points the other way.
            val dt = if (lastTilt == 0L) 0.02f else ((e.timestamp - lastTilt) / 1e9f).coerceIn(0f, 0.3f)
            lastTilt = e.timestamp
            tilt += (-x / SensorManager.GRAVITY_EARTH - tilt) * (1 - exp(-dt / 0.12f))
        } else if (hypot(x, y) > hypot(ax, ay)) { ax = x; ay = -y }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
}
