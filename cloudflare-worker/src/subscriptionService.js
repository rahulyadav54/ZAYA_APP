/**
 * AI ZAYA Global Subscription, Google Play Verification & Authoritative AI Usage Engine
 *
 * Security & Correctness Guarantees:
 * - Verifies Firebase Auth ID tokens cryptographically (RS256 against Google SecureToken JWKs)
 * - Verifies Google Play purchases server-side via Google Play Developer API v3
 * - Never trusts client-supplied `is_pro` flags or client usage counters
 * - Supports D1 (env.DB), Firestore REST API (via Service Account), and in-memory dev fallback
 * - Enforces idempotent `ai_usage` accounting keyed by `(user_id, request_id)`
 * - Supports two-phase reservation (`RESERVED` -> `COMPLETED` / `FAILED`) for long-running jobs
 * - Handles Google Play Real-Time Developer Notifications (RTDN) Pub/Sub push webhooks
 */

const FIREBASE_PROJECT_ID = 'techeagle-5f574';
const ANDROID_PACKAGE_NAME = 'com.zayaai.app';
const SECURETOKEN_JWK_URL =
  'https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com';
const PENDING_RESERVATION_TTL_MS = 5 * 60 * 1000;

export const SUBSCRIPTION_STATUS = {
  FREE: 'FREE',
  PURCHASE_PENDING: 'PURCHASE_PENDING',
  PRO_ACTIVE: 'PRO_ACTIVE',
  PRO_IN_GRACE_PERIOD: 'PRO_IN_GRACE_PERIOD',
  PRO_CANCELED_BUT_ACTIVE: 'PRO_CANCELED_BUT_ACTIVE',
  PRO_EXPIRED: 'PRO_EXPIRED',
  PRO_REVOKED: 'PRO_REVOKED',
};

export const DEFAULT_PLANS = [
  {
    id: 'monthly_pro',
    product_id: 'zaya_pro_monthly',
    base_plan_id: 'monthly-base',
    offer_id: null,
    plan_name: 'Monthly Pro',
    billing_period: 'MONTHLY',
    description: 'Full access to every AI ZAYA tool with monthly flexibility',
    is_available: true,
    trial_eligible: false,
    promo_offer_label: null,
    sort_order: 1,
  },
  {
    id: 'yearly_pro',
    product_id: 'zaya_pro_yearly',
    base_plan_id: 'yearly-base',
    offer_id: null,
    plan_name: 'Yearly Pro',
    billing_period: 'YEARLY',
    description: 'Full access to every AI ZAYA tool billed annually',
    is_available: true,
    trial_eligible: true,
    promo_offer_label: null,
    sort_order: 2,
  },
  {
    id: 'lifetime_pro',
    product_id: 'zaya_pro_lifetime',
    base_plan_id: null,
    offer_id: null,
    plan_name: 'Lifetime Pro',
    billing_period: 'LIFETIME',
    description: 'One-time unlock when enabled in Google Play Console',
    is_available: false,
    trial_eligible: false,
    promo_offer_label: null,
    sort_order: 3,
  },
];

// ─── In-memory dev fallback & edge caches ───
const jwkCache = { keys: null, expiresAt: 0 };
const oauthTokenCache = new Map();
const memStore = {
  entitlements: new Map(),
  subscriptions: new Map(),
  privateTokens: new Map(),
  aiUsage: new Map(),
  plans: new Map(DEFAULT_PLANS.map((p) => [p.id, { ...p, updated_at: 0 }])),
  config: new Map([['free_ai_prompt_limit', '2']]),
  analytics: [],
  rtdnEvents: new Set(),
};

// ─── Crypto & JWT Utilities ───

