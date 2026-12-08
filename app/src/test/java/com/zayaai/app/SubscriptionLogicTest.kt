package com.zayaai.app

import org.junit.Assert.*
import org.junit.Test

class SubscriptionLogicTest {

    @Test
    fun `free user gets 2 AI prompts and is blocked on 3rd attempt`() {
        var ent = EntitlementState(
            userId = "u1",
            subscriptionTier = SubscriptionStatus.FREE,
            aiPromptLimit = 2,
            aiPromptUsage = 0,
            isPro = false
        )
        assertTrue(SubscriptionRulesEngine.canExecuteAiPrompt(ent))
        assertEquals(2, ent.remainingFreePrompts)

        // After 1st successful prompt
        ent = ent.copy(aiPromptUsage = 1)
        assertTrue(SubscriptionRulesEngine.canExecuteAiPrompt(ent))
        assertEquals(1, ent.remainingFreePrompts)

        // After 2nd successful prompt
        ent = ent.copy(aiPromptUsage = 2)
        assertFalse(SubscriptionRulesEngine.canExecuteAiPrompt(ent))
        assertEquals(0, ent.remainingFreePrompts)
        assertEquals("2/2 Free Prompts Used", SubscriptionRulesEngine.buildUsageLabel(ent))
    }

    @Test
    fun `canceled subscription remains active until expiry then loses access`() {
        val future = System.currentTimeMillis() + 60_000L
        val canceledActive = EntitlementState(
            userId = "u2",
            subscriptionTier = SubscriptionStatus.PRO_CANCELED_BUT_ACTIVE,
            isPro = true,
            entitlementExpiryMs = future,
            autoRenewEnabled = false
        )
        assertTrue(canceledActive.isEffectivelyPro)
        assertTrue(SubscriptionRulesEngine.canExecuteAiPrompt(canceledActive))

        val past = System.currentTimeMillis() - 60_000L
        val canceledExpired = canceledActive.copy(entitlementExpiryMs = past)
        assertFalse(canceledExpired.isEffectivelyPro)
        assertFalse(SubscriptionRulesEngine.canExecuteAiPrompt(canceledExpired.copy(aiPromptUsage = 2)))
    }

    @Test
    fun `pending revoked and expired states never unlock Pro access`() {
        val future = System.currentTimeMillis() + 86_400_000L

        val pending = EntitlementState(
            userId = "u3",
            subscriptionTier = SubscriptionStatus.PURCHASE_PENDING,
            isPro = true, // Even if a flag were true, PURCHASE_PENDING must not unlock Pro
            entitlementExpiryMs = future
        )
        assertFalse(pending.isEffectivelyPro)

        val revoked = EntitlementState(
            userId = "u4",
            subscriptionTier = SubscriptionStatus.PRO_REVOKED,
            isPro = false,
            entitlementExpiryMs = future
        )
        assertFalse(revoked.isEffectivelyPro)

        val grace = EntitlementState(
            userId = "u5",
            subscriptionTier = SubscriptionStatus.PRO_IN_GRACE_PERIOD,
            isPro = true,
            entitlementExpiryMs = future
        )
        assertTrue(grace.isEffectivelyPro)
    }

    @Test
    fun `annual savings percentage is computed strictly from live localized micros`() {
        // $9.99/mo * 12 = $119.88 vs $59.99/yr -> ~50% savings
        val pct = SubscriptionRulesEngine.calculateYearlySavingsPercent(
            monthlyMicros = 9_990_000L,
            yearlyMicros = 59_990_000L
        )
        assertEquals(50, pct)

        // Missing prices return null (no fabricated percentages)
        assertNull(SubscriptionRulesEngine.calculateYearlySavingsPercent(null, 59_990_000L))
        assertNull(SubscriptionRulesEngine.calculateYearlySavingsPercent(9_990_000L, 120_000_000L))
    }
}
