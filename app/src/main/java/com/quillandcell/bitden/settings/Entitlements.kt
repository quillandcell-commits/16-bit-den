package com.quillandcell.bitden.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Free vs Pro.
 *
 * Free: play every game, Pixel-perfect & Sharp bilinear pictures, 1 manual save-state slot
 * plus the auto-save. Pro (one-time purchase): everything in [ProFeature].
 * Every gated feature checks [has] in one place, so the rest of the app never talks to billing.
 */
enum class ProFeature(val label: String, val description: String) {
    REWIND("Rewind", "Hold ⏪ to undo a missed jump — up to a minute or more of history"),
    FAST_FORWARD("Fast-forward", "2x or 4x speed for grinding and slow cutscenes"),
    SHADER_PACK("CRT & LCD shaders", "Subtle TV scanlines and handheld LCD grid looks"),
    UNLIMITED_SAVE_STATES("Unlimited save states", "As many slots as you want, with thumbnails"),
    CHEATS("Cheat codes", "Game Genie and Pro Action Replay, saved per game"),
    SAVE_EXPORT("Save backup & export", "Move .srm battery saves to and from PC emulators; back up everything"),
}

/**
 * [allowDebugOverride] is BuildConfig.DEBUG. In release builds a leftover "pretend Free/Pro" value
 * (from testing a debug build, or restored from a backup) is deleted and never read.
 */
class Entitlements(
    context: Context,
    private val paidUpfront: Boolean,
    private val allowDebugOverride: Boolean,
) {
    private val prefs = context.applicationContext.getSharedPreferences("entitlements", Context.MODE_PRIVATE)

    /** Last purchase state Google Play confirmed (so Pro works offline). */
    private var purchased = prefs.getBoolean(KEY_PURCHASED, false)

    /** Debug builds only: pretend to be Free or Pro to test both (null = real state). */
    private var debugOverride: Boolean? = when {
        !allowDebugOverride -> { if (prefs.contains(KEY_DEBUG)) prefs.edit { remove(KEY_DEBUG) }; null }
        prefs.contains(KEY_DEBUG) -> prefs.getBoolean(KEY_DEBUG, false)
        else -> null
    }

    private val _isPro = MutableStateFlow(compute())
    val isPro: StateFlow<Boolean> = _isPro.asStateFlow()

    /** The paid-upfront edition: everything is included, there is nothing to buy. */
    val isPaidEdition get() = paidUpfront

    fun has(@Suppress("UNUSED_PARAMETER") feature: ProFeature): Boolean = _isPro.value

    /** Called by the billing layer after Google Play confirms (or no longer reports) the purchase. */
    fun setPurchased(value: Boolean) {
        purchased = value
        prefs.edit { putBoolean(KEY_PURCHASED, value) }
        _isPro.value = compute()
    }

    fun setDebugOverride(value: Boolean?) {
        if (!allowDebugOverride) return
        debugOverride = value
        prefs.edit { if (value == null) remove(KEY_DEBUG) else putBoolean(KEY_DEBUG, value) }
        _isPro.value = compute()
    }

    val debugOverrideValue: Boolean? get() = debugOverride

    private fun compute(): Boolean = effectivePro(debugOverride, allowDebugOverride, paidUpfront, purchased)

    private companion object {
        const val KEY_PURCHASED = "pro_purchased"
        const val KEY_DEBUG = "debug_force_pro"
    }
}
