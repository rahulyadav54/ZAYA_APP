package com.zayaai.app

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.*
import com.zayaai.app.ads.AppOpenAdManager
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Real Google Play Billing v7 integration + Server-Verified Subscription Coordinator.
 *
 * Responsibilities:
 * - Connects to Google Play BillingClient and retrieves real localized product pricing.
 * - Initiates Google Play subscription flows (supporting trials, base plans, upgrades/downgrades).
 * - Never unlocks Pro on client callback alone: submits purchase tokens to backend `/api/billing/verify`
 *   which verifies against Google Play Developer API v3 and returns authoritative entitlement.
 * - Handles Pending purchases without unlocking Pro prematurely.
 * - Supports Restore Purchases across reinstalls and multiple devices via `queryPurchasesAsync` + `/api/billing/restore`.
 * - Broadcasts authoritative `EntitlementState` and triggers global Paywall when 2 free AI prompts are exhausted.
 */
class BillingManager(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val onPurchasesVerified: suspend (List<Purchase>) -> Unit,
    private val onPendingPurchase: () -> Unit,
    private val onBillingStateChanged: (BillingUiState) -> Unit,
    private val getCurrentUiState: () -> BillingUiState,
    private val getPlans: () -> List<SubscriptionPlanConfig>,
    private val trackEvent: (String, String?, String?) -> Unit
) : PurchasesUpdatedListener {

    companion object {
        private const val TAG = "BillingManager"
    }

    private var cachedProductDetails: List<ProductDetails> = emptyList()
    private var reconnectDelayMs = 2000L

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .build()

    fun startConnection(onConnected: (() -> Unit)? = null) {
        if (billingClient.isReady) {
            onConnected?.invoke()
            return
        }
        onBillingStateChanged(getCurrentUiState().copy(isLoadingProducts = true, errorMessage = null))
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    reconnectDelayMs = 2000L
                    onBillingStateChanged(
                        getCurrentUiState().copy(
                            isBillingReady = true,
                            billingUnavailableReason = null
                        )
                    )
                    scope.launch {
                        queryAvailableProducts()
                        queryExistingPlayPurchases(silent = true)
                        onConnected?.invoke()
                    }
                } else {
                    Log.w(TAG, "Billing setup failed: ${result.responseCode} - ${result.debugMessage}")
                    onBillingStateChanged(
                        getCurrentUiState().copy(
                            isBillingReady = false,
                            isLoadingProducts = false,
                            billingUnavailableReason = mapBillingSetupError(result)
                        )
                    )
                }
            }

            override fun onBillingServiceDisconnected() {
                onBillingStateChanged(getCurrentUiState().copy(isBillingReady = false))
                scope.launch {
                    delay(reconnectDelayMs)
                    reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(32000L)
                    startConnection()
                }
            }
        })
    }

    suspend fun queryAvailableProducts() {
        if (!billingClient.isReady) {
            onBillingStateChanged(getCurrentUiState().copy(isLoadingProducts = false))
            return
        }
        onBillingStateChanged(getCurrentUiState().copy(isLoadingProducts = true, errorMessage = null))
        val planConfigs = getPlans().filter { it.isAvailable }.ifEmpty { defaultPlanConfigs() }

        val subsProducts = planConfigs
            .filter { it.billingPeriod != "LIFETIME" }
            .map { config ->
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(config.productId)
                    .setProductType(BillingClient.ProductType.SUBS)
                    .build()
            }

        val inAppProducts = planConfigs
            .filter { it.billingPeriod == "LIFETIME" }
            .map { config ->
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(config.productId)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
            }

        val allDetails = mutableListOf<ProductDetails>()
        if (subsProducts.isNotEmpty()) {
            val res = billingClient.queryProductDetails(
                QueryProductDetailsParams.newBuilder().setProductList(subsProducts).build()
            )
            if (res.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                res.productDetailsList?.let { allDetails.addAll(it) }
            }
        }
        if (inAppProducts.isNotEmpty()) {
            val res = billingClient.queryProductDetails(
                QueryProductDetailsParams.newBuilder().setProductList(inAppProducts).build()
            )
            if (res.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                res.productDetailsList?.let { allDetails.addAll(it) }
            }
        }

        cachedProductDetails = allDetails
        val offers = buildOfferOptions(planConfigs, allDetails)
        val unavailableMsg = if (offers.none { it.isPurchasable }) {
            "Google Play subscription products are not yet published for this build or device account."
        } else null

        onBillingStateChanged(
            getCurrentUiState().copy(
                isLoadingProducts = false,
                offers = offers,
                billingUnavailableReason = unavailableMsg
            )
        )
    }

    private fun buildOfferOptions(
        planConfigs: List<SubscriptionPlanConfig>,
        detailsList: List<ProductDetails>
    ): List<PlayOfferOption> {
        val rawOptions = planConfigs.map { config ->
            val details = detailsList.firstOrNull { it.productId == config.productId }
            if (details == null) {
                PlayOfferOption(
                    planConfig = config,
                    productDetails = null,
                    offerToken = null,
                    formattedPrice = null,
                    priceAmountMicros = null,
                    priceCurrencyCode = null,
                    billingPeriodLabel = when (config.billingPeriod) {
                        "YEARLY" -> "per year"
                        "LIFETIME" -> "one-time"
                        else -> "per month"
                    },
                    freeTrialDescription = null
                )
            } else if (details.productType == BillingClient.ProductType.INAPP) {
                val otp = details.oneTimePurchaseOfferDetails
                PlayOfferOption(
                    planConfig = config,
                    productDetails = details,
                    offerToken = null,
                    formattedPrice = otp?.formattedPrice,
                    priceAmountMicros = otp?.priceAmountMicros,
                    priceCurrencyCode = otp?.priceCurrencyCode,
                    billingPeriodLabel = "one-time",
                    freeTrialDescription = null
                )
            } else {
                val offers = details.subscriptionOfferDetails.orEmpty()
                val chosenOffer = offers.firstOrNull { offer ->
                    (!config.offerId.isNullOrBlank() && offer.offerId == config.offerId) ||
                        (!config.basePlanId.isNullOrBlank() && offer.basePlanId == config.basePlanId)
                } ?: offers.firstOrNull()

                val phases = chosenOffer?.pricingPhases?.pricingPhaseList.orEmpty()
                val recurringPhase = phases.lastOrNull()
                val freePhase = phases.firstOrNull { it.priceAmountMicros == 0L }
                val trialLabel = freePhase?.let { formatIsoBillingPeriod(it.billingPeriod, prefix = "Free ") }

                PlayOfferOption(
                    planConfig = config,
                    productDetails = details,
                    offerToken = chosenOffer?.offerToken,
                    formattedPrice = recurringPhase?.formattedPrice,
                    priceAmountMicros = recurringPhase?.priceAmountMicros,
                    priceCurrencyCode = recurringPhase?.priceCurrencyCode,
                    billingPeriodLabel = when (config.billingPeriod) {
                        "YEARLY" -> "per year"
                        else -> "per month"
                    },
                    freeTrialDescription = trialLabel
                )
            }
        }

        val monthlyMicros = rawOptions.firstOrNull { it.planConfig.billingPeriod == "MONTHLY" }?.priceAmountMicros
        val yearlyMicros = rawOptions.firstOrNull { it.planConfig.billingPeriod == "YEARLY" }?.priceAmountMicros
        val verifiedSavings = SubscriptionRulesEngine.calculateYearlySavingsPercent(monthlyMicros, yearlyMicros)

        return rawOptions.map { option ->
            if (option.planConfig.billingPeriod == "YEARLY" && verifiedSavings != null) {
                option.copy(calculatedSavingsPercent = verifiedSavings)
            } else {
                option
            }
        }
    }

    suspend fun queryExistingPlayPurchases(silent: Boolean = false): List<Purchase> {
        if (!billingClient.isReady) return emptyList()
        val found = mutableListOf<Purchase>()

        val subsResult = billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        )
        if (subsResult.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
            found.addAll(subsResult.purchasesList)
        }

        val inAppResult = billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        )
        if (inAppResult.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
            found.addAll(inAppResult.purchasesList)
        }

        val actionable = found.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (actionable.isNotEmpty() && !silent) {
            onPurchasesVerified(actionable)
        } else if (actionable.isNotEmpty()) {
            val unacked = actionable.filter { !it.isAcknowledged }
            if (unacked.isNotEmpty()) onPurchasesVerified(unacked)
        }
        return found
    }

    fun launchPurchaseFlow(activity: Activity, offer: PlayOfferOption) {
        if (!billingClient.isReady) {
            onBillingStateChanged(
                getCurrentUiState().copy(
                    errorMessage = "Google Play Billing is still connecting. Please try again in a moment."
                )
            )
            startConnection()
            return
        }

        val details = offer.productDetails
        if (details == null || !offer.isPurchasable) {
            onBillingStateChanged(
                getCurrentUiState().copy(
                    errorMessage = "This plan is not available in Google Play for your account yet."
                )
            )
            return
        }

        scope.launch {
            onBillingStateChanged(
                getCurrentUiState().copy(isPurchasing = true, errorMessage = null, infoMessage = null)
            )
            trackEvent("purchase_started", offer.planConfig.productId, offer.planConfig.planName)

            val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
            if (details.productType == BillingClient.ProductType.SUBS && !offer.offerToken.isNullOrBlank()) {
                productParamsBuilder.setOfferToken(offer.offerToken)
            }

            val flowBuilder = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(productParamsBuilder.build()))

            // Support seamless Upgrade / Downgrade between subscription plans
            if (details.productType == BillingClient.ProductType.SUBS) {
                val existingSubs = billingClient.queryPurchasesAsync(
                    QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
                ).purchasesList
                val activeOldSub = existingSubs.firstOrNull {
                    it.purchaseState == Purchase.PurchaseState.PURCHASED &&
                        it.products.firstOrNull() != details.productId
                }
                if (activeOldSub != null) {
                    flowBuilder.setSubscriptionUpdateParams(
                        BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                            .setOldPurchaseToken(activeOldSub.purchaseToken)
                            .setSubscriptionReplacementMode(
                                BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION
                            )
                            .build()
                    )
                }
            }

            withContext(Dispatchers.Main) {
                val launchResult = billingClient.launchBillingFlow(activity, flowBuilder.build())
                if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    onBillingStateChanged(
                        getCurrentUiState().copy(
                            isPurchasing = false,
                            errorMessage = mapBillingError(launchResult)
                        )
                    )
                }
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases.orEmpty()
                if (list.isEmpty()) {
                    onBillingStateChanged(getCurrentUiState().copy(isPurchasing = false))
                    return
                }
                val hasPending = list.any { it.purchaseState == Purchase.PurchaseState.PENDING }
                val purchased = list.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }

                if (hasPending && purchased.isEmpty()) {
                    onBillingStateChanged(
                        getCurrentUiState().copy(
                            isPurchasing = false,
                            infoMessage = "Payment is pending confirmation from Google Play. Pro unlocks once payment clears."
                        )
                    )
                    onPendingPurchase()
                    return
                }

                if (purchased.isNotEmpty()) {
                    scope.launch {
                        onPurchasesVerified(purchased)
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                trackEvent("purchase_cancelled", getCurrentUiState().selectedProductId, null)
                onBillingStateChanged(
                    getCurrentUiState().copy(
                        isPurchasing = false,
                        infoMessage = "Purchase canceled. You can upgrade anytime."
                    )
                )
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                scope.launch {
                    val existing = queryExistingPlayPurchases(silent = false)
                    if (existing.isEmpty()) {
                        onBillingStateChanged(
                            getCurrentUiState().copy(
                                isPurchasing = false,
                                infoMessage = "You already own an active subscription. Tap Restore Purchases to sync it."
                            )
                        )
                    }
                }
            }
            else -> {
                trackEvent("purchase_failed", getCurrentUiState().selectedProductId, billingResult.debugMessage)
                onBillingStateChanged(
                    getCurrentUiState().copy(
                        isPurchasing = false,
                        errorMessage = mapBillingError(billingResult)
                    )
                )
            }
        }
    }

    suspend fun acknowledgeIfNeeded(purchase: Purchase) {
        if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED && !purchase.isAcknowledged) {
            val params = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            billingClient.acknowledgePurchase(params)
        }
    }

    fun endConnection() {
        if (billingClient.isReady) billingClient.endConnection()
    }

    private fun mapBillingSetupError(result: BillingResult): String {
        return when (result.responseCode) {
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
                "Google Play Billing is unavailable on this device. Please ensure Play Store is signed in and updated."
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingClient.BillingResponseCode.NETWORK_ERROR ->
                "Unable to connect to Google Play. Check your internet connection."
            else -> "Play Billing unavailable (${result.responseCode})."
        }
    }

    private fun mapBillingError(result: BillingResult): String {
        return when (result.responseCode) {
            BillingClient.BillingResponseCode.ITEM_UNAVAILABLE ->
                "This subscription plan is currently unavailable in Google Play."
            BillingClient.BillingResponseCode.DEVELOPER_ERROR ->
                "Subscription product configuration mismatch in Play Console."
            BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingClient.BillingResponseCode.NETWORK_ERROR ->
                "Connection to Google Play interrupted. Please try again."
            else -> "Purchase could not be completed (${result.responseCode})."
        }
    }

    private fun formatIsoBillingPeriod(isoPeriod: String?, prefix: String = ""): String {
        return when (isoPeriod) {
            "P3D" -> "${prefix}3-day trial"
            "P7D", "P1W" -> "${prefix}7-day trial"
            "P14D", "P2W" -> "${prefix}14-day trial"
            "P1M" -> "${prefix}1-month trial"
            else -> if (isoPeriod.isNullOrBlank()) "" else "${prefix}trial ($isoPeriod)"
        }
    }

    private fun defaultPlanConfigs(): List<SubscriptionPlanConfig> = listOf(
        SubscriptionPlanConfig(
            id = "monthly_pro",
            productId = "zaya_pro_monthly",
            basePlanId = "monthly-base",
            offerId = null,
            planName = "Monthly Pro",
            billingPeriod = "MONTHLY",
            description = "Full access to every AI ZAYA tool with monthly flexibility",
            isAvailable = true,
            trialEligible = false,
            sortOrder = 1
        ),
        SubscriptionPlanConfig(
            id = "yearly_pro",
            productId = "zaya_pro_yearly",
            basePlanId = "yearly-base",
            offerId = null,
            planName = "Yearly Pro",
            billingPeriod = "YEARLY",
            description = "Full access to every AI ZAYA tool billed annually",
            isAvailable = true,
            trialEligible = true,
            sortOrder = 2
        )
    )
}

