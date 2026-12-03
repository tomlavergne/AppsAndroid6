package fr.messages.sms

import java.text.Normalizer

/**
 * Alphabet GSM 03.38 : un SMS fait 160 caractères (153 par morceau s'il est découpé) tant que
 * tous ses caractères en font partie, sinon il passe en UCS-2 : 70 caractères (67 par morceau).
 * Kotlin pur, testé sur JVM.
 */
object Gsm7 {
    private const val BASIC =
        "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?" +
            "¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"

    /** Table d'extension : chacun de ces caractères compte double. */
    private const val EXT = "\u000C^{}\\[~]|€"

    /** Remplacements de [simplify] pour les caractères courants hors alphabet. */
    private val MAP = mapOf(
        'ç' to "c", 'â' to "a", 'ê' to "e", 'î' to "i", 'ô' to "o", 'û' to "u", 'ë' to "e", 'ï' to "i", 'ÿ' to "y",
        'á' to "a", 'í' to "i", 'ó' to "o", 'ú' to "u", 'ã' to "a", 'õ' to "o",
        'À' to "A", 'Â' to "A", 'È' to "E", 'Ê' to "E", 'Ë' to "E", 'Î' to "I", 'Ï' to "I", 'Ô' to "O", 'Ù' to "U", 'Û' to "U",
        'œ' to "oe", 'Œ' to "OE",
        '’' to "'", '‘' to "'", '‚' to "'", '“' to "\"", '”' to "\"", '„' to "\"", '«' to "\"", '»' to "\"",
        '…' to "...", '–' to "-", '—' to "-", ' ' to " ", ' ' to " ", ' ' to " ", '•' to "-",
    )

    class Count(val segments: Int, val remaining: Int, val unicode: Boolean)

    fun isGsm(c: Char) = BASIC.indexOf(c) >= 0 || EXT.indexOf(c) >= 0

    /** Nombre de SMS pour ce texte, et caractères restants dans le dernier. */
    fun count(text: String): Count {
        if (text.isEmpty()) return Count(0, 160, false)
        if (text.all(::isGsm)) {
            var units = 0
            for (c in text) units += if (EXT.indexOf(c) >= 0) 2 else 1
            if (units <= 160) return Count(1, 160 - units, false)
            val seg = (units + 152) / 153
            return Count(seg, seg * 153 - units, false)
        }
        val units = text.length
        if (units <= 70) return Count(1, 70 - units, true)
        val seg = (units + 66) / 67
        return Count(seg, seg * 67 - units, true)
    }

    /**
     * Remplace les caractères hors alphabet GSM par un équivalent (ê → e, œ → oe, ’ → ') pour
     * rester à 160 caractères par SMS. Les accents de l'alphabet (é, è, à, ù) sont gardés ; ce qui
     * n'a pas d'équivalent (émojis) reste tel quel.
     */
    fun simplify(text: String): String = buildString(text.length) {
        for (c in text) {
            when {
                isGsm(c) -> append(c)
                MAP.containsKey(c) -> append(MAP[c])
                else -> {
                    val d = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
                        .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
                    append(if (d.isNotEmpty() && d.all(::isGsm)) d else c.toString())
                }
            }
        }
    }
}
