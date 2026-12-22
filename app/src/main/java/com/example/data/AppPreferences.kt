package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "mogap_voice_prefs")

class AppPreferences(private val context: Context) {
    private val keyDarkTheme = booleanPreferencesKey("dark_theme")
    private val keyLanguage = stringPreferencesKey("ui_language")

    val darkThemeFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[keyDarkTheme] ?: true
    }

    val languageFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[keyLanguage] ?: "fa"
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { it[keyDarkTheme] = enabled }
    }

    suspend fun setLanguage(langCode: String) {
        val safe = if (langCode == "en") "en" else "fa"
        context.dataStore.edit { it[keyLanguage] = safe }
    }
}