/**
 * Process-scoped centralized Subscription, Entitlement & Paywall Coordinator.
 * Shared across `MainActivity`, `AIService`, ViewModels, AdMob, Profile & Settings.
 */
class SubscriptionCoordinator private constructor(private val appContext: Context) {

    companion object {
        private const val TAG = "SubscriptionCoordinator"
        private const val PREFS_NAME = "zaya_entitlement_cache_v1"

        @Volatile
        private var INSTANCE: SubscriptionCoordinator? = null

        fun getInstance(context: Context): SubscriptionCoordinator {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SubscriptionCoordinator(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val backendBaseUrl: String
        get() {
            val url = BuildConfig.BACKEND_URL
            return if (url.endsWith("/")) url else "$url/"
        }

    private val _entitlement = MutableStateFlow(EntitlementState())
    val entitlement: StateFlow<EntitlementState> = _entitlement.asStateFlow()

    private val _subscriptions = MutableStateFlow<List<SubscriptionRecord>>(emptyList())
    val subscriptions: StateFlow<List<SubscriptionRecord>> = _subscriptions.asStateFlow()

    private val _billingUiState = MutableStateFlow(BillingUiState())
    val billingUiState: StateFlow<BillingUiState> = _billingUiState.asStateFlow()

    private val _paywallTrigger = MutableStateFlow<PaywallTriggerEvent?>(null)
    val paywallTrigger: StateFlow<PaywallTriggerEvent?> = _paywallTrigger.asStateFlow()

    @Volatile
    var isPaywallVisible: Boolean = false

    private var remotePlans: List<SubscriptionPlanConfig> = emptyList()

    val billingManager: BillingManager = BillingManager(
        appContext = appContext,
        scope = scope,
        onPurchasesVerified = { purchases -> verifyPurchasesOnServer(purchases) },
        onPendingPurchase = {
            val current = _entitlement.value
            _entitlement.value = current.copy(
                subscriptionTier = SubscriptionStatus.PURCHASE_PENDING,
                isPro = false
            )
            persistCachedEntitlement(_entitlement.value)
        },
        onBillingStateChanged = { ui -> _billingUiState.value = ui },
        getCurrentUiState = { _billingUiState.value },
        getPlans = { remotePlans },
        trackEvent = { name, productId, note ->
            scope.launch { trackAnalytic(name, productId = productId, planName = note) }
        }
    )

    init {
        hydrateFromCacheForCurrentUser()
        billingManager.startConnection()
        scope.launch {
            fetchRemotePlans()
            refreshEntitlement()
        }
    }

    private fun currentUid(): String {
        return FirebaseAuth.getInstance().currentUser?.uid ?: "guest_local"
    }

    suspend fun getFirebaseIdToken(forceRefresh: Boolean = false): String? {
        return try {
            FirebaseAuth.getInstance().currentUser?.getIdToken(forceRefresh)?.await()?.token
        } catch (e: Exception) {
            Log.w(TAG, "Failed to retrieve Firebase ID token: ${e.message}")
            null
        }
    }

    fun onUserAuthenticated() {
        hydrateFromCacheForCurrentUser()
        scope.launch {
            fetchRemotePlans()
            refreshEntitlement()
            billingManager.queryAvailableProducts()
        }
    }

    fun onUserSignedOut() {
        _entitlement.value = EntitlementState()
        _subscriptions.value = emptyList()
        _paywallTrigger.value = null
        syncAdMobSuppression()
    }

    fun selectProduct(productId: String) {
        _billingUiState.value = _billingUiState.value.copy(
            selectedProductId = productId,
            errorMessage = null,
            infoMessage = null
        )
    }

    fun clearMessages() {
        _billingUiState.value = _billingUiState.value.copy(errorMessage = null, infoMessage = null)
    }

    fun requestPaywall(
        feature: AIUsageFeature? = null,
        exhaustedQuota: Boolean = false,
        message: String? = null
    ) {
        if (isPaywallVisible) return
        _paywallTrigger.value = PaywallTriggerEvent(
            feature = feature,
            exhaustedQuota = exhaustedQuota,
            message = message
        )
        scope.launch {
            trackAnalytic(
                eventName = "paywall_impression",
                aiFeature = feature?.wireId,
                planName = if (exhaustedQuota) "limit_reached" else "voluntary"
            )
        }
    }

    fun dismissPaywallTrigger() {
        _paywallTrigger.value = null
    }

    suspend fun fetchRemotePlans(): List<SubscriptionPlanConfig> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("${backendBaseUrl}api/billing/plans")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: return@use
                if (!resp.isSuccessful) return@use
                val json = JSONObject(raw)
                val arr = json.optJSONArray("plans") ?: return@use
                val parsed = mutableListOf<SubscriptionPlanConfig>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    parsed.add(
                        SubscriptionPlanConfig(
                            id = o.optString("id"),
                            productId = o.optString("product_id"),
                            basePlanId = o.optString("base_plan_id").ifBlank { null },
                            offerId = o.optString("offer_id").ifBlank { null },
                            planName = o.optString("plan_name"),
                            billingPeriod = o.optString("billing_period"),
                            description = o.optString("description"),
                            isAvailable = o.optBoolean("is_available", true),
                            trialEligible = o.optBoolean("trial_eligible", false),
                            promoOfferLabel = o.optString("promo_offer_label").ifBlank { null },
                            sortOrder = o.optInt("sort_order", i)
                        )
                    )
                }
                if (parsed.isNotEmpty()) {
                    remotePlans = parsed
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "fetchRemotePlans failed: ${e.message}")
        }
        remotePlans
    }

