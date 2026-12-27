package com.vylia.privacy.domain.shield

/**
 * Nom de domaine valide pour les listes : en minuscules ASCII, 4 à 253 caractères, des étiquettes de 1 à 63 caractères
 * (lettres, chiffres, tirets, ni au début ni à la fin) séparées par des points, et un domaine de premier niveau de 2 à
 * 63 lettres. Même règle que l'expression `^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$`, écrite
 * à la main : les listes en comptent des dizaines de milliers, et l'expression passait par ICU, lent sur Android
 * (un dixième du processeur à chaque ouverture de l'app).
 */
object DomainName {
    fun isValid(name: String): Boolean {
        if (name.length !in 4..253) return false
        val lastDot = name.lastIndexOf('.')
        if (lastDot <= 0) return false
        val tld = name.length - lastDot - 1
        if (tld !in 2..63) return false
        for (i in lastDot + 1 until name.length) if (name[i] !in 'a'..'z') return false
        var start = 0
        while (true) {
            // Étiquette de [start] au point suivant ; vide (deux points de suite) : invalide.
            val end = name.indexOf('.', start)
            if (end - start !in 1..63 || name[start] == '-' || name[end - 1] == '-') return false
            for (i in start until end) {
                val c = name[i]
                if (c !in 'a'..'z' && c !in '0'..'9' && c != '-') return false
            }
            if (end == lastDot) return true
            start = end + 1
        }
    }
}
