package com.kamandar.app.analytics

import kotlin.math.ceil

object SessionStatistics {
    fun median(values: List<Long>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[middle].toDouble()
        } else {
            (sorted[middle - 1].toDouble() + sorted[middle].toDouble()) / 2.0
        }
    }

    /** Nearest-rank percentile: rank = ceil(p * n), with p in (0, 1]. */
    fun percentile(values: List<Long>, percentile: Double): Long? {
        if (values.isEmpty() || percentile <= 0.0 || percentile > 1.0) return null
        val sorted = values.sorted()
        val rank = ceil(percentile * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    fun meanAbsoluteJitter(values: List<Long>): Double? {
        if (values.size < 2) return null
        return values.zipWithNext().map { (a, b) ->
            kotlin.math.abs(b.toDouble() - a.toDouble())
        }.average()
    }
}
