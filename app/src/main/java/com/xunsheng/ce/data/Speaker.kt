package com.xunsheng.ce.data

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 单词 / 例句 / 整章发音。
 *
 * - 单词：有道词典真人录音（最自然，48kHz）
 * - 例句：
 *     ① 「我的」里填了百度语音 API Key / Secret Key → 走百度「短文本在线合成」（国内直连，几乎不延迟），
 *        合成结果按句子缓存在本机，同一句第二次点直接读本地文件不扣额度；失败自动退回下面的预生成音频。
 *     ② 没填（或百度失败）→ 预先生成的神经音色整句音频（GitHub），再不行退回百度网页合成接口兜底。
 * - 整章朗读：参考项目提供的整章 mp3，单词和例句连着读，音源就是原项目那套
 *
 * 不调用系统 TTS。
 */
class Speaker(context: Context) {

    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null

    /** true = 英音，false = 美音（默认美音）。用 Compose 状态，切换时界面标签才会跟着变 */
    var uk: Boolean by mutableStateOf(false)

    /** 界面提示：百度合成中 / 失败原因（null = 不显示） */
    var status: String? by mutableStateOf(null)

    /** 每次新的播放请求 +1；异步合成回来时对不上号就丢掉，防止连点后旧的音频突然插播 */
    private val reqSeq = AtomicInteger(0)

    /* ---------- 百度语音合成的本地缓存 ---------- */
    private val ttsDir: File = File(app.cacheDir, "baidu_tts").apply { mkdirs() }
    private val ttsPool = Executors.newSingleThreadExecutor()

    private fun sha(s: String): String = MessageDigest.getInstance("SHA-256")
        .digest(s.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
        .substring(0, 24)

    private fun ttsFile(text: String, per: Int) = File(ttsDir, sha("$per|$text") + ".mp3")

    /* ---------- 例句音频的本地预缓存（没用百度语音时） ----------
     * 例句音频挂在 GitHub 上，手机直连通常要 1–3 秒才起播。
     * 所以词条一出现在屏幕上就在后台把它的例句拉进 cacheDir，点「🔊 例句」时直接播本地文件，零等待。
     * 依次试 raw.githubusercontent → jsDelivr → GitHub Pages，单个地址连接超时 3.5 秒就换下一个。 */

    private val sentDir: File = File(app.cacheDir, "sent").apply { mkdirs() }
    private val sentPool = Executors.newFixedThreadPool(2)
    private val sentInflight: MutableSet<Int> = Collections.synchronizedSet(HashSet())

    private fun sentFile(si: Int) = File(sentDir, "$si.mp3")

    private fun sentCached(si: Int): File? {
        val f = sentFile(si)
        return if (f.length() > 1200) f else null
    }

    private fun sentUrls(si: Int) = listOf(
        "https://raw.githubusercontent.com/okay2333/xunsheng-audio/master/s/$si.mp3",
        "https://cdn.jsdelivr.net/gh/okay2333/xunsheng-audio@master/s/$si.mp3",
        "https://okay2333.github.io/xunsheng-audio/s/$si.mp3"
    )

    /** 后台预取例句音频；已缓存或正在下载就跳过。填了百度 key 的不预取（省额度，点了才合成） */
    fun prefetch(si: Int) {
        if (BaiduConfig.ttsReady(app)) return
        if (si <= 0 || sentCached(si) != null) return
        if (!sentInflight.add(si)) return
        sentPool.execute {
            try {
                for (u in sentUrls(si)) {
                    if (fetchTo(u, sentFile(si))) return@execute
                }
            } catch (_: Throwable) {
            } finally {
                sentInflight.remove(si)
            }
        }
    }

    private fun fetchTo(url: String, dst: File): Boolean = runCatching {
        val tmp = File(dst.parentFile, dst.name + ".part")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 8000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching false
            conn.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        } finally {
            conn.disconnect()
        }
        if (tmp.length() <= 1200) {
            tmp.delete()
            return false
        }
        dst.delete()
        tmp.renameTo(dst)
    }.getOrDefault(false)

    /** 整章朗读是否在放（给界面显示按钮状态） */
    var chapterPlaying: Boolean = false
        private set

