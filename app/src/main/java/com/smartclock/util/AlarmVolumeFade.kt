package com.smartclock.util

object AlarmVolumeFade {
    const val START_VOLUME = 0.15f
    const val END_VOLUME = 1.0f
    const val STEP_INTERVAL_MS = 500L
    const val TOTAL_STEPS = 30

    fun volumeAtStep(step: Int, totalSteps: Int = TOTAL_STEPS): Float {
        if (totalSteps <= 0) return END_VOLUME
        val clampedStep = step.coerceIn(0, totalSteps)
        val fraction = clampedStep.toFloat() / totalSteps.toFloat()
        return (START_VOLUME + (END_VOLUME - START_VOLUME) * fraction)
            .coerceIn(START_VOLUME, END_VOLUME)
    }
}
