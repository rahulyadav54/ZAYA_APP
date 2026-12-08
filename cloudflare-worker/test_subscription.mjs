import test from 'node:test';
import assert from 'node:assert/strict';
import {
  SUBSCRIPTION_STATUS,
  createStorage,
  getOrReconcileEntitlement,
  checkAndReserveAiUsage,
  commitAiUsage,
  releaseAiUsage,
  applyVerifiedSubscription,
  mapGooglePlaySubscriptionV2ToState,
  isStatusProActive,
} from './src/subscriptionService.js';

const env = { FREE_AI_PROMPT_LIMIT: '2', PRO_FAIR_USE_DAILY: '500' };

test('Free user gets 2 shared prompts across different AI features, 3rd blocked with 402 UPGRADE_REQUIRED', async () => {
  const storage = createStorage(env);
  const uid = 'user_free_1';

  const ent0 = await getOrReconcileEntitlement(storage, uid, env);
  assert.equal(ent0.subscription_tier, SUBSCRIPTION_STATUS.FREE);
  assert.equal(ent0.ai_prompt_limit, 2);
  assert.equal(ent0.ai_prompt_usage, 0);
  assert.equal(ent0.is_pro, false);

  // Prompt 1: AI Chat succeeds
  const req1 = 'req-chat-1';
  const g1 = await checkAndReserveAiUsage({ storage, userId: uid, requestId: req1, aiFeature: 'ai_chat', env });
  assert.equal(g1.allowed, true);
  const ent1 = await commitAiUsage({ storage, userId: uid, requestId: req1, aiFeature: 'ai_chat', env });
  assert.equal(ent1.ai_prompt_usage, 1);

  // Duplicate retry of req1 does NOT double-count
  const g1Retry = await checkAndReserveAiUsage({ storage, userId: uid, requestId: req1, aiFeature: 'ai_chat', env });
  assert.equal(g1Retry.allowed, true);
  assert.equal(g1Retry.alreadyCounted, true);
  const ent1Retry = await commitAiUsage({ storage, userId: uid, requestId: req1, aiFeature: 'ai_chat', env });
  assert.equal(ent1Retry.ai_prompt_usage, 1);

  // Failed request in Code Generator does NOT count
  const reqFail = 'req-code-fail';
  const gFail = await checkAndReserveAiUsage({ storage, userId: uid, requestId: reqFail, aiFeature: 'code_generator', env });
  assert.equal(gFail.allowed, true);
  await releaseAiUsage({ storage, userId: uid, requestId: reqFail, status: 'FAILED' });
  const entAfterFail = await getOrReconcileEntitlement(storage, uid, env);
  assert.equal(entAfterFail.ai_prompt_usage, 1);

  // Prompt 2: Code Generator succeeds -> usage reaches 2/2
  const req2 = 'req-code-2';
  const g2 = await checkAndReserveAiUsage({ storage, userId: uid, requestId: req2, aiFeature: 'code_generator', env });
  assert.equal(g2.allowed, true);
  const ent2 = await commitAiUsage({ storage, userId: uid, requestId: req2, aiFeature: 'code_generator', env });
  assert.equal(ent2.ai_prompt_usage, 2);

  // Prompt 3: PPT Generator blocked with UPGRADE_REQUIRED
  const req3 = 'req-ppt-3';
  const g3 = await checkAndReserveAiUsage({ storage, userId: uid, requestId: req3, aiFeature: 'ppt_generator', env });
  assert.equal(g3.allowed, false);
  assert.equal(g3.httpStatus, 402);
  assert.equal(g3.code, 'UPGRADE_REQUIRED');
});

test('Pro subscription unlocks AI, canceled remains active until expiry, expired loses access, pending stays locked', async () => {
  const storage = createStorage(env);
  const uid = 'user_sub_1';
  const futureIso = new Date(Date.now() + 86400_000).toISOString();
  const pastIso = new Date(Date.now() - 86400_000).toISOString();

  // Pending purchase must NOT unlock Pro prematurely
  const pendingMapped = mapGooglePlaySubscriptionV2ToState({
    subscriptionState: 'SUBSCRIPTION_STATE_PENDING',
    lineItems: [{ productId: 'zaya_pro_monthly', expiryTime: futureIso }],
  });
  assert.equal(pendingMapped.status, SUBSCRIPTION_STATUS.PURCHASE_PENDING);
  assert.equal(pendingMapped.isPro, false);

  // Active purchase unlocks Pro
  const activeMapped = mapGooglePlaySubscriptionV2ToState({
    subscriptionState: 'SUBSCRIPTION_STATE_ACTIVE',
    lineItems: [{ productId: 'zaya_pro_yearly', expiryTime: futureIso, autoRenewingPlan: { autoRenewEnabled: true } }],
  });
  assert.equal(activeMapped.status, SUBSCRIPTION_STATUS.PRO_ACTIVE);
  assert.equal(activeMapped.isPro, true);

  await applyVerifiedSubscription({
    storage,
    userId: uid,
    verified: activeMapped,
    purchaseToken: 'tok_active_1',
  });
  let ent = await getOrReconcileEntitlement(storage, uid, env);
  assert.equal(ent.is_pro, true);
  assert.equal(ent.active_plan_name, 'Yearly Pro');

  // Canceled subscription with future expiry remains PRO_CANCELED_BUT_ACTIVE and is_pro = true
  const canceledMapped = mapGooglePlaySubscriptionV2ToState({
    subscriptionState: 'SUBSCRIPTION_STATE_CANCELED',
    lineItems: [{ productId: 'zaya_pro_yearly', expiryTime: futureIso, autoRenewingPlan: { autoRenewEnabled: false } }],
  });
  assert.equal(canceledMapped.status, SUBSCRIPTION_STATUS.PRO_CANCELED_BUT_ACTIVE);
  assert.equal(canceledMapped.isPro, true);
  await applyVerifiedSubscription({
    storage,
    userId: uid,
    verified: canceledMapped,
    purchaseToken: 'tok_active_1',
  });
  ent = await getOrReconcileEntitlement(storage, uid, env);
  assert.equal(ent.is_pro, true);
  assert.equal(ent.auto_renew_enabled, false);

  // Once expiry passes, reconcile transitions to PRO_EXPIRED and revokes Pro
  const expiredMapped = mapGooglePlaySubscriptionV2ToState({
    subscriptionState: 'SUBSCRIPTION_STATE_CANCELED',
    lineItems: [{ productId: 'zaya_pro_yearly', expiryTime: pastIso }],
  });
  assert.equal(expiredMapped.status, SUBSCRIPTION_STATUS.PRO_EXPIRED);
  assert.equal(expiredMapped.isPro, false);
  assert.equal(isStatusProActive(SUBSCRIPTION_STATUS.PRO_REVOKED, Date.now() + 100000), false);
});
