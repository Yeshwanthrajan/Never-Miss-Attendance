package com.nevermiss.attendance.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.nevermiss.attendance.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime

object Scheduler {
    const val ACTION_FIRE = "com.nevermiss.attendance.FIRE"
    const val ACTION_REPEAT = "com.nevermiss.attendance.REPEAT"
    const val ACTION_CONFIRM = "com.nevermiss.attendance.CONFIRM"
    const val ACTION_SNOOZE = "com.nevermiss.attendance.SNOOZE"

    private fun am(c: Context) = c.getSystemService(AlarmManager::class.java)

    fun actionPi(c: Context, action: String, kind: Kind, code: Int, date: String? = null): PendingIntent =
        PendingIntent.getBroadcast(
            c, code + kind.ordinal,
            Intent(c, AlarmReceiver::class.java).setAction(action).putExtra("kind", kind.name)
                .apply { if (date != null) putExtra("date", date) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /** Next reminder for [kind] strictly after [from], using the device's current time zone. */
    fun nextTrigger(s: Settings, kind: Kind, from: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
        for (n in 0..400L) {
            val d = from.toLocalDate().plusDays(n)
            val m = s.timeFor(kind, d) ?: continue
            val t = d.atTime(m / 60, m % 60).atZone(from.zone)
            if (t.isAfter(from)) return t
        }
        return null
    }

    private fun set(c: Context, at: Long, p: PendingIntent) {
        val a = am(c)
        try {
            if (Build.VERSION.SDK_INT < 31 || a.canScheduleExactAlarms())
                a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
            else a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) // inexact fallback
        } catch (e: SecurityException) {
            a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        }
    }

    fun scheduleAll(c: Context, s: Settings, from: ZonedDateTime = ZonedDateTime.now()) {
        Kind.values().forEach { k ->
            val p = actionPi(c, ACTION_FIRE, k, 0)
            am(c).cancel(p)
            nextTrigger(s, k, from)?.let { set(c, it.toInstant().toEpochMilli(), p) }
        }
    }

    fun scheduleRepeat(c: Context, kind: Kind, afterMin: Int) =
        set(c, System.currentTimeMillis() + afterMin * 60_000L, actionPi(c, ACTION_REPEAT, kind, 10))

    fun cancelRepeat(c: Context, kind: Kind) = am(c).cancel(actionPi(c, ACTION_REPEAT, kind, 10))
}

object Actions {
    suspend fun markScheduled(c: Context, kind: Kind, d: LocalDate, s: Settings) {
        val dao = AppDb.get(c).dao()
        val old = dao.get(d.toString()) ?: Record(d.toString())
        val m = s.timeFor(kind, d) ?: return
        dao.upsert(if (kind == Kind.LOGIN) old.copy(loginScheduled = m) else old.copy(logoutScheduled = m))
    }

    suspend fun isDone(c: Context, kind: Kind, d: LocalDate): Boolean {
        val r = AppDb.get(c).dao().get(d.toString()) ?: return false
        return (if (kind == Kind.LOGIN) r.loginConfirmed else r.logoutConfirmed) != null
    }

    /** Records the confirmation, then stops vibration, sound and all pending repeats for that activity. */
    suspend fun confirm(c: Context, kind: Kind, d: LocalDate = LocalDate.now()) {
        val s = Store.settings(c).first()
        val dao = AppDb.get(c).dao()
        val old = dao.get(d.toString()) ?: Record(d.toString())
        val now = System.currentTimeMillis()
        val sched = s.timeFor(kind, d)
        dao.upsert(
            if (kind == Kind.LOGIN) old.copy(loginScheduled = old.loginScheduled ?: sched, loginConfirmed = now)
            else old.copy(logoutScheduled = old.logoutScheduled ?: sched, logoutConfirmed = now)
        )
        Scheduler.cancelRepeat(c, kind)
        if (ReminderService.active == kind) ReminderService.stop(c)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val kind = runCatching { Kind.valueOf(i.getStringExtra("kind") ?: "") }.getOrNull() ?: return
        val action = i.action
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val s = Store.settings(c).first()
                val today = LocalDate.now()
                when (action) {
                    Scheduler.ACTION_CONFIRM ->
                        Actions.confirm(c, kind, i.getStringExtra("date")?.let(LocalDate::parse) ?: today)
                    Scheduler.ACTION_SNOOZE -> {
                        // Snooze silences the alert and re-alerts later. It NEVER marks the activity completed.
                        ReminderService.stop(c)
                        Scheduler.scheduleRepeat(c, kind, s.snoozeMin)
                    }
                    else -> { // FIRE or REPEAT
                        if (action == Scheduler.ACTION_FIRE) {
                            Scheduler.scheduleAll(c, s, ZonedDateTime.now().plusMinutes(1)) // queue tomorrow's alarm
                            Actions.markScheduled(c, kind, today, s)
                        }
                        if (!Actions.isDone(c, kind, today)) ReminderService.startSafely(c, s, kind)
                    }
                }
            } finally { pending.finish() }
        }
    }
}

/** Re-arms alarms after reboot, app update, clock change, time-zone change or exact-alarm permission change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val s = Store.settings(c).first()
                if (i.action != Intent.ACTION_BOOT_COMPLETED || s.startOnBoot) Scheduler.scheduleAll(c, s)
            } finally { pending.finish() }
        }
    }
}
