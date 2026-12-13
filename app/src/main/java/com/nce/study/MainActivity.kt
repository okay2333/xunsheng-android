package com.nce.study

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nce.study.data.StatsStore
import com.nce.study.player.PlayerHolder
import com.nce.study.ui.Bg2
import com.nce.study.ui.Dim
import com.nce.study.ui.ListenScreen
import com.nce.study.ui.NceTheme
import com.nce.study.ui.StatsScreen
import com.nce.study.ui.VocabScreen
import com.nce.study.ui.Accent

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    val store = remember { StatsStore(ctx.applicationContext) }
    val holder = remember { PlayerHolder(ctx.applicationContext) }
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        holder.connect()
        onDispose {
            store.flush()
            holder.release()
        }
    }

    Scaffold(
        containerColor = com.nce.study.ui.Bg,
        bottomBar = {
            NavigationBar(containerColor = Bg2, tonalElevation = 0.dp) {
                val items = listOf(
                    Triple("听课", Icons.Filled.Headphones, 0),
                    Triple("词汇", Icons.Filled.MenuBook, 1),
                    Triple("统计", Icons.Filled.QueryStats, 2)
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
                            indicatorColor = Color.Transparent
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> ListenScreen(holder, store, prefs)
                1 -> VocabScreen()
                else -> StatsScreen(store)
            }
        }
    }
}