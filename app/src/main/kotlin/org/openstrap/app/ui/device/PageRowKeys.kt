package org.openstrap.app.ui.device

/**
 * The You and Strap page rows, as the page host names them (`Page.row`) to mark the one whose page is open beside the
 * list on a wide screen. Keys, never shown: the rows' titles come from res/values and follow the app's language, so a
 * row is matched by these instead. They are the English titles the host already uses.
 */
internal object PageRowKeys {
    const val PROFILE = "Profile"
    const val HEART_ZONES = "Heart rate zones"
    const val GOALS_AND_BESTS = "Goals and bests"
    const val WORKOUTS = "Workouts"
    const val APPEARANCE = "Appearance"
    const val HEALTH_CONNECT = "Health Connect"
    const val BACKUP = "Backup"
    const val DELETED_SLEEP = "Deleted sleep"
    const val UPDATES = "Updates"
    const val DIAGNOSTICS = "Diagnostics"
    const val ALARMS = "Alarms"
    const val HALO = "Halo"
    const val MED = "Elvanse"
    const val COACH = "Coach"
    const val BLOOD = "Blutwerte"
    const val LIFTS = "Gym-Log"
    const val CURVES = "Kurven"
    const val MANDARIN = "Mandarin"
    const val DIARY = "Dein Tag"
    const val BREATH = "Atmen"
    const val HEALTH_CHECK = "Gesundheits-Check"
    const val PHONE_ALERTS = "Phone alerts"
    const val HEALTH_ALERTS = "Health alerts"
    const val FIRMWARE = "Firmware"
    const val ZEPP_ACCOUNT = "Zepp account"

    /** The Strap page, a root with no row: only search results open it by key ([FeatureSearch]). */
    const val STRAP = "Strap"
}
