package lk.safeheaven.sos

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/** Sri Lanka short-dial numbers (police notices 2025-26). */
object Emergency {
    const val POLICE = "119"
    const val WOMEN_HELPLINE = "1938"

    /** Calls straight away when allowed; otherwise opens the dialer with the number filled in. */
    fun call(ctx: Context, number: String) {
        val direct = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val intent = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:$number"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }
            .onFailure { runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
}
