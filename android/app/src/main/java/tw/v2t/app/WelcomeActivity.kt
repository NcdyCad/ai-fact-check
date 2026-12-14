package tw.v2t.app

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * 第一次開 App（新安裝）時的介紹，四頁：選語言 → 這個 App 做什麼 → 怎麼用 → 選 AI App、要不要下載聽寫模型。
 * 隨時可以略過；設定首頁可以再看一次（那時不問語言：設定裡本來就能換）。
 * 第一次離開介紹前，一定要在對話框按「我知道了」確認 AI 可能會出錯（偏好 aiWarned）。
 * 換語言時畫面不重建（manifest 的 configChanges），在 onConfigurationChanged 重新填字，才不會閃一下。
 */
class WelcomeActivity : AppCompatActivity() {
    companion object {
        /** 從設定再看一次：少了選語言那頁 */
        const val REPLAY = "replay"

        /** 新安裝、還沒看過介紹（從舊版更新上來的人已經會用了，不用看） */
        fun needed(c: Context): Boolean {
            val sp = Core.prefs(c)
            if (!sp.contains("welcomed")) {
                val fresh = runCatching {
                    c.packageManager.getPackageInfo(c.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime }
                }.getOrDefault(true)
                sp.edit().putBoolean("welcomed", !fresh).apply()
            }
            return !sp.getBoolean("welcomed", false)
        }
    }

    private val sp by lazy { Core.prefs(this) }
    private val pages: List<() -> Unit> by lazy {
        if (intent.getBooleanExtra(REPLAY, false)) listOf(::whatPage, ::howPage, ::setupPage)
        else listOf(::langPage, ::whatPage, ::howPage, ::setupPage)
    }
    private val last get() = pages.size - 1
    private var page = 0
    /** 最後一頁選的 AI App（Ai 的名字） */
    private var aiPick: String? = null
    /** 最後一頁勾了要下載的模型 */
    private val models = LinkedHashSet<LocalModel>()

    private lateinit var title: TextView
    private lateinit var sub: TextView
    private lateinit var box: LinearLayout
    private lateinit var back: MaterialButton
    private lateinit var next: MaterialButton
    private lateinit var skip: MaterialButton

