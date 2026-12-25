package tw.v2t.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** 設定首頁只放常用的；少用的放「進階設定」，AI 服務、雲端聽寫、提示詞各有一個子頁面 */
class SettingsActivity : AppCompatActivity() {
    companion object { const val PAGE = "page" }

    private lateinit var bar: MaterialToolbar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_settings)
        bar = findViewById(R.id.toolbar)
        bar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        val container = findViewById<View>(R.id.container)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.sroot)) { _, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            bar.setPadding(0, b.top, 0, 0)
            container.setPadding(0, 0, 0, b.bottom)
            insets
        }
        supportFragmentManager.addOnBackStackChangedListener { updateTitle() }
        if (savedInstanceState == null) {
            val f = when (intent.getStringExtra(PAGE)) {
                "api" -> ApiFragment(); "asr" -> AsrFragment(); "adv" -> AdvancedFragment(); else -> SettingsFragment()
            }
            supportFragmentManager.beginTransaction().replace(R.id.container, f).commitNow()
        }
        updateTitle()
    }

    /**
     * 換了 App 語言：畫面不重建（重建會閃一下，manifest 的 configChanges），換一個新的設定頁，字就是新的語言。
     * 在子頁面時（只有從系統設定換語言才會這樣）沒辦法照原樣重排，整個重建。
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bar.post {
            val fm = supportFragmentManager
            val cur = fm.findFragmentById(R.id.container) as? PreferenceFragmentCompat
            if (cur == null || fm.backStackEntryCount > 0 || fm.isStateSaved) { recreate(); return@post }
            val scroll = cur.listView?.layoutManager?.onSaveInstanceState()
            val f = cur.javaClass.getDeclaredConstructor().newInstance()
            fm.beginTransaction().replace(R.id.container, f).commitNow()
            scroll?.let { f.listView?.layoutManager?.onRestoreInstanceState(it) }   // 停在原本捲到的地方
            bar.navigationContentDescription = getString(R.string.back)
            updateTitle()
        }
    }

    private fun updateTitle() {
        bar.title = when (supportFragmentManager.findFragmentById(R.id.container)) {
            is ApiFragment -> getString(R.string.api_title)
            is AsrFragment -> getString(R.string.asr_title)
            is AdvancedFragment -> getString(R.string.adv_title)
            is PromptsFragment -> getString(R.string.prompts_title)
            else -> getString(R.string.settings)
        }
    }

    fun open(f: PreferenceFragmentCompat) {
        supportFragmentManager.beginTransaction().replace(R.id.container, f).addToBackStack(null).commit()
    }
}

/** 設定頁共用的小工具 */
abstract class BasePrefs : PreferenceFragmentCompat() {
    protected val sp by lazy { Core.prefs(requireContext()) }
    // 沒有參數時不要經過 String.format：有些字串（提示詞）裡本來就有 %1$s，要原樣顯示
    protected fun s(id: Int, vararg a: Any): String = if (a.isEmpty()) getString(id) else getString(id, *a)
    protected val sep get() = s(R.string.sep)
    protected fun toast(t: String) = Toast.makeText(requireContext(), t, Toast.LENGTH_SHORT).show()

    protected fun pref(key: String, title: Int, click: (() -> Unit)? = null) = Preference(requireContext()).apply {
        this.key = key; setTitle(title); isIconSpaceReserved = false; isPersistent = false
        if (click != null) setOnPreferenceClickListener { click(); true }
    }

    protected fun category(title: Int) = PreferenceCategory(requireContext()).apply { setTitle(title); isIconSpaceReserved = false }

    /** 自訂服務的「允許區網 http://」開關（API 和聽寫共用同一個設定，預設關） */
    protected fun lanHttpPref(onChange: () -> Unit) = SwitchPreferenceCompat(requireContext()).apply {
        key = "lanHttp"; setTitle(R.string.pref_lan_http); setSummary(R.string.pref_lan_http_sum)
        setDefaultValue(false); isIconSpaceReserved = false
        widgetLayoutResource = R.layout.pref_switch
        isChecked = Cfg.lanHttp(sp)
        setOnPreferenceChangeListener { _, _ -> view?.post { onChange() }; true }
    }

    /** 存網址。不能用的網址（不是 https、也沒開區網 http）照存，網址欄說明會加一行警告 */
    protected fun saveUrl(pref: String, url: String) = sp.edit().putString(pref, url).apply()

