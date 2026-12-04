package fr.horloge.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.horloge.App
import fr.horloge.MainActivity
import fr.horloge.data.Alarms
import fr.horloge.data.City
import fr.horloge.data.Clocks
import fr.horloge.databinding.DialogCitiesBinding
import fr.horloge.databinding.FragmentClockBinding
import fr.horloge.databinding.ItemCityBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Onglet Horloge : l'heure, la date, le prochain réveil et les horloges du monde. */
class ClockFragment : TickFragment() {
    private var _b: FragmentClockBinding? = null
    private val b get() = _b!!
    private val store get() = App.instance.store
    private val adapter = CityAdapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentClockBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.add.setOnClickListener { pickCity() }
        b.next.setOnClickListener { (activity as? MainActivity)?.select(MainActivity.TAB_ALARMS) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    override fun interval() = 5_000L

    override fun tick() {
        val b = _b ?: return
        val now = System.currentTimeMillis()
        b.date.text = SimpleDateFormat("EEEE d MMMM", Locale.FRANCE).format(Date(now)).replaceFirstChar { it.uppercase() }
        val next = Alarms.soonest(store.alarms, now)
        b.next.visibility = if (next == null) View.GONE else View.VISIBLE
        if (next != null) b.nextText.text = "Réveil ${Alarms.whenLabel(next.second, now)}"
        val zones = store.cities
        adapter.items = zones.mapNotNull { z -> Clocks.cities.firstOrNull { it.zone == z } }
        adapter.notifyDataSetChanged()
        b.empty.visibility = if (zones.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun pickCity() {
        val d = DialogCitiesBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Ajouter une ville")
            .setView(d.root)
            .setNegativeButton("Annuler", null)
            .create()
        val pick = PickAdapter { c ->
            store.cities = (store.cities - c.zone) + c.zone
            dialog.dismiss()
            tick()
        }
        d.list.layoutManager = LinearLayoutManager(requireContext())
        d.list.adapter = pick
        pick.items = Clocks.search("")
        d.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                pick.items = Clocks.search(s?.toString().orEmpty())
                pick.notifyDataSetChanged()
            }
        })
        dialog.show()
    }

    private fun remove(c: City) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage("Retirer ${c.name} des horloges du monde ?")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Retirer") { _, _ -> store.cities = store.cities - c.zone; tick() }
            .show()
    }

    private inner class CityAdapter : RecyclerView.Adapter<CityAdapter.H>() {
        var items = emptyList<City>()

        inner class H(val v: ItemCityBinding) : RecyclerView.ViewHolder(v.root)

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = H(ItemCityBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, pos: Int) {
            val c = items[pos]
            val now = System.currentTimeMillis()
            val tz = TimeZone.getTimeZone(c.zone)
            val local = TimeZone.getDefault()
            h.v.name.text = c.name
            h.v.info.text = "${Clocks.dayLabel(tz, local, now)} · ${Clocks.offset(tz, local, now)}"
            h.v.time.text = SimpleDateFormat("H:mm", Locale.FRANCE).apply { timeZone = tz }.format(Date(now))
            h.v.root.setOnLongClickListener { remove(c); true }
            h.v.root.setOnClickListener { remove(c) }
        }
    }

    private class PickAdapter(val onPick: (City) -> Unit) : RecyclerView.Adapter<PickAdapter.H>() {
        var items = emptyList<City>()

        class H(val v: TextView) : RecyclerView.ViewHolder(v)

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            H(LayoutInflater.from(parent.context).inflate(fr.horloge.R.layout.item_pick, parent, false) as TextView)

        override fun onBindViewHolder(h: H, pos: Int) {
            val c = items[pos]
            h.v.text = c.name
            h.v.setOnClickListener { onPick(c) }
        }
    }
}
