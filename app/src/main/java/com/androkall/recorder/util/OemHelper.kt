package com.androkall.recorder.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log

/**
 * OEM helpers focused on Xiaomi / HyperOS / MIUI — the devices where call capture
 * most often fails because Autostart and battery limits kill the recorder.
 */
object OemHelper {
    private const val TAG = "OemHelper"

    fun manufacturer(): String = Build.MANUFACTURER.orEmpty()

    fun isXiaomiFamily(): Boolean {
        val m = manufacturer().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        return listOf("xiaomi", "redmi", "poco", "blackshark").any {
            m.contains(it) || brand.contains(it)
        }
    }

    fun needsAggressiveOemSetup(): Boolean = isXiaomiFamily() ||
        manufacturer().equals("oppo", true) ||
        manufacturer().equals("realme", true) ||
        manufacturer().equals("vivo", true) ||
        manufacturer().equals("huawei", true) ||
        manufacturer().equals("honor", true) ||
        manufacturer().equals("oneplus", true)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun requestIgnoreBatteryOptimizations(context: Context): Boolean {
        if (isIgnoringBatteryOptimizations(context)) return true
        return try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Battery opt request failed: ${e.message}")
            openAppBatterySettings(context)
        }
    }

    fun openAppBatterySettings(context: Context): Boolean {
        val intents = mutableListOf(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        )
        if (isXiaomiFamily()) {
            intents.add(
                0,
                Intent().setComponent(
                    ComponentName(
                        "com.miui.powerkeeper",
                        "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
                    )
                ).putExtra("package_name", context.packageName)
                    .putExtra("package_label", context.applicationInfo.loadLabel(context.packageManager))
            )
        }
        return startFirstAvailable(context, intents)
    }

    /** Opens Xiaomi Autostart manager when possible. */
    fun openAutostartSettings(context: Context): Boolean {
        val intents = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            ),
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
            ).putExtra("extra_pkgname", context.packageName),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        )
        return startFirstAvailable(context, intents)
    }

    fun openOtherPermissions(context: Context): Boolean {
        val intents = listOf(
            Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                .putExtra("extra_pkgname", context.packageName),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        )
        return startFirstAvailable(context, intents)
    }

    private fun startFirstAvailable(context: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    return true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Intent failed ${intent.component}: ${e.message}")
            }
        }
        return false
    }
}