    private fun s(id: Int, vararg a: Any): String = if (a.isEmpty()) getString(id) else getString(id, *a)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        savedInstanceState?.let { b ->
            page = b.getInt("page")
            aiPick = b.getString("ai")
            b.getStringArrayList("models")?.forEach { n -> LocalModel.entries.firstOrNull { it.name == n }?.let(models::add) }
        }
        onBackPressedDispatcher.addCallback(this) { if (page > 0) go(page - 1) else done(apply = false) }
        build()
    }

    /** 換了語言：畫面不重建，重新放一次版面，字就是新的語言 */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        build()
    }

    /** 放版面、接按鈕，畫出目前這一頁 */
    private fun build() {
        setContentView(R.layout.activity_welcome)
        title = findViewById(R.id.wTitle)
        sub = findViewById(R.id.wSub)
        box = findViewById(R.id.wPage)
        back = findViewById(R.id.wBack)
        next = findViewById(R.id.wNext)
        skip = findViewById(R.id.wSkip)

        // 避開狀態列和導覽列
        val header = findViewById<View>(R.id.wheader)
        val bar = findViewById<View>(R.id.wBar)
        val headerTop = header.paddingTop
        val barBottom = bar.paddingBottom
        val root = findViewById<View>(R.id.wroot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            header.setPadding(header.paddingLeft, headerTop + b.top, header.paddingRight, header.paddingBottom)
            bar.setPadding(bar.paddingLeft, bar.paddingTop, bar.paddingRight, barBottom + b.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)

        skip.setOnClickListener { done(apply = false) }
        back.setOnClickListener { go(page - 1) }
        next.setOnClickListener { if (page == last) done(apply = true) else go(page + 1) }
        show()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("page", page)
        out.putString("ai", aiPick)
        out.putStringArrayList("models", ArrayList(models.map { it.name }))
    }

    private fun go(p: Int) {
        page = p.coerceIn(0, last)
        show()
    }

    /**
     * 結束介紹。apply：按了最後一頁的「開始使用」，存下選的 AI App、開始下載勾的模型。
     * 還沒確認過「AI 可能會出錯」的（第一次開 App），不管是看完、略過還是按返回，都要先按「我知道了」。
     */
    private fun done(apply: Boolean) {
        if (!sp.getBoolean("aiWarned", false)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("⚠️ " + s(R.string.welcome_warn_t))
                .setMessage(s(R.string.welcome_warn_b))
                .setCancelable(false)
                .setPositiveButton(R.string.welcome_warn_ok) { _, _ ->
                    sp.edit().putBoolean("aiWarned", true).apply()
                    done(apply)
                }.show()
            return
        }
        sp.edit().putBoolean("welcomed", true).apply()
        if (apply) {
            aiPick?.let { sp.edit().putString("ai", it).apply() }
            val dl = models.filter { !LocalAsr.isReady(this, it) }
            dl.forEach { LocalAsr.startDownload(this, it) }
            if (dl.isNotEmpty()) Toast.makeText(this, R.string.welcome_dl_started, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private fun show() {
        box.removeAllViews()
        page = page.coerceIn(0, last)
        pages[page]()
        back.visibility = if (page == 0) View.INVISIBLE else View.VISIBLE
        skip.visibility = if (page == last) View.INVISIBLE else View.VISIBLE
        next.text = s(if (page == last) R.string.welcome_start else R.string.welcome_next)
        dots()
        findViewById<NestedScrollView>(R.id.wScroll).scrollTo(0, 0)
    }

    private fun head(t: Int, st: Int) {
        title.text = s(t)
        sub.text = s(st)
    }

    /** 下面的小圓點：第幾頁 */
    private fun dots() {
        val d = findViewById<LinearLayout>(R.id.wDots)
        d.removeAllViews()
        for (i in pages.indices) {
            val on = i == page
            d.addView(View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(color(if (on) R.color.brand else R.color.outline))
                }
                layoutParams = LinearLayout.LayoutParams(dp(if (on) 18 else 8), dp(8)).apply { marginStart = dp(3); marginEnd = dp(3) }
            })
        }
    }

    // ───── 每一頁的內容 ─────

    private fun card(): LinearLayout {
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)) }
        box.addView(MaterialCardView(this).apply {
            radius = dp(20).toFloat(); cardElevation = 0f; strokeWidth = 0
            setCardBackgroundColor(color(R.color.card))
            addView(inner)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        })
        return inner
    }

    private fun text(parent: LinearLayout, t: CharSequence, size: Float, main: Boolean, bold: Boolean = false, top: Int = 0) =
        TextView(this).apply {
            text = t; textSize = size; setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(color(if (main) R.color.text_main else R.color.text_sub))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(top) }
            parent.addView(this)
        }

    /** 一張卡片：左邊一個圖示，右邊標題和說明 */
    private fun row(icon: String, t: Int, body: Int) {
        val c = card()
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        line.addView(TextView(this).apply {
            text = icon; textSize = 24f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(40), LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(12) }
        })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        text(col, s(t), 16f, main = true, bold = true)
        text(col, s(body), 14f, main = false, top = 3)
        line.addView(col)
        c.addView(line)
    }

    /** 卡片下面的小提醒 */
    private fun note(t: CharSequence) {
        TextView(this).apply {
            text = t; textSize = 13f; setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(color(R.color.text_sub))
            setPadding(dp(6), dp(4), dp(6), dp(4))
            box.addView(this)
        }
    }

    private fun langPage() {
        head(R.string.welcome_lang_title, R.string.welcome_lang_sub)
        val group = RadioGroup(this)
        val cur = Prompt.appLangTag()
        for (tag in Prompt.APP_LANG_TAGS) {
            group.addView(MaterialRadioButton(this).apply {
                id = View.generateViewId()
                text = Prompt.appLangName(this@WelcomeActivity, tag)
                textSize = 16f
                minHeight = dp(48)
                isChecked = tag == cur
                setOnClickListener { if (tag != Prompt.appLangTag()) Prompt.setAppLang(sp, tag) }   // 換了語言會呼叫 onConfigurationChanged，停在這一頁
            })
        }
        card().addView(group)
    }

    private fun whatPage() {
        head(R.string.welcome_what_title, R.string.welcome_what_sub)
        row("🎬", R.string.welcome_video_t, R.string.welcome_video_b)
        row("🖼️", R.string.welcome_img_t, R.string.welcome_img_b)
        row("🤖", R.string.welcome_ai_t, R.string.welcome_ai_b)
        warnCard()
    }

    /** 「AI 可能會出錯」：琥珀色框，比一般卡片顯眼 */
    private fun warnCard() {
        val inner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), dp(14), dp(16), dp(14)) }
        inner.addView(TextView(this).apply {
            text = "⚠️"; textSize = 24f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(40), LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(12) }
        })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        text(col, s(R.string.welcome_warn_t), 16f, main = true, bold = true).setTextColor(color(R.color.warn_text))
        text(col, s(R.string.welcome_warn_b), 14f, main = true, top = 3).setTextColor(color(R.color.warn_text))
        inner.addView(col)
        box.addView(MaterialCardView(this).apply {
            radius = dp(20).toFloat(); cardElevation = 0f
            strokeWidth = dp(2); strokeColor = color(R.color.warn_line)
            setCardBackgroundColor(color(R.color.warn_bg))
            addView(inner)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        })
    }

    private fun howPage() {
        head(R.string.welcome_how_title, R.string.welcome_how_sub)
        row("📤", R.string.welcome_share_t, R.string.welcome_share_b)
        row("📋", R.string.welcome_paste_t, R.string.welcome_paste_b)
        row("✍️", R.string.welcome_select_t, R.string.welcome_select_b)
        row("✅", R.string.welcome_ask_t, R.string.welcome_ask_b)
        note(s(R.string.welcome_bg))
    }

    private fun installed(pkg: String) = runCatching { packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    private fun setupPage() {
        head(R.string.welcome_setup_title, R.string.welcome_setup_sub)

        // 1. 按「問 AI」時開哪個 AI App（用 API 在 App 裡回答的人不用選）
        if (!Cfg.useApi(sp)) {
            val c = card()
            text(c, s(R.string.welcome_ai_q), 16f, main = true, bold = true)
            val apps = Ai.entries.filter { it.pkg != null && installed(it.pkg) }
            val saved = sp.getString("ai", null)?.let { Ai.of(it) }
            if (aiPick == null) aiPick = (saved?.takeIf { it.pkg == null || it in apps } ?: apps.firstOrNull() ?: Ai.CHOOSER).name
            val group = RadioGroup(this)
            for (a in apps + Ai.CHOOSER) {
                group.addView(MaterialRadioButton(this).apply {
                    id = View.generateViewId()
                    text = if (a.pkg == null) s(R.string.ai_chooser_long) else a.label
                    textSize = 15f; minHeight = dp(44)
                    isChecked = a.name == aiPick
                    setOnClickListener { aiPick = a.name }
                })
            }
            c.addView(group)
            text(c, s(if (apps.isEmpty()) R.string.welcome_ai_none else R.string.welcome_ai_api), 13f, main = false, top = 4)
        }

        // 2. 要不要先下載手機聽寫模型（沒有字幕的影片要用）
        val c = card()
        text(c, s(R.string.welcome_model_q), 16f, main = true, bold = true)
        text(c, s(R.string.welcome_model_b), 14f, main = false, top = 3)
        // 中英日韓的人推薦 SenseVoice，其他語言推薦多國語言模型
        val rec = if (Prompt.appLang().let { it.startsWith("zh") || it in setOf("en", "ja", "ko") }) LocalModel.SENSEVOICE else LocalModel.OMNI
        for (m in listOf(rec) + LocalModel.entries.filter { it != rec }) {
            val mb = (m.total / 1_000_000).toInt()
            val name = s(if (m == LocalModel.SENSEVOICE) R.string.welcome_model_sv else R.string.welcome_model_omni, mb) +
                if (m == rec) "  · " + s(R.string.welcome_recommended) else ""
            val ready = LocalAsr.isReady(this, m)
            c.addView(MaterialCheckBox(this).apply {
                text = if (ready) name + "  ✓" else name
                textSize = 15f; minHeight = dp(44)
                isChecked = ready || m in models
                isEnabled = !ready
                setOnCheckedChangeListener { b, on ->
                    if (!on) { models.remove(m); return@setOnCheckedChangeListener }
                    val free = filesDir.usableSpace
                    if (free < m.total + 100_000_000) {   // 空間不夠：說清楚，不要勾
                        b.isChecked = false
                        MaterialAlertDialogBuilder(this@WelcomeActivity).setTitle(R.string.local_dl_title)
                            .setMessage(s(R.string.local_no_space, ((m.total + 100_000_000) / 1_000_000).toInt(), (free / 1_000_000).toInt()))
                            .setPositiveButton(R.string.ok, null).show()
                    } else models.add(m)
                }
            })
        }
        val metered = runCatching {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
        }.getOrDefault(false)
        if (metered) text(c, s(R.string.welcome_metered), 13f, main = false, top = 4).setTextColor(ColorStateList.valueOf(0xFFD97706.toInt()))
    }
}
