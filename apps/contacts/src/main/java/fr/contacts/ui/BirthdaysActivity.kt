package fr.contacts.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.contacts.App
import fr.contacts.data.BirthdayList
import fr.contacts.databinding.ActivityListBinding
import fr.contacts.databinding.ItemContactBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Prochains anniversaires, du plus proche au plus lointain. */
class BirthdaysActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding
    private val app get() = App.instance
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityListBinding.inflate(layoutInflater)
        setContentView(b.root)
        insets(b.root)
        b.title.text = "Anniversaires"
        b.back.setOnClickListener { finish() }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest {
                    val list = withContext(Dispatchers.IO) { BirthdayList.upcoming(applicationContext) }
                    adapter.submit(list)
                    b.empty.text = "Aucun anniversaire.\nAjoute une date « Anniversaire » sur la fiche d'un contact."
                    b.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.H>() {
        private var items: List<BirthdayList.Upcoming> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<BirthdayList.Upcoming>) { items = list; notifyDataSetChanged() }

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(ItemContactBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, position: Int) {
            val u = items[position]
            h.id = u.contactId
            h.v.name.text = u.name
            h.v.subtitle.visibility = View.VISIBLE
            h.v.subtitle.text = listOfNotNull(Actions.inDays(u.days), Actions.date(u.day.copy(year = null)), u.age?.let { "$it ans" }).joinToString(" · ")
            h.v.avatar.set(u.name, u.contactId.toString(), null)
            u.photo?.let { uri ->
                lifecycleScope.launch {
                    val bm = withContext(Dispatchers.IO) { app.photo(uri) }
                    if (h.id == u.contactId) h.v.avatar.set(u.name, u.contactId.toString(), bm)
                }
            }
            h.v.root.setOnClickListener { startActivity(DetailActivity.intent(this@BirthdaysActivity, u.contactId)) }
        }

        inner class H(val v: ItemContactBinding) : RecyclerView.ViewHolder(v.root) {
            var id = -1L
        }
    }
}
