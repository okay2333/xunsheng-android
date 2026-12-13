package com.nce.study.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nce.study.data.DataRepository
import com.nce.study.data.StatsStore
import kotlin.math.min

@Composable
fun StatsScreen(store: StatsStore) {
    val ctx = LocalContext.current
    val nce = remember { DataRepository.nce(ctx) }
    val data = store.data

    val todayKey = store.today()
    val todaySec = data.days[todayKey]?.sec ?: 0L
    val goal = data.goal
    val pct = min(1f, (todaySec / 60f) / goal.toFloat())
    var editIndex by remember { mutableStateOf(-1) }
    var goalDialog by remember { mutableStateOf(false) }
    var clearDialog by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(88.dp)) {
                        val stroke = 8.dp.toPx()
                        drawArc(
                            color = Color(0xFF232A36),
                            startAngle = 0f, sweepAngle = 360f, useCenter = false,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                            topLeft = Offset(stroke / 2, stroke / 2),
                            size = Size(size.width - stroke, size.height - stroke)
                        )
                        drawArc(
                            color = Accent,
                            startAngle = -90f, sweepAngle = 360f * pct, useCenter = false,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                            topLeft = Offset(stroke / 2, stroke / 2),
                            size = Size(size.width - stroke, size.height - stroke)
                        )
                    }
                    Text("${(pct * 100).toInt()}%", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${todaySec / 60}", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(" 分钟", fontSize = 13.sp, color = Dim)
                    }
                    Text("今日目标 $goal 分钟", fontSize = 12.5.sp, color = Dim)
                    Text(
                        "累计 ${"%.1f".format(store.totalSec() / 3600.0)} 小时 · 播放 ${store.totalCount()} 次",
                        fontSize = 12.5.sp, color = Dim
                    )
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                StatBox("${store.weekSec() / 60}", "本周分钟", Modifier.weight(1f))
                StatBox("${store.weekCount()}", "本周次数", Modifier.weight(1f))
                StatBox("${store.streak()}", "连续天数", Modifier.weight(1f))
            }
        }

        item {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("按课统计", fontSize = 13.sp, color = Dim, modifier = Modifier.weight(1f))
                Text(
                    "改目标",
                    fontSize = 12.sp, color = Accent,
                    modifier = Modifier.clickable { goalDialog = true }.padding(6.dp)
                )
                Text(
                    "清空",
                    fontSize = 12.sp, color = Color(0xFFFF7B72),
                    modifier = Modifier.clickable { clearDialog = true }.padding(6.dp)
                )
            }
        }

        val rows = data.lessons.entries
            .filter { it.value.sec > 0 || it.value.count > 0 }
            .sortedBy { it.key.toIntOrNull() ?: 0 }

        if (rows.isEmpty()) {
            item { Text("还没有收听记录，去听课吧", fontSize = 13.sp, color = Dim, modifier = Modifier.padding(vertical = 30.dp)) }
        } else {
            items(rows) { entry ->
                val idx = entry.key.toIntOrNull() ?: 0
                val title = nce.units.getOrNull(idx)?.title?.split(".", limit = 2)?.getOrNull(1) ?: "第 ${idx + 1} 课"
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Bg2)
                        .clickable { editIndex = idx }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${idx + 1}. $title", fontSize = 13.5.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    Text("${entry.value.sec / 60} 分 · ${entry.value.count} 次", fontSize = 12.sp, color = Dim)
                    Text("改", fontSize = 11.5.sp, color = Accent, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (editIndex >= 0) {
        val stat = store.lessonStat(editIndex)
        var minText by remember(editIndex) { mutableStateOf((stat.sec / 60).toString()) }
        var cntText by remember(editIndex) { mutableStateOf(stat.count.toString()) }
        AlertDialog(
            onDismissRequest = { editIndex = -1 },
            title = { Text("第 ${editIndex + 1} 课") },
            text = {
                Column {
                    OutlinedTextField(
                        value = minText, onValueChange = { minText = it },
                        label = { Text("累计分钟") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cntText, onValueChange = { cntText = it },
                        label = { Text("播放次数") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    store.setLesson(editIndex, minText.toIntOrNull() ?: 0, cntText.toIntOrNull() ?: 0)
                    editIndex = -1
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editIndex = -1 }) { Text("取消") } }
        )
    }

    if (goalDialog) {
        var text by remember { mutableStateOf(goal.toString()) }
        AlertDialog(
            onDismissRequest = { goalDialog = false },
            title = { Text("每日目标") },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text("分钟") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    store.setGoal(text.toIntOrNull() ?: 30)
                    goalDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { goalDialog = false }) { Text("取消") } }
        )
    }

    if (clearDialog) {
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text("清空统计") },
            text = { Text("会删除全部收听时长与次数记录，无法恢复。") },
            confirmButton = {
                TextButton(onClick = { store.clearAll(); clearDialog = false }) {
                    Text("清空", color = Color(0xFFFF7B72))
                }
            },
            dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun StatBox(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(13.dp)).background(Bg2).padding(vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(label, fontSize = 11.sp, color = Dim, modifier = Modifier.padding(top = 2.dp))
    }
}