function base64UrlToUint8Array(str) {
  const padded = str.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((str.length + 3) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function uint8ArrayToBase64Url(bytes) {
  let binary = '';
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function encodeJsonBase64Url(obj) {
  return uint8ArrayToBase64Url(new TextEncoder().encode(JSON.stringify(obj)));
}

export async function sha256Hex(input) {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(String(input)));
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

function pemToArrayBuffer(pem) {
  const clean = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, '')
    .replace(/-----END PRIVATE KEY-----/g, '')
    .replace(/\s+/g, '');
  const binary = atob(clean);
  const buf = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) buf[i] = binary.charCodeAt(i);
  return buf.buffer;
}

async function fetchGoogleJwks() {
  const now = Date.now();
  if (jwkCache.keys && now < jwkCache.expiresAt) return jwkCache.keys;

  const res = await fetch(SECURETOKEN_JWK_URL);
  if (!res.ok) throw new Error(`Failed to fetch Firebase JWKs (${res.status})`);
  const data = await res.json();
  const cacheControl = res.headers.get('cache-control') || '';
  const maxAgeMatch = /max-age=(\d+)/i.exec(cacheControl);
  const ttlMs = maxAgeMatch ? Math.min(Number(maxAgeMatch[1]) * 1000, 3600000) : 300000;
  jwkCache.keys = data.keys || [];
  jwkCache.expiresAt = now + ttlMs;
  return jwkCache.keys;
}

/**
 * Cryptographically verify a Firebase Auth ID token using RS256 and Google SecureToken JWKs.
 */
export async function verifyFirebaseIdToken(idToken, env) {
  if (!idToken || typeof idToken !== 'string') {
    throw new Error('Missing authentication token.');
  }
  const parts = idToken.split('.');
  if (parts.length !== 3) throw new Error('Malformed JWT.');

  const header = JSON.parse(new TextDecoder().decode(base64UrlToUint8Array(parts[0])));
  const payload = JSON.parse(new TextDecoder().decode(base64UrlToUint8Array(parts[1])));
  const signatureBytes = base64UrlToUint8Array(parts[2]);

  if (header.alg !== 'RS256') throw new Error('Unsupported JWT algorithm.');

  const projectId = env?.FIREBASE_PROJECT_ID || FIREBASE_PROJECT_ID;
  const nowSec = Math.floor(Date.now() / 1000);
  if (payload.aud !== projectId) throw new Error('Invalid token audience.');
  if (payload.iss !== `https://securetoken.google.com/${projectId}`) {
    throw new Error('Invalid token issuer.');
  }
  if (!payload.sub || typeof payload.sub !== 'string') {
    throw new Error('Token missing subject.');
  }
  if (typeof payload.exp !== 'number' || payload.exp <= nowSec) {
    throw new Error('Authentication token expired.');
  }
  if (typeof payload.iat !== 'number' || payload.iat > nowSec + 300) {
    throw new Error('Invalid token issued-at time.');
  }

  const keys = await fetchGoogleJwks();
  const jwk = keys.find((k) => k.kid === header.kid);
  if (!jwk) throw new Error('Signing key not found.');

  const cryptoKey = await crypto.subtle.importKey(
    'jwk',
    jwk,
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
    false,
    ['verify']
  );

  const signingInput = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  const valid = await crypto.subtle.verify(
    'RSASSA-PKCS1-v1_5',
    cryptoKey,
    signatureBytes,
    signingInput
  );
  if (!valid) throw new Error('Invalid authentication token signature.');

  return {
    uid: payload.sub,
    email: payload.email || '',
    role: payload.role || (payload.admin === true ? 'admin' : 'user'),
  };
}

/**
 * Resolve authenticated user from `Authorization: Bearer <firebaseIdToken>`.
 * Never trusts spoofed client Pro flags.
 */
export async function authenticateRequest(request, env, { required = true } = {}) {
  const authHeader = request.headers.get('Authorization') || request.headers.get('authorization');
  if (authHeader && authHeader.startsWith('Bearer ')) {
    const token = authHeader.slice(7).trim();
    if (token) {
      const verified = await verifyFirebaseIdToken(token, env);
      return {
        authenticated: true,
        uid: verified.uid,
        email: verified.email,
        role: verified.role,
      };
    }
  }

  if (env?.ALLOW_DEV_USER_HEADER === 'true') {
    const devUid = request.headers.get('x-user-id');
    if (devUid && devUid.trim()) {
      return { authenticated: true, uid: devUid.trim(), email: '', role: 'user', devMode: true };
    }
  }

  if (required) {
    throw new Error('Authentication required. Please sign in to continue.');
  }
  return { authenticated: false, uid: null, email: '', role: 'guest' };
}

// ─── Google Service Account OAuth2 (Firestore + Play Developer API) ───

function parseServiceAccount(env, preferPlay = false) {
  const candidates = preferPlay
    ? [env?.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON, env?.FIREBASE_SERVICE_ACCOUNT_JSON]
    : [env?.FIREBASE_SERVICE_ACCOUNT_JSON, env?.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON];

  for (const raw of candidates) {
    if (raw && typeof raw === 'string' && raw.trim().startsWith('{')) {
      try {
        const parsed = JSON.parse(raw);
        if (parsed.client_email && parsed.private_key) return parsed;
      } catch {
        // Ignore malformed JSON
      }
    }
  }
  if (env?.GOOGLE_SA_CLIENT_EMAIL && env?.GOOGLE_SA_PRIVATE_KEY) {
    return {
      client_email: env.GOOGLE_SA_CLIENT_EMAIL,
      private_key: env.GOOGLE_SA_PRIVATE_KEY.replace(/\\n/g, '\n'),
      project_id: env.FIREBASE_PROJECT_ID || FIREBASE_PROJECT_ID,
    };
  }
  return null;
}

async function getGoogleOAuthToken(sa, scope) {
  const cacheKey = `${sa.client_email}:${scope}`;
  const cached = oauthTokenCache.get(cacheKey);
  const now = Date.now();
  if (cached && now < cached.expiresAt - 60000) return cached.token;

  const nowSec = Math.floor(now / 1000);
  const headerB64 = encodeJsonBase64Url({ alg: 'RS256', typ: 'JWT' });
  const claimB64 = encodeJsonBase64Url({
    iss: sa.client_email,
    scope,
    aud: 'https://oauth2.googleapis.com/token',
    iat: nowSec,
    exp: nowSec + 3600,
  });

  const key = await crypto.subtle.importKey(
    'pkcs8',
    pemToArrayBuffer(sa.private_key),
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
    false,
    ['sign']
  );

  const sig = await crypto.subtle.sign(
    'RSASSA-PKCS1-v1_5',
    key,
    new TextEncoder().encode(`${headerB64}.${claimB64}`)
  );
  const jwt = `${headerB64}.${claimB64}.${uint8ArrayToBase64Url(new Uint8Array(sig))}`;

  const tokenRes = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: jwt,
    }),
  });

  if (!tokenRes.ok) {
    const errText = await tokenRes.text();
    throw new Error(`OAuth2 token exchange failed (${tokenRes.status}): ${errText}`);
  }
  const tokenJson = await tokenRes.json();
  oauthTokenCache.set(cacheKey, {
    token: tokenJson.access_token,
    expiresAt: now + (tokenJson.expires_in || 3600) * 1000,
  });
  return tokenJson.access_token;
}

// ─── Firestore REST Serialization Helpers ───

function toFirestoreValue(val) {
  if (val === null || val === undefined) return { nullValue: null };
  if (typeof val === 'boolean') return { booleanValue: val };
  if (typeof val === 'number') {
    return Number.isInteger(val) ? { integerValue: String(val) } : { doubleValue: val };
  }
  if (typeof val === 'string') return { stringValue: val };
  if (Array.isArray(val)) {
    return { arrayValue: { values: val.map(toFirestoreValue) } };
  }
  if (typeof val === 'object') {
    const fields = {};
    for (const [k, v] of Object.entries(val)) fields[k] = toFirestoreValue(v);
    return { mapValue: { fields } };
  }
  return { stringValue: String(val) };
}

function fromFirestoreValue(v) {
  if (!v || typeof v !== 'object') return null;
  if ('nullValue' in v) return null;
  if ('booleanValue' in v) return v.booleanValue;
  if ('integerValue' in v) return Number(v.integerValue);
  if ('doubleValue' in v) return Number(v.doubleValue);
  if ('stringValue' in v) return v.stringValue;
  if ('timestampValue' in v) return Date.parse(v.timestampValue);
  if ('arrayValue' in v) return (v.arrayValue.values || []).map(fromFirestoreValue);
  if ('mapValue' in v) return fromFirestoreDoc(v.mapValue);
  return null;
}

function fromFirestoreDoc(doc) {
  if (!doc || !doc.fields) return null;
  const out = {};
  for (const [k, v] of Object.entries(doc.fields)) {
    out[k] = fromFirestoreValue(v);
  }
  return out;
}

async function firestoreGet(sa, collection, docId) {
  const token = await getGoogleOAuthToken(sa, 'https://www.googleapis.com/auth/datastore');
  const projectId = sa.project_id || FIREBASE_PROJECT_ID;
  const url = `https://firestore.googleapis.com/v1/projects/${projectId}/databases/(default)/documents/${collection}/${encodeURIComponent(docId)}`;
  const res = await fetch(url, { headers: { Authorization: `Bearer ${token}` } });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`Firestore GET ${collection}/${docId} failed (${res.status})`);
  return fromFirestoreDoc(await res.json());
}

