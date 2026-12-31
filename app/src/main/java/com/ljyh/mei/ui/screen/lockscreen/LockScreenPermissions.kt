package com.ljyh.mei.ui.screen.lockscreen

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 锁屏界面需要的系统前置条件，以及对应的跳转。
 *
 * 应用无法给自己授权：
 * - 「显示悬浮窗」（SYSTEM_ALERT_WINDOW）是 appop，必须由用户在系统页打开；
 * - ColorOS / HyperOS 的「锁屏显示」「后台弹出界面」是厂商私有开关，没有公开 API 读状态，更没有 API 打开。
 *
 * 所以这里做三件事：判断能判断的、跳到最近的那一页、记住上次锁屏有没有真的弹出来。
 */
object LockScreenPermissions {

    /** 上次息屏后锁屏界面没有真正到前台（被系统拦下）。设置页据此给出明确提示。 */
    @Volatile
    var lastLaunchFailed: Boolean = false

    fun hasOverlayPermission(context: Context): Boolean =
        runCatching { Settings.canDrawOverlays(context) }.getOrDefault(true)

    fun hasFullScreenIntentPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() != false
        }.getOrDefault(true)
    }

    private fun isMaker(vararg names: String): Boolean =
        names.any { Build.MANUFACTURER.equals(it, ignoreCase = true) }

    val isColorOs: Boolean get() = isMaker("OPPO", "OnePlus", "realme")
    val isMiui: Boolean get() = isMaker("Xiaomi", "Redmi", "Poco")

    /** 这两类 ROM 上还有两项私有开关读不到状态，打开锁屏开关时必须让用户自己确认一次。 */
    val needsVendorConfirmation: Boolean get() = isColorOs || isMiui

    /** 只要有一条通路可用，息屏后就能自动弹出锁屏界面。 */
    fun canShowFromBackground(context: Context): Boolean =
        hasOverlayPermission(context) || hasFullScreenIntentPermission(context)

    /**
     * 优先跳最短路径：缺悬浮窗 → 悬浮窗页；缺全屏通知 → 全屏通知页；
     * 两者都有（或读不到）时落到厂商权限页：MIUI 的权限编辑器，或 ColorOS 的权限管理页。
     */
    fun settingsIntent(context: Context): Intent {
        val uri = Uri.parse("package:${context.packageName}")
        return when {
            !hasOverlayPermission(context) -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri)
            !hasFullScreenIntentPermission(context) ->
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, uri)
            isMiui -> Intent("miui.intent.action.APP_PERM_EDITOR")
                .setPackage("com.miui.securitycenter")
                .putExtra("extra_pkgname", context.packageName)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
                // ColorOS 认这个标记：直接落到权限管理页，而不是先停在应用详情。
                .putExtra("isGetPermission", true)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun openSettings(context: Context): Boolean =
        runCatching { context.startActivity(settingsIntent(context)) }.isSuccess ||
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
}
