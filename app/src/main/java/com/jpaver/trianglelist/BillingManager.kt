package com.jpaver.trianglelist

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/**
 * Google Play Billing 経由でオートレイアウト期間パス (30日 / 7日) を購入・復元・期限後消費するマネージャ。
 * - 有効期限内 (purchaseTime + 期間 > now): acknowledgePurchase のみ行い Play サーバーに保有状態を保持
 *   (再インストール・機種変更時にも同一 Google アカウントなら自動復元可能)。
 * - 有効期限切れ後: consumeAsync で消費し、再購入できる状態へ戻す。
 * - full フレーバーでは接続を行わない。
 */
class BillingManager(
    context: Context,
    private val passStore: AutoLayoutPassStore,
    private val onPassGranted: (productId: String) -> Unit = {},
    private val onPurchaseError: (message: String) -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext ?: context
    private var billingClient: BillingClient? = null
    private val productDetailsMap = LinkedHashMap<String, ProductDetails>()

    fun startConnection() {
        if (BuildConfig.FLAVOR == "full") return
        if (billingClient?.isReady == true) {
            queryProductsAndRestore()
            return
        }
        runCatching {
            val client = billingClient ?: BillingClient.newBuilder(appContext)
                .setListener(this)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()
                )
                .build()
                .also { billingClient = it }
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        queryProductsAndRestore()
                    } else {
                        Log.w(TAG, "Billing setup failed: ${result.responseCode} ${result.debugMessage}")
                    }
                }

                override fun onBillingServiceDisconnected() {
                    Log.d(TAG, "Billing service disconnected")
                }
            })
        }.onFailure { e ->
            Log.w(TAG, "Billing unavailable: ${e.message}")
        }
    }

    fun endConnection() {
        runCatching { billingClient?.endConnection() }
        billingClient = null
    }

    private fun primaryOneTimeOffer(details: ProductDetails): ProductDetails.OneTimePurchaseOfferDetails? =
        details.oneTimePurchaseOfferDetailsList?.firstOrNull() ?: details.oneTimePurchaseOfferDetails

    fun formattedPrice(productId: String, fallback: String): String =
        productDetailsMap[productId]?.let(::primaryOneTimeOffer)?.formattedPrice ?: fallback

    fun launchPurchase(activity: Activity, productId: String) {
        val client = billingClient
        if (client == null || !client.isReady) {
            startConnection()
            onPurchaseError(activity.getString(R.string.billing_not_ready))
            return
        }
        val details = productDetailsMap[productId]
        if (details == null) {
            queryProducts()
            onPurchaseError(activity.getString(R.string.billing_product_unavailable))
            return
        }
        val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
        primaryOneTimeOffer(details)?.offerToken?.takeIf { it.isNotEmpty() }?.let { token ->
            productParamsBuilder.setOfferToken(token)
        }
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParamsBuilder.build()))
            .build()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK &&
            result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED
        ) {
            onPurchaseError(result.debugMessage.ifBlank { "Billing error (${result.responseCode})" })
        }
    }

    fun restorePurchases(onComplete: (restored: Boolean) -> Unit = {}) {
        val client = billingClient
        if (client == null || !client.isReady) {
            startConnection()
            onComplete(false)
            return
        }
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                onComplete(false)
                return@queryPurchasesAsync
            }
            var anyActive = false
            for (purchase in purchases) {
                if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
                    val productId = purchase.products.firstOrNull { AutoLayoutPassStore.durationMsFor(it) != null }
                    val dur = productId?.let { AutoLayoutPassStore.durationMsFor(it) }
                    if (dur != null && purchase.purchaseTime + dur > nowMs()) {
                        anyActive = true
                    }
                }
                handlePurchase(purchase, notify = true)
            }
            onComplete(anyActive)
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { handlePurchase(it, notify = true) }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            else -> onPurchaseError(result.debugMessage.ifBlank { "Billing error (${result.responseCode})" })
        }
    }

    private fun queryProductsAndRestore() {
        queryProducts()
        restoreUnconsumedPurchases()
    }

    private fun queryProducts() {
        val client = billingClient ?: return
        val products = listOf(AutoLayoutPassStore.PRODUCT_7D, AutoLayoutPassStore.PRODUCT_30D).map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder().setProductList(products).build()
        client.queryProductDetailsAsync(params) { result, productDetailsResult ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                for (pd in productDetailsResult.productDetailsList) {
                    productDetailsMap[pd.productId] = pd
                }
            }
        }
    }

    private fun restoreUnconsumedPurchases() {
        val client = billingClient ?: return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                purchases.forEach { handlePurchase(it, notify = false) }
            }
        }
    }

    private fun handlePurchase(purchase: Purchase, notify: Boolean) {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val client = billingClient ?: return
        val productId = purchase.products.firstOrNull { AutoLayoutPassStore.durationMsFor(it) != null } ?: return
        val durationMs = AutoLayoutPassStore.durationMsFor(productId) ?: return
        val expiresAt = purchase.purchaseTime + durationMs

        if (expiresAt > nowMs()) {
            val grantAndNotify = {
                val changed = passStore.syncPlayPass(productId, expiresAt, purchase.purchaseToken)
                if (notify && changed) onPassGranted(productId)
            }
            if (purchase.isAcknowledged) {
                grantAndNotify()
            } else {
                val ackParams = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken)
                    .build()
                client.acknowledgePurchase(ackParams) { result ->
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        grantAndNotify()
                    } else {
                        Log.w(TAG, "Acknowledge failed: ${result.responseCode} ${result.debugMessage}")
                    }
                }
            }
        } else {
            // 有効期限切れ済みのため Play ストア側の保有状態を消費し、再購入可能にする。
            val consumeParams = ConsumeParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            client.consumeAsync(consumeParams) { result, _ ->
                if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                    Log.w(TAG, "Expired consume failed: ${result.responseCode} ${result.debugMessage}")
                }
            }
        }
    }

    companion object {
        private const val TAG = "BillingManager"
    }
}
