package vn.nguyenvanhoa.lichsenhong

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray

object Reminders {
    private const val PREF = "reminders"
    const val CHANNEL = "nhac"

    fun save(ctx: Context, json: String) {
        ctx.getSharedPreferences(PREF, 0).edit().putString("list", json).apply()
    }

    private fun pi(ctx: Context, req: Int, title: String?, body: String?): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).apply {
            action = "vn.nguyenvanhoa.lichsenhong.REMIND.$req"
            if (title != null) putExtra("title", title)
            if (body != null) putExtra("body", body)
            putExtra("req", req)
        }
        return PendingIntent.getBroadcast(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun scheduleAll(ctx: Context) {
        val p = ctx.getSharedPreferences(PREF, 0)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val old = p.getInt("count", 0)
        for (k in 0 until old) am.cancel(pi(ctx, 1000 + k, null, null))
        val arr = try { JSONArray(p.getString("list", "[]")) } catch (e: Exception) { JSONArray() }
        val now = System.currentTimeMillis()
        var n = 0
        for (k in 0 until minOf(arr.length(), 60)) {
            val o = arr.getJSONObject(k)
            val at = o.optLong("at")
            if (at <= now) continue
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx, 1000 + n, o.optString("title"), o.optString("body")))
            n++
        }
        p.edit().putInt("count", n).apply()
    }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null)
                nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH))
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Reminders.ensureChannel(ctx)
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = intent.getStringExtra("title") ?: return
        val body = intent.getStringExtra("body") ?: ""
        val nb = NotificationCompat.Builder(ctx, Reminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lotus)
            .setColor(0xFFD63B6E.toInt())
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setContentIntent(open)
        try { NotificationManagerCompat.from(ctx).notify((title + body).hashCode(), nb.build()) } catch (_: SecurityException) {}
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { Reminders.scheduleAll(ctx) }
}
