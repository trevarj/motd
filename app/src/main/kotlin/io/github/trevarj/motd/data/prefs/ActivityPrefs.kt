package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.data.visibility.ActivityFilter
import io.github.trevarj.motd.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

internal data class ActivityPageKey(
    val filter: ActivityFilter,
    val hideBotSenders: Boolean = false,
)

private val LAST_TAB = stringPreferencesKey("activity_last_tab")
private val HIDE_BOTS =
    ActivityFilter.entries.associateWith { filter ->
        // Reuse the Mentions key so upgrades and restored settings retain just that tab's choice.
        if (filter == ActivityFilter.MENTIONS) PrefKeys.MENTIONS_HIDE_BOT_SENDERS else booleanPreferencesKey("activity_hide_bots_${filter.name}")
    }

/** Read the tab and its filter from one snapshot, before starting the first pager. */
@Singleton
class ActivityPrefs
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val store = context.settingsDataStore

        internal val page: Flow<ActivityPageKey> =
            store.data
                .map { prefs ->
                    val name = prefs[LAST_TAB]
                    val tab = ActivityFilter.entries.firstOrNull { it.name == name } ?: ActivityFilter.ALL
                    ActivityPageKey(tab, prefs[HIDE_BOTS.getValue(tab)] ?: false)
                }.distinctUntilChanged()

        // Queue edits in tap order and let them finish even if Back immediately pops Activity.
        internal fun selectFilter(filter: ActivityFilter) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { store.edit { it[LAST_TAB] = filter.name } }
        }

        internal fun setHideBotSenders(
            filter: ActivityFilter,
            enabled: Boolean,
        ) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { store.edit { it[HIDE_BOTS.getValue(filter)] = enabled } }
        }
    }
