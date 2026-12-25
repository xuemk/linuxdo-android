package org.linuxdo.android

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import java.util.Locale

/**
 * Per-app language selection (Settings -> Language), persisted in the existing
 * display_preferences file. No AppCompat dependency: [wrap] is applied from
 * attachBaseContext in [App] and [MainActivity], and changing the language
 * recreates the activity so every string resource is re-read.
 *
 * Default is [SYSTEM]: the base context is returned untouched, so existing
 * users keep following their system language exactly as before (Chinese is
 * the default resource in res/values, English lives in res/values-en).
 */
object AppLocale {
    const val SYSTEM = "system"
    const val ENGLISH = "en"
    const val CHINESE = "zh"

    private const val PREFS = "display_preferences"
    private const val KEY = "app_language"

    fun storedLanguage(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, SYSTEM) ?: SYSTEM

    fun setLanguage(context: Context, language: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, language)
            .apply()
    }

    fun wrap(base: Context): Context {
        val language = storedLanguage(base)
        if (language != ENGLISH && language != CHINESE) {
            // Restore the real system locale as default in case a previous
            // explicit choice set it earlier in this process.
            Resources.getSystem().configuration.locales[0]?.let { Locale.setDefault(it) }
            return base
        }
        val locale = Locale.forLanguageTag(language)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        val localized = base.createConfigurationContext(config)
        // createConfigurationContext returns a plain ContextImpl, which would
        // break code that unwraps ContextWrapper to find the host Activity.
        // Keep the original base in the wrapper chain and only swap Resources.
        return object : ContextWrapper(base) {
            override fun getResources(): Resources = localized.resources
        }
    }
}
