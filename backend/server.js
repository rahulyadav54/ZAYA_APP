require('dotenv').config();
const express = require('express');
const admin = require('firebase-admin');
const axios = require('axios');
const cors = require('cors');
const fs = require('fs');
const path = require('path');
const PptxGenJS = require('pptxgenjs');
const {
    DEFAULT_NEMOTRON_MODEL,
    AVAILABLE_MODELS,
    chatCompletion,
    streamCompletion,
    mapErrorToUserMessage
} = require('./aiGateway');

// ─── Initialize Firebase Admin (Optional for local dev) ───
let db = null;
try {
  const serviceAccount = require("./serviceAccountKey.json");
  admin.initializeApp({
    credential: admin.credential.cert(serviceAccount),
    databaseURL: "https://techeagle-5f574-default-rtdb.asia-southeast1.firebasedatabase.app"
  });
  db = admin.firestore();
  console.log("[Firebase] Admin initialized successfully with Firestore.");
} catch (err) {
  console.warn("[Firebase] Admin not initialized (serviceAccountKey.json missing). Running in local mode with memory rate limiter.");
}

const app = express();
app.use(express.json({ limit: '10mb' }));
app.use(cors());

// Serve Events Hub Organizer Web Portal
app.use('/events-admin', express.static(path.join(__dirname, '../events-admin')));

// In-memory rate limiting fallback & entitlement stores
const memoryUserLimits = new Map();
const crypto = require('crypto');
const memoryEntitlements = new Map();
const memoryUsageLedger = new Map();
const memorySubscriptions = new Map();

const FREE_PROMPT_LIMIT = Number(process.env.FREE_AI_PROMPT_LIMIT) || 2;

function isEntitlementProActive(ent, now = Date.now()) {
  if (!ent) return false;
  if (ent.subscription_tier === 'PRO_ACTIVE' || ent.subscription_tier === 'PRO_IN_GRACE_PERIOD') {
    return ent.entitlement_expiry == null || ent.entitlement_expiry > now;
  }
  if (ent.subscription_tier === 'PRO_CANCELED_BUT_ACTIVE') {
    return ent.entitlement_expiry != null && ent.entitlement_expiry > now;
  }
  return false;
}

async function getAuthoritativeEntitlement(userId) {
  const now = Date.now();
  let ent = null;
  if (db) {
    const doc = await db.collection('user_entitlements').doc(userId).get();
    ent = doc.exists ? doc.data() : null;
  } else {
    ent = memoryEntitlements.get(userId) || null;
  }
  if (!ent) {
    ent = {
      user_id: userId,
      subscription_tier: 'FREE',
      ai_prompt_limit: FREE_PROMPT_LIMIT,
      ai_prompt_usage: 0,
      is_pro: false,
      active_product_id: null,
      active_plan_name: null,
      auto_renew_enabled: false,
      entitlement_expiry: null,
      updated_at: now
    };
    if (db) await db.collection('user_entitlements').doc(userId).set(ent, { merge: true });
    else memoryEntitlements.set(userId, ent);
    return ent;
  }
  if (ent.is_pro && ent.entitlement_expiry != null && ent.entitlement_expiry <= now) {
    ent.subscription_tier = 'PRO_EXPIRED';
    ent.is_pro = false;
    ent.auto_renew_enabled = false;
    ent.updated_at = now;
    if (db) await db.collection('user_entitlements').doc(userId).set(ent, { merge: true });
    else memoryEntitlements.set(userId, ent);
  }
  return ent;
}

