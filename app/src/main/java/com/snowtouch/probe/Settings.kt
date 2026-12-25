package com.snowtouch.probe

import android.content.Context
import android.content.SharedPreferences
import com.snowtouch.physics.SnowConfig

/** User settings; the running service listens for changes, so they apply immediately. */
class Settings(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("snow", Context.MODE_PRIVATE)

    class Slider(val key: String, val label: String, val default: Int)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()

    var broom: Boolean
        get() = prefs.getBoolean("broom", true)
        set(v) = prefs.edit().putBoolean("broom", v).apply()

    /** 60 FPS also when only flakes are falling. */
    var smooth: Boolean
        get() = prefs.getBoolean("smooth", false)
        set(v) = prefs.edit().putBoolean("smooth", v).apply()

    var debug: Boolean
        get() = prefs.getBoolean("debug", false)
        set(v) = prefs.edit().putBoolean("debug", v).apply()

    fun get(s: Slider) = prefs.getInt(s.key, s.default)
    fun set(s: Slider, v: Int) = prefs.edit().putInt(s.key, v).apply()
    fun reset() = prefs.edit().clear().apply()

    /** Sliders run from 0 to 100. */
    fun apply(c: SnowConfig) {
        c.flakeCount = 20 + get(DENSITY) * 3
        c.speedScale = 0.5f + get(SPEED) / 100f
        c.accumulationRate = get(RATE).let { it * it / 100f * 0.03f }
        c.maxThickness = 3 + get(THICKNESS) * 0.22f
        c.wind = get(WIND) * 0.3f
        // A higher sensitivity means less grip.
        c.stability = 1.6f - get(SHAKE) * 0.012f
        c.accumulate = get(RATE) > 0
    }

    companion object {
        val DENSITY = Slider("density", "雪量", 35)
        val SPEED = Slider("speed", "飘落速度", 50)
        val RATE = Slider("rate", "积雪速度", 45)
        val THICKNESS = Slider("thickness", "最大厚度", 50)
        val WIND = Slider("wind", "风力", 27)
        val SHAKE = Slider("shake", "摇晃灵敏", 50)
        val ALL = listOf(DENSITY, SPEED, RATE, THICKNESS, WIND, SHAKE)
    }
}
