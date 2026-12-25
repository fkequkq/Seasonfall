package com.snowtouch.probe

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.text.Collator
import java.util.Locale
import kotlin.concurrent.thread

/** Lets the user choose apps in which it does not snow. */
class BlacklistActivity : Activity() {
    private class App(val pkg: String, val label: String, val icon: Drawable)

    private lateinit var blacklist: Blacklist
    private var all: List<App> = emptyList()
    private var shown: List<App> = emptyList()
    private val adapter = Adapter()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        blacklist = Blacklist(this)
        val pad = dp(16)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        col.addView(TextView(this).apply {
            text = "勾选的应用里不下雪，也不会读取界面或截屏。银行、支付、密码类应用已默认勾选。"
            textSize = 15f; setPadding(pad, pad, pad, 0)
        })
        val search = EditText(this).apply { hint = "搜索应用"; isSingleLine = true }
        col.addView(search, LinearLayout.LayoutParams(-1, -2).apply { setMargins(pad, 0, pad, 0) })
        val empty = TextView(this).apply { text = "正在读取应用…"; gravity = Gravity.CENTER; setPadding(pad, pad * 2, pad, pad) }
        val list = ListView(this).apply {
            adapter = this@BlacklistActivity.adapter
            setOnItemClickListener { _, _, i, _ -> toggle(shown[i]) }
        }
        col.addView(empty, LinearLayout.LayoutParams(-1, -2))
        col.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        list.emptyView = empty
        setContentView(col)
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

    private fun toggle(app: App) {
        blacklist.set(app.pkg, app.pkg !in blacklist)
        adapter.notifyDataSetChanged()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private inner class Row : LinearLayout(this@BlacklistActivity) {
        val icon = ImageView(context)
        val label = TextView(context).apply { textSize = 16f; setPadding(dp(14), 0, dp(8), 0) }
        // The whole row is the touch target.
        val box = CheckBox(context).apply { isClickable = false; isFocusable = false }
        init {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPadding(dp(16), 0, dp(12), 0)
            addView(icon, LayoutParams(dp(38), dp(38)))
            addView(label, LayoutParams(0, -2, 1f))
            addView(box)
        }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = shown[i].pkg.hashCode().toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? Row ?: Row()
            val app = shown[i]
            row.icon.setImageDrawable(app.icon)
            row.label.text = app.label
            row.box.isChecked = app.pkg in blacklist
            return row
        }
    }
}
