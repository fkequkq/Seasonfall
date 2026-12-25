package io.github.fkequkq.seasonfall

import android.content.Context
import android.content.SharedPreferences
import io.github.fkequkq.seasonfall.physics.SnowConfig

/** User settings; the running service listens for changes, so they apply immediately. */
class Settings(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("snow", Context.MODE_PRIVATE)

    class Slider(val key: String, val label: String, val default: Int)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()

    /** The orb that sends out shock waves. Whoever had hidden the broom before it does not get it uninvited. */
    var orb: Boolean
        get() = prefs.getBoolean("orb", prefs.getBoolean("broom", true))
        set(v) = prefs.edit().putBoolean("orb", v).apply()

    /** Where the orb was put, as shares of the screen. */
    val orbX get() = prefs.getFloat("orbX", 1f)
    val orbY get() = prefs.getFloat("orbY", 0.66f)
    fun placeOrb(x: Float, y: Float) = prefs.edit().putFloat("orbX", x).putFloat("orbY", y).apply()

    /** 60 FPS also when only flakes are falling. */
    var smooth: Boolean
        get() = prefs.getBoolean("smooth", false)
        set(v) = prefs.edit().putBoolean("smooth", v).apply()

    /** The season follows the date. Whoever chose one before this existed keeps it. */
    var auto: Boolean
        get() = prefs.getBoolean("auto", !prefs.contains("season"))
        set(v) = prefs.edit().putBoolean("auto", v).apply()

    /** The season chosen by hand. */
    var chosen: Season
        get() = Season.entries.firstOrNull { it.name == prefs.getString("season", null) } ?: Season.today()
        set(v) = prefs.edit().putString("season", v.name).apply()

    /** The season to show now. */
    val season get() = if (auto) Season.today() else chosen

    var debug: Boolean
        get() = prefs.getBoolean("debug", false)
        set(v) = prefs.edit().putBoolean("debug", v).apply()

    /** The service has run before, so a missing permission means that the phone took it back. */
    var ran: Boolean
        get() = prefs.getBoolean("ran", false)
        set(v) = prefs.edit().putBoolean("ran", v).apply()

    /** Whether the page with measurements and test tools is reachable. */
    var developer: Boolean
        get() = prefs.getBoolean("developer", false)
        set(v) = prefs.edit().putBoolean("developer", v).apply()

    fun get(s: Slider) = prefs.getInt(s.key, s.default)
    fun set(s: Slider, v: Int) = prefs.edit().putInt(s.key, v).apply()
    /** Only the adjustments of the effect; what is switched on and which season is chosen stays. */
    fun reset() { val e = prefs.edit(); for (s in ALL) e.remove(s.key); e.remove("smooth").apply() }

    /** Sliders run from 0 to 100. */
    fun apply(c: SnowConfig) {
        c.matter = season.matter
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
        val DENSITY = Slider("density", "飘落数量", 35)
        val SPEED = Slider("speed", "飘落速度", 50)
        val RATE = Slider("rate", "堆积速度", 45)
        val THICKNESS = Slider("thickness", "最大厚度", 50)
        val WIND = Slider("wind", "风力", 27)
        val SHAKE = Slider("shake", "摇晃灵敏", 50)
        val ALL = listOf(DENSITY, SPEED, RATE, THICKNESS, WIND, SHAKE)
    }
}
