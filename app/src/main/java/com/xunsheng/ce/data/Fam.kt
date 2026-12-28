package com.xunsheng.ce.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.coroutines.coroutineContext

/* ---------------- 走遍美国：数据模型 ---------------- */

@Serializable
data class FamLine(
    /** 句首（毫秒） */
    val s: Long = 0L,
    /** 句尾（毫秒） */
    val e: Long = 0L,
    val en: String = "",
    val zh: String = "",
    /** 这句话的说话人（剧本角色名，可能为空） */
    val sp: String = ""
)

@Serializable
data class FamAct(
    /** 幕号 1..3 */
    val act: Int = 1,
    /** 音频文件名，如 u0101.mp3 */
    val f: String = "",
    /** 时长（秒），来自音频文件 */
    val dur: Double = 0.0,
    val lines: List<FamLine> = emptyList()
)

@Serializable
data class FamEpisode(
    val id: Int = 0,
    val en: String = "",
    val zh: String = "",
    val acts: List<FamAct> = emptyList()
)

@Serializable
data class FamLib(
    val v: Int = 1,
    val title: String = "",
    val episodes: List<FamEpisode> = emptyList()
)

object FamRepo {
    /** 音频镜像：jsDelivr → GitHub Pages → raw.githubusercontent（都可用时优先 CDN） */
    private const val CDN = "https://cdn.jsdelivr.net/gh/cookier/family-album-usa-audio@main/audio/"
    private const val PAGES = "https://cookier.github.io/family-album-usa-audio/audio/"
    private const val RAW = "https://raw.githubusercontent.com/cookier/family-album-usa-audio/main/audio/"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile
    private var cache: FamLib? = null

    fun lib(ctx: Context): FamLib = cache ?: synchronized(this) {
        cache ?: json.decodeFromString<FamLib>(
            ctx.assets.open("fam.json").bufferedReader().use { it.readText() }
        ).also { cache = it }
    }

    fun urls(f: String): List<String> = listOf(CDN + f, PAGES + f, RAW + f)

    fun dir(ctx: Context): File = File(ctx.filesDir, "fam").apply { mkdirs() }
    fun file(ctx: Context, f: String): File = File(dir(ctx), f)
    fun part(ctx: Context, f: String): File = File(dir(ctx), "$f.part")
    fun meta(ctx: Context, f: String): File = File(dir(ctx), "$f.len")

    /** 本地是否已有完整音频（长度和 Content-Length 对得上） */
    fun isDone(ctx: Context, f: String): Boolean {
        val x = file(ctx, f)
        if (x.length() <= 8192) return false
        val m = meta(ctx, f)
        val want = if (m.exists()) runCatching { m.readText().trim().toLong() }.getOrDefault(-1L) else -1L
        return want <= 0 || x.length() == want
    }

    fun drop(ctx: Context, f: String) {
        runCatching {
            file(ctx, f).delete(); meta(ctx, f).delete(); part(ctx, f).delete()
        }
    }

    fun actTitle(ep: FamEpisode, act: FamAct): String =
        "EP ${"%02d".format(ep.id)} · Act ${roman(act.act)} · ${ep.en}"

    fun roman(n: Int): String = when (n) {
        1 -> "I"; 2 -> "II"; 3 -> "III"; 4 -> "IV"; else -> "$n"
    }
}

/* ---------------- 精听进度（纯本地） ---------------- */