    private fun attr(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** 依次尝试多个地址，前一个失败就换下一个 */
    private fun playChain(urls: List<String>) {
        if (urls.isEmpty()) return
        play(urls.first(), onFail = { playChain(urls.drop(1)) })
    }

    fun stop() {
        reqSeq.incrementAndGet()
        handler.removeCallbacksAndMessages(null)
        runCatching { mp?.release() }
        mp = null
        chapterPlaying = false
    }

    private fun play(url: String, onFail: () -> Unit, markChapter: Boolean = false) {
        stop()
        runCatching {
            val p = MediaPlayer()
            p.setAudioAttributes(attr())
            p.setDataSource(url)
            p.setOnPreparedListener {
                mp = it
                chapterPlaying = markChapter
                it.start()
            }
            p.setOnCompletionListener {
                chapterPlaying = false
            }
            p.setOnErrorListener { _, _, _ ->
                runCatching { p.release() }
                mp = null
                chapterPlaying = false
                onFail()
                true
            }
            p.prepareAsync()
        }.onFailure { onFail() }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun youdao(text: String) =
        "https://dict.youdao.com/dictvoice?type=${if (uk) 1 else 2}&audio=${enc(text)}"

    private fun synth(text: String) =
        "https://fanyi.baidu.com/gettts?lan=${if (uk) "uk" else "en"}&spd=3&source=web&text=${enc(text)}"

    /** 读单词：真人录音，失败回落合成音 */
    fun word(text: String) {
        if (text.isBlank()) return
        status = null
        play(youdao(text), onFail = { play(synth(text), onFail = {}) })
    }

    private fun fallbackUrls(text: String, si: Int) = buildList {
        if (si > 0) addAll(sentUrls(si))
        add(synth(text))
    }

    /**
     * 读例句：
     *  - 填了百度语音 key：本地百度缓存 → 百度短文本合成（合成中显示提示）→ 失败退回预生成音频
     *  - 没填：预生成神经音色整句音频 → 百度网页合成兜底
     */
    fun sentence(text: String, si: Int = 0) {
        if (text.isBlank()) return
        if (BaiduConfig.ttsReady(app)) {
            baiduSentence(text, si)
            return
        }
        status = null
        // 预取好了就播本地文件，点了立刻出声
        val local = if (si > 0) sentCached(si) else null
        if (local != null) {
            play(local.absolutePath, onFail = {
                local.delete()
                playChain(fallbackUrls(text, si))
            })
            return
        }
        if (si > 0) prefetch(si)
        playChain(fallbackUrls(text, si))
    }

    private fun baiduSentence(text: String, si: Int) {
        val per = BaiduConfig.per(app)
        val f = ttsFile(text, per)
        // ① 之前合成过：直接读本地
        if (f.length() > 1200) {
            status = null
            play(f.absolutePath, onFail = {
                f.delete()
                status = "百度语音文件损坏，已切备用音源"
                playChain(fallbackUrls(text, si))
            })
            return
        }
        // ② 超过单次上限（1024 GBK 字节）就不送百度了
        if (text.toByteArray(Charsets.UTF_8).size > 1000) {
            status = null
            playChain(fallbackUrls(text, si))
            return
        }
        // ③ 在线合成：先停掉正在播的，再在后台线程请求
        stop()
        val my = reqSeq.incrementAndGet()
        status = "百度语音合成中…"
        ttsPool.execute {
            val r = runCatching { BaiduApi.tts(app, text, per) }
            handler.post {
                if (reqSeq.get() != my) return@post   // 期间又点了别的，作废
                r.onSuccess { bytes ->
                    val tmp = File(ttsDir, f.name + ".part")
                    val ok = runCatching {
                        tmp.writeBytes(bytes)
                        if (tmp.length() <= 1200) return@runCatching false
                        f.delete()
                        if (!tmp.renameTo(f)) { tmp.writeBytes(bytes); f.delete(); tmp.renameTo(f) } else true
                    }.getOrDefault(false)
                    if (ok) {
                        status = null
                        play(f.absolutePath, onFail = {
                            f.delete()
                            status = "百度语音播放失败，已切备用音源"
                            playChain(fallbackUrls(text, si))
                        })
                    } else {
                        status = "百度语音返回异常，已切备用音源"
                        playChain(fallbackUrls(text, si))
                    }
                }.onFailure { e ->
                    status = "百度语音失败：${e.message ?: "网络错误"}，已切备用音源"
                    playChain(fallbackUrls(text, si))
                }
            }
        }
    }

    /** 整章朗读：原项目的整章录音，单词 + 例句一路读下来 */
    fun chapter(topic: String) {
        status = null
        play(DataRepository.chapterUrl(topic), onFail = {}, markChapter = true)
    }

    fun release() {
        stop()
        runCatching { sentPool.shutdownNow() }
        runCatching { ttsPool.shutdownNow() }
    }
}