package io.github.fkequkq.seasonfall

import android.content.Intent
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast

/** Explains the one permission the app needs and leads to it. Closes by itself once it is granted. */
class GuideActivity : Page("开启 Seasonfall", back = false) {
    private lateinit var action: View
    private val watch = object : Runnable {
        override fun run() {
            if (FallService.instance != null) {
                Toast.makeText(this@GuideActivity, "已开启，看看屏幕", Toast.LENGTH_SHORT).show()
                finish()
            } else action.postDelayed(this, 400)
        }
    }

    override fun fill() {
        content.addView(LinearLayout(this).apply {
            for (s in Season.entries) addView(SeasonPicture(context, s), LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(6), 0, dp(6), 0) })
            setPadding(dp(8), 0, dp(8), dp(14))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        })
        val again = Settings(this).ran
        content.addView(text(15f, R.color.text_weak, if (again) "无障碍权限被关掉了，多半是手机清理后台时把 Seasonfall 强行停止了。重新打开一次就能继续。" else "要让花瓣和雪落在图标、卡片上，需要知道它们在屏幕的哪里。安卓把这项能力放在“无障碍”里，只能由你亲手打开。").apply {
            setPadding(dp(16), 0, dp(16), dp(16)); setLineSpacing(0f, 1.2f)
        })
        card(
            step(1, "点下面的“去开启”", "会打开系统的无障碍设置"),
            step(2, "找到 Seasonfall", "一般在“已下载的应用”或“已安装的服务”里"),
            step(3, "打开开关并确认", "有的手机要等几秒倒计时，然后回到这里"),
        )
        if (again) card(Row(this, "怎样不再被清理", "给它加锁，并放开后台限制").link { startActivity(Intent(this, KeepActivity::class.java)) })
        // Since Android 13, apps that do not come from a store need this extra consent.
        if (Build.VERSION.SDK_INT >= 33) card(
            Row(this, "提示“受限设置”？", "点这里打开应用信息，在右上角菜单里选“允许受限设置”，再回来开启").link { Access.openAppInfo(this) })
        card(Row(this, "只看位置，不看内容", "不读取文字。偶尔截一次屏来判断物体轮廓，只在内存里用，用完立即丢弃。应用没有联网权限。"))
    }

    private fun step(n: Int, title: String, more: String) = Row(this, title, more).apply {
        addView(text(15f, R.color.accent, "$n").apply { typeface = MEDIUM; gravity = Gravity.CENTER; background = rounded(14f, R.color.track) },
            0, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(14) })
    }

    /** The buttons stay in view below the scrolling text. */
    override fun body(root: LinearLayout) {
        super.body(root)
        action = button("去开启") { Access.open(this) }
        root.addView(action, LinearLayout.LayoutParams(-1, dp(50)).apply { setMargins(dp(24), dp(8), dp(24), 0) })
        root.addView(text(15f, R.color.text_weak, "以后再说").apply { gravity = Gravity.CENTER; setOnClickListener { finish() } },
            LinearLayout.LayoutParams(-1, dp(48)))
    }

    override fun onResume() { super.onResume(); action.post(watch) }
    override fun onPause() { action.removeCallbacks(watch); super.onPause() }
}
