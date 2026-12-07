package com.omniclipper.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.omniclipper.app.model.AccountSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SettingsStore(context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "omniclipper_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        context.getSharedPreferences("omniclipper_prefs_fallback", Context.MODE_PRIVATE)
    }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AccountSettings> = _settings.asStateFlow()

    private fun load(): AccountSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AccountSettings()
        return runCatching { json.decodeFromString<AccountSettings>(raw) }
            .getOrDefault(AccountSettings())
    }

    fun current(): AccountSettings = _settings.value

    fun update(transform: (AccountSettings) -> AccountSettings) {
        val updated = transform(_settings.value)
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(updated)).apply()
        _settings.value = updated
    }

    companion object {
        private const val KEY_SETTINGS = "account_settings_json"

        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore {
            return instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
