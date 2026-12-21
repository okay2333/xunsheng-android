package com.xunsheng.ce.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * 百度接口（可选，全都在本机填写 key 后才会启用）：
 *
 *  - 语音合成：百度智能云「短文本在线合成」，读例句用。
 *      API Key + Secret Key → 换 access_token（约 30 天，本地缓存）→ tsn.baidu.com/text2audio
 *  - 查词：百度翻译开放平台「通用翻译 API」，查词库里没有的词。
 *      APP ID + 密钥 → 本地算 MD5 签名 → fanyi-api.baidu.com
 *
 * 所有 key 只存在本机 SharedPreferences（应用私有目录），不上传任何地方。
 */
object BaiduConfig {

    private const val PREF = "baidu_keys"

    fun prefs(ctx: Context) = ctx.applicationContext
        .getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun ttsKey(ctx: Context) = prefs(ctx).getString("tt_key", "").orEmpty().trim()
    fun ttsSecret(ctx: Context) = prefs(ctx).getString("tt_secret", "").orEmpty().trim()
    fun fyAppId(ctx: Context) = prefs(ctx).getString("fy_appid", "").orEmpty().trim()
    fun fySecret(ctx: Context) = prefs(ctx).getString("fy_secret", "").orEmpty().trim()
    /** 发音人：0 度小美（女）/ 1 度逍遥（男） */
    fun per(ctx: Context) = prefs(ctx).getInt("per", 0)

    fun ttsReady(ctx: Context) = ttsKey(ctx).isNotEmpty() && ttsSecret(ctx).isNotEmpty()
    fun fyReady(ctx: Context) = fyAppId(ctx).isNotEmpty() && fySecret(ctx).isNotEmpty()

    fun save(ctx: Context, ttKey: String, ttSecret: String, fyId: String, fySecret: String, per: Int) {
        prefs(ctx).edit()
            .putString("tt_key", ttKey.trim())
            .putString("tt_secret", ttSecret.trim())
            .putString("fy_appid", fyId.trim())
            .putString("fy_secret", fySecret.trim())
            .putInt("per", per)
            .remove("tok")
            .remove("tok_exp")
            .apply()
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }
}

/** 查词结果 */
data class LookupResult(
    val word: String,
    /** 音标：词库来的直接放这里；百度来的为空，用 uk / us */
    val ipa: String = "",
    val uk: String = "",
    val us: String = "",
    /** 词性 + 释义，例如 "n." to "苹果；苹果树" */
    val meanings: List<Pair<String, String>> = emptyList(),
    val translation: String = ""
)

object BaiduApi {