// ─── MIDDLEWARE: AUTH & RATE LIMITING ───
const authenticateAndRateLimit = async (req, res, next) => {
  const authHeader = req.headers.authorization;
  let userId = null;

  if (authHeader && authHeader.startsWith('Bearer ')) {
    const idToken = authHeader.split('Bearer ')[1];
    if (db && admin.apps.length > 0) {
      try {
        const decodedToken = await admin.auth().verifyIdToken(idToken);
        userId = decodedToken.uid;
        req.userRole = decodedToken.role || 'user';
      } catch (authErr) {
        return res.status(401).json({ code: 'AUTH_REQUIRED', error: 'Invalid or expired authentication token.' });
      }
    }
  }

  if (!userId && process.env.ALLOW_DEV_USER_HEADER === 'true') {
    userId = req.headers['x-user-id'] || null;
  }
  if (!userId) {
    return res.status(401).json({ code: 'AUTH_REQUIRED', error: 'Authentication required.' });
  }

  req.userId = userId;
  const now = Date.now();
  const oneDay = 24 * 60 * 60 * 1000;

  try {
    // 1. Authoritative Entitlement Gate
    const ent = await getAuthoritativeEntitlement(userId);
    const requestId = req.body?.requestId || req.headers['x-request-id'] || `${now}-${crypto.randomBytes(4).toString('hex')}`;
    const aiFeature = req.body?.aiFeature || req.headers['x-ai-feature'] || 'ai_chat';
    req.aiRequestId = requestId;
    req.aiFeature = aiFeature;

    const usageKey = `${userId}_${requestId}`;
    const existingUsage = db
      ? (await db.collection('ai_usage').doc(usageKey).get()).data()
      : memoryUsageLedger.get(usageKey);

    if (!isEntitlementProActive(ent, now) && (!existingUsage || existingUsage.usage_status !== 'COMPLETED')) {
      if ((ent.ai_prompt_usage || 0) >= (ent.ai_prompt_limit || FREE_PROMPT_LIMIT)) {
        return res.status(402).json({
          code: 'UPGRADE_REQUIRED',
          error: "You've used your 2 free AI prompts. Upgrade to AI ZAYA Pro to continue using all your favorite AI tools.",
          entitlement: ent
        });
      }
    }

    // 2. Fair-use / Burst Rate Limiter
    let limitRecord = memoryUserLimits.get(userId);
    if (!limitRecord || now - limitRecord.lastReset > oneDay) {
      limitRecord = { count: 0, lastReset: now };
    }
    const dailyLimit = isEntitlementProActive(ent, now) ? (Number(process.env.PRO_FAIR_USE_DAILY) || 500) : (Number(process.env.RATE_LIMIT_DAILY) || 80);
    if (limitRecord.count >= dailyLimit) {
      return res.status(429).json({
        error: `Daily AI request limit reached (${dailyLimit}/day). Please try again tomorrow.`
      });
    }
    limitRecord.count += 1;
    memoryUserLimits.set(userId, limitRecord);
    next();
  } catch (rateErr) {
    console.error('[Entitlement Error]:', rateErr.message);
    res.status(500).json({ error: 'Unable to validate user entitlement.' });
  }
};

async function recordSuccessfulAiUsage(req) {
  if (!req.userId || !req.aiRequestId) return null;
  const now = Date.now();
  const usageKey = `${req.userId}_${req.aiRequestId}`;
  const existing = db
    ? (await db.collection('ai_usage').doc(usageKey).get()).data()
    : memoryUsageLedger.get(usageKey);
  if (existing && existing.usage_status === 'COMPLETED') {
    return await getAuthoritativeEntitlement(req.userId);
  }
  const usageRec = {
    id: usageKey,
    user_id: req.userId,
    request_id: req.aiRequestId,
    ai_feature: req.aiFeature || 'ai_chat',
    usage_status: 'COMPLETED',
    created_at: now,
    completed_at: now
  };
  if (db) await db.collection('ai_usage').doc(usageKey).set(usageRec);
  else memoryUsageLedger.set(usageKey, usageRec);

  const ent = await getAuthoritativeEntitlement(req.userId);
  if (!isEntitlementProActive(ent, now)) {
    ent.ai_prompt_usage = Number(ent.ai_prompt_usage || 0) + 1;
    ent.updated_at = now;
    if (db) await db.collection('user_entitlements').doc(req.userId).set(ent, { merge: true });
    else memoryEntitlements.set(req.userId, ent);
  }
  return ent;
}

// Auth-only middleware (for reading entitlements without consuming AI quota)
const authenticateOnly = async (req, res, next) => {
  const authHeader = req.headers.authorization;
  let userId = null;
  if (authHeader && authHeader.startsWith('Bearer ')) {
    const idToken = authHeader.split('Bearer ')[1];
    if (db && admin.apps.length > 0) {
      try {
        const decodedToken = await admin.auth().verifyIdToken(idToken);
        userId = decodedToken.uid;
        req.userRole = decodedToken.role || 'user';
      } catch {
        return res.status(401).json({ code: 'AUTH_REQUIRED', error: 'Invalid or expired authentication token.' });
      }
    }
  }
  if (!userId && process.env.ALLOW_DEV_USER_HEADER === 'true') {
    userId = req.headers['x-user-id'] || null;
  }
  if (!userId) {
    return res.status(401).json({ code: 'AUTH_REQUIRED', error: 'Authentication required.' });
  }
  req.userId = userId;
  next();
};

