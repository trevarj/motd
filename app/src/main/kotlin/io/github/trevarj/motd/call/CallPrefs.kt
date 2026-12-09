package io.github.trevarj.motd.call

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.callDataStore by preferencesDataStore("calls")
private val callsEnabledKey = booleanPreferencesKey("enabled")
private val providerKeys = configurableCallProviders.associateWith { stringPreferencesKey("provider_${it.name.lowercase()}") }

@Singleton
class CallPrefs
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val store = context.callDataStore
        private val data =
            store.data.catch { error ->
                if (error !is IOException) throw error
                Log.w("CallPrefs", "Could not read optional call preferences", error)
                emit(emptyPreferences())
            }

        internal val providerBases: Flow<Map<CallProvider, String>> = data.map { it.readProviderBases() }.distinctUntilChanged()

        val enabled: Flow<Boolean> = data.map { it[callsEnabledKey] ?: false }.distinctUntilChanged()

        suspend fun setEnabled(enabled: Boolean) {
            store.edit { it[callsEnabledKey] = enabled }
        }

        internal suspend fun setProviderBase(
            provider: CallProvider,
            base: String?,
        ) {
            val key = requireNotNull(providerKeys[provider]) { "This call provider cannot be configured" }
            val url = base?.trim()
            require(url == null || validCallProviderBase(url)) { "Expected a credential-free HTTPS provider base" }
            store.edit { prefs ->
                if (url == null) prefs.remove(key) else prefs[key] = url
            }
        }
    }

private fun Preferences.readProviderBases(): Map<CallProvider, String> =
    buildMap {
        for ((provider, key) in providerKeys) {
            this@readProviderBases[key]?.let { put(provider, it) }
        }
    }