    suspend fun refreshEntitlement(): EntitlementState = withContext(Dispatchers.IO) {
        val token = getFirebaseIdToken()
        if (token.isNullOrBlank()) {
            return@withContext _entitlement.value
        }

        try {
            val req = Request.Builder()
                .url("${backendBaseUrl}api/entitlement")
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string() ?: ""
                if (resp.isSuccessful && bodyStr.isNotBlank()) {
                    val root = JSONObject(bodyStr)
                    root.optJSONObject("entitlement")?.let { entJson ->
                        val parsed = parseEntitlementJson(entJson, synced = true)
                        updateAuthoritativeEntitlement(parsed)
                    }
                    root.optJSONArray("subscriptions")?.let { subsArr ->
                        val list = mutableListOf<SubscriptionRecord>()
                        for (i in 0 until subsArr.length()) {
                            val s = subsArr.getJSONObject(i)
                            list.add(
                                SubscriptionRecord(
                                    id = s.optString("id"),
                                    productId = s.optString("product_id"),
                                    status = SubscriptionStatus.fromWire(s.optString("subscription_status")),
                                    startedAtMs = s.optLong("started_at", 0L),
                                    expiresAtMs = if (s.isNull("expires_at")) null else s.optLong("expires_at"),
                                    autoRenewEnabled = s.optBoolean("auto_renew_enabled", false),
                                    lastVerifiedAtMs = s.optLong("last_verified_at", 0L)
                                )
                            )
                        }
                        _subscriptions.value = list
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "refreshEntitlement error: ${e.message}")
        }
        _entitlement.value
    }

    private suspend fun verifyPurchasesOnServer(purchases: List<Purchase>) {
        _billingUiState.value = _billingUiState.value.copy(isPurchasing = false, isVerifying = true, errorMessage = null)
        val token = getFirebaseIdToken(forceRefresh = true)
        if (token.isNullOrBlank()) {
            _billingUiState.value = _billingUiState.value.copy(
                isVerifying = false,
                errorMessage = "Please sign in with your account to verify and link your subscription."
            )
            return
        }

        var lastError: String? = null
        var activated = false

        for (purchase in purchases) {
            val productId = purchase.products.firstOrNull() ?: continue
            val offerMatch = _billingUiState.value.offers.firstOrNull { it.planConfig.productId == productId }
            val isOneTime = offerMatch?.planConfig?.billingPeriod == "LIFETIME"

            val payload = JSONObject().apply {
                put("productId", productId)
                put("purchaseToken", purchase.purchaseToken)
                put("isOneTime", isOneTime)
                offerMatch?.priceAmountMicros?.let { put("priceAmountMicros", it) }
                offerMatch?.priceCurrencyCode?.let { put("currencyCode", it) }
            }

            try {
                val req = Request.Builder()
                    .url("${backendBaseUrl}api/billing/verify")
                    .header("Authorization", "Bearer $token")
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string() ?: ""
                    val json = try { JSONObject(bodyStr) } catch (_: Exception) { null }
                    if (resp.isSuccessful && json?.optBoolean("verified", false) == true) {
                        json.optJSONObject("entitlement")?.let { entJson ->
                            val parsed = parseEntitlementJson(entJson, synced = true)
                            updateAuthoritativeEntitlement(parsed)
                            if (parsed.isEffectivelyPro) {
                                activated = true
                                trackAnalytic("paywall_conversion", productId = productId, planName = parsed.activePlanName)
                            }
                        }
                        billingManager.acknowledgeIfNeeded(purchase)
                    } else {
                        lastError = json?.optString("error")?.ifBlank { null }
                            ?: "Server verification failed (${resp.code})."
                    }
                }
            } catch (e: Exception) {
                lastError = e.message ?: "Network error while verifying purchase."
            }
        }

        _billingUiState.value = _billingUiState.value.copy(
            isVerifying = false,
            errorMessage = if (!activated) lastError else null,
            infoMessage = if (activated) "AI ZAYA Pro is now active! All AI tools are unlocked." else null
        )
        if (activated) {
            dismissPaywallTrigger()
            refreshEntitlement()
        }
    }

