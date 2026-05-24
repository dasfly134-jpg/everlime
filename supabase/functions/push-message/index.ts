import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.0";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, content-type, apikey",
};

const PROJECT_ID = Deno.env.get("FIREBASE_PROJECT_ID");
const CLIENT_EMAIL = Deno.env.get("FIREBASE_CLIENT_EMAIL");
const PRIVATE_KEY = Deno.env.get("FIREBASE_PRIVATE_KEY");
const SUPABASE_URL = Deno.env.get("SUPABASE_URL");
const SERVICE_ROLE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");

/** Создаёт JWT для Google OAuth2 (FCM v1). */
async function createJWT(): Promise<string> {
  if (!PRIVATE_KEY || !CLIENT_EMAIL || !PROJECT_ID) {
    throw new Error("FIREBASE credentials not set");
  }
  const pem = PRIVATE_KEY.replace(/\\n/g, "\n");
  const pemContents = pem
    .replace(/-----BEGIN PRIVATE KEY-----/, "")
    .replace(/-----END PRIVATE KEY-----/, "")
    .replace(/\s/g, "");
  const binaryKey = Uint8Array.from(atob(pemContents), (c) => c.charCodeAt(0));

  const key = await crypto.subtle.importKey(
    "pkcs8",
    binaryKey,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );

  const header = { alg: "RS256", typ: "JWT" };
  const now = Math.floor(Date.now() / 1000);
  const payload = {
    iss: CLIENT_EMAIL,
    sub: CLIENT_EMAIL,
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
  };

  const b64url = (data: string) =>
    btoa(data)
      .replace(/\+/g, "-")
      .replace(/\//g, "_")
      .replace(/=+$/, "");

  const headerB64 = b64url(JSON.stringify(header));
  const payloadB64 = b64url(JSON.stringify(payload));
  const signatureInput = `${headerB64}.${payloadB64}`;

  const signatureInputBytes = new TextEncoder().encode(signatureInput);
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    signatureInputBytes
  );
  const signatureB64 = b64url(
    String.fromCharCode(...new Uint8Array(signature))
  );

  return `${signatureInput}.${signatureB64}`;
}

/** Получает access_token для FCM v1. */
async function getAccessToken(): Promise<string> {
  const jwt = await createJWT();
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt,
    }),
  });
  if (!res.ok) {
    const t = await res.text();
    throw new Error(`OAuth2 failed: ${res.status} ${t}`);
  }
  const data = await res.json();
  return data.access_token;
}

/** Отправляет пуш на один токен через FCM HTTP v1. */
async function sendFCM(
  accessToken: string,
  token: string,
  title: string,
  body: string,
  data: Record<string, string>,
  isCall: boolean
): Promise<boolean> {
  const url = `https://fcm.googleapis.com/v1/projects/${PROJECT_ID}/messages:send`;
  const message: Record<string, unknown> = {
    token,
    notification: { title, body },
    data,
  };
  if (isCall) {
    message.android = {
      priority: "HIGH",
      ttl: "60s",
      notification: {
        channel_id: "calls_v2",
        sound: "default",
        notification_priority: "PRIORITY_MAX",
        visibility: "PUBLIC",
      },
    };
    message.apns = {
      headers: { "apns-priority": "10" },
      payload: { aps: { sound: "default", "content-available": 1 } },
    };
  }
  const res = await fetch(url, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ message }),
  });
  return res.ok;
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") {
    return new Response(null, { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return new Response("Only POST", { status: 405, headers: corsHeaders });
  }

  try {
    const body = await req.json();
    const senderId = body.senderId ?? body.callerId;
    const receiverId = body.receiverId ?? body.calleeId;
    const chatId = body.chatId;
    const text = body.text;
    const title = body.title;
    const type = body.type || "message";
    const callId = body.callId;
    const callType = body.callType || "voice";

    if (!receiverId || !SUPABASE_URL || !SERVICE_ROLE_KEY) {
      return new Response(
        JSON.stringify({ error: "receiverId or Supabase config missing" }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    const supabase = createClient(SUPABASE_URL, SERVICE_ROLE_KEY);

    const { data: rows, error } = await supabase
      .from("fcm_tokens")
      .select("token")
      .eq("user_id", receiverId);

    if (error || !rows?.length) {
      return new Response(
        JSON.stringify({ ok: false, reason: "no tokens" }),
        { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    const bodyText =
      type === "call"
        ? (callType === "video" ? "Видеозвонок" : "Голосовой звонок")
        : (text && text.length > 100 ? text.slice(0, 100) + "…" : (text || ""));
    const titleStr =
      type === "call" ? (title || "Входящий звонок") : (title || "EverLime");
    const data: Record<string, string> = {
      type,
      chatId: chatId ?? "",
      otherUserId: senderId ?? "",
      otherUsername: titleStr,
      title: titleStr,
      body: bodyText,
    };
    if (type === "call" && callId) {
      data.callId = callId;
      data.callType = callType;
      data.callerId = senderId ?? "";
    }

    const accessToken = await getAccessToken();
    const tokens = rows.map((r) => r.token).filter(Boolean);
    const invalidTokens: string[] = [];

    for (const token of tokens) {
      const ok = await sendFCM(
        accessToken,
        token,
        titleStr,
        bodyText,
        data,
        type === "call"
      );
      if (!ok) invalidTokens.push(token);
    }

    if (invalidTokens.length > 0) {
      await Promise.all(
        invalidTokens.map((token) =>
          supabase.from("fcm_tokens").delete().eq("user_id", receiverId).eq("token", token)
        )
      );
    }

    return new Response(
      JSON.stringify({ ok: true, sent: tokens.length - invalidTokens.length }),
      { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  } catch (e) {
    const message = e instanceof Error ? e.message : String(e);
    return new Response(
      JSON.stringify({ error: message }),
      { status: 500, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  }
});
