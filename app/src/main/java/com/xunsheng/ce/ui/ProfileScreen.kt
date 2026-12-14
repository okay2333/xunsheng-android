package com.xunsheng.ce.ui

import android.content.Context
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xunsheng.ce.data.DataRepository
import com.xunsheng.ce.data.StatsStore

/**
 * 「我的」：课本切换 + 收听统计。
 *
 * 课本在这里切，听课页跟着走；统计也按当前这一册显示，四册都能播、都能自动记账。
 */
@Composable
fun ProfileScreen(
    store: StatsStore,
    book: Int,
    onBookChange: (Int) -> Unit
) {
    StatsScreen(
        store = store,
        book = book,
        onBookChange = onBookChange,
        header = { ProfileHeader(book = book, onBookChange = onBookChange) }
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
                Text("循", color = androidx.compose.ui.graphics.Color.White,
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
                            color = if (on) androidx.compose.ui.graphics.Color.White else Body
                        )
                        Text(
                            "${counts[b] ?: 0} 课",
                            fontSize = 10.sp,
                            color = if (on) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f) else Dim2,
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

        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            androidx.compose.material3.HorizontalDivider(color = Line)
        }

        Text("收听统计", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    }
}