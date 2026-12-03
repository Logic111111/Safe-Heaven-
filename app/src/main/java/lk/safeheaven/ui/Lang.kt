package lk.safeheaven.ui

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * In-app language: English, Sinhala, Tamil, or the phone's default (""). Android 13+ stores it as the
 * system per-app language; older phones keep it in prefs and wrap each context with [wrap].
 */
object Lang {
    val options = listOf("" to "", "en" to "English", "si" to "සිංහල", "ta" to "தமிழ்")
    private const val KEY = "language"

    fun current(ctx: Context): String =
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.getSystemService(LocaleManager::class.java).applicationLocales.get(0)?.language.orEmpty()
        } else {
            prefs(ctx).getString(KEY, "").orEmpty()
        }

    fun set(activity: Activity, tag: String) {
        prefs(activity).edit().putString(KEY, tag).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            // The system restarts the activity in the new language.
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else {
            activity.recreate()
        }
    }

    /** Android 10-12: applies the saved language to an Application / Activity / Service base context. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = prefs(base).getString(KEY, "").orEmpty()
        if (tag.isEmpty()) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val cfg = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(cfg)
    }

    // Read straight from the file: attachBaseContext runs before Prefs (which needs applicationContext) is usable.
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("safe_heaven", Context.MODE_PRIVATE)
}
