package com.xunsheng.ce.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 查词结果 */
data class LookupResult(
    val word: String,
    /** 音标（ECDICT 用的是 ' 代替 ˈ） */
    val ipa: String = "",
    val meanings: List<Pair<String, String>> = emptyList(),
    val translation: String = ""
)

/**
 * 离线词典：ECDICT（skywind3000/ECDICT，开源，约 77 万词条）的精简版，
 * 只留了新概念四册正文 + 雅思词表 + 高频词共 2.4 万条，3.1MB，打包在 assets/ecdict.db。
 * 查词零网络、零延迟，中英释义 + 音标都有。
 */
object Ecdict {

    @Volatile
    private var db: SQLiteDatabase? = null

    private fun open(ctx: Context): SQLiteDatabase? {
        db?.let { if (it.isOpen) return it }
        return synchronized(this) {
            db?.let { if (it.isOpen) return it }
            val f = File(ctx.filesDir, "ecdict.db")
            if (!f.exists() || f.length() < 500_000) {
                runCatching {
                    ctx.assets.open("ecdict.db").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                }.onFailure { return null }
            }
            db = runCatching {
                SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY)
            }.getOrNull()
            db
        }
    }

    private fun norm(raw: String): String = raw.trim()
        .trim { c -> !c.isLetter() && c != '\'' && c != '\u2019' && c != '-' }
        .lowercase()

    private data class Row(val word: String, val phon: String, val trans: String)

    private fun query(d: SQLiteDatabase, w: String): Row? = runCatching {
        d.rawQuery("SELECT word, phonetic, translation FROM dict WHERE word = ? LIMIT 1", arrayOf(w))
            .use { c -> if (c.moveToFirst()) Row(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "") else null }
    }.getOrNull()

    private fun base(d: SQLiteDatabase, w: String): String? = runCatching {
        d.rawQuery("SELECT base FROM lemma WHERE form = ? LIMIT 1", arrayOf(w))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    /** 简单变形回退：books → book、studied → study、running → run */
    private fun variants(w: String): List<String> = buildList {
        if (w.endsWith("ies") && w.length > 4) add(w.dropLast(3) + "y")
        if (w.endsWith("es") && w.length > 3) add(w.dropLast(2))
        if (w.endsWith("s") && w.length > 3) add(w.dropLast(1))
        if (w.endsWith("ied") && w.length > 4) add(w.dropLast(3) + "y")
        if (w.endsWith("ed") && w.length > 3) {
            add(w.dropLast(2)); add(w.dropLast(1))
            if (w.length > 4 && w[w.length - 3] == w[w.length - 4]) add(w.dropLast(3))
        }
        if (w.endsWith("ing") && w.length > 5) {
            add(w.dropLast(3))
            if (w.length > 6 && w[w.length - 4] == w[w.length - 5]) add(w.dropLast(4))
        }
        if (w.endsWith("er") && w.length > 4) add(w.dropLast(2))
        if (w.endsWith("est") && w.length > 5) add(w.dropLast(3))
    }

    fun lookup(ctx: Context, raw: String): LookupResult? {
        val q = norm(raw)
        if (q.isEmpty()) return null
        val d = open(ctx) ?: return null
        var row = query(d, q)
        if (row == null) base(d, q)?.let { b -> row = query(d, b) }
        if (row == null) {
            for (v in variants(q)) {
                row = query(d, v)
                if (row != null) break
            }
        }
        val r = row ?: return null
        val meanings = parseMeanings(r.trans)
        return LookupResult(word = r.word, ipa = r.phon, meanings = meanings)
    }

    /** ECDICT 的 translation 一格里是多行："n. 星期日\nv. 度星期日" */
    private fun parseMeanings(trans: String): List<Pair<String, String>> {
        val lines = trans.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val clean = lines.filterNot { it.startsWith("[") || it.startsWith("《") }
        val use = (if (clean.isNotEmpty()) clean else lines).take(4)
        val posRe = Regex("^([a-zA-Z]{1,6})\\.\\s*(.+)$")
        return use.map { line ->
            val m = posRe.find(line)
            if (m != null) m.groupValues[1] + "." to m.groupValues[2].trim() else "" to line
        }
    }
}

/** 本机查词缓存（在线查到的词存起来，同一词不重复请求） */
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
        LookupResult(jo.optString("w", word), jo.optString("ipa"), ms, jo.optString("tr"))
    }.getOrNull()

    fun put(ctx: Context, r: LookupResult) {
        runCatching {
            val arr = JSONArray()
            r.meanings.forEach { (p, m) -> arr.put(JSONObject().put("p", p).put("m", m)) }
            val jo = JSONObject()
                .put("w", r.word).put("ipa", r.ipa).put("tr", r.translation).put("m", arr)
            prefs(ctx).edit().putString(r.word.lowercase(), jo.toString()).apply()
        }
    }
}

/**
 * 在线兜底词典：Free Dictionary API（dictionaryapi.dev，开源、免费、不用 key、不限量）。
 * 返回的是英英释义，离线词典查不到的生僻词再用它。
 */
object OnlineDict {

    private const val BASE = "https://api.dictionaryapi.dev/api/v2/entries/en/"

    fun lookup(word: String): LookupResult? = runCatching {
        val conn = (URL(BASE + URLEncoder.encode(word, "UTF-8")).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000
            readTimeout = 8000
            setRequestProperty("User-Agent", "xunsheng-android")
        }
        val text = try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
        val arr = JSONArray(text)
        if (arr.length() == 0) return null
        val first = arr.optJSONObject(0) ?: return null
        var ipa = first.optString("phonetic")
        if (ipa.isEmpty()) {
            val phs = first.optJSONArray("phonetics")
            if (phs != null) {
                for (i in 0 until phs.length()) {
                    val t = phs.optJSONObject(i)?.optString("text").orEmpty()
                    if (t.isNotEmpty()) { ipa = t; break }
                }
            }
        }
        val meanings = mutableListOf<Pair<String, String>>()
        val ms = first.optJSONArray("meanings")
        if (ms != null) {
            for (i in 0 until ms.length()) {
                val m = ms.optJSONObject(i) ?: continue
                val pos = m.optString("partOfSpeech")
                val defs = m.optJSONArray("definitions") ?: continue
                val list = buildList {
                    for (j in 0 until minOf(2, defs.length())) {
                        defs.optJSONObject(j)?.optString("definition")?.let { if (it.isNotEmpty()) add(it) }
                    }
                }
                if (list.isNotEmpty()) meanings.add(pos to list.joinToString("；"))
                if (meanings.size >= 3) break
            }
        }
        if (meanings.isEmpty()) return null
        LookupResult(word = first.optString("word", word), ipa = ipa, meanings = meanings)
    }.getOrNull()
}