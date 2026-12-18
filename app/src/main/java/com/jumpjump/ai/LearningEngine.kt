package com.jumpjump.ai

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.abs

class LearningEngine(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("jump_learning", Context.MODE_PRIVATE)

    private var factor: Float = prefs.getFloat(KEY_FACTOR, DEFAULT_FACTOR)
        .coerceIn(MIN_FACTOR, MAX_FACTOR)
    private val learningRate: Float = 0.04f

    fun getFactor(): Float = factor

    fun setFactor(value: Float) {
        factor = value.coerceIn(MIN_FACTOR, MAX_FACTOR)
        persist()
    }

    fun reload() {
        factor = prefs.getFloat(KEY_FACTOR, DEFAULT_FACTOR)
            .coerceIn(MIN_FACTOR, MAX_FACTOR)
    }

    fun update(distance: Float, pressTime: Long, outcome: Outcome) {
        if (distance <= 10f || pressTime <= 0L) return
        val actual = pressTime.toFloat() / distance
        when (outcome) {
            Outcome.TOO_FAR ->
                factor -= learningRate * maxOf(0.1f, abs(actual - factor) + 0.15f)
            Outcome.TOO_NEAR ->
                factor += learningRate * maxOf(0.1f, abs(actual - factor) + 0.15f)
            Outcome.GOOD ->
                factor = factor * 0.85f + actual * 0.15f
            Outcome.UNKNOWN -> {}
        }
        factor = factor.coerceIn(MIN_FACTOR, MAX_FACTOR)
        persist()
    }

    fun calculatePressTime(distance: Float): Long {
        return (distance * factor).toLong().coerceIn(MIN_PRESS_MS, MAX_PRESS_MS)
    }

    private fun persist() {
        prefs.edit().putFloat(KEY_FACTOR, factor).apply()
    }

    enum class Outcome { TOO_FAR, TOO_NEAR, GOOD, UNKNOWN }

    companion object {
        private const val KEY_FACTOR = "press_factor"
        const val DEFAULT_FACTOR = 1.35f
        private const val MIN_FACTOR = 0.5f
        private const val MAX_FACTOR = 2.8f
        private const val MIN_PRESS_MS = 80L
        private const val MAX_PRESS_MS = 2000L
    }
}
