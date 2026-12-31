package com.ljyh.mei.ui.screen.lockscreen

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings

/**
 * 锁屏界面的系统权限入口。
 *
 * 应用不能给自己授权，只负责把用户送到对应页面：
 * - 小米 / HyperOS：直接打开「权限管理 → 其他权限」，用户在那一页自己开启「显示悬浮窗」和「锁屏显示」；
 * - 其它系统：打开本应用的悬浮窗授权页，打不开则退回应用详情。
 */
object LockScreenPermissions {

    fun hasOverlayPermission(context: Context): Boolean =
        runCatching { Settings.canDrawOverlays(context) }.getOrDefault(true)

    fun openSettings(context: Context) {
        if (isXiaomi() && openXiaomiOtherPermissions(context)) return
        val packageUri = Uri.parse("package:${context.packageName}")
        if (start(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri))) return
        start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
    }

    private fun isXiaomi(): Boolean = with(Build.MANUFACTURER) {
        equals("Xiaomi", ignoreCase = true) || equals("Redmi", ignoreCase = true) || equals("Poco", ignoreCase = true)
    }

    private fun openXiaomiOtherPermissions(context: Context): Boolean {
        val base = Intent("miui.intent.action.APP_PERM_EDITOR")
            .putExtra("extra_pkgname", context.packageName)
            .putExtra("extra_package_uid", Process.myUid())
        val explicit = Intent(base)
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
        return start(context, explicit) || start(context, base.setPackage("com.miui.securitycenter"))
    }

    private fun start(context: Context, intent: Intent): Boolean =
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}
