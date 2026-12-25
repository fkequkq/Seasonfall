package io.github.fkequkq.seasonfall

import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar

/** How much falls, how fast, and how it piles up. */
class TuningActivity : Page("效果调节") {
    private val settings by lazy { Settings(this) }

    override fun fill() {
        caption("飘落")
        card(slider(Settings.DENSITY), slider(Settings.SPEED), slider(Settings.WIND))
        caption("堆积")
        card(slider(Settings.RATE), slider(Settings.THICKNESS))
        caption("手感")
        card(slider(Settings.SHAKE), Row(this, "动画更流畅", "平时也保持 60 帧，会更耗电").switch(settings.smooth) { settings.smooth = it })
        card(Row(this, "恢复默认").tap {
            settings.reset()
            // Everything below the large title is built again with the new values.
            content.removeViews(1, content.childCount - 1)
            fill()
        })
    }

    private fun slider(s: Settings.Slider): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(8))
        addView(text(16f, R.color.text, s.label).apply { typeface = MEDIUM; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        addView(SeekBar(context).apply {
            max = 100
            thumb = null; background = null; splitTrack = false
            progressDrawable = SliderBar(context)
            setPadding(0, 0, 0, 0)
            progress = settings.get(s)
            contentDescription = s.label
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, v: Int, user: Boolean) { if (user) settings.set(s, v) }
                override fun onStartTrackingTouch(b: SeekBar) = Unit
                override fun onStopTrackingTouch(b: SeekBar) = Unit
            })
        }, LinearLayout.LayoutParams(-1, dp(44)))
    }
}
