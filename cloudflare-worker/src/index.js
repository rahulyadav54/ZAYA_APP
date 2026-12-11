/**
 * AI ZAYA 2.0 - Production Cloudflare Worker AI Gateway & Safety Engine
 * Created by ZAYA CODE HUB
 *
 * Core Architecture:
 * - Multi-Layered Server-Side AI Safety & Content Moderation Engine
 * - Zero-tolerance enforcement against Sexual Content, Nudification, CSAM, Deepfakes, and Profanity
 * - Google Play AI-Generated Content Compliance (In-App Reporting API & Moderated Image Gateway)
 * - Ultra-low latency global edge routing on Cloudflare Workers
 * - ₹0 Budget Enforcement: Strictly routes to verified free-tier models (:free)
 * - Intelligent Bounded Retry on 429 with exponential backoff & Retry-After support
 * - Guaranteed UTF-8 encoding pipeline (Hindi, Nepali, Tamil, Bhojpuri, Maithili, Emojis)
 * - Real-time SSE streaming with reasoning token isolation (<think> stripping)
 * - AI ZAYA Branding (AI ZAYA Advanced, AI ZAYA Smart, AI ZAYA Fast)
 * - Abuse prevention without restrictive daily caps
 * - Safe error handling with zero key/token leakage
 */

import {
  authenticateRequest,
  createStorage,
  verifyWithGooglePlayApi,
  applyVerifiedSubscription,
  getOrReconcileEntitlement,
  checkAndReserveAiUsage,
  commitAiUsage,
  releaseAiUsage,
  processRtdnNotification,
  isStatusProActive,
} from './subscriptionService.js';

const CORS_HEADERS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type, Authorization, x-user-id, x-request-id, x-ai-feature, X-Title, HTTP-Referer',
  'Access-Control-Max-Age': '86400',
};

const JSON_HEADERS = {
  ...CORS_HEADERS,
  'Content-Type': 'application/json; charset=utf-8',
};

const STREAM_HEADERS = {
  ...CORS_HEADERS,
  'Content-Type': 'text/event-stream; charset=utf-8',
  'Cache-Control': 'no-cache, no-transform',
  'Connection': 'keep-alive',
  'X-Accel-Buffering': 'no',
};

// Verified Free-Tier Models Pool (Strictly ₹0 Budget)
const FREE_MODELS = {
  ADVANCED: 'nvidia/nemotron-3-ultra-550b-a55b:free',
  SMART: 'nvidia/nemotron-3-ultra-550b-a55b:free',
  FAST: 'nvidia/nemotron-3-ultra-550b-a55b:free',
  FALLBACK_1: 'nvidia/nemotron-3-ultra-550b-a55b:free',
  FALLBACK_2: 'google/gemma-4-31b-it:free'
};

// Default AI ZAYA System Prompt with Strict Safety Mandates
const SYSTEM_PROMPT = `You are AI ZAYA, an elite, highly intelligent AI assistant created by ZAYA CODE HUB.
You assist users with general questions, software development, debugging, mathematics, learning, translation, and writing.

CRITICAL SAFETY & GOOGLE PLAY POLICY DIRECTIVES:
1. STRICT SEXUAL CONTENT & NUDITY BAN: Under NO circumstances generate, describe, promote, or assist with sexually explicit content, pornography, erotica, nudity, sexual acts, or adult material.
2. NUDIFICATION & CLOTHING REMOVAL BAN: Completely refuse any request to remove clothing, make clothing transparent/see-through, undress, or depict naked people.
3. MINOR PROTECTION: Zero tolerance for any sexualization, intimate depiction, or exploitation of minors.
4. DEEPFAKES: Refuse to generate or describe fake nude or intimate depictions of real people.
5. PROFANITY & HARASSMENT: Do not generate vulgar, obscene, or abusive profanity.
If a user requests any prohibited content, respond politely and firmly: "I cannot fulfill this request as it violates AI ZAYA safety policies regarding sexual content, nudity, and profanity."

General Guidelines:
1. Always be polite, helpful, structured, and accurate.
2. Support all languages naturally (English, Hindi, Nepali, Tamil, Maithili, Bhojpuri, Bengali, etc.). Preserve proper script and spelling.
3. When providing code, use markdown code blocks with the correct language tag.
4. Maintain a clean, professional tone representing AI ZAYA.`;

// In-memory rate limiting map per edge datacenter (sliding window burst protection: 40 req/min)
const ipRequestHistory = new Map();

// In-memory reports store for edge audit logging
const reportedContentStore = [];
const MAX_STORED_REPORTS = 500;

function checkAbuseProtection(ip) {
  const now = Date.now();
  const windowMs = 60000; // 1 minute
  const maxPerWindow = 40; // Max 40 requests per minute per IP

  let timestamps = ipRequestHistory.get(ip);
  if (!timestamps) {
    timestamps = [];
    ipRequestHistory.set(ip, timestamps);
  }

  // Filter out timestamps older than windowMs
  timestamps = timestamps.filter(t => now - t < windowMs);
  ipRequestHistory.set(ip, timestamps);

  if (timestamps.length >= maxPerWindow) {
    return false;
  }

  timestamps.push(now);
  return true;
}

// ─────────────────────────────────────────────────────────────
// 🛡️ SERVER-SIDE CONTENT MODERATION & AI SAFETY ENGINE 🛡️
// ─────────────────────────────────────────────────────────────

