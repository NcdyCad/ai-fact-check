package tw.v2t.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API Key 加密存放。
 * - 用 Android Keystore 產生的 AES-256-GCM 金鑰加密；金鑰本身留在手機的安全硬體／系統裡，拿不出來
 * - 加密後的 Key 放在 keys 設定檔（App 資料都不備份，見 data_extraction_rules.xml）
 * - 1.0.1 以前明文存在 cfg 設定檔裡：第一次用到時加密搬過來，成功才刪掉明文
 * - 解不開的（例如 Keystore 被系統清掉）就丟掉，請使用者重新輸入
 */
object Keys {
    private const val ALIAS = "api_keys_v1"
    private const val FILE = "keys"
    private const val TAG = "v1:"
    private const val IV_LEN = 12
    /** cfg 裡的旗標：有 Key 解不開被丟掉了，下次開 App 要提醒一次 */
    private const val LOST = "keysLost"

    private val cache = ConcurrentHashMap<String, String>()
    @Volatile private var migrated = false

    /** 所有存 Key 的設定名稱（Groq 的聽寫和回答共用 "key"） */
    val names: List<String> get() = (AsrProvider.entries.map { it.keyPref } + Llm.entries.map { Cfg.llmKeyPref(it) }).distinct()

    private fun store(c: Context) = c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 讀 Key；沒設定或解不開回傳空字串 */
    fun get(c: Context, name: String): String {
        migrate(c)
        cache[name]?.let { return it }
        val enc = store(c).getString(name, null)
            // 搬家還沒成功（加密失敗）：先用舊的明文，App 照常能用，下次開 App 再試著搬
            ?: return if (migrated) "" else Core.prefs(c).getString(name, null).orEmpty().trim()
        val v = try { decrypt(name, enc) } catch (e: Exception) {
            // 確定解不開（金鑰換了、資料壞了）才丟掉；其他暫時性的錯誤留著下次再試
            if (e is javax.crypto.AEADBadTagException || e is android.security.keystore.KeyPermanentlyInvalidatedException ||
                e is IllegalArgumentException) {
                store(c).edit().remove(name).apply()
                Core.prefs(c).edit().putBoolean(LOST, true).apply()
            }
            return ""
        }
        cache[name] = v
        return v
    }

    /** 存 Key（空字串＝刪掉）。加密或寫入失敗回傳 false，什麼都不改 */
    fun put(c: Context, name: String, value: String): Boolean {
        migrate(c)
        return save(c, name, value)
    }

    private fun save(c: Context, name: String, value: String): Boolean {
        val v = value.trim()
        if (v.isEmpty()) {
            cache.remove(name)
            return store(c).edit().remove(name).commit()
        }
        val enc = runCatching { encrypt(name, v) }.getOrNull() ?: return false
        if (!store(c).edit().putString(name, enc).commit()) return false
        cache[name] = v
        return true
    }

    /** 有 Key 解不開被丟掉的話回傳 true（只回報一次；會先把每個 Key 都試著解一次） */
    fun takeLost(c: Context): Boolean {
        names.forEach { get(c, it) }
        val sp = Core.prefs(c)
        if (!sp.getBoolean(LOST, false)) return false
        sp.edit().remove(LOST).apply()
        return true
    }

    /** 舊版明文存在 cfg 裡的 Key：加密搬到 keys，成功才把明文刪掉 */
    @Synchronized
    private fun migrate(c: Context) {
        if (migrated) return
        val sp = Core.prefs(c)
        val e = sp.edit()
        var changed = false
        var allOk = true
        for (n in names) {
            if (!sp.contains(n)) continue
            val v = sp.getString(n, null).orEmpty().trim()
            // 已經有加密版（例如上次搬到一半）就以加密版為準
            if (v.isEmpty() || store(c).contains(n) || save(c, n, v)) { e.remove(n); changed = true } else allOk = false
        }
        if (changed) e.commit()
        migrated = allOk
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return g.generateKey()
    }

    /** 加密：v1: + base64(IV 12 bytes + 密文)。設定名稱當作附加驗證資料，密文不能搬到別的欄位用 */
    private fun encrypt(name: String, s: String): String {
        val ci = Cipher.getInstance("AES/GCM/NoPadding")
        ci.init(Cipher.ENCRYPT_MODE, secretKey())
        ci.updateAAD(name.toByteArray(Charsets.UTF_8))
        val iv = ci.iv
        require(iv.size == IV_LEN)
        val ct = ci.doFinal(s.toByteArray(Charsets.UTF_8))
        return TAG + Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    private fun decrypt(name: String, s: String): String {
        require(s.startsWith(TAG))
        val all = Base64.decode(s.removePrefix(TAG), Base64.NO_WRAP)
        require(all.size > IV_LEN)
        val ci = Cipher.getInstance("AES/GCM/NoPadding")
        ci.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, all, 0, IV_LEN))
        ci.updateAAD(name.toByteArray(Charsets.UTF_8))
        return String(ci.doFinal(all, IV_LEN, all.size - IV_LEN), Charsets.UTF_8)
    }
}
