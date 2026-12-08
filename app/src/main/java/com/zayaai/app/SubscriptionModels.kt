package com.zayaai.app

import com.android.billingclient.api.ProductDetails

/**
 * Authoritative subscription states matching backend state machine.
 */
enum class SubscriptionStatus(val wireValue: String, val label: String) {
    FREE("FREE", "Free Plan"),
    PURCHASE_PENDING("PURCHASE_PENDING", "Payment Pending"),
    PRO_ACTIVE("PRO_ACTIVE", "Pro Active"),
    PRO_IN_GRACE_PERIOD("PRO_IN_GRACE_PERIOD", "Grace Period (Pro Active)"),
    PRO_CANCELED_BUT_ACTIVE("PRO_CANCELED_BUT_ACTIVE", "Canceled (Active Until Expiry)"),
    PRO_EXPIRED("PRO_EXPIRED", "Subscription Expired"),
    PRO_REVOKED("PRO_REVOKED", "Subscription Revoked");

    companion object {
        fun fromWire(value: String?): SubscriptionStatus {
            return entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: FREE
        }
    }
}

/**
 * Canonical entitlement state synced from backend `/api/entitlement`.
 */
data class EntitlementState(
    val userId: String = "",
    val subscriptionTier: SubscriptionStatus = SubscriptionStatus.FREE,
    val aiPromptLimit: Int = 2,
    val aiPromptUsage: Int = 0,
    val isPro: Boolean = false,
    val activeProductId: String? = null,
    val activePlanName: String? = null,
    val autoRenewEnabled: Boolean = false,
    val entitlementExpiryMs: Long? = null,
    val updatedAtMs: Long = 0L,
    val isSyncedWithServer: Boolean = false
) {
    val isEffectivelyPro: Boolean
        get() {
            val now = System.currentTimeMillis()
            return isPro && when (subscriptionTier) {
                SubscriptionStatus.PRO_ACTIVE,
                SubscriptionStatus.PRO_IN_GRACE_PERIOD -> entitlementExpiryMs == null || entitlementExpiryMs > now
                SubscriptionStatus.PRO_CANCELED_BUT_ACTIVE -> entitlementExpiryMs != null && entitlementExpiryMs > now
                else -> false
            }
        }

    val remainingFreePrompts: Int
        get() = if (isEffectivelyPro) Int.MAX_VALUE else (aiPromptLimit - aiPromptUsage).coerceAtLeast(0)

    val hasFreeQuotaRemaining: Boolean
        get() = isEffectivelyPro || aiPromptUsage < aiPromptLimit
}

data class SubscriptionPlanConfig(
    val id: String,
    val productId: String,
    val basePlanId: String?,
    val offerId: String?,
    val planName: String,
    val billingPeriod: String, // "MONTHLY", "YEARLY", "LIFETIME"
    val description: String,
    val isAvailable: Boolean = true,
    val trialEligible: Boolean = false,
    val promoOfferLabel: String? = null,
    val sortOrder: Int = 0
)

data class SubscriptionRecord(
    val id: String,
    val productId: String,
    val status: SubscriptionStatus,
    val startedAtMs: Long,
    val expiresAtMs: Long?,
    val autoRenewEnabled: Boolean,
    val lastVerifiedAtMs: Long
)

/**
 * Localized product & pricing retrieved strictly from Google Play Billing ProductDetails.
 * Never holds hardcoded prices.
 */
data class PlayOfferOption(
    val planConfig: SubscriptionPlanConfig,
    val productDetails: ProductDetails?,
    val offerToken: String?,
    val formattedPrice: String?,
    val priceAmountMicros: Long?,
    val priceCurrencyCode: String?,
    val billingPeriodLabel: String,
    val freeTrialDescription: String?,
    val calculatedSavingsPercent: Int? = null
) {
    val isPurchasable: Boolean
        get() = productDetails != null && !formattedPrice.isNullOrBlank() &&
            (planConfig.billingPeriod == "LIFETIME" || !offerToken.isNullOrBlank())
}

data class BillingUiState(
    val isBillingReady: Boolean = false,
    val isLoadingProducts: Boolean = false,
    val isPurchasing: Boolean = false,
    val isVerifying: Boolean = false,
    val isRestoring: Boolean = false,
    val offers: List<PlayOfferOption> = emptyList(),
    val selectedProductId: String = "zaya_pro_yearly",
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val billingUnavailableReason: String? = null
)

enum class AIUsageFeature(val wireId: String, val displayName: String) {
    AI_CHAT("ai_chat", "AI Chat"),
    VOICE_ASSISTANT("voice_assistant", "AI Voice Assistant"),
    IMAGE_GENERATOR("image_generator", "AI Image Generator"),
    PPT_GENERATOR("ppt_generator", "AI PPT Generator"),
    CODE_GENERATOR("code_generator", "AI Code Generator"),
    TEXT_WRITER("text_writer", "AI Text Writer"),
    DOCUMENT_ANALYZER("document_analyzer", "Document Analyzer"),
    QUIZ_GENERATOR("quiz_generator", "Quiz Generator"),
    HANDWRITING_MATH("handwriting_math", "Handwriting AI Formatter"),
    DICTIONARY_AI("dictionary_ai", "AI Dictionary"),
    PROMPT_ENGINEER("prompt_engineer", "Prompt Engineer"),
    RESUME_BUILDER("resume_builder", "AI Resume Builder"),
    STARTUP_IDEA("startup_idea", "Startup Idea Generator"),
    STUDY_MATERIAL("study_material_suite", "AI Study Material Suite"),
    AI_TUTOR("ai_tutor", "AI Study Tutor"),
    EVENTS_AI_ASSISTANT("events_ai_assistant", "Events AI Assistant")
}

data class PaywallTriggerEvent(
    val feature: AIUsageFeature? = null,
    val exhaustedQuota: Boolean = false,
    val message: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

class UpgradeRequiredException(
    val entitlement: EntitlementState,
    val feature: AIUsageFeature,
    override val message: String = "You've used your ${entitlement.aiPromptLimit} free AI prompts. Upgrade to AI ZAYA Pro to continue using all your favorite AI tools."
) : Exception(message)

/**
 * Pure entitlement evaluation helper (also unit-tested directly on JVM).
 */
object SubscriptionRulesEngine {

    fun calculateYearlySavingsPercent(monthlyMicros: Long?, yearlyMicros: Long?): Int? {
        if (monthlyMicros == null || yearlyMicros == null || monthlyMicros <= 0L || yearlyMicros <= 0L) {
            return null
        }
        val annualMonthlyEquivalent = monthlyMicros * 12.0
        if (yearlyMicros >= annualMonthlyEquivalent) return null
        val savings = ((annualMonthlyEquivalent - yearlyMicros) / annualMonthlyEquivalent) * 100.0
        val rounded = kotlin.math.round(savings).toInt()
        return if (rounded in 1..95) rounded else null
    }

    fun canExecuteAiPrompt(entitlement: EntitlementState): Boolean {
        return entitlement.isEffectivelyPro || entitlement.aiPromptUsage < entitlement.aiPromptLimit
    }

    fun buildUsageLabel(entitlement: EntitlementState): String {
        return if (entitlement.isEffectivelyPro) {
            "Pro Active"
        } else {
            val used = entitlement.aiPromptUsage.coerceIn(0, entitlement.aiPromptLimit)
            "$used/${entitlement.aiPromptLimit} Free Prompts Used"
        }
    }
}
