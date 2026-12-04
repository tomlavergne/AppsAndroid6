package fr.navigateur.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import java.util.Calendar
import java.util.Locale

/**
 * Fenêtres demandées par les pages : alertes, confirmations, listes, dates, identifiants, envoi de fichiers.
 * Chaque fenêtre répond une seule fois ; fermée sans choix, elle équivaut à « Annuler ».
 */
class Prompts(
    private val activity: AppCompatActivity,
    /** Ouvre le sélecteur de fichiers d'Android ; rappelle avec les fichiers choisis (vide = annulé). */
    private val pickFiles: (mime: String, multiple: Boolean, done: (List<Uri>) -> Unit) -> Unit,
) : PromptDelegate {

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    /** Fenêtre de base, réponse unique garantie. */
    private fun ask(
        prompt: PromptDelegate.BasePrompt,
        build: (MaterialAlertDialogBuilder, (PromptResponse) -> Unit) -> Unit,
    ): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        var done = false
        fun reply(r: PromptResponse) { if (!done) { done = true; result.complete(r) } }
        if (activity.isFinishing) return GeckoResult.fromValue(prompt.dismiss())
        val b = MaterialAlertDialogBuilder(activity)
        if (!prompt.title.isNullOrBlank()) b.setTitle(prompt.title)
        build(b, ::reply)
        b.setOnDismissListener { reply(prompt.dismiss()) }
        b.show()
        return result
    }

    private fun field(text: String?, hint: String? = null, password: Boolean = false) = EditText(activity).apply {
        setText(text.orEmpty())
        this.hint = hint
        inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        setSingleLine()
    }

    private fun box(vararg views: android.view.View) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(8), dp(24), 0)
        views.forEach { addView(it) }
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt) = ask(prompt) { b, reply ->
        b.setMessage(prompt.message).setPositiveButton("OK") { _, _ -> reply(prompt.dismiss()) }
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt) = ask(prompt) { b, reply ->
        b.setMessage(prompt.message)
            .setPositiveButton("OK") { _, _ -> reply(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE)) }
            .setNegativeButton("Annuler") { _, _ -> reply(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }
    }

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt) = ask(prompt) { b, reply ->
        val f = field(prompt.defaultValue)
        b.setMessage(prompt.message).setView(box(f))
            .setPositiveButton("OK") { _, _ -> reply(prompt.confirm(f.text.toString())) }
            .setNegativeButton("Annuler", null)
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: PromptDelegate.AuthPrompt) = ask(prompt) { b, reply ->
        val onlyPassword = prompt.authOptions.flags and PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
        val user = field(prompt.authOptions.username, "Identifiant")
        val pass = field(prompt.authOptions.password, "Mot de passe", password = true)
        b.setMessage(prompt.message).setView(if (onlyPassword) box(pass) else box(user, pass))
            .setPositiveButton("Se connecter") { _, _ ->
                reply(if (onlyPassword) prompt.confirm(pass.text.toString()) else prompt.confirm(user.text.toString(), pass.text.toString()))
            }
            .setNegativeButton("Annuler", null)
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt) = ask(prompt) { b, reply ->
        // Les groupes (<optgroup>) sont mis à plat ; les séparateurs et choix désactivés sont ignorés.
        val flat = mutableListOf<PromptDelegate.ChoicePrompt.Choice>()
        fun walk(list: Array<PromptDelegate.ChoicePrompt.Choice>) {
            list.forEach { c -> if (c.items != null) walk(c.items!!) else if (!c.separator && !c.disabled) flat += c }
        }
        walk(prompt.choices)
        val labels = flat.map { it.label }.toTypedArray()
        if (!prompt.message.isNullOrBlank()) b.setTitle(prompt.message)
        when (prompt.type) {
            PromptDelegate.ChoicePrompt.Type.MULTIPLE -> {
                val checked = flat.map { it.selected }.toBooleanArray()
                b.setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
                    .setPositiveButton("OK") { _, _ -> reply(prompt.confirm(flat.filterIndexed { i, _ -> checked[i] }.toTypedArray())) }
                    .setNegativeButton("Annuler", null)
            }
            PromptDelegate.ChoicePrompt.Type.SINGLE ->
                b.setSingleChoiceItems(labels, flat.indexOfFirst { it.selected }) { d, i -> reply(prompt.confirm(flat[i])); d.dismiss() }
            else -> b.setItems(labels) { _, i -> reply(prompt.confirm(flat[i])) }
        }
    }

    override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt) = ask(prompt) { b, reply ->
        val names = listOf("Noir" to "#000000", "Blanc" to "#ffffff", "Gris" to "#808080", "Rouge" to "#e53935", "Orange" to "#fb8c00",
            "Jaune" to "#fdd835", "Vert" to "#43a047", "Bleu" to "#1e88e5", "Violet" to "#8e24aa", "Rose" to "#d81b60")
        val f = field(prompt.defaultValue, "#rrggbb")
        b.setItems(names.map { it.first }.toTypedArray()) { _, i -> reply(prompt.confirm(names[i].second)) }
            .setView(box(f))
            .setPositiveButton("OK") { _, _ -> reply(prompt.confirm(f.text.toString().trim())) }
            .setNegativeButton("Annuler", null)
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        var done = false
        fun reply(r: PromptResponse) { if (!done) { done = true; result.complete(r) } }
        val c = Calendar.getInstance()
        val type = prompt.type
        val time = type == PromptDelegate.DateTimePrompt.Type.TIME
        fun date(next: (Calendar) -> Unit) {
            DatePickerDialog(activity, { _, y, m, d -> c.set(y, m, d); next(c) }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
                .apply { setOnCancelListener { reply(prompt.dismiss()) } }.show()
        }
        fun clock(next: (Calendar) -> Unit) {
            TimePickerDialog(activity, { _, h, min -> c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, min); next(c) },
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true)
                .apply { setOnCancelListener { reply(prompt.dismiss()) } }.show()
        }
        fun f(p: String) = String.format(Locale.ROOT, p, c)
        when {
            time -> clock { reply(prompt.confirm(f("%tH:%<tM"))) }
            type == PromptDelegate.DateTimePrompt.Type.MONTH -> date { reply(prompt.confirm(f("%tY-%<tm"))) }
            type == PromptDelegate.DateTimePrompt.Type.WEEK -> date {
                // Calendrier français : semaines ISO (lundi, 4 jours minimum dans la première semaine).
                val w = Calendar.getInstance(Locale.FRANCE)
                w.timeInMillis = it.timeInMillis
                val week = w.get(Calendar.WEEK_OF_YEAR)
                val month = w.get(Calendar.MONTH)
                // Année de la semaine ISO (getWeekYear n'existe qu'à partir d'Android 7).
                val year = w.get(Calendar.YEAR) + when {
                    week == 1 && month == Calendar.DECEMBER -> 1
                    week >= 52 && month == Calendar.JANUARY -> -1
                    else -> 0
                }
                reply(prompt.confirm(String.format(Locale.ROOT, "%d-W%02d", year, week)))
            }
            type == PromptDelegate.DateTimePrompt.Type.DATETIME_LOCAL -> date { clock { reply(prompt.confirm(f("%tY-%<tm-%<tdT%<tH:%<tM"))) } }
            else -> date { reply(prompt.confirm(f("%tY-%<tm-%<td"))) }
        }
        return result
    }

    override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val mime = prompt.mimeTypes?.firstOrNull { it.contains('/') } ?: "*/*"
        pickFiles(mime, prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE) { uris ->
            result.complete(
                when {
                    uris.isEmpty() -> prompt.dismiss()
                    uris.size == 1 -> prompt.confirm(activity, uris[0])
                    else -> prompt.confirm(activity, uris.toTypedArray())
                },
            )
        }
        return result
    }

    override fun onPopupPrompt(session: GeckoSession, prompt: PromptDelegate.PopupPrompt) = ask(prompt) { b, reply ->
        b.setMessage("Ce site veut ouvrir une nouvelle fenêtre.\n${prompt.targetUri.orEmpty()}")
            .setPositiveButton("Autoriser") { _, _ -> reply(prompt.confirm(AllowOrDeny.ALLOW)) }
            .setNegativeButton("Bloquer") { _, _ -> reply(prompt.confirm(AllowOrDeny.DENY)) }
    }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt) = ask(prompt) { b, reply ->
        b.setTitle("Quitter cette page ?").setMessage("Ce que tu as saisi pourrait être perdu.")
            .setPositiveButton("Quitter") { _, _ -> reply(prompt.confirm(AllowOrDeny.ALLOW)) }
            .setNegativeButton("Rester") { _, _ -> reply(prompt.confirm(AllowOrDeny.DENY)) }
    }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt) = ask(prompt) { b, reply ->
        b.setTitle("Renvoyer le formulaire ?").setMessage("Les informations déjà envoyées le seront une seconde fois.")
            .setPositiveButton("Renvoyer") { _, _ -> reply(prompt.confirm(AllowOrDeny.ALLOW)) }
            .setNegativeButton("Annuler") { _, _ -> reply(prompt.confirm(AllowOrDeny.DENY)) }
    }

    /** navigator.share() : le partage d'Android. */
    override fun onSharePrompt(session: GeckoSession, prompt: PromptDelegate.SharePrompt): GeckoResult<PromptResponse> {
        val text = listOfNotNull(prompt.text, prompt.uri).joinToString("\n")
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        prompt.title?.let { i.putExtra(Intent.EXTRA_SUBJECT, it) }
        val ok = runCatching { activity.startActivity(Intent.createChooser(i, "Partager")) }.isSuccess
        return GeckoResult.fromValue(prompt.confirm(if (ok) PromptDelegate.SharePrompt.Result.SUCCESS else PromptDelegate.SharePrompt.Result.FAILURE))
    }
}
