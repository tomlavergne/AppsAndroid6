package fr.horloge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import fr.horloge.alarm.Timer
import fr.horloge.databinding.ActivityMainBinding
import fr.horloge.ui.AlarmsFragment
import fr.horloge.ui.ClockFragment
import fr.horloge.ui.EditAlarmActivity
import fr.horloge.ui.TimerFragment
import fr.suite.core.ui.Accent

/** Écran principal : Horloge, Réveils, Minuteur (avec le chrono). */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val tabs = linkedMapOf(R.id.nav_clock to TAB_CLOCK, R.id.nav_alarms to TAB_ALARMS, R.id.nav_timer to TAB_TIMER)

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.store.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        if (fm.findFragmentByTag(TAB_CLOCK) == null) tx.add(R.id.tabs, ClockFragment(), TAB_CLOCK)
        if (fm.findFragmentByTag(TAB_ALARMS) == null) tx.add(R.id.tabs, AlarmsFragment(), TAB_ALARMS)
        if (fm.findFragmentByTag(TAB_TIMER) == null) tx.add(R.id.tabs, TimerFragment(), TAB_TIMER)
        tx.commitNow()
        b.bottomNav.setOnItemSelectedListener { showTab(it.itemId); true }
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_clock
        b.bottomNav.selectedItemId = start
        showTab(start)
        if (savedInstanceState == null) handle(intent)
        // Android 13+ : sans notifications, le minuteur et les rappels resteraient invisibles.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    fun select(tab: String) {
        val id = tabs.entries.firstOrNull { it.value == tab }?.key ?: return
        b.bottomNav.selectedItemId = id
    }

    /** Ouverture depuis une notification ou une autre app. */
    private fun handle(i: Intent) {
        i.getStringExtra(EXTRA_TAB)?.let { select(it) }
        when (i.action) {
            AlarmClock.ACTION_SHOW_ALARMS -> select(TAB_ALARMS)
            AlarmClock.ACTION_SHOW_TIMERS -> select(TAB_TIMER)
            AlarmClock.ACTION_SET_ALARM -> {
                select(TAB_ALARMS)
                if (i.hasExtra(AlarmClock.EXTRA_HOUR)) {
                    startActivity(EditAlarmActivity.fromRequest(this, i))
                }
            }
            AlarmClock.ACTION_SET_TIMER -> {
                select(TAB_TIMER)
                val sec = i.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)
                if (sec in 1..86_399) {
                    App.instance.store.showChrono = false
                    Timer.start(this, sec * 1000L)
                    Toast.makeText(this, "Minuteur lancé", Toast.LENGTH_SHORT).show()
                }
            }
        }
        i.action = null
    }

    private fun showTab(id: Int) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (tid, tag) ->
            val f = fm.findFragmentByTag(tag) ?: return@forEach
            if (tid == id) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_CLOCK = "clock"
        const val TAB_ALARMS = "alarms"
        const val TAB_TIMER = "timer"
    }
}
