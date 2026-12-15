package vn.nguyenvanhoa.lichsenhong

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Đọc to lời nhắc bằng bộ đọc giọng nói của Android. */
object Speaker {
    private const val PREF = "settings"

    fun enabled(ctx: Context) = ctx.getSharedPreferences(PREF, 0).getBoolean("speak", true)
    fun setEnabled(ctx: Context, on: Boolean) = ctx.getSharedPreferences(PREF, 0).edit().putBoolean("speak", on).apply()

    fun locale(lang: String): Locale = when (lang) { "en" -> Locale.US; "fr" -> Locale.FRANCE; else -> Locale("vi", "VN") }

    /** Máy đang để chuông bình thường (không im lặng / rung). */
    fun ringerOn(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.ringerMode == AudioManager.RINGER_MODE_NORMAL
    }

    /**
     * Đọc [text]; kết quả qua [done]: "ok" | "silent" | "nolang" | "error".
     * Luôn gọi done đúng một lần, tối đa ~9 giây (giới hạn của BroadcastReceiver).
     */
    fun speak(ctx: Context, text: String, lang: String, delayMs: Long, force: Boolean = false, done: (String) -> Unit) {
        if (!force && !ringerOn(ctx)) { done("silent"); return }
        val h = Handler(Looper.getMainLooper())
        var finished = false
        var tts: TextToSpeech? = null
        fun end(r: String) { if (finished) return; finished = true; try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}; done(r) }
        h.postDelayed({ end("timeout") }, 9000)
        tts = TextToSpeech(ctx) { st ->
            if (st != TextToSpeech.SUCCESS) { h.post { end("error") }; return@TextToSpeech }
            val t = tts ?: return@TextToSpeech
            val loc = locale(lang)
            if (t.isLanguageAvailable(loc) < TextToSpeech.LANG_AVAILABLE) { h.post { end("nolang") }; return@TextToSpeech }
            t.language = loc
            t.setSpeechRate(0.95f)
            t.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { h.post { end("ok") } }
                @Deprecated("") override fun onError(id: String?) { h.post { end("error") } }
            })
            h.postDelayed({
                if (!finished) t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "nhac")
            }, delayMs)
        }
    }
}
