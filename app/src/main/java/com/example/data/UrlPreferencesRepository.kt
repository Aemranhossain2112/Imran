package com.example.data

import android.content.Context
import androidx.core.content.edit
import com.example.ui.WebViewDefaults

class UrlPreferencesRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    fun loadHomeUrl(): String {
        return prefs.getString(KEY_HOME_URL, null)
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: WebViewDefaults.DEFAULT_APP_URL
    }

    fun saveHomeUrl(url: String) {
        prefs.edit { putString(KEY_HOME_URL, url) }
    }

    fun resetHomeUrl(): String {
        prefs.edit { remove(KEY_HOME_URL) }
        return WebViewDefaults.DEFAULT_APP_URL
    }

    private companion object {
        const val PREFS_NAME = "web_app_shell_prefs"
        const val KEY_HOME_URL = "configured_home_url"
    }
}