object FamProgress {
    private fun sp(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("fam_progress", Context.MODE_PRIVATE)

    fun last(ctx: Context): Triple<Int, Int, Int>? {
        val p = sp(ctx)
        val ep = p.getInt("last_ep", -1)
        if (ep < 0) return null
        return Triple(ep, p.getInt("last_act", 0), p.getInt("last_line", 0))
    }

    fun setLast(ctx: Context, ep: Int, actIdx: Int, line: Int) {
        sp(ctx).edit()
            .putInt("last_ep", ep).putInt("last_act", actIdx).putInt("last_line", line).apply()
    }

    fun pos(ctx: Context, ep: Int, act: Int): Int = sp(ctx).getInt("pos_$ep-$act", 0)

    fun setPos(ctx: Context, ep: Int, act: Int, line: Int) {
        sp(ctx).edit().putInt("pos_$ep-$act", line).apply()
    }

    private fun key(ep: Int, act: Int) = "d_$ep-$act"

    /** 每一句是否「听懂了」的位图 */
    fun bits(ctx: Context, ep: Int, act: Int, n: Int): BooleanArray {
        val s = sp(ctx).getString(key(ep, act), null) ?: ""
        return BooleanArray(n) { i -> i < s.length && s[i] == '1' }
    }

    private fun save(ctx: Context, ep: Int, act: Int, b: BooleanArray) {
        sp(ctx).edit().putString(key(ep, act), b.joinToString("") { if (it) "1" else "0" }).apply()
    }

    fun toggle(ctx: Context, ep: Int, act: Int, idx: Int, n: Int): Boolean {
        val b = bits(ctx, ep, act, n)
        if (idx !in b.indices) return false
        b[idx] = !b[idx]
        save(ctx, ep, act, b)
        return b[idx]
    }

    fun markDone(ctx: Context, ep: Int, act: Int, idx: Int, n: Int) {
        val b = bits(ctx, ep, act, n)
        if (idx !in b.indices || b[idx]) return
        b[idx] = true
        save(ctx, ep, act, b)
    }

    fun doneCount(ctx: Context, ep: Int, act: Int, n: Int): Int = bits(ctx, ep, act, n).count { it }

    fun totalDone(ctx: Context, lib: FamLib): Int = lib.episodes.sumOf { e ->
        e.acts.sumOf { a -> doneCount(ctx, e.id, a.act, a.lines.size) }
    }

    fun totalLines(lib: FamLib): Int = lib.episodes.sumOf { e -> e.acts.sumOf { it.lines.size } }

    /** 精听完的幕数（一幕里 90% 以上的句子都打勾算过） */
    fun actsDone(ctx: Context, lib: FamLib): Int = lib.episodes.sumOf { e ->
        e.acts.count { a -> a.lines.isNotEmpty() && doneCount(ctx, e.id, a.act, a.lines.size) * 10 >= a.lines.size * 9 }
    }
}

/* ---------------- 离线下载：按集下载，支持暂停 / 继续 / 断点续传 ---------------- */

data class FamDlState(
    /** 0 未下载 1 下载中 2 已暂停 3 已完成 4 失败 */
    val status: Int = 0,
    val got: Long = 0L,
    val total: Long = 0L,
    val msg: String = ""
)

object FamDownloads {
    const val IDLE = 0
    const val RUNNING = 1
    const val PAUSED = 2
    const val DONE = 3
    const val ERROR = 4

    /** key = 音频文件名 */
    val states = mutableStateMapOf<String, FamDlState>()

