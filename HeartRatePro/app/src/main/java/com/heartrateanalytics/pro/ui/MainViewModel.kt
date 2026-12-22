package com.heartrateanalytics.pro.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.heartrateanalytics.pro.data.AppDatabase
import com.heartrateanalytics.pro.data.SessionEntity
import com.heartrateanalytics.pro.service.BleStateHolder
import com.heartrateanalytics.pro.util.ActivityLevel
import com.heartrateanalytics.pro.util.HrSettings
import com.heartrateanalytics.pro.util.PulseZoneCalculator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Snapshot of the editable user profile used by the main screen. */
data class ProfileUi(
    val name: String = "",
    val maxHr: Int = HrSettings.DEFAULT_MAX_HR,
    val rhr: Int = HrSettings.DEFAULT_RHR,
    val activity: ActivityLevel = ActivityLevel.MEDIUM,
    val maxHrIsAuto: Boolean = true,
    val lapLengthMeters: Int = HrSettings.DEFAULT_LAP_LENGTH_M,
    val lapKeyEnabled: Boolean = true,
    val bmi: Double = 0.0
) {
    fun zoneCalculator(): PulseZoneCalculator = PulseZoneCalculator(maxHr, rhr, activity)

    companion object {
        fun from(settings: HrSettings): ProfileUi = ProfileUi(
            name = settings.userName,
            maxHr = settings.maxHr,
            rhr = settings.rhr,
            activity = settings.activityLevel,
            maxHrIsAuto = settings.maxHrIsAuto,
            lapLengthMeters = settings.lapLengthMeters,
            lapKeyEnabled = settings.lapKeyEnabled,
            bmi = settings.bmi
        )
    }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val settings = HrSettings(application)

    val bleState = BleStateHolder.state
    val liveSamples = BleStateHolder.liveSamples
    val foundDevices = BleStateHolder.foundDevices
    val isScanning = BleStateHolder.isScanning

    private val _tick = MutableStateFlow(System.currentTimeMillis())
    val tick: StateFlow<Long> = _tick.asStateFlow()

    private val _profile = MutableStateFlow(ProfileUi.from(settings))
    val profile: StateFlow<ProfileUi> = _profile.asStateFlow()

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

    /** Re-reads preferences after the profile screen changed them. */
    fun refreshProfile() {
        _profile.value = ProfileUi.from(settings)
    }

    fun smartZoneCalculator(): PulseZoneCalculator = settings.zoneCalculator()
}
