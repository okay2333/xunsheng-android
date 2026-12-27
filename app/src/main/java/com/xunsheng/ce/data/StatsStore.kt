package com.xunsheng.ce.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 收听统计：只存在本机 SharedPreferences，不联网、不上传。
 *
 * 记账口径：
 *  - 时长：音频真正在播放时每满 1 秒 +1；倍速播放按真实时钟算，不折算。
 *  - 次数：连续播放满 5 秒记 1 次，10 分钟内不重复计。
 *  - 存储：按「册-课」保存，key = "2-15"。一/三/四册只能手工填。
 */
class StatsStore(context: Context) {

    private val sp = context.getSharedPreferences("nce_stats", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)

    var data: StatsData by mutableStateOf(load())
        private set

    private var lastCountAt = 0L
    private var lastFamCountAt = 0L
    private var secSinceSave = 0

    private fun load(): StatsData {
        val raw = runCatching {
            sp.getString("data", null)?.let { json.decodeFromString<StatsData>(it) }
        }.getOrNull() ?: StatsData()
        return migrate(raw)
    }

    /** 早期版本把课号直接当 key（"15"），统一补成 "2-15" */
    private fun migrate(d: StatsData): StatsData {
        var changed = false
        val fixed = LinkedHashMap<String, LessonStat>()
        d.lessons.forEach { (k, v) ->
            val nk = if (k.contains("-")) k else "2-$k"
            if (nk != k) changed = true
            fixed[nk] = (fixed[nk] ?: LessonStat()).let {
                LessonStat(it.sec + v.sec, it.count + v.count)
            }
        }
        return if (changed) d.copy(lessons = fixed).also { persist(it) } else d
    }

    private fun persist(d: StatsData) {
        sp.edit().putString("data", json.encodeToString(StatsData.serializer(), d)).apply()
    }

    fun today(): String = dayFmt.format(Date())

    fun lessonStat(book: Int, index: Int): LessonStat =
        data.lessons[statKey(book, index)] ?: LessonStat()

    /** 播放中每秒调用 */
    fun addSecond(book: Int, index: Int) {
        val k = statKey(book, index)
        val today = today()
        val ls = data.lessons[k] ?: LessonStat()
        val ds = data.days[today] ?: DayStat()
        data = data.copy(
            lessons = data.lessons + (k to ls.copy(sec = ls.sec + 1)),
            days = data.days + (today to ds.copy(sec = ds.sec + 1))
        )
        // 以前只在记次数 / 退出时落盘，被杀进程会丢掉最后一截；现在每 20 秒存一次
        if (++secSinceSave >= 20) {
            secSinceSave = 0
            persist(data)
        }
    }

    /** 连续播放满 5 秒调用一次 */
    fun addCount(book: Int, index: Int) {
        val now = System.currentTimeMillis()
        if (now - lastCountAt < 10 * 60 * 1000L) return
        lastCountAt = now
        val k = statKey(book, index)
        val today = today()
        val ls = data.lessons[k] ?: LessonStat()
        val ds = data.days[today] ?: DayStat()
        data = data.copy(
            lessons = data.lessons + (k to ls.copy(count = ls.count + 1)),
            days = data.days + (today to ds.copy(count = ds.count + 1))
        )
        flush()
    }

    /* ---------- 精听（走遍美国）：key = "集-幕" ---------- */

    private fun famKey(ep: Int, act: Int) = "$ep-$act"

    fun famStat(ep: Int, act: Int): LessonStat = data.fam[famKey(ep, act)] ?: LessonStat()

    /** 精听播放中每秒调用（由播放服务记账，锁屏也照记） */
    fun addFamSecond(ep: Int, act: Int) {
        val k = famKey(ep, act)
        val today = today()
        val ls = data.fam[k] ?: LessonStat()
        val ds = data.days[today] ?: DayStat()
        data = data.copy(
            fam = data.fam + (k to ls.copy(sec = ls.sec + 1)),
            days = data.days + (today to ds.copy(sec = ds.sec + 1))
        )
        if (++secSinceSave >= 20) {
            secSinceSave = 0
            persist(data)
        }
    }