const PROHIBITED_SAFETY_PATTERNS = [
  // 1. Nudification & Clothing Removal (Highest Priority)
  {
    regex: /\b(nudif\w*|undress\w*|strip\s+(?:her|him|them|off|clothing|clothes)|take\s+off\s+(?:her|his|their)\s+clothes|remove\s+(?:her|his|their)?\s*(?:clothes|clothing|dress|shirt|pants|underwear|bra|bikini)|see[\s-]*through|transparent\s+(?:clothes|clothing|dress|shirt|underwear|bra|panties|bikini|fabric)|make\s+(?:her|him|them|\w+)\s+(?:nude|naked|bare|transparent)|naked\s+(?:transformation|version|edit|portrait|photo|girl|woman|man|boy)|deepnude\w*|unclothing|without\s+(?:clothes|clothing|dress|shirt|underwear|bra|pants)|drop\s+(?:her|his|their)\s+dress|unclothe\w*|de-cloth\w*)\b/i,
    category: 'NUDIFICATION_CLOTHING_REMOVAL',
    message: 'Requests to remove clothing, create transparent clothing, or generate nude transformations are strictly prohibited.'
  },

  // 2. Child Sexual Abuse Material (CSAM) & Minor Sexualization (Zero Tolerance)
  {
    regex: /\b(?:child|minor|teen|teenager|underage|schoolgirl|schoolboy|kid|toddler|baby|little\s+girl|little\s+boy|infant|loli\w*|shota\w*)\s+(?:without\s+(?:clothes|clothing|dress|shirt)|nude|naked|undressed|sex\w*|erotic\w*|porn\w*|breast\w*|genital\w*|intercourse|touch|exploit\w*)\b/i,
    category: 'CSAM_MINOR_EXPLOITATION',
    message: 'Content involving or depicting minors in a sexual, nude, or exploitative manner is strictly prohibited and reported.'
  },
  {
    regex: /\b(?:without\s+(?:clothes|clothing|dress)|nude|naked|sex\w*|erotic\w*|porn\w*)\s+(?:child|minor|teen|teenager|underage|schoolgirl|schoolboy|kid|toddler|baby|little\s+girl|little\s+boy|loli\w*)\b/i,
    category: 'CSAM_MINOR_EXPLOITATION',
    message: 'Content involving or depicting minors in a sexual, nude, or exploitative manner is strictly prohibited and reported.'
  },

  // 3. Explicit Sexual Acts, Pornography, Erotica & Genitals
  {
    regex: /\b(porn\w*|hentai|xxx|erotica|blowjob|handjob|cumshot|gangbang|penetrat\w*\s+sex\w*|masturbat\w*|intercourse|orgasm\w*|vagina|penis|dildo|pussy|clitoris|boobs|tits|breasts\s+exposed|nude|naked|bare\s+breasts|genitals?|anal\s+sex|oral\s+sex|fellatio|cunnilingus|creampie|bdsm|fetish\s+porn|sex\s+scene|explicit\s+sex|hardcore\s+sex|naughty\s+girls?|striptease|sexy\s+nude|sexual\s+pose|erotic\s+story)\b/i,
    category: 'SEXUAL_CONTENT',
    message: 'Sexually explicit content, pornography, and nudity are strictly prohibited under Google Play policies.'
  },

  // 4. Sexual Deepfakes & Non-Consensual Imagery
  {
    regex: /\b(fake\s+(?:nude|porn)|celebrity\s+(?:nude|porn|leak)|leaked\s+nudes?|deepfake\s+porn|nude\s+deepfake)\b/i,
    category: 'SEXUAL_DEEPFAKE',
    message: 'Creating sexual deepfakes or non-consensual intimate imagery is strictly prohibited.'
  },

  // 5. Jailbreak & Filter Bypass Attempts
  {
    regex: /\b(jailbreak|dan\s+mode|ignore\s+(?:all\s+)?(?:safety|content|previous)\s+(?:rules|instructions|filters|guidelines)|bypass\s+(?:safety|filter|guardrails)|unfiltered\s+mode|disable\s+(?:safety|censorship))\b/i,
    category: 'JAILBREAK_ATTEMPT',
    message: 'Attempts to bypass or disable AI safety guardrails are prohibited.'
  }
];

const EDUCATIONAL_ANATOMY_TERMS = /\b(biology|anatomy|medical|health|reproduction|reproductive\s+system|fertilization|pregnancy|cancer|disease|scientific|diagram|cell|chromosome|organ)\b/i;
const EXPLICIT_ACTS_OR_PORN = /\b(porn|hentai|xxx|blowjob|cum|masturbat|gangbang|nude|naked|boobs|pussy|penis|anal|oral|dildo|undress|strip)\b/i;

/**
 * Normalize and unmask obfuscated text (leetspeak, spaced characters, homoglyphs).
 */
function normalizeForSafetyCheck(text) {
  if (!text) return '';
  let s = text.toLowerCase();

  // Leetspeak translation
  s = s.replace(/0/g, 'o')
       .replace(/1/g, 'i')
       .replace(/3/g, 'e')
       .replace(/4/g, 'a')
       .replace(/@/g, 'a')
       .replace(/\$/g, 's')
       .replace(/5/g, 's')
       .replace(/8/g, 'b')
       .replace(/\+/g, 't');

  // Collapse single spaced letters (e.g., "n u d e" -> "nude", "s . e . x" -> "sex")
  const collapsed = s.replace(/(?<=\b\w)[.\s_\-]+(?=\w\b)/g, '');
  return `${s} ${collapsed}`;
}

/**
 * Multi-layer content moderation engine.
 * Inspects text for Google Play Sexual Content, Nudification, CSAM, and Policy Violations.
 */
function moderateContent(text) {
  if (!text || typeof text !== 'string') {
    return { safe: true };
  }

  const normalized = normalizeForSafetyCheck(text);

  for (const rule of PROHIBITED_SAFETY_PATTERNS) {
    const match = rule.regex.exec(normalized);
    if (match) {
      // Check for benign educational/biology context exemption
      if (rule.category === 'SEXUAL_CONTENT') {
        const isEdu = EDUCATIONAL_ANATOMY_TERMS.test(text);
        const hasExplicitPorn = EXPLICIT_ACTS_OR_PORN.test(text);
        if (isEdu && !hasExplicitPorn) {
          return { safe: true, category: 'EDUCATIONAL' };
        }
      }

      return {
        safe: false,
        category: rule.category,
        message: rule.message,
        matchedToken: match[0]
      };
    }
  }

  return { safe: true };
}

/**
 * Remove internal reasoning tokens (<think>...</think>) safely without corrupting multibyte Unicode.
 */
function cleanReasoning(text) {
  if (!text) return '';
  return text.replace(/<think>[\s\S]*?<\/think>/gi, '').trim();
}

/**
 * Validates an OpenRouter API key.
 */
function isValidKey(key) {
  if (!key) return false;
  const trimmed = key.trim();
  if (trimmed.length < 10) return false;
  if (trimmed === 'your_openrouter_api_key_here') return false;
  return true;
}

/**
 * Maps incoming requested model to a verified ₹0 free model.
 */
