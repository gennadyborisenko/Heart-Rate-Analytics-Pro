package com.heartrateanalytics.pro.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.heartrateanalytics.pro.data.AppDatabase
import com.heartrateanalytics.pro.data.HeartRateRecord
import com.heartrateanalytics.pro.data.LapEntity
import com.heartrateanalytics.pro.data.SessionEntity
import com.heartrateanalytics.pro.util.HrSettings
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
