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
import java.util.Collections
import java.util.concurrent.Executors

/**
 * 单词 / 例句 / 整章发音。
 *
 * - 单词：有道词典真人录音（最自然，48kHz）
 * - 例句：整句合成音（有道的真人接口不接整句，会直接 500）
 * - 整章朗读：参考项目提供的整章 mp3，单词和例句连着读，音源就是原项目那套
 *
 * 全部在线，不再调用系统 TTS。
 */
class Speaker(context: Context) {

    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null

    /** true = 英音，false = 美音（默认美音）。用 Compose 状态，切换时界面标签才会跟着变 */
    var uk: Boolean by mutableStateOf(false)

    /* ---------- 例句音频的本地预缓存 ----------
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

    /** 后台预取例句音频；已缓存或正在下载就跳过 */
    fun prefetch(si: Int) {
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
        play(youdao(text), onFail = { play(synth(text), onFail = {}) })
    }

    /**
     * 读例句：优先播预先合成好的神经音色整句音频（真人质感，和单词同一套听感），
     * 拿不到再退回百度整句合成，保证一定有声。
     */
    fun sentence(text: String, si: Int = 0) {
        if (text.isBlank()) return
        // 预取好了就播本地文件，点了立刻出声
        val local = if (si > 0) sentCached(si) else null
        if (local != null) {
            play(local.absolutePath, onFail = {
                local.delete()
                playChain(buildList {
                    if (si > 0) addAll(sentUrls(si))
                    add(synth(text))
                })
            })
            return
        }
        if (si > 0) prefetch(si)
        val urls = buildList {
            if (si > 0) addAll(sentUrls(si))
            add(synth(text))
        }
        playChain(urls)
    }

    /** 整章朗读：原项目的整章录音，单词 + 例句一路读下来 */
    fun chapter(topic: String) {
        play(DataRepository.chapterUrl(topic), onFail = {}, markChapter = true)
    }

    fun release() {
        stop()
        runCatching { sentPool.shutdownNow() }
    }
}