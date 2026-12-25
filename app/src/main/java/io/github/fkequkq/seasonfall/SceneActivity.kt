package io.github.fkequkq.seasonfall

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout

class SceneActivity : Activity() {
    private lateinit var scene: SceneView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        @Suppress("DEPRECATION")
        scene = SceneView(this, MotionInput(this) { windowManager.defaultDisplay.rotation })
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(text: () -> String, action: () -> Unit) {
            val b = Button(this)
            b.text = text(); b.isAllCaps = false; b.textSize = 12f; b.setPadding(0, 0, 0, 0)
            b.setOnClickListener { action(); b.text = text() }
            bar.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        button({ if (scene.scrollMode) "滚动" else "扫雪" }) { scene.scrollMode = !scene.scrollMode }
        button({ if (scene.fastSnow) "大雪" else "小雪" }) { scene.fastSnow = !scene.fastSnow }
        button({ "摇一摇" }) { scene.simulateShake() }
        button({ if (scene.cardVisible) "移卡片" else "放卡片" }) { scene.cardVisible = !scene.cardVisible }
        button({ if (scene.dark) "深色" else "白底" }) { scene.dark = !scene.dark }
        button({ "调试" }) { scene.debug = !scene.debug }
        val root = FrameLayout(this)
        root.addView(scene)
        root.addView(FrameLayout(this).apply { fitsSystemWindows = true; addView(bar) },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); FallService.instance?.setHidden(true); scene.resume() }
    override fun onPause() { scene.pause(); FallService.instance?.setHidden(false); super.onPause() }
}
