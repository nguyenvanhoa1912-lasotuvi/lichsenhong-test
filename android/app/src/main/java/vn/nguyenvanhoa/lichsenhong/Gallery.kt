package vn.nguyenvanhoa.lichsenhong

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Thư pháp: tải danh sách / ảnh từ Google Drive công khai và quảng cáo có thưởng. */
object Gallery {
    // ID QUẢNG CÁO THỬ NGHIỆM của Google – thay bằng ID thật trước khi đưa lên Play.
    const val REWARDED_UNIT = "ca-app-pub-6775844569216671/1354137083"
    private var adsReady = false

    @Volatile private var adsStarted = false
    fun initAds(ctx: Context) {
        if (adsStarted) return; adsStarted = true
        Thread { try { MobileAds.initialize(ctx) { adsReady = true } } catch (_: Throwable) {} }.start()
    }

    private fun open(url: String): HttpURLConnection {
        var u = url
        repeat(6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) LichSenHong")
            val code = c.responseCode
            if (code in 300..399) { u = URL(URL(u), c.getHeaderField("Location")).toString(); c.disconnect(); return@repeat }
            return c
        }
        throw Exception("too many redirects")
    }

    fun fetchText(url: String): String = open(url).let { c -> c.inputStream.bufferedReader().use { it.readText() } }

    /** Lưu ảnh vào Thư viện ảnh (Pictures/Lich Sen Hong). Trả về "ok" hoặc lỗi. */
    fun saveImage(ctx: Context, url: String, name: String): String {
        val c = open(url)
        val type = c.contentType ?: "image/jpeg"
        if (!type.startsWith("image/")) return "notimage"
        val bytes = c.inputStream.use { it.readBytes() }
        val ext = if (type.contains("png")) "png" else "jpg"
        val file = name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "thu-phap" } + "." + ext
        return if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, file)
                put(MediaStore.Images.Media.MIME_TYPE, type)
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Lich Sen Hong")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return "error"
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            "ok"
        } else {
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Lich Sen Hong").apply { mkdirs() }
            File(dir, file).writeBytes(bytes); "ok-app"
        }
    }

    /** Hiện quảng cáo có thưởng; done("rewarded"|"closed"|"failed"). */
    fun showRewarded(act: Activity, done: (String) -> Unit) {
        var rewarded = false
        var finished = false
        fun end(r: String) { if (!finished) { finished = true; done(r) } }
        try {
            RewardedAd.load(act, REWARDED_UNIT, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
                override fun onAdFailedToLoad(e: LoadAdError) { end("failed") }
                override fun onAdLoaded(ad: RewardedAd) {
                    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdDismissedFullScreenContent() { end(if (rewarded) "rewarded" else "closed") }
                        override fun onAdFailedToShowFullScreenContent(e: com.google.android.gms.ads.AdError) { end("failed") }
                    }
                    ad.show(act) { rewarded = true }
                }
            })
        } catch (_: Throwable) { end("failed") }
    }
}