async function firestoreSet(sa, collection, docId, data) {
  const token = await getGoogleOAuthToken(sa, 'https://www.googleapis.com/auth/datastore');
  const projectId = sa.project_id || FIREBASE_PROJECT_ID;
  const url = `https://firestore.googleapis.com/v1/projects/${projectId}/databases/(default)/documents/${collection}/${encodeURIComponent(docId)}`;
  const fields = {};
  for (const [k, v] of Object.entries(data)) fields[k] = toFirestoreValue(v);
  const res = await fetch(url, {
    method: 'PATCH',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({ fields }),
  });
  if (!res.ok) {
    const errText = await res.text();
    throw new Error(`Firestore SET ${collection}/${docId} failed (${res.status}): ${errText}`);
  }
  return data;
}

async function firestoreList(sa, collection, pageSize = 50) {
  const token = await getGoogleOAuthToken(sa, 'https://www.googleapis.com/auth/datastore');
  const projectId = sa.project_id || FIREBASE_PROJECT_ID;
  const url = `https://firestore.googleapis.com/v1/projects/${projectId}/databases/(default)/documents/${collection}?pageSize=${pageSize}`;
  const res = await fetch(url, { headers: { Authorization: `Bearer ${token}` } });
  if (!res.ok) return [];
  const json = await res.json();
  return (json.documents || []).map(fromFirestoreDoc).filter(Boolean);
}

// ─── Unified Storage Adapter (D1 + Firestore + KV + Memory Dev Fallback) ───

