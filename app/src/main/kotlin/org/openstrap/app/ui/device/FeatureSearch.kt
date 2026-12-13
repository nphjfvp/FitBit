package org.openstrap.app.ui.device

import androidx.annotation.StringRes
import org.openstrap.app.R
import java.util.Locale

/**
 * The You page's search: features by name and by the words people look for them with, each opening the page it's on.
 * [page] is the page's name in [org.openstrap.app.ui.root.Page], so this list stays out of the root package.
 */
internal object FeatureSearch {
    data class Entry(@StringRes val title: Int, @StringRes val words: Int, val page: String)

    val entries = listOf(
        Entry(R.string.halo_alarm_group, R.string.halo_search_alarm, "Halo"),
        Entry(R.string.halo_time_on, R.string.halo_search_time, "Halo"),
        Entry(R.string.halo_move_on, R.string.halo_search_move, "Halo"),
        Entry(R.string.halo_find_on, R.string.halo_search_find, "Halo"),
        Entry(R.string.halo_gesture_start, R.string.halo_search_gesture, "Halo"),
        Entry(R.string.halo_training_group, R.string.halo_search_training, "Halo"),
        Entry(R.string.halo_zepp_import, R.string.halo_search_zepp, "HealthConnect"),
        Entry(R.string.you_row_health_connect, R.string.halo_search_health_connect, "HealthConnect"),
        Entry(R.string.you_row_backup, R.string.halo_search_backup, "Backup"),
        Entry(R.string.you_row_profile, R.string.halo_search_profile, "Profile"),
        Entry(R.string.you_row_goals_and_bests, R.string.halo_search_goals, "GoalsAndBests"),
        Entry(R.string.ask_end_page_title, R.string.halo_search_workouts, "WorkoutSettings"),
        Entry(R.string.you_row_appearance, R.string.halo_search_appearance, "Appearance"),
        Entry(R.string.you_row_updates, R.string.halo_search_updates, "Updates"),
        Entry(R.string.you_row_diagnostics, R.string.halo_search_diagnostics, "Diagnostics"),
        Entry(R.string.you_strap_title, R.string.halo_search_strap, "Strap"),
        Entry(R.string.you_strap_row_alarms, R.string.halo_search_strap_alarms, "Alarms"),
        Entry(R.string.you_strap_row_phone_alerts, R.string.halo_search_phone_alerts, "PhoneAlerts"),
        Entry(R.string.you_strap_row_health_alerts, R.string.halo_search_health_alerts, "HealthAlerts"),
        Entry(R.string.you_strap_row_firmware, R.string.halo_search_firmware, "Firmware"),
        Entry(R.string.you_strap_row_zepp, R.string.halo_search_zepp_account, "ZeppAccount"),
    )

    /** True when every word of [query] is in [title] or [words], ignoring case and umlauts; never for a blank query. */
    fun matches(query: String, title: String, words: String): Boolean {
        val terms = fold(query).split(' ').filter { it.isNotBlank() }
        val text = fold("$title $words")
        return terms.isNotEmpty() && terms.all { it in text }
    }

    private fun fold(s: String) = s.lowercase(Locale.ROOT).replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss")
}
