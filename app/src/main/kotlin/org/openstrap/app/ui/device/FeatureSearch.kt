package org.openstrap.app.ui.device

import androidx.annotation.StringRes
import org.openstrap.app.R
import java.util.Locale

/**
 * The You page's search: features by name and by the words people look for them with, each opening the page it's on.
 * [page] is the page's row key ([PageRowKeys]), so this list stays out of the root package.
 */
internal object FeatureSearch {
    data class Entry(@StringRes val title: Int, @StringRes val words: Int, val page: String)

    val entries = listOf(
        Entry(R.string.halo_med_title, R.string.halo_search_med, PageRowKeys.MED),
        Entry(R.string.halo_coach_title, R.string.halo_search_coach, PageRowKeys.COACH),
        Entry(R.string.halo_blood_title, R.string.halo_search_blood, PageRowKeys.BLOOD),
        Entry(R.string.halo_lifts_title, R.string.halo_search_lifts, PageRowKeys.LIFTS),
        Entry(R.string.halo_curves_title, R.string.halo_search_curves, PageRowKeys.CURVES),
        Entry(R.string.halo_diary_title, R.string.halo_search_diary, PageRowKeys.DIARY),
        Entry(R.string.halo_breath_title, R.string.halo_search_breath, PageRowKeys.BREATH),
        Entry(R.string.halo_mandarin_title, R.string.halo_search_mandarin, PageRowKeys.MANDARIN),
        Entry(R.string.halo_health_group, R.string.halo_search_health, PageRowKeys.HEALTH_CHECK),
        Entry(R.string.halo_alarm_group, R.string.halo_search_alarm, PageRowKeys.HALO),
        Entry(R.string.halo_time_on, R.string.halo_search_time, PageRowKeys.HALO),
        Entry(R.string.halo_move_on, R.string.halo_search_move, PageRowKeys.HALO),
        Entry(R.string.halo_find_on, R.string.halo_search_find, PageRowKeys.HALO),
        Entry(R.string.halo_gesture_start, R.string.halo_search_gesture, PageRowKeys.HALO),
        Entry(R.string.halo_training_group, R.string.halo_search_training, PageRowKeys.HALO),
        Entry(R.string.halo_zepp_import, R.string.halo_search_zepp, PageRowKeys.HEALTH_CONNECT),
        Entry(R.string.you_row_health_connect, R.string.halo_search_health_connect, PageRowKeys.HEALTH_CONNECT),
        Entry(R.string.you_row_backup, R.string.halo_search_backup, PageRowKeys.BACKUP),
        Entry(R.string.you_row_profile, R.string.halo_search_profile, PageRowKeys.PROFILE),
        Entry(R.string.you_row_goals_and_bests, R.string.halo_search_goals, PageRowKeys.GOALS_AND_BESTS),
        Entry(R.string.ask_end_page_title, R.string.halo_search_workouts, PageRowKeys.WORKOUTS),
        Entry(R.string.you_row_appearance, R.string.halo_search_appearance, PageRowKeys.APPEARANCE),
        Entry(R.string.you_row_updates, R.string.halo_search_updates, PageRowKeys.UPDATES),
        Entry(R.string.you_row_diagnostics, R.string.halo_search_diagnostics, PageRowKeys.DIAGNOSTICS),
        Entry(R.string.you_strap_title, R.string.halo_search_strap, PageRowKeys.STRAP),
        Entry(R.string.you_strap_row_alarms, R.string.halo_search_strap_alarms, PageRowKeys.ALARMS),
        Entry(R.string.you_strap_row_phone_alerts, R.string.halo_search_phone_alerts, PageRowKeys.PHONE_ALERTS),
        Entry(R.string.you_strap_row_health_alerts, R.string.halo_search_health_alerts, PageRowKeys.HEALTH_ALERTS),
        Entry(R.string.you_strap_row_firmware, R.string.halo_search_firmware, PageRowKeys.FIRMWARE),
        Entry(R.string.you_strap_row_zepp, R.string.halo_search_zepp_account, PageRowKeys.ZEPP_ACCOUNT),
    )

    /** True when every word of [query] is in [title] or [words], ignoring case and umlauts; never for a blank query. */
    fun matches(query: String, title: String, words: String): Boolean {
        val terms = fold(query).split(' ').filter { it.isNotBlank() }
        val text = fold("$title $words")
        return terms.isNotEmpty() && terms.all { it in text }
    }

    private fun fold(s: String) = s.lowercase(Locale.ROOT).replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss")
}