export function createStorage(env) {
  const d1 = env?.DB || null;
  const kv = env?.ZAYA_KV || null;
  const firestoreSa = parseServiceAccount(env, false);

  const mode = d1 ? 'd1' : firestoreSa ? 'firestore' : kv ? 'kv' : 'memory_dev';

  async function kvGetJson(key) {
    const raw = await kv.get(key);
    return raw ? JSON.parse(raw) : null;
  }

  async function kvPutJson(key, val) {
    await kv.put(key, JSON.stringify(val));
    return val;
  }

  return {
    mode,
    hasPersistentBackend: mode !== 'memory_dev',

    async getConfigNumber(key, fallback) {
      if (d1) {
        try {
          const row = await d1
            .prepare('SELECT config_value FROM subscription_config WHERE config_key = ?')
            .bind(key)
            .first();
          if (row && row.config_value != null) {
            const n = Number(row.config_value);
            if (Number.isFinite(n) && n >= 0) return n;
          }
        } catch {
          // fallback
        }
      }
      if (firestoreSa) {
        try {
          const doc = await firestoreGet(firestoreSa, 'subscription_config', key);
          if (doc && doc.config_value != null) {
            const n = Number(doc.config_value);
            if (Number.isFinite(n) && n >= 0) return n;
          }
        } catch {
          // fallback
        }
      }
      if (kv) {
        const cfg = await kvGetJson(`cfg:${key}`);
        if (cfg != null) return Number(cfg);
      }
      const envVal = key === 'free_ai_prompt_limit' ? Number(env?.FREE_AI_PROMPT_LIMIT) : NaN;
      if (Number.isFinite(envVal) && envVal >= 0) return envVal;
      return Number(memStore.config.get(key) ?? fallback);
    },

    async getPlans() {
      if (d1) {
        try {
          const res = await d1
            .prepare('SELECT * FROM subscription_plans ORDER BY sort_order ASC')
            .all();
          if (res.results && res.results.length > 0) {
            return res.results.map((r) => ({
              ...r,
              is_available: Boolean(r.is_available),
              trial_eligible: Boolean(r.trial_eligible),
            }));
          }
        } catch {
          // fallback
        }
      }
      if (firestoreSa) {
        try {
          const docs = await firestoreList(firestoreSa, 'subscription_plans', 20);
          if (docs.length > 0) {
            return docs.sort((a, b) => (a.sort_order || 0) - (b.sort_order || 0));
          }
        } catch {
          // fallback
        }
      }
      if (kv) {
        const plans = await kvGetJson('plans:all');
        if (Array.isArray(plans) && plans.length > 0) return plans;
      }
      return Array.from(memStore.plans.values()).sort((a, b) => a.sort_order - b.sort_order);
    },

    async upsertPlan(plan) {
      const now = Date.now();
      const record = {
        ...plan,
        is_available: Boolean(plan.is_available),
        trial_eligible: Boolean(plan.trial_eligible),
        updated_at: now,
      };
      memStore.plans.set(record.id, record);
      if (d1) {
        await d1
          .prepare(
            `INSERT INTO subscription_plans
             (id, product_id, base_plan_id, offer_id, plan_name, billing_period, description, is_available, trial_eligible, promo_offer_label, sort_order, updated_at)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
             ON CONFLICT(id) DO UPDATE SET
               product_id=excluded.product_id, base_plan_id=excluded.base_plan_id,
               offer_id=excluded.offer_id, plan_name=excluded.plan_name,
               billing_period=excluded.billing_period, description=excluded.description,
               is_available=excluded.is_available, trial_eligible=excluded.trial_eligible,
               promo_offer_label=excluded.promo_offer_label, sort_order=excluded.sort_order,
               updated_at=excluded.updated_at`
          )
          .bind(
            record.id,
            record.product_id,
            record.base_plan_id || null,
            record.offer_id || null,
            record.plan_name,
            record.billing_period,
            record.description || '',
            record.is_available ? 1 : 0,
            record.trial_eligible ? 1 : 0,
            record.promo_offer_label || null,
            record.sort_order || 0,
            now
          )
          .run();
      }
      if (firestoreSa) {
        await firestoreSet(firestoreSa, 'subscription_plans', record.id, record);
      }
      if (kv) {
        const all = await this.getPlans();
        const filtered = all.filter((p) => p.id !== record.id);
        filtered.push(record);
        await kvPutJson('plans:all', filtered);
      }
      return record;
    },

    async getEntitlement(userId) {
      if (d1) {
        try {
          const row = await d1
            .prepare('SELECT * FROM user_entitlements WHERE user_id = ?')
            .bind(userId)
            .first();
          if (row) {
            return {
              ...row,
              is_pro: Boolean(row.is_pro),
              auto_renew_enabled: Boolean(row.auto_renew_enabled),
            };
          }
        } catch {
          // fallback
        }
      }
      if (firestoreSa) {
        const doc = await firestoreGet(firestoreSa, 'user_entitlements', userId);
        if (doc) return doc;
      }
      if (kv) {
        const doc = await kvGetJson(`ent:${userId}`);
        if (doc) return doc;
      }
      return memStore.entitlements.get(userId) || null;
    },

    async saveEntitlement(ent) {
      const record = { ...ent, updated_at: Date.now() };
      memStore.entitlements.set(record.user_id, record);
      if (d1) {
        await d1
          .prepare(
            `INSERT INTO user_entitlements
             (user_id, subscription_tier, ai_prompt_limit, ai_prompt_usage, is_pro, active_product_id, active_plan_name, auto_renew_enabled, entitlement_expiry, updated_at)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
             ON CONFLICT(user_id) DO UPDATE SET
               subscription_tier=excluded.subscription_tier,
               ai_prompt_limit=excluded.ai_prompt_limit,
               ai_prompt_usage=excluded.ai_prompt_usage,
               is_pro=excluded.is_pro,
               active_product_id=excluded.active_product_id,
               active_plan_name=excluded.active_plan_name,
               auto_renew_enabled=excluded.auto_renew_enabled,
               entitlement_expiry=excluded.entitlement_expiry,
               updated_at=excluded.updated_at`
          )
          .bind(
            record.user_id,
            record.subscription_tier,
            record.ai_prompt_limit,
            record.ai_prompt_usage,
            record.is_pro ? 1 : 0,
            record.active_product_id || null,
            record.active_plan_name || null,
            record.auto_renew_enabled ? 1 : 0,
            record.entitlement_expiry || null,
            record.updated_at
          )
          .run();
      }
      if (firestoreSa) {
        await firestoreSet(firestoreSa, 'user_entitlements', record.user_id, record);
      }
      if (kv) {
        await kvPutJson(`ent:${record.user_id}`, record);
      }
      return record;
    },

    async getSubscriptionByTokenRef(tokenRef) {
      if (d1) {
        const row = await d1
          .prepare('SELECT * FROM user_subscriptions WHERE purchase_token_reference = ?')
          .bind(tokenRef)
          .first();
        if (row) return { ...row, auto_renew_enabled: Boolean(row.auto_renew_enabled) };
      }
      if (firestoreSa) {
        const doc = await firestoreGet(firestoreSa, 'user_subscriptions', tokenRef);
        if (doc) return doc;
      }
      if (kv) {
        const doc = await kvGetJson(`sub_tok:${tokenRef}`);
        if (doc) return doc;
      }
      for (const s of memStore.subscriptions.values()) {
        if (s.purchase_token_reference === tokenRef) return s;
      }
      return null;
    },

    async getSubscriptionsByUser(userId) {
      if (d1) {
        const res = await d1
          .prepare('SELECT * FROM user_subscriptions WHERE user_id = ? ORDER BY updated_at DESC')
          .bind(userId)
          .all();
        return (res.results || []).map((r) => ({
          ...r,
          auto_renew_enabled: Boolean(r.auto_renew_enabled),
        }));
      }
      if (firestoreSa) {
        const all = await firestoreList(firestoreSa, 'user_subscriptions', 100);
        return all
          .filter((s) => s.user_id === userId)
          .sort((a, b) => (b.updated_at || 0) - (a.updated_at || 0));
      }
      if (kv) {
        const list = (await kvGetJson(`subs_user:${userId}`)) || [];
        return list;
      }
      return Array.from(memStore.subscriptions.values())
        .filter((s) => s.user_id === userId)
        .sort((a, b) => b.updated_at - a.updated_at);
    },

    async saveSubscription(sub, privateTokenRecord = null) {
      const now = Date.now();
      const record = { ...sub, updated_at: now, created_at: sub.created_at || now };
      memStore.subscriptions.set(record.id, record);
      if (privateTokenRecord) {
        memStore.privateTokens.set(privateTokenRecord.purchase_token_reference, privateTokenRecord);
      }

      if (d1) {
        await d1
          .prepare(
            `INSERT INTO user_subscriptions
             (id, user_id, product_id, purchase_token_reference, platform, subscription_status, started_at, expires_at, auto_renew_enabled, last_verified_at, created_at, updated_at)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
             ON CONFLICT(purchase_token_reference) DO UPDATE SET
               user_id=excluded.user_id,
               product_id=excluded.product_id,
               subscription_status=excluded.subscription_status,
               expires_at=excluded.expires_at,
               auto_renew_enabled=excluded.auto_renew_enabled,
               last_verified_at=excluded.last_verified_at,
               updated_at=excluded.updated_at`
          )
          .bind(
            record.id,
            record.user_id,
            record.product_id,
            record.purchase_token_reference,
            record.platform || 'ANDROID_GOOGLE_PLAY',
            record.subscription_status,
            record.started_at || now,
            record.expires_at || null,
            record.auto_renew_enabled ? 1 : 0,
            record.last_verified_at || now,
            record.created_at,
            record.updated_at
          )
          .run();

        if (privateTokenRecord) {
          await d1
            .prepare(
              `INSERT INTO purchase_tokens_private
               (purchase_token_reference, user_id, product_id, raw_purchase_token, order_id, acknowledged, updated_at)
               VALUES (?, ?, ?, ?, ?, ?, ?)
               ON CONFLICT(purchase_token_reference) DO UPDATE SET
                 user_id=excluded.user_id,
                 product_id=excluded.product_id,
                 order_id=excluded.order_id,
                 acknowledged=excluded.acknowledged,
                 updated_at=excluded.updated_at`
            )
            .bind(
              privateTokenRecord.purchase_token_reference,
              privateTokenRecord.user_id,
              privateTokenRecord.product_id,
              privateTokenRecord.raw_purchase_token,
              privateTokenRecord.order_id || null,
              privateTokenRecord.acknowledged ? 1 : 0,
              now
            )
            .run();
        }
      }

      if (firestoreSa) {
        await firestoreSet(firestoreSa, 'user_subscriptions', record.purchase_token_reference, record);
        if (privateTokenRecord) {
          await firestoreSet(
            firestoreSa,
            'purchase_tokens_private',
            privateTokenRecord.purchase_token_reference,
            { ...privateTokenRecord, updated_at: now }
          );
        }
      }

      if (kv) {
        await kvPutJson(`sub_tok:${record.purchase_token_reference}`, record);
        const existing = (await kvGetJson(`subs_user:${record.user_id}`)) || [];
        const next = [record, ...existing.filter((x) => x.purchase_token_reference !== record.purchase_token_reference)];
        await kvPutJson(`subs_user:${record.user_id}`, next);
        if (privateTokenRecord) {
          await kvPutJson(`priv_tok:${privateTokenRecord.purchase_token_reference}`, {
            ...privateTokenRecord,
            updated_at: now,
          });
        }
      }
      return record;
    },

    async getPrivateToken(tokenRef) {
      if (d1) {
        const row = await d1
          .prepare('SELECT * FROM purchase_tokens_private WHERE purchase_token_reference = ?')
          .bind(tokenRef)
          .first();
        if (row) return row;
      }
      if (firestoreSa) {
        const doc = await firestoreGet(firestoreSa, 'purchase_tokens_private', tokenRef);
        if (doc) return doc;
      }
      if (kv) {
        const doc = await kvGetJson(`priv_tok:${tokenRef}`);
        if (doc) return doc;
      }
      return memStore.privateTokens.get(tokenRef) || null;
    },

    async getUsageRecord(userId, requestId) {
      const id = `${userId}_${requestId}`;
      if (d1) {
        const row = await d1
          .prepare('SELECT * FROM ai_usage WHERE id = ?')
          .bind(id)
          .first();
        if (row) return row;
      }
      if (firestoreSa) {
        const doc = await firestoreGet(firestoreSa, 'ai_usage', id);
        if (doc) return doc;
      }
      if (kv) {
        const doc = await kvGetJson(`usage:${id}`);
        if (doc) return doc;
      }
      return memStore.aiUsage.get(id) || null;
    },

    async upsertUsageRecord(rec) {
      const id = rec.id || `${rec.user_id}_${rec.request_id}`;
      const record = { ...rec, id };
      memStore.aiUsage.set(id, record);
      if (d1) {
        await d1
          .prepare(
            `INSERT INTO ai_usage (id, user_id, request_id, ai_feature, usage_status, created_at, completed_at)
             VALUES (?, ?, ?, ?, ?, ?, ?)
             ON CONFLICT(id) DO UPDATE SET
               usage_status=excluded.usage_status,
               completed_at=excluded.completed_at`
          )
          .bind(
            id,
            record.user_id,
            record.request_id,
            record.ai_feature,
            record.usage_status,
            record.created_at,
            record.completed_at || null
          )
          .run();
      }
      if (firestoreSa) {
        await firestoreSet(firestoreSa, 'ai_usage', id, record);
      }
      if (kv) {
        await kvPutJson(`usage:${id}`, record);
      }
      return record;
    },

    async countActiveReservedUsage(userId, nowMs) {
      const cutoff = nowMs - PENDING_RESERVATION_TTL_MS;
      if (d1) {
        const row = await d1
          .prepare(
            `SELECT COUNT(*) AS cnt FROM ai_usage
             WHERE user_id = ? AND usage_status IN ('RESERVED', 'IN_PROGRESS') AND created_at > ?`
          )
          .bind(userId, cutoff)
          .first();
        return Number(row?.cnt || 0);
      }
      let count = 0;
      for (const u of memStore.aiUsage.values()) {
        if (
          u.user_id === userId &&
          (u.usage_status === 'RESERVED' || u.usage_status === 'IN_PROGRESS') &&
          u.created_at > cutoff
        ) {
          count += 1;
        }
      }
      return count;
    },

    async countUsageSince(userId, sinceMs) {
      if (d1) {
        const row = await d1
          .prepare(
            `SELECT COUNT(*) AS cnt FROM ai_usage
             WHERE user_id = ? AND usage_status = 'COMPLETED' AND completed_at >= ?`
          )
          .bind(userId, sinceMs)
          .first();
        return Number(row?.cnt || 0);
      }
      let count = 0;
      for (const u of memStore.aiUsage.values()) {
        if (u.user_id === userId && u.usage_status === 'COMPLETED' && (u.completed_at || 0) >= sinceMs) {
          count += 1;
        }
      }
      return count;
    },

    async logAnalytic(event) {
      const rec = {
        id: `ANA-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        event_name: event.event_name,
        user_id: event.user_id || null,
        product_id: event.product_id || null,
        plan_name: event.plan_name || null,
        ai_feature: event.ai_feature || null,
        revenue_micros: event.revenue_micros ?? null,
        currency_code: event.currency_code || null,
        metadata_json: event.metadata ? JSON.stringify(event.metadata) : null,
        created_at: Date.now(),
      };
      memStore.analytics.push(rec);
      if (memStore.analytics.length > 1000) memStore.analytics.shift();
      if (d1) {
        try {
          await d1
            .prepare(
              `INSERT INTO subscription_analytics
               (id, event_name, user_id, product_id, plan_name, ai_feature, revenue_micros, currency_code, metadata_json, created_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
            )
            .bind(
              rec.id,
              rec.event_name,
              rec.user_id,
              rec.product_id,
              rec.plan_name,
              rec.ai_feature,
              rec.revenue_micros,
              rec.currency_code,
              rec.metadata_json,
              rec.created_at
            )
            .run();
        } catch {
          // Non-blocking analytics
        }
      }
      if (firestoreSa) {
        try {
          await firestoreSet(firestoreSa, 'subscription_analytics', rec.id, rec);
        } catch {
          // Non-blocking analytics
        }
      }
      return rec;
    },

    async getAnalyticsSummary() {
      const rows = d1
        ? (await d1.prepare('SELECT * FROM subscription_analytics ORDER BY created_at DESC LIMIT 500').all()).results || []
        : memStore.analytics;
      const counts = {};
      const revenueByPlan = {};
      for (const r of rows) {
        counts[r.event_name] = (counts[r.event_name] || 0) + 1;
        if (r.revenue_micros && r.product_id) {
          revenueByPlan[r.product_id] = (revenueByPlan[r.product_id] || 0) + Number(r.revenue_micros);
        }
      }
      return { totalEvents: rows.length, counts, revenueByPlan, recent: rows.slice(0, 50) };
    },

    async markRtdnProcessed(messageId, details) {
      if (memStore.rtdnEvents.has(messageId)) return false;
      if (d1) {
        const existing = await d1
          .prepare('SELECT message_id FROM rtdn_events WHERE message_id = ?')
          .bind(messageId)
          .first();
        if (existing) return false;
        await d1
          .prepare(
            `INSERT INTO rtdn_events (message_id, notification_type, purchase_token_reference, subscription_id, event_time_millis, processed_at)
             VALUES (?, ?, ?, ?, ?, ?)`
          )
          .bind(
            messageId,
            details.notificationType ?? null,
            details.purchaseTokenReference ?? null,
            details.subscriptionId ?? null,
            details.eventTimeMillis ?? null,
            Date.now()
          )
          .run();
      }
      memStore.rtdnEvents.add(messageId);
      return true;
    },
  };
}

