package com.xunsheng.ce.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.xunsheng.ce.MainActivity
import com.xunsheng.ce.R
import com.xunsheng.ce.data.StatsHolder

/**
 * 后台播放服务：Media3 ExoPlayer + MediaSession。
 *
 * 有了 MediaSession + 常驻媒体通知，锁屏（以及下拉通知栏、耳机线控、车机）才会出现
 * 类似网易云那样的封面 + 上一句 / 播放 / 下一句 控制条；点封面回到 App。
 */
class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null

    private val handler = Handler(Looper.getMainLooper())
    private var retries = 0
    private var followPending = false
    // 这一课是否已经换成 http 备用地址试过了
    private var triedAlt = false

    // 卡住自愈：该播却没在播（seek 卡住 / 缓冲假死）时，连续几次就推一把
    private var stuckTicks = 0

    // 整幕连播：上一次标记「已听」的句子，避免同一句反复记
    private var lastAllDone = -1

    // 收听时长计数：真正的播放每秒 +1，连续满 5 秒记一次；界面关掉也照记
    private var accSec = 0.0
    private var sessionSec = 0
    private var counted = false

    /** 每 120ms 校一次位置：单句回卷 / 跟读留白都在这跑，界面关掉也不受影响 */
    private val ticker = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 70)
            val p = player ?: return
            runCatching {
                selfHeal(p)
                enforceLoop(p)
                edgeSkip(p)
                trackAllDone(p)
                roleTick(p)
                countListening(p)
            }
        }
    }

    private fun countListening(p: ExoPlayer) {
        if (!p.isPlaying) {
            sessionSec = 0
            counted = false
            return
        }
        accSec += 0.12
        if (accSec < 1.0) return
        accSec -= 1.0
        val store = StatsHolder.of(this)
        if (LoopBus.fam) {
            store.addFamSecond(LoopBus.famEp, LoopBus.famAct)
            sessionSec++
            if (sessionSec >= 5 && !counted) {
                store.addFamCount(LoopBus.famEp, LoopBus.famAct)
                counted = true
            }
        } else {
            store.addSecond(LoopBus.book, LoopBus.lesson)
            sessionSec++
            if (sessionSec >= 5 && !counted) {
                store.addCount(LoopBus.book, LoopBus.lesson)
                counted = true
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val p = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            setHandleAudioBecomingNoisy(true)
        }
        player = p

        // 整课循环交给 ExoPlayer 自己 repeat，永远不会停在文件尾
        p.repeatMode = Player.REPEAT_MODE_ALL

        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) retries = 0
                if (playbackState == Player.STATE_ENDED) {
                    // 精听：整幕连播到结尾 → 通知界面「本幕播完」；单句循环/过关万一走到文件尾，拉回本句
                    if (LoopBus.mode == LoopBus.FAM_ALL) {
                        LoopBus.onFamEvent?.invoke(1, -1)
                    } else if (LoopBus.mode == LoopBus.FAM_ACT) {
                        // 整幕循环兜底：万一走到文件尾，回第一句（跳过片头时回第一句对白）接着播
                        p.seekTo(LoopBus.lines.firstOrNull() ?: 0L)
                        p.play()
                    } else if (LoopBus.mode == LoopBus.FAM_LOOP || LoopBus.mode == LoopBus.FAM_STEP) {
                        p.seekTo(LoopBus.lines.getOrNull(LoopBus.anchor) ?: 0L)
                        if (LoopBus.mode == LoopBus.FAM_LOOP) p.play()
                        else p.pause()
                    } else if (LoopBus.mode == LoopBus.ONE || LoopBus.mode == LoopBus.FOLLOW) {
                        p.seekTo(LoopBus.lines.getOrNull(LoopBus.anchor) ?: 0L)
                        p.play()
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // 换课了：重试与备用地址的状态都归零
                retries = 0
                triedAlt = false
            }

            override fun onPlayerError(error: PlaybackException) {
                // 本地缓存坏了（半截文件、换机后残留）就删掉它，改用在线地址，不让它卡死在 file:// 上
                val uri = p.currentMediaItem?.localConfiguration?.uri
                val remote = LoopBus.remoteUrl
                if (uri != null && uri.scheme.equals("file", true) && remote != null) {
                    runCatching { uri.path?.let { java.io.File(it).delete() } }
                    val pos = p.currentPosition.coerceAtLeast(0)
                    runCatching {
                        p.setMediaItem(MediaItem.fromUri(remote))
                        p.prepare()
                        p.seekTo(pos)
                    }
                    retries = 0
                    return
                }
                // https 握手 / 证书问题：换成同地址的 http 再试一次（少数网络下 https 就是过不去）
                val alt = LoopBus.remoteUrlAlt
                val cur = p.currentMediaItem?.localConfiguration?.uri?.toString() ?: ""
                if (!triedAlt && alt != null && cur.startsWith("https://")) {
                    triedAlt = true
                    val pos = p.currentPosition.coerceAtLeast(0)
                    runCatching {
                        p.setMediaItem(MediaItem.fromUri(alt))
                        p.prepare()
                        p.seekTo(pos)
                        p.play()
                    }
                    return
                }
                // 网络抖一下就死掉是最烦的，重试三次再说
                if (retries < 3) {
                    retries++
                    val t = LoopBus.lines.getOrNull(LoopBus.anchor) ?: 0L
                    handler.postDelayed({
                        runCatching {
                            p.prepare()
                            p.seekTo(t)
                            p.play()
                        }
                    }, 700L * retries)
                } else {
                    retries = 0
                    LoopBus.onError?.invoke("音频加载失败（${error.errorCodeName}），点这里重试")
                }
            }
        })

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        session = MediaSession.Builder(this, p)
            .setSessionActivity(openApp)
            .build()

        val notifier = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.notif_channel)
            .setNotificationId(NOTIF_ID)
            .build()
        notifier.setSmallIcon(R.drawable.ic_stat_xunsheng)
        setMediaNotificationProvider(notifier)

        handler.post(ticker)
    }

    private fun selfHeal(p: ExoPlayer) {
        if (LoopBus.mode == LoopBus.OFF) {
            stuckTicks = 0
            return
        }
        if (System.currentTimeMillis() < LoopBus.holdUntil) { stuckTicks = 0; return }
        val shouldPlay = p.playWhenReady && p.playbackState == Player.STATE_READY
        if (shouldPlay && !p.isPlaying) {
            stuckTicks++
            if (stuckTicks >= 5) {   // ≈0.6s 都没动，直接推一把
                stuckTicks = 0
                runCatching { p.play() }
            }
        } else {
            stuckTicks = 0
        }
    }

    /**
     * 跳过片头 / 片尾（对话前的背景音、片尾曲）。
     * 只作用于整幕连播与整幕循环：片头直接跳到第一句，播到最后一句结束就算这一幕结束
     * （连播 → 通知界面「本幕播完」；整幕循环 → 回到第一句对白接着播）。
     */
    private fun edgeSkip(p: ExoPlayer) {
        val mode = LoopBus.mode
        if (mode != LoopBus.FAM_ALL && mode != LoopBus.FAM_ACT) return
        if (!LoopBus.skipEdge) return
        val starts = LoopBus.lines
        val ends = LoopBus.ends
        if (starts.isEmpty() || ends.isEmpty()) return
        if (p.playbackState != Player.STATE_READY) return
        val aStart = starts.first()
        val aEnd = ends.last()
        val pos = p.currentPosition
        if (pos < aStart - 120L) {
            // 还在片头背景音里 → 跳到第一句对白
            runCatching { p.seekTo(aStart) }
            return
        }
        if (pos >= aEnd + 300L && p.isPlaying) {
            if (mode == LoopBus.FAM_ALL) {
                p.pause()
                LoopBus.onFamEvent?.invoke(1, -1)
            } else {
                runCatching { p.seekTo(aStart) }
                if (!p.playWhenReady) p.play()
            }
        }
    }

    /**
     * 角色扮演：轮到用户自己读的句子不自动播，停到句首等用户读完（界面负责倒计时与「听原音」）。
     * roleHandled 记录已经处理过的句子，防止同一句反复暂停；换句后自动清掉。
     */
    private fun roleTick(p: ExoPlayer) {
        val role = LoopBus.role
        if (role.isEmpty()) {
            LoopBus.roleHandled = -1
            LoopBus.roleListen = -1
            return
        }
        val mode = LoopBus.mode
        if (mode != LoopBus.FAM_ALL && mode != LoopBus.FAM_ACT) return
        val starts = LoopBus.lines
        val ends = LoopBus.ends
        val sps = LoopBus.sps
        if (starts.isEmpty() || ends.isEmpty() || sps.size != starts.size) return
        if (p.playbackState != Player.STATE_READY) return
        val pos = p.currentPosition
        var i = -1
        for (k in starts.indices) {
            if (pos < ends[k]) { i = k; break }
        }
        if (i < 0) return
        // 换句了 → 上一句的「已处理 / 听原音」标记作废
        if (LoopBus.roleHandled != i) {
            LoopBus.roleHandled = -1
            LoopBus.roleListen = -1
        }
        if (sps[i] != role) return
        if (LoopBus.roleListen == i) return          // 用户点了「听原音」，放行这一句
        if (LoopBus.roleHandled == i) return         // 已经停在这一句等用户读了
        // 我的台词：暂停并回到句首
        if (p.isPlaying) p.pause()
        if (pos > starts[i] + 120L) runCatching { p.seekTo(starts[i]) }
        LoopBus.roleHandled = i
        LoopBus.onFamEvent?.invoke(3, i)
    }

    /** 整幕连播时，跨过一句的结尾就把这一句记成「已听」（界面据此打勾/统计） */
    private fun trackAllDone(p: ExoPlayer) {
        if (LoopBus.mode != LoopBus.FAM_ALL && LoopBus.mode != LoopBus.FAM_ACT) return
        val ends = LoopBus.ends
        if (ends.isEmpty() || !p.isPlaying) return
        val pos = p.currentPosition
        var i = -1
        // 找到刚刚跨过去的那一句（最多往回看 3 句，避免一次跳很多时重复触发）
        var k = 0
        while (k < ends.size) {
            if (ends[k] >= pos) { i = k - 1; break }
            k++
        }
        if (i < 0) return
        val key = i
        if (key != lastAllDone) {
            lastAllDone = key
            LoopBus.onFamEvent?.invoke(2, key)
            LoopBus.anchor = (key + 1).coerceIn(0, ends.size - 1)
        }
    }

    private fun enforceLoop(p: ExoPlayer) {
        val mode = LoopBus.mode
        // 整课循环交给 ExoPlayer 自己 repeat；整幕循环只有在「不跳过片头片尾」时才整文件 repeat，
        // 跳过时由 edgeSkip 在最后一句播完处回卷到第一句对白
        val want = if (mode == LoopBus.BOOK || (mode == LoopBus.FAM_ACT && !LoopBus.skipEdge))
                       Player.REPEAT_MODE_ALL
                   else Player.REPEAT_MODE_OFF
        if (p.repeatMode != want) p.repeatMode = want
        if (mode == LoopBus.OFF || mode == LoopBus.BOOK || mode == LoopBus.FAM_ALL || mode == LoopBus.FAM_ACT) return

        val arr = LoopBus.lines
        if (arr.isEmpty() || followPending) return
        if (!p.isPlaying || p.playbackState != Player.STATE_READY) return

        if (System.currentTimeMillis() < LoopBus.holdUntil) return

        val i = LoopBus.anchor.coerceIn(0, arr.size - 1)
        val start = arr[i]
        val pos = p.currentPosition

        /* 精听：句尾有明确时间，提前 150ms 断开，不把下一句开头带进来 */
        if (mode == LoopBus.FAM_LOOP || mode == LoopBus.FAM_STEP) {
            val fe = LoopBus.ends.getOrElse(i) { if (i + 1 < arr.size) arr[i + 1] else p.duration }
            // 只提前 40ms 断开：原来的 150ms 会让短句吃掉尾词（for?、to. 之类）
            val stopAt = maxOf(start + 240L, fe - 40L)
            if (pos >= stopAt) {
                // 这一句完整播完了一遍 → 通知界面标记「已听」
                LoopBus.onFamEvent?.invoke(2, i)
                runCatching { p.seekTo(start) }
                if (mode == LoopBus.FAM_STEP) {
                    // 逐句过关：每播完一遍就停 STEP_HOLD_MS，停完再决定「同句再来一遍」还是「下一句」
                    LoopBus.loopDone += 1
                    p.pause()
                    LoopBus.holdUntil = System.currentTimeMillis() + STEP_HOLD_MS
                    LoopBus.onFamEvent?.invoke(0, i)
                    return
                }
                if (!p.playWhenReady) p.play()
            } else if (pos < start - 600) {
                // 用户手动往回拖：只回到句首，不重复计数
                runCatching { p.seekTo(start) }
                if (!p.playWhenReady) p.play()
            }
            return
        }

        var end = if (i + 1 < arr.size) arr[i + 1] else p.duration
        if (end <= start) end = start + 8000

        when (mode) {
            LoopBus.ONE -> {
                if (pos >= end - 40 || pos < start - 600) {
                    p.seekTo(start)
                    if (!p.playWhenReady) p.play()
                }
            }
            LoopBus.FOLLOW -> {
                if (pos >= end - 40) {
                    p.pause()
                    followPending = true
                    // 留白 = 句长 ×1.2，最少 0.8s
                    val stay = maxOf(800L, (end - start) * 6 / 5)
                    handler.postDelayed({
                        followPending = false
                        val nx = if (i + 1 < arr.size) i + 1 else 0
                        LoopBus.anchor = nx
                        runCatching { p.seekTo(arr[nx]) }
                        p.play()
                        LoopBus.onAnchor?.invoke(nx)
                    }, stay)
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        session?.run {
            player.release()
            release()
        }
        session = null
        player = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "xunsheng_playback"
        private const val NOTIF_ID = 1001
        /** 逐句过关：一句播完后停顿多久才继续（毫秒） */
        private const val STEP_HOLD_MS = 3000L
    }
}