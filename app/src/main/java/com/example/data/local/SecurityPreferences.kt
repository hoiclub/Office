package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.PaperSizeOption
import com.example.domain.model.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom

private val Context.securityDataStore: DataStore<Preferences> by preferencesDataStore(name = "office_security_prefs")

data class SecuritySettings(
    val pinLockEnabled: Boolean = false,
    val hasPinConfigured: Boolean = false,
    val defaultReadOnlyImport: Boolean = false,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val defaultPaperSize: PaperSizeOption = PaperSizeOption.A4
)

class SecurityPreferences(private val context: Context) {

    private object Keys {
        val PIN_LOCK_ENABLED = booleanPreferencesKey("pin_lock_enabled")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val DEFAULT_READ_ONLY = booleanPreferencesKey("default_read_only_import")
        val THEME_PREF = stringPreferencesKey("theme_preference")
        val PAPER_SIZE = stringPreferencesKey("default_paper_size")
    }

    val settingsFlow: Flow<SecuritySettings> = context.securityDataStore.data.map { prefs ->
        val pinHash = prefs[Keys.PIN_HASH].orEmpty()
        val themeStr = prefs[Keys.THEME_PREF] ?: ThemePreference.SYSTEM.name
        val paperStr = prefs[Keys.PAPER_SIZE] ?: PaperSizeOption.A4.name
        SecuritySettings(
            pinLockEnabled = (prefs[Keys.PIN_LOCK_ENABLED] ?: false) && pinHash.isNotEmpty(),
            hasPinConfigured = pinHash.isNotEmpty(),
            defaultReadOnlyImport = prefs[Keys.DEFAULT_READ_ONLY] ?: false,
            themePreference = runCatching { ThemePreference.valueOf(themeStr) }.getOrDefault(ThemePreference.SYSTEM),
            defaultPaperSize = runCatching { PaperSizeOption.valueOf(paperStr) }.getOrDefault(PaperSizeOption.A4)
        )
    }

    suspend fun setPin(pin: String) {
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltHex = saltBytes.joinToString("") { "%02x".format(it) }
        val hash = sha256("$saltHex:$pin")
        context.securityDataStore.edit { prefs ->
            prefs[Keys.PIN_SALT] = saltHex
            prefs[Keys.PIN_HASH] = hash
            prefs[Keys.PIN_LOCK_ENABLED] = true
        }
    }

    suspend fun disablePin() {
        context.securityDataStore.edit { prefs ->
            prefs[Keys.PIN_LOCK_ENABLED] = false
            prefs.remove(Keys.PIN_HASH)
            prefs.remove(Keys.PIN_SALT)
        }
    }

    suspend fun verifyPin(pin: String): Boolean {
        var result = false
        context.securityDataStore.edit { prefs ->
            val salt = prefs[Keys.PIN_SALT].orEmpty()
            val expected = prefs[Keys.PIN_HASH].orEmpty()
            result = expected.isNotEmpty() && sha256("$salt:$pin") == expected
        }
        return result
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.securityDataStore.edit { prefs ->
            prefs[Keys.THEME_PREF] = theme.name
        }
    }

    suspend fun setDefaultPaperSize(size: PaperSizeOption) {
        context.securityDataStore.edit { prefs ->
            prefs[Keys.PAPER_SIZE] = size.name
        }
    }

    suspend fun setDefaultReadOnlyImport(enabled: Boolean) {
        context.securityDataStore.edit { prefs ->
            prefs[Keys.DEFAULT_READ_ONLY] = enabled
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
