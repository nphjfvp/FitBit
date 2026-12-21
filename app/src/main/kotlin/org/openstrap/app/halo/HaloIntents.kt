package org.openstrap.app.halo

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import org.openstrap.app.MainActivity

/** Opens the journal tab from a notification, with the page of this [row] key over it unless it's empty. */
internal fun journalIntent(app: Application, row: String): PendingIntent = PendingIntent.getActivity(
    app, "halo_journal_$row".hashCode(),
    Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_JOURNAL, row)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)