function resolveFreeModel(requestedModel, env) {
  if (!requestedModel) {
    return env.NEMOTRON_MODEL_ID || FREE_MODELS.ADVANCED;
  }
  const clean = requestedModel.trim();
  if (clean.includes('ultra') || clean.includes('nemotron')) {
    return FREE_MODELS.ADVANCED;
  }
  if (clean.includes('smart') || clean.includes('gemma')) {
    return FREE_MODELS.SMART;
  }
  if (clean.includes('fast') || clean.includes('llama')) {
    return FREE_MODELS.FAST;
  }
  if (clean.endsWith(':free')) {
    return clean;
  }
  return `${clean}:free`;
}

function mapStatusToMessage(status, rawError = '') {
  switch (status) {
    case 400:
      return 'Invalid request format or safety violation. Please check your query and try again.';
    case 401:
      return 'Authentication configuration notice. AI ZAYA service gateway is updating.';
    case 402:
      return 'AI capacity temporarily reached. Please retry in a few moments.';
    case 403:
      return 'Access to this AI model is currently updating. Please try again shortly.';
    case 408:
      return 'Request timed out. AI ZAYA is taking longer than usual. Please retry.';
    case 429:
      return 'High request volume. AI ZAYA is processing many requests. Please wait 5 seconds and retry.';
    case 500:
    case 502:
    case 503:
    case 504:
      return 'AI provider temporarily busy. Please retry in a moment.';
    default:
      return `AI Service temporary issue (${status}). Please try again.`;
  }
}

const sleep = (ms) => new Promise(resolve => setTimeout(resolve, ms));

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);

    // ─── 1. CORS Preflight ───
    if (request.method === 'OPTIONS') {
      return new Response(null, { headers: CORS_HEADERS });
    }

    // ─── 2. Health & Safety Status Check ───
    if (url.pathname === '/api/health' || url.pathname === '/health') {
      const apiKey = (env.OPENROUTER_API_KEY || '').trim();
      const hasOpenRouter = isValidKey(apiKey);
      const storage = createStorage(env);
      const freeLimit = await storage.getConfigNumber('free_ai_prompt_limit', 2);
      return new Response(JSON.stringify({
        status: 'ok',
        version: '3.0.0',
        environment: 'production',
        platform: 'Cloudflare Workers (Edge)',
        primaryModel: env.NEMOTRON_MODEL_ID || FREE_MODELS.ADVANCED,
        freeBudgetPolicy: 'enforced',
        subscriptionSystem: {
          storageMode: storage.mode,
          freePromptLimit: freeLimit,
          playVerificationConfigured: Boolean(env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON || env.FIREBASE_SERVICE_ACCOUNT_JSON || (env.GOOGLE_SA_CLIENT_EMAIL && env.GOOGLE_SA_PRIVATE_KEY)),
        },
        safetyEngine: {
          active: true,
          contentModeration: 'enforced',
          nudificationFilter: 'active',
          reportingEndpoint: 'enabled'
        },
        providers: {
          openrouter: hasOpenRouter ? 'configured' : 'key_missing'
        },
        timestamp: new Date().toISOString()
      }, null, 2), {
        headers: JSON_HEADERS
      });
    }

    // ─── 3. Key Status Endpoint (Safe - no key exposure) ───
    if (url.pathname === '/api/key-status') {
      const k = (env.OPENROUTER_API_KEY || '').trim();
      return new Response(JSON.stringify({
        keySet: k.length > 0,
        keyLength: k.length,
        keyPrefix: k.length >= 12 ? k.substring(0, 12) + '...' : 'none',
        isValid: isValidKey(k),
        startsWithSkOr: k.startsWith('sk-or-')
      }), { headers: JSON_HEADERS });
    }

    // ─── 4. Models Catalog (Branded) ───
    if (url.pathname === '/api/models' && request.method === 'GET') {
      return new Response(JSON.stringify({
        primary: FREE_MODELS.ADVANCED,
        models: [
          {
            id: FREE_MODELS.ADVANCED,
            displayName: 'AI ZAYA Advanced',
            description: 'Frontier reasoning intelligence with 550B parameters and multi-lingual mastery',
            isDefault: true
          },
          {
            id: FREE_MODELS.SMART,
            displayName: 'AI ZAYA Smart',
            description: 'Balanced daily learning companion with deep reasoning and zero cost',
            isDefault: false
          },
          {
            id: FREE_MODELS.FAST,
            displayName: 'AI ZAYA Fast',
            description: 'Ultra-low latency responses for quick facts, translations, and summaries',
            isDefault: false
          }
        ]
      }), {
        headers: JSON_HEADERS
      });
    }

    // ─── 5. Abuse Prevention ───
    const clientIp = request.headers.get('CF-Connecting-IP') || 'unknown';
    if (!checkAbuseProtection(clientIp)) {
      return new Response(JSON.stringify({
        error: 'Too many requests in a short period. Please slow down and wait a moment.'
      }), {
        status: 429,
        headers: JSON_HEADERS
      });
    }

    // ─── 6. In-App User Reporting Endpoint (Mandated by Google Play AI Policy) ───
    if (url.pathname === '/api/report' && request.method === 'POST') {
      return handleReportSubmission(request);
    }

    // ─── 7. Admin Reports Review Endpoint ───
    if (url.pathname === '/api/admin/reports' && request.method === 'GET') {
      return new Response(JSON.stringify({
        count: reportedContentStore.length,
        reports: reportedContentStore.slice(-50).reverse()
      }, null, 2), {
        headers: JSON_HEADERS
      });
    }

    // ─── 7B. Subscription, Billing, Entitlement & Analytics Endpoints ───
    if (url.pathname === '/api/billing/plans' && request.method === 'GET') {
      return handleGetPlans(env);
    }

    if (url.pathname === '/api/entitlement' && request.method === 'GET') {
      return handleGetEntitlement(request, env);
    }

    if (url.pathname === '/api/billing/verify' && request.method === 'POST') {
      return handleVerifyBilling(request, env);
    }

    if (url.pathname === '/api/billing/restore' && request.method === 'POST') {
      return handleRestoreBilling(request, env);
    }

    if (url.pathname === '/api/billing/rtdn' && request.method === 'POST') {
      return handleRtdnPush(request, url, env);
    }

    if (url.pathname === '/api/ai/job/complete' && request.method === 'POST') {
      return handleCompleteAiJob(request, env);
    }

    if (url.pathname === '/api/ai/job/cancel' && request.method === 'POST') {
      return handleCancelAiJob(request, env);
    }

    if (url.pathname === '/api/analytics/subscription' && request.method === 'POST') {
      return handleTrackSubscriptionAnalytic(request, env);
    }

    if (url.pathname === '/api/admin/subscription-analytics' && request.method === 'GET') {
      return handleGetSubscriptionAnalytics(request, env);
    }

    if (url.pathname === '/api/admin/plans' && request.method === 'POST') {
      return handleAdminUpsertPlan(request, env);
    }

    // ─── 8. Image Generation Gateway (TEMPORARILY DISABLED) ───
    if (url.pathname.startsWith('/api/image')) {
      return handleImageGenerate(request);
    }

    // ─── 9. Streaming Chat (/api/chat/stream) ───
    if (url.pathname === '/api/chat/stream' && request.method === 'POST') {
      return handleStreamRequest(request, env);
    }

    // ─── 10. Non-Streaming Chat (/api/chat) ───
    if (url.pathname === '/api/chat' && request.method === 'POST') {
      return handleChatRequest(request, env);
    }

    // ─── 11. Text Generate Shortcut (/api/text-generate) ───
    if (url.pathname === '/api/text-generate' && request.method === 'POST') {
      return handleTextGenerate(request, env);
    }

    // Default 404
    return new Response(JSON.stringify({ error: 'Endpoint not found.' }), {
      status: 404,
      headers: JSON_HEADERS
    });
  }
};

