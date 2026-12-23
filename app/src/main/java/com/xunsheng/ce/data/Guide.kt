package com.xunsheng.ce.data

import android.content.Context
import org.json.JSONObject

/**
 * 「自学导读」数据（assets/guide2.json，新概念英语第二册 96 课）
 *  - 每课 1~4 个板块：课文详注 note / 语法 grammar / 词汇学习 words / 练习答案 key
 *  - 块类型：h 小标题、p 正文、ex 例句对（英+中）、tbl 表格
 * 注：该 JSON 为本地录入数据，不随公开仓库分发；若 asset 缺失则返回空列表，界面给出提示。
 */
object GuideRepository {

    data class Block(
        val t: String,
        val x: String = "",
        val en: String = "",
        val zh: String = "",
        val head: List<String> = emptyList(),
        val rows: List<List<String>> = emptyList(),
        val cap: String = ""
    )

    data class Section(val k: String, val name: String, val en: String, val blocks: List<Block>)

    data class Lesson(val id: Int, val en: String, val zh: String, val sections: List<Section>)

    const val TOTAL = 96

    @Volatile
    private var cache: List<Lesson>? = null

    fun lessons(ctx: Context): List<Lesson> = cache ?: synchronized(this) {
        cache ?: runCatching { load(ctx) }.getOrDefault(emptyList()).also { cache = it }
    }

    fun lesson(ctx: Context, id: Int): Lesson? = lessons(ctx).firstOrNull { it.id == id }

    /** 已加载过就直接同步取（用于界面重建时首帧就恢复滚动位置） */
    fun peek(ctx: Context, id: Int): Lesson? = cache?.firstOrNull { it.id == id }

    private fun arr(a: org.json.JSONArray): List<String> = List(a.length()) { a.getString(it) }

    private fun load(ctx: Context): List<Lesson> {
        val txt = ctx.assets.open("guide2.json").bufferedReader().use { it.readText() }
        val root = JSONObject(txt)
        val la = root.getJSONArray("lessons")
        val out = ArrayList<Lesson>(la.length())
        for (i in 0 until la.length()) {
            val o = la.getJSONObject(i)
            val sa = o.getJSONArray("sections")
            val secs = ArrayList<Section>(sa.length())
            for (j in 0 until sa.length()) {
                val so = sa.getJSONObject(j)
                val ba = so.getJSONArray("blocks")
                val bl = ArrayList<Block>(ba.length())
                for (k in 0 until ba.length()) {
                    val b = ba.getJSONObject(k)
                    when (val t = b.optString("t")) {
                        "tbl" -> {
                            val ra = b.getJSONArray("rows")
                            val rows = List(ra.length()) { r -> arr(ra.getJSONArray(r)) }
                            bl.add(Block(t = t, head = arr(b.getJSONArray("head")), rows = rows, cap = b.optString("cap")))
                        }
                        "ex" -> bl.add(Block(t = t, en = b.optString("en"), zh = b.optString("zh")))
                        else -> bl.add(Block(t = t, x = b.optString("x")))
                    }
                }
                secs.add(Section(so.optString("k"), so.optString("name"), so.optString("en"), bl))
            }
            out.add(Lesson(o.getInt("id"), o.optString("en"), o.optString("zh"), secs))
        }
        return out
    }
}