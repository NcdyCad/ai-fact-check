package tw.v2t.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File

/** 下載核心（yt-dlp + ffmpeg）的初始化、更新、修復；主畫面和設定頁共用 */
object Core {
    @Volatile var ready = false
    /** 正在轉換或更新中（兩件事不能同時做） */
    @Volatile var busy = false
    @Volatile private var started = false
    /** 初始化失敗的原因（給人看的）；等核心的流程看到就停下來顯示，不要一直等 */
    @Volatile var error: String? = null

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    fun init(c: Context, onFail: (String) -> Unit) {
        if (started) return
        started = true
        error = null
        val app = c.applicationContext
        Thread {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                val p = prefs(app)
                // 每 3 天自動更新一次（在可以開始工作之前做完，避免更新到一半被用到而壞掉）
                // 官方簽章、雜湊都對、比現在新、發布滿 2 天才換上去，不然就繼續用原本的（見 YtdlpUpdate）
                if (BuildConfig.SELF_UPDATE && System.currentTimeMillis() - p.getLong("upd", 0) > 3 * 24 * 3600 * 1000L) {
                    try {
                        YtdlpUpdate.run(app)
                        p.edit().putLong("upd", System.currentTimeMillis()).apply()
                    } catch (_: Exception) { }
                }
                ready = true
            } catch (e: Exception) {
                val m = c.getString(R.string.init_failed, e.message ?: "")
                error = m
                started = false   // 下次按開始時會再試一次
                onFail(m)
            }
        }.start()
    }

    /**
     * 等下載核心準備好（在背景執行緒呼叫）。上次初始化失敗就先重試一次，再失敗就丟出原因，
     * 不會一直等下去（以前失敗後要按取消才停得下來）。
     */
    fun await(c: Context, cancelled: () -> Boolean, onFail: (String) -> Unit) {
        if (!ready && error != null) init(c, onFail)
        while (!ready) {
            error?.let { throw IllegalStateException(it) }
            Thread.sleep(300)
            if (cancelled()) throw InterruptedException()
        }
    }

    /** 下載核心檔案損壞時（例如更新被中斷），刪掉重新解壓內建版本 */
    fun repair(c: Context) {
        val app = c.applicationContext
        File(app.noBackupFilesDir, "youtubedl-android/yt-dlp").deleteRecursively()
        app.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE).edit().clear().apply()
        YoutubeDL.getInstance().init(app)
        prefs(app).edit().putLong("upd", 0).apply()
    }

    /** 手動更新（會卡住呼叫的執行緒），回傳給使用者看的結果（c 要用畫面的 Context，文字才會是 App 的語言） */
    fun update(c: Context): String {
        val app = c.applicationContext
        busy = true; ready = false
        return try {
            val r = YtdlpUpdate.run(app)
            prefs(app).edit().putLong("upd", System.currentTimeMillis()).apply()
            val v = version(app) ?: "?"
            when (r.outcome) {
                YtdlpUpdate.Outcome.UPDATED -> c.getString(R.string.updated, v)
                YtdlpUpdate.Outcome.UP_TO_DATE -> c.getString(R.string.up_to_date, v)
                YtdlpUpdate.Outcome.WAITING -> c.getString(R.string.update_waiting, v, r.waiting.orEmpty(), YtdlpUpdate.MIN_AGE_DAYS)
            }
        } catch (e: YtdlpUpdate.BadChecksum) {
            c.getString(R.string.update_failed, c.getString(R.string.update_bad_hash))
        } catch (e: YtdlpUpdate.BadSignature) {
            c.getString(R.string.update_failed, c.getString(R.string.update_bad_sig))
        } catch (e: Exception) {
            c.getString(R.string.update_failed, e.message ?: "")
        } finally { ready = true; busy = false }
    }

    fun version(c: Context): String? =
        if (!started) null else runCatching { YoutubeDL.getInstance().versionName(c.applicationContext) }.getOrNull()

    /** 複製到剪貼簿，並記下「這是本 App 自己複製的」，按貼上時才不會把提問貼回輸入框 */
    fun copy(c: Context, label: String, text: String) {
        (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(CLIP_TAG + label, text))
        prefs(c).edit().putString("myClip", clipId(text)).apply()
    }

    /** 本 App 複製的東西都加這個標籤 */
    private const val CLIP_TAG = "v2t:"

    /** 剪貼簿裡是不是本 App 自己複製的：只看標籤、不讀內容（讀內容的話 Android 12 以上會跳「已貼上剪貼簿內容」） */
    fun clipIsMine(c: Context) = (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .primaryClipDescription?.label?.toString()?.startsWith(CLIP_TAG) == true

    fun clipId(t: String) = "${t.trim().length}:${t.trim().hashCode()}"
    fun isMyClip(c: Context, t: String) = prefs(c).getString("myClip", null) == clipId(t)
}
