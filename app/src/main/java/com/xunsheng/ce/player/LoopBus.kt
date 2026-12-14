package com.xunsheng.ce.player

/**
 * UI 与播放服务之间的循环约定。
 *
 * 循环为什么放在服务里跑：Compose 的 tick 只在界面活着时才转，
 * 一锁屏 / 一被系统回收，单句循环就断在文件尾了（这就是「循环几遍就停」）。
 * 现在由 PlaybackService 自己每 120ms 校一次位置，界面关掉也照常循环。
 */
object LoopBus {

    const val OFF = 0
    const val ONE = 1
    const val FOLLOW = 2
    const val BOOK = 3

    /** 当前循环档 */
    @Volatile
    var mode: Int = BOOK

    /** 锁定的句子下标（单句循环 / 跟读留白） */
    @Volatile
    var anchor: Int = 0

    /** 当前课的每句起点（毫秒），由界面在换课时推过来 */
    @Volatile
    var lines: LongArray = LongArray(0)

    /** 当前册号（1–4） */
    @Volatile
    var book: Int = 2

    /** 服务里当前已装载的课，避免切 tab 回来时重新装载、把播放位置清掉 */
    @Volatile
    var loadedLesson: Int = -1

    /** 当前课文下标（统计记账用，服务在后台也能记到对的课） */
    @Volatile
    var lesson: Int = 0

    /** 当前课的在线音频地址（本地缓存坏了时用它兜底） */
    @Volatile
    var remoteUrl: String? = null

    /** https 走不通时用的 http 备用地址 */
    @Volatile
    var remoteUrlAlt: String? = null

    /** 播放出错要提示界面（null 表示没有错误） */
    @Volatile
    var onError: ((String) -> Unit)? = null

    /** 跟读留白由服务推进 anchor 后，回调界面同步高亮 */
    @Volatile
    var onAnchor: ((Int) -> Unit)? = null

    fun update(mode: Int, lines: LongArray) {
        this.mode = mode
        this.lines = lines
    }
}