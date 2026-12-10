package com.nevermiss.attendance.alarm

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nevermiss.attendance.MainActivity
import com.nevermiss.attendance.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Foreground service that keeps the vibration pattern looping until the user confirms.
 * Every repeat-interval alarm restarts it (re-notify + re-attempt app launch).
 */
class ReminderService : Service() {
    companion object {
        @Volatile var active: Kind? = null
        fun stop(c: Context) { c.stopService(Intent(c, ReminderService::class.java)) }

        fun startSafely(c: Context, s: Settings, kind: Kind) {
            try {
                ContextCompat.startForegroundService(c, Intent(c, ReminderService::class.java).putExtra("kind", kind.name))
            } catch (e: Exception) {
                // Background start blocked by the OS or OEM: degrade to a plain notification + one vibration burst.
                try { NotificationManagerCompat.from(c).notify(Notifier.id(kind), Notifier.build(c, s, kind)) } catch (_: SecurityException) {}
                if (s.vibEnabled) Haptics.start(c, s)
                Scheduler.scheduleRepeat(c, kind, s.repeatMin)
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val kind = runCatching { Kind.valueOf(intent?.getStringExtra("kind") ?: "") }.getOrDefault(Kind.LOGIN)
        val s = runBlocking { Store.settings(this@ReminderService).first() }
        val n = Notifier.build(this, s, kind)
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(Notifier.id(kind), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(Notifier.id(kind), n)
        active = kind

        Haptics.stop(this); Player.halt()
        if (s.vibEnabled) Haptics.start(this, s)
        if (s.soundEnabled) Player.play(this, if (kind == Kind.LOGIN) s.loginSound else s.logoutSound, s.volume, false)
        if (s.autoLaunch) Notifier.launchApp(this, s.attendancePkg) // may be blocked; the notification has an Open action
        Scheduler.scheduleRepeat(this, kind, s.repeatMin)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Haptics.stop(this); Player.halt(); active = null
        super.onDestroy()
    }
}

object Notifier {
    fun id(k: Kind) = 1001 + k.ordinal

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        // Vibration/sound are played by the service (so users can customise them freely);
        // channels are silent because channel settings can't be changed after creation.
        listOf("rem_high" to NotificationManager.IMPORTANCE_HIGH, "rem_default" to NotificationManager.IMPORTANCE_DEFAULT)
            .forEach { (cid, imp) ->
                nm.createNotificationChannel(NotificationChannel(cid, "Attendance reminders (${if (imp == NotificationManager.IMPORTANCE_HIGH) "high" else "default"} priority)", imp).apply {
                    setSound(null, null); enableVibration(false)
                })
            }
    }

    fun launchIntent(c: Context, pkg: String): Intent? =
        if (pkg.isBlank()) null else c.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun launchApp(c: Context, pkg: String): Boolean {
        val i = launchIntent(c, pkg) ?: return false
        return try { c.startActivity(i); true } catch (e: Exception) { false }
    }

    fun build(c: Context, s: Settings, kind: Kind): Notification {
        ensureChannels(c)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = launchIntent(c, s.attendancePkg)?.let { PendingIntent.getActivity(c, 300 + kind.ordinal, it, flags) }
        val main = PendingIntent.getActivity(c, 400, Intent(c, MainActivity::class.java), flags)
        val date = java.time.LocalDate.now().toString()
        val b = NotificationCompat.Builder(c, if (s.highPriority) "rem_high" else "rem_default")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(s.fill(s.title, kind))
            .setContentText(s.fill(s.message, kind))
            .setStyle(NotificationCompat.BigTextStyle().bigText(s.fill(s.message, kind)))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(if (s.highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setOngoing(!s.dismissable)
            .setAutoCancel(false)
            .setContentIntent(main)
            .addAction(0, if (kind == Kind.LOGIN) "I've Logged In" else "I've Logged Out",
                Scheduler.actionPi(c, Scheduler.ACTION_CONFIRM, kind, 100, date))
            .addAction(0, "Snooze ${s.snoozeMin} min", Scheduler.actionPi(c, Scheduler.ACTION_SNOOZE, kind, 200))
        if (open != null) {
            b.addAction(0, "Open Attendance App", open)
            if (s.autoLaunch) b.setFullScreenIntent(open, true) // helps launch when screen is off, where permitted
        }
        return b.build()
    }
}

object Haptics {
    private fun vib(c: Context): Vibrator =
        if (Build.VERSION.SDK_INT >= 31) c.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

    @Suppress("DEPRECATION")
    fun start(c: Context, s: Settings) {
        val v = vib(c)
        if (!v.hasVibrator()) return
        val pause = s.vibPauseMs.toLong()
        val t: LongArray = when (s.vibPattern) {
            VibPattern.SHORT -> longArrayOf(0, 300, pause)
            VibPattern.LONG -> longArrayOf(0, 1500, pause)
            VibPattern.DOUBLE -> longArrayOf(0, 300, 150, 300, pause)
            VibPattern.CUSTOM -> longArrayOf(0, s.vibDurationMs.toLong(), pause)
        }
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        v.cancel()
        v.vibrate(VibrationEffect.createWaveform(t, 0), attrs) // repeat index 0 = loop until cancel()
    }

    fun stop(c: Context) = vib(c).cancel()
}

object Player {
    private var mp: MediaPlayer? = null
    fun play(c: Context, uri: String, volume: Int, loop: Boolean) {
        halt()
        val u = if (uri.isBlank()) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) else Uri.parse(uri)
        mp = try {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(c, u); isLooping = loop
                val v = volume / 100f; setVolume(v, v)
                prepare(); start()
            }
        } catch (e: Exception) { null }
    }
    fun halt() {
        mp?.let { runCatching { it.stop() }; it.release() }
        mp = null
    }
}
