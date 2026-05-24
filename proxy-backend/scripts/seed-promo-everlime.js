/**
 * Тестовый промокод everlime: +10 Emerald, без лимита активаций в целом,
 * каждый uid — не больше одного раза (см. POST /promo/redeem).
 *
 * Запуск из proxy-backend (те же .env, что у index.js):
 *   npm run seed-promo-everlime
 */
import "dotenv/config";
import { readFileSync } from "fs";
import { initializeApp, cert } from "firebase-admin/app";
import { getDatabase } from "firebase-admin/database";

const databaseURL = process.env.FIREBASE_DB_URL;
if (!databaseURL) {
  console.error("FIREBASE_DB_URL missing");
  process.exit(1);
}

let credential;
if (process.env.GOOGLE_APPLICATION_CREDENTIALS) {
  const keyPath = process.env.GOOGLE_APPLICATION_CREDENTIALS;
  credential = cert(JSON.parse(readFileSync(keyPath, "utf8")));
} else if (process.env.FIREBASE_PROJECT_ID && process.env.FIREBASE_CLIENT_EMAIL && process.env.FIREBASE_PRIVATE_KEY) {
  credential = cert({
    projectId: process.env.FIREBASE_PROJECT_ID,
    clientEmail: process.env.FIREBASE_CLIENT_EMAIL,
    privateKey: process.env.FIREBASE_PRIVATE_KEY.replace(/\\n/g, "\n"),
  });
} else {
  console.error("Set GOOGLE_APPLICATION_CREDENTIALS or FIREBASE_PROJECT_ID + EMAIL + KEY");
  process.exit(1);
}

initializeApp({ credential, databaseURL });
const db = getDatabase();

const PROMO_KEY = "everlime";
const ref = db.ref(`promoCodes/${PROMO_KEY}`);

const snap = await ref.once("value");
const prev = snap.val() || {};
const uses = typeof prev.uses === "number" && Number.isFinite(prev.uses) ? prev.uses : 0;

await ref.set({
  emeraldAmount: 10,
  uses,
  active: true,
});

console.log(`promoCodes/${PROMO_KEY} ok: emeraldAmount=10, uses=${uses}, no maxUses (unlimited), active=true`);
console.log("В приложении можно вводить: everlime (регистр не важен)");
