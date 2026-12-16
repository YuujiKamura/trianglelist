package com.jpaver.trianglelist

import android.app.Activity
import android.content.Context
import android.util.Log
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
 * Google Play Billing 経由でオートレイアウト期間パス (7日 / 30日) を購入・消費するマネージャ。
 * full フレーバーでは接続を行わない。
 */
class BillingManager(
    context: Context,
    private val passStore: AutoLayoutPassStore,
    private val onPassGranted: (productId: String) -> Unit = {},
    private val onPurchaseError: (message: String) -> Unit = {},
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

    fun formattedPrice(productId: String, fallback: String): String =
        productDetailsMap[productId]?.oneTimePurchaseOfferDetails?.formattedPrice ?: fallback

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
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .build()
                )
            )
            .build()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK &&
            result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED
        ) {
            onPurchaseError(result.debugMessage.ifBlank { "Billing error (${result.responseCode})" })
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { handlePurchase(it) }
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
        client.queryProductDetailsAsync(params) { result, list ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                for (pd in list) {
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
                purchases.forEach { handlePurchase(it) }
            }
        }
    }

    private fun handlePurchase(purchase: Purchase) {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val client = billingClient ?: return
        val productId = purchase.products.firstOrNull { AutoLayoutPassStore.durationMsFor(it) != null } ?: return
        val consumeParams = ConsumeParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        client.consumeAsync(consumeParams) { result, _ ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                if (passStore.grantPass(productId, purchase.purchaseToken)) {
                    onPassGranted(productId)
                }
            } else {
                Log.w(TAG, "Consume failed: ${result.responseCode} ${result.debugMessage}")
            }
        }
    }

    companion object {
        private const val TAG = "BillingManager"
    }
}
