package com.xunsheng.ce

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xunsheng.ce.data.StatsHolder
import com.xunsheng.ce.player.PlayerHolder
import com.xunsheng.ce.ui.Accent
import com.xunsheng.ce.ui.Bg
import com.xunsheng.ce.ui.Bg2
import com.xunsheng.ce.ui.Dim
import com.xunsheng.ce.ui.Line
import com.xunsheng.ce.ui.ListenScreen
import com.xunsheng.ce.ui.FamScreen
import com.xunsheng.ce.ui.NceTheme
import com.xunsheng.ce.ui.ProfileScreen
import com.xunsheng.ce.ui.VocabScreen

class MainActivity : ComponentActivity() {

    private val askNotif =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 13+ 要授权通知，锁屏 / 通知栏才会显示播放控制条
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            NceTheme {
                AppRoot()
            }
        }
    }
}

@Composable
private fun AppRoot() {
    val ctx = LocalContext.current
    val store = remember { StatsHolder.of(ctx) }
    val holder = remember { PlayerHolder(ctx.applicationContext) }
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val speaker = remember { com.xunsheng.ce.data.SpeakerHolder.of(ctx) }
    // 启动时把"已下载多少条例句"读一遍，我的页入口才能显示真实进度
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val total = withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.xunsheng.ce.data.DataRepository.vocab(ctx).topics
                .maxOfOrNull { t -> t.words.maxOfOrNull { it.si } ?: 0 } ?: 0
        }
        speaker.refreshBulkCount(total)
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // 当前课本：听课页和「我的」共用一份，切了册两边都跟着变
    var book by rememberSaveable { mutableIntStateOf(prefs.getInt("book", 2).coerceIn(1, 4)) }

    fun switchBook(b: Int) {
        if (b == book) return
        book = b
        prefs.edit().putInt("book", b).apply()
    }

    DisposableEffect(Unit) {
        holder.connect()
        onDispose {
            store.flush()
            holder.release()
        }
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            androidx.compose.foundation.layout.Column {
                HorizontalDivider(thickness = 1.dp, color = Line)
                NavigationBar(containerColor = Bg2, tonalElevation = 0.dp) {
                    val items = listOf(
                        Triple("听课", Icons.Filled.Headphones, 0),
                        Triple("精听", Icons.Filled.GraphicEq, 1),
                        Triple("词汇", Icons.AutoMirrored.Filled.MenuBook, 2),
                        Triple("我的", Icons.Filled.Person, 3)
                    )
                    items.forEach { (label, icon, index) ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Accent,
                                selectedTextColor = Accent,
                                unselectedIconColor = Dim,
                                unselectedTextColor = Dim,
                                indicatorColor = Accent.copy(alpha = 0.10f)
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> ListenScreen(holder, store, prefs, book, ::switchBook)
                1 -> FamScreen(holder, store, speaker)
                2 -> VocabScreen()
                else -> ProfileScreen(store, book, ::switchBook, speaker)
            }
        }
    }
}
