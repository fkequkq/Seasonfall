package io.github.fkequkq.seasonfall

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.widget.TextView

/** Measurements and test tools, hidden until asked for. */
class DeveloperActivity : Page("开发者选项") {
    private val settings by lazy { Settings(this) }
    private lateinit var report: TextView
    private val refresh = object : Runnable {
        override fun run() { update(); report.postDelayed(this, 1000) }
    }

    override fun fill() {
        card(
            Row(this, "显示识别结果", "用线框标出识别到的物体").switch(settings.debug) { settings.debug = it },
            Row(this, "测试场景").link { startActivity(Intent(this, SceneActivity::class.java)) },
        )
        caption("运行数据")
        report = text(13f, R.color.text_weak).apply { setPadding(dp(16), dp(14), dp(16), dp(14)); setLineSpacing(0f, 1.3f) }
        card(report)
        card(Row(this, "清空统计").tap { Stats.reset(); update() })
        card(Row(this, "隐藏开发者选项").tap { settings.debug = false; settings.developer = false; finish() })
    }

    override fun onResume() { super.onResume(); report.post(refresh) }
    override fun onPause() { report.removeCallbacks(refresh); super.onPause() }

    private fun update() {
        val up = Stats.connectedAt.let { if (it == 0L) "未连接" else "已运行 ${(SystemClock.elapsedRealtime() - it) / 1000} 秒" }
        report.text = """
            |${Build.MODEL}, Android ${Build.VERSION.RELEASE}，服务$up
            |CPU 占单核 ${Stats.cpuPercent()}%
            |帧间隔 ${Stats.frameMs.summary("ms")}
            |物理 ${Stats.physicsMs.summary("ms")}
            |绘制 ${Stats.drawMs.summary("ms")}
            |扫描 ${Stats.scanMs.summary("ms")}
            |跟随查询 ${Stats.pollMs.summary("ms")}
            |节点 ${Stats.rawNodes} → 物体 ${Stats.objects}（${Stats.scene}）
        """.trimMargin()
    }
}
