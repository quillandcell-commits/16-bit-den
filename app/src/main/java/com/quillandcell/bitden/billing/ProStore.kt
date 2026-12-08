package com.quillandcell.bitden.billing

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

/** What the Pro upgrade sheet shows about the store. */
data class StoreState(
    /** Store is reachable and the Pro product was found. */
    val ready: Boolean = false,
    /** Localised price from Google Play, e.g. "$4.99". */
    val price: String? = null,
    /** A purchase is waiting for payment (e.g. cash at a shop). */
    val pending: Boolean = false,
    /** Something to tell the player (errors, "Purchase restored"). */
    val message: String? = null,
)

/**
 * The store behind the Pro unlock. Two editions (Gradle flavors) provide it:
 *  * freemium: Google Play Billing, one-time "pro_unlock" product (src/freemium)
 *  * paid:     paid-upfront app, no billing library at all, always Pro (src/paid)
 */
interface ProStore {
    val state: StateFlow<StoreState>

    /** True if this edition sells Pro in the app. */
    val sellsPro: Boolean

    /** Connect and restore any existing purchase. Safe to call more than once. */
    fun start()

    /** Ask Google Play again (app resumed, or "Restore purchases"). */
    fun refresh(userInitiated: Boolean = false)

    fun purchase(activity: Activity)

    fun clearMessage()

    companion object {
        /** Play Console in-app product id (one-time, non-consumable). */
        const val PRO_PRODUCT_ID = "pro_unlock"
    }
}
