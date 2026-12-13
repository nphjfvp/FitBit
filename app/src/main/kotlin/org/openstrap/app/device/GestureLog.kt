package org.openstrap.app.device

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.openstrap.protocol.ChannelSession
import org.openstrap.protocol.services.Endpoints
import org.openstrap.protocol.toHex

/**
 * [StrapController.gestureTest]: logs what [session] sends while the user tries one gesture after another, each of
 * [phases] for [phaseSeconds], opening with its name and closing with the steps counted in it.
 */
internal suspend fun StrapController.logGestures(
    session: ChannelSession,
    phases: List<String>,
    phaseSeconds: Int,
    log: (String) -> Unit,
) = coroutineScope {
    val start = System.currentTimeMillis()
    var phase = phases.firstOrNull() ?: return@coroutineScope
    // The heart rate each second and the open-app keep-alive come whatever the arm does; everything else is logged.
    val listening = launch {
        launch { wearState.collect { log("gesture $phase: worn $it") } }
        session.messages.collect { m ->
            if (m.endpoint == Endpoints.HEART_RATE || m.endpoint == Endpoints.OPEN_APP) return@collect
            val endpoint = String.format(java.util.Locale.ROOT, "%04x", m.endpoint)
            log("gesture $phase +${(System.currentTimeMillis() - start) / MS_PER_S}s < $endpoint ${m.payload.toHex()}")
        }
    }
    for (p in phases) {
        phase = p
        val before = todaySteps.value?.steps
        log("gesture $p: start")
        delay(phaseSeconds * MS_PER_S)
        log("gesture $p: steps +${todaySteps.value?.steps?.let { now -> before?.let { now - it } }}")
    }
    listening.cancel()
    log("gesture test: done")
}

private const val MS_PER_S = 1000L
