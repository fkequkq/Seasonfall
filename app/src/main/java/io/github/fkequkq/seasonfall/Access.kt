package io.github.fkequkq.seasonfall

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.Secure

/** The accessibility permission: only the user can grant it, in the system settings. */
object Access {
    fun granted(c: Context): Boolean {
        val me = ComponentName(c, FallService::class.java)
        return Secure.getString(c.contentResolver, Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    /** Where the system supports it, our entry in the list is highlighted. */
    fun open(c: Context) {
        val key = ComponentName(c, FallService::class.java).flattenToString()
        c.startActivity(Intent(ACTION_ACCESSIBILITY_SETTINGS)
            .putExtra(":settings:fragment_args_key", key)
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", key) }))
    }

    fun openAppInfo(c: Context) = c.startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null)))
}