    /** 網址欄的說明：目前不能用的網址加一行警告 */
    protected fun urlSummary(base: String, lanHttp: Boolean) =
        base.ifEmpty { s(R.string.key_unset) } + if (base.isNotEmpty() && !Net.keyedUrlOk(base, lanHttp)) "\n" + s(R.string.url_blocked) else ""

    protected fun openUrl(u: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: ActivityNotFoundException) { toast(s(R.string.no_browser)) }
    }

    /** 輸入一行文字的對話框（Key 會遮起來） */
    protected fun input(title: String, msg: String?, cur: String, hint: String, secret: Boolean,
                        neutral: Pair<String, (EditText) -> Unit>? = null, neutralCloses: Boolean = false, save: (String) -> Unit) {
        val c = requireContext()
        val et = EditText(c).apply {
            setText(cur); setHint(hint); setSingleLine(true)
            inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            // 網址、Key、模型名稱都是英數：請注音／倉頡等輸入法改用英文鍵盤
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_FORCE_ASCII
            imeHintLocales = android.os.LocaleList(java.util.Locale.US)
            setSelection(text.length)
        }
        val pad = (resources.displayMetrics.density * 22).toInt()
        val box = FrameLayout(c).apply { setPadding(pad, pad / 3, pad, 0); addView(et) }
        val b = MaterialAlertDialogBuilder(c).setTitle(title).setView(box)
            .setPositiveButton(R.string.save) { _, _ -> save(et.text.toString().trim()) }
            .setNegativeButton(R.string.cancel, null)
        if (msg != null) b.setMessage(msg)
        if (neutral != null) b.setNeutralButton(neutral.first, if (neutralCloses) { _, _ -> neutral.second(et) } else null)
        val d = b.show()
        if (neutral != null && !neutralCloses) d.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { neutral.second(et) }
    }

    /**
     * 多行文字的編輯框（提示詞用）：儲存、取消，和第三個按鈕（還原預設或刪除）。
     * name：有的話上面多一格名稱（自己存的提問方式用）。
     */
    protected fun inputLong(title: String, msg: String?, cur: String, reset: () -> Unit, name: String? = null,
                            third: Int? = R.string.reset_default, save: (String, String) -> Unit) {
        val c = requireContext()
        val nameEt = name?.let { n -> EditText(c).apply { setText(n); setHint(R.string.name_hint); setSingleLine(true) } }
        val et = EditText(c).apply {
            setText(cur)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 6; maxLines = 14; isVerticalScrollBarEnabled = true
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            textSize = 14f
        }
        val pad = (resources.displayMetrics.density * 22).toInt()
        val box = android.widget.LinearLayout(c).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(pad, pad / 3, pad, 0)
            nameEt?.let { addView(it) }; addView(et)
        }
        val b = MaterialAlertDialogBuilder(c).setTitle(title).setView(box)
            .setPositiveButton(R.string.save) { _, _ -> save(et.text.toString().trim(), nameEt?.text?.toString()?.trim().orEmpty()) }
            .setNegativeButton(R.string.cancel, null)
        if (third != null) b.setNeutralButton(third) { _, _ -> reset() }
        if (msg != null) b.setMessage(msg)
        b.show()
    }

    /**
     * 一步一步的申請教學。「開啟申請頁」按了不會關掉對話框：從瀏覽器回來還看得到下一步。
     */
    protected fun showGuide(name: String, url: String, text: String) {
        val d = MaterialAlertDialogBuilder(requireContext()).setTitle(s(R.string.guide_title, name)).setMessage(text)
            .setPositiveButton(R.string.open_page, null)
            .setNegativeButton(R.string.close, null).show()
        d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener { openUrl(url) }
    }

    /** 各家 AI 服務的申請教學：Groq、Gemini 有免費額度寫得最詳細，其他用通用步驟 */
    protected fun llmGuide(l: Llm) = when (l) {
        Llm.GROQ -> s(R.string.guide_groq)
        Llm.GEMINI -> s(R.string.guide_gemini)
        else -> s(R.string.guide_generic, l.label)
    }

    protected fun bg(work: () -> String, done: (String) -> Unit) {
        Thread { val r = runCatching(work).getOrElse { "✗ " + (it.message ?: it.javaClass.simpleName) }; activity?.runOnUiThread { done(r) } }.start()
    }
}