// ─── Entitlement State Machine ───

export function isStatusProActive(status, expiryMs, nowMs = Date.now()) {
  if (status === SUBSCRIPTION_STATUS.PRO_ACTIVE || status === SUBSCRIPTION_STATUS.PRO_IN_GRACE_PERIOD) {
    return expiryMs == null || expiryMs > nowMs;
  }
  if (status === SUBSCRIPTION_STATUS.PRO_CANCELED_BUT_ACTIVE) {
    return expiryMs != null && expiryMs > nowMs;
  }
  return false;
}

export function mapGooglePlaySubscriptionV2ToState(playData, nowMs = Date.now()) {
  const state = playData.subscriptionState || '';
  const lineItem = Array.isArray(playData.lineItems) ? playData.lineItems[0] || {} : {};
  const expiryMs = lineItem.expiryTime ? Date.parse(lineItem.expiryTime) : null;
  const startMs = playData.startTime ? Date.parse(playData.startTime) : nowMs;
  const autoRenew = Boolean(lineItem.autoRenewingPlan?.autoRenewEnabled);
  const productId = lineItem.productId || '';

  // Explicitly revoked / refunded
  if (
    state === 'SUBSCRIPTION_STATE_REVOKED' ||
    playData.acknowledgementState === 'ACKNOWLEDGEMENT_STATE_REVOKED'
  ) {
    return {
      status: SUBSCRIPTION_STATUS.PRO_REVOKED,
      isPro: false,
      autoRenewEnabled: false,
      startedAt: startMs,
      expiresAt: expiryMs,
      productId,
    };
  }

  if (state === 'SUBSCRIPTION_STATE_PENDING' || state === 'SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED') {
    return {
      status: SUBSCRIPTION_STATUS.PURCHASE_PENDING,
      isPro: false,
      autoRenewEnabled: autoRenew,
      startedAt: startMs,
      expiresAt: expiryMs,
      productId,
    };
  }

  if (state === 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD') {
    const active = expiryMs == null || expiryMs > nowMs;
    return {
      status: active ? SUBSCRIPTION_STATUS.PRO_IN_GRACE_PERIOD : SUBSCRIPTION_STATUS.PRO_EXPIRED,
      isPro: active,
      autoRenewEnabled: autoRenew,
      startedAt: startMs,
      expiresAt: expiryMs,
      productId,
    };
  }

  if (state === 'SUBSCRIPTION_STATE_CANCELED') {
    // Canceled subscriptions stay active until paid expiryMs
    const stillValid = expiryMs != null && expiryMs > nowMs;
    return {
      status: stillValid ? SUBSCRIPTION_STATUS.PRO_CANCELED_BUT_ACTIVE : SUBSCRIPTION_STATUS.PRO_EXPIRED,
      isPro: stillValid,
      autoRenewEnabled: false,
      startedAt: startMs,
      expiresAt: expiryMs,
      productId,
    };
  }

  if (state === 'SUBSCRIPTION_STATE_ACTIVE') {
    const stillValid = expiryMs == null || expiryMs > nowMs;
    if (!stillValid) {
      return {
        status: SUBSCRIPTION_STATUS.PRO_EXPIRED,
        isPro: false,
        autoRenewEnabled: false,
        startedAt: startMs,
        expiresAt: expiryMs,
        productId,
      };
    }
    return {
      status: autoRenew ? SUBSCRIPTION_STATUS.PRO_ACTIVE : SUBSCRIPTION_STATUS.PRO_CANCELED_BUT_ACTIVE,
      isPro: true,
      autoRenewEnabled: autoRenew,
      startedAt: startMs,
      expiresAt: expiryMs,
      productId,
    };
  }

  // ON_HOLD, PAUSED, EXPIRED
  return {
    status: SUBSCRIPTION_STATUS.PRO_EXPIRED,
    isPro: false,
    autoRenewEnabled: false,
    startedAt: startMs,
    expiresAt: expiryMs,
    productId,
  };
}