    private const val TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token"
    private const val TTS_URL = "https://tsn.baidu.com/text2audio"
    private const val FY_URL = "https://fanyi-api.baidu.com/api/trans/vip/translate"

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun md5(s: String): String =
        hex(MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)))

    private fun readAll(c: HttpURLConnection): ByteArray {
        val stream = if (c.responseCode in 200..299) c.inputStream else (c.errorStream ?: c.inputStream)
        return stream.use { it.readBytes() }
    }

    private fun postForm(url: String, body: String, timeout: Int): Pair<String, ByteArray> {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeout
            readTimeout = timeout
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "*/*")
            setRequestProperty("User-Agent", "xunsheng-android")
        }
        try {
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val type = c.contentType.orEmpty()
            return type to readAll(c)
        } finally {
            c.disconnect()
        }
    }

    private fun get(url: String, timeout: Int): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeout
            readTimeout = timeout
            setRequestProperty("User-Agent", "xunsheng-android")
        }
        try {
            return readAll(c).toString(Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    /* ---------------- 语音合成 ---------------- */

    /** 取 access_token：命中本地缓存（未过期）就直接用，否则用 API Key / Secret Key 换一个 */
    @Synchronized
    fun accessToken(ctx: Context, force: Boolean = false): String {
        val p = BaiduConfig.prefs(ctx)
        val now = System.currentTimeMillis()
        val cached = p.getString("tok", "").orEmpty()
        val exp = p.getLong("tok_exp", 0L)
        if (!force && cached.isNotEmpty() && exp - now > 24 * 3600 * 1000L) return cached

        val key = BaiduConfig.ttsKey(ctx)
        val secret = BaiduConfig.ttsSecret(ctx)
        if (key.isEmpty() || secret.isEmpty()) throw IllegalStateException("还没填百度语音 API Key / Secret Key")
        val raw = get(
            "$TOKEN_URL?grant_type=client_credentials&client_id=${URLEncoder.encode(key, "UTF-8")}" +
                "&client_secret=${URLEncoder.encode(secret, "UTF-8")}", 8000
        )
        val jo = runCatching { JSONObject(raw) }.getOrElse { throw IllegalStateException("token 接口返回异常") }
        val tok = jo.optString("access_token")
        if (tok.isEmpty()) {
            val desc = jo.optString("error_description").ifEmpty { jo.optString("error") }
            throw IllegalStateException("换取 token 失败：${desc.ifEmpty { "请检查 API Key / Secret Key" }}")
        }
        val expiresIn = jo.optLong("expires_in", 2592000L)
        p.edit().putString("tok", tok).putLong("tok_exp", now + expiresIn * 1000L).apply()
        return tok
    }

    /** 合成一整句英文，返回 mp3 字节；失败抛异常（带百度错误码/原因） */
    fun tts(ctx: Context, text: String, per: Int, spd: Int = 5): ByteArray {
        var token = accessToken(ctx)
        var r = tryTts(token, text, per, spd)
        // 502 = token 失效，强制刷新一次再试
        if (r.first == null && r.second == 502) {
            token = accessToken(ctx, force = true)
            r = tryTts(token, text, per, spd)
        }
        r.first?.let { return it }
        throw IllegalStateException(r.third.ifEmpty { "百度语音合成失败（err_no=${r.second}）" })
    }

    /** @return Triple(音频字节 or null, err_no, err_msg) */
    private fun tryTts(token: String, text: String, per: Int, spd: Int): Triple<ByteArray?, Int, String> {
        // tex 需要二次 urlencode（百度文档要求）
        val once = URLEncoder.encode(text, "UTF-8")
        val tex = URLEncoder.encode(once, "UTF-8")
        val body = "tex=$tex&tok=${URLEncoder.encode(token, "UTF-8")}&cuid=xunsheng-android&ctp=1" +
            "&lan=en&spd=$spd&pit=5&vol=5&per=$per&aue=3"
        val (type, bytes) = postForm(TTS_URL, body, 10000)
        if (type.contains("audio", ignoreCase = true) && bytes.size > 1200) {
            return Triple(bytes, 0, "")
        }
        // 失败时返回的是 JSON：{"err_no":500,"err_msg":"unsupported input","sn":"..."}
        val jo = runCatching { JSONObject(bytes.toString(Charsets.UTF_8)) }.getOrNull()
            ?: return Triple(null, -1, "百度语音返回了非音频内容")
        val no = jo.optInt("err_no", -1)
        val msg = jo.optString("err_msg")
        val friendly = when (no) {
            500 -> "不支持输入的文本"
            501 -> "参数不合法"
            502 -> "token 校验失败"
            503 -> "合成后端错误"
            else -> msg.ifEmpty { "错误码 $no" }
        }
        return Triple(null, no, friendly)
    }

    /* ---------------- 查词（百度翻译） ---------------- */

    fun translate(ctx: Context, q: String): LookupResult {
        val appId = BaiduConfig.fyAppId(ctx)
        val secret = BaiduConfig.fySecret(ctx)
        if (appId.isEmpty() || secret.isEmpty()) throw IllegalStateException("还没填百度翻译 APP ID / 密钥")
        val salt = System.currentTimeMillis().toString()
        val sign = md5(appId + q + salt + secret)
        val body = "q=${URLEncoder.encode(q, "UTF-8")}&from=en&to=zh&appid=${URLEncoder.encode(appId, "UTF-8")}" +
            "&salt=$salt&sign=$sign"
        val (_, bytes) = postForm(FY_URL, body, 10000)
        val jo = runCatching { JSONObject(bytes.toString(Charsets.UTF_8)) }
            .getOrElse { throw IllegalStateException("翻译接口返回异常") }
        if (jo.has("error_code")) {
            val code = jo.optString("error_code")
            val hint = when (code) {
                "52003" -> "APP ID 无效或未开通通用翻译服务，请检查 APP ID"
                "54001" -> "签名错误，请检查 APP ID / 密钥"
                "54003" -> "访问频率受限"
                "54004" -> "账户余额不足"
                "58001" -> "不支持的语种"
                "58002" -> "服务已关闭"
                "90107" -> "个人认证未通过或未开通高级版"
                else -> jo.optString("error_msg").ifEmpty { "错误码 $code" }
            }
            throw IllegalStateException(hint)
        }
        val trans = jo.optJSONArray("trans_result")?.optJSONObject(0)?.optString("dst").orEmpty()

        var uk = ""
        var us = ""
        val meanings = mutableListOf<Pair<String, String>>()
        // 词典释义字段不同版本叫 dict / result / dict_result，都试一遍
        for (k in listOf("dict", "result", "dict_result")) {
            val v = jo.opt(k) ?: continue
            val d = when (v) {
                is JSONObject -> v
                is String -> runCatching { JSONObject(v) }.getOrNull()
                else -> null
            } ?: continue
            val simple = d.optJSONObject("word_result")?.optJSONObject("simple_means")
                ?: d.optJSONObject("simple_means") ?: continue
            val syms: JSONArray = simple.optJSONArray("symbols") ?: continue
            for (i in 0 until syms.length()) {
                val s = syms.optJSONObject(i) ?: continue
                if (uk.isEmpty()) uk = s.optString("ph_en")
                if (us.isEmpty()) us = s.optString("ph_am")
                val parts = s.optJSONArray("parts") ?: continue
                for (j in 0 until parts.length()) {
                    val p = parts.optJSONObject(j) ?: continue
                    val means = p.optJSONArray("means") ?: continue
                    val ms = buildList { for (t in 0 until means.length()) add(means.optString(t)) }
                    if (ms.isNotEmpty()) meanings.add(p.optString("part") to ms.joinToString("；"))
                }
            }
            if (meanings.isNotEmpty()) break
        }
        return LookupResult(word = q, uk = uk, us = us, meanings = meanings, translation = trans)
    }
}

/** 查词结果本机缓存：同一个词只查一次，不重复扣额度 */
object LookupCache {
    private const val PREF = "lookup_cache"

    private fun prefs(ctx: Context) = ctx.applicationContext
        .getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun get(ctx: Context, word: String): LookupResult? = runCatching {
        val raw = prefs(ctx).getString(word.lowercase(), null) ?: return null
        val jo = JSONObject(raw)
        val ms = mutableListOf<Pair<String, String>>()
        jo.optJSONArray("m")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                ms.add(o.optString("p") to o.optString("m"))
            }
        }
        LookupResult(
            word = jo.optString("w", word),
            ipa = jo.optString("ipa"),
            uk = jo.optString("uk"),
            us = jo.optString("us"),
            meanings = ms,
            translation = jo.optString("tr")
        )
    }.getOrNull()

    fun put(ctx: Context, r: LookupResult) {
        runCatching {
            val jo = JSONObject()
                .put("w", r.word).put("ipa", r.ipa).put("uk", r.uk).put("us", r.us).put("tr", r.translation)
            val arr = JSONArray()
            r.meanings.forEach { (p, m) -> arr.put(JSONObject().put("p", p).put("m", m)) }
            jo.put("m", arr)
            prefs(ctx).edit().putString(r.word.lowercase(), jo.toString()).apply()
        }
    }
}