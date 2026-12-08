package com.quillandcell.bitden.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.quillandcell.bitden.settings.Entitlements
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** "freemium" edition: Free + one-time Pro unlock through Google Play Billing. */
object ProStoreFactory {
    fun create(context: Context, entitlements: Entitlements): ProStore = PlayBillingStore(context, entitlements)
}

/**
 * Google Play Billing Library 9 for one non-consumable product, [ProStore.PRO_PRODUCT_ID].
 *
 *  * Restores on every launch / resume (queryPurchasesAsync), so a purchase made on another
 *    device, a pending payment that completed, or a refund is always picked up.
 *  * Acknowledges every purchase (unacknowledged purchases are refunded by Google after 3 days).
 *  * The confirmed state is cached by Entitlements, so Pro keeps working offline.
 */
private class PlayBillingStore(context: Context, private val entitlements: Entitlements) : ProStore, PurchasesUpdatedListener {

    private val _state = MutableStateFlow(StoreState())
    override val state: StateFlow<StoreState> = _state.asStateFlow()
    override val sellsPro = true

    private var productDetails: ProductDetails? = null
    private var connecting = false

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    override fun start() {
        if (client.isReady) {
            loadProduct()
            refresh()
            return
        }
        if (connecting) return
        connecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                connecting = false
                if (result.responseCode == BillingResponseCode.OK) {
                    loadProduct()
                    refresh()
                } else {
                    _state.update { it.copy(ready = false) }
                }
            }

            override fun onBillingServiceDisconnected() {
                connecting = false // automatic reconnection handles the next call
            }
        })
    }

    private fun loadProduct() {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(ProStore.PRO_PRODUCT_ID)
                        .setProductType(ProductType.INAPP)
                        .build(),
                ),
            )
            .build()
        client.queryProductDetailsAsync(params) { result, details ->
            if (result.responseCode != BillingResponseCode.OK) return@queryProductDetailsAsync
            val product = details.productDetailsList.firstOrNull { it.productId == ProStore.PRO_PRODUCT_ID }
            productDetails = product
            val price = product?.oneTimePurchaseOfferDetailsList?.firstOrNull()?.formattedPrice
            _state.update { it.copy(ready = product != null, price = price) }
        }
    }

    override fun refresh(userInitiated: Boolean) {
        if (!client.isReady) {
            start()
            if (userInitiated) _state.update { it.copy(message = "Connecting to Google Play… try again in a moment") }
            return
        }
        val params = QueryPurchasesParams.newBuilder().setProductType(ProductType.INAPP).build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode != BillingResponseCode.OK) {
                if (userInitiated) _state.update { it.copy(message = "Couldn't reach Google Play (${result.responseCode})") }
                return@queryPurchasesAsync
            }
            handlePurchases(purchases, authoritative = true)
            if (userInitiated) {
                _state.update {
                    it.copy(message = if (entitlements.isPro.value) "Pro restored" else "No Pro purchase found on this Google account")
                }
            }
        }
    }

    override fun purchase(activity: Activity) {
        val product = productDetails
        if (product == null) {
            _state.update { it.copy(message = "Google Play isn't ready yet. Check your connection and try again.") }
            start()
            return
        }
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product)
        product.oneTimePurchaseOfferDetailsList?.firstOrNull()?.offerToken?.let { productParams.setOfferToken(it) }
        val flow = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(productParams.build())).build()
        val result = client.launchBillingFlow(activity, flow)
        if (result.responseCode != BillingResponseCode.OK) {
            _state.update { it.copy(message = "Couldn't open Google Play (${result.responseCode})") }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> {
                handlePurchases(purchases.orEmpty(), authoritative = false)
                if (entitlements.isPro.value) _state.update { it.copy(message = "Thank you! Pro is unlocked.") }
            }
            BillingResponseCode.USER_CANCELED -> Unit
            BillingResponseCode.ITEM_ALREADY_OWNED -> refresh(userInitiated = true)
            else -> _state.update { it.copy(message = "The purchase didn't go through (${result.responseCode}). You weren't charged.") }
        }
    }

    /**
     * [authoritative] = a full query of this account's purchases: no Pro purchase in it means
     * Pro was refunded/revoked. A purchase-update callback only lists what just changed.
     */
    private fun handlePurchases(purchases: List<Purchase>, authoritative: Boolean) {
        val pro = purchases.filter { ProStore.PRO_PRODUCT_ID in it.products }
        val owned = pro.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val pending = pro.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        when {
            owned != null -> {
                entitlements.setPurchased(true)
                if (!owned.isAcknowledged) acknowledge(owned)
            }
            authoritative -> entitlements.setPurchased(false)
        }
        _state.update {
            it.copy(
                pending = pending && owned == null,
                message = if (pending && owned == null) "Payment pending: Pro unlocks as soon as Google Play confirms it." else it.message,
            )
        }
    }

    private fun acknowledge(purchase: Purchase) {
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
        client.acknowledgePurchase(params) { /* retried on the next refresh() if it failed */ }
    }

    override fun clearMessage() = _state.update { it.copy(message = null) }
}
