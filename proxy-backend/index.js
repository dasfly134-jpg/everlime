
/**
 * Прокси-бэкенд EverLime.
 * Приложение обращается к этому серверу вместо Firebase напрямую.
 * Сервер ходит в Firebase (доступен с VPS) — пользователям VPN не нужен.
 */
import "dotenv/config";
import { randomUUID } from "node:crypto";
import { readFileSync } from "fs";
import express from "express";
import cors from "cors";
import { createServer } from "http";
import { WebSocketServer } from "ws";
import { initializeApp, cert } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getDatabase } from "firebase-admin/database";

const PORT = process.env.PORT || 3000;

// ——— Firebase Admin ———
let db;
try {
  const databaseURL = process.env.FIREBASE_DB_URL;
  if (!databaseURL) throw new Error("FIREBASE_DB_URL не задан в .env");

  let credential;
  if (process.env.GOOGLE_APPLICATION_CREDENTIALS) {
    const keyPath = process.env.GOOGLE_APPLICATION_CREDENTIALS;
    const key = JSON.parse(readFileSync(keyPath, "utf8"));
    credential = cert(key);
  } else if (process.env.FIREBASE_PROJECT_ID && process.env.FIREBASE_CLIENT_EMAIL && process.env.FIREBASE_PRIVATE_KEY) {
    credential = cert({
      projectId: process.env.FIREBASE_PROJECT_ID,
      clientEmail: process.env.FIREBASE_CLIENT_EMAIL,
      privateKey: process.env.FIREBASE_PRIVATE_KEY.replace(/\\n/g, "\n"),
    });
  } else {
    throw new Error("Задайте GOOGLE_APPLICATION_CREDENTIALS (путь к JSON) или FIREBASE_PROJECT_ID + FIREBASE_CLIENT_EMAIL + FIREBASE_PRIVATE_KEY в .env");
  }

  initializeApp({ credential, databaseURL });
  db = getDatabase();
} catch (e) {
  console.error("Firebase init error:", e.message);
  process.exit(1);
}

const ref = (path) => (path ? db.ref(path) : db.ref());

/** Числовой баланс Emerald из RTDB (число, строка или legacy-объект). */
function readEmeraldBalance(val) {
  if (typeof val === "number" && Number.isFinite(val)) return Math.trunc(val);
  if (typeof val === "string") {
    const n = parseInt(String(val).trim(), 10);
    return Number.isFinite(n) ? n : 0;
  }
  if (val && typeof val === "object") {
    if (typeof val.balance === "number" && Number.isFinite(val.balance)) return Math.trunc(val.balance);
  }
  return 0;
}

/** Чтение из RTDB не должно висеть без ответа (иначе curl и приложение «молчат»). */
const DB_READ_TIMEOUT_MS = Math.min(
  Math.max(Number(process.env.DB_READ_TIMEOUT_MS || 20000), 3000),
  120000
);

function withDbReadTimeout(promise, label) {
  return Promise.race([
    promise,
    new Promise((_, reject) =>
      setTimeout(
        () =>
          reject(
            new Error(
              `Firebase read timeout (${DB_READ_TIMEOUT_MS}ms) for ${label}. Проверьте FIREBASE_DB_URL, serviceAccountKey.json и доступ VPS к firebasedatabase.app / Google`
            )
          ),
        DB_READ_TIMEOUT_MS
      )
    ),
  ]);
}

// ——— Express ———
const app = express();

// Stripe webhook: нужно сырое тело для проверки подписи (до express.json)
app.post("/emeralds/stripe/webhook", express.raw({ type: "application/json" }), async (req, res) => {
  const whSecret = process.env.STRIPE_WEBHOOK_SECRET;
  const stripeKey = process.env.STRIPE_SECRET_KEY;
  if (!whSecret || !stripeKey) {
    return res.status(503).send("Stripe not configured");
  }
  const sig = req.headers["stripe-signature"];
  try {
    const Stripe = (await import("stripe")).default;
    const stripe = new Stripe(stripeKey);
    const event = stripe.webhooks.constructEvent(req.body, sig, whSecret);
    if (event.type === "checkout.session.completed") {
      const session = event.data.object;
      const uid = session.metadata?.uid;
      const emeralds = parseInt(session.metadata?.emeralds || "0", 10);
      const sid = session.id;
      if (uid && emeralds > 0 && sid) {
        const dedupRef = ref(`stripeProcessed/${sid}`);
        const snap = await dedupRef.once("value");
        if (snap.val() == null) {
          await dedupRef.set(true);
          await ref(`emeralds/${uid}`).transaction((v) => {
            const c = readEmeraldBalance(v);
            return c + emeralds;
          });
        }
      }
    }
    res.json({ received: true });
  } catch (err) {
    console.error("Stripe webhook", err);
    res.status(400).send(`Webhook Error: ${err.message}`);
  }
});

app.use(cors());
app.use(express.json({ limit: "50mb" }));

// Проверка работы сервера
app.get("/health", (req, res) => res.json({ ok: true, service: "everlime-proxy" }));

const SUPABASE_URL = (process.env.SUPABASE_URL || "").replace(/\/+$/, "");
const SUPABASE_ANON_KEY = process.env.SUPABASE_ANON_KEY || "";
const SUPABASE_SERVICE_ROLE_KEY = process.env.SUPABASE_SERVICE_ROLE_KEY || "";

// Опциональная проверка секрета (заголовок X-Api-Secret); trim — чтобы не ломалось из‑за пробелов в .env / gradle
const API_SECRET = (process.env.API_SECRET || "").trim();
const checkSecret = (req, res, next) => {
  if (!API_SECRET) return next();
  const secret = String(req.get("X-Api-Secret") || "").trim();
  if (secret !== API_SECRET) {
    return res.status(401).json({ error: "Invalid API secret" });
  }
  next();
};

/**
 * POST /auth/firebase-custom-token
 * Body: { uid } — UID как в Realtime Database (users/<uid>).
 * Клиент вызывает signInWithCustomToken, чтобы auth.uid совпадал с EverLime SessionManager.
 */
