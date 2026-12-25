package io.github.fkequkq.seasonfall

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlacklistTest {
    @Test fun moneyAndPasswordAppsAreSuggested() {
        for ((pkg, label) in listOf(
            "com.eg.android.AlipayGphone" to "支付宝", "com.example.a" to "招商银行", "com.unionpay" to "云闪付",
            "com.mipay.wallet" to "钱包", "com.example.b" to "某某证券", "com.x8bit.bitwarden" to "Bitwarden",
            "com.google.android.apps.authenticator2" to "身份验证器", "com.example.c" to "My Bank",
        )) assertTrue(label, Blacklist.isSensitive(pkg, label))
    }

    @Test fun ordinaryAppsAreNot() {
        for ((pkg, label) in listOf(
            "com.tencent.mm" to "微信", "com.miui.player" to "音乐", "com.android.settings" to "设置",
            "com.miui.calculator" to "计算器", "com.example.display" to "Display",
        )) assertFalse(label, Blacklist.isSensitive(pkg, label))
    }
}
