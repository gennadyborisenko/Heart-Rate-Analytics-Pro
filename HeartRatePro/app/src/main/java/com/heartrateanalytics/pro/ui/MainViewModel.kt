package com.heartrateanalytics.pro.ui



import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.heartrateanalytics.pro.data.AppDatabase
import com.heartrateanalytics.pro.data.SessionEntity
import com.heartrateanalytics.pro.service.BleStateHolder
import com.heartrateanalytics.pro.util.HrSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val settings = HrSettings(application)

    val bleState = BleStateHolder.state
    val liveSamples = BleStateHolder.liveSamples
    val foundDevices = BleStateHolder.foundDevices
    val isScanning = BleStateHolder.isScanning

    private val _tick = MutableStateFlow(System.currentTimeMillis())
    val tick: StateFlow<Long> = _tick.asStateFlow()

    private val _maxHr = MutableStateFlow(settings.maxHr)
    val maxHr: StateFlow<Int> = _maxHr.asStateFlow()

    private val _rhr = MutableStateFlow(settings.rhr)
    val rhr: StateFlow<Int> = _rhr.asStateFlow()

    val sessions: StateFlow<List<SessionEntity>> = db.hrDao().observeSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            while (true) {
                _tick.value = System.currentTimeMillis()
                kotlinx.coroutines.delay(500)
            }
        }
    }

    fun saveSettings(max: Int, rhrValue: Int) {
        settings.maxHr = max
        settings.rhr = rhrValue
        _maxHr.value = settings.maxHr
        _rhr.value = settings.rhr
    }
}