    var allRunning by mutableStateOf(false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val paused = ConcurrentHashMap.newKeySet<String>()
    private val autoSet = ConcurrentHashMap.newKeySet<String>()

    /** 启动时把本地已有的文件标成已完成 */
    fun sync(ctx: Context, lib: FamLib) {
        lib.episodes.forEach { e ->
            e.acts.forEach { a ->
                val cur = states[a.f]
                if (FamRepo.isDone(ctx, a.f)) {
                    states[a.f] = FamDlState(DONE)
                } else if (cur == null) {
                    states[a.f] = FamDlState(if (paused.contains(a.f)) PAUSED else IDLE)
                }
            }
        }
    }

    private fun stateOf(ctx: Context, f: String): FamDlState {
        states[f]?.let { if (it.status != IDLE || !FamRepo.isDone(ctx, f)) return it }
        return if (FamRepo.isDone(ctx, f)) FamDlState(DONE) else FamDlState(IDLE)
    }

    fun toggleEpisode(ctx: Context, lib: FamLib, ep: FamEpisode) {
        val key = "e${ep.id}"
        val cur = jobs[key]
        if (cur != null && cur.isActive) {
            cur.cancel()
            jobs.remove(key)
            markPaused(ep.acts.map { it.f })
            return
        }
        if (allRunning) return
        ep.acts.forEach { paused.remove(it.f) }
        val job = scope.launch {
            for (a in ep.acts) {
                val f = a.f
                if (FamRepo.isDone(ctx, f)) {
                    states[f] = FamDlState(DONE)
                    continue
                }
                if (autoSet.contains(f)) continue   // 正在被「打开自动缓存」下载，别重复写同一个文件
                if (!downloadFile(ctx, f)) break
            }
        }
        jobs[key] = job
        job.invokeOnCompletion { jobs.remove(key, job) }
    }

    fun toggleAll(ctx: Context, lib: FamLib) {
        val key = "all"
        val cur = jobs[key]
        if (cur != null && cur.isActive) {
            cur.cancel()
            jobs.remove(key)
            allRunning = false
            markPaused(lib.episodes.flatMap { e -> e.acts.map { it.f } })
            return
        }
        jobs.keys.filter { it != "all" }.forEach { k ->
            jobs[k]?.cancel()
            jobs.remove(k)
        }
        paused.clear()
        allRunning = true
        val job = scope.launch {
            try {
                for (e in lib.episodes) for (a in e.acts) {
                    val f = a.f
                    if (FamRepo.isDone(ctx, f)) {
                        states[f] = FamDlState(DONE)
                        continue
                    }
                    if (autoSet.contains(f)) continue
                    downloadFile(ctx, f)
                }
            } finally {
                allRunning = false
            }
        }
        jobs[key] = job
        job.invokeOnCompletion { jobs.remove(key, job) }
    }

    /** 打开某一幕时后台顺手缓存（用户手动暂停过的不自动下） */
    fun autoCache(ctx: Context, f: String) {
        if (FamRepo.isDone(ctx, f)) return
        if (allRunning || paused.contains(f)) return
        if (states[f]?.status == RUNNING) return
        if (!autoSet.add(f)) return
        scope.launch {
            try {
                if (!FamRepo.isDone(ctx, f)) downloadFile(ctx, f)
            } finally {
                autoSet.remove(f)
            }
        }
    }

    private fun markPaused(files: List<String>) {
        files.forEach { f ->
            if (states[f]?.status == RUNNING) states[f] = FamDlState(PAUSED, states[f]?.got ?: 0L, states[f]?.total ?: 0L)
            paused.add(f)
        }
    }

    private suspend fun downloadFile(ctx: Context, f: String): Boolean {
        if (FamRepo.isDone(ctx, f)) {
            states[f] = FamDlState(DONE)
            return true
        }
        val part = FamRepo.part(ctx, f)
        val dst = FamRepo.file(ctx, f)
        var lastErr = ""
        for (url in FamRepo.urls(f)) {
            if (paused.contains(f)) return false
            var conn: HttpURLConnection? = null
            try {
                var have = if (part.exists()) part.length() else 0L
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 25000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                    if (have > 0) setRequestProperty("Range", "bytes=$have-")
                }
                val code = conn.responseCode
                if (code == 416) { // 本地残留比远端还大，丢掉重来
                    part.delete(); conn.disconnect(); continue
                }
                if (code !in 200..299) {
                    lastErr = "HTTP $code"
                    conn.disconnect(); conn = null
                    continue
                }
                if (code == 200 && have > 0) { // 服务器不支持 Range，只能从头下
                    part.delete(); have = 0L
                }
                val total = if (code == 206) have + conn.contentLengthLong else conn.contentLengthLong
                states[f] = FamDlState(RUNNING, have, total.coerceAtLeast(0L), url)
                conn.inputStream.use { input ->
                    FileOutputStream(part, true).use { out ->
                        val buf = ByteArray(32 * 1024)
                        var got = have
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            got += n
                            states[f] = FamDlState(RUNNING, got, if (total > 0) total else got, url)
                        }
                    }
                }
                conn.disconnect(); conn = null
                val len = part.length()
                if (len <= 8192 || (total > 0 && len != total)) {
                    lastErr = "长度不完整"
                    part.delete()
                    continue
                }
                dst.delete()
                if (!part.renameTo(dst)) { lastErr = "写入失败"; continue }
                if (total > 0) runCatching { FamRepo.meta(ctx, f).writeText(total.toString()) }
                states[f] = FamDlState(DONE, len, len)
                paused.remove(f)
                return true
            } catch (ce: CancellationException) {
                conn?.disconnect()
                throw ce
            } catch (e: Exception) {
                conn?.disconnect()
                lastErr = e.message ?: "网络错误"
            }
        }
        states[f] = FamDlState(ERROR, if (part.exists()) part.length() else 0L, 0L, lastErr.ifEmpty { "下载失败" })
        return false
    }
}