package vn.nguyenvanhoa.lichsenhong

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Đọc lịch đã đồng bộ trên máy (Outlook, Google, Samsung…). Chỉ đọc, không ghi, không gửi đi đâu. */
object PhoneCalendar {
    private const val PREF = "phonecal"

    fun hasPerm(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREF, 0)
    fun enabled(ctx: Context) = p(ctx).getBoolean("on", false) && hasPerm(ctx)
    fun getConfig(ctx: Context): String {
        val s = p(ctx)
        return JSONObject()
            .put("on", s.getBoolean("on", false))
            .put("perm", hasPerm(ctx))
            .put("ids", s.getString("ids", "") ?: "")
            .put("lead", s.getInt("lead", 10))
            .put("sayTitle", s.getBoolean("sayTitle", false))
            .put("lang", s.getString("lang", "vi"))
            .toString()
    }
    fun setConfig(ctx: Context, json: String) {
        val o = try { JSONObject(json) } catch (e: Exception) { return }
        val e = p(ctx).edit()
        if (o.has("on")) e.putBoolean("on", o.optBoolean("on"))
        if (o.has("ids")) e.putString("ids", o.optString("ids"))
        if (o.has("lead")) e.putInt("lead", o.optInt("lead", 10))
        if (o.has("sayTitle")) e.putBoolean("sayTitle", o.optBoolean("sayTitle"))
        if (o.has("lang")) e.putString("lang", o.optString("lang", "vi"))
        e.apply()
    }
    private fun selectedIds(ctx: Context): Set<Long> =
        (p(ctx).getString("ids", "") ?: "").split(",").mapNotNull { it.trim().toLongOrNull() }.toSet()

    fun listCalendars(ctx: Context): String {
        val out = JSONArray()
        if (!hasPerm(ctx)) return out.toString()
        val proj = arrayOf(
            CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_COLOR, CalendarContract.Calendars.VISIBLE
        )
        try {
            ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, proj, null, null,
                CalendarContract.Calendars.ACCOUNT_NAME + " ASC")?.use { c ->
                while (c.moveToNext()) {
                    out.put(JSONObject()
                        .put("id", c.getLong(0))
                        .put("name", c.getString(1) ?: "")
                        .put("account", c.getString(2) ?: "")
                        .put("type", c.getString(3) ?: "")
                        .put("color", String.format("#%06X", 0xFFFFFF and c.getInt(4)))
                        .put("visible", c.getInt(5) == 1))
                }
            }
        } catch (_: Exception) {}
        return out.toString()
    }

    data class Ev(val id: Long, val begin: Long, val end: Long, val allDay: Boolean, val title: String,
                  val loc: String, val calId: Long, val calName: String, val color: Int, var work: Boolean = false)

    private val WORK = Regex("exchange|outlook|microsoft|office|eas", RegexOption.IGNORE_CASE)
    /** Lịch công ty = tài khoản Outlook/Exchange/Microsoft. */
    private fun workCalendars(ctx: Context): Set<Long> {
        val out = HashSet<Long>()
        try {
            ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.ACCOUNT_TYPE), null, null, null)?.use { c ->
                while (c.moveToNext()) if (WORK.containsMatchIn(c.getString(1) ?: "")) out.add(c.getLong(0))
            }
        } catch (_: Exception) {}
        return out
    }

    fun query(ctx: Context, from: Long, to: Long, onlySelected: Boolean = true): List<Ev> {
        if (!hasPerm(ctx)) return emptyList()
        val ids = selectedIds(ctx)
        if (onlySelected && ids.isEmpty()) return emptyList()
        val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(b, from); ContentUris.appendId(b, to)
        val proj = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.DISPLAY_COLOR, CalendarContract.Instances.STATUS,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS
        )
        val out = ArrayList<Ev>()
        val work = workCalendars(ctx)
        try {
            ctx.contentResolver.query(b.build(), proj, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                while (c.moveToNext()) {
                    val cal = c.getLong(6)
                    if (onlySelected && cal !in ids) continue
                    if (c.getInt(9) == CalendarContract.Events.STATUS_CANCELED) continue
                    if (c.getInt(10) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    out.add(Ev(c.getLong(0), c.getLong(1), c.getLong(2), c.getInt(3) == 1,
                        (c.getString(4) ?: "").trim(), (c.getString(5) ?: "").trim(), cal, c.getString(7) ?: "", c.getInt(8), cal in work))
                }
            }
        } catch (_: Exception) {}
        return out
    }

    /** JSON cho giao diện: ngày bắt đầu/kết thúc (theo giờ máy, ngày cả-ngày theo UTC), giờ hh:mm. */
    fun eventsJson(ctx: Context, from: Long, to: Long): String {
        val loc = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val utc = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val hm = SimpleDateFormat("HH:mm", Locale.US)
        val arr = JSONArray()
        for (e in query(ctx, from, to)) {
            val f = if (e.allDay) utc else loc
            val endIncl = if (e.allDay) maxOf(e.begin, e.end - 1) else maxOf(e.begin, e.end - 1)
            arr.put(JSONObject()
                .put("id", e.id).put("b", e.begin).put("e", e.end).put("all", e.allDay)
                .put("w", e.work).put("t", e.title).put("loc", e.loc).put("cal", e.calName)
                .put("c", String.format("#%06X", 0xFFFFFF and e.color))
                .put("sd", f.format(e.begin)).put("ed", f.format(endIncl))
                .put("st", if (e.allDay) "" else hm.format(e.begin))
                .put("et", if (e.allDay) "" else hm.format(e.end)))
        }
        return arr.toString()
    }
}
