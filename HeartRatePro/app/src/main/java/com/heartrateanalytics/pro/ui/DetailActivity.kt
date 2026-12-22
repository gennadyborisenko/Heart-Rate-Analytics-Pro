package com.heartrateanalytics.pro.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.data.HeartRateRecord
import com.heartrateanalytics.pro.databinding.ActivityDetailBinding
import com.heartrateanalytics.pro.util.CsvExporter
import com.heartrateanalytics.pro.util.HrSettings
import com.heartrateanalytics.pro.util.PulseZoneCalculator
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

class DetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetailBinding
    private lateinit var viewModel: DetailViewModel
    private var sessionId: Long = -1L
    private var currentRecords: List<HeartRateRecord> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        viewModel = ViewModelProvider(this)[DetailViewModel::class.java]

        sessionId = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
        binding.toolbarDetail.setNavigationOnClickListener { finish() }
        ChartHelper.setupChart(binding.chartDetail)
        binding.chartDetail.setTouchEnabled(true)
        binding.chartDetail.isDragEnabled = true
        binding.chartDetail.setScaleEnabled(true)

        binding.btnShareCsv.setOnClickListener { shareCsv() }
        binding.btnShareChart.setOnClickListener { shareChart() }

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
                    render(state.session, state.records)
                }
            }
        }
    }

    private fun render(session: com.heartrateanalytics.pro.data.SessionEntity, records: List<HeartRateRecord>) {
        val calc = PulseZoneCalculator(HrSettings(this).maxHr, HrSettings(this).rhr)
        binding.tvDetailDate.text = CsvExporter.formatDateTime(session.startedAt)
        binding.tvDetailMeta.text = getString(
            R.string.session_details_meta,
            CsvExporter.formatDuration((session.endedAt - session.startedAt).coerceAtLeast(0)),
            records.size
        )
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
    }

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
                "${calc.zoneShortLabel(zone)}: $percent%"
            }
        }.joinToString(" · ")
    }

    private fun shareCsv() {
        val session = viewModel.state.value.session ?: return
        val records = viewModel.state.value.records
        if (records.isEmpty()) {
            Toast.makeText(this, R.string.no_records, Toast.LENGTH_SHORT).show()
            return
        }
        val file = try {
            val path = session.csvPath
            if (path != null && File(path).exists()) {
                File(path)
            } else {
                CsvExporter.export(this, session.id, records)
            }
        } catch (_: Exception) {
            Toast.makeText(this, R.string.csv_error, Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share_chooser)))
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
        val file = try {
            val dir = File(cacheDir, "shared").apply { mkdirs() }
            val outFile = File(dir, "hr_session_${session.id}.png")
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            outFile
        } catch (_: Exception) {
            Toast.makeText(this, R.string.chart_error, Toast.LENGTH_SHORT).show()
            return
        }
        val uri: Uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share_chooser)))
    }

    companion object {
        const val EXTRA_SESSION_ID = "extra_session_id"
    }
}
