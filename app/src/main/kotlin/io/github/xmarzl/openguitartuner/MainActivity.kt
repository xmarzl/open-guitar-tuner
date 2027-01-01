package io.github.xmarzl.openguitartuner

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.abs

class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var view: TunerView
    private var picker: PickerView? = null
    private var engine: AudioEngine? = null
    private val updater by lazy { Updater(applicationContext, ::startActivity, ::showUpdateStatus) }

    private var instrument = Instrument.ALL.first()
    private var tuning = instrument.standard
    private var referenceHz = 440
    private var lockedString = -1
    private var strumMode = false
    private var permissionAsked = false

    // The string currently held inside the green zone, and since when.
    private var steadyString = -1
    private var steadySince = 0L

    private val prefs get() = getPreferences(MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        Palette.current = if (prefs.getBoolean(KEY_DARK, systemDark)) Palette.DARK else Palette.LIGHT
        window.setBackgroundDrawable(ColorDrawable(Palette.current.paper))

        val savedInstrument = prefs.getString(KEY_INSTRUMENT, null)
        instrument = Instrument.ALL.firstOrNull { it.id == savedInstrument } ?: Instrument.ALL.first()
        tuning = savedTuning(instrument)
        referenceHz = prefs.getInt(KEY_REFERENCE, 440).coerceIn(MIN_REFERENCE, MAX_REFERENCE)

        view = TunerView(this)
        view.onInstrumentClick = ::chooseInstrument
        view.onTuningClick = ::chooseTuning
        view.onHertzClick = ::chooseReference
        view.onStringClick = ::toggleLock
        view.onBodyClick = ::onBodyClick
        view.onThemeClick = ::toggleTheme
        view.onSettingsClick = { showSettings() }
        view.trailEnabled = prefs.getBoolean(KEY_TRAIL, true)
        view.trailSeconds = prefs.getInt(KEY_TRAIL_SECONDS, 5).coerceIn(1, 10)
        view.onStrumClick = { setStrumMode(!strumMode) }
        root = FrameLayout(this)
        root.addView(view)
        setContentView(root)
        applySettings()
        hideSystemBars()

        view.onFooterClick = ::checkForUpdate
        showUpdateStatus(null)
        if (savedInstanceState == null && !BuildConfig.DEBUG) updater.checkAndInstall()
    }

    private fun savedTuning(instrument: Instrument): Tuning {
        val name = prefs.getString(tuningKey(instrument), null)
        return instrument.tunings.firstOrNull { it.name == name } ?: instrument.standard
    }

    // The guitar keeps the key it had before other instruments existed.
    private fun tuningKey(instrument: Instrument) =
        if (instrument.id == "guitar") KEY_TUNING else "${KEY_TUNING}_${instrument.id}"

    private fun showUpdateStatus(status: String?) {
        val text = status ?: getString(R.string.update_check)
        view.footer = "v${BuildConfig.VERSION_NAME}  ·  $text"
    }

    private fun checkForUpdate() {
        if (BuildConfig.DEBUG) {
            // Debug builds are signed with a different key and cannot be updated.
            showUpdateStatus(getString(R.string.update_debug))
            return
        }
        val download = updater.manualDownloadUrl
        if (download != null) {
            // Installing from inside the app failed: let the browser fetch the APK instead.
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(download)))
        } else {
            updater.checkAndInstall(manual = true)
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasMicPermission()) {
            startListening()
        } else if (!permissionAsked) {
            permissionAsked = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        } else {
            view.hint = getString(R.string.hint_permission)
        }
    }

    override fun onDestroy() {
        if (!BuildConfig.DEBUG) updater.release()
        super.onDestroy()
    }

    override fun onPause() {
        stopListening()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (code != REQUEST_MIC) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            view.hint = getString(R.string.hint_permission)
        }
    }

    private fun hasMicPermission() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun startListening() {
        stopListening()
        val a4 = referenceHz.toFloat()
        val targets = if (strumMode) tuning.notes.map { Tuning.frequency(it, a4) }.toFloatArray() else null
        val started = AudioEngine(instrument.lowRange, targets, ::onStrumStart, ::onStrum, ::onPitch)
        if (started.start()) {
            engine = started
            view.hint = getString(if (strumMode) R.string.hint_strum else R.string.hint_listening)
        } else {
            view.hint = getString(R.string.hint_mic_error)
        }
    }

    private fun stopListening() {
        engine?.stop()
        engine = null
        view.showPitch(null)
    }

    private fun onBodyClick() {
        if (hasMicPermission()) return
        if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        } else {
            // Denied for good: only the system settings can grant it now.
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        }
    }

    private fun onPitch(hz: Float?) {
        if (hz == null) {
            steadyString = -1
            view.showPitch(null)
            view.warning = tensionWarning()
            return
        }
        val a4 = referenceHz.toFloat()
        if (tuning.isChromatic) {
            // No fixed strings: show the detected note between its neighbours.
            val match = tuning.nearest(hz, a4)
            view.stringLabels = (match.note - 2..match.note + 3).map { Tuning.noteName(it) }
            view.showPitch(hz, 2, match.cents)
            return
        }

        val match = if (lockedString >= 0) tuning.against(lockedString, hz, a4) else tuning.nearest(hz, a4)
        view.showPitch(hz, match.stringIndex, match.cents)
        trackTuned(match)

        // A pinned string far above its target is being overtightened.
        view.warning = if (lockedString >= 0 && match.cents > OVERTIGHT_CENTS) {
            getString(R.string.warning_overtight)
        } else {
            tensionWarning()
        }
    }

    private fun setStrumMode(on: Boolean) {
        strumMode = on
        applySettings()
        if (hasMicPermission()) startListening()
    }

    /** Strings sharing notes or octaves in pairs cannot be told apart in one chord. */
    private fun canStrum() = prefs.getBoolean(KEY_STRUM, false) && !tuning.isChromatic && tuning.notes.size <= 7

    private fun onStrumStart() {
        view.hint = getString(R.string.hint_strum_ringing)
    }

    private fun onStrum(cents: List<Float?>) {
        view.clearTuned()
        if (cents.all { it == null }) {
            view.hint = getString(R.string.hint_strum_failed)
            return
        }
        view.showStrum(cents)
        cents.forEachIndexed { i, c ->
            if (c != null && abs(c) <= TunerView.IN_TUNE_CENTS) view.setTuned(i, true)
        }
        view.hint = getString(R.string.hint_strum_done)
    }

    /** Circles a string once it has stayed in the green zone for a moment. */
    private fun trackTuned(match: Tuning.Match) {
        val now = SystemClock.uptimeMillis()
        if (abs(match.cents) <= TunerView.IN_TUNE_CENTS) {
            if (steadyString != match.stringIndex) {
                steadyString = match.stringIndex
                steadySince = now
            } else if (now - steadySince >= STEADY_MILLIS) {
                view.setTuned(match.stringIndex, true)
            }
        } else {
            steadyString = -1
            if (abs(match.cents) > DETUNED_CENTS) view.setTuned(match.stringIndex, false)
        }
    }

    /** Warning text if this tuning pulls strings clearly above the instrument's standard pitch. */
    private fun tensionWarning(tuning: Tuning = this.tuning): String {
        val raised = tuning.raisedAbove(instrument.standard)
        return if (raised >= WARN_SEMITONES) getString(R.string.warning_tension, raised) else ""
    }

    private fun toggleLock(index: Int) {
        if (tuning.isChromatic) return
        if (strumMode) setStrumMode(false) // go on to fine-tune the tapped string
        lockedString = if (lockedString == index) -1 else index
        view.lockedString = lockedString
        steadyString = -1
    }

    private fun applySettings() {
        lockedString = -1
        steadyString = -1
        if (!canStrum()) strumMode = false
        view.strumAvailable = canStrum()
        view.strumMode = strumMode
        view.clearTuned()
        view.clearTrail()
        view.lockedString = -1
        view.instrumentName = instrument.name
        view.tuningName = tuning.name
        view.stringCount = if (tuning.isChromatic) 6 else tuning.notes.size
        view.stringLabels = tuning.labels()
        view.referenceHz = referenceHz
        view.warning = tensionWarning()
    }

    private fun chooseInstrument() {
        val items = Instrument.ALL.map { PickerView.Item(it.name, it.standard.description()) }
        showPicker(getString(R.string.dialog_instrument), items, Instrument.ALL.indexOf(instrument)) { which ->
            instrument = Instrument.ALL[which]
            tuning = savedTuning(instrument)
            prefs.edit().putString(KEY_INSTRUMENT, instrument.id).apply()
            applySettings()
            if (hasMicPermission()) startListening() // the detection range depends on the instrument
        }
    }

    private fun chooseTuning() {
        val items = instrument.tunings.map {
            val notes = if (it.isChromatic) getString(R.string.all_notes) else it.description()
            val warning = tensionWarning(it)
            PickerView.Item(it.name, if (warning.isEmpty()) notes else "$notes\n$warning")
        }
        showPicker(getString(R.string.dialog_tuning), items, instrument.tunings.indexOf(tuning)) { which ->
            tuning = instrument.tunings[which]
            prefs.edit().putString(tuningKey(instrument), tuning.name).apply()
            applySettings()
            if (hasMicPermission()) startListening()
        }
    }

    private fun chooseReference() {
        val values = (MIN_REFERENCE..MAX_REFERENCE).toList()
        val items = values.map { PickerView.Item("$it Hz") }
        showPicker(getString(R.string.dialog_hertz), items, values.indexOf(referenceHz)) { which ->
            referenceHz = values[which]
            prefs.edit().putInt(KEY_REFERENCE, referenceHz).apply()
            applySettings()
            if (hasMicPermission()) startListening()
        }
    }

    /** Tapping a setting changes it and shows the list again. */
    private fun showSettings(fadeIn: Boolean = true) {
        fun onOff(on: Boolean) = getString(if (on) R.string.on else R.string.off)
        val strum = prefs.getBoolean(KEY_STRUM, false)
        val items = listOf(
            PickerView.Item(getString(R.string.setting_trail, onOff(view.trailEnabled)), getString(R.string.setting_trail_info)),
            PickerView.Item(getString(R.string.setting_trail_length, view.trailSeconds), getString(R.string.setting_trail_length_info)),
            PickerView.Item(getString(R.string.setting_strum, onOff(strum)), getString(R.string.setting_strum_info)),
        )
        showPicker(getString(R.string.settings), items, -1, fadeIn) { which ->
            when (which) {
                0 -> {
                    view.trailEnabled = !view.trailEnabled
                    prefs.edit().putBoolean(KEY_TRAIL, view.trailEnabled).apply()
                    showSettings(fadeIn = false)
                }
                1 -> chooseTrailLength()
                2 -> {
                    prefs.edit().putBoolean(KEY_STRUM, !strum).apply()
                    applySettings()
                    if (hasMicPermission()) startListening()
                    showSettings(fadeIn = false)
                }
            }
        }
    }

    private fun chooseTrailLength() {
        val items = (1..10).map { PickerView.Item(resources.getQuantityString(R.plurals.seconds, it, it)) }
        showPicker(getString(R.string.dialog_trail_length), items, view.trailSeconds - 1, fadeIn = false) { which ->
            view.trailSeconds = which + 1
            prefs.edit().putInt(KEY_TRAIL_SECONDS, which + 1).apply()
            showSettings(fadeIn = false)
        }
    }

    private fun showPicker(
        title: String, items: List<PickerView.Item>, selected: Int, fadeIn: Boolean = true, onPick: (Int) -> Unit,
    ) {
        picker?.dismiss()
        picker = PickerView(this, title, items, selected, fadeIn, onPick).also { root.addView(it) }
    }

    private fun toggleTheme() {
        Palette.current = if (Palette.current.dark) Palette.LIGHT else Palette.DARK
        prefs.edit().putBoolean(KEY_DARK, Palette.current.dark).apply()
        window.setBackgroundDrawable(ColorDrawable(Palette.current.paper))
        view.repaint()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val open = picker?.takeIf { it.parent != null }
        if (open != null) {
            open.dismiss()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    private companion object {
        const val REQUEST_MIC = 1
        const val KEY_INSTRUMENT = "instrument"
        const val KEY_TUNING = "tuning_name"
        const val KEY_REFERENCE = "reference"
        const val KEY_DARK = "dark"
        const val KEY_TRAIL = "trail"
        const val KEY_TRAIL_SECONDS = "trail_seconds"
        const val KEY_STRUM = "strum"
        const val MIN_REFERENCE = 415
        const val MAX_REFERENCE = 466

        const val STEADY_MILLIS = 700L
        const val DETUNED_CENTS = 12f
        const val OVERTIGHT_CENTS = 120f
        const val WARN_SEMITONES = 2
    }
}
