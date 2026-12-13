package com.libra420t.rebootui

import android.content.Context

object AppPrefs {
    private const val PREFS_NAME = "rebootui_prefs"
    private const val KEY_REQUIRE_CONFIRM = "require_confirmation"

    fun requireConfirmation(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_REQUIRE_CONFIRM, true)
    }

    fun setRequireConfirmation(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_REQUIRE_CONFIRM, enabled)
            .apply()
    }
}