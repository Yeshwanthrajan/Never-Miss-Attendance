package com.nevermiss.attendance.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

enum class Kind { LOGIN, LOGOUT }
enum class VibPattern { SHORT, LONG, DOUBLE, CUSTOM }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Times are minutes-of-day per weekday (index 0 = Monday … 6 = Sunday); -1 means "no reminder that day". */
data class Settings(
    val loginEnabled: Boolean = true,
    val logoutEnabled: Boolean = true,
    val loginTimes: List<Int> = List(7) { if (it < 5) 9 * 60 else -1 },
    val logoutTimes: List<Int> = List(7) { if (it < 5) 18 * 60 else -1 },
    val holidays: Set<String> = emptySet(),
    val extraWorkDays: Set<String> = emptySet(),
    // Vibration (default ON)
    val vibEnabled: Boolean = true,
    val vibPattern: VibPattern = VibPattern.DOUBLE,
    val vibDurationMs: Int = 600,
    val vibPauseMs: Int = 800,
    val repeatMin: Int = 5,
    val snoozeMin: Int = 5,
    // Sound (default OFF)
    val soundEnabled: Boolean = false,
    val loginSound: String = "",
    val logoutSound: String = "",
    val volume: Int = 80,
    // Attendance app
    val attendancePkg: String = "",
    val autoLaunch: Boolean = true,
    // Notification
    val title: String = "Time to {action}",
    val message: String = "Open your attendance app and {action} now.",
    val highPriority: Boolean = true,
    val dismissable: Boolean = false,
    // General
    val clock24: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val startOnBoot: Boolean = true,
) {
    /** Reminder time for [kind] on [d], or null when no reminder applies (off, non-working day or holiday). */
    fun timeFor(kind: Kind, d: LocalDate): Int? {
        if (!(if (kind == Kind.LOGIN) loginEnabled else logoutEnabled)) return null
        val ds = d.toString()
        if (ds in holidays) return null
        val list = if (kind == Kind.LOGIN) loginTimes else logoutTimes
        val base = list[d.dayOfWeek.value - 1]
        if (base >= 0) return base
        if (ds in extraWorkDays) return list.firstOrNull { it >= 0 } ?: if (kind == Kind.LOGIN) 540 else 1080
        return null
    }

    fun fill(t: String, kind: Kind) =
        t.replace("{action}", if (kind == Kind.LOGIN) "log in" else "log out")
}

// ---------------------------------------------------------------- DataStore
private val Context.ds by preferencesDataStore("settings")

