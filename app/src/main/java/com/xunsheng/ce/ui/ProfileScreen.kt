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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.xunsheng.ce.data.StatsStore
import java.io.File

/**
 * 「我的」：课本切换 + 发音与查词说明（单一方案：神经音色 + 本机缓存）+ 收听统计。
 */
@Composable
fun ProfileScreen(
    store: StatsStore,
    book: Int,
    onBookChange: (Int) -> Unit,
    speaker: Speaker
) {
    StatsScreen(
        store = store,
        book = book,
        onBookChange = onBookChange,
        header = {
            ProfileHeader(book = book, onBookChange = onBookChange)
            AudioInfoCard(speaker)
            Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp)) {
                androidx.compose.material3.HorizontalDivider(color = Line)
            }
            Text("收听统计", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        }
    )
}

@Composable
private fun ProfileHeader(book: Int, onBookChange: (Int) -> Unit) {
    val ctx = LocalContext.current
    val counts = remember {
        (1..4).associateWith { DataRepository.units(ctx, it).size }
    }

    Column(Modifier.fillMaxWidth()) {
        /* 品牌 */
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Accent),
                contentAlignment = Alignment.Center
            ) {
                Text("循", color = Color.White,
                    fontSize = 21.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("循声 XUNSHENG", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("一句一句，听到会", fontSize = 11.5.sp, color = Dim2,
                    modifier = Modifier.padding(top = 2.dp))
            }
        }

        /* 课本 */
        Text("课本", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink,
            modifier = Modifier.padding(bottom = 8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            (1..4).forEach { b ->
                val on = b == book
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (on) Accent else Bg2,
                    modifier = Modifier
                        .weight(1f)
                        .border(1.dp, if (on) Accent else Line, RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onBookChange(b) }
                ) {
                    Column(
                        Modifier.padding(vertical = 9.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "第${b}册",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (on) Color.White else Body
                        )
                        Text(
                            "${counts[b] ?: 0} 课",
                            fontSize = 10.sp,
                            color = if (on) Color.White.copy(alpha = 0.8f) else Dim2,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
        }
        Text(
            "点一课就开始听；四册音频和逐句字幕都在本地，不用下载",
            fontSize = 11.sp, color = Dim2,
            modifier = Modifier.padding(top = 7.dp, bottom = 4.dp)
        )
    }
}

/** 发音与查词说明（不接任何第三方 key，全在手机上跑） */
@Composable
private fun AudioInfoCard(speaker: Speaker) {
    val ctx = LocalContext.current
    var cleared by remember { mutableIntStateOf(0) }

    val total = remember {
        DataRepository.vocab(ctx).topics.maxOfOrNull { t -> t.words.maxOfOrNull { it.si } ?: 0 } ?: 0
    }
    LaunchedEffect(cleared) { speaker.refreshBulkCount(total) }
    val done = speaker.bulkDone
    val running = speaker.bulkRunning

    Column(
        Modifier.fillMaxWidth().padding(top = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("发音与查词", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.weight(1f))
            Text("全部本机运行", fontSize = 11.sp, color = Accent2)
        }

        InfoRow("单词", "有道真人录音（dict.youdao.com）")
        InfoRow("例句", "神经音色整句音频，点过就存到手机，下次瞬开")
        InfoRow("查词", "离线词典 2.4 万词（ECDICT 开源词库），另带在线兜底")

        /* 进度 */
        val ratio = if (total > 0) done.toFloat() / total else 0f
        Text(
            if (running) "正在下载例句音频 $done / $total（可以放着不管，也能直接用）"
            else "例句已在本机 $done / $total 条 · 约 ${(done * 22 / 1024)}MB / 86MB",
            fontSize = 11.5.sp, color = if (done >= total && total > 0) Accent2 else Body,
            modifier = Modifier.padding(top = 12.dp)
        )
        Box(
            Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp)
                .clip(RoundedCornerShape(3.dp)).background(Bg3)
        ) {
            Box(
                Modifier.fillMaxWidth(ratio.coerceIn(0f, 1f)).height(6.dp)
                    .clip(RoundedCornerShape(3.dp)).background(Accent)
            )
        }
        speaker.bulkNote?.let {
            Text(it, fontSize = 11.sp, color = Warn, lineHeight = 16.sp,
                modifier = Modifier.padding(top = 6.dp))
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (done < total) {
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .clickable(enabled = !running) { speaker.bulkDownload(total) }
                ) {
                    Text(
                        if (running) "下载中…" else if (done > 0) "继续下载剩余 ${total - done} 条" else "一键下载全部例句",
                        fontSize = 11.5.sp, color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = Bg3,
                modifier = Modifier
                    .border(1.dp, Line, RoundedCornerShape(9.dp))
                    .clip(RoundedCornerShape(9.dp))
                    .clickable {
                        File(ctx.cacheDir, "sent").listFiles()?.forEach { it.delete() }
                        cleared++
                        speaker.refreshBulkCount(total)
                        Toast.makeText(ctx, "例句缓存已清理", Toast.LENGTH_SHORT).show()
                    }
            ) {
                Text("清理缓存", fontSize = 11.5.sp, color = Accent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
            }
        }
        Text(
            "下完 86MB 之后例句全部从手机本地读，不再请求 GitHub，弱网也不卡",
            fontSize = 10.5.sp, color = Dim2, lineHeight = 15.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.padding(top = 8.dp)) {
        Text(label, fontSize = 11.5.sp, color = Dim, modifier = Modifier.width(40.dp))
        Text(value, fontSize = 11.5.sp, color = Body, lineHeight = 17.sp)
    }
}