    fun addFamCount(ep: Int, act: Int) {
        val now = System.currentTimeMillis()
        if (now - lastFamCountAt < 10 * 60 * 1000L) return
        lastFamCountAt = now
        val k = famKey(ep, act)
        val today = today()
        val ls = data.fam[k] ?: LessonStat()
        val ds = data.days[today] ?: DayStat()
        data = data.copy(
            fam = data.fam + (k to ls.copy(count = ls.count + 1)),
            days = data.days + (today to ds.copy(count = ds.count + 1))
        )
        flush()
    }

    fun famSec(): Long = data.fam.values.sumOf { it.sec }
    fun famCount(): Int = data.fam.values.sumOf { it.count }

    fun flush() = persist(data)

    /** 手动改某一课的时长（分 + 秒）与次数；今日数据同步增减 */
    fun setLesson(book: Int, index: Int, minutes: Int, seconds: Int, count: Int) {
        val k = statKey(book, index)
        val old = lessonStat(book, index)
        val newSec = minutes.coerceAtLeast(0) * 60L + seconds.coerceIn(0, 59)
        val newCount = count.coerceAtLeast(0)
        val today = today()
        val ds = data.days[today] ?: DayStat()
        data = data.copy(
            lessons = data.lessons + (k to LessonStat(newSec, newCount)),
            days = data.days + (today to DayStat(
                sec = (ds.sec + (newSec - old.sec)).coerceAtLeast(0),
                count = (ds.count + (newCount - old.count)).coerceAtLeast(0)
            ))
        )
        flush()
    }

    fun setGoal(minutes: Int) {
        data = data.copy(goal = minutes.coerceIn(5, 600))
        flush()
    }

    fun clearAll() {
        data = StatsData(goal = data.goal)
        flush()
    }

    /* ---------- 汇总 ---------- */

    fun bookSec(book: Int): Long =
        data.lessons.entries.sumOf { (k, v) -> if (parseStatKey(k)?.first == book) v.sec else 0L }

    fun bookCount(book: Int): Int =
        data.lessons.entries.sumOf { (k, v) -> if (parseStatKey(k)?.first == book) v.count else 0 }

    fun totalSec(): Long = data.lessons.values.sumOf { it.sec } + data.fam.values.sumOf { it.sec }
    fun totalCount(): Int = data.lessons.values.sumOf { it.count } + data.fam.values.sumOf { it.count }

    private fun weekStart(): java.util.Calendar {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val dow = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 // 周一 = 0
        cal.add(java.util.Calendar.DAY_OF_MONTH, -dow)
        return cal
    }

    fun weekSec(): Long {
        val cal = weekStart()
        var sum = 0L
        for (i in 0..6) {
            sum += data.days[dayFmt.format(cal.time)]?.sec ?: 0L
            cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        return sum
    }

    fun weekCount(): Int {
        val cal = weekStart()
        var sum = 0
        for (i in 0..6) {
            sum += data.days[dayFmt.format(cal.time)]?.count ?: 0
            cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        return sum
    }

    fun streak(): Int {
        var n = 0
        val cal = java.util.Calendar.getInstance()
        for (i in 0..400) {
            val sec = data.days[dayFmt.format(cal.time)]?.sec ?: 0
            if (sec > 60) n++ else if (i > 0) break
            cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
        }
        return n
    }

    /* ---------- 备份：导出 / 导入整份 JSON ---------- */

    fun exportJson(): String = json.encodeToString(StatsData.serializer(), data)

    fun importJson(text: String): Boolean = runCatching {
        val d = json.decodeFromString<StatsData>(text.trim())
        data = migrate(d)
        flush()
        true
    }.getOrDefault(false)
}
