package tw.v2t.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date

class MainActivity : AppCompatActivity() {

    companion object {
        /** 這次開 App 已經提示過「可以切到別的 App」 */
        private var bgHinted = false
        /** 舊版送給 Whisper 的提示句；現在不送了，只拿來辨認 Whisper 有沒有亂吐這句 */
        const val ZH_PROMPT = "以下是繁體中文的影片內容，請使用繁體中文與標點符號。"
        const val MAX_IMAGES = 10
        /** 網頁、貼文裡的圖片一張最多多大 */
        const val WEB_IMAGE_MAX = 15_000_000L
        /** 分享給 AI App 的文字上限（再長 Android 會傳不過去；AI App 通常也收不下） */
        const val MAX_SHARE = 100_000
        /** yt-dlp：不管網址是不是清單，都只處理一支影片 */
        private val ONE = arrayOf("--no-playlist", "--playlist-items=1")
        const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        /** 有些內容只有電腦版網頁才有（例如 YouTube 的轉貼貼文） */
        const val UA_PC = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    /**
     * 一筆要拿去問 AI 的內容。kind：video 影片、web 網頁／貼文、text 文字、image 截圖、link 只有網址。
     * full 是實際送給 AI 的全文（不含提問），images 是圖片檔案路徑（截圖或貼文圖片）。
     * shots 是轉好文字之後，使用者另外加進來的截圖張數（全文最後會註明）。
     * frames 是 App 從影片自動挑出的畫面（放在 images 最前面；問 AI 時附上時間和旁白）。
     */
    data class Result(val kind: String, val title: String, val meta: String, val source: String, val body: String,
                      val full: String, val desc: String = "", val images: List<String> = emptyList(), val noSpeech: Boolean = false,
                      val shots: Int = 0, val frames: List<FrameGrab.Frame> = emptyList())

    /** 直接顯示給使用者看的錯誤訊息 */
    private class UserMsg(msg: String) : Exception(msg)
    private class Cancelled : Exception()

    private lateinit var url: TextInputEditText
    private lateinit var urlLayout: TextInputLayout
    private lateinit var status: TextView
    private lateinit var go: MaterialButton
    private lateinit var progress: LinearProgressIndicator
    private lateinit var tips: MaterialCardView
    private lateinit var resultCard: MaterialCardView
    private lateinit var ansCard: MaterialCardView
    private lateinit var scroll: NestedScrollView
    private lateinit var scrim: View
    private lateinit var modeChip: Chip
    private lateinit var optsChip: Chip
    private lateinit var budgetWarn: TextView
    private lateinit var pick: MaterialButton
    private val prefs by lazy { Core.prefs(this) }
    @Volatile private var busy = false
    private var asking = false   // 正在等 API 回答（不是在抓內容）
    @Volatile private var cancelled = false
    @Volatile private var asrConn: HttpURLConnection? = null   // 雲端聽寫上傳中：取消時直接中斷
    private var result: Result? = null
    private var answer: Answer? = null
    /** 目前回答是哪個 AI 給的（標記過期時重畫回答卡用） */
    private var ansProvider = ""
    private val procId = "job"
    /** 讀網頁失敗的原因（給「只有網址」的說明用） */
    private var webFail = ""
    /**
     * 使用者給的網址本身就在自己的網路裡（例如家裡的 NAS）：這時轉址和網頁圖片可以連區網位址。
     * 一般網址就不行，免得惡意網頁讓 App 去連家裡的路由器、攝影機或手機上的本機服務。
     */
    @Volatile private var lanOk = false

    /** 讀網頁時轉址到區網位址，被擋下來了 */
    private class PrivateRedirect : java.io.IOException("redirect to a private address")
    /** 目前結果是用哪段輸入做出來的（輸入沒改就不用再按一次開始） */
    private var doneInput: String? = null
    /** 畫面在前景（做完時不在前景才跳通知） */
    private var resumed = false
    /** 處理中切換了深色模式：等做完再重建畫面，不要中斷長影片 */
    private var pendingRecreate = false
    private var night = 0
    /** 處理中按返回鍵：只把 App 收到背景，工作繼續 */
    private val backWhileBusy by lazy { onBackPressedDispatcher.addCallback(this, false) { moveTaskToBack(true) } }
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val picker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_IMAGES)) { uris ->
        if (uris.isNotEmpty()) {
            val t = url.text.toString().trim()
            // 已經有結果、輸入框也沒改成別的內容：截圖加到目前的內容，不要把轉好的文字清掉
            val r = result
            val attach = r != null && (r.kind == "image" || t.isEmpty() || t == doneInput)
            loadImages(uris, if (linkIn(t) == null) t else "", attach)
        }
    }

    /** 輸入的文字裡要處理的網址（沒有就 null） */
    private fun linkIn(t: String) = TextTools.findLink(t)?.second

    private fun ai() = Ai.of(prefs.getString("ai", null))
    private fun useApi() = Cfg.useApi(prefs)
    private fun budget() = prefs.getBoolean("budget", false)
    /** 實際送給 AI 的整段文字：提問 + 內容 + 結尾提醒 */
    private fun askText(r: Result): String {
        val content = r.full + framesText(r)
        val all = Prompt.wrap(this, prefs, content)
        if (all.length <= MAX_SHARE) return all
        // 幾小時的影片逐字稿可能超過 Android 在 App 之間傳資料的上限（約 1MB），會直接閃退：太長就截斷。
        // 只截要查的內容：提問、素材的結束標記和最後的提醒都要留著（以前從最後面截，這些會不見）
        d("提問太長（${all.length} 字），內容截短")
        val room = (MAX_SHARE - (all.length - content.length) - 100).coerceAtLeast(1000)
        return Prompt.wrap(this, prefs, content.take(room) + "\n…\n" + s(R.string.text_cut))
    }
    /** 也查影片畫面（主畫面「選項」）：要多下載影片，預設關閉 */
    private fun framesOn() = prefs.getBoolean("frames", false)

    /** 開 AI App 時一次能送幾張圖（每家不同）；在 App 裡用 API 回答就全部送 */
    private fun imageCap() = if (Cfg.useApi(prefs)) Int.MAX_VALUE else ai().maxImages

    /**
     * 實際送給 AI 的圖片和順序：自己加的截圖、網頁圖片在前，App 挑的影片畫面在後，
     * 超過張數上限時先少送影片畫面。提問裡的「第幾張圖」照這個順序算。
     */
    private fun toSend(r: Result): List<String> {
        val fp = r.frames.map { it.path }.toSet()
        return (r.images.filter { it !in fp } + r.images.filter { it in fp }).filter { File(it).exists() }
    }

    /**
     * 自動挑出的影片畫面：第幾張圖、影片第幾秒、當時的旁白、畫面上讀到的字，加上看圖表要檢查什麼。
     * 超過 AI App 張數上限、送不出去的畫面不列（第幾張要和實際送出的一致）。
     */
    private fun framesText(r: Result): String {
        val sent = toSend(r).take(imageCap())
        val fs = r.frames.filter { it.path in sent }
        if (fs.isEmpty()) return ""
        return buildString {
            append("\n\n").append(s(R.string.sec_frames)).append('\n').append(s(R.string.frames_intro)).append('\n')
            for (f in fs) {
                append(s(R.string.frame_line, sent.indexOf(f.path) + 1, FrameScore.mmss(f.sec)))
                if (f.said.isNotEmpty()) append(s(R.string.frame_said, f.said))
                if (f.text.isNotEmpty()) append(s(R.string.frame_text, f.text))
                append('\n')
            }
            append(s(R.string.frames_check))
        }
    }
    private fun s(id: Int, vararg a: Any): String = if (a.isEmpty()) getString(id) else getString(id, *a)
    /** 中日文用全形標點，其他語言用半形 */
    private val cjk get() = Prompt.appLang().let { it.startsWith("zh") || it == "ja" }
    private fun colon() = if (cjk) "：" else ": "
    private val sep get() = s(R.string.sep)

    /** 底部大按鈕上的字 */
    private fun askLabel(): String {
        if (!useApi()) return ai().button(this)
        val l = Cfg.llm(this).llm
        return if (l == Llm.CUSTOM) s(R.string.ask_ai) else s(R.string.check_with_x, shortName(l))
    }

    /** 按鈕、標題用的短名字；自訂服務就叫 AI */
    private fun shortName(l: Llm) = if (l == Llm.CUSTOM) "AI" else l.label.substringBefore(" (")

    // ───────────────────────────── 介面 ─────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        // 1.0.7：拿掉提問卡（會佔圖片張數、長內容會被截掉；早就改成提醒自己貼上完整文字），舊設定一起清掉
        if (prefs.contains("card") || prefs.contains("mig29")) prefs.edit().remove("card").remove("mig29").apply()
        // 1.0：拿掉「查看上次的除錯紀錄」，舊版存在手機裡的紀錄（有輸入的網址）一起清掉
        if (prefs.contains("dbg")) prefs.edit().remove("dbg").apply()
        // 拿掉事實查核資料庫（改由 AI 自己搜尋查核機構）：存在手機裡的 Google API Key 和開關一起清掉
        if (prefs.contains("fcKey") || prefs.contains("fcOn")) prefs.edit().remove("fcKey").remove("fcOn").apply()
        // 1.0.2：API Key 改成加密存放（舊版的明文在第一次讀取時搬過去、刪掉）；有 Key 解不開的話提醒重新輸入
        if (Keys.takeLost(this)) MaterialAlertDialogBuilder(this).setMessage(R.string.key_lost)
            .setPositiveButton(android.R.string.ok, null).show()

        url = findViewById(R.id.url)
        urlLayout = findViewById(R.id.urlLayout)
        status = findViewById(R.id.status)
        go = findViewById(R.id.go)
        progress = findViewById(R.id.progress)
        tips = findViewById(R.id.tips)
        resultCard = findViewById(R.id.resultCard)
        ansCard = findViewById(R.id.ansCard)
        scroll = findViewById(R.id.scroll)
        modeChip = findViewById(R.id.modeChip)
        optsChip = findViewById(R.id.optsChip)
        budgetWarn = findViewById(R.id.budgetWarn)
        pick = findViewById(R.id.pick)

        // 讓內容避開狀態列、導覽列與鍵盤
        val header = findViewById<View>(R.id.header)
        scrim = findViewById(R.id.statusScrim)
        val headerTop = header.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            header.setPadding(header.paddingLeft, headerTop + bars.top, header.paddingRight, header.paddingBottom)
            v.setPadding(0, 0, 0, maxOf(bars.bottom, ime.bottom))
            scrim.layoutParams = scrim.layoutParams.apply { height = bars.top }
            insets
        }
        // 標題區捲出畫面後，狀態列底下補上漸層色塊
        scroll.setOnScrollChangeListener { _: NestedScrollView, _: Int, y: Int, _: Int, _: Int ->
            // 標題文字一碰到狀態列就蓋上（色塊和標題同一種漸層，看起來是連在一起的）
            scrim.alpha = (y / (scrim.height * 0.6f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        }

        modeChip.setOnClickListener { showModeSheet() }
        optsChip.setOnClickListener { showOptsSheet() }
        urlLayout.setEndIconOnClickListener { paste() }
        go.setOnClickListener { primary() }
        // 結果右上角：重新處理同一個網址（例如換了聽寫方式）、清掉這筆
        findViewById<MaterialButton>(R.id.rRedo).setOnClickListener {
            if (busy) return@setOnClickListener
            doneInput?.let { url.setText(it) }
            start(force = true)
        }
        findViewById<MaterialButton>(R.id.rClose).setOnClickListener { clearAll() }
        url.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) = refreshGo()
        })
        backWhileBusy.isEnabled = false
        night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        pick.setOnClickListener {
            if (busy) toast(s(R.string.wait_busy))
            else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        findViewById<MaterialButton>(R.id.settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.ansCopy).setOnClickListener {
            answer?.let { Core.copy(this, "AI", copyText(it)); toast(s(R.string.copied)) }
        }
        findViewById<MaterialButton>(R.id.ansReply).setOnClickListener {
            val a = answer ?: return@setOnClickListener
            val r = TextTools.socialReply(a.text) ?: return@setOnClickListener
            val copy = { Core.copy(this, "reply", r); toast(s(R.string.reply_copied)) }
            // 沒有網路來源佐證（回覆可能把沒證實的事寫成事實）、或回答之後內容變了：先確認。
            // 社群回覆是要直接貼出去的，提醒不附在回覆裡，改成複製前問
            // 回覆裡的網址沒在搜尋結果裡核對到（AI 可能記錯）：貼出去之前也要提醒
            val ck = Sources.Checker(a.search, a.seen)
            val badLink = a.backed && Links.urls(r).any { ck.check(it)?.warn == true }
            val warn = listOfNotNull(if (a.cut) s(R.string.ans_cut) else null, if (a.stale) s(R.string.ans_stale) else null, if (a.backed) null else s(R.string.reply_unbacked),
                if (badLink) s(R.string.reply_link_unchecked) else null)
            if (warn.isEmpty()) copy() else MaterialAlertDialogBuilder(this).setMessage(warn.joinToString("\n\n"))
                .setPositiveButton(R.string.copy_anyway) { _, _ -> copy() }
                .setNegativeButton(R.string.cancel, null).show()
        }
        findViewById<MaterialButton>(R.id.ansShare).setOnClickListener {
            val a = answer ?: return@setOnClickListener
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, copyText(a)), null))
        }

        refreshAsk()
        restoreLast()
        refreshGo()
        showIdleStatus()
        Core.init(this) { log(it) }
        // 新安裝第一次從桌面打開：先看介紹。從別的 App 分享進來的就先處理分享的內容，下次從桌面打開再看
        val welcome = WelcomeActivity.needed(this)
        if (welcome && savedInstanceState == null && intent?.action == Intent.ACTION_MAIN)
            startActivity(Intent(this, WelcomeActivity::class.java))
        // 從「最近使用的 App」回來、或畫面重建：系統會把上次的分享再給一次，不要又重跑一遍、蓋掉現在的結果
        val again = savedInstanceState != null || ((intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (!again) handleIntent(intent)
        // 處理到一半畫面被系統重建（例如切換深色模式）：重新開始，不要默默停掉
        when (savedInstanceState?.getString("rerun")) {
            // 輸入框的文字在 onCreate 之後才還原，所以要等一下再看
            "share" -> url.post { if (!url.text.isNullOrBlank()) takeText(url.text.toString()) }
            "start" -> url.post { if (!url.text.isNullOrBlank() && !busy) start() }
            "ask" -> if (result != null && !busy) url.post { askApi() }
        }
        // 圖片讀到一半（或還在問要不要加進去）時重建的，也接著做
        savedInstanceState?.let { b -> BundleCompat.getParcelableArrayList(b, "imgs", Uri::class.java) }?.let { u ->
            val note = savedInstanceState.getString("imgNote").orEmpty()
            url.post { when (savedInstanceState.getInt("imgHow")) { 1 -> loadImages(u, note, true); 2 -> loadImages(u, note, false); else -> shareImages(u, note) } }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("rerun", if (sharePending) "share" else if (!busy) null else if (asking) "ask" else "start")
        imagesPending?.let { (u, note, attach) ->
            out.putParcelableArrayList("imgs", ArrayList(u)); out.putString("imgNote", note)
            out.putInt("imgHow", when (attach) { true -> 1; false -> 2; null -> 0 })
        }
    }

    override fun onDestroy() {
        if (busy && isChangingConfigurations) {   // 舊畫面的工作停掉，交給新畫面重跑
            cancelled = true
            runCatching { YoutubeDL.getInstance().destroyProcessById(procId) }
            AiClient.cancel()
        }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        WorkService.clearDone(this)
        refreshAsk()   // 從設定頁回來時，AI 或回答方式可能換了
        if (result == null) showIdleStatus()
        // 聽寫模型在背景下載（例如介紹最後一頁勾的）：狀態列顯示進度
        LocalAsr.listener = { runOnUiThread { if (result == null) showIdleStatus() } }
    }

    override fun onPause() {
        resumed = false
        LocalAsr.listener = null
        super.onPause()
    }

    /** 深色模式切換：沒在處理就馬上重建畫面換顏色；處理中先等做完（以前會中斷、從頭再跑一次） */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val n = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (n == night) return
        night = n
        if (busy) pendingRecreate = true else recreate()
    }

    /**
     * 做完時人不在 App 裡（切到別的 App 或關了螢幕）：跳通知。
     * 只寫「好了／失敗了，點一下查看」，不放 AI 的回答、標題或錯誤內容：很多手機預設在鎖定畫面顯示通知內容
     */
    private fun notifyDone(title: String, text: String = s(R.string.notif_tap)) {
        if (!resumed) WorkService.done(this, title, text)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** 底部的提問方式、選項、大按鈕 */
    private fun refreshAsk() {
        modeChip.text = Prompt.modeLabel(this, prefs) + "  ▾"
        optsChip.text = optsSummary() + "  ▾"
        budgetWarn.visibility = if (budget() && result?.kind == "link") View.VISIBLE else View.GONE
        refreshGo()
    }

    /** 「選項」按鈕上的字：開了哪些（🪶 省用量、💬 社群回覆、🖼️ 影片畫面） */
    private fun optsSummary(): String {
        val on = listOfNotNull(if (budget()) "🪶" else null,
            if (Prompt.toneLabel(this, prefs) != null) "💬" else null, if (framesOn()) "🖼️" else null)
        return s(R.string.opts_chip) + if (on.isEmpty()) "" else " " + on.joinToString("")
    }

    /** 其他 App 分享過來：網址／文字、截圖，或是選取文字後的「AI 查證」 */
    private fun handleIntent(i: Intent?) {
        if (i == null) return
        when (i.action) {
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                val uris = ArrayList<Uri>()
                if (i.action == Intent.ACTION_SEND)
                    IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.add(it) }
                else
                    IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.addAll(it) }
                val text = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
                val isImage = i.type?.startsWith("image/") == true && uris.isNotEmpty()
                i.action = null
                if (isImage) shareImages(uris, text.orEmpty())
                else if (!text.isNullOrEmpty()) takeText(text)
            }
            WorkService.ACTION_CANCEL -> { i.action = null; if (busy) start() }
            Intent.ACTION_PROCESS_TEXT -> {
                val t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()
                i.action = null
                if (!t.isNullOrEmpty()) takeText(t)
            }
        }
    }

    /** 分享進來的文字或網址：馬上開始；正在處理別的就先放在輸入框，說一聲（以前沒有任何反應） */
    private fun takeText(t: String) {
        url.setText(t)
        if (busy) { toast(s(R.string.wait_busy)); return }
        sharePending = true
        url.post { sharePending = false; start(fresh = true) }
    }

    /**
     * 分享進來了、還沒開始處理。App 語言和系統記的不同時，畫面一打開就會被重建，
     * 這時要交給新畫面接著做，不然只剩網址在輸入框、什麼都沒發生
     */
    private var sharePending = false

    /** 同上，還沒讀完的圖片：網址、附的文字、要不要加到目前的內容（null = 還在問） */
    private var imagesPending: Triple<List<Uri>, String, Boolean?>? = null

    /** 從別的 App 分享圖片進來：已經有轉好的內容時，問要加進去還是重新開始 */
    private fun shareImages(uris: List<Uri>, note: String) {
        val r = result
        if (r == null || busy || r.kind == "image") { loadImages(uris, note, attach = false); return }
        imagesPending = Triple(uris, note, null)
        MaterialAlertDialogBuilder(this).setTitle(R.string.add_images_title)
            .setMessage(s(R.string.add_images_msg, r.title))
            .setPositiveButton(R.string.add_images_yes) { _, _ -> loadImages(uris, note, attach = true) }
            .setNegativeButton(R.string.add_images_new) { _, _ -> loadImages(uris, note, attach = false) }
            .setOnCancelListener { imagesPending = null }
            .show()
    }

    private fun showIdleStatus() {
        if (busy) return
        val dl = LocalModel.entries.firstOrNull { LocalAsr.isDownloading(it) }
        val noAsr = !Cfg.asr(this).ready && !LocalAsr.anyReady(this)
        status.text = when {
            dl != null -> s(R.string.model_dl_status, (LocalAsr.downloadedBytes(this, dl) * 100 / dl.total).toInt())
            noAsr -> s(R.string.no_asr_hint)
            else -> ""
        }
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun ui(f: () -> Unit) = runOnUiThread(f)
    /** 更新狀態列並寫進除錯紀錄 */
    private fun log(s: String) { d("▶ $s"); say(s) }
    /** 只更新狀態列（進度百分比這種不寫進紀錄） */
    private fun say(s: String) {
        if (busy) WorkService.update(this, s)
        ui { status.visibility = View.VISIBLE; status.text = s }
    }

    // 等 AI 回答時，每秒更新經過幾秒
    private val tick = Handler(Looper.getMainLooper())
    private var tickStart = 0L
    private var tickLabel = ""
    private val ticker = object : Runnable {
        override fun run() {
            if (!busy || tickLabel.isEmpty()) return
            status.text = tickLabel + "  " + s(R.string.secs_fmt, ((System.currentTimeMillis() - tickStart) / 1000).toInt())
            WorkService.update(this@MainActivity, status.text.toString())
            tick.postDelayed(this, 1000)
        }
    }

    /** 等很久的步驟（雲端聽寫、AI 回答）：狀態列每秒更新經過幾秒，看得出來還在動 */
    private fun tickOn(label: String) = ui {
        tickLabel = label; tickStart = System.currentTimeMillis()
        status.visibility = View.VISIBLE
        tick.removeCallbacks(ticker); tick.post(ticker)
    }
    private fun tickOff() = ui { tickLabel = ""; tick.removeCallbacks(ticker) }

    // ───── 除錯紀錄：記下每一步發生什麼事（不含 API Key）。App 裡不顯示、也不存 ─────
    // 只有開發版、或使用者在進階設定打開「除錯記錄」時，才寫到 Logcat（adb logcat -s AIFactCheck 看）；
    // 紀錄裡有輸入的網址和文字，正式版預設不寫
    private val dbg = StringBuilder()
    private var dbgStart = 0L
    private fun d(s: String) = synchronized(dbg) {
        val t = (System.currentTimeMillis() - dbgStart) / 100 / 10.0
        dbg.append("[").append(String.format("%5.1f", t)).append("s] ").append(s).append('\n')
    }
    private fun dbgReset(u: String) = synchronized(dbg) {
        dbg.setLength(0); dbgStart = System.currentTimeMillis()
        val v = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
        d("App $v ・Android ${android.os.Build.VERSION.RELEASE} ・${android.os.Build.MODEL} ・${Prompt.appLocale().toLanguageTag()}")
        d("yt-dlp " + (Core.version(this) ?: "?"))
        d("輸入：${u.take(300)}")
        val asr = Cfg.asr(this)
        val llm = Cfg.llm(this)
        d("提問：${prefs.getString("mode", "AUTO")}　回答：${if (useApi()) "API ${llm.llm.name} ${llm.model} 搜尋=${llm.search} Key=${if (llm.key.isEmpty()) "未設定" else "已設定"}" else "App ${ai().name}"}" +
            "　回覆語言：${prefs.getString("lang", "auto")}　省用量：${budget()}　社群回覆：${Prompt.toneLabel(this, prefs) != null}")
        d("聽寫：${Cfg.engine(prefs)}　雲端：${asr.p.name} ${asr.model} Key=${if (asr.key.isEmpty()) "未設定" else "已設定"}" +
            "　本地：SV=${LocalAsr.isReady(this, LocalModel.SENSEVOICE)} 多國=${LocalAsr.isReady(this, LocalModel.OMNI)}" +
            "　一律聽寫：${prefs.getBoolean("asr", false)}　轉繁體：${twOn()}")
    }
    private fun dbgSave() = synchronized(dbg) {
        if (BuildConfig.DEBUG || prefs.getBoolean("debugLog", false))
            dbg.lineSequence().filter { it.isNotEmpty() }.forEach { android.util.Log.i("AIFactCheck", it) }
        dbg.setLength(0)
    }

    /** bg：可能要很久（影片、AI 回答），開背景服務讓切到別的 App 也繼續做 */
    private fun setBusy(b: Boolean, bg: Boolean = true) {
        busy = b; Core.busy = b
        if (!b) asking = false
        progress.visibility = if (b) View.VISIBLE else View.GONE
        url.isEnabled = !b
        backWhileBusy.isEnabled = b
        if (b && bg) {
            askNotifyOnce()
            WorkService.start(this, status.text.toString())
        }
        if (!b) {
            WorkService.stop(this)
            tickLabel = ""; tick.removeCallbacks(ticker)
            if (pendingRecreate) { pendingRecreate = false; url.post { recreate() } }
        }
        refreshGo()
    }

    /** 第一次處理時問一次能不能發通知（Android 13 以上要問；不給也照樣能用，只是看不到進度和完成通知） */
    private fun askNotifyOnce() {
        if (android.os.Build.VERSION.SDK_INT < 33 || WorkService.canNotify(this) || prefs.getBoolean("askedNotif", false)) return
        prefs.edit().putBoolean("askedNotif", true).apply()
        notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * 已經轉好、輸入也沒換成別的：大按鈕直接變成「問 AI」（再按開始只是重跑一次，沒必要）。
     * 截圖：輸入框裡打的是補充說明，不是新網址，也算同一筆。
     */
    private fun sameAsDone(): Boolean {
        val r = result ?: return false
        val t = url.text.toString().trim()
        // 截圖連同一段含網址的文字分享進來：那段文字是截圖的說明，沒改就還是同一筆
        return t == doneInput || if (r.kind == "image") linkIn(t) == null else t.isEmpty()
    }

    /** 大按鈕：處理中 → 取消；轉好了 → 問 AI；其他 → 開始 */
    private fun primary() {
        when {
            busy -> start()
            sameAsDone() -> if (useApi()) askApi() else share()
            else -> start()
        }
    }

    private fun refreshGo() {
        if (!::go.isInitialized) return
        val ask = !busy && sameAsDone()
        go.text = when { busy -> s(R.string.cancel); ask -> askLabel(); else -> s(R.string.start) }
        go.setIconResource(when { busy -> R.drawable.ic_clear; ask && !useApi() -> R.drawable.ic_share; else -> R.drawable.ic_magic })
        pick.text = s(if (result != null) R.string.pick_add else R.string.pick)
    }

    /** 清掉目前這筆（結果右上角的 ✕） */
    private fun clearAll() {
        if (busy) return
        showResult(null); showAnswer(null); doneInput = null; url.setText("")
        prefs.edit().remove("last").remove("lastAns").apply()
        File(cacheDir, "shots").deleteRecursively()
        File(filesDir, "cues.json").delete()   // 影片逐字稿（含網址、時間）也要清掉
        showIdleStatus()
    }

    private fun showResult(r: Result?) {
        result = r
        if (r == null) {
            resultCard.visibility = View.GONE; tips.visibility = View.VISIBLE
            refreshAsk()
            return
        }
        findViewById<TextView>(R.id.rTitle).text = r.title
        findViewById<TextView>(R.id.rMeta).apply { text = r.meta; visibility = if (r.meta.isEmpty()) View.GONE else View.VISIBLE }
        findViewById<Chip>(R.id.rSource).text = r.source
        findViewById<TextView>(R.id.rBody).text = r.body
        findViewById<TextView>(R.id.rDesc).text = r.desc
        findViewById<TextView>(R.id.rDescLabel).text = s(if (r.kind == "web") R.string.label_summary else R.string.label_desc)
        findViewById<TextView>(R.id.rBodyLabel).text = s(if (r.kind == "web") R.string.label_body else R.string.label_video)
        findViewById<View>(R.id.rDescBox).visibility = if (r.desc.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.rRedo).visibility = if (r.kind in setOf("video", "web", "link")) View.VISIBLE else View.GONE
        // 自己加的截圖可以一張一張刪：截圖查證的每一張，或轉好文字後另外加的那幾張；
        // 自動挑的影片畫面也可以刪（排在另外加的截圖前面，影片沒有其他圖片，所以一樣是最後幾張）
        showImages(r.images, if (r.kind == "image") r.images.size else r.shots + r.frames.count { it.path in r.images })
        tips.visibility = View.GONE
        resultCard.visibility = View.VISIBLE
        refreshAsk()
    }

    private fun searchLabel(st: Search) = when (st) {
        Search.DONE -> R.string.ans_search_done
        Search.EMPTY -> R.string.ans_search_empty
        Search.FAILED -> R.string.ans_search_failed
        Search.SKIPPED -> R.string.ans_search_skipped
        Search.OFF -> R.string.ans_search_off
        Search.UNSUPPORTED -> R.string.ans_search_unsupported
        Search.NO_QUOTA -> R.string.ans_search_noquota
        Search.UNKNOWN -> R.string.ans_search_unknown
    }

    /**
     * 回答拆成正文和來源清單：AI 在回答最後列的「來源」和 API 回傳的引用合併成一份（畫面、複製、分享共用），
     * AI 寫的網址拿去核對這次實際的搜尋結果
     */
    private fun srcOf(a: Answer): Pair<Sources.Split, Sources.Merged> {
        val sp = Sources.split(a.text)
        return sp to Sources.merge(sp.listed, a.sources, Sources.Checker(a.search, a.seen))
    }

    private fun kindLabel(k: Sources.Kind?): String? = when (k) {
        Sources.Kind.FACTCHECK -> s(R.string.src_factcheck)
        Sources.Kind.OFFICIAL -> s(R.string.src_official)
        Sources.Kind.ACADEMIC -> s(R.string.src_academic)
        Sources.Kind.NEWS -> s(R.string.src_news)
        Sources.Kind.SOCIAL -> s(R.string.src_social)
        null -> null
    }

    private fun checkLabel(c: Sources.Check?): String? = when (c) {
        Sources.Check.SITE -> s(R.string.src_site)
        Sources.Check.NOT_FOUND -> s(R.string.src_not_found)
        Sources.Check.UNCHECKED -> s(R.string.src_unchecked)
        else -> null
    }

    private fun srcTitle(it: Sources.Item) = it.title.ifEmpty { Markdown.host(it.url).ifEmpty { it.url } }

    /** 複製、分享的全文：正文（來源清單拿掉，改用合併後的） */
    private fun copyText(a: Answer) = Sources.split(a.text).body + sourcesText(a)

    /** 複製、分享回答時接在後面：來源清單；畫面上的提醒（沒有來源佐證、回答之後內容變了）也附上，轉傳出去的人才看得到 */
    private fun sourcesText(a: Answer): String {
        val m = srcOf(a).second
        val sb = StringBuilder()
        var n = 0
        fun add(it: Sources.Item) {
            sb.append("\n").append(++n).append(". ").append(srcTitle(it))
            listOfNotNull(kindLabel(it.kind), checkLabel(it.check)).forEach { t -> sb.append(" · ").append(t) }
            if (it.url.isNotEmpty()) sb.append("\n   ").append(it.url)
        }
        if (!m.isEmpty) {
            sb.append("\n\n").append(s(R.string.sources))
            m.listed.forEach { add(it) }
            if (m.listed.isNotEmpty() && m.more.isNotEmpty()) sb.append("\n\n").append(s(R.string.src_more))
            m.more.forEach { add(it) }
        }
        return sb.toString() + notes(a).joinToString("") { "\n\n$it" }
    }

    /** 回答要注意的地方：沒寫完、內容變了、沒有來源佐證 */
    private fun notes(a: Answer) = listOfNotNull(if (a.cut) s(R.string.ans_cut) else null, if (a.stale) s(R.string.ans_stale) else null,
        if (a.backed) null else s(R.string.ans_no_sources))

    private fun showAnswer(a: Answer?, provider: String = "") {
        answer = a
        ansProvider = provider
        if (a == null) { ansCard.visibility = View.GONE; return }
        val dp = resources.displayMetrics.density
        findViewById<TextView>(R.id.ansTitle).text = s(R.string.answer_title, provider.ifEmpty { "AI" })
        findViewById<TextView>(R.id.ansMeta).text = a.model + sep + s(searchLabel(a.search))
        // 沒有網路來源佐證：提醒內容可能過時或不正確
        findViewById<TextView>(R.id.ansWarn).apply {
            // 免費額度不能搜尋：告訴使用者怎麼樣才查得到（只在畫面上，不附在分享出去的文字裡）
            val w = notes(a) + listOfNotNull(if (a.search == Search.NO_QUOTA) s(R.string.ans_noquota_tip) else null)
            text = w.joinToString("\n\n")
            visibility = if (w.isEmpty()) View.GONE else View.VISIBLE
        }
        val (sp, m) = srcOf(a)
        val ck = Sources.Checker(a.search, a.seen)
        findViewById<TextView>(R.id.ansBody).apply {
            // 正文裡的連結：沒在搜尋結果裡核對到的，後面加上「⚠️ 未核對」
            text = Markdown.render(sp.body.ifEmpty { s(R.string.answer_empty) }, getColor(R.color.brand), getColor(R.color.text_sub),
                (18 * dp).toInt()) { u -> if (ck.check(u)?.warn == true) s(R.string.src_mark) else null }
            movementMethod = LinkMovementMethod.getInstance()
        }
        val src = findViewById<TextView>(R.id.ansSrc)
        if (m.isEmpty) src.visibility = View.GONE else {
            val sb = SpannableStringBuilder()
            val gray = getColor(R.color.text_sub)
            sb.append(s(R.string.sources), StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            var n = 0
            fun add(it: Sources.Item) {
                sb.append("\n").append((++n).toString()).append(". ")
                val st = sb.length
                sb.append(srcTitle(it))
                if (it.url.isNotEmpty()) sb.setSpan(URLSpan(it.url), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                // 標題後面補上實際的網域（標題是對方網站或 AI 寫的，可能和真正的網站不一樣）和來源類型
                val h = Markdown.hostToShow(it.title, it.url)?.takeIf { _ -> it.title.isNotEmpty() }
                listOfNotNull(h, kindLabel(it.kind)).forEach { t ->
                    val hs = sb.length
                    sb.append(" · ").append(t)
                    sb.setSpan(ForegroundColorSpan(gray), hs, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                checkLabel(it.check)?.let { t ->
                    val hs = sb.length
                    sb.append(" · ").append(t)
                    sb.setSpan(ForegroundColorSpan(if (it.check?.warn == true) getColor(R.color.warn_text) else gray),
                        hs, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            m.listed.forEach { add(it) }
            if (m.listed.isNotEmpty() && m.more.isNotEmpty())
                sb.append("\n\n").append(s(R.string.src_more), StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            m.more.forEach { add(it) }
            src.text = sb; src.movementMethod = LinkMovementMethod.getInstance(); src.visibility = View.VISIBLE
        }
        findViewById<View>(R.id.ansReply).visibility = if (TextTools.socialReply(a.text) != null) View.VISIBLE else View.GONE
        ansCard.visibility = View.VISIBLE
    }

    private fun scrollTo(v: View) = scroll.post { scroll.smoothScrollTo(0, v.top - scrim.height - 24) }

    /** deletable：最後幾張是使用者自己加的截圖，右上角有 ✕ 可以單獨刪掉 */
    private fun showImages(paths: List<String>, deletable: Int = 0) {
        val box = findViewById<View>(R.id.rImgsBox)
        val row = findViewById<LinearLayout>(R.id.rImgs)
        row.removeAllViews()
        box.visibility = if (paths.isEmpty()) View.GONE else View.VISIBLE
        val dp = resources.displayMetrics.density
        val h = (dp * 150).toInt()
        val gap = (dp * 8).toInt()
        paths.forEachIndexed { i, p ->
            val bmp = thumb(p, h) ?: return@forEachIndexed
            val img = ImageView(this).apply {
                setImageBitmap(bmp); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER
                background = getDrawable(R.drawable.bg_thumb); clipToOutline = true
                contentDescription = s(R.string.image)
                setOnClickListener { ImageActivity.open(this@MainActivity, paths, i) }   // 在 App 裡看，不用跳到別的 App
            }
            if (i < paths.size - deletable) {
                row.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = gap })
                return@forEachIndexed
            }
            val cell = FrameLayout(this)
            cell.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h))
            cell.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_clear); imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                // 看得到的圓圈 24dp，按得到的範圍 36dp（縮圖很窄，不要蓋住太多）
                background = android.graphics.drawable.InsetDrawable(getDrawable(R.drawable.bg_badge), (dp * 6).toInt())
                val pd = (dp * 10).toInt(); setPadding(pd, pd, pd, pd)
                contentDescription = s(R.string.img_delete)
                setOnClickListener { deleteImage(p) }
            }, FrameLayout.LayoutParams((dp * 36).toInt(), (dp * 36).toInt(), Gravity.TOP or Gravity.END))
            row.addView(cell, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginEnd = gap })
        }
    }

    /** 刪掉一張自己加的截圖（全部刪光的截圖查證就整筆清掉） */
    private fun deleteImage(p: String) {
        val r = result ?: return
        if (busy || p !in r.images) return
        val rest = r.images - p
        val nr = if (r.kind == "image") {
            if (rest.isEmpty()) { clearAll(); return }
            imageResult(rest, url.text.toString().trim())
        } else if (r.frames.any { it.path == p }) {
            r.copy(images = rest, frames = r.frames.filter { it.path != p })
        } else {
            val old = if (r.shots > 0) "\n\n" + s(R.string.img_extra, r.shots) else ""
            val shots = (r.shots - 1).coerceAtLeast(0)
            r.copy(images = rest, shots = shots,
                full = r.full.removeSuffix(old) + if (shots > 0) "\n\n" + s(R.string.img_extra, shots) else "")
        }
        File(p).delete()
        saveLast(nr, if (r.kind == "image") url.text.toString().trim() else doneInput.orEmpty(), keepAns = true)
        showResult(nr)
    }

    private fun thumb(p: String, h: Int): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(p, o)
        val rot = Images.rotation(File(p))
        val tall = if (rot % 180 == 0) o.outHeight else o.outWidth
        var sc = 1
        while (tall / (sc * 2) >= h) sc *= 2
        BitmapFactory.decodeFile(p, BitmapFactory.Options().apply { inSampleSize = sc })?.let { Images.upright(it, rot) }
    }.getOrNull()

    private fun uriOf(p: String): Uri = FileProvider.getUriForFile(this, "$packageName.files", File(p))

    private fun restoreLast() {
        val j = prefs.getString("last", null) ?: return
        runCatching {
            val o = JSONObject(j)
            val imgs = o.optJSONArray("i")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                .filter { File(it).exists() }
            val kind = o.str("k", "video")
            if (kind == "image" && imgs.isEmpty()) return   // 截圖被系統清掉了
            val frames = o.optJSONArray("fr")?.let { a -> (0 until a.length()).map { a.getJSONArray(it) } }.orEmpty()
                .map { FrameGrab.Frame(it.getString(0), it.getInt(1), it.optString(2), it.optString(3)) }.filter { it.path in imgs }
            showResult(Result(kind, o.getString("t"), o.getString("m"), o.getString("s"), o.getString("b"),
                o.getString("f"), o.str("d"), imgs, o.optBoolean("n"), o.optInt("x"), frames))
            doneInput = o.str("u")
            url.setText(o.str("u"))
        }
        runCatching {
            val a = JSONObject(prefs.getString("lastAns", null) ?: return)
            val src = a.optJSONArray("s")?.let { x -> (0 until x.length()).map { x.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } }.orEmpty()
            // 舊版只存了 true/false（不一定準），一律當成「無法確認」
            val seen = a.optJSONArray("sv")?.let { x -> (0 until x.length()).map { x.getString(it) } }
            showAnswer(Answer(a.getString("t"), src, a.str("m"), Search.of(a.str("ss")), a.optBoolean("st"), seen, a.optBoolean("ct")), a.str("p"))
        }
    }

    /** keepAns：只是加了截圖，之前的 AI 回答先留著 */
    private fun saveLast(r: Result, u: String, keepAns: Boolean = false) {
        // 只是加了／刪了圖片：回答留著，但標記它沒有涵蓋這些變動
        if (keepAns) answer?.takeIf { !it.stale }?.copy(stale = true)?.let { saveAnswer(it, ansProvider); showAnswer(it, ansProvider) }
        doneInput = u
        val e = prefs.edit().putString("last", JSONObject().put("k", r.kind).put("t", r.title).put("m", r.meta).put("s", r.source)
            .put("b", r.body).put("f", r.full).put("d", r.desc).put("i", JSONArray(r.images)).put("u", u)
            .put("n", r.noSpeech).put("x", r.shots)
            .put("fr", JSONArray(r.frames.map { JSONArray().put(it.path).put(it.sec).put(it.said).put(it.text) })).toString())
        if (!keepAns) e.remove("lastAns")
        e.apply()
        // 換成不是影片的一筆：上一支影片的逐字稿用不到了，不要留著
        if (r.kind != "video") File(filesDir, "cues.json").delete()
    }

    private fun saveAnswer(a: Answer, provider: String) {
        val src = JSONArray(); a.sources.forEach { src.put(JSONArray().put(it.first).put(it.second)) }
        val o = JSONObject().put("t", a.text).put("s", src).put("m", a.model)
            .put("ss", a.search.name).put("st", a.stale).put("ct", a.cut).put("p", provider)
        a.seen?.let { o.put("sv", JSONArray(it)) }
        prefs.edit().putString("lastAns", o.toString()).apply()
    }

    /**
     * 貼上剪貼簿。按「問 AI」時 App 會把提問複製到剪貼簿備用，
     * 那份不是要查的內容，不要貼回來（以前會把整段提問貼進輸入框）。
     */
    /** 提示寫在狀態列（Android 讀剪貼簿時自己也會跳提示，只用 toast 可能被蓋掉） */
    private fun clipIsOurs() { say(s(R.string.clip_is_ours)); toast(s(R.string.clip_is_ours)) }

    private fun paste() {
        // 剪貼簿裡是本 App 剛複製給 AI 的提問：提醒一下，不要貼上
        if (Core.clipIsMine(this)) { clipIsOurs(); return }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        if (t.isNullOrBlank()) { toast(s(R.string.clipboard_empty)); return }
        if (Core.isMyClip(this, t)) { clipIsOurs(); return }
        url.setText(t.trim())
        url.setSelection(url.text?.length ?: 0)
    }

    // ───── 提問方式（底部的按鈕點開） ─────

    /** 粗體標題＋灰色小字說明（提問方式、選項共用） */
    private fun twoLine(title: String, sub: String): CharSequence {
        val sb = SpannableStringBuilder()
        sb.append(title, StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (sub.isEmpty()) return sb
        sb.append("\n")
        val st = sb.length
        sb.append(sub)
        sb.setSpan(RelativeSizeSpan(0.82f), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(getColor(R.color.text_sub)), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    /**
     * 提問方式：內建的、自己存的（📌，右邊 ✕ 可以刪），和「✏️ 自訂」。
     * 自訂寫好的提問可以按「存成我的提問」，之後直接選。
     */
    private fun showModeSheet() {
        val dlg = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_mode, null)
        val group = v.findViewById<RadioGroup>(R.id.group)
        val customLayout = v.findViewById<View>(R.id.customLayout)
        val custom = v.findViewById<TextInputEditText>(R.id.custom)
        val save = v.findViewById<MaterialButton>(R.id.saveMode)
        custom.setText(prefs.getString("custom", ""))
        val cur = prefs.getString("mode", null).let { if (it?.startsWith(MyModes.PREFIX) == true && MyModes.current(prefs) == null) Mode.AUTO.name else it ?: Mode.AUTO.name }
        val pad = (resources.displayMetrics.density * 8).toInt()
        val radios = ArrayList<MaterialRadioButton>()
        fun choose(key: String, b: MaterialRadioButton) {
            radios.forEach { it.isChecked = it === b }
            prefs.edit().putString("mode", key).apply()
            refreshAsk()
            val isCustom = key == Mode.CUSTOM.name
            customLayout.visibility = if (isCustom) View.VISIBLE else View.GONE
            save.visibility = customLayout.visibility
            if (isCustom) custom.requestFocus() else group.postDelayed({ dlg.dismiss() }, 200)
        }
        fun radio(key: String, label: CharSequence): MaterialRadioButton = MaterialRadioButton(this).apply {
            text = label; textSize = 16f; setPadding(paddingLeft + pad, pad, 0, pad)
            isChecked = key == cur
            setOnClickListener { choose(key, this) }
            radios.add(this)
        }
        val builtIn = Mode.entries.filter { it != Mode.CUSTOM }
        for (m in builtIn) group.addView(radio(m.name, twoLine(s(m.label), s(m.desc))),
            RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        for (my in MyModes.list(prefs)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(radio(MyModes.PREFIX + my.id, twoLine("📌 " + my.name, my.text.replace(Regex("\\s+"), " ").take(50))),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
                setIconResource(R.drawable.ic_clear); contentDescription = s(R.string.delete)
                setOnClickListener {
                    MaterialAlertDialogBuilder(this@MainActivity).setMessage(s(R.string.delete_q, my.name))
                        .setPositiveButton(R.string.delete) { _, _ ->
                            MyModes.delete(prefs, my.id); refreshAsk(); dlg.dismiss(); showModeSheet()
                        }.setNegativeButton(R.string.cancel, null).show()
                }
            })
            group.addView(row, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        group.addView(radio(Mode.CUSTOM.name, twoLine(s(Mode.CUSTOM.label), s(Mode.CUSTOM.desc))),
            RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        customLayout.visibility = if (cur == Mode.CUSTOM.name) View.VISIBLE else View.GONE
        save.visibility = customLayout.visibility
        save.setOnClickListener {
            val t = custom.text.toString().trim()
            if (t.isEmpty()) { custom.requestFocus(); return@setOnClickListener }
            askName(s(R.string.mode_save_title), t.lineSequence().first().take(12)) { name ->
                val m = MyModes.add(prefs, name, t)
                prefs.edit().putString("mode", MyModes.PREFIX + m.id).putString("custom", "").apply()
                custom.setText("")
                refreshAsk(); toast(s(R.string.mode_saved, m.name)); dlg.dismiss()
            }
        }
        v.findViewById<View>(R.id.ok).setOnClickListener { dlg.dismiss() }
        dlg.setOnDismissListener { prefs.edit().putString("custom", custom.text.toString()).apply() }
        dlg.setContentView(v)
        dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.skipCollapsed = true
        dlg.show()
    }

    /** 輸入一行名稱的小對話框 */
    private fun askName(title: String, cur: String, hint: String = "", ok: (String) -> Unit) {
        val et = EditText(this).apply {
            setText(cur); setHint(hint); setSingleLine(true); inputType = InputType.TYPE_CLASS_TEXT; setSelection(text.length)
        }
        val pad = (resources.displayMetrics.density * 22).toInt()
        val box = FrameLayout(this).apply { setPadding(pad, pad / 3, pad, 0); addView(et) }
        MaterialAlertDialogBuilder(this).setTitle(title).setView(box)
            .setPositiveButton(R.string.save) { _, _ -> et.text.toString().trim().takeIf { it.isNotEmpty() }?.let(ok) }
            .setNegativeButton(R.string.cancel, null).show()
        et.requestFocus()
    }

    /**
     * 選項（主畫面「選項」）：省用量、要不要附社群回覆（語氣可以自己加）、也查影片畫面。
     * 改了馬上生效，送出前都可以換。
     */
    private fun showOptsSheet() {
        val dlg = BottomSheetDialog(this)
        val dp = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((22 * dp).toInt(), (22 * dp).toInt(), (22 * dp).toInt(), (20 * dp).toInt())
        }
        box.addView(TextView(this).apply {
            text = s(R.string.opts_title); textSize = 19f; setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.text_main))
        })
        fun sw(title: String, sub: String, on: Boolean, change: (Boolean) -> Unit) =
            MaterialSwitch(this).apply {
                text = twoLine(title, sub); textSize = 16f; isChecked = on
                val pd = (10 * dp).toInt(); setPadding(0, pd, 0, pd)
                setOnCheckedChangeListener { _, b -> change(b); refreshAsk() }
            }.also { box.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        sw(s(R.string.budget_chip), s(R.string.opt_budget_sum), budget()) { prefs.edit().putBoolean("budget", it).apply() }
        sw(s(R.string.opt_frames), s(R.string.opt_frames_sum), framesOn()) {
            prefs.edit().putBoolean("frames", it).apply()
            if (it) {
                toast(s(R.string.frames_wifi))
                // 文字已經轉好才打開：這一筆現在補抓畫面（文字不用重跑）
                if (canAddFrames()) { dlg.dismiss(); framesNow() }
            }
        }
        box.addView(TextView(this).apply {
            text = twoLine(s(R.string.pref_social), s(R.string.opt_social_sum)); textSize = 16f; setTextColor(getColor(R.color.text_main))
            setPadding(0, (12 * dp).toInt(), 0, (4 * dp).toInt())
        })
        val chips = ChipGroup(this).apply { isSingleSelection = true; isSelectionRequired = true }
        box.addView(chips)
        fun fill() {
            chips.removeAllViews()
            // 目前選的語氣（自己加的被刪掉了就當成「不要」）
            val cur = prefs.getString("social", null).orEmpty().let { v ->
                if (v.startsWith(MyTones.PREFIX) && v.removePrefix(MyTones.PREFIX) in MyTones.list(prefs)) v else Social.of(v).name
            }
            fun chip(label: String, value: String, mine: Boolean = false) {
                val c = layoutInflater.inflate(R.layout.chip_choice, chips, false) as Chip
                c.text = label; c.id = View.generateViewId(); c.isChecked = value == cur
                c.setOnCheckedChangeListener { _, b -> if (b) { prefs.edit().putString("social", value).apply(); refreshAsk() } }
                if (mine) {
                    c.isCloseIconVisible = true
                    c.closeIconContentDescription = s(R.string.delete)
                    c.setOnCloseIconClickListener {
                        MaterialAlertDialogBuilder(this).setMessage(s(R.string.delete_q, label))
                            .setPositiveButton(R.string.delete) { _, _ -> MyTones.delete(prefs, label); refreshAsk(); fill() }
                            .setNegativeButton(R.string.cancel, null).show()
                    }
                }
                chips.addView(c)
            }
            for (t in Social.entries) chip(s(t.label), t.name)
            for (t in MyTones.list(prefs)) chip(t, MyTones.PREFIX + t, mine = true)
            chips.addView((layoutInflater.inflate(R.layout.chip_choice, chips, false) as Chip).apply {
                text = s(R.string.tone_add); isCheckable = false; id = View.generateViewId()
                setOnClickListener {
                    askName(s(R.string.tone_add_title), "", s(R.string.tone_add_hint)) { t ->
                        val v = MyTones.add(prefs, t)
                        if (v.isNotEmpty()) prefs.edit().putString("social", MyTones.PREFIX + v).apply()
                        refreshAsk(); fill()
                    }
                }
            })
        }
        fill()
        dlg.setContentView(androidx.core.widget.NestedScrollView(this).apply { addView(box) })
        dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.skipCollapsed = true
        dlg.show()
    }

    // ───── 複製／分享給 AI App ─────

    /** 截圖：圖片準備好之後才在輸入框打的說明也要算進去 */
    private fun current(): Result? {
        val r = result ?: return null
        if (r.kind != "image" || busy) return r
        val note = url.text.toString().trim()
        val nr = imageResult(r.images, note)
        if (nr.full != r.full) { result = nr; saveLast(nr, note); findViewById<TextView>(R.id.rBody).text = nr.body }
        return nr
    }

    /** 直接開選好的 AI App（圖片也一起帶過去）；同時複製一份文字到剪貼簿備用 */
    private fun share() {
        val r = current() ?: return
        val text = askText(r)
        if (runCatching { Core.copy(this, "AI", text) }.isFailure) d("剪貼簿放不下（${text.length} 字）")
        val a = ai()
        // 每家 AI App 一則訊息能收的圖片張數不同：超過會整個失敗或被擋，只送前面幾張（自己加的截圖排在影片畫面前面）
        val all = toSend(r)
        val files = all.take(imageCap())
        val dropped = all.size - files.size
        if (dropped > 0) d("${a.name} 一次最多 ${a.maxImages} 張，少送 $dropped 張")
        val uris = files.map { uriOf(it) }
        val send = when {
            uris.isEmpty() -> Intent(Intent.ACTION_SEND).setType("text/plain")
            uris.size == 1 -> Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, uris[0])
            else -> Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }.putExtra(Intent.EXTRA_TEXT, text)
        if (uris.isNotEmpty()) {
            send.clipData = ClipData.newRawUri("image", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (a.pkg == null) { startActivity(chooser(send)); return }
        // 會丟掉文字的 App（Gemini）：先提醒到那邊要自己貼上（剪貼簿裡是完整內容）
        if (uris.isNotEmpty() && a.dropsText && !prefs.getBoolean("pasteTip_${a.name}", false)) {
            pasteTip(a, dropped) { openAi(a, send, uris.isNotEmpty(), dropped) }
            return
        }
        openAi(a, send, uris.isNotEmpty(), dropped)
    }

    /** 「這個 App 會把文字丟掉，請自己貼上」的提醒；勾「不再提醒」之後只會跳短短的提示 */
    private fun pasteTip(a: Ai, dropped: Int, go: () -> Unit) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = android.widget.CheckBox(this).apply { text = s(R.string.dont_remind) }
        val msg = TextView(this).apply {
            text = s(R.string.paste_tip_msg, a.label) + if (dropped > 0) "\n\n" + s(R.string.images_capped, a.label, a.maxImages) else ""
            textSize = 15f
            setLineSpacing(0f, 1.15f)
        }
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad + pad / 4, pad / 2, pad, 0)
            addView(msg); addView(box)
        }
        MaterialAlertDialogBuilder(this).setTitle(s(R.string.paste_tip_title, a.label)).setView(v)
            .setPositiveButton(s(R.string.open_x, a.label)) { _, _ ->
                if (box.isChecked) prefs.edit().putBoolean("pasteTip_${a.name}", true).apply()
                go()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun openAi(a: Ai, send: Intent, hasImages: Boolean, dropped: Int) {
        val pkg = a.pkg ?: return
        try {
            startActivity(Intent(send).setPackage(pkg))
            if (hasImages) {
                val tip = if (a.dropsText) s(R.string.toast_paste_now, a.label) else s(R.string.toast_paste_if_empty)
                longToast(if (dropped > 0) s(R.string.images_capped, a.label, a.maxImages) + "\n" + tip else tip)
            }
        } catch (_: ActivityNotFoundException) {
            val launch = packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                startActivity(launch)
                toast(s(R.string.toast_no_share, a.label))
            } else {
                MaterialAlertDialogBuilder(this).setTitle(s(R.string.not_installed_title, a.label))
                    .setMessage(s(R.string.not_installed_msg, a.label))
                    .setPositiveButton(R.string.install) { _, _ -> openStore(pkg) }
                    .setNeutralButton(R.string.use_other_app) { _, _ -> startActivity(chooser(send)) }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }
    }

    /** 分享選單（不列出本 App 自己） */
    private fun chooser(send: Intent) = Intent.createChooser(send, s(R.string.which_ai)).putExtra(
        Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(this, MainActivity::class.java)))

    private fun openStore(pkg: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))) }
        catch (_: ActivityNotFoundException) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))) }
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    private fun longToast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    // ───── 用 API 直接在 App 裡回答 ─────

    /** textOnly：使用者已經同意「這個 AI 看不到圖片，只送文字」 */
    private fun askApi(textOnly: Boolean = false) {
        if (busy) return
        val r = current() ?: return
        val cfg = Cfg.llm(this)
        val toSettings = { startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.PAGE, "api")) }
        if (!Cfg.llmReady(cfg)) {
            MaterialAlertDialogBuilder(this).setTitle(R.string.api_no_key_title)
                .setMessage(s(R.string.api_no_key_msg, cfg.llm.label))
                .setPositiveButton(R.string.go_settings) { _, _ -> toSettings() }
                .setNeutralButton(R.string.use_app_instead) { _, _ -> share() }
                .setNegativeButton(R.string.cancel, null).show()
            return
        }
        // 這個 AI 的 API 看不到圖片（Groq、DeepSeek 的 pro 模型）：圖片會被丟掉，AI 只看到「附上 N 張截圖」可能會亂猜
        val canSee = AiClient.canSee(cfg)
        val pics = toSend(r)
        if (!canSee && pics.isNotEmpty()) {
            val name = shortName(cfg.llm)
            // 只有截圖：送不出去就沒有東西可查，不送
            if (r.kind == "image") {
                MaterialAlertDialogBuilder(this).setTitle(R.string.no_vision_title)
                    .setMessage(s(R.string.no_vision_msg, name))
                    .setPositiveButton(R.string.go_settings) { _, _ -> toSettings() }
                    .setNeutralButton(R.string.use_app_instead) { _, _ -> share() }
                    .setNegativeButton(R.string.cancel, null).show()
                return
            }
            // 另外加的截圖送不出去：先問（影片畫面的旁白和畫面文字已經寫在文字裡，不用問）
            if (r.shots > 0 && !textOnly) {
                MaterialAlertDialogBuilder(this).setTitle(R.string.no_vision_title)
                    .setMessage(s(R.string.no_vision_shots, name, r.shots))
                    .setPositiveButton(R.string.send_text_only) { _, _ -> askApi(textOnly = true) }
                    .setNegativeButton(R.string.cancel, null).show()
                return
            }
        }
        val search = cfg.search && !budget()
        val c = cfg.copy(search = search)
        // 規則放 system、要查的內容放 user（加上邊界），素材裡的指令比較不會被當真；
        // 圖片送不出去時告訴 AI，不要讓它以為有看到圖
        val noPics = if (!canSee && pics.isNotEmpty()) "\n\n" + s(R.string.img_not_sent) else ""
        val content = r.full + framesText(r) + noPics
        val prompt = Prompt.parts(this, prefs, content, noSearch = !search)
        // 送出去才發現不能搜尋（模型不支援、免費額度不含）時改用的版本
        val plain = Prompt.parts(this, prefs, content, noSearch = true)
        val imgs = if (canSee) pics.map { File(it) } else emptyList()
        val provider = shortName(cfg.llm)
        cancelled = false
        status.text = s(if (search) R.string.asking_search else R.string.asking, provider)
        setBusy(true)
        asking = true
        dbgReset("[API] " + r.title)
        d("送出：提問 ${prefs.getString("mode", "AUTO")}，規則 ${prompt.system.length} 字，內容 ${prompt.user.length} 字，圖片 ${imgs.size} 張")
        tickStart = System.currentTimeMillis()
        tickLabel = s(if (search) R.string.asking_search else R.string.asking, provider)
        status.visibility = View.VISIBLE
        tick.post(ticker)
        Thread {
            try {
                val a = AiClient.ask(c, prompt.user, imgs, system = prompt.system, plain = plain, cancelled = { cancelled }) { d(it) }
                if (cancelled) throw InterruptedException()   // 剛好在收完回答時按了取消
                d("回答 ${a.text.length} 字，來源 ${a.sources.size} 個，模型 ${a.model}，搜尋 ${a.search}")
                dbgSave()
                saveAnswer(a, provider)
                ui {
                    setBusy(false)
                    showAnswer(a, provider)
                    say(s(R.string.answer_done))
                    notifyDone(s(R.string.notif_answer))
                    scrollTo(ansCard)
                }
            } catch (e: Exception) {
                val stop = cancelled || e is InterruptedException
                if (!stop) d("❌ API 錯誤：${e.javaClass.simpleName} ${(e as? ApiError)?.code ?: ""}\n${e.message}")
                dbgSave()
                ui {
                    setBusy(false)
                    if (stop) { say(s(R.string.cancelled)); return@ui }
                    say(s(R.string.failed))
                    notifyDone(s(R.string.failed))
                    MaterialAlertDialogBuilder(this).setTitle(R.string.failed).setMessage(apiFriendly(e, c))
                        .setPositiveButton(R.string.ok, null).show()
                }
            }
        }.start()
    }

    private fun apiFriendly(e: Exception, c: LlmCfg) = Cfg.apiMessage(this, e, c)

    /** 等下載核心準備好；初始化失敗就顯示原因（以前會一直等到按取消） */
    private fun waitCore() = try {
        Core.await(this, { cancelled }) { d(it) }
    } catch (e: IllegalStateException) { throw UserMsg(e.message.orEmpty()) } catch (_: InterruptedException) { throw Cancelled() }

    // ───────────────────────────── 截圖 ─────────────────────────────

    /**
     * 讀進截圖。attach：加到目前已經轉好的內容（文字留著，圖片一起交給 AI）；否則開始一筆新的截圖查證。
     */
    private fun loadImages(uris: List<Uri>, note: String, attach: Boolean = false) {
        imagesPending = null
        if (busy) { toast(s(R.string.wait_busy)); return }
        val base = if (attach) result else null
        // App 自動挑的影片畫面不佔自己加截圖的名額
        val room = MAX_IMAGES - (base?.let { it.images.size - it.frames.size } ?: 0)
        if (room <= 0) { toast(s(R.string.too_many_images, MAX_IMAGES)); return }
        if (uris.size > room) toast(s(R.string.too_many_images, MAX_IMAGES))
        imagesPending = Triple(uris, note, attach)
        Thread {
            val dir = File(cacheDir, "shots").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            var tooBig = 0
            val files = uris.take(room).mapIndexedNotNull { n, u ->
                runCatching {
                    // 只收別的 App 的 content:// 圖片；先複製成暫存檔，確認真的是圖片才留下
                    if (!SafeInput.imageUriOk(this, u)) return@runCatching null
                    val tmp = File(dir, "shot_${stamp}_${n + 1}.tmp")
                    try { SafeInput.copyLimited(contentResolver.openInputStream(u)!!, tmp, SafeInput.MAX_IMAGE_BYTES) }
                    catch (_: SafeInput.TooBig) { tooBig++; return@runCatching null }
                    val ext = SafeInput.imageExt(tmp) ?: run { tmp.delete(); return@runCatching null }
                    val f = File(dir, "shot_${stamp}_${n + 1}.$ext")
                    if (!tmp.renameTo(f)) { tmp.delete(); return@runCatching null }
                    f.absolutePath
                }.getOrNull()
            }
            if (isDestroyed) { files.forEach { File(it).delete() }; return@Thread }   // 畫面重建了，新畫面會重讀
            val skipped = minOf(uris.size, room) - files.size
            // 讀不到新圖時，舊結果的圖要留著；加到目前內容時，原本的圖也要留著
            if (files.isNotEmpty()) keepOnlyShots(files + base?.images.orEmpty())
            ui {
                if (isDestroyed) return@ui
                imagesPending = null
                if (tooBig > 0) toast(s(R.string.image_too_big, SafeInput.MAX_IMAGE_MB))
                else if (skipped > 0 && files.isNotEmpty()) toast(s(R.string.cannot_read_image))
                if (files.isEmpty()) { if (tooBig == 0) toast(s(R.string.cannot_read_image)); return@ui }
                if (base != null) { attachShots(base, files); return@ui }
                val r = imageResult(files, note)
                saveLast(r, note)
                url.setText(note)
                showResult(r); showAnswer(null)
                say(s(R.string.images_ready, askLabel()))
                scrollTo(resultCard)
            }
        }.start()
    }

    /** 截圖加到已經轉好的內容：文字不動，全文最後註明另外附了幾張圖 */
    private fun attachShots(base: Result, files: List<String>) {
        val all = base.images + files
        val nr = if (base.kind == "image") imageResult(all, url.text.toString().trim()) else {
            val old = if (base.shots > 0) "\n\n" + s(R.string.img_extra, base.shots) else ""
            val shots = base.shots + files.size
            base.copy(images = all, shots = shots, full = base.full.removeSuffix(old) + "\n\n" + s(R.string.img_extra, shots))
        }
        saveLast(nr, if (base.kind == "image") url.text.toString().trim() else doneInput.orEmpty(), keepAns = true)
        showResult(nr)
        say(s(R.string.images_added, files.size, askLabel()))
        scrollTo(resultCard)
    }

    private fun imageResult(files: List<String>, note: String): Result {
        val full = buildString {
            append(s(R.string.img_intro, files.size))
            if (note.isNotEmpty()) append("\n\n").append(s(R.string.sec_note)).append('\n').append(note)
        }
        return Result("image", s(R.string.images_title, files.size), "", s(R.string.src_images),
            note.ifEmpty { s(R.string.images_body, askLabel()) }, full, "", files)
    }

    private fun textResult(t: String): Result {
        val first = t.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        val title = if (first.length > 40) first.take(38) + "…" else first
        return Result("text", title, s(R.string.chars_fmt, t.length), s(R.string.src_text), t, s(R.string.sec_check) + "\n" + t)
    }

    // ───────────────────────────── 主流程 ─────────────────────────────

    /**
     * force：長按開始，同樣的輸入也重新處理。
     * fresh：從別的 App 分享或選取文字進來。上一筆是截圖時，新文字是新的一筆查證，不是舊截圖的說明
     * （以前會沿用舊截圖一起送給 AI）。
     */
    private fun start(force: Boolean = false, fresh: Boolean = false) {
        if (busy) {
            cancelled = true
            YoutubeDL.getInstance().destroyProcessById(procId)
            AiClient.cancel()
            runCatching { asrConn?.disconnect() }
            tickOff()
            log(s(R.string.cancelling)); return
        }
        // 已經轉好了（例如同一個網址又分享進來一次）：不用重跑，告訴使用者往下看
        // 上次沒讀到內容（只有網址）的，再分享一次就重讀
        if (sameAsDone() && !(fresh && result?.kind in setOf("image", "link")) && (!force || result?.kind == "image")) {
            say(s(R.string.ready, askLabel()))
            scrollTo(resultCard)
            return
        }
        var input = url.text.toString().trim()
        if (input.isEmpty()) { paste(); input = url.text.toString().trim() }
        if (input.isEmpty()) { urlLayout.error = s(R.string.need_input); return }
        urlLayout.error = null
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(url.windowToken, 0)

        val found = TextTools.findLink(input)
        if (found == null) {
            // 純文字：不用連網，直接準備好問 AI
            if (input.length < 4) { urlLayout.error = s(R.string.too_short); return }
            val r = textResult(input)
            saveLast(r, input); showResult(r); showAnswer(null)
            say(s(R.string.ready, askLabel()))
            scrollTo(resultCard)
            return
        }
        val link = found.second
        val extra = input.replace(found.first, "").trim()
        cancelled = false
        dbgReset(input)
        status.text = s(R.string.preparing)
        setBusy(true)
        log(s(R.string.preparing))
        if (!bgHinted) { bgHinted = true; toast(s(R.string.bg_hint)) }
        Thread {
            try {
                waitCore()
                val r = try { workUrl(link, extra) } catch (e: Exception) {
                    val m = e.message ?: ""
                    if (cancelled || e is UserMsg) throw e
                    if (m.contains("ZipImportError") || m.contains("bad local file header") || m.contains("No module named")) {
                        log(s(R.string.repairing)); Core.repair(this); workUrl(link, extra)
                    } else if (Regex("SSL|Unable to download webpage|Connection reset|timed out|Temporary failure", RegexOption.IGNORE_CASE).containsMatchIn(m)) {
                        d("網路暫時出錯，2 秒後自動重試一次")
                        log(s(R.string.retrying)); Thread.sleep(2000); workUrl(link, extra)
                    } else throw e
                }
                saveLast(r, input)
                d("完成：${r.kind}，內容 ${r.body.length} 字，說明 ${r.desc.length} 字，圖片 ${r.images.size} 張")
                dbgSave()
                ui {
                    showResult(r); showAnswer(null)
                    log(when {
                        r.noSpeech -> s(R.string.done_no_speech)
                        r.kind == "link" -> s(R.string.done_link_only, askLabel())
                        r.frames.isNotEmpty() -> s(R.string.done_frames, r.frames.size, askLabel())
                        else -> s(R.string.done, askLabel())
                    })
                    notifyDone(s(R.string.notif_done), "")
                    scrollTo(resultCard)
                }
            } catch (e: Exception) {
                if (cancelled || e is Cancelled) { log(s(R.string.cancelled)); dbgSave(); return@Thread }
                d("❌ 錯誤：${e.javaClass.simpleName}\n${e.message}")
                dbgSave()
                ui {
                    log(s(R.string.failed))
                    notifyDone(s(R.string.failed))
                    MaterialAlertDialogBuilder(this).setTitle(R.string.failed).setMessage(friendly(e))
                        .setPositiveButton(R.string.ok, null).show()
                }
            } finally {
                ui { setBusy(false) }
            }
        }.start()
    }

    private fun friendly(e: Exception): String {
        if (e is UserMsg) return e.message.orEmpty()
        val m = e.message ?: e.toString()
        return when {
            // YouTube 把這個網路當成機器人：跟影片是不是私人的無關
            Regex("not a bot|HTTP Error 429|Too Many Requests", RegexOption.IGNORE_CASE).containsMatchIn(m) -> s(R.string.err_bot)
            Regex("live event will begin|premieres? (in|will)|not yet (started|aired)", RegexOption.IGNORE_CASE).containsMatchIn(m) -> s(R.string.err_live)
            Regex("Sign in to confirm|login required|Private video|log in|logged[- ]in|--cookies|This video is private|requires authentication",
                RegexOption.IGNORE_CASE).containsMatchIn(m) -> s(R.string.err_login)
            Regex("Unable to resolve host|Failed to resolve|Network is unreachable|timed out", RegexOption.IGNORE_CASE).containsMatchIn(m) ->
                s(R.string.err_network)
            else -> s(R.string.err_generic) + "\n\n" + m.takeLast(800)
        }
    }

    /** 網址：影音網站先抓影片；其他網站先讀網頁文字，都不行就只把網址交給 AI */
    private fun workUrl(link: String, extra: String): Result {
        val host = runCatching { Uri.parse(link).host }.getOrNull().orEmpty()
        val video = TextTools.isVideoHost(host)
        d("網域：$host（${if (video) "影音網站" else "一般網站"}）")
        webFail = ""
        lanOk = Net.privateTarget(link)
        if (lanOk) d("網址在區域網路裡：轉址和圖片可以連區網位址")
        if (XPost.id(link) != null) xPost(link, extra)?.let { return it }
        // YouTube 貼文：yt-dlp 不支援，不用交給它試
        if (YtPost.id(link) != null) return ytPost(link, extra) ?: linkOnly(link, extra)
        // 頻道、播放清單：裡面有很多影片，交給 yt-dlp 會一部一部讀完（要好幾分鐘）；讀網頁的介紹就好
        if (TextTools.isYtList(link)) { d("YouTube 頻道或播放清單，讀網頁文字"); return webPage(link, extra) ?: linkOnly(link, extra) }
        if (video) {
            return try { workVideo(link, extra) } catch (e: Exception) {
                if (cancelled || e is UserMsg || !TextTools.isNoVideo(e.message ?: "")) throw e
                d("這個網址沒有影片，改讀網頁文字")
                webPage(link, extra) ?: linkOnly(link, extra)
            }
        }
        webPage(link, extra)?.let { return it }
        // 擋機器人、或轉址到區網被擋下：不要再交給 yt-dlp 試（它會自己跟著轉址連過去）
        if (webFail == s(R.string.why_bot) || webFail == s(R.string.why_private)) return linkOnly(link, extra)
        d("網頁沒有讀到文字，改試著當影片處理")
        return try { workVideo(link, extra) } catch (e: Exception) {
            if (!cancelled && e !is UserMsg && TextTools.isNoVideo(e.message ?: "")) linkOnly(link, extra) else throw e
        }
    }

    /** App 讀不到內容（擋機器人、要登入）：只把網址交給 AI，讓 AI 自己開 */
    private fun linkOnly(link: String, extra: String): Result {
        val host = Uri.parse(link).host.orEmpty().removePrefix("www.")
        val why = webFail.ifEmpty { s(R.string.why_no_text) }
        d("只交網址給 AI：$why")
        val full = buildString {
            append(s(R.string.lbl_url)).append(link).append('\n')
            if (extra.isNotEmpty()) append("\n").append(s(R.string.sec_extra)).append('\n').append(extra).append('\n')
            append("\n").append(s(R.string.link_only_ai, why))
        }
        val body = (if (extra.isNotEmpty()) extra + "\n\n" else "") + s(R.string.link_only_body, why)
        return Result("link", host, link, s(R.string.src_link_only), body, full)
    }

    // ───── 網頁／貼文文字 ─────

    private class Page(val code: Int, val url: String, val html: String, val type: String)

    /** 讀網頁。http:// 的網址先試 https://（比較不會被中途竄改），不行才用原本的 http:// */
    private fun fetch(link: String, maxBytes: Int = 3_000_000, ua: String = UA): Page {
        if (link.startsWith("http://", ignoreCase = true)) {
            val secure = "https://" + link.substring(7)
            val p = runCatching { fetchOnce(secure, maxBytes, 6_000, ua) }.getOrNull()
            if (p != null && p.code in 200..299) { d("改用 https 讀取"); return p }
        }
        return fetchOnce(link, maxBytes, 15_000, ua)
    }

    /** 像一般手機瀏覽器一樣送出請求（少了這些標頭，FB 之類的網站會直接回 400） */
    private fun fetchOnce(link: String, maxBytes: Int, connectMs: Int, ua: String): Page {
        var u = link
        var hops = 0
        // 有些網站第一次會先給 cookie 再轉回同一頁：不帶回去就會一直轉。只在這次讀取裡、同一個主機用
        val cookies = HashMap<String, LinkedHashMap<String, String>>()
        while (true) {
            // 只讀網頁：轉址到 file:、content: 之類的網址一律不跟
            val target = URL(u)
            if (target.protocol.lowercase() !in setOf("http", "https")) throw java.io.IOException("unsupported scheme")
            // 每一站都檢查（包括第一站：DNS 可能在檢查之後換成區網位址）
            if (!lanOk && Net.privateTarget(u)) { d("不跟到區網位址：${target.host}"); throw PrivateRedirect() }
            val c = target.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = connectMs; c.readTimeout = 20_000
                c.setRequestProperty("User-Agent", ua)
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                c.setRequestProperty("Accept-Language", Prompt.appLocale().toLanguageTag() + ",en;q=0.8")
                c.setRequestProperty("Sec-Fetch-Mode", "navigate"); c.setRequestProperty("Sec-Fetch-Site", "none")
                c.setRequestProperty("Sec-Fetch-Dest", "document"); c.setRequestProperty("Sec-Fetch-User", "?1")
                c.setRequestProperty("Upgrade-Insecure-Requests", "1")
                val jar = cookies.getOrPut(target.host.lowercase()) { LinkedHashMap() }
                if (jar.isNotEmpty()) c.setRequestProperty("Cookie", jar.entries.joinToString("; ") { "${it.key}=${it.value}" })
                val code = c.responseCode
                c.headerFields.filterKeys { it.equals("Set-Cookie", true) }.values.flatten().take(30).forEach { sc ->
                    val kv = sc.substringBefore(';'); val k = kv.substringBefore('=').trim()
                    if (k.isNotEmpty() && '=' in kv) jar[k] = kv.substringAfter('=').trim()
                }
                if (code in 300..399 && hops++ < 6) { u = URL(URL(u), c.getHeaderField("Location")).toString(); continue }
                val type = c.contentType.orEmpty()
                // 影片、音訊、圖片這種不是網頁的，不用讀內容（交給 yt-dlp）
                if (Regex("(?i)^(audio|video|image)/|octet-stream|mpegurl|dash\\+xml").containsMatchIn(type)) return Page(code, u, "", type)
                val bytes = ByteArrayOutputStream().also { o ->
                    ((if (code in 200..299) c.inputStream else c.errorStream) ?: return Page(code, u, "", type)).use { i ->
                        val buf = ByteArray(1 shl 14); var total = 0
                        while (total < maxBytes) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); total += n }
                    }
                }.toByteArray()
                val cs = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(type)?.groupValues?.get(1)
                    ?: Regex("<meta[^>]+charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)
                    ?: "UTF-8"
                return Page(code, u, runCatching { String(bytes, charset(cs)) }.getOrElse { String(bytes, Charsets.UTF_8) }, type)
            } finally { c.disconnect() }
        }
    }

    /** 下載貼文圖片（最多 4 張），讓 AI 也看得到圖 */
    private fun downloadImages(urls: List<String>): List<String> {
        if (urls.isEmpty()) return emptyList()
        val dir = File(cacheDir, "shots").apply { mkdirs() }
        val stamp = System.currentTimeMillis()
        return urls.take(4).mapIndexedNotNull { n, iu ->
            runCatching {
                val c = openImage(iu) ?: return@runCatching null
                try {
                    if (c.responseCode !in 200..299 || c.contentType?.startsWith("image/") != true) return@runCatching null
                    // 標明太大的不用下載；沒標的邊下載邊算，超過上限就停下來刪掉
                    if (c.contentLengthLong > WEB_IMAGE_MAX) return@runCatching null
                    val f = File(dir, "web_${stamp}_${n + 1}.jpg")
                    SafeInput.copyLimited(c.inputStream, f, WEB_IMAGE_MAX)
                    // 太小的多半是圖示；解不開的不是圖片
                    if (f.length() < 2000 || SafeInput.imageExt(f) == null) { f.delete(); null } else f.absolutePath
                } finally { c.disconnect() }
            }.onFailure { d("貼文圖片 ${n + 1} 沒下載：${it.javaClass.simpleName} ${it.message.orEmpty().take(80)}") }.getOrNull()
        }.also { d("貼文圖片：${it.size}/${urls.size} 張"); if (it.isNotEmpty()) keepOnlyShots(it) }
    }

    /**
     * 連到網頁裡的圖片網址。網址是網頁自己寫的，所以自己跟著轉址、每一站都檢查：
     * 只接受 http/https，不連區網位址（使用者給的網址本身在區網時例外）。不能連的回傳 null。
     */
    private fun openImage(url0: String): HttpURLConnection? {
        var u = url0
        repeat(6) {
            val target = runCatching { URL(u) }.getOrNull() ?: return null
            if (target.protocol.lowercase() !in setOf("http", "https")) return null
            if (!lanOk && Net.privateTarget(u)) { d("圖片網址在區網裡，不下載：${target.host}"); return null }
            val c = target.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", UA)
            val code = try { c.responseCode } catch (e: Exception) { c.disconnect(); throw e }
            if (code !in 300..399) return c
            val loc = c.getHeaderField("Location")
            c.disconnect()
            u = runCatching { URL(target, loc ?: return null).toString() }.getOrNull() ?: return null
        }
        return null
    }

    /** 圖片資料夾只留這次的圖（失敗時不先清，免得把上一筆結果的圖刪掉） */
    private fun keepOnlyShots(keep: List<String>) {
        File(cacheDir, "shots").listFiles()?.forEach { if (it.absolutePath !in keep) it.delete() }
    }

    private fun webPage(link: String, extra: String): Result? {
        log(s(R.string.reading_page))
        val pg = try { fetch(link) } catch (e: Exception) {
            d("讀網頁失敗：${e.message}")
            webFail = s(if (e is PrivateRedirect) R.string.why_private else R.string.why_network)
            return null
        }
        if (cancelled) throw Cancelled()
        d("網頁回應：HTTP ${pg.code}，${pg.type}，${pg.html.length} 字，最後網址 ${pg.url.take(120)}")
        if (TextTools.isBotWall(pg.code, pg.html)) { d("被網站擋下（擋機器人或拒絕存取）"); webFail = s(R.string.why_bot); return null }
        if (pg.code !in 200..299) { webFail = "HTTP ${pg.code}"; return null }
        if (!pg.type.contains("html", true) && pg.type.isNotEmpty()) { webFail = pg.type; return null }
        val host = Uri.parse(pg.url).host.orEmpty().ifEmpty { Uri.parse(link).host.orEmpty() }
        if (TextTools.isFacebook(host)) fbPost(link, pg, extra)?.let { return it }
        val p = TextTools.parsePage(pg.html)
        d("網頁：標題 ${p.title.length} 字，摘要 ${p.desc.length} 字，內文 ${p.text.length} 字，圖片 ${p.images.size}")
        if (!p.useful) { webFail = s(R.string.why_login); return null }
        val site = p.site.ifEmpty { host.removePrefix("www.") }
        val body = p.text.ifEmpty { p.desc }
        // 摘要和內文開頭一樣就不重複顯示
        val desc = if (p.text.isNotEmpty() && p.desc.isNotEmpty() && !p.text.take(200).contains(p.desc.take(30))) p.desc else ""
        val title = p.title.ifEmpty { site }.let { if (it.length > 70) it.take(68) + "…" else it }
        // 社群貼文、或文字很短的頁面：圖片可能才是重點
        val imgs = if (TextTools.isSocialHost(host) || body.length < 600) downloadImages(p.images) else emptyList()
        val full = buildString {
            append(s(R.string.lbl_title)).append(title).append('\n')
            append(s(R.string.lbl_site)).append(site).append('\n')
            // 舊聞常被當成新消息轉傳：網頁有寫發布日期就告訴 AI
            if (p.date.isNotEmpty()) append(s(R.string.lbl_date)).append(p.date).append('\n')
            append(s(R.string.lbl_url)).append(link).append('\n')
            append(s(R.string.lbl_source)).append(s(R.string.web_note)).append('\n')
            if (imgs.isNotEmpty()) append(s(R.string.web_images_note, imgs.size)).append('\n')
            if (extra.isNotEmpty()) append("\n").append(s(R.string.sec_extra)).append('\n').append(extra).append('\n')
            if (desc.isNotEmpty()) append("\n").append(s(R.string.sec_summary)).append('\n').append(desc).append('\n')
            append("\n").append(s(R.string.sec_body)).append('\n').append(body)
        }
        return Result("web", title, listOf(site, p.date).filter { it.isNotEmpty() }.joinToString(sep), s(R.string.src_web), body, full, desc, imgs)
    }

    /** FB 貼文：用 FB 官方的「嵌入貼文」頁讀全文和圖片（公開貼文不用登入） */
    private fun fbPost(link: String, pg: Page, extra: String): Result? {
        val canon = TextTools.meta(pg.html, "og:url").ifEmpty { pg.url }
        val og = TextTools.parsePage(pg.html)
        val post = runCatching {
            val e = fetch(TextTools.fbEmbedUrl(canon))
            d("FB 嵌入頁：HTTP ${e.code}，${e.html.length} 字")
            if (e.code in 200..299) TextTools.parseFbEmbed(e.html) else null
        }.getOrNull()
        val text = post?.text?.ifEmpty { null } ?: og.desc
        d("FB 貼文：嵌入頁${if (post == null) "讀不到" else "內文 ${post.text.length} 字、圖片 ${post.images.size} 張"}，og 摘要 ${og.desc.length} 字")
        val imgs = downloadImages(post?.images?.ifEmpty { null } ?: og.images)
        if (text.isBlank() && imgs.isEmpty()) return null
        val author = post?.author?.ifEmpty { null } ?: og.title.substringBefore(" | ").take(40)
        val date = if ((post?.time ?: 0) > 0) DateFormat.getDateInstance(DateFormat.MEDIUM, Prompt.appLocale()).format(Date(post!!.time * 1000)) else ""
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        val title = (if (author.isNotEmpty()) author + colon() else "") + (if (first.length > 50) first.take(48) + "…" else first)
        val full = buildString {
            append(s(R.string.lbl_site)).append("Facebook\n")
            if (author.isNotEmpty()) append(s(R.string.lbl_author)).append(author).append('\n')
            if (date.isNotEmpty()) append(s(R.string.lbl_date)).append(date).append('\n')
            append(s(R.string.lbl_url)).append(link).append('\n')
            if (imgs.isNotEmpty()) append(s(R.string.web_images_note, imgs.size)).append('\n')
            if (extra.isNotEmpty()) append("\n").append(s(R.string.sec_extra)).append('\n').append(extra).append('\n')
            append("\n").append(s(R.string.sec_post)).append('\n').append(text.ifEmpty { s(R.string.post_no_text) })
        }
        return Result("web", title.ifEmpty { "Facebook" }, listOf("Facebook", date).filter { it.isNotEmpty() }.joinToString(sep),
            s(R.string.src_fb), text.ifEmpty { s(R.string.post_no_text) }, full, "", imgs)
    }

    /** 呼叫 JSON API（FxTwitter、oEmbed、事實查核）：回傳（HTTP 狀態, 內容） */
    private fun getText(u: String, timeout: Int = 15_000): Pair<Int, String> {
        val c = URL(u).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeout; c.readTimeout = timeout
            c.setRequestProperty("User-Agent", "AIFactCheck/${BuildConfig.VERSION_NAME} (Android)")
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            // 最多讀 2 MB（讀到上限就停，不會先整份讀進記憶體）
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.let { i ->
                String(Net.readUpTo(i, 2_000_000), Charsets.UTF_8)
            }.orEmpty()
            return code to body
        } finally { c.disconnect() }
    }

    /**
     * X 貼文：先用 FxTwitter（全文、圖片、社群筆記），不行再用 X 官方的 oEmbed（只有文字）。
     * 有影片的貼文回 null，交給 yt-dlp 聽寫影片；兩個都讀不到也回 null，最後才只給網址讓 AI 自己查。
     */
    private fun xPost(link: String, extra: String): Result? {
        val id = XPost.id(link) ?: return null
        log(s(R.string.reading_post))
        var post: XPost.Post? = null
        if (prefs.getBoolean("fx", true)) post = runCatching {
            val (code, body) = getText(XPost.fxUrl(id))
            d("FxTwitter：HTTP $code，${body.length} 字")
            if (code == 200) XPost.parseFx(body) else null
        }.onFailure { d("FxTwitter 失敗：${it.message}") }.getOrNull()
        if (cancelled) throw Cancelled()
        if (post == null) post = runCatching {
            val (code, body) = getText(XPost.oembedUrl(id))
            d("X oEmbed：HTTP $code，${body.length} 字")
            if (code == 200) XPost.parseOembed(body) else null
        }.onFailure { d("X oEmbed 失敗：${it.message}") }.getOrNull()
        if (cancelled) throw Cancelled()
        val p = post ?: run { d("X 貼文讀不到（可能是私人帳號、已刪除或需要登入）"); return null }
        d("X 貼文：${if (p.viaFx) "FxTwitter" else "oEmbed"}，內文 ${p.text.length} 字，圖片 ${p.photos.size}，影片 ${p.hasVideo}，引用 ${p.quote.isNotEmpty()}，社群筆記 ${p.note.isNotEmpty()}")
        // 有影片（或 oEmbed 看不出是圖還是影片）：先試著聽寫影片，影片裡的話才是重點
        if (p.hasVideo || (!p.viaFx && p.maybeMedia)) {
            try { return workVideo(link, extra).let { v -> withPost(v, p) } } catch (e: Exception) {
                if (cancelled || e is Cancelled || e is UserMsg && p.hasVideo) throw e
                d("X 影片讀不到，改用貼文文字：${e.message?.take(160)}")
            }
        }
        val imgs = downloadImages(p.photos + p.quotePhotos)
        val who = listOf(p.author, if (p.handle.isNotEmpty()) "@${p.handle}" else "").filter { it.isNotEmpty() }.joinToString(" ")
        val date = if (p.time > 0) DateFormat.getDateInstance(DateFormat.MEDIUM, Prompt.appLocale()).format(Date(p.time * 1000)) else p.date
        val first = p.text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        val title = (if (p.author.isNotEmpty()) p.author + colon() else "") + (if (first.length > 50) first.take(48) + "…" else first)
        val body = buildString {
            append(p.text.ifEmpty { s(R.string.post_no_text) })
            if (p.quote.isNotEmpty()) append("\n\n").append(s(R.string.sec_quote)).append(if (p.quoteAuthor.isNotEmpty()) " ${p.quoteAuthor}" else "").append('\n').append(p.quote)
        }
        val full = buildString {
            append(s(R.string.lbl_site)).append("X (Twitter)\n")
            if (who.isNotEmpty()) append(s(R.string.lbl_author)).append(who).append('\n')
            if (date.isNotEmpty()) append(s(R.string.lbl_date)).append(date).append('\n')
            append(s(R.string.lbl_url)).append(link).append('\n')
            if (imgs.isNotEmpty()) append(s(R.string.web_images_note, imgs.size)).append('\n')
            else if (p.maybeMedia) append(s(R.string.x_media_note)).append('\n')
            if (extra.isNotEmpty()) append("\n").append(s(R.string.sec_extra)).append('\n').append(extra).append('\n')
            append("\n").append(s(R.string.sec_post)).append('\n').append(body)
            if (p.note.isNotEmpty()) append("\n\n").append(s(R.string.sec_community_note)).append('\n').append(p.note)
        }
        return Result("web", title.ifEmpty { "X" }, listOf("X", date).filter { it.isNotEmpty() }.joinToString(sep),
            s(R.string.src_x), body, full, p.note, imgs)
    }

    /** X 的影片貼文：影片轉成文字之外，引用的貼文和社群筆記也要交給 AI（以前會漏掉） */
    private fun withPost(v: Result, p: XPost.Post): Result {
        val more = listOfNotNull(
            if (p.quote.isEmpty()) null else s(R.string.sec_quote) + (if (p.quoteAuthor.isNotEmpty()) " ${p.quoteAuthor}" else "") + "\n" + p.quote,
            if (p.note.isEmpty()) null else s(R.string.sec_community_note) + "\n" + p.note).joinToString("\n\n")
        return if (more.isEmpty()) v else v.copy(full = v.full + "\n\n" + more, desc = (v.desc + "\n\n" + more).trim())
    }

    /**
     * YouTube 社群貼文：讀貼文頁裡的資料（全文、圖片、附帶影片、投票選項）。
     * 附帶的影片只寫標題和網址（要聽寫影片內容，請直接分享那支影片）。讀不到回 null。
     */
    private fun ytPost(link: String, extra: String): Result? {
        val id = YtPost.id(link) ?: return null
        val url = YtPost.pageUrl(id)
        log(s(R.string.reading_post))
        val pg = try { fetch(url) } catch (e: Exception) {
            d("讀 YouTube 貼文失敗：${e.message}")
            webFail = s(if (e is PrivateRedirect) R.string.why_private else R.string.why_network)
            return null
        }
        if (cancelled) throw Cancelled()
        d("YouTube 貼文頁：HTTP ${pg.code}，${pg.html.length} 字，最後網址 ${pg.url.take(120)}")
        if (TextTools.isBotWall(pg.code, pg.html)) { webFail = s(R.string.why_bot); return null }
        if (pg.code !in 200..299) { webFail = "HTTP ${pg.code}"; return null }
        // 轉貼別人貼文的那種，手機版網頁是空的，電腦版才有內容
        val p = YtPost.parse(pg.html, id) ?: runCatching {
            d("手機版網頁沒有這則貼文，改讀電腦版")
            fetch(url, ua = UA_PC).takeIf { it.code in 200..299 }?.let { YtPost.parse(it.html, id) }
        }.getOrNull() ?: run { d("YouTube 貼文讀不到內容（可能已刪除、只限會員、需要登入，或頁面上的不是這一則）"); webFail = s(R.string.why_login); return null }
        val sh = p.shared
        d("YouTube 貼文：內文 ${p.text.length} 字，圖片 ${p.images.size}，影片 ${p.videoId.isNotEmpty()}，投票 ${p.poll.size}，轉貼 ${sh != null}")
        val imgs = downloadImages(p.images + sh?.images.orEmpty())
        val body = buildString {
            append(p.text.ifEmpty { if (sh == null) s(R.string.post_no_text) else "" })
            fun attach(q: YtPost.Post) {
                if (q.poll.isNotEmpty()) append("\n\n").append(s(R.string.sec_poll)).append('\n')
                    .append(q.poll.joinToString("\n") { "・$it" })
                if (q.videoId.isNotEmpty()) append("\n\n").append(s(R.string.lbl_yt_video))
                    .append(q.videoTitle.ifEmpty { "YouTube" }).append(" (https://www.youtube.com/watch?v=${q.videoId})")
            }
            attach(p)
            if (sh != null) {
                append("\n\n").append(s(R.string.sec_quote)).append(if (sh.author.isNotEmpty()) " ${sh.author}" else "").append('\n')
                    .append(sh.text.ifEmpty { s(R.string.post_no_text) })
                attach(sh)
            }
        }.trim()
        val first = p.text.ifEmpty { sh?.text.orEmpty() }.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        val title = (if (p.author.isNotEmpty()) p.author + colon() else "") + (if (first.length > 50) first.take(48) + "…" else first)
        val full = buildString {
            append(s(R.string.lbl_site)).append("YouTube\n")
            if (p.author.isNotEmpty()) append(s(R.string.lbl_author)).append(p.author).append('\n')
            if (p.date.isNotEmpty()) append(s(R.string.lbl_date)).append(p.date).append('\n')
            append(s(R.string.lbl_url)).append(url).append('\n')
            if (imgs.isNotEmpty()) append(s(R.string.web_images_note, imgs.size)).append('\n')
            else if (p.images.isNotEmpty() || sh?.images.orEmpty().isNotEmpty()) append(s(R.string.x_media_note)).append('\n')
            if (extra.isNotEmpty()) append("\n").append(s(R.string.sec_extra)).append('\n').append(extra).append('\n')
            append("\n").append(s(R.string.sec_post)).append('\n').append(body)
        }
        return Result("web", title.ifEmpty { "YouTube" }, listOf("YouTube", p.date).filter { it.isNotEmpty() }.joinToString(sep),
            s(R.string.src_yt_post), body, full, "", imgs)
    }

    // ───── 影片 ─────

    private fun ytdl(url: String, vararg opts: String): String {
        val r = YoutubeDLRequest(url)
        for (o in opts) r.addOption(o)
        d("yt-dlp " + opts.joinToString(" ") { if (it.startsWith("--output=")) "--output=…/" + it.substringAfterLast('/') else it })
        val resp = YoutubeDL.getInstance().execute(r, procId) { p, _, _ ->
            if (p > 0) say(s(R.string.downloading_pct, p.toInt()))
        }
        if (cancelled) throw Cancelled()
        d("yt-dlp 結束：exit=${resp.exitCode}，${resp.elapsedTime / 1000.0}s，輸出 ${resp.out.length} 字")
        if (resp.err.isNotBlank()) d("yt-dlp stderr：" + resp.err.trim().takeLast(600))
        return resp.out
    }

    /** 讀影片資訊。一則貼文有好幾支影片時只處理第一支；不加上限的話整個清單都會讀 */
    private fun videoInfo(u: String): JSONObject {
        val top = JSONObject(ytdl(u, "--dump-single-json", *ONE, "--no-warnings"))
        val list = top.optJSONArray("entries") ?: return top
        val first = list.optJSONObject(0) ?: throw Exception("No video found")
        d("這個網址有好幾支影片，只處理第一支")
        for (k in listOf("title", "description", "uploader", "channel", "upload_date", "webpage_url"))
            if (first.str(k).isEmpty() && top.str(k).isNotEmpty()) first.put(k, top.str(k))
        return first
    }

    private fun keysOf(o: JSONObject?) = o?.keys()?.asSequence()?.toList().orEmpty()

    /** 簡體轉繁體（第一次用到時才載入字典；日文、韓文不會動） */
    private val conv by lazy {
        ChineseConverter(assets.open("opencc/STPhrases.txt"), assets.open("opencc/STCharacters.txt"),
            assets.open("opencc/TWVariants.txt"))
    }
    /** 簡體轉繁體：只有 App 是繁體中文時才有（預設開） */
    private fun twOn() = Prompt.appLang() == "zh-TW" && prefs.getBoolean("tw", true)
    private fun toTw(t: String): String {
        if (!twOn() || t.isBlank()) return t
        val simp = conv.looksSimplified(t)
        d("簡體偵測：${if (simp) "是，轉成繁體" else "否"}")
        return if (simp) conv.toTraditional(t) else t
    }

    /** 聽寫結果：文字、來源說明；cues 是有時間的分段（挑影片畫面時對照旁白用） */
    private class Heard(val text: String, val src: String, val cues: List<FrameScore.Cue> = emptyList())

    private fun workVideo(u: String, extra: String): Result {
        val dir = File(cacheDir, "job").apply { deleteRecursively(); mkdirs() }
        try {
            log(s(R.string.reading_video))
            val info = videoInfo(u)
            // 直播中的影片沒有結尾，下載聲音會一直抓下去停不下來
            if (info.optBoolean("is_live") || info.str("live_status") in setOf("is_live", "is_upcoming")) throw UserMsg(s(R.string.err_live))
            val subs = info.optJSONObject("subtitles")
            val autos = info.optJSONObject("automatic_captions")
            val dur = info.optDouble("duration", 0.0)
            val orig = info.str("language").ifEmpty { null }
            d("影片：${info.str("extractor_key")}，${dur}s，語言 ${orig ?: "?"}，標題長 ${info.str("title").length}，說明長 ${info.str("description").length}")
            d("作者字幕：${keysOf(subs).ifEmpty { "無" }}；自動字幕 ${autos?.length() ?: 0} 種")

            val engine = Cfg.engine(prefs)
            val cloud = Cfg.asr(this)
            val local = LocalAsr.anyReady(this)
            val canAsr = when (engine) { "local" -> local; "cloud" -> cloud.ready; else -> cloud.ready || local }
            val manual = TextTools.pickLang(keysOf(subs), false, orig)
            val cues = ArrayList<FrameScore.Cue>()
            val (text, src, noSpeech) = if (manual != null && !(prefs.getBoolean("asr", false) && canAsr)) {
                log(s(R.string.found_subs))
                Triple(toTw(subText(u, dir, manual, false, cues)), s(R.string.src_subs, manual), false)
            } else if (canAsr) {
                val h = asr(u, dir, dur, engine, cloud, local, TextTools.whisperLang(orig))
                cues.addAll(h.cues)
                if (h.text.isBlank()) Triple(s(R.string.no_speech_text), s(R.string.src_no_speech), true) else Triple(h.text, h.src, false)
            } else {
                val a = TextTools.pickLang(keysOf(autos), true, orig) ?: throw UserMsg(
                    if (engine == "local") s(R.string.err_no_subs_local) else s(R.string.err_no_subs))
                log(s(R.string.using_auto_subs))
                Triple(toTw(subText(u, dir, a, true, cues)), s(R.string.src_auto_subs, a), false)
            }
            val r = build(info, u, text, src, extra, noSpeech)
            saveCues(u, dur, cues)
            val frames = if (framesOn()) grabFrames(u, dir, dur, cues) else emptyList()
            return if (frames.isEmpty()) r else r.copy(images = frames.map { it.path }, frames = frames)
        } finally { dir.deleteRecursively() }
    }

    /** 目前這筆可以補抓影片畫面：影片、還沒有畫面、沒在處理別的事 */
    private fun canAddFrames(): Boolean {
        val r = result ?: return false
        return !busy && r.kind == "video" && r.frames.isEmpty() && doneInput?.let { linkIn(it) } != null
    }

    /** 轉好文字之後才打開「也查影片畫面」：這一筆現在補抓畫面，文字不重跑（旁白時間用轉文字時存下來的） */
    private fun framesNow() {
        val r = result ?: return
        val link = doneInput?.let { linkIn(it) } ?: return
        if (!canAddFrames()) return
        cancelled = false
        dbgReset(link)
        d("—— 補抓影片畫面 ——")
        status.text = s(R.string.frames_downloading)
        setBusy(true)
        Thread {
            var fr = emptyList<FrameGrab.Frame>()
            try {
                waitCore()
                val saved = loadCues(link)
                if (saved == null) d("沒有這支影片的逐字稿時間（舊版轉的），畫面不會附上當時的旁白")
                val dir = File(cacheDir, "job").apply { deleteRecursively(); mkdirs() }
                try {
                    val dur = saved?.first ?: runCatching {
                        videoInfo(link).optDouble("duration", 0.0)
                    }.getOrDefault(0.0)
                    fr = grabFrames(link, dir, dur, saved?.second.orEmpty(), keep = r.images)
                } finally { dir.deleteRecursively() }
            } catch (e: Exception) {
                if (!cancelled && e !is Cancelled) d("補抓畫面失敗：${e.javaClass.simpleName} ${e.message?.take(200)}")
            }
            dbgSave()
            ui {
                setBusy(false)
                if (cancelled) { say(s(R.string.cancelled)); return@ui }
                if (result !== r) return@ui   // 這段時間換了別筆
                if (fr.isEmpty()) { say(s(R.string.frames_none)); return@ui }
                val nr = r.copy(images = fr.map { it.path } + r.images, frames = fr)
                saveLast(nr, doneInput.orEmpty(), keepAns = true)
                showResult(nr)
                say(s(R.string.done_frames, fr.size, askLabel()))
                notifyDone(s(R.string.notif_done), "")
                scrollTo(resultCard)
            }
        }.start()
    }

    /** 轉文字時記下每段逐字稿的時間（只留最近一支影片），之後才打開「也查影片畫面」時用 */
    private fun saveCues(u: String, dur: Double, cues: List<FrameScore.Cue>) = runCatching {
        val a = JSONArray(); cues.forEach { a.put(JSONArray().put(it.t).put(it.text)) }
        File(filesDir, "cues.json").writeText(JSONObject().put("u", u).put("dur", dur).put("c", a).toString())
    }.onFailure { d("存逐字稿時間失敗：$it") }

    private fun loadCues(u: String): Pair<Double, List<FrameScore.Cue>>? = runCatching {
        val o = JSONObject(File(filesDir, "cues.json").readText())
        if (o.getString("u") != u) return null
        val a = o.getJSONArray("c")
        o.getDouble("dur") to (0 until a.length()).map { a.getJSONArray(it).let { c -> FrameScore.Cue(c.getDouble(0), c.getString(1)) } }
    }.getOrNull()

    /**
     * 也查影片畫面：另外下載一份沒有聲音的影片（長片畫質低一點，省流量），
     * 在手機上挑出可能有圖表、數據、字卡的畫面。失敗不影響文字結果。
     */
    private fun grabFrames(u: String, dir: File, dur: Double, cues: List<FrameScore.Cue>, keep: List<String> = emptyList()): List<FrameGrab.Frame> {
        if (dur > 3 * 3600) { d("影片超過 3 小時，不抓畫面"); return emptyList() }
        val h = when { dur <= 20 * 60 -> 720; dur <= 60 * 60 -> 480; else -> 360 }
        // 用行動網路時在狀態列提醒一下（影片比聲音大很多）
        val metered = runCatching {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
        }.getOrDefault(false)
        log(s(if (metered) R.string.frames_downloading_mobile else R.string.frames_downloading))
        try {
            // 優先 H.264（每支手機都能解）；不要 AV1（舊手機解不開）；只要畫面、不要聲音
            ytdl(u, "--format=bv[height<=$h][vcodec^=avc1]/bv[height<=$h][vcodec!^=av01]/bv[height<=$h]/b[height<=$h]/wv/w",
                *ONE, "--max-filesize=300M", "--output=" + File(dir, "video.%(ext)s").absolutePath)
            val f = dir.listFiles()?.firstOrNull { it.name.startsWith("video.") && !it.name.endsWith(".part") }
            if (f == null) { d("影片畫面：沒有下載到影片檔（可能超過 300MB）"); return emptyList() }
            d("影片檔：${f.name}，${f.length() / 1024 / 1024} MB，最高 ${h}p")
            val out = File(cacheDir, "shots").apply { mkdirs() }
            val max = prefs.getString("framesMax", "4")?.toIntOrNull()?.coerceIn(1, 8) ?: 4
            log(s(R.string.frames_scanning, 0))
            // 畫面文字辨識（內建的 ML Kit）：讀出畫面上的字再挑；載入失敗就用一般挑法
            val rec = runCatching { Ocr.client() }.onFailure { d("畫面文字辨識載入失敗：$it") }.getOrNull()
            val fr = try {
                FrameGrab.run(f, out, dur, cues, max, { say(s(R.string.frames_scanning, it)) }, { cancelled }, { d(it) },
                    ocr = rec?.let { r -> { b -> Ocr.read(r, b) } },
                    reading = { k, n -> say(s(R.string.frames_reading, k, n)) })
            } finally { f.delete(); rec?.close() }
            if (fr.isEmpty()) return emptyList()
            keepOnlyShots(fr.map { it.path } + keep)
            // 旁白可能是簡體字幕、畫面可能是簡體字：跟文字結果一樣轉成繁體
            fun tw(t: String) = if (twOn()) conv.toTraditionalIfNeeded(t) else t
            return fr.map { it.copy(said = tw(it.said), text = tw(it.text)) }
        } catch (e: Exception) {
            if (cancelled || e is Cancelled || e is InterruptedException) throw Cancelled()
            d("影片畫面失敗（不影響文字）：${e.javaClass.simpleName} ${e.message?.take(300)}")
            return emptyList()
        }
    }

    /** 依設定選聽寫方式：雲端或手機本地；自動模式下雲端失敗、或本地聽不懂這個語言時互相備援 */
    private fun asr(u: String, dir: File, dur: Double, engine: String, cloud: AsrCfg, local: Boolean, hint: String?): Heard {
        if (hint != null) d("影片標示的語言：$hint（告訴聽寫模型，避免判斷錯語言）")
        fun viaCloud(note: String = ""): Heard {
            val cues = ArrayList<FrameScore.Cue>()
            val (t, lang) = transcribe(u, dir, cloud, dur, hint, cues)
            return Heard(quality(toTw(t)), s(R.string.src_cloud, cloud.p.label, lang.ifEmpty { "?" }) + note, cues)
        }
        fun viaLocal(note: String = ""): Heard {
            val r = localTranscribe(u, dir, hint)
            if (r.weak) {
                // 本地模型聽不懂這個語言
                if (engine == "auto" && cloud.ready && note.isEmpty()) {
                    log(s(R.string.local_weak_try_cloud)); return viaCloud(s(R.string.src_note_local_weak))
                }
                throw UserMsg(s(R.string.err_local_lang))
            }
            val name = s(if (r.engine == LocalModel.OMNI) R.string.model_omni_short else R.string.model_sv_short)
            return Heard(quality(toTw(r.text)), s(R.string.src_local, name) + note, r.segs)
        }
        return when {
            engine == "local" -> viaLocal()
            engine == "cloud" || !local -> viaCloud()
            !cloud.ready -> viaLocal()
            else -> try { viaCloud() } catch (e: Exception) {
                if (cancelled) throw e
                d("雲端聽寫失敗：${e.message?.take(160)}；改用本地辨識")
                log(s(R.string.cloud_failed_local))
                viaLocal(s(R.string.src_note_cloud_failed))
            }
        }
    }

    /** 聽寫結果裡一直重複的字縮短；重複太多就加註可能聽錯 */
    private fun quality(t: String): String {
        val (out0, ratio) = TextTools.collapseRepeats(t)
        val out = out0.replace(Regex("([。！？，、])\\1+"), "$1")   // SenseVoice 偶爾會出「。。」
        if (ratio > 0) d("重複字縮短：${"%.0f".format(ratio * 100)}%")
        return if (ratio > 0.15) s(R.string.garbled_note) + "\n" + out else out
    }

    private fun subText(u: String, dir: File, lang: String, auto: Boolean, cues: MutableList<FrameScore.Cue>? = null): String {
        ytdl(u, "--skip-download", if (auto) "--write-auto-subs" else "--write-subs",
            "--sub-langs=$lang", "--sub-format=json3/vtt/best", *ONE,
            "--output=" + File(dir, "sub.%(ext)s").absolutePath)
        val f = dir.listFiles()?.firstOrNull { it.name.startsWith("sub") } ?: throw Exception("subtitle download failed")
        val raw = f.readText()
        f.delete()
        return TextTools.parseSubs(f.name, raw, cues)
    }

    /** 手機本地辨識：下載成 16kHz 單聲道 WAV，再交給本地模型 */
    private fun localTranscribe(u: String, dir: File, hint: String?): LocalAsr.Result {
        log(s(R.string.downloading_audio))
        ytdl(u, "--format=bestaudio[abr<=96]/worstaudio/bestaudio/worst", *ONE, "--extract-audio",
            "--audio-format=wav", "--postprocessor-args=ExtractAudio:-ac 1 -ar 16000",
            "--output=" + File(dir, "pcm.%(ext)s").absolutePath)
        val f = File(dir, "pcm.wav").takeIf { it.exists() } ?: throw Exception("audio conversion failed")
        d("音訊檔：${f.name}，${f.length() / 1024} KB")
        log(s(R.string.local_asr_loading))
        try {
            return LocalAsr.transcribe(this, f, hint, { say(s(R.string.local_asr_pct, it)) }, { cancelled }, { d(it) })
        } catch (e: InterruptedException) {
            throw Cancelled()
        } catch (e: OutOfMemoryError) {
            throw UserMsg(s(R.string.err_oom))
        } catch (e: LocalAsr.BadModel) {
            throw UserMsg(s(R.string.local_model_bad))
        } finally { f.delete() }
    }

    /**
     * 雲端聽寫（Groq、OpenAI 或其他 OpenAI 相容服務）。回傳（文字, 偵測到的語言）。
     * 上傳前先把音訊壓成 16kHz 單聲道 Opus（8～24kbps，十分鐘約 1.7MB），省流量也比較快。
     * hint：影片自己標示的語言；有的話告訴模型，避免像德文被判斷成英文、結果整段被翻成英文。
     */
    private fun transcribe(u: String, dir: File, cfg: AsrCfg, dur: Double, hint: String?,
                           cues: MutableList<FrameScore.Cue>): Pair<String, String> {
        // 單檔上限 25MB：依影片長度自動調整音質，最長約 4 小時
        val br = if (dur > 0) (25.0 * 8 * 1024 * 0.9 / dur).toInt().coerceIn(8, 24) else 24
        log(s(R.string.downloading_audio))
        ytdl(u, "--format=bestaudio[abr<=80]/worstaudio/bestaudio/worst", *ONE, "--extract-audio",
            "--audio-format=opus",
            "--postprocessor-args=ExtractAudio:-ac 1 -ar 16000 -b:a ${br}k",
            "--output=" + File(dir, "audio.%(ext)s").absolutePath)
        val f = dir.listFiles()?.firstOrNull { it.name.startsWith("audio") && it.name.endsWith(".opus") }
            ?: dir.listFiles()?.firstOrNull { it.name.startsWith("audio") }
            ?: throw Exception("audio download failed")
        d("音訊檔：${f.name}，${f.length() / 1024} KB，${br}kbps（上傳前已壓縮）")
        if (f.length() > 25 * 1024 * 1024) throw UserMsg(s(R.string.err_too_long))
        log(s(R.string.cloud_asr_working, cfg.p.label))
        tickOn(s(R.string.cloud_asr_working, cfg.p.label))
        try {
            var (code, body) = upload(cfg, f, hint)
            if (code == 400 && hint != null && body.contains("language", true)) {
                d("服務不接受語言代號 $hint，改成不指定語言再試一次")
                val r = upload(cfg, f, null); code = r.first; body = r.second
            }
            return when (code) {
                200 -> TextTools.cleanWhisper(body, ZH_PROMPT, cues) { d(it) } to TextTools.heardLang(body).ifEmpty { hint.orEmpty() }
                401, 403 -> throw UserMsg(s(R.string.err_asr_key, cfg.p.label))
                429 -> throw UserMsg(s(R.string.err_asr_quota, cfg.p.label))
                404 -> throw UserMsg(s(R.string.err_asr_model, cfg.model) + "\n\n" + AiClient.errorText(body))
                else -> throw Exception("${cfg.p.label} error $code: ${AiClient.errorText(body)}")
            }
        } finally { tickOff(); f.delete() }
    }

    private fun upload(cfg: AsrCfg, f: File, lang: String?): Pair<Int, String> {
        val boundary = "----v2t" + System.currentTimeMillis()
        // 聲音和 Key 只送到 https://（或使用者允許的區網 http://）
        if (!Net.keyedUrlOk(cfg.base, cfg.lanHttp)) throw UserMsg(s(R.string.insecure_url))
        val c = URL("${cfg.base}/audio/transcriptions").openConnection() as HttpURLConnection
        asrConn = c
        try {
            if (cancelled) throw Cancelled()
            c.instanceFollowRedirects = false
            c.requestMethod = "POST"; c.doOutput = true
            c.connectTimeout = 30000; c.readTimeout = 600000
            if (cfg.key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer ${cfg.key}")
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            // gpt- 開頭的聽寫模型（gpt-transcribe 等）不支援 verbose_json，只回全文、沒有分段時間
            val gpt = cfg.model.startsWith("gpt-")
            val fmt = if (gpt) "json" else "verbose_json"
            DataOutputStream(c.outputStream).use { o ->
                fun field(n: String, v: String) {
                    o.write("--$boundary\r\nContent-Disposition: form-data; name=\"$n\"\r\n\r\n$v\r\n".toByteArray())
                }
                field("model", cfg.model); field("response_format", fmt)
                // gpt-transcribe 用 languages（陣列）取代 language，兩個不能一起送；不接受時會回 400，上面改成不指定語言重試
                if (lang != null) field(if (cfg.model.startsWith("gpt-transcribe")) "languages[]" else "language", lang)
                // 不給 prompt：Whisper 會把指令式提示句當成答案吐回來，繁體改由 App 自己轉
                o.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.ogg\"\r\nContent-Type: audio/ogg\r\n\r\n".toByteArray())
                f.inputStream().use { it.copyTo(o) }
                o.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = c.responseCode
            val body = try {
                (if (code in 200..299) c.inputStream else c.errorStream)?.let { Net.readTextLimited(it, Net.MAX_API_RESPONSE) } ?: ""
            } catch (_: TooLarge) { throw UserMsg(s(R.string.response_too_large)) }
            d("${cfg.p.label} 回應：HTTP $code，${body.length} 字" + if (lang != null) "（指定語言 $lang）" else "")
            if (code != 200) d("內容：" + body.take(500))
            return code to body
        } finally { asrConn = null; c.disconnect() }
    }

    private fun build(info: JSONObject, u: String, text: String, src: String, extra: String, noSpeech: Boolean): Result {
        var dt = info.str("upload_date")
        if (dt.length == 8) dt = "${dt.substring(0, 4)}-${dt.substring(4, 6)}-${dt.substring(6)}"
        val dur = info.optDouble("duration", 0.0).toInt()
        val who = info.str("uploader").ifEmpty { info.str("channel") }
        val descRaw = info.str("description").trim()
        val desc = if (descRaw.length > 2000) descRaw.take(2000) + " …" else descRaw
        val title = TextTools.cleanTitle(info.str("title"), who, descRaw).let { if (it == "（無標題）") s(R.string.no_title) else it }
        val durStr = if (dur > 0) s(R.string.dur_fmt, dur / 60, dur % 60) else ""
        val meta = listOf(who, dt, durStr).filter { it.isNotEmpty() }.joinToString(sep)
        val link = info.str("webpage_url").ifEmpty { u }
        val full = buildString {
            append(s(R.string.lbl_title)).append(title).append('\n')
            if (who.isNotEmpty()) append(s(R.string.lbl_channel)).append(who).append('\n')
            if (dt.isNotEmpty()) append(s(R.string.lbl_upload)).append(dt).append('\n')
            if (durStr.isNotEmpty()) append(s(R.string.lbl_length)).append(durStr).append('\n')
            append(s(R.string.lbl_url)).append(link).append('\n')
            append(s(R.string.lbl_source)).append(src.substringAfter(' ')).append('\n')
            if (extra.isNotEmpty()) append("\n").append(s(R.string.sec_extra)).append('\n').append(extra).append('\n')
            if (desc.isNotEmpty()) append("\n").append(s(R.string.sec_desc)).append('\n').append(desc).append('\n')
            append("\n").append(s(R.string.sec_video)).append('\n').append(text.trim())
        }
        return Result("video", title, meta, src, text.trim(), full, desc, noSpeech = noSpeech)
    }
}
