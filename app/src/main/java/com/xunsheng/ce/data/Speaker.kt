package com.xunsheng.ce.data

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer

/**
 * 单词 / 例句发音：只用在线音，不再调用系统 TTS。
 *
 * - 单词：有道词典真人录音（dictvoice，48kHz，音质最好）
 * - 例句：有道对整句会返回 500，所以整句走后端合成音（百度 gettts，支持英美两种口音）
 * - 有道取词失败时同样回落到合成音，保证一定有声音
 */
class Speaker(context: Context) {

    private val app = context.applicationContext
    private var mp: MediaPlayer? = null

    /** true = 英音，false = 美音 */
    var uk: Boolean = false

    private fun attr(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun play(url: String, rate: Float, onFail: () -> Unit) {
        runCatching {
            mp?.release()
            val p = MediaPlayer()
            p.setAudioAttributes(attr())
            p.setDataSource(url)
            p.setOnPreparedListener {
                runCatching { it.playbackParams = it.playbackParams.setSpeed(rate) }
                mp = it
                it.start()
            }
            p.setOnErrorListener { _, _, _ ->
                runCatching { p.release() }
                mp = null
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

    /** 读一个词：真人录音优先，失败回落合成音 */
    fun word(text: String) {
        if (text.isBlank()) return
        play(youdao(text), 1f) { play(synth(text), 1f) {} }
    }

    /** 读一句例句：合成音（真人录音接口不支持整句） */
    fun sentence(text: String) {
        if (text.isBlank()) return
        play(synth(text), 1f) {}
    }

    fun release() {
        runCatching { mp?.release() }
        mp = null
    }
}