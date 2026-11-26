package dev.sample.startupref

import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity

object PathUi {
    @Volatile var shown: Boolean = false
    var onShown: (() -> Unit)? = null

    fun markShown() {
        shown = true
        onShown?.invoke()
    }
}

class PathActivity : FragmentActivity() {
    private lateinit var pathFragment: PathFragment

    override fun onCreate(savedInstanceState: Bundle?) {
        val started = SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        val extra = intent?.getStringExtra("mode")
        val selected = (application as StartupRefApp).mode.name
        if (extra != null && extra != selected) {
            Log.i(Measure.TAG, "REF_MODE_MISMATCH extra=$extra file=$selected")
        }
        setContentView(R.layout.activity_path)
        findViewById<TextView>(R.id.heading).text = "Starting ($selected)"
        pathFragment = PathFragment()
        val notes = NotesFragment()
        val settings = SettingsFragment()
        supportFragmentManager.beginTransaction()
            .add(R.id.container, settings, "settings").hide(settings)
            .add(R.id.container, notes, "notes").hide(notes)
            .add(R.id.container, pathFragment, "path")
            .commitNow()
        findViewById<View>(R.id.tab_path).setOnClickListener { show(pathFragment, notes, settings) }
        findViewById<View>(R.id.tab_notes).setOnClickListener { show(notes, pathFragment, settings) }
        findViewById<View>(R.id.tab_settings).setOnClickListener { show(settings, pathFragment, notes) }
        holdFirstFrame()
        pad(started, TrafficConfig.onCreateTargetMs)
    }

    override fun onStart() {
        val started = SystemClock.elapsedRealtime()
        super.onStart()
        pad(started, TrafficConfig.onStartTargetMs)
    }

    override fun onResume() {
        super.onResume()
        PathUi.onShown = {
            findViewById<TextView>(R.id.heading).text = "Path"
            pathFragment.showRows()
        }
        if (PathUi.shown) PathUi.onShown?.invoke()
    }

    private fun show(visible: Fragment, first: Fragment, second: Fragment) {
        supportFragmentManager.beginTransaction()
            .hide(first)
            .hide(second)
            .show(visible)
            .commit()
    }

    private fun holdFirstFrame() {
        // First smoke held 900 ms after onCreate and drew at 1.414 s. Second smoke
        // created the HTTP threads on the main thread and drew at 2.042 s.
        val drawAt = Process.getStartElapsedRealtime() + TrafficConfig.firstFrameHoldMs
        val decor = window.decorView
        val allow = AtomicBoolean(false)
        val delay = drawAt - SystemClock.elapsedRealtime()
        decor.postDelayed(
            {
                allow.set(true)
                decor.invalidate()
            },
            delay.coerceAtLeast(0),
        )
        decor.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!allow.get()) return false
                    if (decor.viewTreeObserver.isAlive) {
                        decor.viewTreeObserver.removeOnPreDrawListener(this)
                    }
                    return true
                }
            },
        )
    }

    private fun pad(started: Long, targetMs: Long) {
        val remain = targetMs - (SystemClock.elapsedRealtime() - started)
        if (remain > 0) SystemClock.sleep(remain)
    }
}

class PathFragment : Fragment(R.layout.fragment_list) {
    fun showRows() {
        val list = view?.findViewById<ListView>(R.id.rows) ?: return
        val rows = (1..12).map { "Row $it" }
        list.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, rows)
    }
}

class NotesFragment : Fragment(R.layout.fragment_list) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.findViewById<ListView>(R.id.rows).adapter =
            ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, listOf("Notes"))
    }
}

class SettingsFragment : Fragment(R.layout.fragment_list) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.findViewById<ListView>(R.id.rows).adapter =
            ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, listOf("Settings"))
    }
}