class SettingsFragment : BasePrefs() {

    private fun installed(pkg: String) =
        runCatching { requireContext().packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.sharedPreferencesName = "cfg"
        setPreferencesFromResource(R.xml.settings, rootKey)
        val c = requireContext()

        findPreference<ListPreference>("answer")!!.apply {
            entries = arrayOf(s(R.string.answer_app), s(R.string.answer_api))
            entryValues = arrayOf("app", "api")
            summaryProvider = Preference.SummaryProvider<ListPreference> { p ->
                s(if (p.value == "api") R.string.answer_api_short else R.string.answer_app_short)
            }
            setOnPreferenceChangeListener { _, v -> refresh(v.toString()); true }
        }
        findPreference<ListPreference>("ai")!!.apply {
            entries = Ai.entries.map { a ->
                if (a.pkg == null) s(R.string.ai_chooser_long) else if (installed(a.pkg)) a.label else s(R.string.ai_not_installed, a.label)
            }.toTypedArray()
            entryValues = Ai.entries.map { it.name }.toTypedArray()
            summaryProvider = Preference.SummaryProvider<ListPreference> { p -> Ai.of(p.value).name(c) }
        }
        findPreference<Preference>("api")!!.setOnPreferenceClickListener { (activity as SettingsActivity).open(ApiFragment()); true }
        findPreference<Preference>("local_sv")!!.setOnPreferenceClickListener { localClicked(LocalModel.SENSEVOICE); true }
        findPreference<Preference>("local_omni")!!.setOnPreferenceClickListener { localClicked(LocalModel.OMNI); true }

        // App 語言：交給 AndroidX 記住（Android 13 以上也會出現在系統的「應用程式語言」）
        findPreference<ListPreference>("appLang")!!.apply {
            isPersistent = false
            entries = Prompt.APP_LANG_TAGS.map { Prompt.appLangName(c, it) }.toTypedArray()
            entryValues = Prompt.APP_LANG_TAGS.toTypedArray()
            value = Prompt.appLangTag()
            summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
            setOnPreferenceChangeListener { _, v -> Prompt.setAppLang(sp, v.toString()); true }
        }
        findPreference<Preference>("advanced")!!.setOnPreferenceClickListener { (activity as SettingsActivity).open(AdvancedFragment()); true }
        findPreference<Preference>("welcome")!!.setOnPreferenceClickListener {
            startActivity(Intent(c, WelcomeActivity::class.java).putExtra(WelcomeActivity.REPLAY, true)); true
        }
        findPreference<Preference>("about")!!.apply {
            summary = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() +
                "\n" + s(R.string.about_credits) + "\n" + s(R.string.about_tap)
            setOnPreferenceClickListener { showAbout(); true }
        }
        // 畫面畫出來之前就決定要顯示哪些（換語言重建時，不會先閃一下「AI 服務與模型」）
        refresh(sp.getString("answer", "app")!!)
    }

    override fun onResume() {
        super.onResume()
        LocalAsr.listener = { activity?.runOnUiThread { refreshLocal() } }
        refresh(sp.getString("answer", "app")!!)
        refreshLocal()
        // 語言可能在別處改了（新手介紹、系統的「應用程式語言」）：畫面重建時清單會還原成舊的選項，要重讀
        findPreference<ListPreference>("appLang")?.value = Prompt.appLangTag()
        // AI App 可能在新手介紹最後一頁換了：清單記得的是打開設定時的舊值，要重讀
        sp.getString("ai", null)?.let { v -> findPreference<ListPreference>("ai")?.takeIf { it.value != v }?.value = v }
    }

    override fun onPause() {
        super.onPause()
        LocalAsr.listener = null
    }

    /**
     * 開源授權與隱私：上面是各語言的隱私說明，下面是 assets/licenses.txt（英文的元件清單和授權全文）。
     * GPL、Apache 都要求把授權交給拿到 App 的人，所以放在 App 裡看得到的地方。
     */
    private fun showAbout() {
        val c = requireContext()
        val lic = runCatching { c.assets.open("licenses.txt").bufferedReader().use { it.readText() } }.getOrDefault("")
        val pad = (resources.displayMetrics.density * 22).toInt()
        val tv = android.widget.TextView(c).apply {
            autoLinkMask = android.text.util.Linkify.WEB_URLS   // 要在設定文字之前，網址才會變成連結
            text = s(R.string.about_privacy) + "\n\n" + lic
            textSize = 13f
            setPadding(pad, pad / 2, pad, pad / 2)
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }
        MaterialAlertDialogBuilder(c).setTitle(R.string.about_title)
            .setView(android.widget.ScrollView(c).apply { addView(tv) })
            .setPositiveButton(R.string.close, null).show()
    }

