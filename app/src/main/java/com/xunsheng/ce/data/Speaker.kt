package com.xunsheng.ce.data

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/**
 * 单词 / 例句发音。
 *
 * 默认走在线真人音（有道词典的真人录音，同一个词是真人读的，比系统 TTS 自然得多）；
 * 网络不通时自动回落到系统 TTS，并从系统里挑「英音 / 美音 + 音质最高 + 不需要额外下载」的音色，
 * 顺便把语速、音高调顺，避免默认 TTS 那种机械腔。
 */
class Speaker(context: Context) {

    private val app = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var mp: MediaPlayer? = null

    /** true = 英音，false = 美音 */
    var uk: Boolean = false
        set(v) {
            field = v
            tts?.let { if (ttsReady) pickVoice(it) }
        }

    /** true = 在线真人音，false = 系统 TTS */
    var online: Boolean = true

    init {
        tts = TextToSpeech(app) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.let {
                    it.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    pickVoice(it)
                }
            }
        }
    }

    private fun pickVoice(e: TextToSpeech) {
        val want = if (uk) "GB" else "US"
        val all = runCatching { e.voices?.toList() }.getOrNull().orEmpty()
            .filter { it.locale.language == "en" }
        val same = all.filter { it.locale.country == want }
        val pool = if (same.isNotEmpty()) same else all
        val best: Voice? = pool.sortedWith(
            compareByDescending<Voice> { it.quality }
                .thenBy { it.isNetworkConnectionRequired }
        ).firstOrNull()
        runCatching {
            if (best != null) {
                e.voice = best
            } else {
                e.language = if (uk) Locale.UK else Locale.US
            }
        }
    }

    private fun ttsSpeak(text: String, rate: Float) {
        val e = tts ?: return
        if (!ttsReady) return
        pickVoice(e)
        // TTS 本身偏慢偏平，稍微提一点音高、压一点语速，听感更接近真人
        e.setPitch(if (uk) 1.0f else 0.98f)
        e.setSpeechRate(rate)
        e.speak(text, TextToSpeech.QUEUE_FLUSH, null, "x" + System.nanoTime())
    }

    private fun onlineSpeak(text: String, rate: Float) {
        val url = "https://dict.youdao.com/dictvoice?type=${if (uk) 1 else 2}&audio=" +
            java.net.URLEncoder.encode(text, "UTF-8")
        runCatching {
            mp?.release()
            val p = MediaPlayer()
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            p.setDataSource(url)
            p.setOnPreparedListener {
                runCatching { it.playbackParams = it.playbackParams.setSpeed(rate) }
                mp = it
                it.start()
            }
            p.setOnErrorListener { _, _, _ ->
                runCatching { p.release() }
                mp = null
                ttsSpeak(text, rate)
                true
            }
            p.prepareAsync()
        }.onFailure { ttsSpeak(text, rate) }
    }

    /** 读一个词（慢一点，方便跟读） */
    fun word(text: String) = say(text, 0.95f)

    /** 读一句例句 */
    fun sentence(text: String) = say(text, 0.92f)

    fun say(text: String, rate: Float) {
        if (text.isBlank()) return
        if (online) onlineSpeak(text, rate) else ttsSpeak(text, rate)
    }

    fun release() {
        runCatching { mp?.release() }
        mp = null
        runCatching { tts?.shutdown() }
        tts = null
    }
}
