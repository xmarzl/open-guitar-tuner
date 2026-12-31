package io.github.xmarzl.openguitartuner

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout

class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var view: TunerView
    private var picker: PickerView? = null
    private val engine = AudioEngine(::onPitch)
    private val updater by lazy { Updater(applicationContext, ::startActivity, ::showUpdateStatus) }

    private var tuning = Tuning.ALL.first()
    private var referenceHz = 440
    private var permissionAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getPreferences(MODE_PRIVATE)
        val savedName = prefs.getString(KEY_TUNING, null)
        tuning = Tuning.ALL.firstOrNull { it.name == savedName } ?: Tuning.ALL.first()
        referenceHz = prefs.getInt(KEY_REFERENCE, 440).coerceIn(MIN_REFERENCE, MAX_REFERENCE)

        view = TunerView(this)
        view.onTuningClick = ::chooseTuning
        view.onHertzClick = ::chooseReference
        view.onBodyClick = ::onBodyClick
        root = FrameLayout(this)
        root.addView(view)
        setContentView(root)
        applySettings()
        hideSystemBars()

        view.onFooterClick = ::checkForUpdate
        showUpdateStatus(null)
        if (savedInstanceState == null && !BuildConfig.DEBUG) updater.checkAndInstall()
    }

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
        engine.stop()
        view.showPitch(null)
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
        view.hint = getString(if (engine.start()) R.string.hint_listening else R.string.hint_mic_error)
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
            view.showPitch(null)
            return
        }
        val match = tuning.nearest(hz, referenceHz.toFloat())
        if (tuning.isChromatic) {
            // No fixed strings: show the detected note between its neighbours.
            view.stringLabels = (match.note - 2..match.note + 3).map { Tuning.noteName(it) }
            view.showPitch(hz, 2, match.cents)
        } else {
            view.showPitch(hz, match.stringIndex, match.cents)
        }
    }

    private fun applySettings() {
        view.tuningName = tuning.name
        view.stringLabels = tuning.labels()
        view.referenceHz = referenceHz
    }

    private fun chooseTuning() {
        val items = Tuning.ALL.map {
            PickerView.Item(it.name, if (it.isChromatic) getString(R.string.all_notes) else it.labels().joinToString("  "))
        }
        showPicker(getString(R.string.dialog_tuning), items, Tuning.ALL.indexOf(tuning)) { which ->
            tuning = Tuning.ALL[which]
            getPreferences(MODE_PRIVATE).edit().putString(KEY_TUNING, tuning.name).apply()
            applySettings()
        }
    }

    private fun chooseReference() {
        val values = (MIN_REFERENCE..MAX_REFERENCE).toList()
        val items = values.map { PickerView.Item("$it Hz") }
        showPicker(getString(R.string.dialog_hertz), items, values.indexOf(referenceHz)) { which ->
            referenceHz = values[which]
            getPreferences(MODE_PRIVATE).edit().putInt(KEY_REFERENCE, referenceHz).apply()
            applySettings()
        }
    }

    private fun showPicker(title: String, items: List<PickerView.Item>, selected: Int, onPick: (Int) -> Unit) {
        picker?.dismiss()
        picker = PickerView(this, title, items, selected, onPick).also { root.addView(it) }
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
        const val KEY_TUNING = "tuning_name"
        const val KEY_REFERENCE = "reference"
        const val MIN_REFERENCE = 415
        const val MAX_REFERENCE = 466
    }
}
