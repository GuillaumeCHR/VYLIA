package com.vylia.privacy.data.trackers

import com.vylia.privacy.domain.model.Tracker
import com.vylia.privacy.domain.model.TrackerSignature

/**
 * Recherche simultanée de toutes les signatures Exodus dans les noms de classes, construite une
 * seule fois par base de signatures.
 *
 * Les `code_signature` Exodus sont des regex appliquées par recherche (`re.search`) aux noms de
 * classes, mais en pratique ce sont des littéraux (`com.facebook.ads.`) où `.` vaut un point. Ces
 * alternatives littérales passent par un automate d'Aho-Corasick : chaque nom de classe est lu une
 * seule fois, quel que soit le nombre de signatures. Les rares alternatives réellement régulières
 * (aucune dans le snapshot actuel) sont testées une à une avec leur regex compilée.
 *
 * Travailler sur les noms de classes complets, et non sur les seuls paquets, permet de détecter
 * les signatures qui visent une classe précise (`com.adobe.mobile.Analytics`).
 */
class TrackerMatcher(signatures: List<TrackerSignature>) {

    private val trackers: List<Tracker> = signatures.map { it.tracker }
    private val trackerIndexById: Map<Int, Int> = trackers.withIndex().associate { (index, tracker) -> tracker.id to index }

    // Automate complet sur les octets UTF-8 : une lecture de tableau par octet, sans parcourir de lien d'échec.
    // Le scan lit des millions de noms : une table de hachage par nœud y coûtait un cinquième du processeur.
    /** Symbole de chaque octet ; 0 pour ceux qu'aucune signature n'emploie. */
    private val symbols = IntArray(256)
    private val symbolCount: Int
    /** Nœud suivant, à l'indice `nœud * symbolCount + symbole`. */
    private val next: IntArray
    /** Traqueurs reconnus en arrivant sur un nœud, `null` pour la plupart. */
    private val outputs: Array<IntArray?>
    private val regexAlternatives = mutableListOf<Pair<Regex, Int>>()

    init {
        val literals = mutableListOf<Pair<ByteArray, Int>>()
        signatures.forEachIndexed { trackerIndex, signature ->
            for (alternative in splitTopLevel(signature.codeSignature.pattern)) {
                when {
                    alternative.isEmpty() -> Unit
                    alternative.any { it in REGEX_METACHARACTERS } -> regexAlternatives.add(Regex(alternative) to trackerIndex)
                    else -> literals.add(alternative.encodeToByteArray() to trackerIndex)
                }
            }
        }

        var lastSymbol = 0
        for ((literal, _) in literals) for (byte in literal) {
            if (symbols[byte.toInt() and 0xFF] == 0) symbols[byte.toInt() and 0xFF] = ++lastSymbol
        }
        symbolCount = lastSymbol + 1
        // Classes internes : `Foo$Bar` → `Foo.Bar`, comme le `.` des regex Exodus les accepte.
        symbols['$'.code] = symbols['.'.code]

        // Arbre des signatures. 0 = pas d'enfant : la racine n'est l'enfant de personne.
        val table = IntArray((literals.sumOf { it.first.size } + 1) * symbolCount)
        val nodeOutputs = mutableListOf(mutableSetOf<Int>())
        for ((literal, trackerIndex) in literals) {
            var node = 0
            for (byte in literal) {
                val edge = node * symbolCount + symbols[byte.toInt() and 0xFF]
                if (table[edge] == 0) {
                    table[edge] = nodeOutputs.size
                    nodeOutputs.add(mutableSetOf())
                }
                node = table[edge]
            }
            nodeOutputs[node].add(trackerIndex)
        }

        // En largeur : chaque nœud hérite des sorties de son lien d'échec, et de ses transitions là où il n'a pas d'enfant.
        val failure = IntArray(nodeOutputs.size)
        val queue = ArrayDeque<Int>()
        for (symbol in 0 until symbolCount) if (table[symbol] != 0) queue.addLast(table[symbol])
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            for (symbol in 0 until symbolCount) {
                val edge = node * symbolCount + symbol
                val fallback = table[failure[node] * symbolCount + symbol]
                val child = table[edge]
                if (child == 0) {
                    table[edge] = fallback
                } else {
                    failure[child] = fallback
                    nodeOutputs[child].addAll(nodeOutputs[fallback])
                    queue.addLast(child)
                }
            }
        }
        next = table.copyOf(nodeOutputs.size * symbolCount)
        outputs = Array(nodeOutputs.size) { node -> nodeOutputs[node].takeIf { it.isNotEmpty() }?.toIntArray() }
    }

    /**
     * Version de la détection : invalide le cache persistant quand les signatures de code changent. Les noms et les
     * catégories n'y entrent pas : ils ne changent pas ce qui est détecté, et [trackersById] les relit dans la base en
     * service. Une correction de catégories recalcule donc les notes sans relire le code des apps.
     */
    val version: String = signatures.joinToString("\n") { "${it.tracker.id}:${it.codeSignature.pattern}" }
        .hashCode().toString(16)

    fun trackersById(ids: List<Int>): List<Tracker> = ids.mapNotNull { id -> trackerIndexById[id]?.let(trackers::get) }

    fun newScan() = Scan()

    /** Accumule les traqueurs trouvés dans les noms de classes d'une app (tous ses DEX). */
    inner class Scan {
        private val found = BooleanArray(trackers.size)

        fun accept(className: String) = className.encodeToByteArray().let { accept(it, it.size) }

        /** Nom de classe en UTF-8, dans les [length] premiers octets de [name] (tampon réutilisable par l'appelant). */
        fun accept(name: ByteArray, length: Int) {
            var node = 0
            for (i in 0 until length) {
                node = next[node * symbolCount + symbols[name[i].toInt() and 0xFF]]
                outputs[node]?.let { for (trackerIndex in it) found[trackerIndex] = true }
            }
            if (regexAlternatives.isNotEmpty()) acceptRegex(name.decodeToString(0, length))
        }

        private fun acceptRegex(className: String) {
            for ((regex, trackerIndex) in regexAlternatives) {
                if (!found[trackerIndex] && regex.containsMatchIn(className)) found[trackerIndex] = true
            }
        }

        fun result(): List<Tracker> = trackers.filterIndexed { index, _ -> found[index] }
    }

    private companion object {
        /** Tout sauf `.` : les signatures qui en contiennent sont de vraies regex. */
        const val REGEX_METACHARACTERS = "\\[](){}*+?^$"

        /** Alternatives de premier niveau : un `|` dans un groupe, une classe ou échappé n'en sépare pas. */
        fun splitTopLevel(pattern: String): List<String> {
            val parts = mutableListOf<String>()
            var depth = 0
            var inClass = false
            var start = 0
            var i = 0
            while (i < pattern.length) {
                when (pattern[i]) {
                    '\\' -> i++
                    '[' -> inClass = true
                    ']' -> inClass = false
                    '(' -> if (!inClass) depth++
                    ')' -> if (!inClass) depth--
                    '|' -> if (!inClass && depth == 0) {
                        parts += pattern.substring(start, i)
                        start = i + 1
                    }
                }
                i++
            }
            parts += pattern.substring(start)
            return parts
        }
    }
}
