package com.ljyh.mei.ui.screen.lockscreen

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 锁屏界面的系统前置条件。
 *
 * Android 10+ 禁止后台（这里是 [com.ljyh.mei.playback.MusicService]）直接启动界面，
 * 只有两条合法通路：
 * 1. 已授予「显示在其他应用上层」（SYSTEM_ALERT_WINDOW）—— 后台可直接启动 Activity；
 * 2. 走全屏通知（setFullScreenIntent）—— 由系统在锁屏之上展示，需要「全屏通知」开关（Android 14+）。
 *
 * 两条都没有时，界面只能等用户自己点开应用才出现，表现就是「得去应用详情里手动开权限」。
 * 这里把两件事收在一起：判断缺什么、以及一键跳到对应的系统设置页。
 */
object LockScreenPermissions {

    fun hasOverlayPermission(context: Context): Boolean =
        runCatching { Settings.canDrawOverlays(context) }.getOrDefault(true)

    fun hasFullScreenIntentPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() != false
        }.getOrDefault(true)
    }

    /** 只要有一条通路可用，息屏后就能自动弹出锁屏界面。 */
    fun canShowFromBackground(context: Context): Boolean =
        hasOverlayPermission(context) || hasFullScreenIntentPermission(context)

    /**
     * 优先跳最短路径：缺悬浮窗 → 悬浮窗页；缺全屏通知 → 全屏通知页；
     * 都齐全但仍不生效时退到应用详情（ColorOS / HyperOS 的「锁屏显示」「后台弹出界面」只在那里）。
     */
    fun settingsIntent(context: Context): Intent {
        val uri = Uri.parse("package:${context.packageName}")
        val intent = when {
            !hasOverlayPermission(context) -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri)
            !hasFullScreenIntentPermission(context) ->
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, uri)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
