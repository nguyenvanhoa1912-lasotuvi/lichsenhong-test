package vn.nguyenvanhoa.lichsenhong

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.media.AudioAttributes
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray

object Reminders {
    private const val PREF = "reminders"
    const val CHANNEL = "nhac_chuong"
    fun soundUri(ctx: Context): Uri = Uri.parse("android.resource://" + ctx.packageName + "/" + R.raw.sen_chime)
    val VIBE = longArrayOf(0, 300, 200, 300)

    fun save(ctx: Context, json: String) {
        ctx.getSharedPreferences(PREF, 0).edit().putString("list", json).apply()
    }

    private fun pi(ctx: Context, req: Int, title: String?, body: String?, say: String? = null, lang: String? = null, mkey: String? = null): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).apply {
            action = "vn.nguyenvanhoa.lichsenhong.REMIND.$req"
            if (title != null) putExtra("title", title)
            if (body != null) putExtra("body", body)
            if (say != null) putExtra("say", say)
            if (lang != null) putExtra("lang", lang)
            if (mkey != null) putExtra("mkey", mkey)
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
            val p = pi(ctx, 1000 + n, o.optString("title"), o.optString("body"), o.optString("say", ""), o.optString("lang", "vi"))
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            try {
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
            } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) }
            n++
        }
        p.edit().putInt("count", n).apply()
        scheduleMeetings(ctx, am)
    }

    private fun refreshPi(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 2999, Intent(ctx, ReminderReceiver::class.java).setAction(REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    const val REFRESH = "vn.nguyenvanhoa.lichsenhong.REFRESH_MEETINGS"

    /** Nhắc lịch họp đọc từ lịch điện thoại – tự làm mới mỗi ~3 giờ để theo kịp thay đổi trong Outlook/Google. */
    private fun scheduleMeetings(ctx: Context, am: AlarmManager) {
        val p = ctx.getSharedPreferences(PREF, 0)
        val old = p.getInt("mcount", 0)
        for (k in 0 until old) am.cancel(pi(ctx, 3000 + k, null, null))
        if (!PhoneCalendar.enabled(ctx)) { am.cancel(refreshPi(ctx)); CalSyncJob.cancel(ctx); p.edit().putInt("mcount", 0).apply(); return }
        CalSyncJob.schedule(ctx)
        val cfg = org.json.JSONObject(PhoneCalendar.getConfig(ctx))
        val lead = cfg.optInt("lead", 10).coerceIn(0, 120)
        val sayTitle = cfg.optBoolean("sayTitle", false)
        val lang = cfg.optString("lang", "vi")
        val en = lang != "vi"; val fr = lang == "fr"
        val pre = if (fr) "Rappel de Lotus Calendar : " else if (en) "Lotus Calendar reminder: " else "Lịch Sen Hồng nhắc: "
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        val now = System.currentTimeMillis()
        val fired = HashSet(p.getStringSet("mfired", emptySet()) ?: emptySet())
        var n = 0
        for (e in PhoneCalendar.query(ctx, now, now + 3L * 86400000L)) {
            if (n >= 40) break
            if (e.allDay) continue
            var at = e.begin - lead * 60000L
            val key = "${e.id}@${e.begin}"
            if (at <= now + 3000) {
                if (e.begin <= now + 60000L || key in fired) continue
                at = now + 5000L
            }
            val w = e.work
            val title0 = e.title.ifBlank { if (fr) (if (w) "Réunion" else "Rendez-vous") else if (en) (if (w) "Meeting" else "Event") else (if (w) "Lịch họp" else "Lịch hẹn") }
            val t = (if (fr) (if (w) "Réunion à " else "Rendez-vous à ") else if (en) (if (w) "Meeting at " else "Event at ") else (if (w) "Họp lúc " else "Lịch lúc ")) + hm.format(e.begin) + ": " + title0
            val body = hm.format(e.begin) + "–" + hm.format(e.end) + (if (e.loc.isNotBlank()) " · " + e.loc else "") + " · " + e.calName
            val mins = if (lead == 0) "" else lead.toString()
            val say = pre + when {
                fr -> (if (lead == 0) (if (w) "c'est l'heure de la réunion" else "c'est l'heure du rendez-vous") else (if (w) "réunion dans $mins minutes" else "rendez-vous dans $mins minutes")) + (if (sayTitle) " : " + title0 else "")
                en -> (if (lead == 0) (if (w) "your meeting starts now" else "your event starts now") else (if (w) "meeting in $mins minutes" else "event in $mins minutes")) + (if (sayTitle) ": " + title0 else "")
                else -> (if (lead == 0) (if (w) "đến giờ họp" else "đến giờ hẹn") else (if (w) "$mins phút nữa có lịch họp" else "$mins phút nữa đến lịch hẹn")) + (if (sayTitle) ", " + title0 else "")
            }
            val pi2 = pi(ctx, 3000 + n, t, body, say, lang, key)
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            try {
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi2)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi2)
            } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi2) }
            n++
        }
        p.edit().putInt("mcount", n).apply()
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, now + 3L * 3600000L, refreshPi(ctx))
    }

    fun markFired(ctx: Context, key: String) {
        val p = ctx.getSharedPreferences(PREF, 0)
        val now = System.currentTimeMillis()
        val set = HashSet(p.getStringSet("mfired", emptySet()) ?: emptySet())
        set.removeAll { (it.substringAfter("@").toLongOrNull() ?: 0L) < now - 86400000L }
        set.add(key)
        p.edit().putStringSet("mfired", set).apply()
    }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            try { nm.deleteNotificationChannel("nhac") } catch (_: Exception) {}
            if (nm.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH)
                ch.setSound(soundUri(ctx), AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                ch.enableVibration(true); ch.vibrationPattern = VIBE
                ch.enableLights(true); ch.lightColor = 0xFFD63B6E.toInt()
                ch.lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                nm.createNotificationChannel(ch)
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Reminders.REFRESH) { Reminders.scheduleAll(ctx); return }
        intent.getStringExtra("mkey")?.let { Reminders.markFired(ctx, it) }
        show(ctx, intent)
        val say = intent.getStringExtra("say")
        if (!say.isNullOrBlank() && Speaker.enabled(ctx)) {
            val pr = goAsync()
            Speaker.speak(ctx.applicationContext, say, intent.getStringExtra("lang") ?: "vi", 1600) { pr.finish() }
        }
    }
    companion object { fun show(ctx: Context, intent: Intent) {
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
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setSound(Reminders.soundUri(ctx)).setVibrate(Reminders.VIBE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        try { NotificationManagerCompat.from(ctx).notify((title + body).hashCode(), nb.build()) } catch (_: SecurityException) {}
    } }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { Reminders.scheduleAll(ctx) }
}
