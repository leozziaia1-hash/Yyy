package com.example.data.analytics

import com.example.data.model.BatteryTelemetryEntity
import kotlin.math.roundToInt

data class BatteryAnalyticsSummary(
    val currentLevel: Int?,
    val minObserved: Int?,
    val maxObserved: Int?,
    val drainRatePerHour: Float?,
    val estimatedHoursRemaining: Float?,
    val sampleCount: Int,
) {
    fun formatRemainingTime(): String {
        val hrs = estimatedHoursRemaining ?: return "Calculando tendencia"
        if (hrs >= 48f) return "~${(hrs / 24f).roundToInt()} días est."
        if (hrs >= 1f) return "~${hrs.roundToInt()} h restantes"
        val mins = (hrs * 60f).roundToInt().coerceAtLeast(5)
        return "~$mins min restantes"
    }
}

object BatteryAnalyticsCalculator {
    fun compute(samples: List<BatteryTelemetryEntity>, currentLevel: Int?): BatteryAnalyticsSummary {
        if (samples.isEmpty()) {
            return BatteryAnalyticsSummary(
                currentLevel = currentLevel,
                minObserved = currentLevel,
                maxObserved = currentLevel,
                drainRatePerHour = null,
                estimatedHoursRemaining = null,
                sampleCount = 0,
            )
        }

        val ordered = samples.sortedBy { it.timestamp }
        var segmentStartIdx = 0
        for (i in 1 until ordered.size) {
            if (ordered[i].batteryLevel - ordered[i - 1].batteryLevel >= 3) {
                segmentStartIdx = i
            }
        }
        val activeSegment = ordered.subList(segmentStartIdx, ordered.size)
        val minVal = activeSegment.minOf { it.batteryLevel }
        val maxVal = activeSegment.maxOf { it.batteryLevel }
        val first = activeSegment.first()
        val last = activeSegment.last()

        val elapsedHours = (last.timestamp - first.timestamp) / 3_600_000f
        val levelDrop = first.batteryLevel - last.batteryLevel

        val drainPerHour = if (elapsedHours >= 0.08f && levelDrop > 0) {
            (levelDrop / elapsedHours).coerceIn(0.1f, 100f)
        } else {
            null
        }

        val effectiveLevel = currentLevel ?: last.batteryLevel
        val remainingHours = if (drainPerHour != null && effectiveLevel > 0) {
            (effectiveLevel / drainPerHour).coerceAtMost(999f)
        } else {
            null
        }

        return BatteryAnalyticsSummary(
            currentLevel = effectiveLevel,
            minObserved = minVal,
            maxObserved = maxVal,
            drainRatePerHour = drainPerHour,
            estimatedHoursRemaining = remainingHours,
            sampleCount = activeSegment.size,
        )
    }
}
