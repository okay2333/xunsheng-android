package com.xunsheng.ce.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

/**
 * 「我的」：品牌 → 课本切换 → 设置入口 → 收听统计。
 * 下载、发音说明这些密集内容都收进设置页，主页只留一眼能看懂的入口。
 */
@Composable
fun ProfileScreen(
    store: StatsStore,
    book: Int,
    onBookChange: (Int) -> Unit,
    speaker: Speaker
) {
    var showSettings by remember { mutableStateOf(false) }

    if (showSettings) {
        SettingsScreen(speaker = speaker, onBack = { showSettings = false })
        return
    }

    StatsScreen(
        store = store,
        book = book,
        onBookChange = onBookChange,
        header = {
            BrandCard()
            Spacer(Modifier.size(14.dp))
            BookCard(book = book, onBookChange = onBookChange)
            Spacer(Modifier.size(14.dp))
            EntryCard(speaker = speaker, onOpen = { showSettings = true })
            Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp)) {
                androidx.compose.material3.HorizontalDivider(color = Line)
            }
            Text("收听统计", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        }
    )
}

/* ---------------- 品牌 ---------------- */

@Composable
private fun BrandCard() {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(Accent),
            contentAlignment = Alignment.Center
        ) {
            Text("循", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("循声 XUNSHENG", fontSize = 16.5.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text("一句一句，听到会", fontSize = 11.5.sp, color = Dim2,
                modifier = Modifier.padding(top = 3.dp))
        }
    }
}

/* ---------------- 课本 ---------------- */

@Composable
private fun BookCard(book: Int, onBookChange: (Int) -> Unit) {
    val ctx = LocalContext.current
    val counts = remember { (1..4).associateWith { DataRepository.units(ctx, it).size } }

    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("当前课本", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.weight(1f))
            Text("第${book}册 · ${counts[book] ?: 0} 课", fontSize = 11.5.sp, color = Accent)
        }

        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..4).forEach { b ->
                val on = b == book
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = if (on) Accent else Bg,
                    modifier = Modifier
                        .weight(1f)
                        .border(1.dp, if (on) Accent else Line, RoundedCornerShape(11.dp))
                        .clip(RoundedCornerShape(11.dp))
                        .clickable { onBookChange(b) }
                ) {
                    Column(
                        Modifier.padding(vertical = 10.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("第${b}册", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                            color = if (on) Color.White else Body)
                        Text("${counts[b] ?: 0} 课", fontSize = 10.sp,
                            color = if (on) Color.White.copy(alpha = 0.82f) else Dim2,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        Text("换册后「听课」里的课文列表会跟着换；音频和字幕都在本地",
            fontSize = 10.5.sp, color = Dim2, modifier = Modifier.padding(top = 8.dp))
    }
}

/* ---------------- 设置入口 ---------------- */

@Composable
private fun EntryCard(speaker: Speaker, onOpen: () -> Unit) {
    val total = speaker.bulkTotal
    val done = speaker.bulkDone
    val sub = when {
        total <= 0 -> "例句离线包、发音与查词"
        speaker.bulkRunning && !speaker.bulkPaused -> "正在下载例句 ${done}/${total}…"
        done >= total -> "例句已全部离线 · 发音与查词"
        done > 0 -> "例句已离线 ${done}/${total} · 点此继续下载"
        else -> "例句还没下载（86MB）· 发音与查词"
    }

    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable { onOpen() }
            .padding(horizontal = 14.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Bg3),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Settings, contentDescription = null, tint = Accent,
                modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("设置与下载", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Ink)
            Text(sub, fontSize = 11.sp, color = Dim2, modifier = Modifier.padding(top = 3.dp))
        }
        Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = Dim2)
    }
}