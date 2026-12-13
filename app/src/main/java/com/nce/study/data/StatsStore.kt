package com.nce.study.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 收听统计：只存在本机 SharedPreferences，不联网。
 * 计时口径：只有音频真正在播放时每秒 +1；次数口径：连续播放满 5 秒计 1 次，10 分钟内不重复。
 */
class StatsStore(context: Context) {

    private val sp = context.getSharedPreferences("nce_stats", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)

    var data: StatsData by mutableStateOf(load())
        private set

    private var lastCountAt = 0L

    private fun load(): StatsData = runCatching {
        sp.getString("data", null)?.let { json.decodeFromString<StatsData>(it) }
    }.getOrNull() ?: StatsData()

    private fun persist(d: StatsData) {
        sp.edit().putString("data", json.encodeToString(StatsData.serializer(), d)).apply()
    }

    fun today(): String = dayFmt.format(Date())

    fun lessonStat(index: Int): LessonStat = data.lessons[index.toString()] ?: LessonStat()

    /** 播放中每秒调用 */
    fun addSecond(index: Int) {
        val k = index.toString()
        val today = today()
        val ls = (data.lessons[k] ?: LessonStat())
        val ds = (data.days[today] ?: DayStat())
        data = data.copy(
            lessons = data.lessons + (k to ls.copy(sec = ls.sec + 1)),
            days = data.days + (today to ds.copy(sec = ds.sec + 1))
        )
    }

    /** 连续播放满 5 秒调用一次 */
    fun addCount(index: Int) {
        val now = System.currentTimeMillis()
        if (now - lastCountAt < 10 * 60 * 1000L) return
        lastCountAt = now
        val k = index.toString()
        val today = today()
        val ls = (data.lessons[k] ?: LessonStat())
        val ds = (data.days[today] ?: DayStat())
        data = data.copy(
            lessons = data.lessons + (k to ls.copy(count = ls.count + 1)),
            days = data.days + (today to ds.copy(count = ds.count + 1))
        )
        flush()
    }

    fun flush() = persist(data)

    /** 手动修改某一课的时长与次数 */
    fun setLesson(index: Int, minutes: Int, count: Int) {
        val k = index.toString()
        val old = lessonStat(index)
        val newSec = minutes.coerceAtLeast(0) * 60L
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

    fun totalSec(): Long = data.lessons.values.sumOf { it.sec }
    fun totalCount(): Int = data.lessons.values.sumOf { it.count }

    fun weekSec(): Long {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val dow = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 // 周一=0
        cal.add(java.util.Calendar.DAY_OF_MONTH, -dow)
        var sum = 0L
        for (i in 0..6) {
            val key = dayFmt.format(cal.time)
            sum += data.days[key]?.sec ?: 0L
            cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        return sum
    }

    fun weekCount(): Int {
        val cal = java.util.Calendar.getInstance()
        val dow = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
        cal.add(java.util.Calendar.DAY_OF_MONTH, -dow)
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
            val key = dayFmt.format(cal.time)
            val sec = data.days[key]?.sec ?: 0
            if (sec > 60) n++ else if (i > 0) break
            cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
        }
        return n
    }
}