package io.github.fkequkq.seasonfall

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate

class MainActivity : Page("Seasonfall", back = false) {
    private val settings by lazy { Settings(this) }
    private lateinit var permission: LinearLayout
    private lateinit var advice: TextView
    private lateinit var auto: Row
    private lateinit var manual: Row
    private lateinit var developer: Row
    private var openedAt = 0L
    private var taps = 0
    private val refresh = object : Runnable {
        override fun run() { update(); content.postDelayed(this, 1000) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // Without the permission nothing can fall, so opening the app starts with how to grant it.
        if (state == null && !Access.granted(this)) open(GuideActivity::class.java)
    }

    override fun fill() {
        permission = card(permissionCard())
        card(Row(this, "开启飘落", "来回晃动手机，可以清空屏幕").switch(settings.enabled) { settings.enabled = it })

        caption("季节")
        val picker = SeasonPicker(this, settings.chosen) { settings.chosen = it }
        fun choose(a: Boolean) {
            settings.auto = a
            auto.choose(a); manual.choose(!a)
            picker.visibility = if (a) View.GONE else View.VISIBLE
        }
        auto = Row(this, "自动切换").choice(settings.auto) { choose(true) }
        manual = Row(this, "手动选择").choice(!settings.auto) { choose(false) }
        picker.visibility = if (settings.auto) View.GONE else View.VISIBLE
        card(auto, manual, picker)

        caption("互动与效果")
        card(
            Row(this, "魔法光球", "点一下发出冲击波，弹开所有东西；拖动可以放到任意位置").switch(settings.orb) { settings.orb = it },
            Row(this, "效果调节").link { open(TuningActivity::class.java) },
            Row(this, "不飘落的应用").link { open(BlacklistActivity::class.java) },
        )

        caption("其他")
        developer = Row(this, "开发者选项").link { open(DeveloperActivity::class.java) }
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        card(
            Row(this, "无障碍权限").link("已开启") { Access.open(this) }.also { access = it },
            Row(this, "防止被清理").link { open(KeepActivity::class.java) }.also { keep = it },
            Row(this, "版本", "完全离线，不收集任何信息").tap { countTap() }.also { it.addView(text(14f, R.color.text_weak, version)) },
            developer,
        )
    }

    private lateinit var access: Row
    private lateinit var keep: Row

    private fun permissionCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        addView(text(17f, R.color.text, "还差一步").apply { typeface = MEDIUM })
        advice = text(14f, R.color.text_weak).apply { setPadding(0, dp(6), 0, dp(14)); setLineSpacing(0f, 1.15f) }
        addView(advice)
        addView(button("去开启") { if (Access.granted(context)) Access.open(context) else open(GuideActivity::class.java) },
            LinearLayout.LayoutParams(-1, dp(46)))
    }

    private fun open(page: Class<*>) = startActivity(Intent(this, page))

    /** Like the phone's own hidden options: five taps on the version. */
    private fun countTap() {
        if (settings.developer || ++taps < 5) return
        settings.developer = true
        Toast.makeText(this, "已打开开发者选项", Toast.LENGTH_SHORT).show()
        update()
    }

    override fun onResume() { super.onResume(); openedAt = SystemClock.uptimeMillis(); content.post(refresh) }
    override fun onPause() { content.removeCallbacks(refresh); super.onPause() }

    private fun update() {
        val allowed = Access.granted(this)
        // The service needs a moment to start; only then is its absence worth a message.
        val works = FallService.instance != null || (allowed && SystemClock.uptimeMillis() - openedAt < 4000)
        permission.visibility = if (works) View.GONE else View.VISIBLE
        val said = when {
            allowed -> "无障碍权限开着，但服务没有运行。请把它关掉，再重新打开一次。"
            else -> "在无障碍设置里打开 Seasonfall，才能落在图标和卡片上。"
        }
        if (advice.text.toString() != said) advice.text = said
        access.state(if (works) "已开启" else if (allowed) "未运行" else "未开启")
        keep.state(if (KeepActivity.restricted(this)) "后台受限" else "")
        val next = SolarTerms.nextChange(LocalDate.now())
        val s = SolarTerms.season(next)
        auto.summary = "现在是${Season.today().label}，${next.monthValue} 月 ${next.dayOfMonth} 日${s.term}换成${s.label}"
        developer.visibility = if (settings.developer) View.VISIBLE else View.GONE
    }
}