    /** 依「AI 在哪裡回答」顯示需要的設定 */
    private fun refresh(answer: String) {
        val api = answer == "api"
        findPreference<Preference>("ai")?.isVisible = !api
        findPreference<Preference>("api")?.apply {
            isVisible = api
            val l = Cfg.llm(requireContext())
            summary = l.llm.label + sep + l.model.ifEmpty { "?" } + sep + s(if (Cfg.llmReady(l)) R.string.key_set else R.string.key_unset)
        }
    }

    private fun mb(b: Long) = (b / 1_000_000).toInt()

    private fun refreshLocal() {
        val c = context ?: return
        for (m in LocalModel.entries) {
            val p = findPreference<Preference>(if (m == LocalModel.OMNI) "local_omni" else "local_sv") ?: continue
            val got = LocalAsr.downloadedBytes(c, m)
            val pct = (got * 100 / m.total).toInt()
            val info = s(if (m == LocalModel.OMNI) R.string.local_omni_langs else R.string.local_sv_langs)
            p.summary = info + "\n" + when {
                LocalAsr.isDownloading(m) -> s(R.string.local_downloading, pct, mb(got), mb(m.total))
                LocalAsr.isReady(c, m) -> s(R.string.local_ready, mb(m.total))
                LocalAsr.error(m) != null -> s(R.string.local_failed, LocalAsr.error(m)!!)
                got > 0 -> s(R.string.local_paused, pct)
                else -> s(R.string.local_none, mb(m.total))
            }
        }
    }

