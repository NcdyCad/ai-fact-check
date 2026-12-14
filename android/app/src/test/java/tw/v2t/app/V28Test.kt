package tw.v2t.app

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.8：自己存的提問方式、自訂社群回覆語氣、Groq 停用模型自動換掉、新字串 */
class V28Test {

    /** 測試用的記憶體版偏好設定 */
    private class FakePrefs : SharedPreferences {
        val m = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = m
        override fun getString(k: String, d: String?) = m[k] as String? ?: d
        override fun getStringSet(k: String, d: MutableSet<String>?) = d
        override fun getInt(k: String, d: Int) = m[k] as Int? ?: d
        override fun getLong(k: String, d: Long) = m[k] as Long? ?: d
        override fun getFloat(k: String, d: Float) = m[k] as Float? ?: d
        override fun getBoolean(k: String, d: Boolean) = m[k] as Boolean? ?: d
        override fun contains(k: String) = k in m
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(k: String, v: String?) = apply { m[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { m[k] = v }
            override fun putInt(k: String, v: Int) = apply { m[k] = v }
            override fun putLong(k: String, v: Long) = apply { m[k] = v }
            override fun putFloat(k: String, v: Float) = apply { m[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { m[k] = v }
            override fun remove(k: String) = apply { m.remove(k) }
            override fun clear() = apply { m.clear() }
            override fun commit() = true
            override fun apply() {}
        }
    }

    @Test fun myModesSaveSelectDelete() {
        val sp = FakePrefs()
        val a = MyModes.add(sp, "  幫長輩看  ", "請用長輩聽得懂的話說明以下內容是真是假")
        Thread.sleep(2)
        val b = MyModes.add(sp, "翻譯", "請翻成中文")
        assertEquals(listOf("幫長輩看", "翻譯"), MyModes.list(sp).map { it.name })
        sp.edit().putString("mode", MyModes.PREFIX + a.id).apply()
        assertEquals(a.text, MyModes.current(sp)?.text)
        MyModes.update(sp, a.id, "", "新的文字")
        assertEquals("幫長輩看", MyModes.find(sp, a.id)?.name)   // 名稱空白就保留原本的
        assertEquals("新的文字", MyModes.current(sp)?.text)
        // 刪掉正在用的：改回自動判斷
        MyModes.delete(sp, a.id)
        assertEquals(Mode.AUTO.name, sp.getString("mode", null))
        assertNull(MyModes.current(sp))
        assertEquals(listOf(b.id), MyModes.list(sp).map { it.id })
    }

    @Test fun myTonesAddRenameDelete() {
        val sp = FakePrefs()
        MyTones.add(sp, "像朋友聊天"); MyTones.add(sp, "像朋友聊天"); MyTones.add(sp, "  ")
        assertEquals(listOf("像朋友聊天"), MyTones.list(sp))
        sp.edit().putString("social", MyTones.PREFIX + "像朋友聊天").apply()
        MyTones.update(sp, "像朋友聊天", "像老朋友聊天")
        assertEquals(MyTones.PREFIX + "像老朋友聊天", sp.getString("social", null))
        MyTones.delete(sp, "像老朋友聊天")
        assertEquals(Social.OFF.name, sp.getString("social", null))
        assertTrue(MyTones.list(sp).isEmpty())
    }

    @Test fun retiredGroqModelReplaced() {
        val sp = FakePrefs()
        sp.edit().putString("llm", "GROQ").putString("llmModel.GROQ", "groq/compound").apply()
        assertEquals("openai/gpt-oss-120b", Cfg.llm(sp).model)
        sp.edit().putString("llmModel.GROQ", "openai/gpt-oss-20b").apply()
        assertEquals("openai/gpt-oss-20b", Cfg.llm(sp).model)
        assertEquals("openai/gpt-oss-120b", Llm.GROQ.model)
    }

    @Test fun newStringsInEveryLanguage() {
        for (lang in listOf("en", "zh-TW", "zh-CN", "ja", "ko", "es", "pt", "fr", "de", "id", "vi", "th")) {
            val lines = java.io.File("../i18n/$lang.txt").readLines()
            val keys = lines.map { it.substringBefore(" = ") }.toSet()
            for (k in listOf("opts_chip", "opt_fc", "opt_fc_sum", "tone_add", "mode_save", "my_modes_title", "img_delete", "redo", "api_too_long"))
                assertTrue("$lang $k", k in keys)
            assertTrue("$lang 舊字串要拿掉", "start_done" !in keys && "budget_warn" !in keys)
        }
        // 說法數量看資訊量：最多 10 個
        val tw = java.io.File("../i18n/zh-TW.txt").readLines().first { it.startsWith("prompt_common = ") }
        assertTrue(tw.contains("最多 10 個") && tw.contains("短影片"))
    }
}
