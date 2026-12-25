package io.github.fkequkq.seasonfall

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap

/** Apps in which the overlay disappears and nothing is read or captured. Safe to use from any thread. */
class Blacklist(context: Context) {
    /** Separate from the other settings, so "reset to default" never clears it. */
    val prefs: SharedPreferences = context.getSharedPreferences("blacklist", Context.MODE_PRIVATE)
    private val packages = context.packageManager
    private val cache = ConcurrentHashMap<String, Boolean>()

    operator fun contains(pkg: String): Boolean = cache.getOrPut(pkg) {
        pkg in ALWAYS || (if (prefs.contains(pkg)) prefs.getBoolean(pkg, false) else isSensitive(pkg, label(pkg)))
    }

    /** The user's choice wins over the built-in suggestion. */
    fun set(pkg: String, blocked: Boolean) {
        prefs.edit().putBoolean(pkg, blocked).apply()
        cache[pkg] = blocked
    }

    fun forget() = cache.clear()

    private fun label(pkg: String) = runCatching {
        packages.getApplicationLabel(packages.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault("")

    companion object {
        /** System dialogs that grant permissions or install apps must never be covered. */
        val ALWAYS = setOf(
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.packageinstaller", "com.google.android.packageinstaller", "com.miui.packageinstaller",
            "com.lbe.security.miui",
        )
        private val PACKAGE_PARTS = listOf(
            "bank", "alipay", "unionpay", "mipay", "paypal", "wallet", "authenticator", "bitwarden", "onepassword",
            "agilebits", "lastpass", "keepass", "dashlane", "enpass",
        )
        private val LABEL_PARTS = listOf(
            "银行", "支付", "钱包", "证券", "密码", "验证器", "身份验证", "bank", "wallet", "authenticator", "password",
        )

        fun isSensitive(pkg: String, label: String): Boolean {
            val p = pkg.lowercase()
            val l = label.lowercase()
            return PACKAGE_PARTS.any { it in p } || LABEL_PARTS.any { it in l }
        }
    }
}