    private fun localClicked(m: LocalModel) {
        val c = requireContext()
        when {
            LocalAsr.isDownloading(m) -> LocalAsr.pauseDownload(m)
            LocalAsr.isReady(c, m) -> MaterialAlertDialogBuilder(c).setTitle(R.string.local_delete_title)
                .setMessage(s(R.string.local_delete_msg, mb(m.total)))
                .setPositiveButton(R.string.delete) { _, _ -> LocalAsr.delete(c, m); refreshLocal() }
                .setNegativeButton(R.string.cancel, null).show()
            LocalAsr.downloadedBytes(c, m) > 0 -> LocalAsr.startDownload(c, m)
            else -> {
                val free = c.filesDir.usableSpace
                if (free < m.total + 100_000_000) {   // 用對話框，不用一閃而過的 Toast
                    MaterialAlertDialogBuilder(c).setTitle(R.string.local_dl_title)
                        .setMessage(s(R.string.local_no_space, mb(m.total + 100_000_000), mb(free)))
                        .setPositiveButton(R.string.ok, null).show()
                    return
                }
                MaterialAlertDialogBuilder(c).setTitle(R.string.local_dl_title)
                    .setMessage(s(if (m == LocalModel.OMNI) R.string.local_dl_msg_omni else R.string.local_dl_msg_sv, mb(m.total)))
                    .setPositiveButton(R.string.download) { _, _ -> LocalAsr.startDownload(c, m) }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }
        refreshLocal()
    }
}

/** 進階設定：回覆語言、提示詞、X 貼文、聽寫細節、疑難排解 */
class AdvancedFragment : BasePrefs() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.sharedPreferencesName = "cfg"
        setPreferencesFromResource(R.xml.settings_adv, rootKey)
        val c = requireContext()
        findPreference<ListPreference>("lang")!!.apply {
            entries = (listOf(s(R.string.lang_auto, Prompt.LANGS[Prompt.appLang()]!!), s(R.string.lang_same)) + Prompt.LANGS.values).toTypedArray()
            entryValues = (listOf("auto", "same") + Prompt.LANGS.keys).toTypedArray()
            if (value == null) value = "auto"
            summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
        }
        findPreference<Preference>("prompts")!!.setOnPreferenceClickListener { (activity as SettingsActivity).open(PromptsFragment()); true }
        findPreference<ListPreference>("engine")!!.apply {
            entries = arrayOf(s(R.string.engine_auto), s(R.string.engine_cloud), s(R.string.engine_local))
            entryValues = arrayOf("auto", "cloud", "local")
            if (value == "groq") value = "cloud"
            summaryProvider = Preference.SummaryProvider<ListPreference> { p ->
                s(when (p.value) { "cloud" -> R.string.engine_cloud_short; "local" -> R.string.engine_local_short; else -> R.string.engine_auto_short })
            }
        }
        findPreference<ListPreference>("framesMax")!!.apply {
            val n = listOf(2, 4, 6, 8)
            entries = n.map { s(R.string.frames_n, it) }.toTypedArray()
            entryValues = n.map { it.toString() }.toTypedArray()
            if (value == null) value = "4"
            summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
        }
        findPreference<Preference>("asrPage")!!.setOnPreferenceClickListener { (activity as SettingsActivity).open(AsrFragment()); true }
        // 簡轉繁只有繁體中文介面才需要
        findPreference<SwitchPreferenceCompat>("tw")!!.isVisible = Prompt.appLang() == "zh-TW"
        findPreference<Preference>("update")!!.apply {
            isVisible = BuildConfig.SELF_UPDATE
            val v = Core.version(c)
            summary = s(R.string.update_current, v ?: s(R.string.loading))
            if (v == null && isVisible) bg({ Core.askVersion(c) ?: "?" }) { if (!Core.busy) summary = s(R.string.update_current, it) }
            setOnPreferenceClickListener { p ->
                if (Core.busy) { toast(s(R.string.update_busy)); return@setOnPreferenceClickListener true }
                p.summary = s(R.string.updating)
                val act = requireActivity()
                bg({ Core.update(act) }) { p.summary = it }
                true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        findPreference<Preference>("asrPage")?.apply {
            val a = Cfg.asr(requireContext())
            summary = a.p.label + sep + a.model + sep + s(if (a.ready) R.string.key_set else R.string.key_unset)
        }
        findPreference<Preference>("prompts")?.summary = s(R.string.pref_prompts_sum) +
            Prompt.EDITABLE.keys.count { Prompt.isEdited(sp, it) }.let { if (it > 0) "\n" + s(R.string.prompts_edited_n, it) else "" }
    }

}

/** 每一種提示詞都可以自己改（依 App 語言分開存）；清空或按「還原預設」就回到預設 */
class PromptsFragment : BasePrefs() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.sharedPreferencesName = "cfg"
        val c = requireContext()
        val scr = preferenceManager.createPreferenceScreen(c)
        scr.addPreference(pref("note", R.string.api_note_title).apply {
            isSelectable = false; summary = s(R.string.prompts_note, Prompt.LANGS[Prompt.appLang()]!!)
        })
        for ((id, v) in Prompt.EDITABLE) {
            scr.addPreference(Preference(c).apply {
                key = "e_$id"; setTitle(v.first); isIconSpaceReserved = false; isPersistent = false
                setOnPreferenceClickListener { edit(id); true }
            })
        }
        // 自己加的提問方式、社群回覆語氣：可以新增、修改、刪除
        scr.addPreference(category(R.string.my_modes_title).apply { key = "myModes" })
        scr.addPreference(category(R.string.my_tones_title).apply { key = "myTones" })
        preferenceScreen = scr
        refresh()
    }

    private fun edit(id: String) {
        val (title, def) = Prompt.EDITABLE[id]!!
        val msg = if (id == "SOCIAL") s(R.string.prompt_social_hint) else null
        inputLong(s(title), msg, Prompt.text(requireContext(), sp, id), { sp.edit().remove(Prompt.key(id)).apply(); refresh() }) { t, _ ->
            // 跟預設一樣或清空：不存，之後預設文字更新時才會跟著更新
            if (t.isEmpty() || t == s(def)) sp.edit().remove(Prompt.key(id)).apply() else sp.edit().putString(Prompt.key(id), t).apply()
            refresh()
        }
    }

    /** 新增或修改一個自己的提問方式（m = null 是新增） */
    private fun editMode(m: MyMode?) {
        inputLong(s(if (m == null) R.string.my_add_mode else R.string.my_modes_title), s(R.string.my_mode_note), m?.text.orEmpty(),
            { if (m != null) { MyModes.delete(sp, m.id); refresh() } }, name = m?.name.orEmpty(),
            third = if (m == null) null else R.string.delete) { t, n ->
            if (t.isEmpty()) return@inputLong
            val name = n.ifEmpty { t.lineSequence().first().take(12) }
            if (m == null) MyModes.add(sp, name, t) else MyModes.update(sp, m.id, name, t)
            refresh()
        }
    }

    private fun editTone(t: String?) {
        input(s(if (t == null) R.string.tone_add_title else R.string.my_tones_title), null, t.orEmpty(), s(R.string.tone_add_hint), false,
            t?.let { old -> s(R.string.delete) to { _: EditText -> MyTones.delete(sp, old); refresh() } }, neutralCloses = true) { v ->
            if (v.isEmpty()) return@input
            if (t == null) MyTones.add(sp, v) else MyTones.update(sp, t, v)
            refresh()
        }
    }

    private fun refresh() {
        for (id in Prompt.EDITABLE.keys) {
            findPreference<Preference>("e_$id")?.summary =
                s(if (Prompt.isEdited(sp, id)) R.string.prompt_edited else R.string.prompt_default) + sep +
                    Prompt.text(requireContext(), sp, id).replace(Regex("\\s+"), " ").take(60) + "…"
        }
        val c = requireContext()
        findPreference<PreferenceCategory>("myModes")?.apply {
            removeAll()
            for (m in MyModes.list(sp)) addPreference(Preference(c).apply {
                title = "📌 " + m.name; summary = m.text.replace(Regex("\\s+"), " ").take(60)
                isIconSpaceReserved = false; isPersistent = false
                setOnPreferenceClickListener { editMode(m); true }
            })
            addPreference(pref("addMode", R.string.my_add_mode) { editMode(null) })
        }
        findPreference<PreferenceCategory>("myTones")?.apply {
            removeAll()
            for (t in MyTones.list(sp)) addPreference(Preference(c).apply {
                title = "💬 $t"; isIconSpaceReserved = false; isPersistent = false
                setOnPreferenceClickListener { editTone(t); true }
            })
            addPreference(pref("addTone", R.string.my_add_tone) { editTone(null) })
        }
    }
}

