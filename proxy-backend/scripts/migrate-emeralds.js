/**
 * Одноразовая миграция: для каждого uid в users/ создать emeralds/<uid> = 0, если узла ещё нет.
 * Запуск на сервере: npm run migrate-emeralds
 * (те же переменные .env, что у index.js — FIREBASE_DB_URL и credentials)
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

const usersRef = db.ref("users");
const snap = await usersRef.once("value");
const users = snap.val() || {};
const uids = Object.keys(users);
let created = 0;
for (const uid of uids) {
  const emRef = db.ref(`emeralds/${uid}`);
  const em = await emRef.once("value");
  if (em.val() == null) {
    await emRef.set(0);
    created++;
    console.log("created emeralds/" + uid + " = 0");
  }
}
console.log("Done. Users:", uids.length, " wallets created:", created);
