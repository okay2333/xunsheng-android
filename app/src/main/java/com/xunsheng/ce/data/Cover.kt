package com.xunsheng.ce.data

import android.content.Context
import android.net.Uri
import java.io.File

/** App 封面（锁屏 / 通知栏的大图），首次使用时从 assets 拷一份到缓存目录给 Media3 读。 */
object Cover {

    @Volatile
    private var cached: Uri? = null

    fun uri(context: Context): Uri = cached ?: synchronized(this) {
        cached ?: run {
            val f = File(context.cacheDir, "xunsheng_cover.jpg")
            if (!f.exists() || f.length() < 1024) {
                runCatching {
                    context.assets.open("cover.jpg").use { input ->
                        f.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
            Uri.fromFile(f).also { cached = it }
        }
    }
}