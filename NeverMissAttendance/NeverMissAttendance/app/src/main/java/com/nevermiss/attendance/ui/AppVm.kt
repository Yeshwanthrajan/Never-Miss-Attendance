package com.nevermiss.attendance.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nevermiss.attendance.alarm.Actions
import com.nevermiss.attendance.alarm.Scheduler
import com.nevermiss.attendance.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate

class AppVm(private val app: Application) : AndroidViewModel(app) {
    val settings = Store.settings(app).stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    val records = AppDb.get(app).dao().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init { viewModelScope.launch { Scheduler.scheduleAll(app, Store.settings(app).first()) } }

    private suspend fun reschedule() = Scheduler.scheduleAll(app, Store.settings(app).first())

    fun update(f: (Settings) -> Settings) = viewModelScope.launch {
        Store.update(app, f); reschedule()
    }

    fun confirm(kind: Kind) = viewModelScope.launch { Actions.confirm(app, kind) }

    fun exportCsv(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val text = csv(records.value, settings.value.clock24, LocalDate.now())
        app.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
    }

    fun backup(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val text = Store.backup(app)
        app.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
    }

    fun restore(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val text = app.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: return@launch
        runCatching { Store.restore(app, text); reschedule() }
    }

    fun reset() = viewModelScope.launch { Store.reset(app); reschedule() }
}
