package com.quillandcell.bitden.billing

import android.app.Activity
import android.content.Context
import com.quillandcell.bitden.settings.Entitlements
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "paid" edition: a paid-upfront app. Everything is included; there is nothing to buy and no
 * billing library in the APK at all.
 */
object ProStoreFactory {
    @Suppress("UNUSED_PARAMETER") // same signature as the freemium edition's factory
    fun create(context: Context, entitlements: Entitlements): ProStore = PaidUpfrontStore
}

private object PaidUpfrontStore : ProStore {
    override val state: StateFlow<StoreState> = MutableStateFlow(StoreState(ready = true)).asStateFlow()
    override val sellsPro = false
    override fun start() = Unit
    override fun refresh(userInitiated: Boolean) = Unit
    override fun purchase(activity: Activity) = Unit
    override fun clearMessage() = Unit
}
