package fr.telephone.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.os.BundleCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import fr.telephone.App
import fr.telephone.MainActivity
import fr.telephone.R
import fr.telephone.call.Calls
import fr.telephone.call.can
import fr.telephone.call.isHidden
import fr.telephone.call.number
import fr.telephone.call.st
import fr.telephone.data.Phone
import fr.telephone.databinding.ActivityIncallBinding
import fr.telephone.notif.Notifier
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Écran d'appel entrant ou en cours, par-dessus l'écran verrouillé. */
class InCallActivity : AppCompatActivity() {
    private lateinit var b: ActivityIncallBinding
    private val app get() = App.instance
    private val handler = Handler(Looper.getMainLooper())
    private var proximity: PowerManager.WakeLock? = null
    private var dtmfOpen = false
    private var ending = false
    private var wasRinging = false

    /** Nom, photo et SIM de l'appel affiché, cherchés hors du fil principal. */
    private var shownKey: String? = null
    private var shownName: String? = null
    private var shownPhoto: android.graphics.Bitmap? = null
    private var shownSim: String? = null
    private var otherKey: String? = null
    private var otherName: String? = null

    private lateinit var mute: Cell
    private lateinit var keypad: Cell
    private lateinit var audio: Cell
    private lateinit var hold: Cell
    private lateinit var add: Cell
    private lateinit var merge: Cell

