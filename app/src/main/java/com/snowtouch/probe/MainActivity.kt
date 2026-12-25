package com.snowtouch.probe

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.time.LocalDate

class MainActivity : Activity() {
    private lateinit var settings: Settings
    private lateinit var status: TextView
    private lateinit var report: TextView
    private lateinit var season: TextView
    private val refresh = object : Runnable {
        override fun run() { update(); report.postDelayed(this, 1000) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        settings = Settings(this)
        build()
    }

    @Suppress("UseSwitchCompatOrMaterialCode")
    private fun build() {
        val u = resources.displayMetrics.density
        val pad = (20 * u).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        status = TextView(this).apply { textSize = 16f; setPadding(0, 0, 0, pad / 2) }
        col.addView(status)
        fun switch(label: String, value: Boolean, change: (Boolean) -> Unit) = col.addView(Switch(this).apply {
            text = label; textSize = 16f; isChecked = value; minHeight = (48 * u).toInt()
            setOnCheckedChangeListener { _, v -> change(v) }
        })
        fun button(label: String, action: () -> Unit) =
            col.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } })
        fun group(labels: List<String>, checked: Int, change: (Int) -> Unit) = RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
            labels.forEachIndexed { i, label ->
                addView(RadioButton(context).apply { id = i + 1; text = label; textSize = 16f; minHeight = (48 * u).toInt() },
                    RadioGroup.LayoutParams(0, -2, 1f))
            }
            check(checked + 1)
            setOnCheckedChangeListener { _, id -> change(id - 1) }
        }
        val seasons = group(Season.entries.map { it.label }, settings.chosen.ordinal) { settings.chosen = Season.entries[it] }
        seasons.visibility = if (settings.auto) View.GONE else View.VISIBLE
        col.addView(group(listOf("自动切换", "手动选择"), if (settings.auto) 0 else 1) {
            settings.auto = it == 0
            seasons.visibility = if (it == 0) View.GONE else View.VISIBLE
            update()
        })
        season = TextView(this).apply { textSize = 14f; setPadding((8 * u).toInt(), 0, 0, (6 * u).toInt()) }
        col.addView(season)
        col.addView(seasons)
        switch("开启飘落", settings.enabled) { settings.enabled = it }
        switch("显示扫把（点一下自动清扫）", settings.broom) { settings.broom = it }
        switch("动画更流畅（更耗电）", settings.smooth) { settings.smooth = it }
        for (s in Settings.ALL) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = (48 * u).toInt() }
            row.addView(TextView(this).apply { text = s.label; textSize = 15f }, LinearLayout.LayoutParams((96 * u).toInt(), -2))
            row.addView(SeekBar(this).apply {
                max = 100; progress = settings.get(s); contentDescription = s.label
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: SeekBar, v: Int, user: Boolean) { if (user) settings.set(s, v) }
                    override fun onStartTrackingTouch(b: SeekBar) = Unit
                    override fun onStopTrackingTouch(b: SeekBar) = Unit
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            col.addView(row)
        }
        button("不飘落的应用") { startActivity(Intent(this, BlacklistActivity::class.java)) }
        button("恢复默认") { settings.reset(); build() }
        button("无障碍设置") { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("测试场景") { startActivity(Intent(this, SceneActivity::class.java)) }
        switch("显示识别结果（调试）", settings.debug) { settings.debug = it }
        report = TextView(this).apply { textSize = 12f; setOnClickListener { Stats.reset() } }
        col.addView(report)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(col) })
        update()
    }

    override fun onResume() { super.onResume(); report.post(refresh) }
    override fun onPause() { report.removeCallbacks(refresh); super.onPause() }

    private fun update() {
        status.text = if (ProbeService.instance == null) "还没有开启：请在无障碍设置里启用 Seasonfall" else "来回晃手机，就能清空屏幕"
        season.visibility = if (settings.auto) View.VISIBLE else View.GONE
        if (settings.auto) {
            val next = SolarTerms.nextChange(LocalDate.now())
            val s = SolarTerms.season(next)
            season.text = "按节气换季，现在是${Season.today().label}；${next.monthValue} 月 ${next.dayOfMonth} 日${s.term}换成${s.label}"
        }
        val up = Stats.connectedAt.let { if (it == 0L) "未连接" else "已运行 ${(SystemClock.elapsedRealtime() - it) / 1000} 秒" }
        report.text = """
            |${Build.MODEL}, Android ${Build.VERSION.RELEASE}，服务$up
            |CPU 占单核 ${Stats.cpuPercent()}%（清空统计后重新计算）
            |帧间隔 ${Stats.frameMs.summary("ms")}
            |物理 ${Stats.physicsMs.summary("ms")}
            |绘制 ${Stats.drawMs.summary("ms")}
            |扫描 ${Stats.scanMs.summary("ms")}
            |跟随查询 ${Stats.pollMs.summary("ms")}
            |节点 ${Stats.rawNodes} → 物体 ${Stats.objects}（${Stats.scene}）
            |点这里清空统计
        """.trimMargin()
    }
}