/** 在 App 裡直接回答用的 AI 服務：服務商、Key、模型、網址、上網搜尋 */
class ApiFragment : BasePrefs() {

    private fun llm() = Llm.of(sp.getString("llm", null))

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.sharedPreferencesName = "cfg"
        val c = requireContext()
        // 存的是服務商已經停用的模型（例如 groq/compound）：清掉，改回預設
        for (l in Llm.entries) if (Llm.retired(l, sp.getString("llmModel.${l.name}", null).orEmpty())) sp.edit().remove("llmModel.${l.name}").apply()
        val scr = preferenceManager.createPreferenceScreen(c)
        scr.addPreference(ListPreference(c).apply {
            key = "llm"; setTitle(R.string.pref_service); isIconSpaceReserved = false
            entries = Llm.entries.map { if (it == Llm.CUSTOM) s(R.string.custom_service) else it.label }.toTypedArray()
            entryValues = Llm.entries.map { it.name }.toTypedArray()
            value = llm().name
            setDialogTitle(R.string.pref_service)
            summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
            setOnPreferenceChangeListener { _, _ -> view?.post { refresh() }; true }
        })
        scr.addPreference(pref("k", R.string.pref_key) {
            val l = llm(); val k = Cfg.llmKeyPref(l)
            input(s(R.string.pref_key) + sep + l.label, s(R.string.key_dialog_msg, l.label), Keys.get(requireContext(), k),
                s(R.string.paste_key), true, l.keyUrl?.let { u -> s(R.string.key_how) to { _: EditText -> showGuide(l.label, u, llmGuide(l)) } }) {
                if (!Keys.put(requireContext(), k, it)) toast(s(R.string.key_save_failed))
                refresh()
            }
        })
        scr.addPreference(pref("m", R.string.pref_model) {
            val l = llm(); val k = "llmModel.${l.name}"
            input(s(R.string.pref_model), if (l.model.isEmpty()) null else s(R.string.model_dialog_msg, l.model),
                sp.getString(k, "").orEmpty(), l.model.ifEmpty { "model" }, false,
                s(R.string.model_fetch) to { et -> pickModel(et) }) { sp.edit().putString(k, it).apply(); refresh() }
        })
        scr.addPreference(pref("u", R.string.pref_url) {
            input(s(R.string.pref_url), s(R.string.url_msg), sp.getString("llmUrl", "").orEmpty(), "https://…/v1", false) {
                saveUrl("llmUrl", it); refresh()
            }
        })
        scr.addPreference(lanHttpPref { refresh() })
        scr.addPreference(SwitchPreferenceCompat(c).apply {
            key = "llmSearch"; setTitle(R.string.pref_search); setDefaultValue(true); isIconSpaceReserved = false
            widgetLayoutResource = R.layout.pref_switch
            isChecked = sp.getBoolean("llmSearch", true)
            setOnPreferenceChangeListener { _, _ -> view?.post { refresh() }; true }
        })
        scr.addPreference(pref("g", R.string.pref_get_key) { llm().let { l -> l.keyUrl?.let { showGuide(l.label, it, llmGuide(l)) } } })
        scr.addPreference(pref("t", R.string.pref_test) { test() })
        scr.addPreference(pref("n", R.string.api_note_title).apply { isSelectable = false; summary = s(R.string.api_note) })
        preferenceScreen = scr
        refresh()
    }

    private fun refresh() {
        val l = llm(); val cfg = Cfg.llm(requireContext())
        findPreference<Preference>("k")?.apply {
            summary = s(if (cfg.key.isEmpty()) R.string.key_unset else R.string.key_set) + if (l == Llm.CUSTOM) s(R.string.paren, s(R.string.optional)) else ""
        }
        findPreference<Preference>("m")?.summary = cfg.model.ifEmpty { s(R.string.key_unset) } +
            if (cfg.model == l.model && l.model.isNotEmpty()) s(R.string.paren, s(R.string.default_)) else ""
        findPreference<Preference>("u")?.apply { isVisible = l == Llm.CUSTOM; summary = urlSummary(cfg.base, cfg.lanHttp) }
        findPreference<Preference>("lanHttp")?.isVisible = l == Llm.CUSTOM
        findPreference<Preference>("llmSearch")?.apply {
            isEnabled = l.search
            summary = s(if (!l.search) R.string.search_unsupported else if (cfg.search) R.string.search_on else R.string.search_off)
        }
        findPreference<Preference>("g")?.apply { isVisible = l.keyUrl != null; summary = l.keyUrl?.removePrefix("https://") }
        findPreference<Preference>("t")?.summary = s(R.string.test_sum)
        findPreference<Preference>("n")?.summary = s(R.string.api_note) +
            when (l) { Llm.ANTHROPIC -> "\n" + s(R.string.api_note_claude); Llm.GEMINI -> "\n" + s(R.string.api_note_gemini); else -> "" }
    }

    /** 從服務商抓模型清單讓使用者挑 */
    private fun pickModel(et: EditText) {
        val cfg = Cfg.llm(requireContext())
        if (!Cfg.llmReady(cfg.copy(model = cfg.model.ifEmpty { "x" }))) { toast(s(R.string.api_no_key_title)); return }
        toast(s(R.string.model_fetching))
        Thread {
            val r = runCatching { AiClient.listModels(cfg) }
            activity?.runOnUiThread {
                val list = r.getOrNull()
                if (list.isNullOrEmpty()) { toast(s(R.string.model_list_failed, r.exceptionOrNull()?.message ?: "0")); return@runOnUiThread }
                MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.pref_model)
                    .setItems(list.toTypedArray()) { _, i -> et.setText(list[i]); et.setSelection(et.text.length) }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }.start()
    }

    /** 送一個很短的問題，確認 Key、模型、網址都對 */
    private fun test() {
        val cfg = Cfg.llm(requireContext()).copy(search = false)
        val p = findPreference<Preference>("t") ?: return
        if (!Cfg.llmReady(cfg)) { p.summary = s(R.string.api_no_key_title); return }
        p.summary = s(R.string.testing)
        bg({
            try {
                val a = AiClient.ask(cfg, "Reply with just the word OK.", emptyList(), quick = true) {}
                s(R.string.test_ok, a.model.ifEmpty { cfg.model }, a.text.replace(Regex("\\s+"), " ").trim().take(40))
            } catch (e: Exception) { "✗ " + Cfg.apiMessage(requireContext(), e, cfg) }
        }) { p.summary = it }
    }
}