    fun restorePurchases() {
        scope.launch {
            _billingUiState.value = _billingUiState.value.copy(isRestoring = true, errorMessage = null, infoMessage = null)
            trackAnalytic("restore_attempted")

            val token = getFirebaseIdToken(forceRefresh = true)
            if (token.isNullOrBlank()) {
                _billingUiState.value = _billingUiState.value.copy(
                    isRestoring = false,
                    errorMessage = "Please sign in first to restore your Pro subscription."
                )
                return@launch
            }

            try {
                if (!billingManager.queryExistingPlayPurchases(silent = true).isEmpty()) {
                    // Continue and forward any Play purchases to /api/billing/restore
                }
                val playPurchases = billingManager.queryExistingPlayPurchases(silent = true)
                val purchasesJson = JSONArray()
                playPurchases.forEach { purchase ->
                    val productId = purchase.products.firstOrNull()
                    if (!productId.isNullOrBlank()) {
                        val offer = _billingUiState.value.offers.firstOrNull { it.planConfig.productId == productId }
                        purchasesJson.put(
                            JSONObject().apply {
                                put("productId", productId)
                                put("purchaseToken", purchase.purchaseToken)
                                put("isOneTime", offer?.planConfig?.billingPeriod == "LIFETIME")
                            }
                        )
                    }
                }

                val payload = JSONObject().apply { put("purchases", purchasesJson) }
                val req = Request.Builder()
                    .url("${backendBaseUrl}api/billing/restore")
                    .header("Authorization", "Bearer $token")
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string() ?: ""
                    val json = try { JSONObject(bodyStr) } catch (_: Exception) { null }
                    if (resp.isSuccessful && json != null) {
                        json.optJSONObject("entitlement")?.let { entJson ->
                            val parsed = parseEntitlementJson(entJson, synced = true)
                            updateAuthoritativeEntitlement(parsed)
                        }
                        val restored = json.optBoolean("restored", false)
                        if (restored) {
                            trackAnalytic("restore_succeeded")
                        }
                        _billingUiState.value = _billingUiState.value.copy(
                            isRestoring = false,
                            infoMessage = if (restored) {
                                "Pro subscription restored successfully!"
                            } else {
                                "No active AI ZAYA Pro subscription was found for this account."
                            }
                        )
                    } else {
                        _billingUiState.value = _billingUiState.value.copy(
                            isRestoring = false,
                            errorMessage = json?.optString("error") ?: "Restore failed (${resp.code})."
                        )
                    }
                }
            } catch (e: Exception) {
                _billingUiState.value = _billingUiState.value.copy(
                    isRestoring = false,
                    errorMessage = "Restore error: ${e.message ?: "Check internet connection."}"
                )
            }
        }
    }

    fun updateAuthoritativeEntitlement(newState: EntitlementState) {
        _entitlement.value = newState
        persistCachedEntitlement(newState)
        syncAdMobSuppression()
    }

    fun parseEntitlementJson(json: JSONObject, synced: Boolean = true): EntitlementState {
        return EntitlementState(
            userId = json.optString("user_id", currentUid()),
            subscriptionTier = SubscriptionStatus.fromWire(json.optString("subscription_tier", "FREE")),
            aiPromptLimit = json.optInt("ai_prompt_limit", 2),
            aiPromptUsage = json.optInt("ai_prompt_usage", 0),
            isPro = json.optBoolean("is_pro", false),
            activeProductId = json.optString("active_product_id").ifBlank { null },
            activePlanName = json.optString("active_plan_name").ifBlank { null },
            autoRenewEnabled = json.optBoolean("auto_renew_enabled", false),
            entitlementExpiryMs = if (json.isNull("entitlement_expiry")) null else json.optLong("entitlement_expiry"),
            updatedAtMs = json.optLong("updated_at", System.currentTimeMillis()),
            isSyncedWithServer = synced
        )
    }

    private fun hydrateFromCacheForCurrentUser() {
        val uid = currentUid()
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("ent_$uid", null) ?: run {
            _entitlement.value = EntitlementState(userId = uid)
            syncAdMobSuppression()
            return
        }
        try {
            val json = JSONObject(raw)
            // Hydrate cached server state ONLY as unconfirmed UI snapshot until refreshEntitlement completes;
            // expired cached Pro states immediately drop to PRO_EXPIRED offline.
            val parsed = parseEntitlementJson(json, synced = false)
            val reconciled = if (parsed.isPro && !parsed.isEffectivelyPro) {
                parsed.copy(subscriptionTier = SubscriptionStatus.PRO_EXPIRED, isPro = false)
            } else {
                parsed
            }
            _entitlement.value = reconciled
        } catch (_: Exception) {
            _entitlement.value = EntitlementState(userId = uid)
        }
        syncAdMobSuppression()
    }

    private fun persistCachedEntitlement(ent: EntitlementState) {
        val uid = ent.userId.ifBlank { currentUid() }
        val json = JSONObject().apply {
            put("user_id", uid)
            put("subscription_tier", ent.subscriptionTier.wireValue)
            put("ai_prompt_limit", ent.aiPromptLimit)
            put("ai_prompt_usage", ent.aiPromptUsage)
            put("is_pro", ent.isEffectivelyPro)
            put("active_product_id", ent.activeProductId ?: JSONObject.NULL)
            put("active_plan_name", ent.activePlanName ?: JSONObject.NULL)
            put("auto_renew_enabled", ent.autoRenewEnabled)
            put("entitlement_expiry", ent.entitlementExpiryMs ?: JSONObject.NULL)
            put("updated_at", ent.updatedAtMs)
        }
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("ent_$uid", json.toString())
            .apply()
    }

    private fun syncAdMobSuppression() {
        try {
            val app = appContext as? android.app.Application
            if (app != null && _entitlement.value.isEffectivelyPro) {
                AppOpenAdManager.getInstance(app).isSuppressed = true
            }
        } catch (_: Exception) {
        }
    }

    suspend fun trackAnalytic(
        eventName: String,
        productId: String? = null,
        planName: String? = null,
        aiFeature: String? = null
    ) = withContext(Dispatchers.IO) {
        try {
            val token = getFirebaseIdToken()
            val payload = JSONObject().apply {
                put("eventName", eventName)
                if (productId != null) put("productId", productId)
                if (planName != null) put("planName", planName)
                if (aiFeature != null) put("aiFeature", aiFeature)
            }
            val builder = Request.Builder()
                .url("${backendBaseUrl}api/analytics/subscription")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            if (!token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
            httpClient.newCall(builder.build()).execute().close()
        } catch (_: Exception) {
        }
    }
}
