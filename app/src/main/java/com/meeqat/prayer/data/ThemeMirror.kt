package com.meeqat.prayer.data

import android.content.Context

/**
 * Keeps the chosen theme available to components that draw outside the Compose tree (remote views).
 *
 * Nothing in the shipped v31 reads this value, so the mirror has no effect on behaviour; it is kept so the
 * setting has one written copy outside the settings store.
 */
object ThemeMirror {
    private const val PREFS = "meeqat_theme_mirror"
    private const val KEY = "theme"

    fun write(ctx: Context, mode: ThemeMode) {
        runCatching {
            ctx.applicationContext.getSharedPreferences(PREFS, 0).edit().putString(KEY, mode.name).apply()
        }
    }

    fun read(ctx: Context): ThemeMode? {
        val raw = ctx.applicationContext.getSharedPreferences(PREFS, 0).getString(KEY, null) ?: return null
        return runCatching { ThemeMode.valueOf(raw) }.getOrNull()
    }
}
