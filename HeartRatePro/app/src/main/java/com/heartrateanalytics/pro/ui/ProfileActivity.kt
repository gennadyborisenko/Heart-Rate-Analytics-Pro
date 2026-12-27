package com.heartrateanalytics.pro.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.heartrateanalytics.pro.R
import com.heartrateanalytics.pro.databinding.ActivityProfileBinding
import com.heartrateanalytics.pro.util.ActivityLevel
import com.heartrateanalytics.pro.util.HrSettings
import androidx.lifecycle.lifecycleScope
import com.heartrateanalytics.pro.data.AppDatabase
import com.heartrateanalytics.pro.util.StrideLength
import kotlinx.coroutines.launch
import com.heartrateanalytics.pro.util.ThemePrefs
import com.heartrateanalytics.pro.util.PulseZoneCalculator

/**
 * One-time (and re-openable) profile screen: name, age, height, weight, resting HR,
 * training level -> derived max HR and Karvonen zones, plus lap length and the
 * "BLE remote marks a lap" switch.
 */
class ProfileActivity : BaseActivity() {

    private lateinit var binding: ActivityProfileBinding
    private lateinit var settings: HrSettings
    private var updatingAutoField = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.root)
        settings = HrSettings(this)

        binding.toolbarProfile.setNavigationOnClickListener { finish() }
        fillFromSettings()

        binding.switchAutoMaxHr.setOnCheckedChangeListener { _, checked ->
            binding.etMaxHr.isEnabled = !checked
            binding.tilMaxHr.isEnabled = !checked
            if (checked) {
                binding.etMaxHr.setText(HrSettings.estimateMaxHr(ageInput()).toString())
            }
            updatePreview()
        }
        binding.toggleActivity.addOnButtonCheckedListener { _, _, _ -> updatePreview() }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updatePreview()
        }
        listOf(binding.etAge, binding.etHeight, binding.etWeight, binding.etRestingHr, binding.etMaxHr)
            .forEach { it.addTextChangedListener(watcher) }

        binding.btnSaveProfile.setOnClickListener { save() }
        binding.btnRemoteHelp.setOnClickListener {
            startActivity(Intent(this, RemoteHelpActivity::class.java))
        }
        binding.cardLanguage.setOnClickListener { showLanguageDialog() }
        binding.cardTheme.setOnClickListener { showThemeDialog() }
        binding.cardStride.setOnClickListener { showStrideDialog() }
        updatePreview()
    }

    override fun onResume() {
        super.onResume()
        binding.tvLanguageValue.text = currentLanguageLabel()
        binding.tvThemeValue.text = currentThemeLabel()
        renderStride()
    }

    private fun strideModelOf(calibrations: List<com.heartrateanalytics.pro.data.StepCalibration>) =
        StrideLength.model(calibrations.map { StrideLength.Sample(it.distanceMeters, it.steps, it.cadenceSpm) })

    private fun renderStride() {
        lifecycleScope.launch {
            val calibrations = AppDatabase.getInstance(applicationContext).hrDao().getCalibrations()
            val model = strideModelOf(calibrations)
            binding.tvStrideValue.text = if (model == null) {
                getString(R.string.stride_none)
            } else {
                getString(R.string.stride_value, formatStep(model.stepLength), model.samples)
            }
        }
    }

    private fun showStrideDialog() {
        lifecycleScope.launch {
            val dao = AppDatabase.getInstance(applicationContext).hrDao()
            val model = strideModelOf(dao.getCalibrations())
            val message = if (model == null) {
                getString(R.string.stride_help_empty)
            } else {
                getString(
                    R.string.stride_help,
                    formatStep(model.stepLength),
                    model.samples,
                    formatStep(model.spread)
                )
            }
            val builder = MaterialAlertDialogBuilder(this@ProfileActivity)
                .setTitle(R.string.stride_title)
                .setMessage(message)
                .setPositiveButton(R.string.close, null)
            if (model != null) {
                builder.setNeutralButton(R.string.clear_calibrations) { _, _ ->
                    lifecycleScope.launch {
                        dao.clearCalibrations()
                        renderStride()
                    }
                }
            }
            builder.show()
        }
    }

    private fun formatStep(meters: Double): String =
        String.format(resources.configuration.locales[0], "%.2f", meters)

    private fun currentThemeLabel(): String = when (ThemePrefs.mode(this)) {
        ThemePrefs.LIGHT -> getString(R.string.theme_light)
        ThemePrefs.DARK -> getString(R.string.theme_dark)
        else -> getString(R.string.theme_system)
    }

    private fun showThemeDialog() {
        val modes = intArrayOf(ThemePrefs.SYSTEM, ThemePrefs.LIGHT, ThemePrefs.DARK)
        val labels = arrayOf(
            getString(R.string.theme_system),
            getString(R.string.theme_light),
            getString(R.string.theme_dark)
        )
        val selected = modes.indexOf(ThemePrefs.mode(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.theme_title)
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                ThemePrefs.setMode(this, modes[which])
                binding.tvThemeValue.text = currentThemeLabel()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun currentLanguageLabel(): String {
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        return when {
            tags.isEmpty() -> getString(R.string.language_system)
            tags.startsWith("zh") -> "中文（简体）"
            tags.startsWith("en") -> "English"
            else -> "Русский"
        }
    }

    private fun showLanguageDialog() {
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val selected = when {
            tags.isEmpty() -> 0
            tags.startsWith("zh") -> 3
            tags.startsWith("en") -> 2
            else -> 1
        }
        val labels = arrayOf(
            getString(R.string.language_system),
            "Русский",
            "English",
            "中文（简体）"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.language_title)
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                val locales = when (which) {
                    0 -> LocaleListCompat.getEmptyLocaleList()
                    1 -> LocaleListCompat.forLanguageTags("ru")
                    2 -> LocaleListCompat.forLanguageTags("en")
                    else -> LocaleListCompat.forLanguageTags("zh-CN")
                }
                AppCompatDelegate.setApplicationLocales(locales)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun fillFromSettings() {
        binding.etName.setText(settings.userName)
        binding.etAge.setText(settings.age.toString())
        binding.etHeight.setText(settings.heightCm.toString())
        binding.etWeight.setText(settings.weightKg.toString())
        binding.etRestingHr.setText(settings.rhr.toString())
        binding.etLapLength.setText(settings.lapLengthMeters.toString())

        binding.switchAutoMaxHr.isChecked = settings.maxHrIsAuto
        binding.etMaxHr.setText(settings.maxHr.toString())
        binding.etMaxHr.isEnabled = settings.maxHrIsAuto
        binding.tilMaxHr.isEnabled = settings.maxHrIsAuto

        binding.toggleActivity.check(
            when (settings.activityLevel) {
                ActivityLevel.LOW -> R.id.btnActivityLow
                ActivityLevel.MEDIUM -> R.id.btnActivityMedium
                ActivityLevel.HIGH -> R.id.btnActivityHigh
            }
        )
        binding.switchLapKeys.isChecked = settings.lapKeyEnabled
    }

    private fun ageInput(): Int = binding.etAge.text?.toString()?.toIntOrNull() ?: settings.age

    private fun selectedActivity(): ActivityLevel = when (binding.toggleActivity.checkedButtonId) {
        R.id.btnActivityLow -> ActivityLevel.LOW
        R.id.btnActivityHigh -> ActivityLevel.HIGH
        else -> ActivityLevel.MEDIUM
    }

    private fun calculatorFromInputs(): PulseZoneCalculator {
        val age = ageInput()
        val rhr = binding.etRestingHr.text?.toString()?.toIntOrNull() ?: settings.rhr
        val maxHr = if (binding.switchAutoMaxHr.isChecked) {
            HrSettings.estimateMaxHr(age)
        } else {
            binding.etMaxHr.text?.toString()?.toIntOrNull() ?: HrSettings.estimateMaxHr(age)
        }
        return PulseZoneCalculator(maxHr, rhr, selectedActivity())
    }

    private fun updatePreview() {
        // In auto mode the Max HR field mirrors the age-based estimate, so editing
        // the age must refresh it (guarded to avoid a TextWatcher loop).
        if (binding.switchAutoMaxHr.isChecked && !updatingAutoField) {
            val estimate = HrSettings.estimateMaxHr(ageInput()).toString()
            if (binding.etMaxHr.text?.toString() != estimate) {
                updatingAutoField = true
                binding.etMaxHr.setText(estimate)
                updatingAutoField = false
            }
        }

        val calc = calculatorFromInputs()
        val height = binding.etHeight.text?.toString()?.toIntOrNull() ?: settings.heightCm
        val weight = binding.etWeight.text?.toString()?.toIntOrNull() ?: settings.weightKg

        if (height in 100..230 && weight in 30..250) {
            val bmi = weight / ((height / 100.0) * (height / 100.0))
            binding.tvBmi.text = UiText.bmi(this, bmi, bmiCategory(bmi))
        } else {
            binding.tvBmi.text = ""
        }

        val age = ageInput()
        val maxHr = if (binding.switchAutoMaxHr.isChecked) {
            HrSettings.estimateMaxHr(age)
        } else {
            binding.etMaxHr.text?.toString()?.toIntOrNull() ?: HrSettings.estimateMaxHr(age)
        }
        val header = if (binding.switchAutoMaxHr.isChecked) {
            getString(R.string.profile_preview_auto, maxHr, age)
        } else {
            getString(R.string.profile_preview_manual, maxHr)
        }
        val zones = (0..5).joinToString("\n") { zone ->
            "${UiText.zoneLabel(this, zone)}: ${UiText.zoneRange(this, calc, zone)}"
        }
        binding.tvZonePreview.text = "$header\n$zones"
    }

    private fun bmiCategory(bmi: Double): String = when {
        bmi < 18.5 -> getString(R.string.bmi_low)
        bmi < 25.0 -> getString(R.string.bmi_normal)
        bmi < 30.0 -> getString(R.string.bmi_high)
        else -> getString(R.string.bmi_obese)
    }

    private fun save() {
        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val age = binding.etAge.text?.toString()?.toIntOrNull()
        val height = binding.etHeight.text?.toString()?.toIntOrNull()
        val weight = binding.etWeight.text?.toString()?.toIntOrNull()
        val rhr = binding.etRestingHr.text?.toString()?.toIntOrNull()
        val lapLength = binding.etLapLength.text?.toString()?.toIntOrNull()
        val manualMax = if (binding.switchAutoMaxHr.isChecked) {
            null
        } else {
            binding.etMaxHr.text?.toString()?.toIntOrNull()
        }

        var valid = true
        if (age == null || age !in 10..100) {
            binding.tilAge.error = getString(R.string.profile_error_age)
            valid = false
        } else {
            binding.tilAge.error = null
        }
        if (height == null || height !in 100..230) {
            binding.tilHeight.error = getString(R.string.profile_error_height)
            valid = false
        } else {
            binding.tilHeight.error = null
        }
        if (weight == null || weight !in 30..250) {
            binding.tilWeight.error = getString(R.string.profile_error_weight)
            valid = false
        } else {
            binding.tilWeight.error = null
        }
        if (rhr == null || rhr !in 30..120) {
            binding.tilRestingHr.error = getString(R.string.profile_error_rhr)
            valid = false
        } else {
            binding.tilRestingHr.error = null
        }
        if (!binding.switchAutoMaxHr.isChecked && (manualMax == null || manualMax !in 100..230)) {
            binding.tilMaxHr.error = getString(R.string.profile_error_max_hr)
            valid = false
        } else {
            binding.tilMaxHr.error = null
        }
        if (lapLength == null || lapLength !in 20..5000) {
            binding.tilLapLength.error = getString(R.string.profile_error_lap)
            valid = false
        } else {
            binding.tilLapLength.error = null
        }
        if (!valid || age == null || height == null || weight == null || rhr == null || lapLength == null) {
            Toast.makeText(this, R.string.profile_fix_errors, Toast.LENGTH_SHORT).show()
            return
        }

        settings.saveProfile(
            name = name,
            ageValue = age,
            height = height,
            weight = weight,
            restingHr = rhr,
            activity = selectedActivity(),
            maxHrValue = manualMax,
            lapLength = lapLength,
            lapKeys = binding.switchLapKeys.isChecked
        )
        Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show()
        finish()
    }
}
