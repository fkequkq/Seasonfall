package com.snowtouch.probe

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import java.text.Collator
import java.util.Locale
import kotlin.concurrent.thread

/** Lets the user choose apps in which nothing falls. */
class BlacklistActivity : Page("不飘落的应用") {
    private class App(val pkg: String, val label: String, val icon: Drawable)

    private lateinit var blacklist: Blacklist
    private var all: List<App> = emptyList()
    private var shown: List<App> = emptyList()
    private val adapter = Adapter()

    override fun body(root: LinearLayout) {
        showSmallTitle()
        // Otherwise the search field would take the focus when the page opens.
        root.isFocusableInTouchMode = true
        blacklist = Blacklist(this)
        val pad = dp(16)
        root.addView(text(13f, R.color.text_weak, "打开开关的应用里不飘落，也不会读取界面或截屏。银行、支付、密码类应用已默认打开。").apply {
            setPadding(dp(28), dp(4), dp(28), dp(12)); setLineSpacing(0f, 1.15f)
        })
        fun rounded(r: Float) = GradientDrawable().apply { cornerRadius = dp(r); setColor(getColor(R.color.card)) }
        val search = EditText(this).apply {
            hint = "搜索应用"; isSingleLine = true; textSize = 16f; background = rounded(16f)
            setTextColor(getColor(R.color.text)); setHintTextColor(getColor(R.color.text_weak)); setPadding(pad, 0, pad, 0)
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(46)).apply { setMargins(dp(12), 0, dp(12), dp(12)) })
        val empty = text(14f, R.color.text_weak, "正在读取应用…").apply { gravity = Gravity.CENTER; setPadding(pad, pad * 2, pad, pad) }
        val list = ListView(this).apply {
            divider = null; isVerticalScrollBarEnabled = false; background = rounded(18f); clipToOutline = true
            selector = ColorDrawable(getColor(R.color.pressed))
            adapter = this@BlacklistActivity.adapter
            setOnItemClickListener { _, row, i, _ -> toggle(shown[i], row as Row) }
        }
        root.addView(empty, LinearLayout.LayoutParams(-1, -2))
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(12), 0, dp(12), dp(12)) })
        list.emptyView = empty
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable) = filter(s.toString())
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        })
        thread {
            val apps = load()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                all = apps
                empty.text = "没有找到应用"
                filter(search.text.toString())
            }
        }
    }

    private fun load(): List<App> {
        val pm = packageManager
        val order = Collator.getInstance(Locale.CHINA)
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != packageName }
            .map { App(it.activityInfo.packageName, it.activityInfo.applicationInfo.loadLabel(pm).toString(), it.loadIcon(pm)) }
            // Chosen apps first; the order stays put while the page is open.
            .sortedWith(compareByDescending<App> { it.pkg in blacklist }.then { a, b -> order.compare(a.label, b.label) })
    }

    private fun filter(text: String) {
        val q = text.trim()
        shown = if (q.isEmpty()) all else all.filter { it.label.contains(q, true) || it.pkg.contains(q, true) }
        adapter.notifyDataSetChanged()
    }

    private fun toggle(app: App, row: Row) {
        blacklist.set(app.pkg, app.pkg !in blacklist)
        row.show(app, animate = true)
    }

    private inner class Row : LinearLayout(this@BlacklistActivity) {
        private val icon = ImageView(context)
        private val label = text(16f, R.color.text).apply { typeface = MEDIUM; setPadding(dp(14), 0, dp(12), 0) }
        // The whole row is the touch target.
        private val toggle = Toggle(context, false)
        private var on = false
        init {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(62)
            setPadding(dp(16), 0, dp(16), 0)
            addView(icon, LayoutParams(dp(38), dp(38)))
            addView(label, LayoutParams(0, -2, 1f))
            addView(toggle, LayoutParams(dp(49), dp(28)))
        }

        fun show(app: App, animate: Boolean) {
            icon.setImageDrawable(app.icon)
            label.text = app.label
            on = app.pkg in blacklist
            toggle.set(on, animate)
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.Switch"
            info.isCheckable = true
            @Suppress("DEPRECATION")
            info.isChecked = on
        }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = shown[i].pkg.hashCode().toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? Row ?: Row()
            row.show(shown[i], animate = false)
            return row
        }
    }
}
