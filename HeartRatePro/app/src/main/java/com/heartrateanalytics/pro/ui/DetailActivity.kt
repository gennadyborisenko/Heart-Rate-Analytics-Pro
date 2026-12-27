package com.heartrateanalytics.pro.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.data.HeartRateRecord
import com.heartrateanalytics.pro.data.LapEntity
import com.heartrateanalytics.pro.databinding.ActivityDetailBinding
import com.heartrateanalytics.pro.util.CsvExporter
import com.heartrateanalytics.pro.util.HrSettings
import com.heartrateanalytics.pro.util.PulseZoneCalculator
import com.heartrateanalytics.pro.util.TrainingFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt
import com.heartrateanalytics.pro.data.SessionEntity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class DetailActivity : BaseActivity() {

    private lateinit var binding: ActivityDetailBinding
    private lateinit var viewModel: DetailViewModel
    private var sessionId: Long = -1L
    private var currentRecords: List<HeartRateRecord> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.root)
        viewModel = ViewModelProvider(this)[DetailViewModel::class.java]

        sessionId = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
        binding.toolbarDetail.setNavigationOnClickListener { finish() }
        ChartHelper.setupChart(binding.chartDetail)
        binding.chartDetail.setTouchEnabled(true)
        binding.chartDetail.isDragEnabled = true
        binding.chartDetail.setScaleEnabled(true)

        binding.btnShareCsv.setOnClickListener { shareCsv() }
        binding.btnShareChart.setOnClickListener { shareChart() }
        binding.btnShareLaps.setOnClickListener { shareLaps() }

        viewModel.load(sessionId)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { state ->
                    if (state.loading) return@collect
                    val session = state.session
                    if (session == null) {
                        finish()
                        return@collect
                    }
                    currentRecords = state.records
                    render(state.session, state.records, state.laps)
                }
            }
        }
    }

    private fun render(
        session: com.heartrateanalytics.pro.data.SessionEntity,
        records: List<HeartRateRecord>,
        laps: List<LapEntity>
    ) {
        val settings = HrSettings(this)
        val calc = settings.zoneCalculator()
        binding.tvDetailDate.text = UiText.dateTime(this, session.startedAt)
        val kcal = CsvExporter.estimatedKcal(records, settings.weightKg)
        val meta = getString(
            R.string.detail_meta_with_kcal,
            CsvExporter.formatDuration((session.endedAt - session.startedAt).coerceAtLeast(0)),
            records.size,
            UiText.kcal(this, kcal)
        )
        binding.tvDetailMeta.text = if (session.stepsTotal > 0) {
            meta + " · " + getString(R.string.detail_steps, session.stepsTotal)
        } else {
            meta
        }
        binding.tvDetailDuration.text = CsvExporter.formatDuration(
            (session.endedAt - session.startedAt).coerceAtLeast(0)
        )
        val avg = if (records.isNotEmpty()) {
            records.map { it.heartRate }.average().toInt()
        } else {
            session.avgHr
        }
        val max = records.maxOfOrNull { it.heartRate } ?: session.maxHr
        binding.tvDetailAvg.text = avg.toString()
        binding.tvDetailMax.text = max.toString()
        binding.tvDetailZones.text = buildZoneDistribution(records, calc)

        if (records.isEmpty()) {
            binding.tvDetailAvg.text = "—"
            binding.tvDetailMax.text = "—"
        }
        ChartHelper.renderSession(binding.chartDetail, records)
        renderLaps(laps)
        renderStride(session)
    }

    /**
     * Shows the distance implied by the learned step length and lets the user mark this workout
     * as a calibration run: on a stadium lap the distance is known exactly, so steps turn into a
     * measured step length.
     */
    private fun renderStride(session: SessionEntity) {
        lifecycleScope.launch {
            val model = viewModel.strideModel()
            val calibrated = viewModel.calibrationFor(session.id)
            val hasSteps = session.stepsTotal > 0
            binding.btnCalibrate.visibility = if (hasSteps) View.VISIBLE else View.GONE
            when {
                model == null || !hasSteps -> {
                    binding.tvStrideInfo.visibility = View.GONE
                }
                else -> {
                    val distance = model.distanceMeters(session.stepsTotal)
                    val text = getString(
                        R.string.stride_info,
                        UiText.distance(this@DetailActivity, distance),
                        formatStep(model.stepLength)
                    )
                    binding.tvStrideInfo.text = if (calibrated != null) {
                        text + " · " + getString(R.string.stride_calibrated)
                    } else {
                        text
                    }
                    binding.tvStrideInfo.visibility = View.VISIBLE
                }
            }
            binding.btnCalibrate.setOnClickListener { showCalibrationDialog(session) }
        }
    }

    private fun showCalibrationDialog(session: SessionEntity) {
        val density = resources.displayMetrics.density
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.calibrate_hint)
            setPadding((20 * density).toInt(), (16 * density).toInt(), (20 * density).toInt(), (8 * density).toInt())
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.calibrate_dialog_title)
            .setMessage(R.string.calibrate_message)
            .setView(input)
            .setPositiveButton(R.string.calibrate_save) { _, _ ->
                val meters = input.text.toString().trim().toIntOrNull()
                if (meters == null || meters <= 0) {
                    Toast.makeText(this, R.string.calibrate_invalid, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                lifecycleScope.launch {
                    viewModel.saveCalibration(
                        sessionId = session.id,
                        distanceMeters = meters,
                        steps = session.stepsTotal,
                        durationMs = (session.endedAt - session.startedAt).coerceAtLeast(0L)
                    )
                    val model = viewModel.strideModel()
                    if (model != null) {
                        Toast.makeText(
                            this@DetailActivity,
                            getString(R.string.calibrate_saved, formatStep(model.stepLength)),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    renderStride(session)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun formatStep(meters: Double): String =
        String.format(resources.configuration.locales[0], "%.2f", meters)

    private fun buildZoneDistribution(
        records: List<HeartRateRecord>,
        calc: PulseZoneCalculator
    ): String {
        if (records.isEmpty()) return getString(R.string.no_records)
        val total = records.size.toDouble()
        return (0..5).mapNotNull { zone ->
            val count = records.count { it.zone == zone }
            if (count == 0) {
                null
            } else {
                val percent = (count / total * 100).roundToInt()
                "${UiText.zoneShortLabel(this, zone)}: $percent%"
            }
        }.joinToString(" · ")
    }

    private fun renderLaps(laps: List<LapEntity>) {
        binding.llLaps.removeAllViews()
        if (laps.isEmpty()) {
            binding.tvLapsSummary.text = getString(R.string.detail_laps_none)
            binding.btnShareLaps.visibility = View.GONE
            return
        }
        val totalMeters = laps.maxOf { it.distanceMeters }
        binding.tvLapsSummary.text = getString(
            R.string.detail_laps_summary,
            laps.size,
            UiText.distance(this, totalMeters)
        )
        binding.btnShareLaps.visibility = View.VISIBLE
        for (lap in laps) {
            val row = TextView(this).apply {
                text = if (lap.steps > 0) {
                    getString(
                        R.string.lap_row_cadence,
                        lap.number,
                        CsvExporter.formatDuration(lap.splitMs),
                        lap.avgHr,
                        lap.steps,
                        lap.cadenceSpm
                    )
                } else {
                    getString(
                        R.string.lap_row,
                        lap.number,
                        CsvExporter.formatDuration(lap.splitMs),
                        lap.avgHr
                    )
                }
                setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.text_primary))
                textSize = 13f
                setPadding(0, dp(6), 0, dp(6))
            }
            binding.llLaps.addView(row)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun shareCsv() {
        val session = viewModel.state.value.session ?: return
        val records = viewModel.state.value.records
        if (records.isEmpty()) {
            Toast.makeText(this, R.string.no_records, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val baseName = viewModel.baseNameForSession(session.id) ?: return@launch
            val file = try {
                withContext(Dispatchers.IO) {
                    CsvExporter.export(
                        this@DetailActivity,
                        TrainingFiles.samplesFileName(baseName),
                        records
                    )
                }
            } catch (_: Exception) {
                Toast.makeText(this@DetailActivity, R.string.csv_error, Toast.LENGTH_SHORT).show()
                return@launch
            }
            shareFile(file, "text/csv")
        }
    }

    private fun shareFile(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share_chooser)))
    }

    private fun shareLaps() {
        val session = viewModel.state.value.session ?: return
        val laps = viewModel.state.value.laps
        if (laps.isEmpty()) {
            Toast.makeText(this, R.string.detail_laps_none, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val baseName = viewModel.baseNameForSession(session.id) ?: return@launch
            val file = try {
                withContext(Dispatchers.IO) {
                    CsvExporter.exportLaps(
                        this@DetailActivity,
                        TrainingFiles.lapsFileName(baseName),
                        laps
                    )
                }
            } catch (_: Exception) {
                Toast.makeText(this@DetailActivity, R.string.csv_error, Toast.LENGTH_SHORT).show()
                return@launch
            }
            shareFile(file, "text/csv")
        }
    }

    private fun shareChart() {
        val session = viewModel.state.value.session ?: return
        val bitmap = try {
            binding.chartDetail.chartBitmap
        } catch (_: Exception) {
            null
        }
        if (bitmap == null) {
            Toast.makeText(this, R.string.chart_error, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val baseName = viewModel.baseNameForSession(session.id)
            val file = try {
                withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, "shared").apply { mkdirs() }
                    val name = if (baseName != null) "$baseName.png" else "train_${session.id}.png"
                    val outFile = File(dir, name)
                    FileOutputStream(outFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    outFile
                }
            } catch (_: Exception) {
                Toast.makeText(this@DetailActivity, R.string.chart_error, Toast.LENGTH_SHORT).show()
                return@launch
            }
            shareFile(file, "image/png")
        }
    }

    companion object {
        const val EXTRA_SESSION_ID = "extra_session_id"
    }
}