object Store {
    private fun b(n: String) = booleanPreferencesKey(n)
    private fun i(n: String) = intPreferencesKey(n)
    private fun s(n: String) = stringPreferencesKey(n)
    private fun ss(n: String) = stringSetPreferencesKey(n)
    private fun dec(v: String?, d: List<Int>) =
        v?.split(",")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 7 } ?: d

    private fun Preferences.toSettings(): Settings {
        val d = Settings()
        return Settings(
            loginEnabled = this[b("loginEnabled")] ?: d.loginEnabled,
            logoutEnabled = this[b("logoutEnabled")] ?: d.logoutEnabled,
            loginTimes = dec(this[s("loginTimes")], d.loginTimes),
            logoutTimes = dec(this[s("logoutTimes")], d.logoutTimes),
            holidays = this[ss("holidays")] ?: d.holidays,
            extraWorkDays = this[ss("extraWorkDays")] ?: d.extraWorkDays,
            vibEnabled = this[b("vibEnabled")] ?: d.vibEnabled,
            vibPattern = this[s("vibPattern")]?.let { runCatching { VibPattern.valueOf(it) }.getOrNull() } ?: d.vibPattern,
            vibDurationMs = this[i("vibDurationMs")] ?: d.vibDurationMs,
            vibPauseMs = this[i("vibPauseMs")] ?: d.vibPauseMs,
            repeatMin = this[i("repeatMin")] ?: d.repeatMin,
            snoozeMin = this[i("snoozeMin")] ?: d.snoozeMin,
            soundEnabled = this[b("soundEnabled")] ?: d.soundEnabled,
            loginSound = this[s("loginSound")] ?: d.loginSound,
            logoutSound = this[s("logoutSound")] ?: d.logoutSound,
            volume = this[i("volume")] ?: d.volume,
            attendancePkg = this[s("attendancePkg")] ?: d.attendancePkg,
            autoLaunch = this[b("autoLaunch")] ?: d.autoLaunch,
            title = this[s("title")] ?: d.title,
            message = this[s("message")] ?: d.message,
            highPriority = this[b("highPriority")] ?: d.highPriority,
            dismissable = this[b("dismissable")] ?: d.dismissable,
            clock24 = this[b("clock24")] ?: d.clock24,
            theme = this[s("theme")]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            startOnBoot = this[b("startOnBoot")] ?: d.startOnBoot,
        )
    }

    private fun MutablePreferences.put(x: Settings) {
        this[b("loginEnabled")] = x.loginEnabled
        this[b("logoutEnabled")] = x.logoutEnabled
        this[s("loginTimes")] = x.loginTimes.joinToString(",")
        this[s("logoutTimes")] = x.logoutTimes.joinToString(",")
        this[ss("holidays")] = x.holidays
        this[ss("extraWorkDays")] = x.extraWorkDays
        this[b("vibEnabled")] = x.vibEnabled
        this[s("vibPattern")] = x.vibPattern.name
        this[i("vibDurationMs")] = x.vibDurationMs
        this[i("vibPauseMs")] = x.vibPauseMs
        this[i("repeatMin")] = x.repeatMin
        this[i("snoozeMin")] = x.snoozeMin
        this[b("soundEnabled")] = x.soundEnabled
        this[s("loginSound")] = x.loginSound
        this[s("logoutSound")] = x.logoutSound
        this[i("volume")] = x.volume
        this[s("attendancePkg")] = x.attendancePkg
        this[b("autoLaunch")] = x.autoLaunch
        this[s("title")] = x.title
        this[s("message")] = x.message
        this[b("highPriority")] = x.highPriority
        this[b("dismissable")] = x.dismissable
        this[b("clock24")] = x.clock24
        this[s("theme")] = x.theme.name
        this[b("startOnBoot")] = x.startOnBoot
    }

    fun settings(c: Context): Flow<Settings> = c.ds.data.map { it.toSettings() }
    suspend fun update(c: Context, f: (Settings) -> Settings) {
        c.ds.edit { p -> p.put(f(p.toSettings())) }
    }
    suspend fun reset(c: Context) { c.ds.edit { it.clear() } }

    suspend fun backup(c: Context): String {
        val o = JSONObject()
        c.ds.data.first().asMap().forEach { (k, v) ->
            o.put(k.name, if (v is Set<*>) JSONArray(v.toList()) else v)
        }
        return o.toString(2)
    }

    suspend fun restore(c: Context, json: String) {
        val o = JSONObject(json)
        c.ds.edit { p ->
            p.clear()
            o.keys().forEach { k ->
                when (val v = o.get(k)) {
                    is Boolean -> p[booleanPreferencesKey(k)] = v
                    is Int -> p[intPreferencesKey(k)] = v
                    is String -> p[stringPreferencesKey(k)] = v
                    is JSONArray -> p[stringSetPreferencesKey(k)] = (0 until v.length()).map { v.getString(it) }.toSet()
                }
            }
        }
    }
}

// --------------------------------------------------------------------- Room
@Entity(tableName = "records")
data class Record(
    @PrimaryKey val date: String,
    val loginScheduled: Int? = null,
    val loginConfirmed: Long? = null,
    val logoutScheduled: Int? = null,
    val logoutConfirmed: Long? = null,
)

@Dao
interface RecordDao {
    @Query("SELECT * FROM records WHERE date = :d") suspend fun get(d: String): Record?
    @Query("SELECT * FROM records ORDER BY date DESC") fun observeAll(): Flow<List<Record>>
    @Upsert suspend fun upsert(r: Record)
}

@Database(entities = [Record::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): RecordDao
    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(c: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "attendance.db").build().also { inst = it }
        }
    }
}
