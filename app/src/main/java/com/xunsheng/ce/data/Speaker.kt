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
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 单词 / 例句 / 整章发音。
 *
 * - 单词：有道词典真人录音（最自然，48kHz）
 * - 例句：只走百度「短文本在线合成」。填了 API Key / Secret Key 才能出声，
 *        合成结果按句子缓存在本机，同一句第二次点直接读本地文件，不再扣额度。
 * - 整章朗读：参考项目提供的整章 mp3，单词和例句连着读，音源就是原项目那套
 *
 * 不再使用预生成的音频、也不调用系统 TTS。
 */
class Speaker(context: Context) {

    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null

    /** true = 英音，false = 美音（默认美音）。用 Compose 状态，切换时界面标签才会跟着变 */
    var uk: Boolean by mutableStateOf(false)

    /** 界面提示：合成中 / 失败原因（null = 不显示） */
    var status: String? by mutableStateOf(null)

    /** 每次新的播放请求 +1；异步合成回来时对不上号就丢掉，防止连点后旧的音频突然插播 */
    private val reqSeq = AtomicInteger(0)

    /* ---------- 百度语音合成的本地缓存（一句一个文件，按音色 + 文本哈希） ---------- */
    private val ttsDir: File = File(app.cacheDir, "baidu_tts").apply { mkdirs() }
    private val ttsPool = Executors.newSingleThreadExecutor()

    private fun sha(s: String): String = MessageDigest.getInstance("SHA-256")
        .digest(s.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
        .substring(0, 24)

    private fun ttsFile(text: String, per: Int) = File(ttsDir, sha("$per|$text") + ".mp3")

    /** 整章朗读是否在放（给界面显示按钮状态） */
    var chapterPlaying: Boolean = false
        private set

    private fun attr(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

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
            p.setOnCompletionListener { chapterPlaying = false }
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

    private fun playFile(file: File, onFail: () -> Unit) = play(file.absolutePath, onFail)

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun youdao(text: String) =
        "https://dict.youdao.com/dictvoice?type=${if (uk) 1 else 2}&audio=${enc(text)}"

    /** 读单词：有道真人录音；失败且填了百度 key 时用百度合成兜底 */
    fun word(text: String) {
        if (text.isBlank()) return
        status = null
        play(youdao(text), onFail = {
            if (BaiduConfig.ttsReady(app)) tts(text, label = "单词") else Unit
        })
    }

    /** 读例句：只走百度短文本在线合成 */
    fun sentence(text: String) {
        if (text.isBlank()) return
        if (!BaiduConfig.ttsReady(app)) {
            stop()
            status = "例句用百度语音，先到「我的」填 API Key / Secret Key"
            return
        }
        tts(text, label = "例句")
    }

    /**
     * 走百度合成：本地已有就直接播，没有就后台合成、落盘、再播。
     * 异步回来时如果用户已经点了别的（reqSeq 变了），结果丢弃不插播。
     */
    private fun tts(text: String, label: String) {
        val per = BaiduConfig.per(app)
        val f = ttsFile(text, per)

        // ① 之前合成过：直接读本地
        if (f.length() > 1200) {
            status = null
            playFile(f, onFail = {
                f.delete()
                status = "本地音频损坏，重新合成中…"
                requestTts(text, label, per)
            })
            return
        }
        // ② 超过百度单次上限（1024 GBK 字节）就不送了
        if (text.toByteArray(Charsets.UTF_8).size > 1000) {
            stop()
            status = "这句太长，超过百度单次合成上限"
            return
        }
        // ③ 在线合成
        stop()
        status = "百度语音合成中…"
        requestTts(text, label, per)
    }

    private fun requestTts(text: String, label: String, per: Int) {
        val my = reqSeq.incrementAndGet()
        val f = ttsFile(text, per)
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
                        if (!tmp.renameTo(f)) {
                            tmp.writeBytes(bytes); f.delete(); tmp.renameTo(f)
                        } else true
                    }.getOrDefault(false)
                    if (ok) {
                        status = null
                        playFile(f, onFail = {
                            f.delete()
                            status = "百度语音播放失败"
                        })
                    } else {
                        status = "百度语音返回异常"
                    }
                }.onFailure { e ->
                    status = "百度语音失败：${e.message ?: "网络错误"}"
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
        runCatching { ttsPool.shutdownNow() }
    }
}