/** 雲端聽寫服務：Groq（免費額度）、OpenAI、或其他 OpenAI 相容的伺服器 */
class AsrFragment : BasePrefs() {

    private fun prov() = AsrProvider.of(sp.getString("asrProvider", null))
    private fun asrGuide(p: AsrProvider) = if (p == AsrProvider.GROQ) s(R.string.guide_groq) else s(R.string.guide_generic, p.label)

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.sharedPreferencesName = "cfg"
        val c = requireContext()
        val scr = preferenceManager.createPreferenceScreen(c)
        scr.addPreference(ListPreference(c).apply {
            key = "asrProvider"; setTitle(R.string.pref_service); isIconSpaceReserved = false
            entries = AsrProvider.entries.map { if (it == AsrProvider.CUSTOM) s(R.string.custom_service) else it.label + if (it == AsrProvider.GROQ) s(R.string.paren, s(R.string.free_quota)) else "" }.toTypedArray()
            entryValues = AsrProvider.entries.map { it.name }.toTypedArray()
            value = prov().name
            setDialogTitle(R.string.pref_service)
            summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
            setOnPreferenceChangeListener { _, _ -> view?.post { refresh() }; true }
        })
        scr.addPreference(pref("k", R.string.pref_key) {
            val p = prov()
            input(s(R.string.pref_key) + sep + p.label, s(R.string.key_dialog_msg, p.label), Keys.get(requireContext(), p.keyPref),
                s(R.string.paste_key), true, p.keyUrl?.let { u -> s(R.string.key_how) to { _: EditText -> showGuide(p.label, u, asrGuide(p)) } }) {
                if (!Keys.put(requireContext(), p.keyPref, it)) toast(s(R.string.key_save_failed))
                refresh()
            }
        })
        scr.addPreference(pref("m", R.string.pref_model) {
            val p = prov(); val k = "asrModel.${p.name}"
            val sugg = when (p) {
                AsrProvider.GROQ -> listOf("whisper-large-v3", "whisper-large-v3-turbo")
                AsrProvider.OPENAI -> listOf("gpt-transcribe")
                AsrProvider.CUSTOM -> listOf("whisper-1", "Systran/faster-whisper-large-v3")
            }
            input(s(R.string.pref_model), s(R.string.model_dialog_msg, p.model), sp.getString(k, "").orEmpty(), p.model, false,
                s(R.string.model_fetch) to { et ->
                    MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.pref_model)
                        .setItems(sugg.toTypedArray()) { _, i -> et.setText(sugg[i]); et.setSelection(et.text.length) }.show()
                }) { sp.edit().putString(k, it).apply(); refresh() }
        })
        scr.addPreference(pref("u", R.string.pref_url) {
            input(s(R.string.pref_url), s(R.string.url_msg_asr), sp.getString("asrUrl", "").orEmpty(), "http://192.168.1.10:8000/v1", false) {
                saveUrl("asrUrl", it); refresh()
            }
        })
        scr.addPreference(lanHttpPref { refresh() })
        scr.addPreference(pref("g", R.string.pref_get_key) { prov().let { p -> p.keyUrl?.let { showGuide(p.label, it, asrGuide(p)) } } })
        scr.addPreference(pref("n", R.string.api_note_title).apply { isSelectable = false; summary = s(R.string.asr_note) })
        preferenceScreen = scr
        refresh()
    }

    private fun refresh() {
        val p = prov(); val cfg = Cfg.asr(requireContext())
        findPreference<Preference>("k")?.summary = s(if (cfg.key.isEmpty()) R.string.key_unset else R.string.key_set) +
            if (p == AsrProvider.CUSTOM) s(R.string.paren, s(R.string.optional)) else ""
        findPreference<Preference>("m")?.summary = cfg.model + if (cfg.model == p.model) s(R.string.paren, s(R.string.default_)) else ""
        findPreference<Preference>("u")?.apply { isVisible = p == AsrProvider.CUSTOM; summary = urlSummary(cfg.base, cfg.lanHttp) }
        findPreference<Preference>("lanHttp")?.isVisible = p == AsrProvider.CUSTOM
        findPreference<Preference>("g")?.apply { isVisible = p.keyUrl != null; summary = p.keyUrl?.removePrefix("https://") }
    }
}