// ─── SUBSCRIPTION & ENTITLEMENT ROUTES (EXPRESS) ───
app.get('/api/entitlement', authenticateOnly, async (req, res) => {
  const ent = await getAuthoritativeEntitlement(req.userId);
  res.json({ entitlement: ent, freePromptLimit: FREE_PROMPT_LIMIT });
});

app.get('/api/billing/plans', (req, res) => {
  res.json({
    freePromptLimit: FREE_PROMPT_LIMIT,
    plans: [
      { id: 'monthly_pro', product_id: 'zaya_pro_monthly', base_plan_id: 'monthly-base', plan_name: 'Monthly Pro', billing_period: 'MONTHLY', is_available: true },
      { id: 'yearly_pro', product_id: 'zaya_pro_yearly', base_plan_id: 'yearly-base', plan_name: 'Yearly Pro', billing_period: 'YEARLY', is_available: true, trial_eligible: true }
    ]
  });
});

// ─── HEALTH & METRICS ENDPOINT ───
app.get('/api/health', (req, res) => {
  const hasOpenRouter = Boolean(process.env.OPENROUTER_API_KEY && process.env.OPENROUTER_API_KEY !== 'your_openrouter_api_key_here');
  const hasGroq = Boolean(process.env.GROQ_API_KEY && process.env.GROQ_API_KEY !== 'your_groq_api_key_here');
  const hasGemini = Boolean(process.env.GEMINI_API_KEY && process.env.GEMINI_API_KEY !== 'YOUR_PRIMARY_GEMINI_KEY');

  res.json({
    status: 'ok',
    version: '2.0.0',
    primaryModel: DEFAULT_NEMOTRON_MODEL,
    providers: {
      openrouter: hasOpenRouter ? 'configured' : 'missing_key',
      groq_fallback: hasGroq ? 'configured' : 'disabled',
      gemini_fallback: hasGemini ? 'configured' : 'disabled'
    },
    uptime: Math.floor(process.uptime()),
    timestamp: new Date().toISOString()
  });
});

// ─── AVAILABLE MODELS ENDPOINT ───
app.get('/api/models', (req, res) => {
  res.json({
    primary: DEFAULT_NEMOTRON_MODEL,
    models: AVAILABLE_MODELS
  });
});

// ─── CHAT STREAMING ENDPOINT (SSE) ───
app.post('/api/chat/stream', authenticateAndRateLimit, async (req, res) => {
  const { messages, message, model, temperature, max_tokens } = req.body;

  let conversationMessages = messages;
  if (!conversationMessages && message) {
    conversationMessages = [{ role: 'user', content: String(message) }];
  }

  if (!conversationMessages || !Array.isArray(conversationMessages) || conversationMessages.length === 0) {
    return res.status(400).json({ error: 'Request body must include a valid messages array.' });
  }

  await streamCompletion({
    messages: conversationMessages,
    model: model || DEFAULT_NEMOTRON_MODEL,
    temperature: temperature ?? 0.7,
    max_tokens: max_tokens ?? 4096,
    res,
    clientReq: req
  });
});

// ─── CHAT NON-STREAMING ENDPOINT ───
app.post('/api/chat', authenticateAndRateLimit, async (req, res) => {
  const { message, messages, model, temperature, max_tokens } = req.body;

  let conversationMessages = messages;
  if (!conversationMessages && message) {
    conversationMessages = [{ role: 'user', content: String(message) }];
  }

  if (!conversationMessages || !Array.isArray(conversationMessages) || conversationMessages.length === 0) {
    return res.status(400).json({ error: 'Request body must include a valid messages array or message string.' });
  }

  try {
    const result = await chatCompletion({
      messages: conversationMessages,
      model: model || DEFAULT_NEMOTRON_MODEL,
      temperature: temperature ?? 0.7,
      max_tokens: max_tokens ?? 4096
    });
    const updatedEnt = await recordSuccessfulAiUsage(req);

    res.json({
      response: result.response,
      model: result.model,
      provider: result.provider,
      usage: result.usage,
      entitlement: updatedEnt
    });
  } catch (error) {
    console.error('[API /api/chat Error]:', error.message);
    const userMessage = mapErrorToUserMessage(error, 'OpenRouter');
    res.status(error.response?.status || 500).json({ error: userMessage });
  }
});

