package com.xunsheng.ce.ui

import android.widget.Toast
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import com.xunsheng.ce.data.DataRepository
import com.xunsheng.ce.data.FamProgress
import com.xunsheng.ce.data.FamRepo
import com.xunsheng.ce.data.StatsStore
import kotlin.math.max
import kotlin.math.min

@Composable
fun StatsScreen(
    store: StatsStore,
    book: Int,
    onBookChange: (Int) -> Unit,
    header: (@Composable () -> Unit)? = null
) {
    val ctx = LocalContext.current
    val data = store.data

    var showAll by remember { mutableStateOf(false) }    // 展开全部课次，手动记一笔
    var editIndex by remember { mutableStateOf(-1) }
    var goalDialog by remember { mutableStateOf(false) }
    var clearDialog by remember { mutableStateOf(false) }
    var backupDialog by remember { mutableStateOf(false) }

    val clipboard = LocalClipboardManager.current
    val units = remember(book) { DataRepository.units(ctx, book) }
    val bookLabel = remember(book) { DataRepository.bookName(ctx, book) }

    LaunchedEffect(book) {
        showAll = false
        editIndex = -1
    }

    val todayKey = store.today()
    val todaySec = data.days[todayKey]?.sec ?: 0L
    val goal = data.goal
    val pct = min(1f, (todaySec / 60f) / goal.toFloat())

    val recorded = remember(book, data, units.size) {
        (0 until units.size).filter { i ->
            val s = store.lessonStat(book, i)
            s.sec > 0 || s.count > 0
        }
    }
    val rows = remember(book, data, units.size, showAll, recorded.size) {
        val idxs = if (showAll || recorded.isEmpty()) (0 until units.size).toList() else recorded
        idxs.map { it to store.lessonStat(book, it) }
    }

    LazyColumn(Modifier.fillMaxSize().background(Bg).padding(horizontal = 14.dp)) {

        if (header != null) {
            item { header() }
        }

        /* 今日 */
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(84.dp)) {
                        val stroke = 8.dp.toPx()
                        drawArc(
                            color = Line,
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
                    Text("${(pct * 100).toInt()}%", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink)
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${todaySec / 60}", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink)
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

        /* 本周 / 次数 / 连续 */
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                StatBox("${store.weekSec() / 60}", "本周分钟", Modifier.weight(1f))
                StatBox("${store.weekCount()}", "本周次数", Modifier.weight(1f))
                StatBox("${store.streak()}", "连续天数", Modifier.weight(1f))
            }
        }

        /* 当前册汇总 + 操作 */
        item {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "$bookLabel，共 ${units.size} 课，已记录 ${recorded.size} 课 · " +
                            "合计 ${store.bookSec(book) / 60} 分钟 / ${store.bookCount(book)} 次",
                        fontSize = 12.5.sp, color = Body, fontWeight = FontWeight.Medium
                    )
                    Text(
                        "四册都能听，时长和次数自动记；也能点「改」手工修正",
                        fontSize = 11.sp, color = Dim2, modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Text("改目标", fontSize = 12.sp, color = Accent,
                    modifier = Modifier.clickable { goalDialog = true }.padding(6.dp))
                Text("备份", fontSize = 12.sp, color = Accent,
                    modifier = Modifier.clickable { backupDialog = true }.padding(6.dp))
            }
        }

        if (!showAll && recorded.isNotEmpty() && units.size > recorded.size) {
            item {
                Text(
                    "展开全部 ${units.size} 课，手动记一笔 ›",
                    fontSize = 12.5.sp,
                    color = Accent,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAll = true }
                        .padding(vertical = 10.dp)
                )
            }
        }

        if (rows.isEmpty()) {
            item {
                Text("$bookLabel 还没有记录，去听课吧",
                    fontSize = 13.sp, color = Dim,
                    modifier = Modifier.padding(vertical = 28.dp))
            }
        } else {
            items(rows) { (idx, st) ->
                val empty = st.sec == 0L && st.count == 0
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Bg2)
                        .border(1.dp, Line, RoundedCornerShape(12.dp))
                        .clickable { editIndex = idx }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${idx + 1}. ${DataRepository.shortTitle(units.getOrNull(idx)?.title ?: "第${idx + 1}课")}",
                        fontSize = 13.5.sp,
                        color = if (empty) Dim else Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (empty) "未记录" else "${st.sec / 60} 分 · ${st.count} 次",
                        fontSize = 12.sp, color = Dim
                    )
                    Text(
                        if (empty) "设置" else "改",
                        fontSize = 11.5.sp, color = Accent,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
            }
        }

        /* 走遍美国 · 精听 */
        item {
            val lib = remember { FamRepo.lib(ctx) }
            val famDone = remember(data) { FamProgress.totalDone(ctx, lib) }
            val famLines = remember(lib) { FamProgress.totalLines(lib) }
            val famActsDone = remember(data) { FamProgress.actsDone(ctx, lib) }
            Column(
                Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Bg2)
                    .border(1.dp, Line, RoundedCornerShape(14.dp))
                    .padding(horizontal = 13.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("走遍美国 · 精听", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Spacer(Modifier.weight(1f))
                    Text("${store.famSec() / 60} 分钟 · ${store.famCount()} 次", fontSize = 12.sp, color = Dim)
                }
                Text(
                    "已精听 $famDone/$famLines 句 · 过关 $famActsDone/${lib.episodes.sumOf { it.acts.size }} 幕",
                    fontSize = 11.sp, color = Dim2, modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }

    /* ---------- 改某一课 ---------- */
    if (editIndex >= 0) {
        val stat = store.lessonStat(book, editIndex)
        var minText by remember(book, editIndex) { mutableStateOf((stat.sec / 60).toString()) }
        var secText by remember(book, editIndex) { mutableStateOf((stat.sec % 60).toString()) }
        var cntText by remember(book, editIndex) { mutableStateOf(stat.count.toString()) }
        AlertDialog(
            onDismissRequest = { editIndex = -1 },
            title = { Text("$bookLabel 第 ${editIndex + 1} 课", fontSize = 16.sp) },
            text = {
                Column {
                    Text("时长和次数都能手改，改完直接生效", fontSize = 12.sp, color = Dim)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = minText, onValueChange = { minText = it },
                        label = { Text("累计分钟") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = secText, onValueChange = { secText = it.take(2) },
                        label = { Text("秒（0–59）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cntText, onValueChange = { cntText = it },
                        label = { Text("播放次数") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    store.setLesson(
                        book, editIndex,
                        minText.toIntOrNull() ?: 0,
                        secText.toIntOrNull() ?: 0,
                        cntText.toIntOrNull() ?: 0
                    )
                    editIndex = -1
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editIndex = -1 }) { Text("取消") } }
        )
    }

    /* ---------- 目标 ---------- */
    if (goalDialog) {
        var text by remember { mutableStateOf(goal.toString()) }
        AlertDialog(
            onDismissRequest = { goalDialog = false },
            title = { Text("每日目标", fontSize = 16.sp) },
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

    /* ---------- 备份 ---------- */
    if (backupDialog) {
        AlertDialog(
            onDismissRequest = { backupDialog = false },
            title = { Text("备份与恢复", fontSize = 16.sp) },
            text = {
                Column {
                    Text(
                        "统计只存在这台手机的 App 私有目录里，卸载 App 就会清空。导出会复制一段 JSON 到剪贴板，粘贴到备忘录存着；换机时复制回来点导入即可。",
                        fontSize = 12.5.sp, color = Body, lineHeight = 19.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "清空全部统计",
                        fontSize = 12.5.sp, color = Danger,
                        modifier = Modifier.clickable {
                            backupDialog = false
                            clearDialog = true
                        }.padding(vertical = 4.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(store.exportJson()))
                    Toast.makeText(ctx, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                    backupDialog = false
                }) { Text("导出") }
            },
            dismissButton = {
                TextButton(onClick = {
                    val raw = clipboard.getText()?.text
                    val ok = raw != null && store.importJson(raw)
                    Toast.makeText(
                        ctx,
                        if (ok) "已导入" else "剪贴板里没有可导入的统计数据",
                        Toast.LENGTH_SHORT
                    ).show()
                    if (ok) backupDialog = false
                }) { Text("从剪贴板导入") }
            }
        )
    }

    /* ---------- 清空 ---------- */
    if (clearDialog) {
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text("清空统计", fontSize = 16.sp) },
            text = { Text("会删除全部收听时长与次数记录，无法恢复。", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = { store.clearAll(); clearDialog = false }) {
                    Text("清空", color = Danger)
                }
            },
            dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun StatBox(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(13.dp)).background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(13.dp))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(label, fontSize = 11.sp, color = Dim, modifier = Modifier.padding(top = 2.dp))
    }
}