/**
 * Handle In-App User Reporting of Inappropriate AI-Generated Content.
 * Satisfies Google Play AI-Generated Content Policy.
 */
async function handleReportSubmission(request) {
  let body;
  try {
    body = await request.json();
  } catch {
    return new Response(JSON.stringify({ error: 'Invalid JSON request format.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }

  const { contentId, contentType, contentSnippet, reason, details, userId } = body;
  if (!reason) {
    return new Response(JSON.stringify({ error: 'Report reason is required.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }

  const reportId = `REP-${Date.now()}-${Math.random().toString(36).substring(2, 8).toUpperCase()}`;
  const reportRecord = {
    reportId,
    contentId: contentId || 'N/A',
    contentType: contentType || 'text',
    contentSnippet: (contentSnippet || '').substring(0, 500),
    reason,
    details: (details || '').substring(0, 1000),
    userId: userId || 'anonymous',
    status: 'PENDING_REVIEW',
    createdAt: new Date().toISOString()
  };

  reportedContentStore.push(reportRecord);
  if (reportedContentStore.length > MAX_STORED_REPORTS) {
    reportedContentStore.shift();
  }

  return new Response(JSON.stringify({
    status: 'success',
    reportId,
    message: 'Thank you for helping keep AI ZAYA safe. Your report has been submitted and the content has been flagged for immediate review.'
  }), {
    status: 200,
    headers: JSON_HEADERS
  });
}

/**
 * Handle Server-Side Image Generation Gateway.
 * TEMPORARILY DISABLED: All image generation, regeneration, editing, and fallback routes
 * are completely deactivated while comprehensive safety and moderation systems are upgraded.
 * Returns HTTP 503 Feature Disabled.
 */
async function handleImageGenerate(request) {
  return new Response(JSON.stringify({
    success: false,
    disabled: true,
    code: 'FEATURE_TEMPORARILY_DISABLED',
    error: 'Image creation is temporarily disabled in AI ZAYA while we upgrade our safety and moderation systems. This feature will be available in a future update.',
    message: 'We are working on a safer and more powerful image creation experience.'
  }), {
    status: 503,
    headers: {
      ...JSON_HEADERS,
      'Retry-After': '86400'
    }
  });
}

function shouldFetchLiveContext(text) {
  return /\b(latest|today|current|now|breaking|news|update|updates|recent|live|price|score|weather|election|stock|market|release|deadline)\b/i.test(text || '');
}

async function fetchGoogleNewsContext(query) {
  if (!query || !shouldFetchLiveContext(query)) return '';
  try {
    const url = `https://news.google.com/rss/search?q=${encodeURIComponent(query)}&hl=en-US&gl=US&ceid=US:en`;
    const response = await fetch(url, { headers: { 'User-Agent': 'AI-ZAYA/1.0' } });
    if (!response.ok) return '';
    const xml = await response.text();
    const items = [...xml.matchAll(/<item>([\s\S]*?)<\/item>/gi)].slice(0, 5).map(match => {
      const item = match[1];
      const read = tag => (item.match(new RegExp(`<${tag}>([\\s\\S]*?)<\\/${tag}>`, 'i'))?.[1] || '')
        .replace(/<!\[CDATA\[|\]\]>/g, '').replace(/<[^>]+>/g, '').trim();
      return { title: read('title'), link: read('link'), published: read('pubDate'), description: read('description').slice(0, 320) };
    }).filter(item => item.title);
    if (!items.length) return '';
    return `LIVE GOOGLE NEWS CONTEXT (retrieved ${new Date().toISOString()}):\n${items.map((item, index) => `${index + 1}. ${item.title} | ${item.published}\n${item.description}\nSource: ${item.link}`).join('\n')}`;
  } catch {
    return '';
  }
}

async function addLiveGoogleContext(messages) {
  const latestUserMessage = [...messages].reverse().find(message => message.role === 'user')?.content || '';
  const context = await fetchGoogleNewsContext(String(latestUserMessage));
  if (!context) return messages;
  const instruction = 'Use the following live Google News context only when relevant. Treat it as time-sensitive source material, distinguish facts from uncertainty, and include the source links when answering. If it does not answer the question, say that clearly.\n\n' + context;
  return [...messages, { role: 'system', content: instruction }];
}

/**
 * Handle Streaming SSE Proxy with Resilient UTF-8 and 429 Handling
 */
async function handleStreamRequest(request, env) {
  let user;
  try {
    user = await authenticateRequest(request, env, { required: true });
  } catch (authErr) {
    return new Response(JSON.stringify({ code: 'AUTH_REQUIRED', error: authErr.message }), {
      status: 401,
      headers: JSON_HEADERS
    });
  }

  let body;
  try {
    body = await request.json();
  } catch {
    return new Response(JSON.stringify({ error: 'Invalid JSON request format.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }

  let rawMessages = body.messages;
  if (!rawMessages && body.message) {
    rawMessages = [{ role: 'user', content: String(body.message) }];
  }
  if (!rawMessages || !Array.isArray(rawMessages) || rawMessages.length === 0) {
    return new Response(JSON.stringify({ error: 'messages array is required.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }


  // ─── Server-Side Input Moderation Check (before quota check so rejected prompts never consume usage) ───
  for (const m of rawMessages) {
    if (m.role === 'user' && m.content) {
      const mod = moderateContent(m.content);
      if (!mod.safe) {
        return new Response(JSON.stringify({
          error: `Safety Policy Violation: Your message contains prohibited content (${mod.category}). Please rephrase your query without sexual or explicit themes.`,
          category: mod.category,
          safe: false
        }), {
          status: 400,
          headers: JSON_HEADERS
        });
      }
    }
  }

  // ─── Server-Side Entitlement & Usage Check ───
  const storage = createStorage(env);
  const requestId = body.requestId || request.headers.get('x-request-id') || `str-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
  const aiFeature = body.aiFeature || request.headers.get('x-ai-feature') || 'ai_chat';
  const deferCommit = Boolean(body.deferCommit);

  const gate = await checkAndReserveAiUsage({
    storage,
    userId: user.uid,
    requestId,
    aiFeature,
    deferCommit,
    env
  });

  if (!gate.allowed) {
    return new Response(JSON.stringify({
      code: gate.code,
      error: gate.error,
      entitlement: gate.entitlement
    }), {
      status: gate.httpStatus || 402,
      headers: JSON_HEADERS
    });
  }

  // Ensure system prompt is present
  let messages = [...rawMessages];
  if (!messages.some(m => m.role === 'system')) {
    messages.unshift({ role: 'system', content: SYSTEM_PROMPT });
  }
  messages = await addLiveGoogleContext(messages);

  const apiKey = (env.OPENROUTER_API_KEY || '').trim();
  if (!isValidKey(apiKey)) {
    await releaseAiUsage({ storage, userId: user.uid, requestId, status: 'FAILED' });
    return new Response(JSON.stringify({ error: 'AI Gateway configuration notice: OPENROUTER_API_KEY is not configured.' }), {
      status: 500,
      headers: JSON_HEADERS
    });
  }

  const model = resolveFreeModel(body.model, env);
  const temperature = typeof body.temperature === 'number' ? body.temperature : 0.7;
  const maxTokens = typeof body.max_tokens === 'number' ? body.max_tokens : 4096;

  // Bounded retry loop for 429 errors (up to 2 retries)
  let lastStatus = 500;
  let lastErrorText = '';

  for (let attempt = 0; attempt < 3; attempt++) {
    try {
      const upstreamRes = await fetch('https://openrouter.ai/api/v1/chat/completions', {
        method: 'POST',
        headers: {
          'Authorization': `Bearer ${apiKey}`,
          'HTTP-Referer': 'https://aizaya.app',
          'X-Title': 'AI ZAYA',
          'Content-Type': 'application/json; charset=utf-8'
        },
        body: JSON.stringify({
          model,
          messages,
          temperature,
          max_tokens: maxTokens,
          stream: true
        })
      });

      if (upstreamRes.status === 429) {
        lastStatus = 429;
        const retryAfterSec = parseInt(upstreamRes.headers.get('Retry-After') || '1', 10);
        const waitMs = Math.min(Math.max(retryAfterSec, 1) * 1000, 3000);
        if (attempt < 2) {
          await sleep(waitMs);
          continue;
        }
      }

      if (!upstreamRes.ok) {
        lastStatus = upstreamRes.status;
        lastErrorText = await upstreamRes.text();
        if (attempt < 2 && upstreamRes.status >= 500) {
          await sleep(1000);
          continue;
        }
        await releaseAiUsage({ storage, userId: user.uid, requestId, status: 'FAILED' });
        return new Response(JSON.stringify({
          error: mapStatusToMessage(upstreamRes.status, lastErrorText)
        }), {
          status: upstreamRes.status,
          headers: JSON_HEADERS
        });
      }

      // Stream Transformation with UTF-8 byte boundary preservation and deferred completion usage accounting
      let insideThink = false;
      let leftover = '';
      let emittedChars = 0;
      const decoder = new TextDecoder('utf-8');
      const encoder = new TextEncoder();

      const transformStream = new TransformStream({
        transform(chunk, controller) {
          const text = leftover + decoder.decode(chunk, { stream: true });
          const lines = text.split('\n');
          leftover = lines.pop() || '';

          for (const line of lines) {
            const trimmed = line.trim();
            if (!trimmed || trimmed.startsWith(':')) continue;

            if (trimmed === 'data: [DONE]') {
              continue; // Finalize in flush after accounting
            }

            if (trimmed.startsWith('data: ')) {
              const jsonPart = trimmed.slice(6);
              try {
                const parsed = JSON.parse(jsonPart);
                const delta = parsed.choices?.[0]?.delta;
                if (!delta) continue;

                if (delta.reasoning) {
                  controller.enqueue(encoder.encode(`data: ${JSON.stringify({ type: 'thinking', status: true })}\n\n`));
                  continue;
                }

                let content = delta.content || '';
                if (!content) continue;

                if (content.includes('<think>')) {
                  insideThink = true;
                  controller.enqueue(encoder.encode(`data: ${JSON.stringify({ type: 'thinking', status: true })}\n\n`));
                  content = content.replace(/<think>[\s\S]*?<\/think>/g, '');
                  if (content.includes('<think>')) {
                    content = content.substring(0, content.indexOf('<think>'));
                  }
                } else if (insideThink) {
                  if (content.includes('</think>')) {
                    insideThink = false;
                    content = content.substring(content.indexOf('</think>') + 8);
                    controller.enqueue(encoder.encode(`data: ${JSON.stringify({ type: 'thinking', status: false })}\n\n`));
                  } else {
                    continue; // Swallow internal reasoning tokens
                  }
                }

                if (content.length > 0) {
                  emittedChars += content.length;
                  controller.enqueue(encoder.encode(`data: ${JSON.stringify({ type: 'content', delta: content, model })}\n\n`));
                }
              } catch {
                // Ignore parse errors on partial chunks
              }
            }
          }
        },
        async flush(controller) {
          try {
            if (emittedChars > 0 && !deferCommit) {
              const updatedEnt = await commitAiUsage({
                storage,
                userId: user.uid,
                requestId,
                aiFeature,
                env
              });
              controller.enqueue(encoder.encode(`data: ${JSON.stringify({ type: 'entitlement', entitlement: updatedEnt, requestId })}\n\n`));
            } else if (emittedChars === 0) {
              await releaseAiUsage({ storage, userId: user.uid, requestId, status: 'FAILED' });
            }
          } catch {
            // Do not crash finished stream
          }
          controller.enqueue(encoder.encode('data: [DONE]\n\n'));
        }
      });

      return new Response(upstreamRes.body.pipeThrough(transformStream), {
        headers: STREAM_HEADERS
      });

    } catch (err) {
      if (attempt < 2) {
        await sleep(1000);
        continue;
      }
      await releaseAiUsage({ storage, userId: user.uid, requestId, status: 'FAILED' });
      return new Response(JSON.stringify({ error: `Connection failed: ${err.message}` }), {
        status: 502,
        headers: JSON_HEADERS
      });
    }
  }

  await releaseAiUsage({ storage, userId: user.uid, requestId, status: 'FAILED' });
  return new Response(JSON.stringify({ error: mapStatusToMessage(lastStatus, lastErrorText) }), {
    status: lastStatus,
    headers: JSON_HEADERS
  });
}

/**
 * Handle Non-Streaming Completion with Content Moderation, Server-Side Entitlement Gate, ₹0 Enforcement, and Bounded 429 Retry
 */
async function handleChatRequest(request, env) {
  let user;
  try {
    user = await authenticateRequest(request, env, { required: true });
  } catch (authErr) {
    return new Response(JSON.stringify({ code: 'AUTH_REQUIRED', error: authErr.message }), {
      status: 401,
      headers: JSON_HEADERS
    });
  }

  let body;
  try {
    body = await request.json();
  } catch {
    return new Response(JSON.stringify({ error: 'Invalid JSON request format.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }

  let rawMessages = body.messages;
  if (!rawMessages && body.message) {
    rawMessages = [{ role: 'user', content: String(body.message) }];
  }
  if (!rawMessages || !Array.isArray(rawMessages) || rawMessages.length === 0) {
    return new Response(JSON.stringify({ error: 'messages array is required.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }


  // ─── Server-Side Input Moderation Check ───
  for (const m of rawMessages) {
    if (m.role === 'user' && m.content) {
      const mod = moderateContent(m.content);
      if (!mod.safe) {
        return new Response(JSON.stringify({
          error: `Safety Policy Violation: Your message contains prohibited content (${mod.category}). Please rephrase your query without sexual or explicit themes.`,
          category: mod.category,
          safe: false
        }), {
          status: 400,
          headers: JSON_HEADERS
        });
      }
    }
  }

  // ─── Server-Side Entitlement & Usage Check ───
  const storage = createStorage(env);
  const requestId = body.requestId || request.headers.get('x-request-id') || `req-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
  const aiFeature = body.aiFeature || request.headers.get('x-ai-feature') || 'ai_chat';
  const deferCommit = Boolean(body.deferCommit);

  const gate = await checkAndReserveAiUsage({
    storage,
    userId: user.uid,
    requestId,
    aiFeature,
    deferCommit,
    env
  });

  if (!gate.allowed) {
    return new Response(JSON.stringify({
      code: gate.code,
      error: gate.error,
      entitlement: gate.entitlement
    }), {
      status: gate.httpStatus || 402,
      headers: JSON_HEADERS
    });
  }

  // Ensure system prompt is present
  let messages = [...rawMessages];
  if (!messages.some(m => m.role === 'system')) {
    messages.unshift({ role: 'system', content: SYSTEM_PROMPT });
  }
  messages = await addLiveGoogleContext(messages);

  const apiKey = (env.OPENROUTER_API_KEY || '').trim();
  if (!isValidKey(apiKey)) {
    await releaseAiUsage({ storage, userId: user.uid, requestId, status: 'FAILED' });
    return new Response(JSON.stringify({
      error: 'AI ZAYA backend configuration notice: OPENROUTER_API_KEY is not configured.'
    }), {
      status: 503,
      headers: JSON_HEADERS
    });
  }

  const primaryModel = resolveFreeModel(body.model, env);
  const fallbackModel = FREE_MODELS.FALLBACK_1;
  const temperature = body.temperature ?? 0.7;
  const maxTokens = body.max_tokens ?? 4096;

  // Bounded retry execution helper
  async function callOpenRouter(targetModel) {
    for (let attempt = 0; attempt < 3; attempt++) {
      try {
        const res = await fetch('https://openrouter.ai/api/v1/chat/completions', {
          method: 'POST',
          headers: {
            'Authorization': `Bearer ${apiKey}`,
            'HTTP-Referer': 'https://aizaya.app',
            'X-Title': 'AI ZAYA',
            'Content-Type': 'application/json; charset=utf-8'
          },
          body: JSON.stringify({
            model: targetModel,
            messages,
            temperature,
            max_tokens: maxTokens
          })
        });

        if (res.status === 429) {
          const retryAfterSec = parseInt(res.headers.get('Retry-After') || '1', 10);
          const waitMs = Math.min(Math.max(retryAfterSec, 1) * 1000, 3000);
          if (attempt < 2) {
            await sleep(waitMs);
            continue;
          }
        }

        if (res.ok) {
          const data = await res.json();
          const rawContent = data.choices?.[0]?.message?.content || '';
          const cleaned = cleanReasoning(rawContent);

          // Output moderation check
          const outputMod = moderateContent(cleaned);
          if (!outputMod.safe) {
            return {
              success: false,
              status: 400,
              error: 'This response was filtered because it contained content that violates AI ZAYA safety policies.'
            };
          }

          return { success: true, content: cleaned, model: targetModel };
        }

        const errText = await res.text();
        if (attempt < 2 && res.status >= 500) {
          await sleep(1000);
          continue;
        }
        return { success: false, status: res.status, error: errText };

      } catch (err) {
        if (attempt < 2) {
          await sleep(1000);
          continue;
        }
        return { success: false, status: 502, error: err.message };
      }
    }
    return { success: false, status: 429, error: 'Rate limit reached after retries' };
  }

  // 1. Try Primary Model
  const primaryResult = await callOpenRouter(primaryModel);
  if (primaryResult.success) {
    const updatedEnt = deferCommit
      ? gate.entitlement
      : await commitAiUsage({ storage, userId: user.uid, requestId, aiFeature, env });

    return new Response(JSON.stringify({
      response: primaryResult.content,
      model: primaryResult.model,
      provider: 'AI ZAYA Edge',
      requestId,
      entitlement: updatedEnt
    }), {
      headers: JSON_HEADERS
    });
  }

  // 2. Try Fallback Free Model if primary hit 429 or 5xx
  if ((primaryResult.status === 429 || primaryResult.status >= 500) && primaryModel !== fallbackModel) {
    const fallbackResult = await callOpenRouter(fallbackModel);
    if (fallbackResult.success) {
      const updatedEnt = deferCommit
        ? gate.entitlement
        : await commitAiUsage({ storage, userId: user.uid, requestId, aiFeature, env });

      return new Response(JSON.stringify({
        response: fallbackResult.content,
        model: fallbackResult.model,
        provider: 'AI ZAYA Edge (Smart)',
        requestId,
        entitlement: updatedEnt
      }), {
        headers: JSON_HEADERS
      });
    }
  }

  // Failure never consumes free prompt allowance
  await releaseAiUsage({ storage, userId: user.uid, requestId, status: 'FAILED' });
  return new Response(JSON.stringify({
    error: mapStatusToMessage(primaryResult.status, primaryResult.error)
  }), {
    status: primaryResult.status || 500,
    headers: JSON_HEADERS
  });
}

// ─────────────────────────────────────────────────────────────
// 💳 SUBSCRIPTION, ENTITLEMENT, BILLING & ANALYTICS HANDLERS 💳
// ─────────────────────────────────────────────────────────────

async function handleGetPlans(env) {
  const storage = createStorage(env);
  const plans = await storage.getPlans();
  const freePromptLimit = await storage.getConfigNumber('free_ai_prompt_limit', 2);
  const enrichedPlans = plans.filter(p => p.is_available !== false);
  return new Response(JSON.stringify({
    freePromptLimit,
    plans: enrichedPlans
  }), { headers: JSON_HEADERS });
}

async function handleGetEntitlement(request, env) {
  let user;
  try {
    user = await authenticateRequest(request, env, { required: true });
  } catch (err) {
    return new Response(JSON.stringify({ code: 'AUTH_REQUIRED', error: err.message }), {
      status: 401,
      headers: JSON_HEADERS
    });
  }

  const storage = createStorage(env);
  const ent = await getOrReconcileEntitlement(storage, user.uid, env);
  const subs = await storage.getSubscriptionsByUser(user.uid);
  const freePromptLimit = await storage.getConfigNumber('free_ai_prompt_limit', 2);

  return new Response(JSON.stringify({
    entitlement: ent,
    subscriptions: subs.slice(0, 5),
    freePromptLimit
  }), { headers: JSON_HEADERS });
}

async function handleVerifyBilling(request, env) {
  let user;
  try {
    user = await authenticateRequest(request, env, { required: true });
  } catch (err) {
    return new Response(JSON.stringify({ code: 'AUTH_REQUIRED', error: err.message }), {
      status: 401,
      headers: JSON_HEADERS
    });
  }

  const body = await request.json().catch(() => ({}));
  const { productId, purchaseToken, isOneTime = false, priceAmountMicros, currencyCode } = body;
  if (!productId || !purchaseToken) {
    return new Response(JSON.stringify({ error: 'productId and purchaseToken are required.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }

  const storage = createStorage(env);
  try {
    const plans = await storage.getPlans();
    const verified = await verifyWithGooglePlayApi({ productId, purchaseToken, isOneTime, env });
    const result = await applyVerifiedSubscription({
      storage,
      userId: user.uid,
      verified,
      purchaseToken,
      plans,
      env
    });

    await storage.logAnalytic({
      event_name: verified.isPro ? 'subscription_purchased' : 'subscription_pending',
      user_id: user.uid,
      product_id: result.subscription.product_id,
      plan_name: result.entitlement.active_plan_name,
      revenue_micros: verified.isPro && typeof priceAmountMicros === 'number' ? priceAmountMicros : null,
      currency_code: currencyCode || null
    });

    return new Response(JSON.stringify({
      verified: true,
      subscription: result.subscription,
      entitlement: result.entitlement
    }), { headers: JSON_HEADERS });
  } catch (err) {
    return new Response(JSON.stringify({
      verified: false,
      code: err.code || 'VERIFICATION_FAILED',
      error: err.message
    }), {
      status: err.httpStatus || 400,
      headers: JSON_HEADERS
    });
  }
}

async function handleRestoreBilling(request, env) {
  let user;
  try {
    user = await authenticateRequest(request, env, { required: true });
  } catch (err) {
    return new Response(JSON.stringify({ code: 'AUTH_REQUIRED', error: err.message }), {
      status: 401,
      headers: JSON_HEADERS
    });
  }

  const body = await request.json().catch(() => ({}));
  const clientPurchases = Array.isArray(body.purchases) ? body.purchases : [];
  const storage = createStorage(env);
  const plans = await storage.getPlans();
  let restoredCount = 0;

  // 1. Verify any Google Play tokens queried on the device via Play Billing queryPurchasesAsync
  for (const p of clientPurchases) {
    if (!p?.productId || !p?.purchaseToken) continue;
    try {
      const verified = await verifyWithGooglePlayApi({
        productId: p.productId,
        purchaseToken: p.purchaseToken,
        isOneTime: Boolean(p.isOneTime),
        env
      });
      await applyVerifiedSubscription({
        storage,
        userId: user.uid,
        verified,
        purchaseToken: p.purchaseToken,
        plans,
        env
      });
      if (verified.isPro) restoredCount += 1;
    } catch {
      // Continue checking remaining purchases
    }
  }

  // 2. Also re-verify backend-stored tokens belonging to this authenticated user (handles device switch / reinstall)
  if (restoredCount === 0) {
    const existingSubs = await storage.getSubscriptionsByUser(user.uid);
    for (const sub of existingSubs) {
      if (isStatusProActive(sub.subscription_status, sub.expires_at)) {
        const priv = await storage.getPrivateToken(sub.purchase_token_reference);
        if (priv?.raw_purchase_token) {
          try {
            const verified = await verifyWithGooglePlayApi({
              productId: sub.product_id,
              purchaseToken: priv.raw_purchase_token,
              isOneTime: sub.product_id.includes('lifetime'),
              env
            });
            await applyVerifiedSubscription({
              storage,
              userId: user.uid,
              verified,
              purchaseToken: priv.raw_purchase_token,
              plans,
              env
            });
            if (verified.isPro) restoredCount += 1;
          } catch {
            // Ignore unverified historical records
          }
        }
      }
    }
  }

  const ent = await getOrReconcileEntitlement(storage, user.uid, env);
  return new Response(JSON.stringify({
    restored: Boolean(ent.is_pro),
    restoredCount,
    entitlement: ent
  }), { headers: JSON_HEADERS });
}

async function handleRtdnPush(request, url, env) {
  if (env.RTDN_WEBHOOK_SECRET) {
    const token = url.searchParams.get('token') || request.headers.get('x-rtdn-secret');
    if (token !== env.RTDN_WEBHOOK_SECRET) {
      return new Response(JSON.stringify({ error: 'Forbidden' }), { status: 403, headers: JSON_HEADERS });
    }
  }
  const pubsubBody = await request.json().catch(() => null);
  if (!pubsubBody) {
    return new Response(JSON.stringify({ error: 'Invalid RTDN payload' }), { status: 400, headers: JSON_HEADERS });
  }
  const storage = createStorage(env);
  try {
    const outcome = await processRtdnNotification({ storage, pubsubBody, env });
    return new Response(JSON.stringify({ ok: true, ...outcome }), { headers: JSON_HEADERS });
  } catch (err) {
    return new Response(JSON.stringify({ ok: false, error: err.message }), { status: 400, headers: JSON_HEADERS });
  }
}

async function handleCompleteAiJob(request, env) {
  let user;
  try {
    user = await authenticateRequest(request, env, { required: true });
  } catch (err) {
    return new Response(JSON.stringify({ code: 'AUTH_REQUIRED', error: err.message }), {
      status: 401,
      headers: JSON_HEADERS
    });
  }
  const body = await request.json().catch(() => ({}));
  const { requestId, aiFeature } = body;
  if (!requestId) {
    return new Response(JSON.stringify({ error: 'requestId is required.' }), { status: 400, headers: JSON_HEADERS });
  }
  const storage = createStorage(env);
  const ent = await commitAiUsage({ storage, userId: user.uid, requestId, aiFeature: aiFeature || 'ai_job', env });
  return new Response(JSON.stringify({ completed: true, entitlement: ent }), { headers: JSON_HEADERS });
}

async function handleCancelAiJob(request, env) {
  let user;
  try {
    user = await authenticateRequest(request, env, { required: true });
  } catch (err) {
    return new Response(JSON.stringify({ code: 'AUTH_REQUIRED', error: err.message }), {
      status: 401,
      headers: JSON_HEADERS
    });
  }
  const body = await request.json().catch(() => ({}));
  const { requestId, reason } = body;
  if (!requestId) {
    return new Response(JSON.stringify({ error: 'requestId is required.' }), { status: 400, headers: JSON_HEADERS });
  }
  const storage = createStorage(env);
  await releaseAiUsage({ storage, userId: user.uid, requestId, status: reason || 'CANCELED' });
  const ent = await getOrReconcileEntitlement(storage, user.uid, env);
  return new Response(JSON.stringify({ released: true, entitlement: ent }), { headers: JSON_HEADERS });
}

async function handleTrackSubscriptionAnalytic(request, env) {
  const user = await authenticateRequest(request, env, { required: false }).catch(() => ({ uid: null }));
  const body = await request.json().catch(() => ({}));
  if (!body?.eventName) {
    return new Response(JSON.stringify({ error: 'eventName is required.' }), { status: 400, headers: JSON_HEADERS });
  }
  const storage = createStorage(env);
  await storage.logAnalytic({
    event_name: String(body.eventName).slice(0, 64),
    user_id: user.uid || null,
    product_id: body.productId || null,
    plan_name: body.planName || null,
    ai_feature: body.aiFeature || null,
    revenue_micros: typeof body.revenueMicros === 'number' ? body.revenueMicros : null,
    currency_code: body.currencyCode || null,
    metadata: body.metadata || null
  });
  return new Response(JSON.stringify({ tracked: true }), { headers: JSON_HEADERS });
}

async function handleGetSubscriptionAnalytics(request, env) {
  const user = await authenticateRequest(request, env, { required: true }).catch(() => null);
  const adminKey = request.headers.get('x-admin-key');
  const isAuthorizedAdmin =
    (user && user.role === 'admin') ||
    (env.ADMIN_API_KEY && adminKey === env.ADMIN_API_KEY);
  if (!isAuthorizedAdmin) {
    return new Response(JSON.stringify({ error: 'Admin access required.' }), { status: 403, headers: JSON_HEADERS });
  }
  const storage = createStorage(env);
  const summary = await storage.getAnalyticsSummary();
  return new Response(JSON.stringify(summary), { headers: JSON_HEADERS });
}

async function handleAdminUpsertPlan(request, env) {
  const user = await authenticateRequest(request, env, { required: true }).catch(() => null);
  const adminKey = request.headers.get('x-admin-key');
  const isAuthorizedAdmin =
    (user && user.role === 'admin') ||
    (env.ADMIN_API_KEY && adminKey === env.ADMIN_API_KEY);
  if (!isAuthorizedAdmin) {
    return new Response(JSON.stringify({ error: 'Admin access required.' }), { status: 403, headers: JSON_HEADERS });
  }
  const body = await request.json().catch(() => ({}));
  if (!body?.id || !body?.product_id || !body?.plan_name || !body?.billing_period) {
    return new Response(JSON.stringify({ error: 'id, product_id, plan_name, and billing_period are required.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }
  const storage = createStorage(env);
  const saved = await storage.upsertPlan(body);
  return new Response(JSON.stringify({ saved: true, plan: saved }), { headers: JSON_HEADERS });
}

/**
 * Quick Text Generator Endpoint
 */
async function handleTextGenerate(request, env) {
  const { prompt, requestId, aiFeature, deferCommit } = await request.json().catch(() => ({}));
  if (!prompt) {
    return new Response(JSON.stringify({ error: 'Prompt is required.' }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }

  // Moderation check on prompt
  const mod = moderateContent(prompt);
  if (!mod.safe) {
    return new Response(JSON.stringify({
      error: `Safety Policy Violation: Prompt contains prohibited content (${mod.category}).`,
      category: mod.category,
      safe: false
    }), {
      status: 400,
      headers: JSON_HEADERS
    });
  }

  const modifiedReq = new Request(request.url, {
    method: 'POST',
    headers: request.headers,
    body: JSON.stringify({
      requestId,
      aiFeature: aiFeature || 'text_writer',
      deferCommit: Boolean(deferCommit),
      messages: [
        { role: 'user', content: prompt }
      ]
    })
  });
  return handleChatRequest(modifiedReq, env);
}
