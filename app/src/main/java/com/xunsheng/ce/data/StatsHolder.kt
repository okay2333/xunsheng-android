package com.xunsheng.ce.data

import android.content.Context

/**
 * 全局唯一的统计实例：界面和播放服务共用一份，
 * 这样锁屏 / 退到后台播放时，时长和次数照样在涨，不会只算「看着屏幕」的那几分钟。
 */
object StatsHolder {
    @Volatile
    private var store: StatsStore? = null

    fun of(context: Context): StatsStore = store ?: synchronized(this) {
        store ?: StatsStore(context.applicationContext).also { store = it }
    }
}
