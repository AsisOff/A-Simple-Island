package com.liquidcrystal.app.data

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Spanish/English language selection. On Android 13+ the choice goes through
 * the system per-app locale (so it stays in sync with Android settings); on
 * older versions it is stored locally and applied by [wrap].
 */
object AppLanguage {
    const val SPANISH = "es"
    const val ENGLISH = "en"

    private const val PREFS = "app_locale"
    private const val KEY = "language"

    /** Effective language of this (already wrapped) context, normalized to en/es. */
    fun current(context: Context): String =
        context.resources.configuration.locales[0]?.language?.takeIf { it == ENGLISH } ?: SPANISH

    fun set(context: Context, language: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java)
                ?.applicationLocales = LocaleList.forLanguageTags(language)
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, language).apply()
            (context as? Activity)?.recreate()
        }
    }

    /**
     * Applies the explicit choice, or the fallback rule on first launch:
     * device language when it is English or Spanish, otherwise Spanish.
     * On Android 13+ the system already applies the per-app locale, so this
     * only has an effect when no explicit choice exists (the fallback case).
     */
    fun wrap(base: Context): Context {
        val explicit = explicitLanguage(base)
        val device = base.resources.configuration.locales[0]?.language
        val desired = explicit ?: if (device == ENGLISH) ENGLISH else SPANISH
        if (desired == device) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList.forLanguageTags(desired))
        return base.createConfigurationContext(config)
    }

    private fun explicitLanguage(context: Context): String? {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (locales != null && !locales.isEmpty) return locales[0].language
            return null
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?.let { Locale(it).language }
    }
}
