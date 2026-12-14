package com.github.codeworkscreativehub.mlauncher

import android.app.Application
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.appcompat.app.AppCompatDelegate
import com.github.codeworkscreativehub.common.AppLogger
import com.github.codeworkscreativehub.common.CrashHandler
import com.github.codeworkscreativehub.mlauncher.data.Constants
import com.github.codeworkscreativehub.mlauncher.data.Prefs
import com.github.codeworkscreativehub.mlauncher.helper.FontManager
import com.github.codeworkscreativehub.mlauncher.helper.IconCacheTarget
import com.github.codeworkscreativehub.mlauncher.helper.IconPackHelper
import org.json.JSONObject
import java.util.concurrent.Executors

class Mlauncher : Application() {
    companion object {
        private var appContext: Context? = null
        private const val COGNITIVE_OS_SEEDED = "COGNITIVE_OS_SEEDED"

        fun getContext(): Context {
            return appContext ?: throw IllegalStateException(
                "Mlauncher not initialized. Ensure Mlauncher.initialize(context) is called early."
            )
        }

        fun initialize(context: Context) {
            if (appContext != null) return // already initialized
            appContext = context

            val prefs = Prefs(context)

            if (isCognitiveOs(context)) {
                seedCognitiveOsDefaults(context, prefs)
                enforceAppWhitelist(context, prefs)
            }

            // 🌓 Set theme mode once at app startup
            val themeMode = when (prefs.appTheme) {
                Constants.Theme.Light -> AppCompatDelegate.MODE_NIGHT_NO
                Constants.Theme.Dark -> AppCompatDelegate.MODE_NIGHT_YES
                Constants.Theme.System -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            AppCompatDelegate.setDefaultNightMode(themeMode)

            // Optional: preload icons, init crash handler, etc. if needed
            val executor = Executors.newSingleThreadExecutor()
            executor.execute {
                if (prefs.iconPackHome == Constants.IconPacks.Custom) {
                    IconPackHelper.preloadIcons(appContext!!, prefs.customIconPackHome, IconCacheTarget.HOME)
                }

                if (prefs.iconPackAppList == Constants.IconPacks.Custom) {
                    IconPackHelper.preloadIcons(appContext!!, prefs.customIconPackAppList, IconCacheTarget.APP_LIST)
                }
            }

            Thread.setDefaultUncaughtExceptionHandler(CrashHandler(appContext!!))

            CrashHandler.logUserAction("App Launched")

            FontManager.reloadFont(context)
        }

        private fun isCognitiveOs(context: Context): Boolean {
            return try {
                val resId = context.resources.getIdentifier("is_cognitive_os", "bool", context.packageName)
                resId != 0 && context.resources.getBoolean(resId)
            } catch (_: Exception) {
                false
            }
        }

        private fun seedCognitiveOsDefaults(context: Context, prefs: Prefs) {
            if (prefs.prefsNormal.getBoolean(COGNITIVE_OS_SEEDED, false)) return

            try {
                val resId = context.resources.getIdentifier("cognitive_os_defaults", "raw", context.packageName)
                if (resId == 0) return

                val json = context.resources.openRawResource(resId)
                    .bufferedReader()
                    .use { it.readText() }

                prefs.loadFromString(json)
                prefs.setOnboardingCompleted(true)

                setLockScreenWallpaper(context)

                prefs.prefsNormal.edit().putBoolean(COGNITIVE_OS_SEEDED, true).apply()

                AppLogger.d("CognitiveOS", "Defaults seeded from cognitive_os_defaults.json")
            } catch (e: Exception) {
                AppLogger.e("CognitiveOS", "Failed to seed defaults", e)
            }
        }

        private fun enforceAppWhitelist(context: Context, prefs: Prefs) {
            try {
                val resId = context.resources.getIdentifier(
                    "cognitive_os_app_whitelist", "raw", context.packageName
                )
                if (resId == 0) return

                val json = context.resources.openRawResource(resId)
                    .bufferedReader().use { it.readText() }
                val whitelistArray = JSONObject(json).getJSONArray("whitelist")
                val whitelist = mutableSetOf<String>()
                for (i in 0 until whitelistArray.length()) {
                    whitelist.add(whitelistArray.getString(i))
                }

                val pm = context.packageManager
                val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val launchableApps = pm.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)

                val toHide = mutableSetOf<String>()
                for (ri in launchableApps) {
                    val pkg = ri.activityInfo.packageName
                    if (pkg !in whitelist) {
                        toHide.add(pkg)
                    }
                }

                if (toHide.isNotEmpty()) {
                    val current = prefs.hiddenApps
                    current.addAll(toHide)
                    prefs.hiddenApps = current
                    AppLogger.d("CognitiveOS", "Whitelist enforced: ${toHide.size} apps hidden")
                }
            } catch (e: Exception) {
                AppLogger.e("CognitiveOS", "Failed to enforce app whitelist", e)
            }
        }

        private fun setLockScreenWallpaper(context: Context) {
            try {
                val resId = context.resources.getIdentifier("lockscreen_contact", "raw", context.packageName)
                if (resId == 0) return

                val bitmap = BitmapFactory.decodeResource(context.resources, resId) ?: return
                val wm = WallpaperManager.getInstance(context)
                wm.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)
                bitmap.recycle()

                AppLogger.d("CognitiveOS", "Lock screen wallpaper set")
            } catch (e: Exception) {
                AppLogger.e("CognitiveOS", "Failed to set lock screen wallpaper", e)
            }
        }
    }
}