// ─── SPECIALIZED AI GENERATION ENDPOINTS ───
app.post('/api/text-generate', authenticateAndRateLimit, async (req, res) => {
  const { prompt } = req.body;
  if (!prompt) return res.status(400).json({ error: 'Prompt is required.' });

  try {
    const result = await chatCompletion({
      messages: [
        { role: 'system', content: 'You are an expert professional writer. Produce high-quality, formatted text.' },
        { role: 'user', content: prompt }
      ]
    });
    const updatedEnt = await recordSuccessfulAiUsage(req);
    res.json({ text: result.response, entitlement: updatedEnt });
  } catch (error) {
    res.status(500).json({ error: error.message });
  }
});

app.post('/api/code-generate', authenticateAndRateLimit, async (req, res) => {
  const { prompt } = req.body;
  if (!prompt) return res.status(400).json({ error: 'Prompt is required.' });

  try {
    const result = await chatCompletion({
      messages: [
        { role: 'system', content: 'You are an elite software architect and programmer. Output production-ready, clean code using markdown code blocks with language tags. Keep explanations minimal and clear.' },
        { role: 'user', content: `Generate code for: ${prompt}` }
      ]
    });
    const updatedEnt = await recordSuccessfulAiUsage(req);
    res.json({ code: result.response, entitlement: updatedEnt });
  } catch (error) {
    res.status(500).json({ error: error.message });
  }
});

app.post('/api/quiz-generate', authenticateAndRateLimit, async (req, res) => {
  const { topic } = req.body;
  if (!topic) return res.status(400).json({ error: 'Topic is required.' });

  try {
    const result = await chatCompletion({
      messages: [
        { role: 'system', content: 'Create an engaging 5-question multiple choice quiz with questions, options (A, B, C, D), and answers with brief explanations.' },
        { role: 'user', content: `Create a quiz about: ${topic}` }
      ]
    });
    const updatedEnt = await recordSuccessfulAiUsage(req);
    res.json({ quiz: result.response, entitlement: updatedEnt });
  } catch (error) {
    res.status(500).json({ error: error.message });
  }
});

app.post('/api/image-generate', authenticateAndRateLimit, async (req, res) => {
  const { prompt } = req.body;
  res.json({ imageUrl: `https://image.pollinations.ai/prompt/${encodeURIComponent(prompt || 'learning companion')}?width=512&height=512&nologo=true` });
});

// ─── PPT GENERATION ENDPOINTS (PRESERVED) ───
const pptOutputDir = path.join(__dirname, 'generated_ppts');
if (!fs.existsSync(pptOutputDir)) {
  fs.mkdirSync(pptOutputDir, { recursive: true });
}

app.use('/downloads', express.static(pptOutputDir));

app.post('/api/ppt-generate', authenticateAndRateLimit, async (req, res) => {
  const { topic } = req.body;
  if (!topic) {
    return res.status(400).json({ error: "Topic is required." });
  }

  try {
    const aiPrompt = `Create a professional PowerPoint presentation outline about: "${topic}".
Return ONLY a valid JSON array of slide objects. No markdown, no explanation, no code fences.
Each object must have: "title" (string) and "bullets" (array of strings, 3-5 items each).
Include 8-12 slides: a title slide, content slides, and a Thank You slide.
Example: [{"title":"Introduction","bullets":["Point 1","Point 2","Point 3"]}]`;

    const aiResult = await chatCompletion({
      messages: [{ role: 'user', content: aiPrompt }],
      temperature: 0.5
    });

    let slides;
    try {
      const jsonMatch = aiResult.response.match(/\[[\s\S]*\]/);
      slides = jsonMatch ? JSON.parse(jsonMatch[0]) : JSON.parse(aiResult.response);
    } catch {
      slides = [
        { title: topic, bullets: ["AI-Generated Presentation by AI ZAYA"] },
        { title: "Overview", bullets: ["Generated with NVIDIA Nemotron 3 Ultra", `Topic: ${topic}`] },
        { title: "Key Highlights", bullets: ["Modern content analysis", "Comprehensive coverage", "Actionable insights"] },
        { title: "Thank You", bullets: ["Questions & Discussion"] }
      ];
    }

    const pptx = new PptxGenJS();
    pptx.author = 'AI ZAYA';
    pptx.title = topic;
    pptx.layout = 'LAYOUT_WIDE';

    slides.forEach((slideData, idx) => {
      const slide = pptx.addSlide();
      slide.addText(slideData.title || `Slide ${idx + 1}`, {
        x: 0.8, y: 0.5, w: 11.5, h: 1.0,
        fontSize: 28, bold: true, color: '0D1B2A'
      });
      if (slideData.bullets && slideData.bullets.length > 0) {
        const bulletText = slideData.bullets.map(b => ({
          text: b,
          options: { fontSize: 16, color: '333333', bullet: true, breakLine: true }
        }));
        slide.addText(bulletText, { x: 1.0, y: 1.8, w: 11.0, h: 4.8 });
      }
    });

    const timestamp = Date.now();
    const fileName = `presentation_${timestamp}.pptx`;
    const filePath = path.join(pptOutputDir, fileName);
    await pptx.writeFile({ fileName: filePath });

    const updatedEnt = await recordSuccessfulAiUsage(req);
    const baseUrl = `${req.protocol}://${req.get('host')}`;
    res.json({ fileUrl: `${baseUrl}/downloads/${fileName}`, fileName, entitlement: updatedEnt });
  } catch (error) {
    console.error("PPT generation error:", error);
    res.status(500).json({ error: "Failed to generate presentation: " + error.message });
  }
});

