package com.nevermiss.attendance.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nevermiss.attendance.alarm.Notifier
import com.nevermiss.attendance.data.Record
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

fun fmtMin(m: Int, is24: Boolean): String =
    LocalTime.of(m / 60, m % 60).format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a", Locale.getDefault()))

fun fmtMillis(ms: Long, is24: Boolean): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a", Locale.getDefault()))

fun statusOf(r: Record, today: LocalDate): String {
    val sched = listOf(r.loginScheduled, r.logoutScheduled).count { it != null }
    val done = listOf(r.loginConfirmed, r.logoutConfirmed).count { it != null }
    return when {
        sched > 0 && done >= sched -> "Completed"
        sched == 0 && done > 0 -> "Completed"
        r.date == today.toString() -> "Pending"
        else -> "Missed"
    }
}

fun csv(recs: List<Record>, is24: Boolean, today: LocalDate): String {
    fun m(x: Int?) = x?.let { fmtMin(it, is24) } ?: ""
    fun t(x: Long?) = x?.let { fmtMillis(it, is24) } ?: ""
    val sb = StringBuilder("Date,Login Scheduled,Login Confirmed,Logout Scheduled,Logout Confirmed,Status\n")
    recs.sortedBy { it.date }.forEach {
        sb.append("${it.date},${m(it.loginScheduled)},${t(it.loginConfirmed)},${m(it.logoutScheduled)},${t(it.logoutConfirmed)},${statusOf(it, today)}\n")
    }
    return sb.toString()
}

object Perm {
    fun notifications(c: Context) =
        if (Build.VERSION.SDK_INT >= 33)
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        else NotificationManagerCompat.from(c).areNotificationsEnabled()

    fun exact(c: Context) = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
}

data class AppInfo(val label: String, val pkg: String)

fun launchableApps(c: Context): List<AppInfo> {
    val pm = c.packageManager
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(i, 0)
        .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != c.packageName }
        .distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
}

fun appLabel(c: Context, pkg: String): String? = if (pkg.isBlank()) null else
    runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()

fun openApp(c: Context, pkg: String): Boolean = Notifier.launchApp(c, pkg)
