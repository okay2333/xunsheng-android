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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xunsheng.ce.data.BaiduApi
import com.xunsheng.ce.data.BaiduConfig
import com.xunsheng.ce.data.DataRepository
import com.xunsheng.ce.data.StatsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「我的」：课本切换 + 百度接口设置（本地 key）+ 收听统计。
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
        header = {
            ProfileHeader(book = book, onBookChange = onBookChange)
            BaiduSettingsCard()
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

/* ---------- 百度接口设置（可选，key 只存本机） ---------- */

@Composable
private fun BaiduSettingsCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var ttKey by remember { mutableStateOf(BaiduConfig.ttsKey(ctx)) }
    var ttSecret by remember { mutableStateOf(BaiduConfig.ttsSecret(ctx)) }
    var fyId by remember { mutableStateOf(BaiduConfig.fyAppId(ctx)) }
    var fySecret by remember { mutableStateOf(BaiduConfig.fySecret(ctx)) }
    var per by remember { mutableIntStateOf(BaiduConfig.per(ctx)) }
    // 保存/清空后 +1，让「已启用」状态和测试结果重新计算
    var saved by remember { mutableIntStateOf(0) }
    var testMsg by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    val ttsOn = remember(saved) { BaiduConfig.ttsReady(ctx) }
    val fyOn = remember(saved) { BaiduConfig.fyReady(ctx) }

    Column(
        Modifier.fillMaxWidth().padding(top = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("百度接口（可选）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.weight(1f))
            val summary = when {
                ttsOn && fyOn -> "语音 + 查词 已启用"
                ttsOn -> "语音合成 已启用"
                fyOn -> "翻译查词 已启用"
                else -> "未填写"
            }
            Text(summary, fontSize = 11.sp, color = if (ttsOn || fyOn) Accent2 else Dim2)
        }
        Text(
            "填了之后：例句用百度语音合成（国内直连、更快），合成结果缓存在本机；词库里没有的词可以用百度翻译查。密钥只保存在这台手机上，不会上传。",
            fontSize = 11.sp, color = Dim2, lineHeight = 16.sp,
            modifier = Modifier.padding(top = 5.dp)
        )

        Text("语音合成（读例句）", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Body,
            modifier = Modifier.padding(top = 12.dp))
        KeyField("百度智能云 API Key", ttKey, { ttKey = it })
        KeyField("百度智能云 Secret Key", ttSecret, { ttSecret = it }, secret = true)

        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("例句音色", fontSize = 11.5.sp, color = Body)
            Spacer(Modifier.width(8.dp))
            PillButton("女声 · 度小美", primary = per == 0) { per = 0 }
            Spacer(Modifier.width(6.dp))
            PillButton("男声 · 度逍遥", primary = per == 1) { per = 1 }
        }

        Text("翻译查词（词库外的词）", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Body,
            modifier = Modifier.padding(top = 12.dp))
        KeyField("百度翻译 APP ID", fyId, { fyId = it })
        KeyField("百度翻译 密钥", fySecret, { fySecret = it }, secret = true)

        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PillButton("保存到本机", primary = true) {
                BaiduConfig.save(ctx, ttKey, ttSecret, fyId, fySecret, per)
                saved++
                testMsg = null
                Toast.makeText(ctx, "已保存到本机", Toast.LENGTH_SHORT).show()
            }
            PillButton(
                if (testing) "测试中…" else "测试语音",
                primary = false,
                enabled = !testing && ttKey.isNotBlank() && ttSecret.isNotBlank()
            ) {
                BaiduConfig.save(ctx, ttKey, ttSecret, fyId, fySecret, per)
                saved++
                testing = true
                testMsg = "正在请求百度语音合成…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { BaiduApi.tts(ctx, "Hello. This is a test of Baidu speech.", per) }
                    }
                    testing = false
                    testMsg = r.fold(
                        { "✓ 百度语音合成成功，返回 ${it.size / 1024} KB 音频" },
                        { "✗ ${it.message ?: "合成失败"}" }
                    )
                }
            }
            PillButton("清空", primary = false) {
                BaiduConfig.clear(ctx)
                ttKey = ""; ttSecret = ""; fyId = ""; fySecret = ""; per = 0
                saved++
                testMsg = null
                Toast.makeText(ctx, "已清空，恢复用自带音频", Toast.LENGTH_SHORT).show()
            }
        }

        testMsg?.let { msg ->
            Text(
                msg,
                fontSize = 11.5.sp,
                color = if (msg.startsWith("✓")) Accent2 else if (msg.startsWith("✗")) Danger else Dim,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Text(
            "申请：语音合成 → cloud.baidu.com 搜「语音技术」；翻译查词 → fanyi-api.baidu.com",
            fontSize = 10.5.sp, color = Dim2, lineHeight = 15.sp,
            modifier = Modifier.padding(top = 10.dp)
        )
    }
}

@Composable
private fun KeyField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    secret: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(label, fontSize = 12.sp, color = Dim2) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        textStyle = TextStyle(fontSize = 13.sp, color = Ink),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent,
            unfocusedBorderColor = Line,
            focusedContainerColor = Bg,
            unfocusedContainerColor = Bg,
            cursorColor = Accent
        ),
        modifier = Modifier.fillMaxWidth().padding(top = 7.dp)
    )
}

@Composable
private fun PillButton(
    text: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (primary) Accent else Bg3,
        modifier = Modifier
            .border(1.dp, if (primary) Accent else Line, RoundedCornerShape(9.dp))
            .clip(RoundedCornerShape(9.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Text(
            text,
            fontSize = 11.5.sp,
            color = if (primary) Color.White else if (enabled) Accent else Dim2,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        )
    }
}