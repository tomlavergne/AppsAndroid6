package fr.spotmarine.ui.alerts

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.spotmarine.MainActivity
import fr.spotmarine.MainViewModel
import fr.spotmarine.R
import fr.spotmarine.alerts.AlertEvaluator
import fr.spotmarine.alerts.AlertRule
import fr.spotmarine.alerts.AlertWorker
import fr.spotmarine.data.Api
import fr.spotmarine.databinding.FragmentAlertsBinding
import fr.spotmarine.databinding.ItemAlertBinding
import fr.spotmarine.databinding.ItemAlertHeaderBinding
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.Tides
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class AlertsFragment : Fragment(R.layout.fragment_alerts) {
    private val vm: MainViewModel by activityViewModels()
    private var b: FragmentAlertsBinding? = null
    private var rules: List<AlertRule> = emptyList()
    private val status = HashMap<String, Pair<String, Boolean>>()
    private val adapter = Adapter()
    private var job: Job? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentAlertsBinding.bind(view)
        this.b = b
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.fab.setOnClickListener {
            AlertEditorSheet.newInstance(spotId = vm.spot.value.id).show(parentFragmentManager, "editor")
        }
        b.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 6) b.fab.shrink() else if (dy < -6) b.fab.extend()
            }
        })
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.rulesVersion.combine(vm.favoritesVersion) { a, c -> a + c }
                    .combine(vm.settingsVersion) { a, c -> a + c }.collect { evaluate() }
            }
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden && b != null) evaluate()
    }

    override fun onDestroyView() { super.onDestroyView(); b = null }

    private fun evaluate() {
        rules = vm.prefs.rules
        adapter.notifyDataSetChanged()
        job?.cancel()
        job = viewLifecycleOwner.lifecycleScope.launch {
            val spots = vm.prefs.favorites.associateBy { it.id }
            val now = Fmt.nowSec()
            for ((spotId, rs) in rules.groupBy { it.spotId }) {
                val spot = spots[spotId] ?: continue
                val fc = runCatching { vm.repo.forecast(spot, Api.BEST) }.getOrNull()
                val mar = runCatching { vm.repo.marine(spot) }.getOrNull()
                for (r in rs) {
                    if (fc == null) { status[r.id] = "Pas de données (hors-ligne)" to false; continue }
                    val tide = Tides.forSpot(spot, mar?.data, now - 86400, now + 3 * 86400)
                    val w = AlertEvaluator.firstWindow(r, fc.data, mar?.data, tide, now)
                    vm.prefs.setRuleStatus(r.id, if (r.enabled) w?.start ?: 0 else 0)
                    status[r.id] = (w?.describe(now) ?: "Aucune fenêtre sur 48 h") to (w != null)
                }
            }
            adapter.notifyDataSetChanged()
            (activity as? MainActivity)?.updateAlertBadge()
        }
    }

    private fun save(updated: AlertRule) {
        vm.prefs.rules = vm.prefs.rules.map { if (it.id == updated.id) updated else it }
        vm.rulesVersion.value++
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rules.size + 1 + if (rules.isEmpty()) 1 else 0
        override fun getItemViewType(position: Int) = when {
            position == 0 -> 0
            rules.isEmpty() -> 2
            else -> 1
        }

        override fun onCreateViewHolder(p: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(p.context)
            return when (type) {
                0 -> object : RecyclerView.ViewHolder(ItemAlertHeaderBinding.inflate(inf, p, false).also { h ->
                    h.checkNow.setOnClickListener {
                        AlertWorker.runNow(requireContext())
                        (activity as? MainActivity)?.snack("Vérification lancée")
                        evaluate()
                    }
                }.root) {}
                2 -> object : RecyclerView.ViewHolder(android.widget.TextView(p.context).apply {
                    text = "Aucune alerte.\nCréez une règle pour être prévenu quand un spot fonctionne."
                    setTextColor(ContextCompat.getColor(p.context, R.color.muted))
                    setPadding(8, 48, 8, 0)
                    gravity = android.view.Gravity.CENTER
                }) {}
                else -> AlertVH(ItemAlertBinding.inflate(inf, p, false))
            }
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
            if (h !is AlertVH) return
            val r = rules[pos - 1]
            val ctx = h.v.root.context
            h.v.spot.text = vm.prefs.favorites.firstOrNull { it.id == r.spotId }?.name ?: "Spot supprimé"
            h.v.desc.text = r.describe()
            h.v.enabled.setOnCheckedChangeListener(null)
            h.v.enabled.isChecked = r.enabled
            h.v.enabled.setOnCheckedChangeListener { _, on -> save(r.copy(enabled = on)) }
            val st = status[r.id]
            h.v.status.text = when {
                !r.enabled -> "Désactivée"
                st == null -> "Analyse…"
                else -> st.first
            }
            h.v.status.setTextColor(ContextCompat.getColor(ctx,
                if (r.enabled && st?.second == true) R.color.good else R.color.muted))
            h.v.root.alpha = if (r.enabled) 1f else 0.6f
            h.v.root.setOnClickListener {
                AlertEditorSheet.newInstance(ruleId = r.id).show(parentFragmentManager, "editor")
            }
        }
    }

    private class AlertVH(val v: ItemAlertBinding) : RecyclerView.ViewHolder(v.root)
}
