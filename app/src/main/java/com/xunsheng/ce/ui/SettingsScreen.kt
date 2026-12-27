package com.xunsheng.ce.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xunsheng.ce.data.DataRepository
import com.xunsheng.ce.data.Speaker
import java.io.File

/**
 * 设置页：例句离线包下载（可暂停 / 继续 / 取消 / 断点续传）+ 发音与词典说明 + 版本。
 */
@Composable
fun SettingsScreen(speaker: Speaker, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var cleared by remember { mutableIntStateOf(0) }

    val total = remember {
        DataRepository.vocab(ctx).topics.maxOfOrNull { t -> t.words.maxOfOrNull { it.si } ?: 0 } ?: 0
    }
    LaunchedEffect(cleared) { speaker.refreshBulkCount(total) }

    Column(Modifier.fillMaxSize().background(Bg)) {
        /* 顶栏 */
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(50)).clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Ink)
            }
            Text("设置", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 24.dp)
        ) {
            OfflineAudioCard(speaker, total, cleared, onCleared = {
                File(ctx.cacheDir, "sent").listFiles()?.forEach { it.delete() }
                speaker.refreshBulkCount(total)
                cleared++
                Toast.makeText(ctx, "例句缓存已清理", Toast.LENGTH_SHORT).show()
            })

            SectionTitle("发音")
            InfoCard {
                InfoRow("单词", "有道真人录音（dict.youdao.com），默认美音，可切英音")
                InfoRow("例句", "神经音色整句音频，下载后从手机本地读，不请求网络")
            }

            SectionTitle("查词")
            InfoCard {
                InfoRow("离线词典", "ECDICT 开源词库，2.4 万词，含音标和中文释义")
                InfoRow("在线兜底", "Free Dictionary API，免费无需 key，查到的词存本机")
            }

            SectionTitle("关于")
            InfoCard {
                InfoRow("版本", "循声 XUNSHENG 1.22")
                InfoRow("数据", "新概念英语四册 276 课 · 雅思词汇 22 章 3671 词 · 第二册自学导读 96 课 · 走遍美国 26 集 78 幕")
                InfoRow("隐私", "所有设置和数据只存在这台手机上，不上传")
            }
        }
    }
}

/* ---------------- 例句离线包 ---------------- */

@Composable
private fun OfflineAudioCard(speaker: Speaker, total: Int, cleared: Int, onCleared: () -> Unit) {
    val done = speaker.bulkDone
    val failed = speaker.bulkFailed
    val running = speaker.bulkRunning
    val paused = speaker.bulkPaused
    val ratio = if (total > 0) done.toFloat() / total else 0f
    val finished = total > 0 && done >= total

    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("例句离线包", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    finished -> "已完成"
                    running && paused -> "已暂停"
                    running -> "下载中"
                    else -> "未下载完"
                },
                fontSize = 11.sp,
                color = when {
                    finished -> Accent2
                    running && !paused -> Accent
                    else -> Dim2
                }
            )
        }

        Text(
            "把 3671 条例句音频（约 86MB）一次性存到手机上，之后点例句是本地读取，弱网也不卡。",
            fontSize = 11.5.sp, color = Body, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 6.dp)
        )

        /* 进度 */
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                "${(ratio * 100).toInt()}%",
                fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (finished) Accent2 else Accent
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "$done / $total 条 · ${(done * 22 / 1024)}MB / 86MB",
                fontSize = 11.5.sp, color = Dim2,
                modifier = Modifier.padding(bottom = 3.dp)
            )
        }
        Box(
            Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp)
                .clip(RoundedCornerShape(4.dp)).background(Bg3)
        ) {
            Box(
                Modifier.fillMaxWidth(ratio.coerceIn(0f, 1f)).height(8.dp)
                    .clip(RoundedCornerShape(4.dp)).background(if (finished) Accent2 else Accent)
            )
        }

        /* 提示 */
        if (failed > 0 && !running) {
            Text(
                "有 $failed 条没拉下来，点「继续下载」会重试这些",
                fontSize = 11.sp, color = Warn, lineHeight = 16.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        speaker.bulkNote?.let {
            Text(it, fontSize = 11.sp, color = Warn, lineHeight = 16.sp,
                modifier = Modifier.padding(top = 8.dp))
        }

        /* 按钮 */
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                !running -> {
                    Btn(
                        text = when {
                            finished -> "重新检查"
                            done > 0 -> "继续下载剩余 ${total - done} 条"
                            else -> "开始下载"
                        },
                        primary = true
                    ) { speaker.bulkDownload(total) }
                }
                paused -> {
                    Btn("继续", primary = true) { speaker.resumeBulk() }
                    Btn("取消") { speaker.cancelBulk() }
                }
                else -> {
                    Btn("暂停", primary = true) { speaker.pauseBulk() }
                    Btn("取消") { speaker.cancelBulk() }
                }
            }
            if (done > 0 && !running) {
                Spacer(Modifier.weight(1f))
                Text(
                    "清理缓存",
                    fontSize = 11.5.sp, color = Dim,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onCleared() }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }

        Text(
            "下载中的进度会存在手机上：暂停、取消或退出 App 都没关系，下次进来点「继续下载」就从没下完的那条接着来。",
            fontSize = 10.5.sp, color = Dim2, lineHeight = 15.sp,
            modifier = Modifier.padding(top = 10.dp)
        )
    }
}

@Composable
private fun Btn(text: String, primary: Boolean = false, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (primary) Accent else Bg3,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .then(if (primary) Modifier else Modifier.border(1.dp, Line, RoundedCornerShape(10.dp)))
            .clickable { onClick() }
    ) {
        Text(
            text,
            fontSize = 12.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal,
            color = if (primary) Color.White else Body,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        )
    }
}

/* ---------------- 排版小件 ---------------- */

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Dim,
        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp, start = 2.dp)
    )
}

@Composable
private fun InfoCard(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) { content() }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.padding(vertical = 8.dp)) {
        Text(label, fontSize = 11.5.sp, color = Dim, modifier = Modifier.width(64.dp))
        Text(value, fontSize = 11.5.sp, color = Body, lineHeight = 17.sp)
    }
}