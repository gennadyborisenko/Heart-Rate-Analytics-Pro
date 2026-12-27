package com.heartrateanalytics.pro.ui

import android.graphics.Color
import androidx.core.content.ContextCompat
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.Description
import com.github.mikephil.charting.components.Legend
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.data.HeartRateRecord
import com.heartrateanalytics.pro.service.SamplePoint

object ChartHelper {

    private fun lineColor(chart: LineChart): Int =
        ContextCompat.getColor(chart.context, R.color.chart_line)

    private fun gridColor(chart: LineChart): Int =
        ContextCompat.getColor(chart.context, R.color.chart_grid)

    private fun textColor(chart: LineChart): Int =
        ContextCompat.getColor(chart.context, R.color.chart_text)

    fun setupChart(chart: LineChart) {
        chart.apply {
            description = Description().apply { text = "" }
            setNoDataText(context.getString(R.string.no_chart_data))
            setNoDataTextColor(textColor(chart))
            setTouchEnabled(false)
            setDrawGridBackground(false)
            setDrawBorders(false)
            legend.isEnabled = false
            axisRight.isEnabled = false

            axisLeft.apply {
                this.textColor = textColor(chart)
                this.textSize = 10f
                this.gridColor = gridColor(chart)
                this.axisLineColor = gridColor(chart)
                setDrawAxisLine(false)
                setLabelCount(5, true)
            }

            xAxis.apply {
                position = XAxis.XAxisPosition.BOTTOM
                this.textColor = textColor(chart)
                this.textSize = 10f
                this.gridColor = gridColor(chart)
                this.axisLineColor = gridColor(chart)
                setDrawGridLines(false)
                setDrawAxisLine(true)
                granularity = 1f
                setLabelCount(4, true)
            }
        }
    }

    fun renderLive(chart: LineChart, samples: List<SamplePoint>) {
        if (samples.isEmpty()) {
            chart.clear()
            chart.invalidate()
            return
        }
        val start = samples.first().timestamp
        val entries = samples.mapIndexed { index, p ->
            Entry(index.toFloat(), p.hr.toFloat(), p.zone)
        }
        val dataSet = LineDataSet(entries, chart.context.getString(R.string.chart_legend_pulse)).apply {
            color = lineColor(chart)
            lineWidth = 2.5f
            setDrawCircles(false)
            setDrawValues(false)
            mode = LineDataSet.Mode.CUBIC_BEZIER
            setDrawFilled(true)
            fillColor = lineColor(chart)
            fillAlpha = 30
        }
        chart.data = LineData(dataSet)

        val first = samples.first()
        val last = samples.last()
        chart.xAxis.valueFormatter = object : com.github.mikephil.charting.formatter.ValueFormatter() {
            override fun getFormattedValue(value: Float): String {
                val idx = value.toInt()
                if (idx < 0 || idx >= samples.size) return ""
                val sec = ((samples[idx].timestamp - start) / 1000).coerceAtLeast(0)
                return if (sec >= 3600) {
                    "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60)
                } else {
                    "%d:%02d".format(sec / 60, sec % 60)
                }
            }
        }

        val minHr = (samples.minOf { it.hr } - 10).coerceAtLeast(30)
        val maxHr = (samples.maxOf { it.hr } + 10).coerceAtMost(230)
        chart.axisLeft.axisMinimum = minHr.toFloat()
        chart.axisLeft.axisMaximum = maxHr.toFloat()
        chart.notifyDataSetChanged()
        chart.moveViewToX((samples.size - 90).coerceAtLeast(0).toFloat())
        chart.invalidate()
    }

    fun renderSession(chart: LineChart, records: List<HeartRateRecord>) {
        if (records.isEmpty()) {
            chart.clear()
            chart.invalidate()
            return
        }
        val start = records.first().timestamp
        val entries = records.mapIndexed { index, r ->
            Entry(index.toFloat(), r.heartRate.toFloat(), r.zone)
        }
        val dataSet = LineDataSet(entries, chart.context.getString(R.string.chart_legend_pulse)).apply {
            color = lineColor(chart)
            lineWidth = 2f
            setDrawCircles(false)
            setDrawValues(false)
            mode = LineDataSet.Mode.CUBIC_BEZIER
            setDrawFilled(true)
            fillColor = lineColor(chart)
            fillAlpha = 30
        }
        chart.data = LineData(dataSet)

        chart.xAxis.valueFormatter = object : com.github.mikephil.charting.formatter.ValueFormatter() {
            override fun getFormattedValue(value: Float): String {
                val idx = value.toInt()
                if (idx < 0 || idx >= records.size) return ""
                val sec = ((records[idx].timestamp - start) / 1000).coerceAtLeast(0)
                return if (sec >= 3600) {
                    "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60)
                } else {
                    "%d:%02d".format(sec / 60, sec % 60)
                }
            }
        }

        val minHr = (records.minOf { it.heartRate } - 10).coerceAtLeast(30)
        val maxHr = (records.maxOf { it.heartRate } + 10).coerceAtMost(230)
        chart.axisLeft.axisMinimum = minHr.toFloat()
        chart.axisLeft.axisMaximum = maxHr.toFloat()
        chart.animateX(300)
        chart.invalidate()
    }
}