app.post('/api/ppt-create', async (req, res) => {
  const { topic, slides } = req.body;
  if (!topic || !slides || !Array.isArray(slides) || slides.length === 0) {
    return res.status(400).json({ error: "Topic and slides array are required." });
  }

  try {
    const pptx = new PptxGenJS();
    pptx.author = 'AI ZAYA';
    pptx.title = topic;
    pptx.layout = 'LAYOUT_WIDE';

    const COLORS = {
      darkNavy: '0D1B2A',
      accentBlue: '2196F3',
      accentCyan: '00BCD4',
      accentGold: 'FFB300',
      white: 'FFFFFF',
      offWhite: 'F8FAFC',
      textDark: '212121',
      mediumGray: '607080'
    };

    slides.forEach((slideData, index) => {
      const slide = pptx.addSlide();
      const sTitle = (slideData.title || '').trim();
      const sBullets = (slideData.bullets || []).map(b => (b || '').trim()).filter(b => b.length > 0);
      const isFirst = index === 0;

      if (isFirst) {
        slide.background = { fill: COLORS.darkNavy };
        slide.addText(sTitle || topic, {
          x: 1.0, y: 2.0, w: 11.3, h: 2.0,
          fontSize: 38, bold: true, color: COLORS.white,
          align: 'center'
        });
        if (sBullets.length > 0) {
          slide.addText(sBullets.join(' | '), {
            x: 1.5, y: 4.2, w: 10.3, h: 1.0,
            fontSize: 18, color: COLORS.accentCyan,
            align: 'center', italic: true
          });
        }
      } else {
        slide.background = { fill: COLORS.offWhite };
        slide.addText(sTitle, {
          x: 0.8, y: 0.3, w: 11.0, h: 0.8,
          fontSize: 26, bold: true, color: COLORS.darkNavy
        });
        if (sBullets.length > 0) {
          const bulletRows = sBullets.map(b => ({
            text: b,
            options: { fontSize: 16, color: COLORS.textDark, bullet: true, breakLine: true }
          }));
          slide.addText(bulletRows, { x: 1.0, y: 1.5, w: 11.0, h: 5.0 });
        }
      }
    });

    const timestamp = Date.now();
    const fileName = `presentation_${timestamp}.pptx`;
    const filePath = path.join(pptOutputDir, fileName);
    await pptx.writeFile({ fileName: filePath });

    const updatedEnt = await recordSuccessfulAiUsage(req);
    const baseUrl = `${req.protocol}://${req.get('host')}`;
    res.json({ fileUrl: `${baseUrl}/downloads/${fileName}`, fileName, entitlement: updatedEnt });
  } catch (error) {
    console.error("PPT create error:", error);
    res.status(500).json({ error: "Failed to create presentation: " + error.message });
  }
});

// ─── START SERVER ───
const PORT = process.env.PORT || 3000;
app.listen(PORT, '0.0.0.0', () => {
  const os = require('os');
  const nets = os.networkInterfaces();
  let localIp = 'localhost';
  for (const name of Object.keys(nets)) {
    for (const net of nets[name]) {
      if (net.family === 'IPv4' && !net.internal) {
        localIp = net.address;
        break;
      }
    }
  }
  console.log(`[AI ZAYA Gateway] Running on port ${PORT}`);
  console.log(`[AI ZAYA Gateway] Primary Model: ${DEFAULT_NEMOTRON_MODEL}`);
  console.log(`[AI ZAYA Gateway] Local URL:  http://localhost:${PORT}`);
  console.log(`[AI ZAYA Gateway] Device URL: http://${localIp}:${PORT}`);
});
