package org.openstrap.app.halo

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.openstrap.app.data.Route
import org.openstrap.app.data.catching
import org.openstrap.app.device.StrapController
import java.io.File

/**
 * Where the phone was, roughly and every few minutes, so that being on the way can be told from a training once the pulse has
 * synced ([org.openstrap.app.data.EverydaySport]): Android tells no app where the phone was before. Off until switched on.
 * The places stay in a file on the phone that no backup takes, for [KEPT_S], and go when it's switched off.
 */
class PhoneMoves(
    private val app: Application,
    private val settings: HaloSettings,
    private val strap: StrapController,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val locations = requireNotNull(app.getSystemService(LocationManager::class.java))
    private val file = File(app.noBackupFilesDir, "moves.csv")
    private val lock = Mutex()
    private val listener = LocationListener { l -> scope.launch { catching { add(l) }.onFailure { Log.w(TAG, "moves: $it") } } }
    @Volatile private var listening = false
    private var last = 0L

    fun start() {
        scope.launch {
            // Again after each sync: the permission may have come since, and old places go.
            combine(settings.moves, strap.syncEnded.onStart { emit(Unit) }) { on, _ -> on }.collect { on ->
                catching { if (on) listen() else stop() }.onFailure { Log.w(TAG, "moves: $it") }
            }
        }
    }

    /** The places since [from] (epoch seconds), oldest first; none while switched off. */
    suspend fun since(from: Long): List<Route.Point> = lock.withLock { withContext(io) { read(from) } }

    // Checked through checkSelfPermission, which lint can't follow here.
    @SuppressLint("MissingPermission")
    private suspend fun listen() {
        lock.withLock { withContext(io) { write(read(System.currentTimeMillis() / MS - KEPT_S)) } }
        val granted = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val provider = PROVIDERS.firstOrNull { it in locations.allProviders }
        if (listening || !granted || provider == null) return
        // This overload asks for balanced power: Wi-Fi and cell towers, not the GPS chip.
        locations.requestLocationUpdates(provider, EVERY_MS, 0f, app.mainExecutor, listener)
        listening = true
    }

    private suspend fun stop() {
        locations.removeUpdates(listener)
        listening = false
        lock.withLock { withContext(io) { file.delete() } }
    }

    private suspend fun add(l: Location) = lock.withLock {
        val t = l.time / MS
        // Another app asking for more doesn't make this one keep more.
        if (!listening || t < last + EVERY_MS / MS / 2) return@withLock
        last = t
        withContext(io) { file.appendText(line(Route.Point(t, l.latitude, l.longitude, l.accuracy))) }
    }

    private fun read(from: Long): List<Route.Point> {
        if (!file.exists()) return emptyList()
        return file.readLines().mapNotNull(::parse).filter { it.t >= from }.sortedBy { it.t }
    }

    private fun write(places: List<Route.Point>) = file.writeText(places.joinToString("", transform = ::line))

    private fun line(p: Route.Point) = "${p.t},${p.lat},${p.lon},${p.accuracy}\n"

    /** Null for a line cut short, by a full disk say. */
    private fun parse(line: String): Route.Point? {
        val v = line.split(',').mapNotNull { it.toDoubleOrNull() }
        return if (v.size == FIELDS) Route.Point(v[0].toLong(), v[1], v[2], v[FIELDS - 1].toFloat()) else null
    }

    private companion object {
        const val TAG = "halo"
        const val MS = 1000L
        const val EVERY_MS = 3 * 60 * MS
        const val KEPT_S = 2 * 86_400L
        const val FIELDS = 4
        // Fused, by its name as the constant is Android 12's, knows the most; without it the network's.
        val PROVIDERS = listOf("fused", LocationManager.NETWORK_PROVIDER)
    }
}
