package io.github.fkequkq.seasonfall

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * How to keep the phone from stopping the app. Cleaning up force-stops it, and Android then withdraws the
 * accessibility permission; no app can prevent that, but the user can exempt it.
 */
class KeepActivity : Page("防止被清理") {
    private lateinit var battery: Row

    override fun fill() {
        content.addView(text(15f, R.color.text_weak, "手机“加速”或划掉后台时，会强行停止应用，安卓随后会关掉它的无障碍权限。做好下面几步，就不容易再被清理。").apply {
            setPadding(dp(16), 0, dp(16), dp(16)); setLineSpacing(0f, 1.2f)
        })
        card(Row(this, "在最近任务里加锁", "最重要的一步。打开最近任务，长按 Seasonfall 的卡片（有的手机是下拉），点小锁。"))
        battery = Row(this, "省电策略", "在应用信息的省电策略里选“无限制”").link { Access.openAppInfo(this) }
        card(
            battery,
            Row(this, "自启动", "找到 Seasonfall 并打开").link { openAutostart() },
        )
    }

    override fun onResume() {
        super.onResume()
        battery.state(if (restricted(this)) "后台受限" else "未受限")
    }

    /** Xiaomi has its own page for this; elsewhere the setting, if any, is found from the app's details. */
    private fun openAutostart() {
        val page = ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        try { startActivity(Intent().setComponent(page)) }
        catch (_: ActivityNotFoundException) { Access.openAppInfo(this) }
        catch (_: SecurityException) { Access.openAppInfo(this) }
    }

    companion object {
        fun restricted(c: Context) = c.getSystemService(ActivityManager::class.java).isBackgroundRestricted
    }
}
