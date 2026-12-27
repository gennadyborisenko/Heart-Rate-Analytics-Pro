package com.heartrateanalytics.pro.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.heartrateanalytics.pro.data.AppDatabase
import com.heartrateanalytics.pro.data.HeartRateRecord
import com.heartrateanalytics.pro.data.LapEntity
import com.heartrateanalytics.pro.data.SessionEntity
import com.heartrateanalytics.pro.data.StepCalibration
import com.heartrateanalytics.pro.util.Cadence
import com.heartrateanalytics.pro.util.HrSettings
import com.heartrateanalytics.pro.util.StrideLength
import com.heartrateanalytics.pro.util.TrainingFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val session: SessionEntity? = null,
    val records: List<HeartRateRecord> = emptyList(),
    val laps: List<LapEntity> = emptyList()
)

class DetailViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    fun load(sessionId: Long) {
        viewModelScope.launch {
            val session = db.hrDao().getSession(sessionId)
            val records = db.hrDao().getRecordsForSession(sessionId)
            val laps = db.hrDao().getLaps(sessionId)
            _state.value = DetailUiState(
                loading = false,
                session = session,
                records = records,
                laps = laps
            )
        }
    }

    /** Learned step length from every calibration run so far. */
    suspend fun strideModel(): StrideLength.Model? =
        StrideLength.model(
            db.hrDao().getCalibrations().map {
                StrideLength.Sample(it.distanceMeters, it.steps, it.cadenceSpm)
            }
        )

    suspend fun calibrationFor(sessionId: Long): StepCalibration? =
        db.hrDao().getCalibrationForSession(sessionId)

    /**
     * Stores a calibration for this session: the distance is what the user actually covered
     * (a measured stadium loop), the steps come from the pedometer.
     */
    suspend fun saveCalibration(sessionId: Long, distanceMeters: Int, steps: Int, durationMs: Long) {
        val cadence = Cadence.average(steps, durationMs)
        db.hrDao().insertCalibration(
            StepCalibration(
                createdAt = System.currentTimeMillis(),
                sessionId = sessionId,
                distanceMeters = distanceMeters,
                steps = steps,
                durationMs = durationMs,
                cadenceSpm = cadence
            )
        )
    }

    /**
     * File base name for exports: `train_<user>_<date>_<n>` where n is the ordinal of
     * the workout within its own day.
     */
    suspend fun baseNameForSession(sessionId: Long): String? {
        val session = db.hrDao().getSession(sessionId) ?: return null
        val number = TrainingFiles.numberFor(db.hrDao(), session.startedAt)
        val user = HrSettings(getApplication()).userName
        return TrainingFiles.baseName(user, session.startedAt, number)
    }
}
