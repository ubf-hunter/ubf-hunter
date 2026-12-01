package fr.suivifinances.core

/** Saisie et affichage des montants en euros, indépendants de la langue du téléphone. */
object Money {
    /** 99 999 999,99 € */
    const val MAX_CENTS = 9_999_999_999L
    private const val NBSP = " "
    private val INPUT = Regex("^(\\d{1,10})(?:[.,](\\d{0,2}))?$")

    /** « 12,5 », « 12.50 », « 1 250,50 € » → centimes. `null` si la saisie n'est pas un montant valide. */
    fun parseCents(input: String): Long? {
        val cleaned = input.filterNot { it.isWhitespace() || it == ' ' || it == ' ' || it == '€' }
        val m = INPUT.matchEntire(cleaned) ?: return null
        val cents = m.groupValues[1].toLong() * 100 + m.groupValues[2].padEnd(2, '0').toLong()
        return if (cents <= MAX_CENTS) cents else null
    }

    /** « 1 250,50 € » avec espaces insécables. */
    fun format(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        return "$sign${group(Math.abs(cents) / 100)},${twoDigits(Math.abs(cents) % 100)}$NBSP€"
    }

    /** Valeur pour pré-remplir un champ de saisie : « 12,50 ». */
    fun toInput(cents: Long): String = "${cents / 100},${twoDigits(cents % 100)}"

    private fun twoDigits(n: Long) = n.toString().padStart(2, '0')
    private fun group(n: Long) = n.toString().reversed().chunked(3).joinToString(NBSP).reversed()
}
