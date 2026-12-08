package lk.safeheaven.sos

import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.trip.LocationHub
import lk.safeheaven.trip.Notifications
import java.util.concurrent.ConcurrentHashMap

/**
 * Volunteer community: members who said yes at sign-up are alerted when another member's SOS is within 1 km,
 * see where she is, and can answer "I'm on my way" (she sees it on her SOS screen).
 *
 * shortcut: the always-on guard polls (30 s screen on, 3 min screen off); switch to FCM push before a public launch.
 */
object Volunteer {
    private val _nearby = MutableStateFlow<List<NearbySos>>(emptyList())
    /** Open SOS alerts near this phone, refreshed by every poll. */
    val nearby: StateFlow<List<NearbySos>> = _nearby

    private val _community = MutableStateFlow(0)
    /** Volunteers active in the last 24 hours, across the whole community. */
    val community: StateFlow<Int> = _community

    /** Alert the volunteer tapped in a notification; MainActivity opens the helper screen for it. */
    val focus = MutableStateFlow<String?>(null)

    private val notified = ConcurrentHashMap.newKeySet<String>()

    /** Shares a rough position, refreshes [nearby] and notifies once per new alert. */
    suspend fun poll(ctx: Context) {
        val api = SupabaseApi.get(ctx)
        if (!api.configured) return
        val here = LocationHub.rough(ctx) ?: return
        api.ensureRegistered()
        val res = api.volunteerPing(here.lat, here.lon)
        _community.value = res.optInt("community")
        val list = Help.nearbySos(res)
        _nearby.value = list
        val nm = ctx.getSystemService(NotificationManager::class.java)
        list.filter { notified.add(it.id) }.forEach { nm.notify(it.id, Notifications.ID_HELP, Notifications.nearbySos(ctx, it)) }
    }

    /** True when the server recorded "I'm on my way"; the next poll then carries her exact position. */
    suspend fun respond(ctx: Context, sos: NearbySos): Boolean {
        val ok = runCatching { SupabaseApi.get(ctx).volunteerRespond(sos.id) }.isSuccess
        if (ok) runCatching { poll(ctx) }
        return ok
    }

    suspend fun leave(ctx: Context) {
        _nearby.value = emptyList()
        runCatching { SupabaseApi.get(ctx).volunteerLeave() }
    }
}
