# Never Miss Attendance

Personal Android reminder app (Kotlin, Jetpack Compose, Material 3, Room, DataStore, AlarmManager).

## Build
1. Open this folder in **Android Studio (Koala / 2024.1+)**; accept the Gradle sync (it creates the wrapper jar).
2. Run on a device/emulator (minSdk 26, targetSdk 34).
3. On first launch: Settings tab → allow Notifications, Exact alarms, and set battery to "Unrestricted".

## How it works
- `Scheduler` computes the next reminder per activity (per-weekday times, holidays, exceptional working days, current time zone) and arms an exact alarm (`setExactAndAllowWhileIdle`; inexact fallback if permission is missing).
- `AlarmReceiver` handles FIRE / REPEAT / CONFIRM / SNOOZE. FIRE re-arms tomorrow's alarm, logs the scheduled time in Room and starts `ReminderService`.
- `ReminderService` (foreground) loops a `VibrationEffect` waveform until you confirm, optionally plays sound, tries to open the attendance app, and arms a repeat alarm at your chosen interval.
- Confirm = writes the time to Room, cancels repeats, stops vibration. Snooze = silences and re-alerts later; it never marks completion.
- `BootReceiver` re-arms alarms after reboot, app update, clock or time-zone change.

## Honest limitations
- Android 10+ often blocks background activity launches, so auto-open may not happen; the notification always has an "Open Attendance App" action.
- OEM battery managers can kill background work. Vibration is not guaranteed to be uninterrupted.
- Do Not Disturb can suppress vibration unless granted access.
- WorkManager is included but not used: nothing here is deferrable, and alarms must be exact.
