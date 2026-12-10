package com.nevermiss.attendance.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nevermiss.attendance.alarm.Scheduler
import com.nevermiss.attendance.data.*
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DashboardScreen(vm: AppVm, s: Settings, records: List<Record>, now: ZonedDateTime, goSettings: () -> Unit) {
    val ctx = LocalContext.current
    val today = now.toLocalDate()
    val rec = records.firstOrNull { it.date == today.toString() }
    val loginT = s.timeFor(Kind.LOGIN, today); val logoutT = s.timeFor(Kind.LOGOUT, today)
    val loginDone = rec?.loginConfirmed != null; val logoutDone = rec?.logoutConfirmed != null
    val total = listOf(loginT, logoutT).count { it != null }
    val done = (if (loginT != null && loginDone) 1 else 0) + (if (logoutT != null && logoutDone) 1 else 0)
    val next = Kind.values().mapNotNull { k -> Scheduler.nextTrigger(s, k, now)?.let { k to it } }.minByOrNull { it.second }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(today.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(today.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())), style = MaterialTheme.typography.titleLarge)

        if (!Perm.notifications(ctx) || !Perm.exact(ctx)) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Reminders may be late or silent", fontWeight = FontWeight.Bold)
                    Text("Notification or exact-alarm permission is missing.")
                    TextButton(goSettings) { Text("Fix in Settings") }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Today's summary", style = MaterialTheme.typography.labelLarge)
                Text(
                    when { total == 0 -> "No reminders scheduled today"; done == total -> "All done ✓"; else -> "$done of $total completed" },
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold
                )
                Text("Login reminder: ${loginT?.let { fmtMin(it, s.clock24) } ?: "—"}   •   Logout reminder: ${logoutT?.let { fmtMin(it, s.clock24) } ?: "—"}")
                Text(
                    "Next reminder: " + (next?.let { (k, t) ->
                        (if (k == Kind.LOGIN) "Login" else "Logout") + " · " +
                            t.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())) + " " + fmtMin(t.hour * 60 + t.minute, s.clock24)
                    } ?: "none scheduled")
                )
            }
        }

        ActivityCard("Morning Login", Icons.AutoMirrored.Filled.Login, loginT, s.clock24, loginDone, rec?.loginConfirmed, "I've Logged In") { vm.confirm(Kind.LOGIN) }
        ActivityCard("Evening Logout", Icons.AutoMirrored.Filled.Logout, logoutT, s.clock24, logoutDone, rec?.logoutConfirmed, "I've Logged Out") { vm.confirm(Kind.LOGOUT) }

        OutlinedButton({ openApp(ctx, s.attendancePkg) }, Modifier.fillMaxWidth().height(52.dp), enabled = s.attendancePkg.isNotBlank()) {
            Icon(Icons.Default.OpenInNew, null); Spacer(Modifier.width(8.dp))
            Text(if (s.attendancePkg.isBlank()) "Choose an attendance app in Alerts" else "Open ${appLabel(ctx, s.attendancePkg) ?: "attendance app"}")
        }
    }
}

@Composable
fun ActivityCard(title: String, icon: ImageVector, min: Int?, is24: Boolean, done: Boolean, at: Long?, button: String, onConfirm: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null); Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                AssistChip(onClick = {}, label = { Text(if (done) "Completed" else "Pending") },
                    colors = AssistChipDefaults.assistChipColors(containerColor = if (done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer))
            }
            Text(if (min != null) fmtMin(min, is24) else "Not scheduled today", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            if (done && at != null) Text("Confirmed at ${fmtMillis(at, is24)}", color = MaterialTheme.colorScheme.primary)
            Button(onConfirm, Modifier.fillMaxWidth().height(56.dp), enabled = !done) {
                Text(if (done) "Done ✓" else button, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

// ----------------------------------------------------------------- Schedule
private val dayNames = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

@Composable
fun ScheduleScreen(vm: AppVm, s: Settings) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Schedule", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        DaySchedule("Login reminders", s.loginEnabled, { v -> vm.update { it.copy(loginEnabled = v) } }, s.loginTimes, 540, s.clock24) { t -> vm.update { it.copy(loginTimes = t) } }
        DaySchedule("Logout reminders", s.logoutEnabled, { v -> vm.update { it.copy(logoutEnabled = v) } }, s.logoutTimes, 1080, s.clock24) { t -> vm.update { it.copy(logoutTimes = t) } }
        DateListSection("Holidays (no reminders)", s.holidays) { n -> vm.update { it.copy(holidays = n) } }
        DateListSection("Exceptional working days (reminders even on days off)", s.extraWorkDays) { n -> vm.update { it.copy(extraWorkDays = n) } }
        Text("Times follow your phone's current time zone.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DaySchedule(title: String, enabled: Boolean, onEnabled: (Boolean) -> Unit, times: List<Int>, defMin: Int, is24: Boolean, onTimes: (List<Int>) -> Unit) {
    var editing by remember { mutableStateOf<Int?>(null) }
    Section(title) {
        SwitchRow("Enabled", enabled, onChange = onEnabled)
        if (enabled) dayNames.forEachIndexed { i, d ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(d, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (times[i] >= 0) TextButton({ editing = i }) { Text(fmtMin(times[i], is24), style = MaterialTheme.typography.titleMedium) }
                Switch(times[i] >= 0, { on -> onTimes(times.toMutableList().also { it[i] = if (on) (times.firstOrNull { t -> t >= 0 } ?: defMin) else -1 }) })
            }
        }
        editing?.let { i ->
            TimePickerDialog(times[i], is24, { editing = null }) { m -> onTimes(times.toMutableList().also { it[i] = m }); editing = null }
        }
    }
}

@Composable
private fun DateListSection(title: String, dates: Set<String>, onChange: (Set<String>) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    Section(title) {
        if (dates.isEmpty()) Text("None added", style = MaterialTheme.typography.bodySmall)
        dates.sorted().forEach { d ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d, Modifier.weight(1f))
                IconButton({ onChange(dates - d) }) { Icon(Icons.Default.Delete, "Remove $d") }
            }
        }
        OutlinedButton({ adding = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add date") }
        if (adding) DatePickerDlg({ adding = false }) { d: LocalDate -> onChange(dates + d.toString()); adding = false }
    }
}