    private val ticker = object : Runnable {
        override fun run() {
            renderStatus()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        b = ActivityIncallBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        buildGrid()
        Keypad.build(b.dtmfKeys, getColor(R.color.incall_fg), getColor(R.color.incall_muted), 56, onKey = { c ->
            Calls.dtmf(c)
            b.dtmfDigits.append(c.toString())
        })
        b.dtmfHide.setOnClickListener { showDtmf(false) }
        b.swipe.onAnswer = { Calls.answer() }
        b.swipe.onDecline = { Calls.decline() }
        b.hangup.setOnClickListener { Calls.hangup() }
        b.swap.setOnClickListener { Calls.swap() }
        b.simCancel.setOnClickListener { Calls.primary()?.disconnect() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Retour : ferme le clavier, sinon laisse l'appel en arrière-plan (la notification y ramène).
                if (dtmfOpen) showDtmf(false) else moveTaskToBack(true)
            }
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(Calls.calls, Calls.version, Calls.audio) { _, _, _ -> }.collect { render() }
            }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_ANSWER, false)) {
            intent.removeExtra(EXTRA_ANSWER)
            Calls.answer()
        }
    }

    override fun onStart() {
        super.onStart()
        handler.post(ticker)
    }

    override fun onStop() {
        handler.removeCallbacks(ticker)
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        releaseProximity()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
    }

    // --- Affichage ---

    private fun render() {
        val call = Calls.primary()
        if (call == null || (call.st() == Call.STATE_DISCONNECTED && Calls.top().none { it.st() != Call.STATE_DISCONNECTED })) {
            ended(call)
            return
        }
        ending = false
        val state = call.st()
        val ringing = state == Call.STATE_RINGING
        if (ringing && !wasRinging) b.swipe.reset()
        wasRinging = ringing
        b.swipe.visibility = if (ringing) View.VISIBLE else View.GONE
        b.controls.visibility = if (ringing) View.GONE else View.VISIBLE
        if (ringing && dtmfOpen) showDtmf(false)

        showIdentity(call)
        renderStatus()
        showOther()
        showSimPicker(call)
        updateButtons(call)
        updateProximity(call)
    }

    private fun ended(call: Call?) {
        releaseProximity()
        b.swipe.visibility = View.GONE
        b.simPicker.visibility = View.GONE
        b.status.text = call?.details?.disconnectCause?.label?.takeIf { it.isNotBlank() }?.toString() ?: "Appel terminé"
        if (ending) return
        ending = true
        handler.postDelayed({ if (Calls.top().none { it.st() != Call.STATE_DISCONNECTED }) finishAndRemoveTask() }, 900)
    }

    private fun showIdentity(call: Call) {
        val conference = call.children.isNotEmpty()
        val number = call.number()
        val key = if (conference) "conf" else "$number|${call.details.accountHandle?.id}"
        if (conference) {
            b.name.text = "Conférence"
            b.number.text = "${call.children.size} participants"
            b.avatar.set(null, "conf", null, call.children.size)
            shownKey = key
            return
        }
        if (call.isHidden()) {
            b.name.text = "Numéro masqué"; b.number.text = ""
            b.avatar.set(null, "hidden", null)
        } else {
            b.name.text = shownName.takeIf { shownKey == key } ?: Phone.display(number)
            b.number.text = if (shownKey == key && shownName != null) Phone.display(number) else ""
            b.avatar.set(shownName ?: "#", number, shownPhoto.takeIf { shownKey == key })
        }
        b.sim.visibility = if (shownKey == key && shownSim != null) View.VISIBLE else View.GONE
        b.sim.text = shownSim
        if (shownKey == key) return
        shownKey = key; shownName = null; shownPhoto = null; shownSim = null
        val handle = call.details.accountHandle
        lifecycleScope.launch {
            val (contact, sim) = withContext(Dispatchers.IO) {
                (if (call.isHidden()) null else app.contacts.get(number)) to simLabel(handle)
            }
            if (shownKey != key) return@launch
            shownName = contact?.name; shownPhoto = contact?.photo; shownSim = sim
            render()
        }
    }

    /** Nom de la SIM, seulement s'il y en a plusieurs. */
    @SuppressLint("MissingPermission")
    private fun simLabel(handle: PhoneAccountHandle?): String? = runCatching {
        handle ?: return null
        val tm = getSystemService(TelecomManager::class.java)
        if (tm.callCapablePhoneAccounts.size < 2) return null
        tm.getPhoneAccount(handle)?.label?.toString()
    }.getOrNull()

    private fun renderStatus() {
        val call = Calls.primary() ?: return
        if (call.st() == Call.STATE_DISCONNECTED) return
        val connected = call.details.connectTimeMillis
        b.status.text = when {
            call.st() == Call.STATE_ACTIVE && connected > 0 -> Fmt.chrono(System.currentTimeMillis() - connected)
            call.st() == Call.STATE_RINGING && Calls.top().size > 1 -> "Double appel"
            else -> Notifier.statusText(call)
        }
    }

    private fun showOther() {
        val other = Calls.secondary()
        if (other == null) { b.other.visibility = View.GONE; return }
        b.other.visibility = View.VISIBLE
        val number = other.number()
        val key = if (other.children.isNotEmpty()) "conf" else number
        val label = when {
            other.children.isNotEmpty() -> "Conférence"
            other.isHidden() -> "Numéro masqué"
            otherKey == key && otherName != null -> otherName
            else -> Phone.display(number)
        }
        b.otherText.text = "${Notifier.statusText(other)} · $label"
        b.swap.visibility = if (other.st() == Call.STATE_HOLDING && Calls.primary()?.st() != Call.STATE_RINGING) View.VISIBLE else View.GONE
        if (otherKey != key && !other.isHidden() && other.children.isEmpty()) {
            otherKey = key; otherName = null
            lifecycleScope.launch {
                val n = withContext(Dispatchers.IO) { app.contacts.get(number).name }
                if (otherKey == key) { otherName = n; render() }
            }
        }
    }

    // --- Choix de la SIM ---

    private fun showSimPicker(call: Call) {
        if (call.st() != Call.STATE_SELECT_PHONE_ACCOUNT) { b.simPicker.visibility = View.GONE; return }
        if (b.simPicker.visibility == View.VISIBLE) return
        b.simPicker.visibility = View.VISIBLE
        b.simList.removeAllViews()
        accounts(call).forEach { h ->
            val label = runCatching { getSystemService(TelecomManager::class.java).getPhoneAccount(h)?.label?.toString() }.getOrNull() ?: "SIM"
            b.simList.addView(MaterialButton(this).apply {
                text = label
                setOnClickListener { call.phoneAccountSelected(h, false); b.simPicker.visibility = View.GONE }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    @SuppressLint("MissingPermission")
    private fun accounts(call: Call): List<PhoneAccountHandle> {
        val fromCall = listOfNotNull(call.details.intentExtras, call.details.extras).firstNotNullOfOrNull {
            BundleCompat.getParcelableArrayList(it, Call.AVAILABLE_PHONE_ACCOUNTS, PhoneAccountHandle::class.java)
        }
        return fromCall?.takeIf { it.isNotEmpty() }
            ?: runCatching { getSystemService(TelecomManager::class.java).callCapablePhoneAccounts }.getOrDefault(emptyList())
    }

    // --- Boutons ---

    /** Bouton rond avec son libellé dessous. */
    private inner class Cell(val root: LinearLayout, val icon: ImageView, val label: TextView, val shape: GradientDrawable) {
        fun set(active: Boolean, enabled: Boolean = true) {
            shape.setColor(getColor(if (active) R.color.incall_fg else R.color.incall_button))
            icon.setColorFilter(getColor(if (active) R.color.incall_bg else R.color.incall_fg))
            icon.isEnabled = enabled
            root.alpha = if (enabled) 1f else 0.35f
            icon.isSelected = active
        }
    }

    private fun cell(iconRes: Int, text: String, onClick: (View) -> Unit): Cell {
        val size = Keypad.dp(this, 64)
        val shape = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(getColor(R.color.incall_button)) }
        val icon = ImageView(this).apply {
            setImageResource(iconRes)
            val p = Keypad.dp(context, 18)
            setPadding(p, p, p, p)
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape, null)
            contentDescription = text
            setColorFilter(getColor(R.color.incall_fg))
            setOnClickListener(onClick)
        }
        val label = TextView(this).apply {
            this.text = text
            setTextColor(getColor(R.color.incall_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, Keypad.dp(context, 8), 0, Keypad.dp(context, 8))
            addView(icon, LinearLayout.LayoutParams(size, size))
            addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Keypad.dp(context, 6) })
        }
        b.grid.addView(root, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
        return Cell(root, icon, label, shape)
    }

    private fun buildGrid() {
        mute = cell(R.drawable.ic_mic_off, "Micro coupé") { Calls.setMuted(Calls.audio.value?.isMuted != true) }
        keypad = cell(R.drawable.ic_dialpad, "Clavier") { showDtmf(true) }
        audio = cell(R.drawable.ic_speaker, "Haut-parleur") { v -> chooseRoute(v) }
        hold = cell(R.drawable.ic_pause, "Attente") { Calls.toggleHold() }
        add = cell(R.drawable.ic_add_call, "Ajouter") {
            startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        merge = cell(R.drawable.ic_merge, "Fusionner") { Calls.merge() }
    }

    private fun updateButtons(call: Call) {
        val state = call.st()
        val live = state == Call.STATE_ACTIVE || state == Call.STATE_HOLDING
        val a = Calls.audio.value
        mute.set(a?.isMuted == true)
        val route = a?.route ?: CallAudioState.ROUTE_EARPIECE
        val many = a != null && Integer.bitCount(a.supportedRouteMask) > 2 || (a?.supportedRouteMask ?: 0) and CallAudioState.ROUTE_BLUETOOTH != 0
        audio.icon.setImageResource(when (route) {
            CallAudioState.ROUTE_BLUETOOTH -> R.drawable.ic_bluetooth
            CallAudioState.ROUTE_WIRED_HEADSET -> R.drawable.ic_headset
            else -> R.drawable.ic_speaker
        })
        audio.label.text = if (many) routeName(route) else "Haut-parleur"
        audio.set(if (many) route != CallAudioState.ROUTE_EARPIECE else route == CallAudioState.ROUTE_SPEAKER)
        keypad.set(dtmfOpen, live)
        hold.set(state == Call.STATE_HOLDING, live && (state == Call.STATE_HOLDING || call.can(Call.Details.CAPABILITY_HOLD)))
        hold.label.text = if (state == Call.STATE_HOLDING) "Reprendre" else "Attente"
        val two = Calls.secondary() != null
        add.root.visibility = if (two) View.GONE else View.VISIBLE
        merge.root.visibility = if (two) View.VISIBLE else View.GONE
        merge.set(false, Calls.canMerge())
        add.set(false, live)
    }

    private fun routeName(route: Int) = when (route) {
        CallAudioState.ROUTE_BLUETOOTH -> "Bluetooth"
        CallAudioState.ROUTE_WIRED_HEADSET -> "Casque"
        CallAudioState.ROUTE_SPEAKER -> "Haut-parleur"
        else -> "Téléphone"
    }

    /** Haut-parleur oui/non, ou choix de la sortie quand un casque Bluetooth est là. */
    private fun chooseRoute(anchor: View) {
        val a = Calls.audio.value ?: return
        val mask = a.supportedRouteMask
        val routes = listOf(CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_WIRED_HEADSET, CallAudioState.ROUTE_BLUETOOTH, CallAudioState.ROUTE_SPEAKER)
            .filter { mask and it != 0 }
        if (routes.size <= 2 && mask and CallAudioState.ROUTE_BLUETOOTH == 0) {
            val base = if (mask and CallAudioState.ROUTE_WIRED_HEADSET != 0) CallAudioState.ROUTE_WIRED_HEADSET else CallAudioState.ROUTE_EARPIECE
            Calls.setRoute(if (a.route == CallAudioState.ROUTE_SPEAKER) base else CallAudioState.ROUTE_SPEAKER)
            return
        }
        val menu = PopupMenu(this, anchor)
        routes.forEachIndexed { i, r ->
            menu.menu.add(0, r, i, routeName(r) + if (r == a.route) "  ✓" else "")
        }
        menu.setOnMenuItemClickListener { Calls.setRoute(it.itemId); true }
        menu.show()
    }

    private fun showDtmf(open: Boolean) {
        dtmfOpen = open
        b.dtmfKeys.visibility = if (open) View.VISIBLE else View.GONE
        b.dtmfDigits.visibility = if (open) View.VISIBLE else View.GONE
        b.dtmfHide.visibility = if (open) View.VISIBLE else View.GONE
        b.grid.visibility = if (open) View.GONE else View.VISIBLE
        // Le clavier prend la place de l'identité, trop haute sinon.
        b.avatar.visibility = if (open) View.GONE else View.VISIBLE
        if (!open) b.dtmfDigits.text = ""
    }

    // --- Capteur de proximité : écran éteint contre l'oreille ---

    private fun updateProximity(call: Call) {
        val state = call.st()
        val route = Calls.audio.value?.route ?: CallAudioState.ROUTE_EARPIECE
        val near = route == CallAudioState.ROUTE_EARPIECE &&
            (state == Call.STATE_ACTIVE || state == Call.STATE_DIALING || state == Call.STATE_CONNECTING || state == Call.STATE_HOLDING)
        if (near) acquireProximity() else releaseProximity()
    }

    private fun acquireProximity() {
        if (proximity?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
        proximity = (proximity ?: pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "telephone:proximity")).also {
            runCatching { it.acquire(4 * 3600_000L) }
        }
    }

    private fun releaseProximity() {
        proximity?.let { if (it.isHeld) runCatching { it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) } }
    }

    companion object {
        const val EXTRA_ANSWER = "answer"

        fun intent(ctx: Context): Intent = Intent(ctx, InCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}
