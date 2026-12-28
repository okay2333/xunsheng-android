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

    /* 精听（走遍美国）：句子有明确的起止时间 ends[]，不是「下一句起点」推出来的 */
    const val FAM_ALL = 4     // 整幕连播：不循环，播完通知界面
    const val FAM_LOOP = 5    // 单句无限循环：到句尾回卷
    const val FAM_STEP = 6    // 逐句过关：每句自动播一遍就暂停，通知界面（事件 0），由用户选再听/下一句
    const val FAM_ACT = 7     // 整幕循环：这一节播到结尾自动回到第一句，一直循环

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

    /** 精听：每句的结束时间（毫秒），和 lines（每句开始时间）一一对应 */
    @Volatile
    var ends: LongArray = LongArray(0)

    /** 逐句过关：每句播几遍 */
    @Volatile
    var loopTarget: Int = 3

    /** 逐句过关：这一次句子已经播了几遍 */
    @Volatile
    var loopDone: Int = 0

    /** 服务里当前装着的是不是精听音频（统计记到走遍美国，不记到新概念） */
    @Volatile
    var fam: Boolean = false
    @Volatile
    var famEp: Int = 0
    @Volatile
    var famAct: Int = 0

    /**
     * 精听事件：(类型, 句子下标)
     *  0 = 逐句过关这句播完一遍已暂停（等用户点「再听一遍 / 下一句」）
     *  1 = 整幕连播播完（下标 -1）
     *  2 = 这一句完整播完了一遍（界面据此标「已听」）
     *  3 = 角色扮演：轮到你读，播放器已停在这句句首
     */
    @Volatile
    var onFamEvent: ((Int, Int) -> Unit)? = null

    /**
     * 逐句过关的句间停顿：暂停保持到这个时间点（System.currentTimeMillis 毫秒）。
     * 期间服务端绝不自愈播放、不推进，确保每句之间真的停够，不会被 ticker 抢先播。
     */
    @Volatile
    var holdUntil: Long = 0L

    /** 精听：每句的说话人（与 lines / ends 一一对应，来自剧本角色名） */
    @Volatile
    var sps: Array<String> = emptyArray()

    /** 角色扮演：用户要自己读的角色名（空 = 关闭） */
    @Volatile
    var role: String = ""

    /** 角色扮演：「听原音」放行中的句子下标（-1 = 无） */
    @Volatile
    var roleListen: Int = -1

    /** 角色扮演：已处理过的句子下标（已停住等用户读 / 已听完原音），-1 = 无 */
    @Volatile
    var roleHandled: Int = -1

    /** 跳过片头片尾（对话前的背景音、片尾曲）：默认开启，可关闭 */
    @Volatile
    var skipEdge: Boolean = true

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