/**
 * Verify a purchase token via official Google Play Developer API v3.
 */
export async function verifyWithGooglePlayApi({
  productId,
  purchaseToken,
  isOneTime = false,
  env,
}) {
  const sa = parseServiceAccount(env, true);
  if (!sa) {
    throw Object.assign(
      new Error('Google Play verification service account is not configured on the backend.'),
      { code: 'BILLING_VERIFICATION_UNCONFIGURED', httpStatus: 503 }
    );
  }

  const token = await getGoogleOAuthToken(sa, 'https://www.googleapis.com/auth/androidpublisher');
  const pkg = env?.ANDROID_PACKAGE_NAME || ANDROID_PACKAGE_NAME;

  if (isOneTime) {
    const url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${pkg}/purchases/products/${encodeURIComponent(productId)}/tokens/${encodeURIComponent(purchaseToken)}`;
    const res = await fetch(url, { headers: { Authorization: `Bearer ${token}` } });
    if (!res.ok) {
      const err = await res.text();
      throw Object.assign(new Error(`Google Play verification failed (${res.status}): ${err}`), {
        code: 'PLAY_VERIFICATION_FAILED',
        httpStatus: 400,
      });
    }
    const prod = await res.json();
    // purchaseState: 0 = Purchased, 1 = Canceled, 2 = Pending
    if (prod.purchaseState === 2) {
      return {
        status: SUBSCRIPTION_STATUS.PURCHASE_PENDING,
        isPro: false,
        autoRenewEnabled: false,
        startedAt: Number(prod.purchaseTimeMillis || Date.now()),
        expiresAt: null,
        productId,
        orderId: prod.orderId || null,
        needsAcknowledge: false,
      };
    }
    if (prod.purchaseState === 1) {
      return {
        status: SUBSCRIPTION_STATUS.PRO_REVOKED,
        isPro: false,
        autoRenewEnabled: false,
        startedAt: Number(prod.purchaseTimeMillis || Date.now()),
        expiresAt: null,
        productId,
        orderId: prod.orderId || null,
        needsAcknowledge: false,
      };
    }
    const needsAck = prod.acknowledgementState === 0;
    if (needsAck) {
      await fetch(`${url}:acknowledge`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({}),
      });
    }
    return {
      status: SUBSCRIPTION_STATUS.PRO_ACTIVE,
      isPro: true,
      autoRenewEnabled: false,
      startedAt: Number(prod.purchaseTimeMillis || Date.now()),
      expiresAt: null,
      productId,
      orderId: prod.orderId || null,
      needsAcknowledge: false,
    };
  }

  // Subscriptions v2 API (supports base plans, offers, grace period, cancellation, expiry)
  const v2Url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${pkg}/purchases/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`;
  const res = await fetch(v2Url, { headers: { Authorization: `Bearer ${token}` } });
  if (!res.ok) {
    const err = await res.text();
    throw Object.assign(new Error(`Google Play verification failed (${res.status}): ${err}`), {
      code: 'PLAY_VERIFICATION_FAILED',
      httpStatus: 400,
    });
  }
  const playData = await res.json();
  const mapped = mapGooglePlaySubscriptionV2ToState(playData);
  const resolvedProductId = mapped.productId || productId;

  // Acknowledge active/canceled/grace subscription if still unacknowledged
  const isAckPending = playData.acknowledgementState === 'ACKNOWLEDGEMENT_STATE_PENDING';
  if (isAckPending && mapped.isPro && resolvedProductId) {
    const ackUrl = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${pkg}/purchases/subscriptions/${encodeURIComponent(resolvedProductId)}/tokens/${encodeURIComponent(purchaseToken)}:acknowledge`;
    await fetch(ackUrl, {
      method: 'POST',
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({}),
    });
  }

  return {
    ...mapped,
    productId: resolvedProductId,
    orderId: playData.latestOrderId || null,
    needsAcknowledge: false,
  };
}

// ─── Core Entitlement Resolution & Reconciliation ───

export async function getOrReconcileEntitlement(storage, userId, env) {
  const now = Date.now();
  const freeLimit = await storage.getConfigNumber('free_ai_prompt_limit', 2);
  let ent = await storage.getEntitlement(userId);

  if (!ent) {
    ent = {
      user_id: userId,
      subscription_tier: SUBSCRIPTION_STATUS.FREE,
      ai_prompt_limit: freeLimit,
      ai_prompt_usage: 0,
      is_pro: false,
      active_product_id: null,
      active_plan_name: null,
      auto_renew_enabled: false,
      entitlement_expiry: null,
      updated_at: now,
    };
    await storage.saveEntitlement(ent);
    await storage.logAnalytic({ event_name: 'free_user_registered', user_id: userId });
    return ent;
  }

  // Keep prompt limit synchronized with central config
  let changed = ent.ai_prompt_limit !== freeLimit;
  if (changed) ent.ai_prompt_limit = freeLimit;

  // Enforce expiration dynamically even before RTDN arrives
  if (ent.is_pro && ent.entitlement_expiry != null && ent.entitlement_expiry <= now) {
    ent.subscription_tier = SUBSCRIPTION_STATUS.PRO_EXPIRED;
    ent.is_pro = false;
    ent.auto_renew_enabled = false;
    changed = true;
    await storage.logAnalytic({
      event_name: 'subscription_expired',
      user_id: userId,
      product_id: ent.active_product_id,
      plan_name: ent.active_plan_name,
    });
  } else {
    const shouldBePro = isStatusProActive(ent.subscription_tier, ent.entitlement_expiry, now);
    if (ent.is_pro !== shouldBePro) {
      ent.is_pro = shouldBePro;
      changed = true;
    }
  }

  if (changed) {
    ent = await storage.saveEntitlement(ent);
  }
  return ent;
}

export async function applyVerifiedSubscription({ storage, userId, verified, purchaseToken, plans }) {
  const now = Date.now();
  const tokenRef = await sha256Hex(purchaseToken);

  // Prevent purchase token hijacking across accounts if another account already holds an active sub
  const existingSub = await storage.getSubscriptionByTokenRef(tokenRef);
  if (existingSub && existingSub.user_id && existingSub.user_id !== userId) {
    const ownerActive = isStatusProActive(existingSub.subscription_status, existingSub.expires_at, now);
    if (ownerActive) {
      throw Object.assign(
        new Error('This Google Play subscription is already linked to another AI ZAYA account.'),
        { code: 'PURCHASE_OWNERSHIP_CONFLICT', httpStatus: 409 }
      );
    }
  }

  const matchedPlan = (plans || DEFAULT_PLANS).find((p) => p.product_id === verified.productId);
  const planName = matchedPlan ? matchedPlan.plan_name : verified.productId || 'AI ZAYA Pro';

  const subRecord = {
    id: existingSub?.id || `SUB-${tokenRef.slice(0, 16)}`,
    user_id: userId,
    product_id: verified.productId,
    purchase_token_reference: tokenRef,
    platform: 'ANDROID_GOOGLE_PLAY',
    subscription_status: verified.status,
    started_at: verified.startedAt || existingSub?.started_at || now,
    expires_at: verified.expiresAt ?? null,
    auto_renew_enabled: Boolean(verified.autoRenewEnabled),
    last_verified_at: now,
    created_at: existingSub?.created_at || now,
  };

  await storage.saveSubscription(subRecord, {
    purchase_token_reference: tokenRef,
    user_id: userId,
    product_id: verified.productId,
    raw_purchase_token: purchaseToken,
    order_id: verified.orderId || null,
    acknowledged: true,
  });

  const currentEnt = await getOrReconcileEntitlement(storage, userId);
  const nextEnt = {
    ...currentEnt,
    subscription_tier: verified.status,
    is_pro: Boolean(verified.isPro),
    active_product_id: verified.productId,
    active_plan_name: planName,
    auto_renew_enabled: Boolean(verified.autoRenewEnabled),
    entitlement_expiry: verified.expiresAt ?? null,
    updated_at: now,
  };
  await storage.saveEntitlement(nextEnt);

  return { subscription: subRecord, entitlement: nextEnt };
}

/**
 * Authorize and reserve AI execution for a requestId.
 */
export async function checkAndReserveAiUsage({
  storage,
  userId,
  requestId,
  aiFeature = 'ai_chat',
  deferCommit = false,
  env,
}) {
  const now = Date.now();
  const safeRequestId = (requestId || `auto-${now}-${Math.random().toString(36).slice(2, 10)}`).slice(0, 128);
  const existing = await storage.getUsageRecord(userId, safeRequestId);

  const ent = await getOrReconcileEntitlement(storage, userId, env);

  // Idempotent retry: if this exact request_id already succeeded, allow without double-counting
  if (existing && existing.usage_status === 'COMPLETED') {
    return {
      allowed: true,
      alreadyCounted: true,
      requestId: safeRequestId,
      entitlement: ent,
    };
  }

  if (ent.is_pro) {
    // Fair-use daily protection for Pro accounts (default 500/day)
    const proDailyLimit = Number(env?.PRO_FAIR_USE_DAILY) || 500;
    const dayStart = now - 24 * 60 * 60 * 1000;
    const recentCount = await storage.countUsageSince(userId, dayStart);
    if (recentCount >= proDailyLimit) {
      return {
        allowed: false,
        httpStatus: 429,
        code: 'FAIR_USE_LIMIT_REACHED',
        error: 'Fair-use daily threshold reached for AI ZAYA Pro. Please wait a little while before continuing.',
        entitlement: ent,
      };
    }

    await storage.upsertUsageRecord({
      user_id: userId,
      request_id: safeRequestId,
      ai_feature: aiFeature,
      usage_status: deferCommit ? 'RESERVED' : 'IN_PROGRESS',
      created_at: now,
      completed_at: null,
    });

    return {
      allowed: true,
      alreadyCounted: false,
      requestId: safeRequestId,
      entitlement: ent,
    };
  }

  // Allow bounded sub-steps for an already-reserved long-running job (max 4 subcalls within TTL)
  if (
    existing &&
    existing.usage_status === 'RESERVED' &&
    existing.created_at > now - PENDING_RESERVATION_TTL_MS &&
    Number(existing.sub_calls || 1) < 5
  ) {
    await storage.upsertUsageRecord({
      ...existing,
      sub_calls: Number(existing.sub_calls || 1) + 1,
    });
    return {
      allowed: true,
      alreadyCounted: false,
      requestId: safeRequestId,
      entitlement: ent,
    };
  }

  // Free Tier Check: usage + active pending reservations < limit
  const activeReserved = await storage.countActiveReservedUsage(userId, now);
  const effectiveUsage = Number(ent.ai_prompt_usage || 0) + activeReserved;
  const limit = Number(ent.ai_prompt_limit ?? 2);

  if (effectiveUsage >= limit) {
    await storage.logAnalytic({
      event_name: 'free_limit_blocked',
      user_id: userId,
      ai_feature: aiFeature,
    });
    return {
      allowed: false,
      httpStatus: 402,
      code: 'UPGRADE_REQUIRED',
      error: "You've used your 2 free AI prompts. Upgrade to AI ZAYA Pro to continue using all your favorite AI tools.",
      entitlement: ent,
    };
  }

  await storage.upsertUsageRecord({
    user_id: userId,
    request_id: safeRequestId,
    ai_feature: aiFeature,
    usage_status: deferCommit ? 'RESERVED' : 'IN_PROGRESS',
    created_at: now,
    completed_at: null,
  });

  return {
    allowed: true,
    alreadyCounted: false,
    requestId: safeRequestId,
    entitlement: ent,
  };
}

/**
 * Commit AI usage exactly once after successful completion.
 */
export async function commitAiUsage({ storage, userId, requestId, aiFeature = 'ai_chat', env }) {
  const now = Date.now();
  const existing = await storage.getUsageRecord(userId, requestId);
  if (existing && existing.usage_status === 'COMPLETED') {
    return await getOrReconcileEntitlement(storage, userId, env);
  }

  await storage.upsertUsageRecord({
    user_id: userId,
    request_id: requestId,
    ai_feature: existing?.ai_feature || aiFeature,
    usage_status: 'COMPLETED',
    created_at: existing?.created_at || now,
    completed_at: now,
  });

  const ent = await getOrReconcileEntitlement(storage, userId, env);
  if (!ent.is_pro) {
    const nextUsage = Number(ent.ai_prompt_usage || 0) + 1;
    const updated = await storage.saveEntitlement({
      ...ent,
      ai_prompt_usage: nextUsage,
    });
    await storage.logAnalytic({
      event_name: 'free_prompt_used',
      user_id: userId,
      ai_feature: existing?.ai_feature || aiFeature,
      metadata: { usage: nextUsage, limit: updated.ai_prompt_limit },
    });
    return updated;
  }
  return ent;
}

/**
 * Release reservation on failure/cancel without consuming free prompt allowance.
 */
export async function releaseAiUsage({ storage, userId, requestId, status = 'FAILED' }) {
  const existing = await storage.getUsageRecord(userId, requestId);
  if (!existing || existing.usage_status === 'COMPLETED') return;
  await storage.upsertUsageRecord({
    ...existing,
    usage_status: status,
    completed_at: null,
  });
}

/**
 * Process Google Play Real-Time Developer Notification (Pub/Sub Push).
 */
export async function processRtdnNotification({ storage, pubsubBody, env }) {
  const message = pubsubBody?.message;
  if (!message?.data) {
    throw new Error('Invalid Pub/Sub RTDN payload.');
  }
  const messageId = message.messageId || `rtdn-${Date.now()}`;
  const decodedJson = JSON.parse(atob(message.data));
  const subNotif = decodedJson.subscriptionNotification;
  if (!subNotif) {
    return { ignored: true, reason: 'Non-subscription notification' };
  }

  const tokenRef = await sha256Hex(subNotif.purchaseToken);
  const firstSeen = await storage.markRtdnProcessed(messageId, {
    notificationType: subNotif.notificationType,
    purchaseTokenReference: tokenRef,
    subscriptionId: subNotif.subscriptionId,
    eventTimeMillis: Number(decodedJson.eventTimeMillis || Date.now()),
  });

  if (!firstSeen) {
    return { duplicate: true, messageId };
  }

  const existingSub = await storage.getSubscriptionByTokenRef(tokenRef);
  if (!existingSub) {
    return { acknowledged: true, unlinkedToken: true };
  }

  const plans = await storage.getPlans();
  const verified = await verifyWithGooglePlayApi({
    productId: subNotif.subscriptionId || existingSub.product_id,
    purchaseToken: subNotif.purchaseToken,
    isOneTime: false,
    env,
  });

  // Override status for explicit Play RTDN revocation/expiration codes if needed
  if (subNotif.notificationType === 12) {
    verified.status = SUBSCRIPTION_STATUS.PRO_REVOKED;
    verified.isPro = false;
  } else if (subNotif.notificationType === 13) {
    verified.status = SUBSCRIPTION_STATUS.PRO_EXPIRED;
    verified.isPro = false;
  }

  const result = await applyVerifiedSubscription({
    storage,
    userId: existingSub.user_id,
    verified,
    purchaseToken: subNotif.purchaseToken,
    plans,
  });

  const analyticsEventMap = {
    2: 'subscription_renewed',
    3: 'subscription_canceled',
    4: 'subscription_purchased',
    6: 'subscription_grace_period',
    12: 'subscription_revoked',
    13: 'subscription_expired',
  };
  const eventName = analyticsEventMap[subNotif.notificationType];
  if (eventName) {
    await storage.logAnalytic({
      event_name: eventName,
      user_id: existingSub.user_id,
      product_id: result.subscription.product_id,
      plan_name: result.entitlement.active_plan_name,
    });
  }

  return {
    processed: true,
    userId: existingSub.user_id,
    status: result.entitlement.subscription_tier,
  };
}
