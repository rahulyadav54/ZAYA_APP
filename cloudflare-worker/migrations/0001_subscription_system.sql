-- =============================================================================
-- AI ZAYA Global Pro Subscription & AI Usage Limit System
-- Migration 0001: Subscriptions, Entitlements, AI Usage, Plans, Analytics & RTDN
-- Compatible with Cloudflare D1 / SQLite & relational backends
-- =============================================================================

-- 1. Configurable Subscription Plans (managed by subscription admin)
CREATE TABLE IF NOT EXISTS subscription_plans (
    id TEXT PRIMARY KEY,
    product_id TEXT NOT NULL UNIQUE,
    base_plan_id TEXT,
    offer_id TEXT,
    plan_name TEXT NOT NULL,
    billing_period TEXT NOT NULL, -- 'MONTHLY', 'YEARLY', 'LIFETIME'
    description TEXT NOT NULL,
    is_available INTEGER NOT NULL DEFAULT 1,
    trial_eligible INTEGER NOT NULL DEFAULT 0,
    promo_offer_label TEXT,
    sort_order INTEGER NOT NULL DEFAULT 0,
    updated_at INTEGER NOT NULL
);

INSERT OR IGNORE INTO subscription_plans
    (id, product_id, base_plan_id, offer_id, plan_name, billing_period, description, is_available, trial_eligible, promo_offer_label, sort_order, updated_at)
VALUES
    ('monthly_pro', 'zaya_pro_monthly', 'monthly-base', NULL, 'Monthly Pro', 'MONTHLY', 'Full access to every AI ZAYA tool with monthly flexibility', 1, 0, NULL, 1, 0),
    ('yearly_pro', 'zaya_pro_yearly', 'yearly-base', NULL, 'Yearly Pro', 'YEARLY', 'Best value annual membership unlocking every AI ZAYA tool', 1, 1, NULL, 2, 0),
    ('lifetime_pro', 'zaya_pro_lifetime', NULL, NULL, 'Lifetime Pro', 'LIFETIME', 'One-time purchase when configured in Google Play Console', 0, 0, NULL, 3, 0);

-- 2. Centrally Configurable Global System Config
CREATE TABLE IF NOT EXISTS subscription_config (
    config_key TEXT PRIMARY KEY,
    config_value TEXT NOT NULL,
    updated_at INTEGER NOT NULL
);

INSERT OR IGNORE INTO subscription_config (config_key, config_value, updated_at)
VALUES ('free_ai_prompt_limit', '2', 0);

-- 3. Authoritative User Entitlements
CREATE TABLE IF NOT EXISTS user_entitlements (
    user_id TEXT PRIMARY KEY,
    subscription_tier TEXT NOT NULL DEFAULT 'FREE', -- FREE, PURCHASE_PENDING, PRO_ACTIVE, PRO_IN_GRACE_PERIOD, PRO_CANCELED_BUT_ACTIVE, PRO_EXPIRED, PRO_REVOKED
    ai_prompt_limit INTEGER NOT NULL DEFAULT 2,
    ai_prompt_usage INTEGER NOT NULL DEFAULT 0,
    is_pro INTEGER NOT NULL DEFAULT 0,
    active_product_id TEXT,
    active_plan_name TEXT,
    auto_renew_enabled INTEGER NOT NULL DEFAULT 0,
    entitlement_expiry INTEGER,
    updated_at INTEGER NOT NULL
);

-- 4. User Subscriptions (verified Google Play purchase records)
CREATE TABLE IF NOT EXISTS user_subscriptions (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    product_id TEXT NOT NULL,
    purchase_token_reference TEXT NOT NULL UNIQUE, -- SHA-256 hash reference (never raw Play credentials)
    platform TEXT NOT NULL DEFAULT 'ANDROID_GOOGLE_PLAY',
    subscription_status TEXT NOT NULL, -- PURCHASE_PENDING, PRO_ACTIVE, PRO_IN_GRACE_PERIOD, PRO_CANCELED_BUT_ACTIVE, PRO_EXPIRED, PRO_REVOKED
    started_at INTEGER NOT NULL,
    expires_at INTEGER,
    auto_renew_enabled INTEGER NOT NULL DEFAULT 1,
    last_verified_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_user_subscriptions_user ON user_subscriptions(user_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_user_subscriptions_token ON user_subscriptions(purchase_token_reference);

-- 5. Private Token Vault (for server-side RTDN / re-verification only; never returned to client)
CREATE TABLE IF NOT EXISTS purchase_tokens_private (
    purchase_token_reference TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    product_id TEXT NOT NULL,
    raw_purchase_token TEXT NOT NULL,
    order_id TEXT,
    acknowledged INTEGER NOT NULL DEFAULT 0,
    updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_private_tokens_user ON purchase_tokens_private(user_id);

-- 6. Authoritative AI Usage Ledger (idempotent per user_id + request_id)
CREATE TABLE IF NOT EXISTS ai_usage (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    request_id TEXT NOT NULL,
    ai_feature TEXT NOT NULL,
    usage_status TEXT NOT NULL, -- RESERVED, COMPLETED, FAILED, CANCELED
    created_at INTEGER NOT NULL,
    completed_at INTEGER,
    UNIQUE(user_id, request_id)
);

CREATE INDEX IF NOT EXISTS idx_ai_usage_user_status ON ai_usage(user_id, usage_status, created_at DESC);

-- 7. Subscription & Funnel Analytics
CREATE TABLE IF NOT EXISTS subscription_analytics (
    id TEXT PRIMARY KEY,
    event_name TEXT NOT NULL,
    user_id TEXT,
    product_id TEXT,
    plan_name TEXT,
    ai_feature TEXT,
    revenue_micros INTEGER,
    currency_code TEXT,
    metadata_json TEXT,
    created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_sub_analytics_event ON subscription_analytics(event_name, created_at DESC);

-- 8. Real-Time Developer Notifications (RTDN) Deduplication Audit Log
CREATE TABLE IF NOT EXISTS rtdn_events (
    message_id TEXT PRIMARY KEY,
    notification_type INTEGER,
    purchase_token_reference TEXT,
    subscription_id TEXT,
    event_time_millis INTEGER,
    processed_at INTEGER NOT NULL
);
