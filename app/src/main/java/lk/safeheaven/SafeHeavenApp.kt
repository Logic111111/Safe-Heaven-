package lk.safeheaven

import android.app.Activity
import android.app.Application
import android.os.Bundle
import lk.safeheaven.data.AlertLog
import lk.safeheaven.data.Prefs
import lk.safeheaven.mesh.MeshScanner
import lk.safeheaven.trip.Notifications
import lk.safeheaven.trip.ReplayController
import lk.safeheaven.trip.TripBus

class SafeHeavenApp : Application() {
    // Android 10-12: in-app language (Android 13+ uses the system per-app language).
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(lk.safeheaven.ui.Lang.wrap(base))

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        AlertLog.init(this)
        lk.safeheaven.sos.CheckIn.restore(this)
        // OpenStreetMap's tile policy requires an identifying user agent; keep the tile cache app-private.
        org.osmdroid.config.Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = java.io.File(cacheDir, "osm")
            osmdroidTileCache = java.io.File(cacheDir, "osm/tiles")
        }
        ReplayController.load(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { TripBus.startedActivities++ }
            override fun onActivityStopped(activity: Activity) { TripBus.startedActivities-- }
            override fun onActivityCreated(a: Activity, s: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, o: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        // Every installed instance is a relay for strangers' packets (hardware-filtered, screen-off safe).
        if (Prefs.get(this).onboarded) MeshScanner(this).start()
        lk.safeheaven.net.Reconnect.watch(this)
    }
}
