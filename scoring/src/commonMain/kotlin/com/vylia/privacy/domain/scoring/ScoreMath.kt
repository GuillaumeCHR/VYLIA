package com.vylia.privacy.domain.scoring

import kotlin.math.max
import kotlin.math.roundToInt

/** Calculs communs aux deux notes VYLIA : celle d'Android (capacités) et celle d'iOS (activité observée). */
object ScoreMath {
    /** Lettre de la première tranche atteinte, de la plus haute à la plus basse. */
    fun letter(score: Int, grades: List<Grade>): String = grades.sortedByDescending { it.min }.first { score >= it.min }.grade

    /** Base moins les pénalités, arrondie, jamais négative. */
    fun total(base: Int, vararg penalties: Double): Int = max(0, (base - penalties.sum()).roundToInt())
}
