package com.nevermiss.attendance

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.nevermiss.attendance.alarm.Notifier
import com.nevermiss.attendance.data.ThemeMode
import com.nevermiss.attendance.ui.*
import kotlinx.coroutines.delay
import java.time.ZonedDateTime

class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifier.ensureChannels(this)
        setContent {
            val s by vm.settings.collectAsState()
            val dark = when (s.theme) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
            val ctx = LocalContext.current
            val scheme = when {
                Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = scheme) { Root(vm) }
        }
    }
}

private val tabs = listOf("Dashboard", "Schedule", "Alerts", "History", "Settings")

@Composable
fun Root(vm: AppVm) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val s by vm.settings.collectAsState()
    val records by vm.records.collectAsState()
    val now by produceState(ZonedDateTime.now()) { while (true) { delay(30_000); value = ZonedDateTime.now() } }
    val icons = listOf(Icons.Default.Home, Icons.Default.Schedule, Icons.Default.Vibration, Icons.Default.History, Icons.Default.Settings)

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icons[i], t) }, label = { Text(t) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> DashboardScreen(vm, s, records, now) { tab = 4 }
                1 -> ScheduleScreen(vm, s)
                2 -> AlertsScreen(vm, s)
                3 -> HistoryScreen(vm, s, records, now.toLocalDate())
                else -> SettingsScreen(vm, s)
            }
        }
    }
}