app.post("/auth/firebase-custom-token", checkSecret, async (req, res) => {
  const rawUid = req.body?.uid;
  const uid =
    typeof rawUid === "string" && rawUid.replace(/[^a-zA-Z0-9_-]/g, "") === rawUid && rawUid.length > 0
      ? rawUid
      : null;
  if (!uid) {
    return res.status(400).json({ error: "invalid_uid" });
  }
  try {
    const userSnap = await ref(`users/${uid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user_not_found" });
    }
    const token = await getAuth().createCustomToken(uid);
    res.json({ token });
  } catch (e) {
    console.error("POST /auth/firebase-custom-token", e);
    res.status(500).json({ error: e.message || String(e) });
  }
});

// ——— RTDB query helper (for login/search flows) ———
// Some client screens rely on Firebase SDK queries (orderByChild/equalTo, etc.).
// In blocked regions the SDK can't reach RTDB, so we proxy those queries through Admin SDK.
const ALLOWED_QUERY_PATH = /^(users|verification_codes|usernames_lookup)(\/.*)?$/;

function buildQuery(r, q) {
  if (q.orderByChild) {
    q = q.orderByChild(String(r.orderByChild));
  }
  if (r.equalTo !== undefined && r.equalTo !== null && r.equalTo !== "") {
    q = q.equalTo(r.equalTo);
  }
  if (r.startAt !== undefined && r.startAt !== null && r.startAt !== "") {
    q = q.startAt(r.startAt);
  }
  if (r.endAt !== undefined && r.endAt !== null && r.endAt !== "") {
    q = q.endAt(r.endAt);
  }
  if (r.limitToFirst !== undefined && r.limitToFirst !== null && r.limitToFirst !== "") {
    q = q.limitToFirst(Number(r.limitToFirst));
  }
  if (r.limitToLast !== undefined && r.limitToLast !== null && r.limitToLast !== "") {
    q = q.limitToLast(Number(r.limitToLast));
  }
  return q;
}

/**
 * POST /rtdb/query
 * Body:
 *   path: string (allowed: users, verification_codes, usernames_lookup)
 *   orderByChild?: string
 *   equalTo?: string|number|boolean
 *   startAt?: string|number
 *   endAt?: string|number
 *   limitToFirst?: number
 *   limitToLast?: number
 *
 * Returns: { value: any }
 */
app.post("/rtdb/query", checkSecret, async (req, res) => {
  try {
    const body = req.body || {};
    const path = String(body.path || "").replace(/^\/+/, "");
    if (!path || !ALLOWED_QUERY_PATH.test(path)) {
      return res.status(400).json({ error: "invalid_path" });
    }
    const baseRef = ref(path);
    const query = buildQuery(body, baseRef);
    const snap = await withDbReadTimeout(query.once("value"), `query:${path}`);
    res.json({ value: snap.val() });
  } catch (e) {
    console.error("POST /rtdb/query", e);
    res.status(500).json({ error: e.message || String(e) });
  }
});

// ——— Cosmetics: avatar ring colors (server-authoritative) ———
const AVATAR_RING_PRICE = 5;
const AVATAR_RING_CATALOG = [
  { id: "lime", hex: "#75BF3B", name: "Lime" },
  { id: "white", hex: "#FFFFFF", name: "White" },
  { id: "gold", hex: "#F4C430", name: "Gold" },
  { id: "purple", hex: "#8B5CF6", name: "Purple" },
  { id: "blue", hex: "#2481CC", name: "Blue" },
  { id: "red", hex: "#EF5350", name: "Red" },
  { id: "black", hex: "#212121", name: "Black" },
];

/** UID для путей RTDB: без символов, запрещённых в ключах (. # $ [ ] /). */
function normalizeUid(raw) {
  const uid = String(raw || "").trim();
  if (!uid || uid.length > 128) return null;
  if (/[.#$\[\]/]/.test(uid)) return null;
  return uid;
}

function ringById(id) {
  const sid = String(id || "").trim();
  return AVATAR_RING_CATALOG.find((c) => c.id === sid) || null;
}

/** Владение цветом рамки (с миграцией legacy users/.../ownedAvatarRingColors → avatarRingOwnership). */
async function hasAvatarRingColorOwnership(uid, colorId) {
  let snap = await ref(`avatarRingOwnership/${uid}/${colorId}`).once("value");
  if (snap.val() != null) return true;
  const legacy = await ref(`users/${uid}/ownedAvatarRingColors/${colorId}`).once("value");
  if (legacy.val() != null) {
    await ref(`avatarRingOwnership/${uid}/${colorId}`).set(true);
    return true;
  }
  return false;
}

/**
 * Палитра ника = палитре рамки: если цвет уже куплен как рамка, считаем владение цветом ника
 * и при необходимости создаём nicknameColorOwnership (без повторной оплаты).
 */
async function ensureNicknameColorOwnershipFromRing(uid, colorId) {
  const nickRef = ref(`nicknameColorOwnership/${uid}/${colorId}`);
  let n = await nickRef.once("value");
  if (n.val() != null) return true;
  if (await hasAvatarRingColorOwnership(uid, colorId)) {
    await nickRef.set(true);
    return true;
  }
  return false;
}

/** Симметрично: цвет ника куплен — можно применить ту же палитру как рамку. */
async function ensureAvatarRingOwnershipFromNickname(uid, colorId) {
  const ringRef = ref(`avatarRingOwnership/${uid}/${colorId}`);
  let r = await ringRef.once("value");
  if (r.val() != null) return true;
  const n = await ref(`nicknameColorOwnership/${uid}/${colorId}`).once("value");
  if (n.val() != null) {
    await ringRef.set(true);
    return true;
  }
  return false;
}

/** Объединение id цветов: купленные для ника + для рамки + legacy рамки. */
async function collectOwnedPaletteColorIds(uid) {
  const set = new Set();
  const addFrom = (v) => {
    if (v && typeof v === "object") {
      for (const k of Object.keys(v)) {
        if (v[k] === true) set.add(k);
      }
    }
  };
  const [nickSnap, ringSnap, legacyRing] = await Promise.all([
    ref(`nicknameColorOwnership/${uid}`).once("value"),
    ref(`avatarRingOwnership/${uid}`).once("value"),
    ref(`users/${uid}/ownedAvatarRingColors`).once("value"),
  ]);
  addFrom(nickSnap.val());
  addFrom(ringSnap.val());
  addFrom(legacyRing.val());
  return [...set];
}

app.get("/cosmetics/avatar-rings/catalog", checkSecret, async (req, res) => {
  const out = {
    priceEmeralds: AVATAR_RING_PRICE,
    colors: AVATAR_RING_CATALOG,
  };
  const uid = normalizeUid(req.query.uid);
  if (uid) {
    try {
      const [pubSnap, balSnap] = await Promise.all([
        ref(`publicProfile/${uid}`).once("value"),
        ref(`emeralds/${uid}`).once("value"),
      ]);
      const ringSnap = await ref(`avatarRingOwnership/${uid}`).once("value");
      let own = ringSnap.val();
      let ringKeys =
        own && typeof own === "object" ? Object.keys(own).filter((k) => own[k] === true) : [];
      if (ringKeys.length === 0) {
        const legacyAll = await ref(`users/${uid}/ownedAvatarRingColors`).once("value");
        const la = legacyAll.val();
        if (la && typeof la === "object") {
          ringKeys = Object.keys(la).filter((k) => la[k] === true);
          for (const k of ringKeys) {
            await ref(`avatarRingOwnership/${uid}/${k}`).set(true);
          }
        }
      }
      const ownedColorIds = await collectOwnedPaletteColorIds(uid);
      let pub = pubSnap.val() || {};
      if (!pub.avatarRingColorId && !pub.avatarRingColorHex) {
        const legacyUser = await ref(`users/${uid}`).once("value");
        const u = legacyUser.val() || {};
        if (u.avatarRingColorId || u.avatarRingColorHex) {
          pub = {
            avatarRingColorId: u.avatarRingColorId || null,
            avatarRingColorHex: u.avatarRingColorHex || null,
            avatarRingUpdatedAt: u.avatarRingUpdatedAt || Date.now(),
          };
          await ref(`publicProfile/${uid}`).update(pub);
        }
      }
      out.ownedColorIds = ownedColorIds;
      out.activeColorId = pub.avatarRingColorId || null;
      out.activeColorHex = pub.avatarRingColorHex || null;
      out.emeraldBalance = readEmeraldBalance(balSnap.val());
    } catch (e) {
      console.error("GET /cosmetics/avatar-rings/catalog uid enrich", e);
    }
  }
  res.json(out);
});

/**
 * POST /cosmetics/avatar-rings/purchase
 * Body: { uid, colorId }
 * - Если цвет уже куплен: { ok:true, alreadyOwned:true, balance, ownedColorIds, activeColorId }
 * - Иначе списывает 5 Emerald и добавляет владение + (опционально) активирует цвет
 */
app.post("/cosmetics/avatar-rings/purchase", checkSecret, async (req, res) => {
  const { uid: rawUid, colorId: rawColor } = req.body || {};
  const uid = normalizeUid(rawUid);
  const color = ringById(rawColor);
  if (!uid || !color) {
    return res.status(400).json({ error: "invalid_uid_or_color" });
  }
  try {
    const userSnap = await ref(`users/${uid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user_not_found" });
    }

    const ownRef = ref(`avatarRingOwnership/${uid}/${color.id}`);
    let ownSnap = await ownRef.once("value");
    if (ownSnap.val() == null) {
      const legacyOwn = await ref(`users/${uid}/ownedAvatarRingColors/${color.id}`).once("value");
      if (legacyOwn.val() != null) {
        await ownRef.set(true);
        ownSnap = await ownRef.once("value");
      }
    }
    if (ownSnap.val() == null) {
      await ensureAvatarRingOwnershipFromNickname(uid, color.id);
      ownSnap = await ownRef.once("value");
    }
    if (ownSnap.val() != null) {
      const balSnap = await ref(`emeralds/${uid}`).once("value");
      const bal = readEmeraldBalance(balSnap.val());
      const pubSnap = await ref(`publicProfile/${uid}`).once("value");
      let pub = pubSnap.val() || {};
      if (!pub.avatarRingColorId && !pub.avatarRingColorHex) {
        const legacyUser = await ref(`users/${uid}`).once("value");
        const u = legacyUser.val() || {};
        if (u.avatarRingColorId || u.avatarRingColorHex) {
          pub = {
            avatarRingColorId: u.avatarRingColorId || null,
            avatarRingColorHex: u.avatarRingColorHex || null,
            avatarRingUpdatedAt: u.avatarRingUpdatedAt || Date.now(),
          };
          await ref(`publicProfile/${uid}`).update(pub);
        }
      }
      const ownedColorIds = await collectOwnedPaletteColorIds(uid);
      return res.json({
        ok: true,
        alreadyOwned: true,
        emeraldBalance: bal,
        ownedColorIds,
        activeColorId: pub.avatarRingColorId || null,
        activeColorHex: pub.avatarRingColorHex || null,
      });
    }

    const emRef = ref(`emeralds/${uid}`);
    let charged = false;
    await emRef.transaction((current) => {
      const c = readEmeraldBalance(current);
      if (c < AVATAR_RING_PRICE) {
        return undefined; // abort
      }
      charged = true;
      return c - AVATAR_RING_PRICE;
    });

    const afterSnap = await emRef.once("value");
    const after = readEmeraldBalance(afterSnap.val());
    if (!charged) {
      return res.status(400).json({ error: "insufficient_emeralds", emeraldBalance: after });
    }

    await ownRef.set(true);
    await ref(`publicProfile/${uid}`).update({
      avatarRingColorId: color.id,
      avatarRingColorHex: color.hex,
      avatarRingUpdatedAt: Date.now(),
    });

    res.json({
      ok: true,
      alreadyOwned: false,
      emeraldBalance: after,
      activeColorId: color.id,
      activeColorHex: color.hex,
    });
  } catch (e) {
    console.error("POST /cosmetics/avatar-rings/purchase", e);
    res.status(500).json({ error: e.message || String(e) });
  }
});

/**
 * POST /cosmetics/avatar-rings/select
 * Body: { uid, colorId }
 * Активирует цвет только если он куплен (ownedAvatarRingColors/<id> = true)
 */
app.post("/cosmetics/avatar-rings/select", checkSecret, async (req, res) => {
  const { uid: rawUid, colorId: rawColor } = req.body || {};
  const uid = normalizeUid(rawUid);
  const color = ringById(rawColor);
  if (!uid || !color) {
    return res.status(400).json({ error: "invalid_uid_or_color" });
  }
  try {
    const userSnap = await ref(`users/${uid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user_not_found" });
    }
    let ownSnap = await ref(`avatarRingOwnership/${uid}/${color.id}`).once("value");
    if (ownSnap.val() == null) {
      const legacyOwn = await ref(`users/${uid}/ownedAvatarRingColors/${color.id}`).once("value");
      if (legacyOwn.val() != null) {
        await ref(`avatarRingOwnership/${uid}/${color.id}`).set(true);
        ownSnap = await ref(`avatarRingOwnership/${uid}/${color.id}`).once("value");
      }
    }
    if (ownSnap.val() == null) {
      const synced = await ensureAvatarRingOwnershipFromNickname(uid, color.id);
      if (!synced) {
        return res.status(403).json({ error: "not_owned" });
      }
    }
    await ref(`publicProfile/${uid}`).update({
      avatarRingColorId: color.id,
      avatarRingColorHex: color.hex,
      avatarRingUpdatedAt: Date.now(),
    });
    res.json({ ok: true, activeColorId: color.id, activeColorHex: color.hex });
  } catch (e) {
    console.error("POST /cosmetics/avatar-rings/select", e);
    res.status(500).json({ error: e.message || String(e) });
  }
});

// ——— Cosmetics: nickname color (same palette as rings; separate purchase) ———
const NICKNAME_COLOR_PRICE = 5;
const NICKNAME_COLOR_CATALOG = AVATAR_RING_CATALOG;
function nicknameColorById(id) {
  return ringById(id);
}

app.get("/cosmetics/nickname-colors/catalog", checkSecret, async (req, res) => {
  const out = {
    priceEmeralds: NICKNAME_COLOR_PRICE,
    colors: NICKNAME_COLOR_CATALOG,
  };
  const uid = normalizeUid(req.query.uid);
  if (uid) {
    try {
      const [pubSnap, balSnap] = await Promise.all([
        ref(`publicProfile/${uid}`).once("value"),
        ref(`emeralds/${uid}`).once("value"),
      ]);
      out.ownedColorIds = await collectOwnedPaletteColorIds(uid);
      const pub = pubSnap.val() || {};
      out.activeColorId = pub.nicknameColorId || null;
      out.activeColorHex = pub.nicknameColorHex || null;
      out.emeraldBalance = readEmeraldBalance(balSnap.val());
    } catch (e) {
      console.error("GET /cosmetics/nickname-colors/catalog uid enrich", e);
    }
  }
  res.json(out);
});

app.post("/cosmetics/nickname-colors/purchase", checkSecret, async (req, res) => {
  const { uid: rawUid, colorId: rawColor } = req.body || {};
  const uid = normalizeUid(rawUid);
  const color = nicknameColorById(rawColor);
  if (!uid || !color) {
    return res.status(400).json({ error: "invalid_uid_or_color" });
  }
  try {
    const userSnap = await ref(`users/${uid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user_not_found" });
    }
    const ownRef = ref(`nicknameColorOwnership/${uid}/${color.id}`);
    let ownSnap = await ownRef.once("value");
    if (ownSnap.val() == null) {
      await ensureNicknameColorOwnershipFromRing(uid, color.id);
      ownSnap = await ownRef.once("value");
    }
    if (ownSnap.val() != null) {
      const balSnap = await ref(`emeralds/${uid}`).once("value");
      const bal = readEmeraldBalance(balSnap.val());
      const pubSnap = await ref(`publicProfile/${uid}`).once("value");
      const pub = pubSnap.val() || {};
      const ownedColorIds = await collectOwnedPaletteColorIds(uid);
      return res.json({
        ok: true,
        alreadyOwned: true,
        emeraldBalance: bal,
        ownedColorIds,
        activeColorId: pub.nicknameColorId || null,
        activeColorHex: pub.nicknameColorHex || null,
      });
    }
    const emRef = ref(`emeralds/${uid}`);
    let charged = false;
    await emRef.transaction((current) => {
      const c = readEmeraldBalance(current);
      if (c < NICKNAME_COLOR_PRICE) {
        return undefined;
      }
      charged = true;
      return c - NICKNAME_COLOR_PRICE;
    });
    const afterSnap = await emRef.once("value");
    const after = readEmeraldBalance(afterSnap.val());
    if (!charged) {
      return res.status(400).json({ error: "insufficient_emeralds", emeraldBalance: after });
    }
    await ownRef.set(true);
    await ref(`publicProfile/${uid}`).update({
      nicknameColorId: color.id,
      nicknameColorHex: color.hex,
      nicknameColorUpdatedAt: Date.now(),
    });
    res.json({
      ok: true,
      alreadyOwned: false,
      emeraldBalance: after,
      activeColorId: color.id,
      activeColorHex: color.hex,
    });
  } catch (e) {
    console.error("POST /cosmetics/nickname-colors/purchase", e);
    res.status(500).json({ error: e.message || String(e) });
  }
});

app.post("/cosmetics/nickname-colors/select", checkSecret, async (req, res) => {
  const { uid: rawUid, colorId: rawColor } = req.body || {};
  const uid = normalizeUid(rawUid);
  const color = nicknameColorById(rawColor);
  if (!uid || !color) {
    return res.status(400).json({ error: "invalid_uid_or_color" });
  }
  try {
    const userSnap = await ref(`users/${uid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user_not_found" });
    }
    let ownSnap = await ref(`nicknameColorOwnership/${uid}/${color.id}`).once("value");
    if (ownSnap.val() == null) {
      const synced = await ensureNicknameColorOwnershipFromRing(uid, color.id);
      if (!synced) {
        return res.status(403).json({ error: "not_owned" });
      }
    }
    await ref(`publicProfile/${uid}`).update({
      nicknameColorId: color.id,
      nicknameColorHex: color.hex,
      nicknameColorUpdatedAt: Date.now(),
    });
    res.json({ ok: true, activeColorId: color.id, activeColorHex: color.hex });
  } catch (e) {
    console.error("POST /cosmetics/nickname-colors/select", e);
    res.status(500).json({ error: e.message || String(e) });
  }
});

/** Путь вида users/<uid> (без вложенных сегментов) — сюда клиент шлёт PATCH профиля. */
const USER_ROOT_PATH = /^users\/[^/]+$/;

/** users/<uid>/emeraldBalance — только админ (консоль / Admin SDK); из PATCH/POST клиента вырезаем. */
const STRIP_FROM_USER_WRITES = [
  "emeraldBalance",
  "ownedAvatarRingColors",
  "avatarRingColorId",
  "avatarRingColorHex",
  "avatarRingUpdatedAt",
  "nicknameColorId",
  "nicknameColorHex",
  "nicknameColorUpdatedAt",
  "ownedNicknameColors",
];

function sanitizeUserWriteBody(path, body) {
  if (!USER_ROOT_PATH.test(path) || body === null || typeof body !== "object" || Array.isArray(body)) {
    return body;
  }
  const out = { ...body };
  for (const k of STRIP_FROM_USER_WRITES) delete out[k];
  // Не даём клиенту править вложенный объект владения цветами через PATCH корня users/<uid>
  // (любые попытки передать ownedAvatarRingColors будут удалены ключом выше).
  return out;
}

/** Кошелёк Emerald (как Stars в Telegram): только чтение через API, запись — консоль / Admin SDK. */
function isEmeraldsWalletPath(path) {
  return path === "emeralds" || path.startsWith("emeralds/");
}

/** Промокоды и активации — только через Admin / POST /promo/redeem */
function isPromoLockedPath(path) {
  return (
    path === "promoCodes" ||
    path.startsWith("promoCodes/") ||
    path === "promoRedemptions" ||
    path.startsWith("promoRedemptions/")
  );
}

/** Публичные косметические поля и владение цветами рамки — только Admin SDK / эндпоинты косметики. */
function isCosmeticsLockedPath(path) {
  return (
    path === "publicProfile" ||
    path.startsWith("publicProfile/") ||
    path === "avatarRingOwnership" ||
    path.startsWith("avatarRingOwnership/") ||
    path === "nicknameColorOwnership" ||
    path.startsWith("nicknameColorOwnership/")
  );
}

function normalizePromoCode(raw) {
  const s = String(raw || "")
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9_-]/g, "");
  if (s.length < 1 || s.length > 64) return null;
  return s;
}

async function resolvePromoKey(rawCode) {
  const normalized = normalizePromoCode(rawCode);
  if (!normalized) return null;

  const direct = await ref(`promoCodes/${normalized}`).once("value");
  if (direct.val() && typeof direct.val() === "object") {
    return normalized;
  }

  // Backward compatibility:
  // allow promo records where code is stored in child field or legacy key format.
  const allSnap = await ref("promoCodes").once("value");
  const all = allSnap.val();
  if (!all || typeof all !== "object") return null;

  for (const [k, v] of Object.entries(all)) {
    const keyNorm = normalizePromoCode(k);
    const fieldNorm = v && typeof v === "object" ? normalizePromoCode(v.code) : null;
    if (keyNorm === normalized || fieldNorm === normalized) {
      return k;
    }
  }
  return null;
}

// Путь из URL: /db/users/uid → path = "users/uid"
const dbPath = (req) => (req.params[0] || "").replace(/^\/+/, "");

// GET /db/:path — прочитать данные по пути (как Firebase value)
app.get(/^\/db\/(.*)$/, checkSecret, async (req, res) => {
  const path = dbPath(req);
  try {
    const snapshot = await withDbReadTimeout(ref(path).once("value"), path || "(root)");
    const value = snapshot.val();
    res.json(value);
  } catch (err) {
    console.error("GET /db", path, err);
    const msg = String(err?.message || err);
    const isTimeout = msg.includes("timeout");
    res.status(isTimeout ? 504 : 500).json({ error: msg });
  }
});

// POST /db/:path — записать (set). Для push: GET /db-push-key/parentPath, затем POST /db/parentPath/newKey
app.post(/^\/db\/(.*)$/, checkSecret, async (req, res) => {
  const path = dbPath(req);
  if (isEmeraldsWalletPath(path) || isPromoLockedPath(path) || isCosmeticsLockedPath(path)) {
    return res.status(403).json({ error: "forbidden path" });
  }
  const body = sanitizeUserWriteBody(path, req.body);
  try {
    await ref(path).set(body);
    res.json({ ok: true });
  } catch (err) {
    console.error("POST /db", path, err);
    res.status(500).json({ error: err.message });
  }
});

// PATCH /db/:path — частичное обновление (update)
app.patch(/^\/db\/(.*)$/, checkSecret, async (req, res) => {
  const path = dbPath(req);
  if (isEmeraldsWalletPath(path) || isPromoLockedPath(path) || isCosmeticsLockedPath(path)) {
    return res.status(403).json({ error: "emeralds wallet is read-only for clients" });
  }
  const body = sanitizeUserWriteBody(path, req.body);
  try {
    await ref(path).update(body);
    res.json({ ok: true });
  } catch (err) {
    console.error("PATCH /db", path, err);
    res.status(500).json({ error: err.message });
  }
});

// DELETE /db/:path — удалить узел
app.delete(/^\/db\/(.*)$/, checkSecret, async (req, res) => {
  const path = dbPath(req);
  if (isEmeraldsWalletPath(path) || isPromoLockedPath(path) || isCosmeticsLockedPath(path)) {
    return res.status(403).json({ error: "emeralds wallet is read-only for clients" });
  }
  try {
    await ref(path).remove();
    res.json({ ok: true });
  } catch (err) {
    console.error("DELETE /db", path, err);
    res.status(500).json({ error: err.message });
  }
});

// ——— Emerald: как Stars в Telegram — bootstrap кошелька + проверка покупки Google Play ———
const ANDROID_PACKAGE_NAME = process.env.ANDROID_PACKAGE_NAME || "everlimetests.ru";

/** ID одноразового товара в Play Console → сколько Emerald начислить */
const EMERALD_PLAY_PRODUCTS = {
  emerald_100: 100,
  emerald_500: 500,
  emerald_1000: 1000,
};

/** Создать emeralds/<uid> = 0, если пользователь есть в users/, а кошелька ещё нет */
app.post("/emeralds/bootstrap", checkSecret, async (req, res) => {
  const { uid } = req.body || {};
  if (!uid || typeof uid !== "string") {
    return res.status(400).json({ error: "uid required" });
  }
  const safeUid = uid.replace(/[^a-zA-Z0-9_-]/g, "");
  if (safeUid !== uid) {
    return res.status(400).json({ error: "invalid uid" });
  }
  try {
    const userSnap = await ref(`users/${uid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user not found" });
    }
    const emRef = ref(`emeralds/${uid}`);
    const emSnap = await emRef.once("value");
    let created = false;
    if (emSnap.val() == null) {
      await emRef.set(0);
      created = true;
    }
    res.json({ ok: true, created });
  } catch (e) {
    console.error("POST /emeralds/bootstrap", e);
    res.status(500).json({ error: e.message });
  }
});

/**
 * После покупки в приложении: проверка токена через Google Play Developer API и начисление Emerald.
 * На сервере: GOOGLE_PLAY_SERVICE_ACCOUNT=путь к JSON сервисного аккаунта (Play Console → API access).
 */
app.post("/emeralds/verify-play-purchase", checkSecret, async (req, res) => {
  const { uid, productId, purchaseToken } = req.body || {};
  if (!uid || !productId || !purchaseToken) {
    return res.status(400).json({ error: "uid, productId, purchaseToken required" });
  }
  const amount = EMERALD_PLAY_PRODUCTS[productId];
  if (amount == null) {
    return res.status(400).json({ error: "unknown productId" });
  }
  const keyPath = process.env.GOOGLE_PLAY_SERVICE_ACCOUNT;
  if (!keyPath) {
    return res.status(503).json({
      error: "GOOGLE_PLAY_SERVICE_ACCOUNT not configured (path to Play service account JSON)",
    });
  }
  try {
    const { google } = await import("googleapis");
    const auth = new google.auth.GoogleAuth({
      keyFile: keyPath,
      scopes: ["https://www.googleapis.com/auth/androidpublisher"],
    });
    const androidpublisher = google.androidpublisher({ version: "v3", auth });
    const getRes = await androidpublisher.purchases.products.get({
      packageName: ANDROID_PACKAGE_NAME,
      productId,
      token: purchaseToken,
    });
    const purchaseState = getRes.data.purchaseState;
    if (purchaseState !== 0) {
      return res.status(400).json({ error: "purchase not completed (state " + purchaseState + ")" });
    }
    const emRef = ref(`emeralds/${uid}`);
    await emRef.transaction((current) => {
      const c = readEmeraldBalance(current);
      return c + amount;
    });
    const after = await emRef.once("value");
    res.json({ ok: true, emeraldBalance: readEmeraldBalance(after.val()) });
  } catch (e) {
    console.error("POST /emeralds/verify-play-purchase", e);
    res.status(500).json({ error: e.message });
  }
});

/** Цены для оплаты картой через Stripe (центы). Поменяй под себя или вынеси в env. */
const EMERALD_CARD_PACKS = {
  emerald_100: { emeralds: 100, amountCents: 99, currency: "usd" },
  emerald_500: { emeralds: 500, amountCents: 399, currency: "usd" },
  emerald_1000: { emeralds: 1000, amountCents: 699, currency: "usd" },
};

/**
 * Оплата банковской картой через Stripe Checkout (открывается в браузере).
 * Нужны STRIPE_SECRET_KEY, PUBLIC_BASE_URL (https, без слэша в конце), webhook STRIPE_WEBHOOK_SECRET в Dashboard.
 */
app.post("/emeralds/stripe/create-checkout-session", checkSecret, async (req, res) => {
  const stripeKey = process.env.STRIPE_SECRET_KEY;
  if (!stripeKey) {
    return res.status(503).json({ error: "STRIPE_SECRET_KEY not set" });
  }
  const publicBase = (process.env.PUBLIC_BASE_URL || "").replace(/\/+$/, "");
  if (!publicBase) {
    return res.status(503).json({ error: "PUBLIC_BASE_URL not set (e.g. https://pay.yourdomain.com)" });
  }
  const { uid, productId } = req.body || {};
  if (!uid || !productId) {
    return res.status(400).json({ error: "uid and productId required" });
  }
  const pack = EMERALD_CARD_PACKS[productId];
  if (!pack) {
    return res.status(400).json({ error: "unknown productId" });
  }
  try {
    const userSnap = await ref(`users/${uid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user not found" });
    }
    const Stripe = (await import("stripe")).default;
    const stripe = new Stripe(stripeKey);
    const session = await stripe.checkout.sessions.create({
      mode: "payment",
      line_items: [
        {
          price_data: {
            currency: pack.currency,
            product_data: {
              name: `EverLime Emerald (${pack.emeralds})`,
            },
            unit_amount: pack.amountCents,
          },
          quantity: 1,
        },
      ],
      success_url: `${publicBase}/emeralds/pay/success?session_id={CHECKOUT_SESSION_ID}`,
      cancel_url: `${publicBase}/emeralds/pay/cancel`,
      metadata: {
        uid,
        emeralds: String(pack.emeralds),
        productId,
      },
    });
    res.json({ url: session.url });
  } catch (e) {
    console.error("POST /emeralds/stripe/create-checkout-session", e);
    res.status(500).json({ error: e.message });
  }
});

app.get("/emeralds/pay/success", (req, res) => {
  res.type("html").send(
    `<!DOCTYPE html><html><head><meta charset="utf-8"><title>Оплата</title></head><body style="font-family:sans-serif;padding:2rem;">
    <h1>Оплата принята</h1><p>Emerald будут зачислены автоматически. Вернитесь в приложение.</p></body></html>`
  );
});

app.get("/emeralds/pay/cancel", (req, res) => {
  res.type("html").send(
    `<!DOCTYPE html><html><head><meta charset="utf-8"><title>Отмена</title></head><body style="font-family:sans-serif;padding:2rem;">
    <h1>Оплата отменена</h1><p>Можно закрыть страницу и вернуться в приложение.</p></body></html>`
  );
});

/** Пакеты Emerald для РФ — цены в рублях (строка с двумя знаками после запятой для ЮKassa). */
const EMERALD_YUKASSA_PACKS = {
  emerald_100: { emeralds: 100, amountRub: "99.00" },
  emerald_500: { emeralds: 500, amountRub: "399.00" },
  emerald_1000: { emeralds: 1000, amountRub: "699.00" },
};

/**
 * Создание платежа ЮKassa (карты РФ, СБП и т.д.). Нужны YUKASSA_SHOP_ID, YUKASSA_SECRET_KEY, PUBLIC_BASE_URL.
 * Документация: https://yookassa.ru/developers/api#create_payment
 */
app.post("/emeralds/yookassa/create-payment", checkSecret, async (req, res) => {
  const shopId = process.env.YUKASSA_SHOP_ID;
  const ySecret = process.env.YUKASSA_SECRET_KEY;
  if (!shopId || !ySecret) {
    return res.status(503).json({ error: "YUKASSA_SHOP_ID / YUKASSA_SECRET_KEY not set" });
  }
  const publicBase = (process.env.PUBLIC_BASE_URL || "").replace(/\/+$/, "");
  if (!publicBase) {
    return res.status(503).json({ error: "PUBLIC_BASE_URL not set (HTTPS без слэша в конце)" });
  }
  const { uid, productId } = req.body || {};
  if (!uid || !productId) {
    return res.status(400).json({ error: "uid and productId required" });
  }
  const pack = EMERALD_YUKASSA_PACKS[productId];
  if (!pack) {
    return res.status(400).json({ error: "unknown productId" });
  }
  try {
    const userSnap = await ref(`users/${uid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user not found" });
    }
    const auth = Buffer.from(`${shopId}:${ySecret}`).toString("base64");
    const idempotenceKey = randomUUID();
    const payRes = await fetch("https://api.yookassa.ru/v3/payments", {
      method: "POST",
      headers: {
        Authorization: `Basic ${auth}`,
        "Idempotence-Key": idempotenceKey,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        amount: { value: pack.amountRub, currency: "RUB" },
        confirmation: {
          type: "redirect",
          return_url: `${publicBase}/emeralds/pay/yookassa-return`,
        },
        capture: true,
        description: `EverLime Emerald ${pack.emeralds}`,
        metadata: {
          uid,
          emeralds: String(pack.emeralds),
          productId,
        },
      }),
    });
    const data = await payRes.json().catch(() => ({}));
    if (!payRes.ok) {
      const msg = data.description || data.type || JSON.stringify(data);
      console.error("YooKassa create-payment", payRes.status, msg);
      return res.status(502).json({ error: msg || "YooKassa error" });
    }
    const url = data.confirmation?.confirmation_url;
    if (!url) {
      return res.status(502).json({ error: "no confirmation_url from YooKassa" });
    }
    res.json({ url });
  } catch (e) {
    console.error("POST /emeralds/yookassa/create-payment", e);
    res.status(500).json({ error: e.message });
  }
});

/**
 * Вебхук ЮKassa: в личном кабинете укажи URL https://&lt;PUBLIC_BASE_URL&gt;/emeralds/yookassa/webhook
 * и событие «payment.succeeded». Защита URL — HTTPS и по желанию ограничение по IP ЮKassa на nginx.
 */
app.post("/emeralds/yookassa/webhook", async (req, res) => {
  try {
    const body = req.body;
    if (!body || body.type !== "notification") {
      return res.status(200).send("ok");
    }
    if (body.event !== "payment.succeeded") {
      return res.status(200).send("ok");
    }
    const obj = body.object || {};
    const metadata = obj.metadata || {};
    const uid = metadata.uid;
    const emeralds = parseInt(String(metadata.emeralds || "0"), 10);
    const payId = obj.id;
    if (uid && emeralds > 0 && payId) {
      const dedupRef = ref(`yookassaProcessed/${payId}`);
      const snap = await dedupRef.once("value");
      if (snap.val() == null) {
        await dedupRef.set(true);
        await ref(`emeralds/${uid}`).transaction((v) => {
          const c = readEmeraldBalance(v);
          return c + emeralds;
        });
      }
    }
    res.status(200).send("ok");
  } catch (e) {
    console.error("YooKassa webhook", e);
    res.status(500).send("err");
  }
});

app.get("/emeralds/pay/yookassa-return", (req, res) => {
  res.type("html").send(
    `<!DOCTYPE html><html><head><meta charset="utf-8"><title>ЮKassa</title></head><body style="font-family:sans-serif;padding:2rem;">
    <h1>Готово</h1><p>Если оплата прошла успешно, Emerald зачислятся в течение минуты. Закройте страницу и вернитесь в EverLime.</p></body></html>`
  );
});

/**
 * Промокоды → начисление Emerald.
 * В БД (через консоль Firebase / Admin): promoCodes/{ключ}:
 *   emeraldAmount (число), maxUses (сколько раз всего можно активировать; не задавать = без лимита),
 *   uses (счётчик, начни с 0), active (true / опустить).
 * Один пользователь — один раз на код: promoRedemptions/{ключ}/{uid} выставляется сервером.
 */
app.post("/promo/redeem", checkSecret, async (req, res) => {
  const { uid, code } = req.body || {};
  if (!uid || !code) {
    return res.status(400).json({ error: "missing_fields" });
  }
  const safeUid = String(uid).replace(/[^a-zA-Z0-9_-]/g, "");
  if (safeUid !== String(uid)) {
    return res.status(400).json({ error: "invalid_uid" });
  }
  const normalizedCode = normalizePromoCode(code);
  if (!normalizedCode) {
    return res.status(400).json({ error: "invalid_code" });
  }

  try {
    const key = await resolvePromoKey(normalizedCode);
    if (!key) {
      return res.status(400).json({ error: "invalid_or_inactive" });
    }

    const userSnap = await ref(`users/${safeUid}`).once("value");
    if (userSnap.val() == null) {
      return res.status(404).json({ error: "user_not_found" });
    }

    const redRef = ref(`promoRedemptions/${key}/${safeUid}`);
    const redTx = await redRef.transaction((c) => (c != null ? undefined : true));
    if (!redTx.committed) {
      return res.status(400).json({ error: "already_used" });
    }

    const pRef = ref(`promoCodes/${key}`);
    let pTx;
    try {
      pTx = await pRef.transaction((current) => {
        if (!current || typeof current !== "object") return undefined;
        if (current.active === false) return undefined;
        const amount = Number(current.emeraldAmount);
        if (!Number.isFinite(amount) || amount <= 0) return undefined;
        const uses = Number(current.uses) || 0;
        let maxUses = null;
        if (current.maxUses !== undefined && current.maxUses !== null && current.maxUses !== "") {
          const m = Number(current.maxUses);
          if (Number.isFinite(m) && m >= 0) maxUses = m;
        }
        if (maxUses !== null && uses >= maxUses) return undefined;
        return { ...current, uses: uses + 1 };
      });
    } catch (e) {
      await redRef.remove();
      throw e;
    }

    if (!pTx.committed) {
      await redRef.remove();
      const pSnap = await pRef.once("value");
      const p = pSnap.val();
      if (!p || typeof p !== "object") {
        return res.status(400).json({ error: "invalid_or_inactive" });
      }
      if (p.active === false) {
        return res.status(400).json({ error: "inactive" });
      }
      const uses = Number(p.uses) || 0;
      let maxUses = null;
      if (p.maxUses !== undefined && p.maxUses !== null && p.maxUses !== "") {
        const m = Number(p.maxUses);
        if (Number.isFinite(m) && m >= 0) maxUses = m;
      }
      if (maxUses !== null && uses >= maxUses) {
        return res.status(400).json({ error: "exhausted" });
      }
      return res.status(400).json({ error: "invalid_or_inactive" });
    }

    const pdata = pTx.snapshot.val();
    const emeraldAmount = Number(pdata && pdata.emeraldAmount);
    if (!Number.isFinite(emeraldAmount) || emeraldAmount <= 0) {
      await redRef.remove();
      await pRef.transaction((current) => {
        if (!current || typeof current !== "object") return undefined;
        const uses = Math.max(0, (Number(current.uses) || 1) - 1);
        return { ...current, uses };
      });
      return res.status(500).json({ error: "bad_promo_data" });
    }

    try {
      await ref(`emeralds/${safeUid}`).transaction((v) => {
        const c = readEmeraldBalance(v);
        return c + emeraldAmount;
      });
    } catch (e) {
      await redRef.remove();
      await pRef.transaction((current) => {
        if (!current || typeof current !== "object") return undefined;
        const uses = Math.max(0, (Number(current.uses) || 1) - 1);
        return { ...current, uses };
      });
      throw e;
    }

    const balSnap = await ref(`emeralds/${safeUid}`).once("value");
    res.json({
      ok: true,
      added: emeraldAmount,
      emeraldBalance: readEmeraldBalance(balSnap.val()),
    });
  } catch (e) {
    console.error("POST /promo/redeem", e);
    res.status(500).json({ error: "server_error", message: e.message });
  }
});

// Эндпоинт для push-ключа (клиент запрашивает ключ, потом пишет по пути)
app.get(/^\/db-push-key\/(.*)$/, checkSecret, async (req, res) => {
  const path = dbPath(req);
  try {
    const key = ref(path).push().key;
    res.json({ key });
  } catch (err) {
    console.error("GET /db-push-key", path, err);
    res.status(500).json({ error: err.message });
  }
});

// Проксирование медиа (голосовые/вложения) — чтобы клиент в РФ мог читать файлы через VPS.
app.get("/media", async (req, res) => {
  try {
    if (apiSecret) {
      const sec = req.query.secret;
      if (sec !== apiSecret) {
        return res.status(401).json({ error: "Invalid media secret" });
      }
    }
    const targetUrl = req.query.url;
    if (!targetUrl || typeof targetUrl !== "string") {
      return res.status(400).json({ error: "Missing url query param" });
    }
    const upstream = await fetch(targetUrl, { method: "GET" });
    if (!upstream.ok) {
      return res.status(upstream.status).json({ error: `Upstream error: ${upstream.status}` });
    }
    const ct = upstream.headers.get("content-type");
    if (ct) res.setHeader("Content-Type", ct);
    res.setHeader("Cache-Control", "public, max-age=300");
    const buf = Buffer.from(await upstream.arrayBuffer());
    res.status(200).send(buf);
  } catch (e) {
    console.error("GET /media", e);
    res.status(500).json({ error: e.message });
  }
});

// Пуш-уведомление через Supabase Edge Function (с телефона Supabase часто недоступен).
app.post("/push/notify", checkSecret, async (req, res) => {
  try {
    if (!SUPABASE_URL || !SUPABASE_ANON_KEY) {
      return res.status(500).json({ error: "SUPABASE_URL / SUPABASE_ANON_KEY not configured on server" });
    }
    const fnUrl = `${SUPABASE_URL.replace(/\/$/, "")}/functions/v1/push-message`;
    const upstream = await fetch(fnUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        apikey: SUPABASE_ANON_KEY,
        Authorization: `Bearer ${SUPABASE_ANON_KEY}`,
      },
      body: JSON.stringify(req.body || {}),
    });
    const text = await upstream.text();
    if (!upstream.ok) {
      return res.status(upstream.status).json({ error: text || `push failed: ${upstream.status}` });
    }
    res.status(200).json({ ok: true });
  } catch (e) {
    console.error("POST /push/notify", e);
    res.status(500).json({ error: e.message });
  }
});

/** Загрузка файла в Supabase Storage (bucket: voices | attachments). */
async function handleStorageUpload(req, res, defaultBucket) {
  try {
    if (!SUPABASE_URL || !SUPABASE_ANON_KEY) {
      return res.status(500).json({ error: "SUPABASE_URL / SUPABASE_ANON_KEY not configured on server" });
    }
    const { chatId, contentBase64, ext, bucket: bucketBody } = req.body || {};
    if (!chatId || !contentBase64) {
      return res.status(400).json({ error: "chatId and contentBase64 are required" });
    }
    let bucket = "voices";
    if (bucketBody === "attachments" || defaultBucket === "attachments") {
      bucket = "attachments";
    }
    const safeExt = typeof ext === "string" && ext.trim() ? ext.replace(/[^a-zA-Z0-9]/g, "") : (bucket === "voices" ? "m4a" : "bin");
    const path = `chats/${chatId}/${Date.now()}_${Math.random().toString(36).slice(2)}.${safeExt}`;
    const uploadUrl = `${SUPABASE_URL}/storage/v1/object/${bucket}/${path}`;
    const publicUrl = `${SUPABASE_URL}/storage/v1/object/public/${bucket}/${path}`;
    const data = Buffer.from(contentBase64, "base64");
    const up = await fetch(uploadUrl, {
      method: "POST",
      headers: {
        apikey: SUPABASE_ANON_KEY,
        Authorization: `Bearer ${SUPABASE_ANON_KEY}`,
        "Content-Type": "application/octet-stream",
        "x-upsert": "true",
      },
      body: data,
    });
    if (!up.ok) {
      const errText = await up.text();
      return res.status(up.status).json({ error: errText || `Supabase upload failed: ${up.status}` });
    }
    res.json({ ok: true, publicUrl, bucket });
  } catch (e) {
    console.error("storage upload", e);
    res.status(500).json({ error: e.message });
  }
}

app.post("/upload/attachment", checkSecret, (req, res) => handleStorageUpload(req, res, "attachments"));
app.post("/upload/voice", checkSecret, (req, res) => handleStorageUpload(req, res, "voices"));

// Регистрация FCM-токена в Supabase (с телефона REST часто недоступен).
app.post("/fcm/register", checkSecret, async (req, res) => {
  try {
    const { userId, token } = req.body || {};
    if (!userId || !token) {
      return res.status(400).json({ error: "userId and token are required" });
    }
    if (!SUPABASE_URL) {
      return res.status(500).json({ error: "SUPABASE_URL not configured on server" });
    }
    const serviceKey = SUPABASE_SERVICE_ROLE_KEY || SUPABASE_ANON_KEY;
    if (!serviceKey) {
      return res.status(500).json({ error: "SUPABASE_SERVICE_ROLE_KEY or SUPABASE_ANON_KEY required" });
    }
    const row = { user_id: userId, token, updated_at: new Date().toISOString() };
    const up = await fetch(`${SUPABASE_URL}/rest/v1/fcm_tokens`, {
      method: "POST",
      headers: {
        apikey: serviceKey,
        Authorization: `Bearer ${serviceKey}`,
        "Content-Type": "application/json",
        Prefer: "resolution=merge-duplicates",
      },
      body: JSON.stringify(row),
    });
    if (!up.ok) {
      const errText = await up.text();
      return res.status(up.status).json({ error: errText || `fcm register failed: ${up.status}` });
    }
  // Дублируем в Firebase для совместимости
    try {
      if (db) {
        const safeKey = Buffer.from(token).toString("base64url");
        await ref(`users/${userId}/fcmTokens/${safeKey}`).set(token);
      }
    } catch (ignored) {}
    res.json({ ok: true });
  } catch (e) {
    console.error("POST /fcm/register", e);
    res.status(500).json({ error: e.message });
  }
});

const server = createServer(app);

// ——— WebSocket: подписка на пути Firebase (real-time) ———
const wss = new WebSocketServer({ server, path: "/ws" });
const activeListeners = new Map(); // path -> Set of ref unsubscribe fns

wss.on("connection", (ws, req) => {
  const url = new URL(req.url || "", `http://${req.headers.host}`);
  const apiSecretWs = url.searchParams.get("secret");
  if (apiSecret && apiSecretWs !== apiSecret) {
    ws.close(4001, "Invalid secret");
    return;
  }

  ws.on("message", (data) => {
    try {
      const msg = JSON.parse(data.toString());
      if (msg.type === "subscribe" && typeof msg.path === "string") {
        const path = msg.path.replace(/^\/+/, "");
        const listener = (snapshot) => {
          if (ws.readyState === 1) {
            ws.send(JSON.stringify({ type: "value", path, value: snapshot.val() }));
          }
        };
        const r = ref(path);
        r.on("value", listener);
        if (!activeListeners.has(ws)) activeListeners.set(ws, []);
        activeListeners.get(ws).push({ path, unsubscribe: () => r.off("value", listener) });
        ws.send(JSON.stringify({ type: "subscribed", path }));
      }
    } catch (e) {
      ws.send(JSON.stringify({ type: "error", message: e.message }));
    }
  });

  ws.on("close", () => {
    const list = activeListeners.get(ws);
    if (list) {
      list.forEach(({ unsubscribe }) => unsubscribe());
      activeListeners.delete(ws);
    }
  });
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`EverLime proxy listening on port ${PORT}`);
  console.log(`  REST: http://localhost:${PORT}/db/*`);
  console.log(`  Emerald: bootstrap, verify-play, stripe/create-checkout, yookassa/create-payment + webhook`);
  console.log(`  WebSocket: ws://localhost:${PORT}/ws`);
});
