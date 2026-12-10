package com.nevermiss.attendance.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AS
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.nevermiss.attendance.alarm.Haptics
import com.nevermiss.attendance.alarm.Player
import com.nevermiss.attendance.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

// ------------------------------------------------------------------- Alerts
@Composable
fun AlertsScreen(vm: AppVm, s: Settings) {
    val ctx = LocalContext.current
    var pickKind by remember { mutableStateOf(Kind.LOGIN) }
    var showApps by remember { mutableStateOf(false) }

    fun setSound(k: Kind, v: String) = vm.update { if (k == Kind.LOGIN) it.copy(loginSound = v) else it.copy(logoutSound = v) }

    val tonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val u = r.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
            setSound(pickKind, u?.toString() ?: "")
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            setSound(pickKind, u.toString())
        }
    }
    fun pickTone(k: Kind) {
        pickKind = k
        val cur = (if (k == Kind.LOGIN) s.loginSound else s.logoutSound).takeIf { it.isNotBlank() }?.let(Uri::parse)
        tonePicker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, cur))
    }
    fun preview(k: Kind) {
        Player.play(ctx, if (k == Kind.LOGIN) s.loginSound else s.logoutSound, s.volume, false)
        Handler(Looper.getMainLooper()).postDelayed({ Player.halt() }, 4000)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Alerts", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Section("Vibration") {
            SwitchRow("Vibration", s.vibEnabled, "Repeats continuously until you confirm") { v -> vm.update { it.copy(vibEnabled = v) } }
            if (s.vibEnabled) {
                Chips(VibPattern.values().toList(), s.vibPattern, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { p -> vm.update { it.copy(vibPattern = p) } }
                if (s.vibPattern == VibPattern.CUSTOM) SliderRow("Vibration duration", s.vibDurationMs, 100..3000, "ms") { v -> vm.update { it.copy(vibDurationMs = v) } }
                SliderRow("Pause between cycles", s.vibPauseMs, 200..5000, "ms") { v -> vm.update { it.copy(vibPauseMs = v) } }
                Text("Re-alert interval (restarts vibration and re-attempts app launch)")
                Chips(listOf(1, 2, 5, 10, 15), s.repeatMin, { "$it min" }) { v -> vm.update { it.copy(repeatMin = v) } }
                Text("Snooze duration")
                Chips(listOf(1, 5, 10, 15, 30), s.snoozeMin, { "$it min" }) { v -> vm.update { it.copy(snoozeMin = v) } }
                OutlinedButton({
                    Haptics.start(ctx, s)
                    Handler(Looper.getMainLooper()).postDelayed({ Haptics.stop(ctx) }, 3000)
                }) { Text("Test vibration (3 s)") }
            }
        }

        Section("Sound") {
            Chips(listOf(false, true), s.soundEnabled, { if (it) "Sound + vibration" else "Vibration only" }) { v -> vm.update { it.copy(soundEnabled = v) } }
            if (s.soundEnabled) {
                SliderRow("Volume", s.volume, 5..100, "%") { v -> vm.update { it.copy(volume = v) } }
                ToneRow("Login sound", s.loginSound, { pickTone(Kind.LOGIN) }, { pickKind = Kind.LOGIN; filePicker.launch(arrayOf("audio/*")) }, { preview(Kind.LOGIN) })
                ToneRow("Logout sound", s.logoutSound, { pickTone(Kind.LOGOUT) }, { pickKind = Kind.LOGOUT; filePicker.launch(arrayOf("audio/*")) }, { preview(Kind.LOGOUT) })
            }
        }

        Section("Notification") {
            OutlinedTextField(s.title, { v -> vm.update { it.copy(title = v) } }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(s.message, { v -> vm.update { it.copy(message = v) } }, label = { Text("Message") }, supportingText = { Text("{action} becomes “log in” / “log out”") }, modifier = Modifier.fillMaxWidth())
            SwitchRow("High priority (heads-up)", s.highPriority) { v -> vm.update { it.copy(highPriority = v) } }
            SwitchRow("Can be swiped away", s.dismissable, "Off keeps the reminder pinned until you confirm") { v -> vm.update { it.copy(dismissable = v) } }
        }

        Section("Attendance app") {
            Text(appLabel(ctx, s.attendancePkg) ?: "No app selected", style = MaterialTheme.typography.titleMedium)
            Button({ showApps = true }) { Text(if (s.attendancePkg.isBlank()) "Choose app" else "Change app") }
            SwitchRow("Try to open it at reminder time", s.autoLaunch, "Android may block this in the background; the notification always has an Open button") { v -> vm.update { it.copy(autoLaunch = v) } }
            Text("This app only opens your attendance app. It never submits attendance for you.", style = MaterialTheme.typography.bodySmall)
        }
    }

    if (showApps) {
        val apps by produceState(emptyList<AppInfo>()) { value = withContext(Dispatchers.IO) { launchableApps(ctx) } }
        AlertDialog(
            onDismissRequest = { showApps = false },
            confirmButton = { TextButton({ showApps = false }) { Text("Close") } },
            title = { Text("Select attendance app") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(apps) { a ->
                        Text(a.label, Modifier.fillMaxWidth().clickable { vm.update { it.copy(attendancePkg = a.pkg) }; showApps = false }.padding(vertical = 14.dp),
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        )
    }
}

@Composable
private fun ToneRow(label: String, uri: String, onPick: () -> Unit, onFile: () -> Unit, onPreview: () -> Unit) {
    Column {
        Text("$label: " + if (uri.isBlank()) "Default" else (Uri.parse(uri).lastPathSegment ?: "Custom"), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onPick) { Text("Tone") }
            OutlinedButton(onFile) { Text("File") }
            TextButton(onPreview) { Text("Preview") }
        }
    }
}

// ------------------------------------------------------------------ History
@Composable
fun HistoryScreen(vm: AppVm, s: Settings, all: List<Record>, today: LocalDate) {
    var range by remember { mutableStateOf("Week") }
    val from = when (range) {
        "Week" -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        "Month" -> today.withDayOfMonth(1)
        else -> LocalDate.MIN
    }
    val shown = all.filter { LocalDate.parse(it.date) >= from }
    val statuses = shown.map { statusOf(it, today) }
    val completed = statuses.count { it == "Completed" }; val missed = statuses.count { it == "Missed" }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { u -> if (u != null) vm.exportCsv(u) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("History", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Chips(listOf("Week", "Month", "All"), range, { if (it == "Week") "This week" else if (it == "Month") "This month" else "All time" }) { range = it }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Summary", style = MaterialTheme.typography.labelLarge)
                    Text("$completed completed • $missed missed • ${shown.size} days tracked", style = MaterialTheme.typography.titleMedium)
                    val closed = completed + missed
                    if (closed > 0) Text("Completion rate: ${completed * 100 / closed}%")
                }
            }
            Spacer(Modifier.height(4.dp))
            OutlinedButton({ export.launch("attendance-history.csv") }, enabled = all.isNotEmpty()) { Text("Export all history to CSV") }
        }
        items(shown, key = { it.date }) { r ->
            val st = statusOf(r, today)
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row { Text(r.date, Modifier.weight(1f), fontWeight = FontWeight.Bold); Text(st, color = if (st == "Missed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                    Text("Login: scheduled ${r.loginScheduled?.let { fmtMin(it, s.clock24) } ?: "—"} • confirmed ${r.loginConfirmed?.let { fmtMillis(it, s.clock24) } ?: "—"}")
                    Text("Logout: scheduled ${r.logoutScheduled?.let { fmtMin(it, s.clock24) } ?: "—"} • confirmed ${r.logoutConfirmed?.let { fmtMillis(it, s.clock24) } ?: "—"}")
                }
            }
        }
        if (shown.isEmpty()) item { Text("No records yet. Days appear here once a reminder fires or you confirm.") }
    }
}

// ----------------------------------------------------------------- Settings
@Composable
fun SettingsScreen(vm: AppVm, s: Settings) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var confirmReset by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) vm.backup(u) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.restore(u) }
    val notifOk = remember(tick) { Perm.notifications(ctx) }
    val exactOk = remember(tick) { Perm.exact(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Section("Appearance") {
            SwitchRow("24-hour clock", s.clock24) { v -> vm.update { it.copy(clock24 = v) } }
            Chips(ThemeMode.values().toList(), s.theme, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { t -> vm.update { it.copy(theme = t) } }
        }

        Section("Permissions") {
            Text("Notifications: " + if (notifOk) "allowed ✓" else "not allowed")
            if (!notifOk) Button({
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                else ctx.startActivity(Intent(AS.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AS.EXTRA_APP_PACKAGE, ctx.packageName))
            }) { Text("Allow notifications") }
            Text("Exact alarms: " + if (exactOk) "allowed ✓" else "not allowed")
            Text("Needed so reminders fire at the exact minute you set. Without it Android may delay them.", style = MaterialTheme.typography.bodySmall)
            if (!exactOk && Build.VERSION.SDK_INT >= 31) Button({
                ctx.startActivity(Intent(AS.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
            }) { Text("Allow exact alarms") }
            OutlinedButton({ ctx.startActivity(Intent(AS.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }) { Text("Do Not Disturb access") }
            Text("In Do Not Disturb, Android may silence or suppress vibration. Grant access or allow this app as an exception.", style = MaterialTheme.typography.bodySmall)
        }

        Section("Reliability & battery") {
            SwitchRow("Re-arm reminders after restart", s.startOnBoot) { v -> vm.update { it.copy(startOnBoot = v) } }
            Text("Some manufacturers (Xiaomi, Oppo, Vivo, Samsung, OnePlus, Huawei) aggressively stop background apps. Set this app to “Unrestricted” / “Don't optimise” battery usage and enable auto-start if your phone has that option. Android and device makers can still limit background vibration, so keep notifications on as a fallback.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ ctx.startActivity(Intent(AS.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) { Text("Open battery optimisation settings") }
            OutlinedButton({ ctx.startActivity(Intent(AS.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }) { Text("Open app info") }
        }

        Section("Backup & reset") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ backup.launch("never-miss-backup.json") }) { Text("Backup") }
                OutlinedButton({ restore.launch(arrayOf("*/*")) }) { Text("Restore") }
            }
            OutlinedButton({ confirmReset = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Reset all settings") }
            Text("All data stays on this device. No account or server is used.", style = MaterialTheme.typography.bodySmall)
        }
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset settings?") },
        text = { Text("Schedules, alerts and preferences return to defaults. Attendance history is kept.") },
        confirmButton = { TextButton({ vm.reset(); confirmReset = false }) { Text("Reset") } },
        dismissButton = { TextButton({ confirmReset = false }) { Text("Cancel") } }
    )
}
