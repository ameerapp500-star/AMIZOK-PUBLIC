export interface Env {
  AMIZOK_DB: D1Database;
  SESSION_SECRET: string;
  SUPABASE_URL: string;
  SUPABASE_SECRET_KEY: string;
  GOOGLE_WEB_CLIENT_ID: string;
  ADMIN_HANDLES?: string;
}

const headers = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET,POST,DELETE,OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type,Authorization",
  "Content-Type": "application/json; charset=utf-8",
};

function reply(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), { status, headers });
}
function boundedQueryInteger(url: URL, key: string, fallback: number, minimum: number, maximum: number): number {
  const raw = url.searchParams.get(key);
  if (raw === null || raw.trim() === "") return fallback;
  const parsed = Number(raw);
  if (!Number.isFinite(parsed)) return fallback;
  return Math.min(maximum, Math.max(minimum, Math.trunc(parsed)));
}
function b64(bytes: ArrayBuffer | Uint8Array): string {
  const a = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let s = "";
  for (const x of a) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
function unb64(s: string): Uint8Array {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  return Uint8Array.from(atob(s + "=".repeat((4 - s.length % 4) % 4)), c => c.charCodeAt(0));
}
async function hashPassword(password: string, salt = crypto.getRandomValues(new Uint8Array(16))): Promise<string> {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" }, key, 256);
  return b64(salt) + "." + b64(bits);
}
async function checkPassword(password: string, stored: string): Promise<boolean> {
  const [salt, expected] = stored.split(".");
  if (!salt || !expected) return false;
  return (await hashPassword(password, unb64(salt))).split(".")[1] === expected;
}
async function issueToken(userId: string, secret: string): Promise<string> {
  const head = b64(new TextEncoder().encode(JSON.stringify({ alg: "HS256", typ: "JWT" })));
  const body = b64(new TextEncoder().encode(JSON.stringify({ sub: userId, exp: Math.floor(Date.now()/1000) + 1209600 })));
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(head + "." + body));
  return head + "." + body + "." + b64(sig);
}
async function currentUser(request: Request, env: Env): Promise<string | null> {
  const token = request.headers.get("Authorization")?.replace(/^Bearer\s+/i, "");
  if (!token) return null;
  const p = token.split(".");
  if (p.length !== 3) return null;
  try {
    const head = JSON.parse(new TextDecoder().decode(unb64(p[0])));
    if (head.alg !== "HS256") return null;
    const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(env.SESSION_SECRET), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
    if (!(await crypto.subtle.verify("HMAC", key, unb64(p[2]), new TextEncoder().encode(p[0] + "." + p[1])))) return null;
    const payload = JSON.parse(new TextDecoder().decode(unb64(p[1])));
    return payload.sub && payload.exp > Math.floor(Date.now()/1000) ? String(payload.sub) : null;
  } catch { return null; }
}
async function consumeRateLimit(
  env: Env,
  bucket: string,
  actorKey: string,
  limit: number,
  windowSeconds: number
): Promise<{ allowed: boolean; retryAfter: number }> {
  const now = Math.floor(Date.now() / 1000);
  const windowStart = Math.floor(now / windowSeconds) * windowSeconds;
  const result = await env.AMIZOK_DB.prepare(`
    INSERT INTO api_rate_limits (bucket,actor_key,window_start,hit_count,expires_at)
    VALUES (?,?,?,?,?)
    ON CONFLICT(bucket,actor_key,window_start)
    DO UPDATE SET hit_count=api_rate_limits.hit_count+1
    RETURNING hit_count
  `).bind(bucket, actorKey, windowStart, 1, windowStart + windowSeconds * 2).first<any>();
  const hits = Number(result?.hit_count ?? limit + 1);
  return {
    allowed: hits <= limit,
    retryAfter: Math.max(1, windowStart + windowSeconds - now)
  };
}

async function rateLimitActor(request: Request, userId: string | null): Promise<string> {
  if (userId) return "user:" + userId;
  const ip = request.headers.get("CF-Connecting-IP") ?? "unknown";
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(ip));
  return "ip:" + b64(new Uint8Array(digest)).slice(0, 32);
}

type RateLimitPolicy = { bucket: string; limit: number; windowSeconds: number; byUser: boolean };

function rateLimitPolicyFor(path: string, method: string): RateLimitPolicy | null {
  const policies: Record<string, RateLimitPolicy> = {
    "/auth/login": { bucket: "login", limit: 8, windowSeconds: 900, byUser: false },
    "/auth/register": { bucket: "register", limit: 5, windowSeconds: 3600, byUser: false },
    "/auth/google/nonce": { bucket: "google_nonce", limit: 20, windowSeconds: 900, byUser: false },
    "/auth/google": { bucket: "google_login", limit: 10, windowSeconds: 900, byUser: false },
    "/auth/change-password": { bucket: "password_change", limit: 5, windowSeconds: 900, byUser: true },
    "/account": { bucket: "account_delete", limit: 3, windowSeconds: 86400, byUser: true },
    "/videos/upload": { bucket: "video_upload", limit: 15, windowSeconds: 3600, byUser: true },
    "/stories/upload": { bucket: "story_upload", limit: 20, windowSeconds: 3600, byUser: true },
    "/advertiser/media": { bucket: "advertiser_upload", limit: 20, windowSeconds: 3600, byUser: true },
    "/profile/avatar": { bucket: "avatar_upload", limit: 10, windowSeconds: 3600, byUser: true },
    "/reports": { bucket: "reports", limit: 10, windowSeconds: 3600, byUser: true },
    "/advertiser/apply": { bucket: "advertiser_apply", limit: 3, windowSeconds: 86400, byUser: true },
    "/advertiser/campaigns": { bucket: "advertiser_campaigns", limit: 10, windowSeconds: 86400, byUser: true },
    "/profile": { bucket: "profile_update", limit: 20, windowSeconds: 3600, byUser: true },
    "/follow": { bucket: "follow_change", limit: 50, windowSeconds: 3600, byUser: true },
    "/follow/requests": { bucket: "follow_requests", limit: 30, windowSeconds: 3600, byUser: true },
    "/conversations": { bucket: "conversation_create", limit: 20, windowSeconds: 3600, byUser: true },
    "/wallet/gifts": { bucket: "wallet_gifts", limit: 30, windowSeconds: 3600, byUser: true },
    "/creator/subscription-plan": { bucket: "creator_plan", limit: 10, windowSeconds: 3600, byUser: true },
    "/notifications/read": { bucket: "notification_read", limit: 60, windowSeconds: 600, byUser: true },
    "/notifications": { bucket: "notification_delete", limit: 10, windowSeconds: 600, byUser: true },
    "/history": { bucket: "history_clear", limit: 20, windowSeconds: 600, byUser: true },
    "/blocks": { bucket: "block_changes", limit: 30, windowSeconds: 3600, byUser: true }
  };

  if (method !== "POST" && method !== "DELETE") return null;
  const exact = policies[path];
  if (exact) return exact;

  if (method === "DELETE" && /^\/conversations\/[^/]+$/.test(path)) {
    return { bucket: "conversation_delete", limit: 30, windowSeconds: 3600, byUser: true };
  }
  if (method === "POST" && /^\/conversations\/[^/]+\/messages$/.test(path)) {
    return { bucket: "messages", limit: 80, windowSeconds: 600, byUser: true };
  }
  if (method === "POST" && /^\/stories\/[^/]+\/view$/.test(path)) {
    return { bucket: "story_views", limit: 240, windowSeconds: 3600, byUser: true };
  }
  if (method === "DELETE" && /^\/stories\/[^/]+$/.test(path)) {
    return { bucket: "story_delete", limit: 20, windowSeconds: 3600, byUser: true };
  }
  if (method === "DELETE" && /^\/videos\/[^/]+$/.test(path)) {
    return { bucket: "video_delete", limit: 20, windowSeconds: 3600, byUser: true };
  }
  if (method === "POST" && /^\/ads\/[^/]+\/(impression|click)$/.test(path)) {
    return { bucket: "ad_events", limit: 120, windowSeconds: 3600, byUser: true };
  }
  if (method === "DELETE" && /^\/videos\/[^/]+\/comments\/[^/]+$/.test(path)) {
    return { bucket: "comment_delete", limit: 30, windowSeconds: 3600, byUser: true };
  }
  const videoAction = path.match(/^\/videos\/[^/]+\/(like|comments|save|view|share|repost)$/);
  if (videoAction) {
    const action = videoAction[1];
    if (action === "comments" && method === "POST") {
      return { bucket: "comments", limit: 30, windowSeconds: 3600, byUser: true };
    }
    if (action === "share" && method === "POST") {
      return { bucket: "video_shares", limit: 40, windowSeconds: 3600, byUser: true };
    }
    if (action === "view" && method === "POST") {
      return { bucket: "video_views", limit: 240, windowSeconds: 3600, byUser: true };
    }
    if (["like", "save", "repost"].includes(action)) {
      return { bucket: "video_engagement", limit: 180, windowSeconds: 3600, byUser: true };
    }
  }
  return null;
}

const MAX_JSON_BODY_BYTES = 64 * 1024;

async function bodyJson(request: Request): Promise<any | null> {
  const declaredLength = request.headers.get("Content-Length");
  if (declaredLength !== null) {
    const parsedLength = Number(declaredLength);
    if (!Number.isSafeInteger(parsedLength) || parsedLength < 0 || parsedLength > MAX_JSON_BODY_BYTES) return null;
  }
  if (!request.body) return null;
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > MAX_JSON_BODY_BYTES) {
        await reader.cancel();
        return null;
      }
      chunks.push(value);
    }
    const bytes = new Uint8Array(total);
    let offset = 0;
    for (const chunk of chunks) {
      bytes.set(chunk, offset);
      offset += chunk.byteLength;
    }
    return JSON.parse(new TextDecoder().decode(bytes));
  } catch {
    return null;
  } finally {
    reader.releaseLock();
  }
}
async function isAdminAccount(env: Env, userId: string): Promise<boolean> {
  const allowed = String(env.ADMIN_HANDLES ?? "").split(",")
    .map(value => value.trim().replace(/^@/, "").toLowerCase()).filter(Boolean);
  if (!allowed.length) return false;
  const actor = await env.AMIZOK_DB.prepare("SELECT lower(handle) AS handle FROM users WHERE id=?").bind(userId).first<any>();
  return !!actor && allowed.includes(String(actor.handle));
}

let googleJwksCache: { keys: JsonWebKey[]; expiresAt: number } | null = null;

async function getGoogleJwks(): Promise<JsonWebKey[]> {
  const now = Date.now();
  if (googleJwksCache && googleJwksCache.expiresAt > now) return googleJwksCache.keys;
  const response = await fetch("https://www.googleapis.com/oauth2/v3/certs");
  if (!response.ok) throw new Error("GOOGLE_KEYS_UNAVAILABLE");
  const data = await response.json() as { keys?: JsonWebKey[] };
  if (!Array.isArray(data.keys) || !data.keys.length) throw new Error("GOOGLE_KEYS_INVALID");
  const maxAge = Number(response.headers.get("Cache-Control")?.match(/max-age=(\d+)/i)?.[1] ?? 3600);
  googleJwksCache = { keys: data.keys, expiresAt: now + Math.max(60, Math.min(maxAge, 86400)) * 1000 };
  return data.keys;
}

async function verifyGoogleIdToken(
  token: string,
  expectedAudience: string,
  expectedNonce: string
): Promise<{ sub: string; email: string; name: string }> {
  const parts = token.split(".");
  if (parts.length !== 3 || token.length > 12000) throw new Error("GOOGLE_TOKEN_INVALID");
  const header = JSON.parse(new TextDecoder().decode(unb64(parts[0])));
  const claims = JSON.parse(new TextDecoder().decode(unb64(parts[1])));
  if (header.alg !== "RS256" || typeof header.kid !== "string") throw new Error("GOOGLE_TOKEN_INVALID");
  if (claims.iss !== "https://accounts.google.com" && claims.iss !== "accounts.google.com") throw new Error("GOOGLE_TOKEN_INVALID");
  // The server web client ID must be the token audience. Google may set azp to the calling Android OAuth client ID, so do not incorrectly require azp to equal the web audience.
  if (claims.aud !== expectedAudience) throw new Error("GOOGLE_AUDIENCE_INVALID");
  const now = Math.floor(Date.now() / 1000);
  if (!Number.isFinite(claims.exp) || claims.exp <= now || !Number.isFinite(claims.iat) || claims.iat > now + 60) {
    throw new Error("GOOGLE_TOKEN_EXPIRED");
  }
  if (claims.nonce !== expectedNonce || typeof claims.sub !== "string" || !claims.sub || claims.sub.length > 255) {
    throw new Error("GOOGLE_NONCE_OR_SUBJECT_INVALID");
  }
  if (claims.email_verified !== true && claims.email_verified !== "true") throw new Error("GOOGLE_EMAIL_NOT_VERIFIED");
  const email = String(claims.email ?? "").trim().toLowerCase();
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new Error("GOOGLE_EMAIL_INVALID");

  let jwk = (await getGoogleJwks()).find(key => (key as any).kid === header.kid);
  if (!jwk) {
    googleJwksCache = null;
    jwk = (await getGoogleJwks()).find(key => (key as any).kid === header.kid);
  }
  if (!jwk) throw new Error("GOOGLE_SIGNING_KEY_NOT_FOUND");
  const cryptoKey = await crypto.subtle.importKey("jwk", jwk, {
    name: "RSASSA-PKCS1-v1_5", hash: "SHA-256"
  }, false, ["verify"]);
  const valid = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5", cryptoKey, unb64(parts[2]),
    new TextEncoder().encode(parts[0] + "." + parts[1])
  );
  if (!valid) throw new Error("GOOGLE_SIGNATURE_INVALID");
  return { sub: claims.sub, email, name: String(claims.name ?? "").trim().slice(0, 40) };
}
const handleOk = (s: string) => /^[a-zA-Z0-9_]{2,24}$/.test(s);
const id = () => crypto.randomUUID();

function storageObjectUrl(env: Env, key: string): string {
  const encoded = key.split("/").map(encodeURIComponent).join("/");
  return env.SUPABASE_URL.replace(/\/+$/, "") + "/storage/v1/object/amizok-media/" + encoded;
}
function storageHeaders(env: Env, contentType?: string): Headers {
  // Legacy anon/service_role keys are JWTs and may be sent as Bearer tokens.
  // New Supabase sb_secret_* keys are opaque API keys, NOT JWTs: send them
  // only through apikey. Sending one as Bearer causes Storage "Invalid Compact JWS".
  const key = env.SUPABASE_SECRET_KEY.trim();
  const h = new Headers({ apikey: key });
  if (key.split(".").length === 3) {
    h.set("Authorization", "Bearer " + key);
  }
  if (contentType) h.set("Content-Type", contentType);
  return h;
}
async function deleteMediaObjects(env: Env, keys: string[]): Promise<void> {
  if (!keys.length) return;
  const response = await fetch(env.SUPABASE_URL.replace(/\/+$/, "") + "/storage/v1/object/amizok-media", {
    method: "DELETE",
    headers: storageHeaders(env, "application/json"),
    body: JSON.stringify({ prefixes: keys })
  });
  if (!response.ok) throw new Error("SUPABASE_MEDIA_DELETE_FAILED:" + response.status);
}

async function canViewVideo(env: Env, viewerId: string | null, videoId: string): Promise<boolean> {
  const video = await env.AMIZOK_DB.prepare(
    "SELECT v.user_id,v.visibility,u.is_private FROM videos v JOIN users u ON u.id=v.user_id WHERE v.id=? AND v.status='published'"
  ).bind(videoId).first<any>();
  if (!video) return false;
  if (viewerId === video.user_id) return true;
  if (video.visibility === "private") return false;
  if (viewerId) {
    const blocked = await env.AMIZOK_DB.prepare(
      "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
    ).bind(viewerId, video.user_id, video.user_id, viewerId).first();
    if (blocked) return false;
    const follows = await env.AMIZOK_DB.prepare(
      "SELECT 1 FROM follows WHERE follower_id=? AND followed_id=? AND status='accepted'"
    ).bind(viewerId, video.user_id).first();
    if (video.is_private && !follows) return false;
    if (video.visibility === "followers" && !follows) return false;
  } else if (video.is_private || video.visibility !== "public") {
    return false;
  }
  return true;
}

async function purgeQueuedMedia(env: Env): Promise<void> {
  const pending = await env.AMIZOK_DB.prepare(
    "SELECT media_key FROM media_deletion_queue ORDER BY created_at ASC LIMIT 100"
  ).all<any>();
  const rows = pending.results ?? [];
  if (!rows.length) return;
  const keys = rows.map((row:any) => String(row.media_key)).filter(Boolean);
  if (!keys.length) return;
  // Keep queue rows until object storage confirms deletion; failed batches retry later.
  await deleteMediaObjects(env,keys);
  const placeholders = keys.map(() => "?").join(",");
  await env.AMIZOK_DB.prepare(
    `DELETE FROM media_deletion_queue WHERE media_key IN (${placeholders})`
  ).bind(...keys).run();
}

async function purgeExpiredStories(env: Env): Promise<void> {
  // Delete only the rows whose media objects were included in this bounded batch.
  // Removing every expired row after deleting just 500 objects would orphan media
  // whenever more than 500 stories expire before the scheduled cleanup runs.
  const expired = await env.AMIZOK_DB.prepare(
    "SELECT id,media_key FROM stories WHERE expires_at<=CURRENT_TIMESTAMP ORDER BY expires_at ASC LIMIT 500"
  ).all();
  const rows = expired.results ?? [];
  if (!rows.length) return;

  const keys = rows.map((row:any) => String(row.media_key)).filter(Boolean);
  if (keys.length) await deleteMediaObjects(env,keys);

  const ids = rows.map((row:any) => String(row.id)).filter(Boolean);
  if (!ids.length) return;
  const placeholders = ids.map(() => "?").join(",");
  await env.AMIZOK_DB.prepare(`DELETE FROM stories WHERE id IN (${placeholders})`)
    .bind(...ids).run();
}

export default {
  scheduled(_controller: ScheduledController, env: Env, ctx: ExecutionContext): void {
    ctx.waitUntil(Promise.all([
      purgeExpiredStories(env).catch(error => console.error("STORY_EXPIRY_CLEANUP_FAILED",error)),
      purgeQueuedMedia(env).catch(error => console.error("MEDIA_DELETION_QUEUE_FAILED",error)),
      env.AMIZOK_DB.prepare("DELETE FROM api_rate_limits WHERE expires_at<=?")
        .bind(Math.floor(Date.now() / 1000)).run()
        .catch(error => console.error("RATE_LIMIT_CLEANUP_FAILED", error))
    ]));
  },
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers });
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const method = request.method;

    if (method === "GET" && path === "/health") {
      try {
        await env.AMIZOK_DB.prepare("SELECT 1 AS ok").first();
        return reply({ ok:true, service:"AMIZOK API", version:1, database:"connected", media:env.SUPABASE_URL && env.SUPABASE_SECRET_KEY ? "configured" : "not_configured" });
      } catch {
        return reply({ ok:false, service:"AMIZOK API", database:"unavailable" },503);
      }
    }
    if (!env.SESSION_SECRET && path !== "/health") return reply({ error: "SERVER_NOT_CONFIGURED" }, 503);
    const me = await currentUser(request, env);
    if (me) {
      const accountState = await env.AMIZOK_DB.prepare("SELECT is_suspended FROM users WHERE id=?").bind(me).first<any>();
      if (!accountState) return reply({ error: "UNAUTHORIZED" }, 401);
      if (Number(accountState.is_suspended ?? 0) === 1 && path !== "/auth/me" && path !== "/account") {
        return reply({ error: "ACCOUNT_SUSPENDED" }, 403);
      }
    }

    const policy = rateLimitPolicyFor(path, method);
    if (policy) {
      const actor = await rateLimitActor(request, policy.byUser ? me : null);
      const status = await consumeRateLimit(env, policy.bucket, actor, policy.limit, policy.windowSeconds);
      if (!status.allowed) {
        return new Response(JSON.stringify({
          error: "RATE_LIMITED",
          message: "تم تجاوز عدد المحاولات المسموح. انتظر قليلاً ثم حاول مرة ثانية."
        }), {
          status: 429,
          headers: { ...headers, "Retry-After": String(status.retryAfter) }
        });
      }
    }

    // Administrative endpoints always authorize against the server-side allowlist.
    if (path.startsWith("/admin/") && method !== "GET" && method !== "POST") {
      return reply({ error: "METHOD_NOT_ALLOWED" }, 405);
    }
    const iraqiProvinces = new Set(["all_iraq","baghdad","basra","najaf","karbala","nineveh","diwaniyah","anbar","babil","dhi_qar","maysan","wasit","muthanna","qadisiyah","kirkuk","salah_al_din","diyala","duhok","erbil","sulaymaniyah"]);
    const httpsUrl = (value: unknown): string => {
      const raw = String(value ?? "").trim();
      if (!raw) return "";
      try { const parsed = new URL(raw); return parsed.protocol === "https:" ? parsed.toString() : ""; }
      catch { return ""; }
    };

    if (method === "POST" && path === "/advertiser/apply") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const b = await bodyJson(request);
      const businessName = String(b?.businessName ?? "").trim();
      const category = String(b?.category ?? "").trim();
      const phone = String(b?.phone ?? "").trim();
      const contactUrl = httpsUrl(b?.contactUrl);
      const province = String(b?.province ?? "all_iraq");
      if (businessName.length < 2 || businessName.length > 100 || category.length < 2 || category.length > 60 ||
          phone.length < 7 || phone.length > 24 || !iraqiProvinces.has(province) ||
          (String(b?.contactUrl ?? "").trim() && !contactUrl)) {
        return reply({ error:"ADVERTISER_DETAILS_INVALID" },400);
      }
      await env.AMIZOK_DB.prepare(`
        INSERT INTO advertiser_profiles (user_id,business_name,category,phone,contact_url,province,status)
        VALUES (?,?,?,?,?,?,'pending')
        ON CONFLICT(user_id) DO UPDATE SET
          status=CASE WHEN advertiser_profiles.business_name=excluded.business_name
            AND advertiser_profiles.category=excluded.category AND advertiser_profiles.phone=excluded.phone
            AND advertiser_profiles.contact_url=excluded.contact_url AND advertiser_profiles.province=excluded.province
            THEN advertiser_profiles.status ELSE 'pending' END,
          review_note=CASE WHEN advertiser_profiles.business_name=excluded.business_name
            AND advertiser_profiles.category=excluded.category AND advertiser_profiles.phone=excluded.phone
            AND advertiser_profiles.contact_url=excluded.contact_url AND advertiser_profiles.province=excluded.province
            THEN advertiser_profiles.review_note ELSE '' END,
          reviewed_by=CASE WHEN advertiser_profiles.business_name=excluded.business_name
            AND advertiser_profiles.category=excluded.category AND advertiser_profiles.phone=excluded.phone
            AND advertiser_profiles.contact_url=excluded.contact_url AND advertiser_profiles.province=excluded.province
            THEN advertiser_profiles.reviewed_by ELSE NULL END,
          reviewed_at=CASE WHEN advertiser_profiles.business_name=excluded.business_name
            AND advertiser_profiles.category=excluded.category AND advertiser_profiles.phone=excluded.phone
            AND advertiser_profiles.contact_url=excluded.contact_url AND advertiser_profiles.province=excluded.province
            THEN advertiser_profiles.reviewed_at ELSE NULL END,
          business_name=excluded.business_name,category=excluded.category,phone=excluded.phone,
          contact_url=excluded.contact_url,province=excluded.province,updated_at=CURRENT_TIMESTAMP
      `).bind(me,businessName,category,phone,contactUrl,province).run();
      return reply({ ok:true,status:"pending" },201);
    }

    if (method === "GET" && path === "/advertiser/me") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const profile = await env.AMIZOK_DB.prepare("SELECT user_id,business_name,category,phone,contact_url,province,status,review_note,created_at FROM advertiser_profiles WHERE user_id=?").bind(me).first<any>();
      if (!profile) return reply({ profile:null,campaigns:[] });
      const campaigns = await env.AMIZOK_DB.prepare(`
        SELECT c.*,
          (SELECT COUNT(*) FROM ad_campaign_events e WHERE e.campaign_id=c.id AND e.event_type='impression') AS impressions,
          (SELECT COUNT(*) FROM ad_campaign_events e WHERE e.campaign_id=c.id AND e.event_type='click') AS clicks,
          (SELECT COALESCE(SUM(p.amount_iqd),0) FROM advertiser_payments p WHERE p.campaign_id=c.id AND p.status='received') AS paid_iqd
        FROM ad_campaigns c WHERE c.advertiser_id=? ORDER BY c.created_at DESC LIMIT 50
      `).bind(me).all<any>();
      return reply({ profile,campaigns:campaigns.results ?? [] });
    }

    if (method === "POST" && path === "/advertiser/media") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const profile = await env.AMIZOK_DB.prepare("SELECT status FROM advertiser_profiles WHERE user_id=?").bind(me).first<any>();
      if (!profile || profile.status !== "approved") return reply({ error:"ADVERTISER_NOT_APPROVED" },403);
      if (!env.SUPABASE_URL || !env.SUPABASE_SECRET_KEY) return reply({ error:"MEDIA_STORAGE_NOT_CONFIGURED" },503);
      const contentType = request.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase() ?? "";
      const mediaTypes: Record<string,{ext:string;kind:string}> = {
        "image/jpeg":{ext:"jpg",kind:"image"},"image/png":{ext:"png",kind:"image"},"image/webp":{ext:"webp",kind:"image"},
        "video/mp4":{ext:"mp4",kind:"video"},"video/webm":{ext:"webm",kind:"video"},"video/quicktime":{ext:"mov",kind:"video"}
      };
      const media = mediaTypes[contentType];
      const size = Number(request.headers.get("Content-Length") ?? 0);
      if (!media || !Number.isSafeInteger(size) || size < 1 || size > 30*1024*1024 || !request.body) {
        return reply({ error:"AD_MEDIA_INVALID",message:"يجب اختيار صورة أو فيديو مدعوم لا يتجاوز 30 ميغابايت." },400);
      }
      const mediaId = id();
      const mediaKey = "advertiser-media/" + me + "/" + mediaId + "." + media.ext;
      try {
        const stored = await fetch(storageObjectUrl(env,mediaKey),{
          method:"POST",
          headers:(()=>{ const h=storageHeaders(env,contentType); h.set("x-upsert","false"); h.set("cache-control","3600"); return h; })(),
          body:request.body
        });
        if (!stored.ok) throw new Error("AD_MEDIA_STORAGE_FAILED");
        await env.AMIZOK_DB.prepare("INSERT INTO advertiser_media (id,advertiser_id,media_key,media_type) VALUES (?,?,?,?)")
          .bind(mediaId,me,mediaKey,media.kind).run();
      } catch {
        await deleteMediaObjects(env,[mediaKey]).catch(()=>{});
        return reply({ error:"AD_MEDIA_UPLOAD_FAILED" },500);
      }
      return reply({ ok:true,mediaId,mediaType:media.kind,mediaUrl:"/advertiser/media/"+mediaId },201);
    }

    const advertiserMediaMatch = path.match(/^\/advertiser\/media\/([^/]+)$/);
    if (advertiserMediaMatch && method === "GET") {
      if (!env.SUPABASE_URL || !env.SUPABASE_SECRET_KEY) return reply({ error:"MEDIA_STORAGE_NOT_CONFIGURED" },503);
      const mediaId = decodeURIComponent(advertiserMediaMatch[1]);
      const media = await env.AMIZOK_DB.prepare(`
        SELECT m.media_key,m.media_type FROM advertiser_media m
        JOIN ad_campaigns c ON c.media_url=('/advertiser/media/' || m.id)
        JOIN advertiser_profiles a ON a.user_id=c.advertiser_id AND a.status='approved'
        WHERE m.id=? AND c.status='active' AND c.starts_at<=CURRENT_TIMESTAMP AND c.ends_at>CURRENT_TIMESTAMP
      `).bind(mediaId).first<any>();
      if (!media) return reply({ error:"AD_MEDIA_NOT_AVAILABLE" },404);
      const upstreamHeaders = storageHeaders(env);
      for (const name of ["Range","If-Range"]) {
        const value = request.headers.get(name);
        if (value) upstreamHeaders.set(name,value);
      }
      const stored = await fetch(storageObjectUrl(env,String(media.media_key)),{headers:upstreamHeaders});
      if (stored.status === 404) return reply({ error:"AD_MEDIA_NOT_FOUND" },404);
      if (!stored.ok || !stored.body) return reply({ error:"AD_MEDIA_READ_FAILED" },502);
      const h = new Headers();
      for (const name of ["Content-Type","Content-Length","Content-Range","ETag","Last-Modified"]) {
        const value=stored.headers.get(name); if(value) h.set(name,value);
      }
      h.set("Accept-Ranges","bytes");
      h.set("Cache-Control","public, max-age=300"); h.set("Access-Control-Allow-Origin","*");
      return new Response(stored.body,{status:stored.status,headers:h});
    }

    if (method === "POST" && path === "/advertiser/campaigns") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const profile = await env.AMIZOK_DB.prepare("SELECT status FROM advertiser_profiles WHERE user_id=?").bind(me).first<any>();
      if (!profile || profile.status !== "approved") return reply({ error:"ADVERTISER_NOT_APPROVED" },403);
      const b = await bodyJson(request);
      const title = String(b?.title ?? "").trim();
      const description = String(b?.description ?? "").trim();
      const mediaType = String(b?.mediaType ?? "");
      const rawMediaUrl = String(b?.mediaUrl ?? "").trim();
      const mediaUrl = httpsUrl(rawMediaUrl);
      const ownedMediaMatch = rawMediaUrl.match(/^\/advertiser\/media\/([a-f0-9-]{36})$/i);
      const destinationUrl = httpsUrl(b?.destinationUrl);
      const contactPhone = String(b?.contactPhone ?? "").trim();
      const targetProvince = String(b?.targetProvince ?? "all_iraq");
      const packageDays = Number(b?.packageDays);
      const idempotencyKey = String(b?.idempotencyKey ?? "");
      if (title.length < 3 || title.length > 100 || description.length > 1000 ||
          !["image","video"].includes(mediaType) || (!mediaUrl && !ownedMediaMatch) || rawMediaUrl.length > 1000 ||
          (String(b?.destinationUrl ?? "").trim() && !destinationUrl) ||
          contactPhone.length > 24 || !iraqiProvinces.has(targetProvince) || ![7,15,30].includes(packageDays) ||
          !/^[A-Za-z0-9_-]{12,80}$/.test(idempotencyKey)) {
        return reply({ error:"CAMPAIGN_DETAILS_INVALID" },400);
      }
      if (ownedMediaMatch) {
        const owned = await env.AMIZOK_DB.prepare("SELECT id,media_type FROM advertiser_media WHERE id=? AND advertiser_id=?")
          .bind(ownedMediaMatch[1],me).first<any>();
        if (!owned || owned.media_type !== mediaType) return reply({ error:"AD_MEDIA_NOT_OWNED" },403);
      }
      const campaignMediaUrl = ownedMediaMatch ? rawMediaUrl : mediaUrl;
      const matchesCampaignRequest = (prior:any) => prior &&
        prior.title === title && prior.description === description && prior.media_type === mediaType &&
        prior.media_url === campaignMediaUrl && prior.destination_url === (destinationUrl ?? "") &&
        prior.contact_phone === contactPhone && prior.target_province === targetProvince &&
        Number(prior.package_days) === packageDays;
      const prior = await env.AMIZOK_DB.prepare(
        "SELECT id,title,description,media_type,media_url,destination_url,contact_phone,target_province,package_days,status FROM ad_campaigns WHERE advertiser_id=? AND idempotency_key=?"
      ).bind(me,idempotencyKey).first<any>();
      if (prior) {
        if (!matchesCampaignRequest(prior)) {
          return reply({ error:"IDEMPOTENCY_KEY_REUSED",message:"مفتاح الطلب مستخدم لحملة مختلفة." },409);
        }
        return reply({ ok:true,duplicate:true,campaignId:prior.id,status:prior.status },200);
      }
      const campaignId = id();
      const inserted = await env.AMIZOK_DB.prepare(`
        INSERT OR IGNORE INTO ad_campaigns
          (id,advertiser_id,title,description,media_type,media_url,destination_url,contact_phone,target_province,package_days,idempotency_key)
        VALUES (?,?,?,?,?,?,?,?,?,?,?)
      `).bind(campaignId,me,title,description,mediaType,campaignMediaUrl,destinationUrl ?? "",contactPhone,targetProvince,packageDays,idempotencyKey).run();
      if (!Number(inserted.meta?.changes ?? 0)) {
        const concurrent = await env.AMIZOK_DB.prepare(
          "SELECT id,title,description,media_type,media_url,destination_url,contact_phone,target_province,package_days,status FROM ad_campaigns WHERE advertiser_id=? AND idempotency_key=?"
        ).bind(me,idempotencyKey).first<any>();
        if (!concurrent) return reply({ error:"CAMPAIGN_CREATE_CONFLICT",message:"تعذر إنشاء الحملة. حدّث البيانات وحاول مجدداً." },409);
        if (!matchesCampaignRequest(concurrent)) {
          return reply({ error:"IDEMPOTENCY_KEY_REUSED",message:"مفتاح الطلب مستخدم لحملة مختلفة." },409);
        }
        return reply({ ok:true,duplicate:true,campaignId:concurrent.id,status:concurrent.status },200);
      }
      return reply({ ok:true,campaignId,status:"pending_review" },201);
    }

    if (method === "GET" && path === "/ads/active") {
      const province = String(url.searchParams.get("province") ?? "all_iraq");
      if (!iraqiProvinces.has(province)) return reply({ error:"PROVINCE_INVALID" },400);
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT id,title,description,media_type,media_url,destination_url,contact_phone,target_province
        FROM ad_campaigns c JOIN advertiser_profiles a ON a.user_id=c.advertiser_id AND a.status='approved'
        WHERE c.status='active' AND c.starts_at<=CURRENT_TIMESTAMP AND c.ends_at>CURRENT_TIMESTAMP
          AND (c.target_province='all_iraq' OR c.target_province=?)
        ORDER BY created_at DESC LIMIT 20
      `).bind(province).all<any>();
      return reply({ ads:rows.results ?? [] });
    }

    const adEventMatch = path.match(/^\/ads\/([^/]+)\/(impression|click)$/);
    if (adEventMatch && method === "POST") {
      if (!me) return reply({ error:"SIGN_IN_REQUIRED" },401);
      const campaignId = decodeURIComponent(adEventMatch[1]);
      const eventType = adEventMatch[2];
      const campaign = await env.AMIZOK_DB.prepare(`
        SELECT c.id,c.advertiser_id FROM ad_campaigns c JOIN advertiser_profiles a ON a.user_id=c.advertiser_id AND a.status='approved'
        WHERE c.id=? AND c.status='active' AND c.starts_at<=CURRENT_TIMESTAMP AND c.ends_at>CURRENT_TIMESTAMP
      `).bind(campaignId).first<any>();
      if (!campaign) return reply({ error:"AD_NOT_AVAILABLE" },404);
      // Advertisers must not inflate their own campaign performance metrics.
      if (campaign.advertiser_id === me) return reply({ ok:true,ignored:true });
      await env.AMIZOK_DB.prepare(`
        INSERT OR IGNORE INTO ad_campaign_events (id,campaign_id,viewer_id,event_type)
        VALUES (?,?,?,?)
      `).bind(id(),campaignId,me,eventType).run();
      return reply({ ok:true });
    }

    if (path.startsWith("/admin/") && method === "GET" && path === "/admin/advertising") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error:"ADMIN_NOT_CONFIGURED" },503);
      if (!(await isAdminAccount(env,me))) return reply({ error:"FORBIDDEN" },403);
      const [advertisers,campaigns,payments,expenses] = await Promise.all([
        env.AMIZOK_DB.prepare("SELECT a.*,u.handle,u.display_name FROM advertiser_profiles a JOIN users u ON u.id=a.user_id ORDER BY CASE a.status WHEN 'pending' THEN 0 ELSE 1 END,a.created_at DESC LIMIT 100").all<any>(),
        env.AMIZOK_DB.prepare("SELECT c.*,a.business_name,u.handle,(SELECT COUNT(*) FROM ad_campaign_events e WHERE e.campaign_id=c.id AND e.event_type='impression') AS impressions,(SELECT COUNT(*) FROM ad_campaign_events e WHERE e.campaign_id=c.id AND e.event_type='click') AS clicks,(SELECT COALESCE(SUM(p.amount_iqd),0) FROM advertiser_payments p WHERE p.campaign_id=c.id AND p.status='received') AS paid_iqd FROM ad_campaigns c JOIN advertiser_profiles a ON a.user_id=c.advertiser_id JOIN users u ON u.id=c.advertiser_id ORDER BY CASE c.status WHEN 'pending_review' THEN 0 WHEN 'pending_payment' THEN 1 ELSE 2 END,c.created_at DESC LIMIT 100").all<any>(),
        env.AMIZOK_DB.prepare("SELECT p.*,a.business_name,c.title AS campaign_title,u.handle AS received_by_handle FROM advertiser_payments p JOIN advertiser_profiles a ON a.user_id=p.advertiser_id JOIN ad_campaigns c ON c.id=p.campaign_id JOIN users u ON u.id=p.received_by ORDER BY p.received_at DESC LIMIT 100").all<any>(),
        env.AMIZOK_DB.prepare("SELECT e.*,u.handle AS created_by_handle FROM platform_expenses e JOIN users u ON u.id=e.created_by ORDER BY e.created_at DESC LIMIT 100").all<any>()
      ]);
      const totals = await env.AMIZOK_DB.prepare("SELECT (SELECT COUNT(*) FROM advertiser_profiles) AS advertisers,(SELECT COUNT(*) FROM advertiser_profiles WHERE status='pending') AS pendingAdvertisers,(SELECT COUNT(*) FROM ad_campaigns WHERE status='active' AND starts_at<=CURRENT_TIMESTAMP AND ends_at>CURRENT_TIMESTAMP) AS activeCampaigns,(SELECT COUNT(*) FROM ad_campaigns WHERE status='pending_review') AS pendingCampaigns,(SELECT COUNT(*) FROM ad_campaign_events WHERE event_type='impression') AS impressions,(SELECT COUNT(*) FROM ad_campaign_events WHERE event_type='click') AS clicks,(SELECT COALESCE(SUM(amount_iqd),0) FROM advertiser_payments WHERE status='received') AS receivedIqd,(SELECT COALESCE(SUM(amount_iqd),0) FROM platform_expenses) AS expensesIqd,(SELECT COALESCE(SUM(MAX(c.price_iqd-COALESCE((SELECT SUM(p.amount_iqd) FROM advertiser_payments p WHERE p.campaign_id=c.id AND p.status='received'),0),0)),0) FROM ad_campaigns c WHERE c.status IN ('pending_payment','active','paused','completed')) AS dueIqd,((SELECT COALESCE(SUM(amount_iqd),0) FROM advertiser_payments WHERE status='received')-(SELECT COALESCE(SUM(amount_iqd),0) FROM platform_expenses)) AS netProfitIqd").first<any>();
      return reply({ totals,advertisers:advertisers.results ?? [],campaigns:campaigns.results ?? [],payments:payments.results ?? [],expenses:expenses.results ?? [] });
    }

    if (method === "POST" && path === "/admin/expenses") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error:"ADMIN_NOT_CONFIGURED" },503);
      if (!(await isAdminAccount(env,me))) return reply({ error:"FORBIDDEN" },403);
      const b = await bodyJson(request);
      const amount = Number(b?.amountIqd);
      const category = String(b?.category ?? "").trim();
      const note = String(b?.note ?? "").trim().slice(0,500);
      const idempotencyKey = String(b?.idempotencyKey ?? "");
      if (!Number.isSafeInteger(amount) || amount <= 0 || category.length < 2 || category.length > 60 ||
          !/^[A-Za-z0-9_-]{12,80}$/.test(idempotencyKey)) {
        return reply({ error:"EXPENSE_DETAILS_INVALID" },400);
      }
      const prior = await env.AMIZOK_DB.prepare(
        "SELECT id,amount_iqd,category,note,created_by FROM platform_expenses WHERE idempotency_key=?"
      ).bind(idempotencyKey).first<any>();
      if (prior) {
        if (prior.created_by !== me || Number(prior.amount_iqd) !== amount ||
            prior.category !== category || prior.note !== note) {
          return reply({ error:"IDEMPOTENCY_KEY_REUSED",message:"مفتاح العملية مستخدم مسبقاً لمصروف مختلف." },409);
        }
        return reply({ ok:true,duplicate:true,expenseId:prior.id,amountIqd:amount },200);
      }
      const expenseId = id();
      await env.AMIZOK_DB.prepare(
        "INSERT OR IGNORE INTO platform_expenses (id,amount_iqd,category,note,created_by,idempotency_key) VALUES (?,?,?,?,?,?)"
      ).bind(expenseId,amount,category,note,me,idempotencyKey).run();
      const saved = await env.AMIZOK_DB.prepare(
        "SELECT id,amount_iqd,category,note,created_by FROM platform_expenses WHERE idempotency_key=?"
      ).bind(idempotencyKey).first<any>();
      if (!saved) return reply({ error:"EXPENSE_SAVE_FAILED" },500);
      if (saved.created_by !== me || Number(saved.amount_iqd) !== amount ||
          saved.category !== category || saved.note !== note) {
        return reply({ error:"IDEMPOTENCY_KEY_REUSED",message:"مفتاح العملية مستخدم مسبقاً لمصروف مختلف." },409);
      }
      return reply({ ok:true,duplicate:saved.id !== expenseId,expenseId:saved.id,amountIqd:amount },saved.id === expenseId ? 201 : 200);
    }

    const advertiserReviewMatch = path.match(/^\/admin\/advertisers\/([^/]+)\/review$/);
    if (advertiserReviewMatch && method === "POST") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error:"ADMIN_NOT_CONFIGURED" },503);
      if (!(await isAdminAccount(env,me))) return reply({ error:"FORBIDDEN" },403);
      const targetId = decodeURIComponent(advertiserReviewMatch[1]);
      const b = await bodyJson(request);
      const status = String(b?.status ?? "");
      const note = String(b?.note ?? "").trim().slice(0,500);
      if (!["approved","rejected","suspended"].includes(status)) return reply({ error:"ADVERTISER_STATUS_INVALID" },400);
      const result = await env.AMIZOK_DB.prepare("UPDATE advertiser_profiles SET status=?,review_note=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE user_id=?")
        .bind(status,note,me,targetId).run();
      if (!result.meta.changes) return reply({ error:"ADVERTISER_NOT_FOUND" },404);
      return reply({ ok:true,userId:targetId,status });
    }

    const campaignReviewMatch = path.match(/^\/admin\/campaigns\/([^/]+)\/review$/);
    if (campaignReviewMatch && method === "POST") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error:"ADMIN_NOT_CONFIGURED" },503);
      if (!(await isAdminAccount(env,me))) return reply({ error:"FORBIDDEN" },403);
      const campaignId = decodeURIComponent(campaignReviewMatch[1]);
      const b = await bodyJson(request);
      const status = String(b?.status ?? "");
      const note = String(b?.note ?? "").trim().slice(0,500);
      const priceIqd = Number(b?.priceIqd ?? 0);
      if (!["approved","rejected"].includes(status)) return reply({ error:"CAMPAIGN_STATUS_INVALID" },400);
      if (status === "approved" && (!Number.isSafeInteger(priceIqd) || priceIqd <= 0)) return reply({ error:"CAMPAIGN_PRICE_REQUIRED" },400);
      const nextStatus = status === "approved" ? "pending_payment" : "rejected";
      const result = await env.AMIZOK_DB.prepare("UPDATE ad_campaigns SET status=?,price_iqd=?,review_note=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='pending_review' AND EXISTS (SELECT 1 FROM advertiser_profiles a WHERE a.user_id=ad_campaigns.advertiser_id AND a.status='approved')")
        .bind(nextStatus,status === "approved" ? priceIqd : 0,note,me,campaignId).run();
      if (!result.meta.changes) return reply({ error:"CAMPAIGN_NOT_PENDING" },409);
      return reply({ ok:true,campaignId,status:nextStatus,priceIqd:status === "approved" ? priceIqd : 0 });
    }

    const campaignPaymentMatch = path.match(/^\/admin\/campaigns\/([^/]+)\/payment$/);
    if (campaignPaymentMatch && method === "POST") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error:"ADMIN_NOT_CONFIGURED" },503);
      if (!(await isAdminAccount(env,me))) return reply({ error:"FORBIDDEN" },403);
      const campaignId = decodeURIComponent(campaignPaymentMatch[1]);
      const b = await bodyJson(request);
      const amount = Number(b?.amountIqd);
      const methodValue = String(b?.method ?? "");
      const idempotencyKey = String(b?.idempotencyKey ?? "");
      const reference = String(b?.reference ?? "").trim().slice(0,160);
      const note = String(b?.note ?? "").trim().slice(0,500);
      if (!Number.isSafeInteger(amount) || amount <= 0 ||
          !["cash","zain_cash","superqi","bank_transfer","other"].includes(methodValue) ||
          !/^[A-Za-z0-9_-]{12,80}$/.test(idempotencyKey)) {
        return reply({ error:"PAYMENT_DETAILS_INVALID" },400);
      }

      const prior = await env.AMIZOK_DB.prepare(
        "SELECT id,campaign_id,amount_iqd,method,reference,note,received_by FROM advertiser_payments WHERE idempotency_key=?"
      ).bind(idempotencyKey).first<any>();
      if (prior) {
        if (prior.campaign_id !== campaignId || Number(prior.amount_iqd) !== amount ||
            prior.method !== methodValue || prior.reference !== reference ||
            prior.note !== note || prior.received_by !== me) {
          return reply({ error:"IDEMPOTENCY_KEY_REUSED",message:"مفتاح العملية مستخدم مسبقاً لدفعة مختلفة." },409);
        }
        const [paid, current] = await Promise.all([
          env.AMIZOK_DB.prepare("SELECT COALESCE(SUM(amount_iqd),0) AS total FROM advertiser_payments WHERE campaign_id=? AND status='received'").bind(campaignId).first<any>(),
          env.AMIZOK_DB.prepare("SELECT status,price_iqd FROM ad_campaigns WHERE id=?").bind(campaignId).first<any>()
        ]);
        const totalPaid = Number(paid?.total ?? 0);
        return reply({
          ok:true,duplicate:true,paymentId:prior.id,campaignId,
          status:String(current?.status ?? "unknown"),
          amountIqd:amount,totalPaidIqd:totalPaid,
          remainingIqd:Math.max(0,Number(current?.price_iqd ?? 0)-totalPaid)
        },200);
      }

      const batchResults = await env.AMIZOK_DB.batch([
        env.AMIZOK_DB.prepare(`
          INSERT INTO advertiser_payments
            (id,campaign_id,advertiser_id,amount_iqd,method,reference,note,received_by,idempotency_key)
          SELECT ?,c.id,c.advertiser_id,?,?,?,?,?,?
          FROM ad_campaigns c
          WHERE c.id=? AND c.status IN ('pending_payment','active') AND c.price_iqd>0
            AND c.price_iqd >= (
              SELECT COALESCE(SUM(p.amount_iqd),0) FROM advertiser_payments p
              WHERE p.campaign_id=c.id AND p.status='received'
            ) + ?
        `).bind(id(),amount,methodValue,reference,note,me,idempotencyKey,campaignId,amount),
        env.AMIZOK_DB.prepare(`
          UPDATE ad_campaigns
          SET status='active',starts_at=CURRENT_TIMESTAMP,
              ends_at=datetime(CURRENT_TIMESTAMP,'+' || package_days || ' days'),
              updated_at=CURRENT_TIMESTAMP
          WHERE id=? AND status='pending_payment' AND price_iqd <= (
            SELECT COALESCE(SUM(p.amount_iqd),0) FROM advertiser_payments p
            WHERE p.campaign_id=ad_campaigns.id AND p.status='received'
          )
        `).bind(campaignId)
      ]);
      if (!Number(batchResults[0]?.meta?.changes ?? 0)) {
        return reply({ error:"CAMPAIGN_PAYMENT_CONFLICT",message:"تغيرت حالة الحملة أو تجاوزت الدفعة المبلغ المتبقي. حدّث البيانات وحاول مجدداً." },409);
      }
      const [paid, current, payment] = await Promise.all([
        env.AMIZOK_DB.prepare("SELECT COALESCE(SUM(amount_iqd),0) AS total FROM advertiser_payments WHERE campaign_id=? AND status='received'").bind(campaignId).first<any>(),
        env.AMIZOK_DB.prepare("SELECT status,price_iqd FROM ad_campaigns WHERE id=?").bind(campaignId).first<any>(),
        env.AMIZOK_DB.prepare("SELECT id FROM advertiser_payments WHERE idempotency_key=?").bind(idempotencyKey).first<any>()
      ]);
      const totalPaid = Number(paid?.total ?? 0);
      const price = Number(current?.price_iqd ?? 0);
      return reply({
        ok:true,paymentId:payment?.id ?? null,campaignId,
        status:String(current?.status ?? "unknown"),
        amountIqd:amount,totalPaidIqd:totalPaid,
        remainingIqd:Math.max(0,price-totalPaid)
      },201);
    }

    if (method === "GET" && path === "/admin/overview") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error: "ADMIN_NOT_CONFIGURED" }, 503);
      if (!(await isAdminAccount(env, me))) return reply({ error: "FORBIDDEN" }, 403);
      const [users, videos, openReports, revenue, recentUsers, reports, recentVideos] = await Promise.all([
        env.AMIZOK_DB.prepare("SELECT COUNT(*) AS total FROM users").first<any>(),
        env.AMIZOK_DB.prepare("SELECT COUNT(*) AS total, SUM(CASE WHEN status='published' THEN 1 ELSE 0 END) AS published, SUM(CASE WHEN status IN ('hidden','removed') THEN 1 ELSE 0 END) AS moderated FROM videos").first<any>(),
        env.AMIZOK_DB.prepare("SELECT COUNT(*) AS total FROM reports WHERE status IN ('open','reviewing')").first<any>(),
        env.AMIZOK_DB.prepare("SELECT COALESCE(SUM(creator_earnings_coins),0) AS creator_earnings_coins, COALESCE(SUM(coins_balance),0) AS unspent_coins FROM wallet_accounts").first<any>(),
        env.AMIZOK_DB.prepare("SELECT id,handle,display_name,is_suspended,created_at FROM users ORDER BY created_at DESC LIMIT 20").all<any>(),
        env.AMIZOK_DB.prepare("SELECT r.id,r.target_type,r.target_id,r.reason,r.status,r.created_at,u.handle AS reporter_handle FROM reports r JOIN users u ON u.id=r.reporter_id ORDER BY CASE r.status WHEN 'open' THEN 0 WHEN 'reviewing' THEN 1 ELSE 2 END,r.created_at DESC LIMIT 30").all<any>(),
        env.AMIZOK_DB.prepare("SELECT v.id,v.caption,v.status,v.created_at,u.handle,u.display_name FROM videos v JOIN users u ON u.id=v.user_id ORDER BY v.created_at DESC LIMIT 20").all<any>()
      ]);
      return reply({
        admin: true,
        totals: {
          users: Number(users?.total ?? 0),
          videos: Number(videos?.total ?? 0),
          publishedVideos: Number(videos?.published ?? 0),
          moderatedVideos: Number(videos?.moderated ?? 0),
          openReports: Number(openReports?.total ?? 0),
          creatorEarningsCoins: Number(revenue?.creator_earnings_coins ?? 0),
          unspentCoins: Number(revenue?.unspent_coins ?? 0)
        },
        recentUsers: recentUsers.results ?? [],
        reports: reports.results ?? [],
        recentVideos: recentVideos.results ?? [],
        monetization: {
          adsEnabled: false,
          paidSubscriptionsEnabled: false,
          walletTopUpsEnabled: false,
          creatorPayoutsEnabled: false
        }
      });
    }

    const adminUserMatch = path.match(/^\/admin\/users\/([^/]+)\/suspend$/);
    if (adminUserMatch && method === "POST") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error: "ADMIN_NOT_CONFIGURED" }, 503);
      if (!(await isAdminAccount(env, me))) return reply({ error: "FORBIDDEN" }, 403);
      const targetId = decodeURIComponent(adminUserMatch[1]);
      if (targetId === me) return reply({ error: "CANNOT_SUSPEND_SELF" }, 400);
      const b = await bodyJson(request);
      if (typeof b?.suspended !== "boolean") return reply({ error: "SUSPENSION_VALUE_INVALID" }, 400);
      const result = await env.AMIZOK_DB.prepare("UPDATE users SET is_suspended=? WHERE id=?").bind(b.suspended ? 1 : 0, targetId).run();
      if (!result.meta.changes) return reply({ error: "USER_NOT_FOUND" }, 404);
      return reply({ ok: true, userId: targetId, suspended: b.suspended });
    }

    const adminReportMatch = path.match(/^\/admin\/reports\/([^/]+)$/);
    if (adminReportMatch && method === "POST") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error: "ADMIN_NOT_CONFIGURED" }, 503);
      if (!(await isAdminAccount(env, me))) return reply({ error: "FORBIDDEN" }, 403);
      const reportId = decodeURIComponent(adminReportMatch[1]);
      const b = await bodyJson(request);
      const status = String(b?.status ?? "");
      if (!["reviewing", "resolved", "dismissed"].includes(status)) return reply({ error: "REPORT_STATUS_INVALID" }, 400);
      const result = await env.AMIZOK_DB.prepare("UPDATE reports SET status=? WHERE id=?").bind(status, reportId).run();
      if (!result.meta.changes) return reply({ error: "REPORT_NOT_FOUND" }, 404);
      return reply({ ok: true, reportId, status });
    }

    const adminVideoMatch = path.match(/^\/admin\/videos\/([^/]+)\/moderate$/);
    if (adminVideoMatch && method === "POST") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      if (!String(env.ADMIN_HANDLES ?? "").trim()) return reply({ error: "ADMIN_NOT_CONFIGURED" }, 503);
      if (!(await isAdminAccount(env, me))) return reply({ error: "FORBIDDEN" }, 403);
      const videoId = decodeURIComponent(adminVideoMatch[1]);
      const b = await bodyJson(request);
      const status = String(b?.status ?? "");
      if (!["published", "hidden", "removed"].includes(status)) return reply({ error: "VIDEO_STATUS_INVALID" }, 400);
      const result = await env.AMIZOK_DB.prepare("UPDATE videos SET status=? WHERE id=?").bind(status, videoId).run();
      if (!result.meta.changes) return reply({ error: "VIDEO_NOT_FOUND" }, 404);
      return reply({ ok: true, videoId, status });
    }

    if (method === "POST" && path === "/auth/register") {
      const b = await bodyJson(request); if (!b) return reply({ error: "INVALID_JSON" }, 400);
      const handle = String(b.handle ?? "").trim().replace(/^@/, "").toLowerCase();
      const displayName = String(b.displayName ?? handle).trim().slice(0, 40);
      const email = b.email ? String(b.email).trim().toLowerCase() : null;
      const password = String(b.password ?? "");
      if (!handleOk(handle) || !displayName || password.length < 8 || password.length > 128) return reply({ error: "INPUT_INVALID", message: "اسم المستخدم 2-24 حرفاً وكلمة المرور 8 أحرف على الأقل" }, 400);
      if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return reply({ error: "EMAIL_INVALID" }, 400);
      const userId = id();
      let passwordHash: string;
      try {
        passwordHash = await hashPassword(password);
      } catch (error) {
        const detail = error instanceof Error ? error.message : String(error);
        console.error("AUTH_REGISTER_PASSWORD_HASH_FAILED", detail);
        return reply({ error: "PASSWORD_PROCESSING_FAILED", message: "تعذر تجهيز كلمة المرور. حاول مرة ثانية." }, 500);
      }
      try {
        await env.AMIZOK_DB.prepare("INSERT INTO users (id,handle,display_name,email,password_hash) VALUES (?,?,?,?,?)")
          .bind(userId, handle, displayName, email, passwordHash).run();
      } catch (error) {
        const detail = error instanceof Error ? error.message : String(error);
        console.error("AUTH_REGISTER_DATABASE_FAILED", detail);
        if (/UNIQUE constraint failed:\s*users\.(handle|email)/i.test(detail)) {
          return reply({ error: "ACCOUNT_EXISTS", message: "اسم المستخدم أو البريد مستخدم مسبقاً" }, 409);
        }
        return reply({ error: "REGISTRATION_DATABASE_FAILED", message: "تعذر حفظ الحساب في قاعدة البيانات. حاول مرة ثانية لاحقاً." }, 500);
      }
      try {
        return reply({ token: await issueToken(userId, env.SESSION_SECRET), user: { id: userId, handle, displayName, email } }, 201);
      } catch (error) {
        const detail = error instanceof Error ? error.message : String(error);
        console.error("AUTH_REGISTER_TOKEN_FAILED", detail);
        return reply({ error: "SESSION_CREATION_FAILED", message: "تم إنشاء الحساب لكن تعذر تسجيل الدخول تلقائياً. سجّل الدخول." }, 500);
      }
    }

    if (method === "POST" && path === "/auth/login") {
      const b = await bodyJson(request); if (!b) return reply({ error: "INVALID_JSON" }, 400);
      const identity = String(b.identity ?? "").trim().toLowerCase();
      const password = String(b.password ?? "");
      if (!identity || !password) return reply({ error: "INPUT_REQUIRED" }, 400);
      const user = await env.AMIZOK_DB.prepare("SELECT id,handle,display_name,email,password_hash,is_suspended FROM users WHERE lower(handle)=? OR lower(email)=? LIMIT 1")
        .bind(identity.replace(/^@/, ""), identity).first<any>();
      if (!user?.password_hash || !(await checkPassword(password, user.password_hash))) return reply({ error: "LOGIN_FAILED" }, 401);
      if (Number(user.is_suspended ?? 0) === 1) return reply({ error: "ACCOUNT_SUSPENDED", message: "تم إيقاف هذا الحساب من الإدارة. تواصل مع الدعم للمراجعة." }, 403);
      return reply({ token: await issueToken(user.id, env.SESSION_SECRET), user: { id: user.id, handle: user.handle, displayName: user.display_name, email: user.email } });
    }

    if (method === "POST" && path === "/auth/google/nonce") {
      const nonce = b64(crypto.getRandomValues(new Uint8Array(32)));
      const expiresAt = Math.floor(Date.now() / 1000) + 300;
      await env.AMIZOK_DB.prepare("DELETE FROM google_auth_nonces WHERE expires_at < ?")
        .bind(Math.floor(Date.now() / 1000)).run();
      await env.AMIZOK_DB.prepare("INSERT INTO google_auth_nonces (nonce,expires_at) VALUES (?,?)")
        .bind(nonce, expiresAt).run();
      return reply({ nonce, expiresIn: 300 });
    }

    if (method === "POST" && path === "/auth/google") {
      if (!env.GOOGLE_WEB_CLIENT_ID) return reply({ error: "GOOGLE_AUTH_NOT_CONFIGURED" }, 503);
      const b = await bodyJson(request);
      const idToken = String(b?.idToken ?? "");
      const nonce = String(b?.nonce ?? "");
      if (!idToken || !nonce || nonce.length > 200) return reply({ error: "GOOGLE_INPUT_INVALID" }, 400);
      let google: { sub: string; email: string; name: string };
      try {
        google = await verifyGoogleIdToken(idToken, env.GOOGLE_WEB_CLIENT_ID, nonce);
      } catch (error) {
        const reason = error instanceof Error ? error.message : "GOOGLE_TOKEN_INVALID";
        console.warn("GOOGLE_AUTH_REJECTED", reason);
        return reply({ error: "GOOGLE_TOKEN_INVALID", message: "تعذر التحقق من حساب Google. حاول مرة ثانية." }, 401);
      }
      const now = Math.floor(Date.now() / 1000);
      const consumed = await env.AMIZOK_DB.prepare(
        "DELETE FROM google_auth_nonces WHERE nonce=? AND expires_at>=?"
      ).bind(nonce, now).run();
      if (!consumed.meta.changes) return reply({ error: "GOOGLE_NONCE_EXPIRED", message: "انتهت صلاحية محاولة تسجيل Google. حاول مرة ثانية." }, 401);

      let linked = await env.AMIZOK_DB.prepare(
        "SELECT u.id,u.handle,u.display_name,u.email,u.is_suspended FROM auth_identities a JOIN users u ON u.id=a.user_id WHERE a.provider='google' AND a.provider_subject=?"
      ).bind(google.sub).first<any>();

      if (!linked) {
        let user = await env.AMIZOK_DB.prepare(
          "SELECT id,handle,display_name,email,is_suspended FROM users WHERE lower(email)=? LIMIT 1"
        ).bind(google.email).first<any>();
        if (!user) {
          const local = google.email.split("@")[0].toLowerCase().replace(/[^a-z0-9_]/g, "").slice(0, 14) || "user";
          for (let attempt = 0; attempt < 8 && !user; attempt++) {
            const suffix = (google.sub.replace(/[^a-z0-9]/gi, "").slice(-6) + attempt.toString(36)).toLowerCase();
            const handle = (local.slice(0, 24 - suffix.length - 1) + "_" + suffix).slice(0, 24);
            const candidateId = id();
            await env.AMIZOK_DB.prepare(
              "INSERT OR IGNORE INTO users (id,handle,display_name,email,password_hash) VALUES (?,?,?,?,NULL)"
            ).bind(candidateId, handle, google.name || local, google.email).run();
            user = await env.AMIZOK_DB.prepare(
              "SELECT id,handle,display_name,email FROM users WHERE lower(email)=? LIMIT 1"
            ).bind(google.email).first<any>();
          }
        }
        if (!user) return reply({ error: "GOOGLE_ACCOUNT_CREATE_FAILED", message: "تعذر إنشاء حساب AMIZOK. حاول مرة ثانية." }, 500);
        await env.AMIZOK_DB.prepare(
          "INSERT OR IGNORE INTO auth_identities (provider,provider_subject,user_id) VALUES ('google',?,?)"
        ).bind(google.sub, user.id).run();
        linked = await env.AMIZOK_DB.prepare(
          "SELECT u.id,u.handle,u.display_name,u.email,u.is_suspended FROM auth_identities a JOIN users u ON u.id=a.user_id WHERE a.provider='google' AND a.provider_subject=?"
        ).bind(google.sub).first<any>();
        if (!linked || linked.id !== user.id) {
          return reply({ error: "GOOGLE_ACCOUNT_LINK_CONFLICT", message: "حساب Google مرتبط بحساب AMIZOK آخر." }, 409);
        }
      }
      if (Number(linked.is_suspended ?? 0) === 1) return reply({ error: "ACCOUNT_SUSPENDED", message: "تم إيقاف هذا الحساب من الإدارة. تواصل مع الدعم للمراجعة." }, 403);
      return reply({
        token: await issueToken(linked.id, env.SESSION_SECRET),
        user: { id: linked.id, handle: linked.handle, displayName: linked.display_name, email: linked.email }
      });
    }

    if (method === "POST" && path === "/auth/change-password") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const b = await bodyJson(request);
      const currentPassword = String(b?.currentPassword ?? "");
      const newPassword = String(b?.newPassword ?? "");
      if (newPassword.length < 8 || newPassword.length > 128) return reply({ error:"NEW_PASSWORD_INVALID" },400);
      const user = await env.AMIZOK_DB.prepare("SELECT password_hash FROM users WHERE id=?").bind(me).first<any>();
      if (!user?.password_hash || !(await checkPassword(currentPassword,user.password_hash))) {
        return reply({ error:"CURRENT_PASSWORD_INCORRECT" },401);
      }
      await env.AMIZOK_DB.prepare("UPDATE users SET password_hash=? WHERE id=?").bind(await hashPassword(newPassword),me).run();
      return reply({ ok:true });
    }

    if (method === "DELETE" && path === "/account") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const b = await bodyJson(request);
      const password = String(b?.password ?? "");
      const user = await env.AMIZOK_DB.prepare("SELECT password_hash FROM users WHERE id=?").bind(me).first<any>();
      let reauthenticated = !!user?.password_hash && !!password && await checkPassword(password,user.password_hash);
      // Google-only accounts have no local password. Require a fresh Google ID token
      // bound to a one-time server nonce and the exact Google identity linked to this user.
      const idToken = String(b?.idToken ?? "");
      const nonce = String(b?.nonce ?? "");
      if (!reauthenticated && idToken && nonce && nonce.length <= 200 && env.GOOGLE_WEB_CLIENT_ID) {
        let google: { sub: string; email: string; name: string };
        try {
          google = await verifyGoogleIdToken(idToken,env.GOOGLE_WEB_CLIENT_ID,nonce);
        } catch {
          return reply({ error:"GOOGLE_REAUTH_FAILED",message:"تعذر التحقق من حساب Google. حاول مرة ثانية." },401);
        }
        const now = Math.floor(Date.now()/1000);
        const consumed = await env.AMIZOK_DB.prepare(
          "DELETE FROM google_auth_nonces WHERE nonce=? AND expires_at>=?"
        ).bind(nonce,now).run();
        if (!consumed.meta.changes) return reply({ error:"GOOGLE_NONCE_EXPIRED" },401);
        const identity = await env.AMIZOK_DB.prepare(
          "SELECT user_id FROM auth_identities WHERE provider='google' AND provider_subject=?"
        ).bind(google.sub).first<any>();
        reauthenticated = identity?.user_id === me;
      }
      if (!reauthenticated) return reply({ error:"ACCOUNT_REAUTH_REQUIRED",message:"أكد هويتك بكلمة المرور أو بحساب Google المرتبط بهذا الحساب." },401);
      // Queue all owned objects and delete the account in one D1 batch. Storage
      // outages must never strand an account deletion halfway through; queued keys
      // remain durable and the scheduled worker retries them until storage confirms.
      await env.AMIZOK_DB.batch([
        env.AMIZOK_DB.prepare(`
          INSERT OR IGNORE INTO media_deletion_queue (media_key)
          SELECT media_key FROM videos WHERE user_id=? AND media_key IS NOT NULL
          UNION ALL
          SELECT thumbnail_key AS media_key FROM videos WHERE user_id=? AND thumbnail_key IS NOT NULL
          UNION ALL
          SELECT media_key FROM stories WHERE user_id=? AND media_key IS NOT NULL
          UNION ALL
          SELECT avatar_key AS media_key FROM users WHERE id=? AND avatar_key IS NOT NULL
          UNION ALL
          SELECT media_key FROM advertiser_media WHERE advertiser_id=? AND media_key IS NOT NULL
          UNION ALL
          SELECT media_key FROM sounds WHERE creator_id=? AND media_key IS NOT NULL
        `).bind(me,me,me,me,me,me),
        env.AMIZOK_DB.prepare("DELETE FROM users WHERE id=?").bind(me),
        env.AMIZOK_DB.prepare("DELETE FROM conversations WHERE NOT EXISTS (SELECT 1 FROM conversation_members WHERE conversation_id=conversations.id)")
      ]);
      await purgeQueuedMedia(env).catch(error => console.error("ACCOUNT_MEDIA_DELETE_QUEUED", error));
      return reply({ ok:true, accountDeleted:true });
    }

    if (method === "GET" && path === "/auth/me") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const user = await env.AMIZOK_DB.prepare("SELECT id,handle,display_name,email,bio,is_private,avatar_key,created_at FROM users WHERE id=?").bind(me).first<any>();
      if (!user) return reply({ error: "USER_NOT_FOUND" }, 404);
      const { avatar_key, ...publicUser } = user;
      return reply({ user: { ...publicUser, avatar_url: avatar_key ? "/profile/avatar" : null } });
    }

    if (method === "GET" && path === "/search") {
      const query = (url.searchParams.get("q") ?? "").trim().slice(0,80);
      if (query.length < 2) return reply({ users:[], videos:[] });
      const escapedQuery = query.replace(/[\\%_]/g, (ch) => "\\" + ch);
      const pattern = "%" + escapedQuery + "%";
      const prefixPattern = escapedQuery + "%";
      const users = await env.AMIZOK_DB.prepare(
        "SELECT id,handle,display_name,CASE WHEN is_private=1 AND (? IS NULL OR id<>?) AND NOT EXISTS(SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=users.id AND f.status='accepted') THEN '' ELSE bio END AS bio,is_private FROM users WHERE (lower(handle) LIKE lower(?) ESCAPE '\\' OR lower(display_name) LIKE lower(?) ESCAPE '\\') AND (? IS NULL OR id<>?) ORDER BY CASE WHEN lower(handle)=lower(?) THEN 0 WHEN lower(handle) LIKE lower(?) ESCAPE '\\' THEN 1 WHEN lower(display_name)=lower(?) THEN 2 WHEN lower(display_name) LIKE lower(?) ESCAPE '\\' THEN 3 ELSE 4 END, lower(handle) LIMIT 20"
      ).bind(me,me,me,pattern,pattern,me,me,query,prefixPattern,query,prefixPattern).all();
      const videos = await env.AMIZOK_DB.prepare(`
        SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.media_type,v.duration_ms,v.created_at,
          u.handle,u.display_name,
          (SELECT COUNT(*) FROM likes l WHERE l.video_id=v.id) AS like_count,
          (SELECT COUNT(*) FROM comments c WHERE c.video_id=v.id) AS comment_count,
          (SELECT COUNT(*) FROM video_shares vs WHERE vs.video_id=v.id) AS share_count
        FROM videos v JOIN users u ON u.id=v.user_id
        WHERE v.status='published' AND v.visibility='public' AND v.caption LIKE ? ESCAPE '\\'
          AND (u.is_private=0 OR u.id=? OR EXISTS(
            SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=u.id AND f.status='accepted'
          ))
          AND (? IS NULL OR NOT EXISTS(SELECT 1 FROM blocks b WHERE b.blocker_id=? AND b.blocked_id=u.id)
            AND NOT EXISTS(SELECT 1 FROM blocks b2 WHERE b2.blocker_id=u.id AND b2.blocked_id=?))
        ORDER BY v.created_at DESC LIMIT 30
      `).bind(pattern,me,me,me,me,me).all();
      return reply({ users:users.results ?? [], videos:videos.results ?? [] });
    }

    if (method === "GET" && path === "/trending") {
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.media_type,v.duration_ms,v.created_at,
          u.handle,u.display_name,
          (SELECT COUNT(*) FROM likes l WHERE l.video_id=v.id) AS like_count,
          (SELECT COUNT(*) FROM comments c WHERE c.video_id=v.id) AS comment_count,
          (SELECT COUNT(*) FROM video_shares vs WHERE vs.video_id=v.id) AS share_count
        FROM videos v JOIN users u ON u.id=v.user_id
        WHERE v.status='published' AND v.visibility='public'
          AND v.created_at >= datetime('now','-7 days')
          AND (u.is_private=0 OR u.id=? OR EXISTS(
            SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=u.id AND f.status='accepted'
          ))
          AND (? IS NULL OR NOT EXISTS(SELECT 1 FROM blocks b WHERE b.blocker_id=? AND b.blocked_id=u.id)
            AND NOT EXISTS(SELECT 1 FROM blocks b2 WHERE b2.blocker_id=u.id AND b2.blocked_id=?))
        ORDER BY (like_count*2 + comment_count*3) DESC,v.created_at DESC LIMIT 30
      `).bind(me,me,me,me,me).all();
      return reply({ videos:rows.results ?? [] });
    }

    if (method === "GET" && path === "/feed") {
      const limit = boundedQueryInteger(url, "limit", 15, 1, 30);
      const feedMode = url.searchParams.get("tab") === "following" ? "following" : "for_you";
      if (feedMode === "following" && !me) return reply({ error:"UNAUTHORIZED" },401);
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.media_type,v.duration_ms,v.created_at,
          u.id AS user_id,u.handle,u.display_name,
          (SELECT COUNT(*) FROM likes l WHERE l.video_id=v.id) AS like_count,
          (SELECT COUNT(*) FROM comments c WHERE c.video_id=v.id) AS comment_count,
          (SELECT COUNT(*) FROM video_shares vs WHERE vs.video_id=v.id) AS share_count,
          CASE WHEN ? IS NULL THEN 0 ELSE EXISTS(SELECT 1 FROM likes l2 WHERE l2.video_id=v.id AND l2.user_id=?) END AS liked
        FROM videos v JOIN users u ON u.id=v.user_id
        WHERE v.status='published' AND v.visibility='public'
          AND (? IS NULL OR NOT EXISTS(SELECT 1 FROM blocks b WHERE b.blocker_id=? AND b.blocked_id=u.id)
            AND NOT EXISTS(SELECT 1 FROM blocks b2 WHERE b2.blocker_id=u.id AND b2.blocked_id=?))
          AND (u.is_private=0 OR u.id=? OR EXISTS(
            SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=u.id AND f.status='accepted'
          ))
          AND (? <> 'following' OR EXISTS(
            SELECT 1 FROM follows f2 WHERE f2.follower_id=? AND f2.followed_id=u.id AND f2.status='accepted'
          ))
        ORDER BY v.created_at DESC LIMIT ?`).bind(me, me, me, me, me, me, me, feedMode, me, limit).all();
      return reply({ videos: rows.results ?? [] });
    }

    if (method === "POST" && path === "/profile/avatar") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      if (!env.SUPABASE_URL || !env.SUPABASE_SECRET_KEY) return reply({ error:"MEDIA_STORAGE_NOT_CONFIGURED" },503);
      const contentType = request.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase() ?? "";
      const extensions: Record<string,string> = { "image/jpeg":"jpg", "image/png":"png", "image/webp":"webp" };
      const extension = extensions[contentType];
      const size = Number(request.headers.get("Content-Length") ?? 0);
      if (!extension || !Number.isSafeInteger(size) || size < 1 || size > 5 * 1024 * 1024 || !request.body) {
        return reply({ error:"AVATAR_UPLOAD_INVALID", message:"الصورة يجب أن تكون JPG أو PNG أو WebP وبحجم لا يتجاوز 5 ميغابايت." },400);
      }
      const avatarKey = "avatars/" + me + "/" + id() + "." + extension;
      const previous = await env.AMIZOK_DB.prepare("SELECT avatar_key FROM users WHERE id=?").bind(me).first<any>();
      try {
        // Enforce the actual avatar stream length, not only the client-supplied
        // Content-Length, and keep memory bounded to the 5 MiB avatar limit.
        const avatarReader = request.body!.getReader();
        const avatarBytes = new Uint8Array(size);
        let receivedBytes = 0;
        try {
          while (true) {
            const chunk = await avatarReader.read();
            if (chunk.done) break;
            if (receivedBytes + chunk.value.byteLength > size || receivedBytes + chunk.value.byteLength > 5 * 1024 * 1024) {
              await avatarReader.cancel().catch(() => {});
              throw new Error("AVATAR_UPLOAD_SIZE_MISMATCH");
            }
            avatarBytes.set(chunk.value, receivedBytes);
            receivedBytes += chunk.value.byteLength;
          }
        } finally {
          avatarReader.releaseLock();
        }
        if (receivedBytes !== size) throw new Error("AVATAR_UPLOAD_SIZE_MISMATCH");
        const stored = await fetch(storageObjectUrl(env,avatarKey), {
          method:"POST",
          headers:(() => { const h=storageHeaders(env,contentType); h.set("x-upsert","false"); h.set("cache-control","3600"); return h; })(),
          body:avatarBytes
        });
        if (!stored.ok) throw new Error("AVATAR_STORAGE_UPLOAD_FAILED");
        await env.AMIZOK_DB.prepare("UPDATE users SET avatar_key=? WHERE id=?").bind(avatarKey,me).run();
      } catch {
        // If storage accepted the object but the profile update failed, remove
        // the unreferenced object so failed avatar changes do not leak storage.
        await deleteMediaObjects(env,[avatarKey]).catch(()=>{});
        return reply({ error:"AVATAR_UPLOAD_FAILED" },500);
      }
      if (previous?.avatar_key) await deleteMediaObjects(env,[String(previous.avatar_key)]).catch(()=>{});
      return reply({ ok:true, avatar_url:"/profile/avatar" });
    }

    if (method === "GET" && path === "/profile/avatar") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const user = await env.AMIZOK_DB.prepare("SELECT avatar_key FROM users WHERE id=?").bind(me).first<any>();
      if (!user?.avatar_key) return reply({ error:"AVATAR_NOT_FOUND" },404);
      const media = await fetch(storageObjectUrl(env,String(user.avatar_key)),{headers:storageHeaders(env)});
      if (!media.ok || !media.body) return reply({ error:"AVATAR_NOT_FOUND" },404);
      return new Response(media.body,{status:200,headers:{
        "Content-Type":media.headers.get("Content-Type") ?? "image/jpeg",
        "Cache-Control":"private, max-age=300",
        "Access-Control-Allow-Origin":"*"
      }});
    }

    const userAvatarMatch = path.match(/^\/users\/([^/]+)\/avatar$/);
    if (userAvatarMatch && method === "GET") {
      if (!env.SUPABASE_URL || !env.SUPABASE_SECRET_KEY) return reply({ error:"MEDIA_STORAGE_NOT_CONFIGURED" },503);
      const handle = decodeURIComponent(userAvatarMatch[1]).replace(/^@/,"").toLowerCase();
      const user = await env.AMIZOK_DB.prepare("SELECT id,avatar_key,is_private FROM users WHERE lower(handle)=?").bind(handle).first<any>();
      if (!user?.avatar_key) return reply({ error:"AVATAR_NOT_FOUND" },404);
      if (me && me !== user.id) {
        const blocked = await env.AMIZOK_DB.prepare("SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)").bind(me,user.id,user.id,me).first();
        if (blocked) return reply({ error:"AVATAR_NOT_FOUND" },404);
      }
      const follows = me ? await env.AMIZOK_DB.prepare("SELECT status FROM follows WHERE follower_id=? AND followed_id=?").bind(me,user.id).first<any>() : null;
      if (user.is_private && me !== user.id && follows?.status !== "accepted") return reply({ error:"AVATAR_NOT_FOUND" },404);
      const media = await fetch(storageObjectUrl(env,String(user.avatar_key)),{headers:storageHeaders(env)});
      if (!media.ok || !media.body) return reply({ error:"AVATAR_NOT_FOUND" },404);
      return new Response(media.body,{status:200,headers:{
        "Content-Type":media.headers.get("Content-Type") ?? "image/jpeg",
        "Cache-Control":"private, max-age=300",
        "Access-Control-Allow-Origin":"*"
      }});
    }

    if (method === "GET" && path.startsWith("/users/")) {
      const handle = decodeURIComponent(path.slice(7)).replace(/^@/, "").toLowerCase();
      const user = await env.AMIZOK_DB.prepare("SELECT id,handle,display_name,bio,is_private,avatar_key,created_at FROM users WHERE lower(handle)=?").bind(handle).first<any>();
      if (!user) return reply({ error: "USER_NOT_FOUND" }, 404);
      const blocked = me ? await env.AMIZOK_DB.prepare("SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)").bind(me,user.id,user.id,me).first() : null;
      if (blocked) return reply({ error: "PROFILE_UNAVAILABLE" }, 404);
      const follows = me ? await env.AMIZOK_DB.prepare("SELECT status FROM follows WHERE follower_id=? AND followed_id=?").bind(me,user.id).first<any>() : null;
      if (me && me !== user.id) {
        await env.AMIZOK_DB.prepare("INSERT OR IGNORE INTO profile_visits (profile_id,visitor_id,visit_day) VALUES (?,?,date('now'))").bind(user.id,me).run();
      }
      const allowed = !user.is_private || me === user.id || follows?.status === "accepted";
      const canSeeFollowersVideos = me === user.id || follows?.status === "accepted" ? 1 : 0;
      const canSeePrivateVideos = me === user.id ? 1 : 0;
      const counts = await env.AMIZOK_DB.prepare("SELECT (SELECT COUNT(*) FROM videos WHERE user_id=? AND status='published' AND (visibility='public' OR (visibility='followers' AND ?) OR (visibility='private' AND ?))) videos,(SELECT COUNT(*) FROM follows WHERE followed_id=? AND status='accepted') followers,(SELECT COUNT(*) FROM follows WHERE follower_id=? AND status='accepted') following,(SELECT COUNT(*) FROM profile_visits WHERE profile_id=?) profile_views").bind(user.id,canSeeFollowersVideos,canSeePrivateVideos,user.id,user.id,user.id).first();
      const videos = allowed ? await env.AMIZOK_DB.prepare("SELECT id,caption,'/videos/' || id || '/media' AS media_url,media_type,duration_ms,created_at FROM videos WHERE user_id=? AND status='published' AND (visibility='public' OR (visibility='followers' AND ?) OR visibility='private' AND ?) ORDER BY created_at DESC LIMIT 30").bind(user.id, me === user.id || follows?.status === "accepted" ? 1 : 0, me === user.id ? 1 : 0).all() : { results: [] };
      const { avatar_key, ...publicUser } = user;
      return reply({ user: { ...publicUser, avatar_url: avatar_key ? "/users/" + user.handle + "/avatar" : null }, counts, followStatus: follows?.status ?? null, videos: videos.results ?? [], restricted: !allowed });
    }

    if (method === "POST" && path === "/profile") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request); if (!b) return reply({ error: "INVALID_JSON" }, 400);
      const displayName = b.displayName === undefined ? null : String(b.displayName).trim().slice(0,40);
      const bio = b.bio === undefined ? null : String(b.bio).slice(0,160);
      const isPrivate = b.isPrivate === undefined ? null : (b.isPrivate ? 1 : 0);
      if (displayName !== null && !displayName) return reply({ error: "DISPLAY_NAME_REQUIRED" }, 400);
      await env.AMIZOK_DB.prepare("UPDATE users SET display_name=COALESCE(?,display_name),bio=COALESCE(?,bio),is_private=COALESCE(?,is_private) WHERE id=?")
        .bind(displayName,bio,isPrivate,me).run();
      return reply({ ok: true });
    }

    if (method === "POST" && path === "/follow") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request); if (!b?.handle) return reply({ error: "HANDLE_REQUIRED" }, 400);
      const target = await env.AMIZOK_DB.prepare("SELECT id,is_private FROM users WHERE lower(handle)=?").bind(String(b.handle).replace(/^@/,"").toLowerCase()).first<any>();
      if (!target) return reply({ error: "USER_NOT_FOUND" }, 404);
      if (target.id === me) return reply({ error: "CANNOT_FOLLOW_SELF" }, 400);
      const blocked = await env.AMIZOK_DB.prepare("SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)").bind(me,target.id,target.id,me).first();
      if (blocked) return reply({ error: "FOLLOW_UNAVAILABLE" }, 403);
      const previousFollow = await env.AMIZOK_DB.prepare("SELECT status FROM follows WHERE follower_id=? AND followed_id=?").bind(me,target.id).first<any>();
      // Re-tapping Follow on a private account must not downgrade an already accepted relationship.
      const status = target.is_private && previousFollow?.status !== "accepted" ? "pending" : "accepted";
      await env.AMIZOK_DB.prepare("INSERT INTO follows (follower_id,followed_id,status) VALUES (?,?,?) ON CONFLICT(follower_id,followed_id) DO UPDATE SET status=excluded.status").bind(me,target.id,status).run();
      if (previousFollow?.status !== status) {
        await env.AMIZOK_DB.prepare("INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES (?,?,?,?,?)")
          .bind(id(),target.id,me,status === "pending" ? "follow_request" : "follow",me).run();
      }
      return reply({ ok: true, status });
    }

    if (method === "DELETE" && path === "/follow") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request); if (!b?.handle) return reply({ error: "HANDLE_REQUIRED" }, 400);
      await env.AMIZOK_DB.prepare("DELETE FROM follows WHERE follower_id=? AND followed_id=(SELECT id FROM users WHERE lower(handle)=?)").bind(me,String(b.handle).replace(/^@/,"").toLowerCase()).run();
      return reply({ ok: true });
    }

    if (method === "GET" && path === "/follow/requests") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const rows = await env.AMIZOK_DB.prepare(
        "SELECT u.id,u.handle,u.display_name,f.created_at FROM follows f JOIN users u ON u.id=f.follower_id WHERE f.followed_id=? AND f.status='pending' ORDER BY f.created_at DESC LIMIT 100"
      ).bind(me).all();
      return reply({ requests: rows.results ?? [] });
    }

    if (method === "POST" && path === "/follow/requests") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request);
      const handle = String(b?.handle ?? "").replace(/^@/, "").toLowerCase();
      const action = String(b?.action ?? "");
      if (!handle || !["accept","decline"].includes(action)) return reply({ error: "REQUEST_ACTION_INVALID" }, 400);
      const requester = await env.AMIZOK_DB.prepare("SELECT id FROM users WHERE lower(handle)=?").bind(handle).first<any>();
      if (!requester) return reply({ error: "REQUEST_NOT_FOUND" }, 404);
      if (action === "accept") {
        const result = await env.AMIZOK_DB.prepare("UPDATE follows SET status='accepted' WHERE follower_id=? AND followed_id=? AND status='pending'").bind(requester.id,me).run();
        if (!result.meta.changes) return reply({ error: "REQUEST_NOT_FOUND" }, 404);
        await env.AMIZOK_DB.prepare("INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES (?,?,?,?,?)")
          .bind(id(),requester.id,me,"follow_accepted",me).run();
      } else {
        const result = await env.AMIZOK_DB.prepare("DELETE FROM follows WHERE follower_id=? AND followed_id=? AND status='pending'").bind(requester.id,me).run();
        if (!result.meta.changes) return reply({ error: "REQUEST_NOT_FOUND" }, 404);
      }
      return reply({ ok: true, action });
    }

    if (method === "GET" && path === "/conversations") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT c.id,c.created_at,
          (SELECT m.body FROM messages m WHERE m.conversation_id=c.id ORDER BY m.created_at DESC LIMIT 1) AS last_message,
          (SELECT m.created_at FROM messages m WHERE m.conversation_id=c.id ORDER BY m.created_at DESC LIMIT 1) AS last_message_at,
          (SELECT u.handle FROM conversation_members cm JOIN users u ON u.id=cm.user_id
            WHERE cm.conversation_id=c.id AND cm.user_id<>? LIMIT 1) AS other_handle,
          (SELECT u.display_name FROM conversation_members cm JOIN users u ON u.id=cm.user_id
            WHERE cm.conversation_id=c.id AND cm.user_id<>? LIMIT 1) AS other_display_name
        FROM conversations c JOIN conversation_members mine ON mine.conversation_id=c.id
        WHERE mine.user_id=?
          AND NOT EXISTS (
            SELECT 1 FROM conversation_members other_member
            JOIN blocks b ON
              (b.blocker_id=mine.user_id AND b.blocked_id=other_member.user_id)
              OR (b.blocker_id=other_member.user_id AND b.blocked_id=mine.user_id)
            WHERE other_member.conversation_id=c.id AND other_member.user_id<>mine.user_id
          )
        ORDER BY COALESCE(last_message_at,c.created_at) DESC LIMIT 100
      `).bind(me,me,me).all();
      return reply({ conversations: rows.results ?? [] });
    }

    const conversationDeleteMatch = path.match(/^\/conversations\/([^/]+)$/);
    if (conversationDeleteMatch && method === "DELETE") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const conversationId = decodeURIComponent(conversationDeleteMatch[1]);
      const member = await env.AMIZOK_DB.prepare(
        "SELECT 1 FROM conversation_members WHERE conversation_id=? AND user_id=?"
      ).bind(conversationId, me).first();
      // DELETE is retry-safe: a previous request may have removed this member
      // before the client lost the success response.
      if (!member) return reply({ ok:true,alreadyDeleted:true });
      await env.AMIZOK_DB.batch([
        env.AMIZOK_DB.prepare(
          "UPDATE conversations SET direct_pair_key=NULL WHERE id=?"
        ).bind(conversationId),
        env.AMIZOK_DB.prepare(
          "DELETE FROM conversation_members WHERE conversation_id=? AND user_id=?"
        ).bind(conversationId, me),
        env.AMIZOK_DB.prepare(
          "DELETE FROM conversations WHERE id=? AND NOT EXISTS (SELECT 1 FROM conversation_members WHERE conversation_id=?)"
        ).bind(conversationId, conversationId)
      ]);
      return reply({ ok: true });
    }

    if (method === "POST" && path === "/conversations") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request);
      const handle = String(b?.handle ?? "").replace(/^@/, "").toLowerCase();
      if (!handle) return reply({ error: "HANDLE_REQUIRED" }, 400);
      const other = await env.AMIZOK_DB.prepare("SELECT id,handle FROM users WHERE lower(handle)=?").bind(handle).first<any>();
      if (!other || other.id === me) return reply({ error: "USER_UNAVAILABLE" }, 404);
      const blocked = await env.AMIZOK_DB.prepare(
        "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
      ).bind(me,other.id,other.id,me).first();
      if (blocked) return reply({ error: "MESSAGING_UNAVAILABLE" }, 403);
      const directPairKey = [me,other.id].sort().join(":");
      let conversation = await env.AMIZOK_DB.prepare(
        "SELECT id FROM conversations WHERE direct_pair_key=?"
      ).bind(directPairKey).first<any>();
      if (!conversation) {
        // Reuse a legacy direct conversation if one exists, then claim its unique pair key.
        conversation = await env.AMIZOK_DB.prepare(`
          SELECT c.id FROM conversations c
          WHERE EXISTS(SELECT 1 FROM conversation_members a WHERE a.conversation_id=c.id AND a.user_id=?)
            AND EXISTS(SELECT 1 FROM conversation_members b WHERE b.conversation_id=c.id AND b.user_id=?)
            AND (SELECT COUNT(*) FROM conversation_members x WHERE x.conversation_id=c.id)=2
          ORDER BY c.created_at ASC,c.id ASC LIMIT 1
        `).bind(me,other.id).first<any>();
      }
      if (conversation) {
        await env.AMIZOK_DB.prepare(
          "UPDATE conversations SET direct_pair_key=? WHERE id=? AND direct_pair_key IS NULL"
        ).bind(directPairKey,conversation.id).run();
        conversation = await env.AMIZOK_DB.prepare(
          "SELECT id FROM conversations WHERE direct_pair_key=?"
        ).bind(directPairKey).first<any>() ?? conversation;
      } else {
        const conversationId = id();
        await env.AMIZOK_DB.prepare(
          "INSERT OR IGNORE INTO conversations (id,direct_pair_key) VALUES (?,?)"
        ).bind(conversationId,directPairKey).run();
        conversation = await env.AMIZOK_DB.prepare(
          "SELECT id FROM conversations WHERE direct_pair_key=?"
        ).bind(directPairKey).first<any>();
        if (!conversation) return reply({ error:"CONVERSATION_CREATE_FAILED" },409);
        if (conversation.id === conversationId) {
          await env.AMIZOK_DB.prepare("INSERT INTO conversation_members (conversation_id,user_id) VALUES (?,?),(?,?)")
            .bind(conversationId,me,conversationId,other.id).run();
        }
      }
      return reply({ conversationId: conversation.id, otherHandle: other.handle }, 201);
    }

    const conversationMatch = path.match(/^\/conversations\/([^/]+)\/messages$/);
    if (conversationMatch && (method === "GET" || method === "POST")) {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const conversationId = decodeURIComponent(conversationMatch[1]);
      const member = await env.AMIZOK_DB.prepare(
        "SELECT 1 FROM conversation_members WHERE conversation_id=? AND user_id=?"
      ).bind(conversationId,me).first();
      if (!member) return reply({ error: "CONVERSATION_NOT_FOUND" }, 404);
      if (method === "GET") {
        const recipient = await env.AMIZOK_DB.prepare(
          "SELECT user_id FROM conversation_members WHERE conversation_id=? AND user_id<>? LIMIT 1"
        ).bind(conversationId,me).first<any>();
        if (!recipient) return reply({ error:"RECIPIENT_NOT_FOUND" },404);
        const blocked = await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
        ).bind(me,recipient.user_id,recipient.user_id,me).first();
        if (blocked) return reply({ error:"MESSAGING_UNAVAILABLE" },403);
        const limit = boundedQueryInteger(url, "limit", 50, 1, 100);
        const rows = await env.AMIZOK_DB.prepare(
          "SELECT m.id,m.sender_id,m.body,m.created_at,u.handle,u.display_name FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.conversation_id=? ORDER BY m.created_at DESC LIMIT ?"
        ).bind(conversationId,limit).all();
        return reply({ messages: rows.results ?? [] });
      }
      const b = await bodyJson(request);
      const messageBody = String(b?.body ?? "").trim();
      const clientMessageId = String(b?.clientMessageId ?? "");
      if (!messageBody || messageBody.length > 4000) return reply({ error: "MESSAGE_INVALID" }, 400);
      if (!/^[A-Za-z0-9_-]{12,80}$/.test(clientMessageId)) return reply({ error:"MESSAGE_IDEMPOTENCY_KEY_INVALID" },400);
      const prior = await env.AMIZOK_DB.prepare(
        "SELECT id,conversation_id,body FROM messages WHERE sender_id=? AND client_message_id=?"
      ).bind(me,clientMessageId).first<any>();
      if (prior) {
        if (prior.conversation_id !== conversationId || prior.body !== messageBody) {
          return reply({ error:"MESSAGE_IDEMPOTENCY_KEY_REUSED" },409);
        }
        return reply({ ok:true,duplicate:true,id:prior.id },200);
      }
      const recipient = await env.AMIZOK_DB.prepare(
        "SELECT user_id FROM conversation_members WHERE conversation_id=? AND user_id<>? LIMIT 1"
      ).bind(conversationId,me).first<any>();
      if (!recipient) return reply({ error: "RECIPIENT_NOT_FOUND" }, 404);
      const blocked = await env.AMIZOK_DB.prepare(
        "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
      ).bind(me,recipient.user_id,recipient.user_id,me).first();
      if (blocked) return reply({ error: "MESSAGING_UNAVAILABLE" }, 403);
      const messageId = id();
      await env.AMIZOK_DB.batch([
        env.AMIZOK_DB.prepare("INSERT INTO messages (id,conversation_id,sender_id,body,client_message_id) VALUES (?,?,?,?,?)")
          .bind(messageId,conversationId,me,messageBody,clientMessageId),
        env.AMIZOK_DB.prepare("INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES (?,?,?,?,?)")
          .bind(id(),recipient.user_id,me,"message",conversationId)
      ]);
      return reply({ ok: true, id: messageId }, 201);
    }


    if (method === "GET" && path === "/stories") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT s.id,s.user_id,s.media_key,s.media_type,s.caption,s.created_at,s.expires_at,
          u.handle,u.display_name,
          (SELECT COUNT(*) FROM story_views sv WHERE sv.story_id=s.id) AS view_count,
          EXISTS(SELECT 1 FROM story_views mine WHERE mine.story_id=s.id AND mine.viewer_id=?) AS viewed
        FROM stories s JOIN users u ON u.id=s.user_id
        WHERE s.expires_at > CURRENT_TIMESTAMP
          AND (s.user_id=? OR (u.is_private=0 OR EXISTS(
            SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=s.user_id AND f.status='accepted'
          )))
          AND s.user_id NOT IN (
            SELECT blocked_id FROM blocks WHERE blocker_id=?
            UNION SELECT blocker_id FROM blocks WHERE blocked_id=?
          )
        ORDER BY s.created_at DESC LIMIT 100
      `).bind(me,me,me,me,me).all();
      return reply({ stories:rows.results ?? [] });
    }

    if (method === "POST" && path === "/stories/upload") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      if (!env.SUPABASE_URL || !env.SUPABASE_SECRET_KEY) return reply({ error:"MEDIA_STORAGE_NOT_CONFIGURED" },503);
      const contentType = request.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase() ?? "";
      const mediaTypes: Record<string,{ext:string;kind:string}> = {
        "image/jpeg":{ext:"jpg",kind:"image"},"image/png":{ext:"png",kind:"image"},
        "image/webp":{ext:"webp",kind:"image"},"video/mp4":{ext:"mp4",kind:"video"},
        "video/webm":{ext:"webm",kind:"video"},"video/quicktime":{ext:"mov",kind:"video"}
      };
      const media = mediaTypes[contentType];
      const size = Number(request.headers.get("Content-Length") ?? 0);
      const maxStoryBytes = 30*1024*1024;
      if (!media || !Number.isSafeInteger(size) || size < 1 || size > maxStoryBytes || !request.body) {
        return reply({ error:"STORY_UPLOAD_INVALID",message:"القصة يجب أن تكون صورة أو فيديو مدعوماً وبحجم لا يتجاوز 30 ميغابايت" },400);
      }
      const storyId = id();
      const mediaKey = "stories/" + me + "/" + storyId + "." + media.ext;
      try {
        let receivedBytes = 0;
        const boundedBody = request.body.pipeThrough(new TransformStream<Uint8Array,Uint8Array>({
          transform(chunk,controller) {
            receivedBytes += chunk.byteLength;
            if (receivedBytes > maxStoryBytes || receivedBytes > size) {
              throw new Error("STORY_UPLOAD_SIZE_MISMATCH");
            }
            controller.enqueue(chunk);
          },
          flush() {
            if (receivedBytes !== size) throw new Error("STORY_UPLOAD_SIZE_MISMATCH");
          }
        }));
        const stored = await fetch(storageObjectUrl(env,mediaKey),{
          method:"POST",
          headers:(()=>{ const h=storageHeaders(env,contentType); h.set("x-upsert","false"); h.set("cache-control","3600"); return h; })(),
          body:boundedBody
        });
        if (!stored.ok) throw new Error("STORY_STORAGE_UPLOAD_FAILED");
        await env.AMIZOK_DB.prepare(
          "INSERT INTO stories (id,user_id,media_key,media_type,caption,size_bytes,expires_at) VALUES (?,?,?,?,?,?,datetime('now','+24 hours'))"
        ).bind(storyId,me,mediaKey,media.kind,(url.searchParams.get("caption") ?? "").slice(0,200),size).run();
      } catch {
        await deleteMediaObjects(env,[mediaKey]).catch(()=>{});
        return reply({ error:"STORY_UPLOAD_FAILED" },500);
      }
      return reply({ ok:true,storyId,expiresInHours:24 },201);
    }

    const storyMatch = path.match(/^\/stories\/([^/]+)(?:\/(media|view|views))?$/);
    if (storyMatch) {
      const storyId = decodeURIComponent(storyMatch[1]);
      const action = storyMatch[2] ?? "";
      const story = await env.AMIZOK_DB.prepare(
        "SELECT s.*,u.is_private FROM stories s JOIN users u ON u.id=s.user_id WHERE s.id=? AND s.expires_at>CURRENT_TIMESTAMP"
      ).bind(storyId).first<any>();
      if (!story) return reply({ error:"STORY_NOT_FOUND" },404);
      const blocked = me ? await env.AMIZOK_DB.prepare(
        "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
      ).bind(me,story.user_id,story.user_id,me).first() : null;
      const follows = me ? await env.AMIZOK_DB.prepare(
        "SELECT 1 FROM follows WHERE follower_id=? AND followed_id=? AND status='accepted'"
      ).bind(me,story.user_id).first() : null;
      const allowed = me === story.user_id || (!blocked && (!story.is_private || !!follows));
      if (!allowed) return reply({ error:"STORY_UNAVAILABLE" },404);
      if (action === "media" && method === "GET") {
        // Forward byte-range requests so story videos can buffer and seek without
        // downloading the entire object before playback.
        const upstreamHeaders = storageHeaders(env);
        for (const name of ["Range","If-Range"]) {
          const value = request.headers.get(name);
          if (value) upstreamHeaders.set(name,value);
        }
        const stored = await fetch(storageObjectUrl(env,String(story.media_key)),{headers:upstreamHeaders});
        if (stored.status === 404) return reply({ error:"MEDIA_NOT_FOUND" },404);
        if (!stored.ok) return reply({ error:"MEDIA_READ_FAILED" },502);
        const h = new Headers();
        for (const name of ["Content-Type","Content-Length","Content-Range","ETag","Last-Modified"]) {
          const value=stored.headers.get(name); if(value) h.set(name,value);
        }
        h.set("Accept-Ranges","bytes");
        h.set("Cache-Control","private, max-age=300"); h.set("Access-Control-Allow-Origin","*");
        return new Response(stored.body,{status:stored.status,headers:h});
      }
      if (action === "view" && method === "POST") {
        if (!me) return reply({error:"UNAUTHORIZED"},401);
        if (me !== story.user_id) await env.AMIZOK_DB.prepare(
          "INSERT OR IGNORE INTO story_views (story_id,viewer_id) VALUES (?,?)"
        ).bind(storyId,me).run();
        const count=await env.AMIZOK_DB.prepare("SELECT COUNT(*) AS views FROM story_views WHERE story_id=?").bind(storyId).first<any>();
        return reply({ok:true,views:Number(count?.views ?? 0)});
      }
      if (action === "views" && method === "GET") {
        if (!me || me !== story.user_id) return reply({error:"FORBIDDEN"},403);
        const rows=await env.AMIZOK_DB.prepare(
          "SELECT u.handle,u.display_name,sv.viewed_at FROM story_views sv JOIN users u ON u.id=sv.viewer_id WHERE sv.story_id=? ORDER BY sv.viewed_at DESC LIMIT 200"
        ).bind(storyId).all();
        return reply({views:rows.results ?? []});
      }
      if (!action && method === "DELETE") {
        if (!me || me !== story.user_id) return reply({error:"FORBIDDEN"},403);
        // Atomically remove the story row and enqueue its object key. Storage
        // failures can no longer leave a visible story pointing at missing media.
        await env.AMIZOK_DB.batch([
          env.AMIZOK_DB.prepare(
            "INSERT OR IGNORE INTO media_deletion_queue (media_key) SELECT media_key FROM stories WHERE id=? AND user_id=?"
          ).bind(storyId,me),
          env.AMIZOK_DB.prepare("DELETE FROM stories WHERE id=? AND user_id=?").bind(storyId,me)
        ]);
        await purgeQueuedMedia(env).catch(error => console.error("STORY_MEDIA_DELETE_QUEUED",error));
        return reply({ok:true});
      }
    }



    if (method === "GET" && path === "/subscription-plans") {
      const handle=String(url.searchParams.get("handle") ?? "").replace(/^@/,"").toLowerCase();
      if (!handle) return reply({error:"HANDLE_REQUIRED"},400);
      const creator=await env.AMIZOK_DB.prepare("SELECT id,is_private FROM users WHERE lower(handle)=?").bind(handle).first<any>();
      if (!creator) return reply({error:"USER_NOT_FOUND"},404);
      if (me) {
        const blocked=await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
        ).bind(me,creator.id,creator.id,me).first();
        if (blocked) return reply({error:"USER_UNAVAILABLE"},404);
      }
      if (creator.is_private && creator.id!==me) {
        if (!me) return reply({plans:[]});
        const follows=await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM follows WHERE follower_id=? AND followed_id=? AND status='accepted'"
        ).bind(me,creator.id).first();
        if (!follows) return reply({plans:[]});
      }
      const plan=await env.AMIZOK_DB.prepare(
        "SELECT id,title,description,monthly_price_minor,currency,perks_json,enabled,updated_at FROM creator_subscription_plans WHERE creator_id=? AND enabled=1"
      ).bind(creator.id).first<any>();
      return reply({plans:plan?[{...plan,perks:JSON.parse(String(plan.perks_json || "[]"))}]:[],paymentsEnabled:false});
    }

    if (method === "POST" && path === "/creator/subscription-plan") {
      if (!me) return reply({error:"UNAUTHORIZED"},401);
      const b=await bodyJson(request);
      const title=String(b?.title ?? "").trim();
      const description=String(b?.description ?? "").trim();
      const monthlyPriceMinor=Number(b?.monthlyPriceMinor);
      const perks=Array.isArray(b?.perks)?b.perks.map((v:any)=>String(v).trim()).filter(Boolean).slice(0,4):[];
      if (title.length<2 || title.length>32 || description.length>240 ||
          !Number.isInteger(monthlyPriceMinor) || monthlyPriceMinor<100 || monthlyPriceMinor>50000 ||
          perks.some((v:string)=>v.length>50)) {
        return reply({error:"SUBSCRIPTION_PLAN_INVALID"},400);
      }
      const planId=id();
      await env.AMIZOK_DB.prepare(
        "INSERT INTO creator_subscription_plans (id,creator_id,title,description,monthly_price_minor,currency,perks_json,enabled) VALUES (?,?,?,?,?,'USD',?,1) ON CONFLICT(creator_id) DO UPDATE SET title=excluded.title,description=excluded.description,monthly_price_minor=excluded.monthly_price_minor,perks_json=excluded.perks_json,enabled=1,updated_at=CURRENT_TIMESTAMP"
      ).bind(planId,me,title,description,monthlyPriceMinor,JSON.stringify(perks)).run();
      const plan=await env.AMIZOK_DB.prepare(
        "SELECT id,title,description,monthly_price_minor,currency,perks_json,enabled,updated_at FROM creator_subscription_plans WHERE creator_id=?"
      ).bind(me).first<any>();
      return reply({ok:true,plan:{...plan,perks:JSON.parse(String(plan?.perks_json || "[]"))},paymentsEnabled:false});
    }

    if (method === "DELETE" && path === "/creator/subscription-plan") {
      if (!me) return reply({error:"UNAUTHORIZED"},401);
      await env.AMIZOK_DB.prepare(
        "UPDATE creator_subscription_plans SET enabled=0,updated_at=CURRENT_TIMESTAMP WHERE creator_id=?"
      ).bind(me).run();
      return reply({ok:true});
    }

    if (method === "POST" && path === "/subscriptions/checkout") {
      if (!me) return reply({error:"UNAUTHORIZED"},401);
      return reply({error:"PAYMENT_PROVIDER_NOT_CONFIGURED",message:"الاشتراكات المدفوعة غير متاحة حالياً؛ لم يتم خصم أي مبلغ أو تفعيل عضوية."},503);
    }

    if (method === "GET" && path === "/wallet") {
      if (!me) return reply({error:"UNAUTHORIZED"},401);
      await env.AMIZOK_DB.prepare("INSERT OR IGNORE INTO wallet_accounts (user_id) VALUES (?)").bind(me).run();
      const account=await env.AMIZOK_DB.prepare(
        "SELECT coins_balance,creator_earnings_coins,updated_at FROM wallet_accounts WHERE user_id=?"
      ).bind(me).first<any>();
      const beforeCreatedAt=String(url.searchParams.get("before") ?? "");
      const beforeId=String(url.searchParams.get("beforeId") ?? "");
      const hasCursor=beforeCreatedAt.length>0 && beforeCreatedAt.length<=40 && beforeId.length>0 && beforeId.length<=128;
      const transactionSql="SELECT t.id,t.gift_code,t.coins,t.created_at,s.handle AS sender_handle,r.handle AS recipient_handle,CASE WHEN t.sender_id=? THEN 'sent' ELSE 'received' END AS direction FROM wallet_transactions t JOIN users s ON s.id=t.sender_id JOIN users r ON r.id=t.recipient_id WHERE (t.sender_id=? OR t.recipient_id=?)";
      const rows=hasCursor
        ? await env.AMIZOK_DB.prepare(transactionSql+" AND (t.created_at<? OR (t.created_at=? AND t.id<?)) ORDER BY t.created_at DESC,t.id DESC LIMIT 51")
            .bind(me,me,me,beforeCreatedAt,beforeCreatedAt,beforeId).all()
        : await env.AMIZOK_DB.prepare(transactionSql+" ORDER BY t.created_at DESC,t.id DESC LIMIT 51")
            .bind(me,me,me).all();
      const fetchedTransactions=rows.results ?? [];
      const transactions=fetchedTransactions.slice(0,50);
      const hasMore=fetchedTransactions.length>50;
      const lastTransaction=transactions[transactions.length-1] as any;
      return reply({wallet:account,transactions,hasMore,nextCursor:hasMore && lastTransaction
        ? {createdAt:lastTransaction.created_at,id:lastTransaction.id} : null,gifts:[
        {code:"rose",coins:10,label:"وردة"},{code:"heart",coins:50,label:"قلب"},
        {code:"star",coins:100,label:"نجمة"},{code:"crown",coins:500,label:"تاج"}
      ],topUpsEnabled:false,payoutsEnabled:false});
    }

    if (method === "POST" && path === "/wallet/gifts") {
      if (!me) return reply({error:"UNAUTHORIZED"},401);
      const b=await bodyJson(request);
      const recipientHandle=String(b?.recipientHandle ?? "").replace(/^@/,"").toLowerCase();
      const giftCode=String(b?.giftCode ?? "");
      const idempotencyKey=String(b?.idempotencyKey ?? "");
      const giftValues:Record<string,number>={rose:10,heart:50,star:100,crown:500};
      const coins=giftValues[giftCode];
      if (!recipientHandle || !coins || !/^[A-Za-z0-9_-]{12,80}$/.test(idempotencyKey)) {
        return reply({error:"GIFT_REQUEST_INVALID"},400);
      }
      const recipient=await env.AMIZOK_DB.prepare("SELECT id FROM users WHERE lower(handle)=?").bind(recipientHandle).first<any>();
      if (!recipient) return reply({error:"RECIPIENT_NOT_FOUND"},404);
      if (recipient.id===me) return reply({error:"CANNOT_GIFT_SELF"},400);
      const blocked=await env.AMIZOK_DB.prepare(
        "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
      ).bind(me,recipient.id,recipient.id,me).first();
      if (blocked) return reply({error:"USER_UNAVAILABLE"},404);
      const prior=await env.AMIZOK_DB.prepare(
        "SELECT id,coins,recipient_id,gift_code FROM wallet_transactions WHERE sender_id=? AND idempotency_key=?"
      ).bind(me,idempotencyKey).first<any>();
      if (prior) {
        // An idempotency key is bound to the original gift request. Reusing it
        // for another recipient or gift must never look like a successful send.
        if (prior.recipient_id !== recipient.id || prior.gift_code !== giftCode) {
          return reply({error:"IDEMPOTENCY_KEY_REUSED",message:"مفتاح العملية مستخدم مسبقاً لهدية مختلفة."},409);
        }
        return reply({ok:true,duplicate:true,transactionId:prior.id,coins:prior.coins});
      }
      await env.AMIZOK_DB.prepare("INSERT OR IGNORE INTO wallet_accounts (user_id) VALUES (?)").bind(me).run();
      await env.AMIZOK_DB.prepare("INSERT OR IGNORE INTO wallet_accounts (user_id) VALUES (?)").bind(recipient.id).run();
      const transactionId=id();
      await env.AMIZOK_DB.batch([
        env.AMIZOK_DB.prepare(
          "UPDATE wallet_accounts SET coins_balance=coins_balance-?,updated_at=CURRENT_TIMESTAMP WHERE user_id=? AND coins_balance>=? AND NOT EXISTS (SELECT 1 FROM wallet_transactions WHERE sender_id=? AND idempotency_key=?)"
        ).bind(coins,me,coins,me,idempotencyKey),
        env.AMIZOK_DB.prepare(
          "INSERT INTO wallet_transactions (id,sender_id,recipient_id,gift_code,coins,idempotency_key) SELECT ?,?,?,?,?,? WHERE changes()=1"
        ).bind(transactionId,me,recipient.id,giftCode,coins,idempotencyKey),
        env.AMIZOK_DB.prepare(
          "INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) SELECT ?,?,?,?,? WHERE changes()=1"
        ).bind(id(),recipient.id,me,"gift",transactionId)
      ]);
      const created=await env.AMIZOK_DB.prepare("SELECT id FROM wallet_transactions WHERE id=?").bind(transactionId).first();
      if (!created) {
        // A concurrent retry may have completed the same idempotent request
        // while this request was waiting for the wallet transaction.
        const concurrent=await env.AMIZOK_DB.prepare(
          "SELECT id,coins,recipient_id,gift_code FROM wallet_transactions WHERE sender_id=? AND idempotency_key=?"
        ).bind(me,idempotencyKey).first<any>();
        if (concurrent) {
          if (concurrent.recipient_id !== recipient.id || concurrent.gift_code !== giftCode) {
            return reply({error:"IDEMPOTENCY_KEY_REUSED",message:"مفتاح العملية مستخدم مسبقاً لهدية مختلفة."},409);
          }
          return reply({ok:true,duplicate:true,transactionId:concurrent.id,coins:concurrent.coins});
        }
        const balance=await env.AMIZOK_DB.prepare("SELECT coins_balance FROM wallet_accounts WHERE user_id=?").bind(me).first<any>();
        return reply({error:"INSUFFICIENT_COINS",balance:Number(balance?.coins_balance ?? 0)},409);
      }
      const balance=await env.AMIZOK_DB.prepare("SELECT coins_balance FROM wallet_accounts WHERE user_id=?").bind(me).first<any>();
      return reply({ok:true,transactionId,coins,balance:Number(balance?.coins_balance ?? 0)},201);
    }

    if (method === "GET" && path === "/notifications") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const limit = boundedQueryInteger(url, "limit", 30, 1, 50);
      const beforeCreatedAt=String(url.searchParams.get("before") ?? "");
      const beforeId=String(url.searchParams.get("beforeId") ?? "");
      const hasCursor=beforeCreatedAt.length>0 && beforeCreatedAt.length<=40 && beforeId.length>0 && beforeId.length<=128;
      const notificationSql="SELECT n.id,n.kind,n.entity_id,n.is_read,n.created_at,u.handle,u.display_name FROM notifications n LEFT JOIN users u ON u.id=n.actor_id WHERE n.recipient_id=? AND (n.actor_id IS NULL OR NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id=n.recipient_id AND b.blocked_id=n.actor_id) OR (b.blocker_id=n.actor_id AND b.blocked_id=n.recipient_id)))";
      const rows=hasCursor
        ? await env.AMIZOK_DB.prepare(notificationSql+" AND (n.created_at<? OR (n.created_at=? AND n.id<?)) ORDER BY n.created_at DESC,n.id DESC LIMIT ?")
            .bind(me,beforeCreatedAt,beforeCreatedAt,beforeId,limit+1).all()
        : await env.AMIZOK_DB.prepare(notificationSql+" ORDER BY n.created_at DESC,n.id DESC LIMIT ?")
            .bind(me,limit+1).all();
      const fetchedNotifications=rows.results ?? [];
      const notifications=fetchedNotifications.slice(0,limit);
      const hasMore=fetchedNotifications.length>limit;
      const lastNotification=notifications[notifications.length-1] as any;
      return reply({notifications,hasMore,nextCursor:hasMore && lastNotification
        ? {createdAt:lastNotification.created_at,id:lastNotification.id} : null});
    }

    if (method === "POST" && path === "/notifications/read") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request);
      if (b?.id) {
        await env.AMIZOK_DB.prepare("UPDATE notifications SET is_read=1 WHERE id=? AND recipient_id=?").bind(String(b.id),me).run();
      } else {
        await env.AMIZOK_DB.prepare("UPDATE notifications SET is_read=1 WHERE recipient_id=?").bind(me).run();
      }
      return reply({ ok: true });
    }

    if (method === "DELETE" && path === "/notifications") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const deleted = await env.AMIZOK_DB.prepare(
        "DELETE FROM notifications WHERE recipient_id=?"
      ).bind(me).run();
      return reply({ ok:true, deleted:Number(deleted.meta.changes ?? 0) });
    }

    if (method === "POST" && path === "/videos/upload") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      if (!env.SUPABASE_URL || !env.SUPABASE_SECRET_KEY) return reply({ error: "MEDIA_STORAGE_NOT_CONFIGURED" }, 503);
      const contentType = request.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase() ?? "";
      const extensions: Record<string,string> = {
        "video/mp4": "mp4", "video/webm": "webm", "video/quicktime": "mov",
        "image/jpeg": "jpg", "image/png": "png", "image/webp": "webp", "image/heic": "heic", "image/heif": "heif", "image/avif": "avif"
      };
      const extension = extensions[contentType];
      const isImage = contentType.startsWith("image/");
      const size = Number(request.headers.get("Content-Length") ?? 0);
      const maxSize = isImage ? 10 * 1024 * 1024 : 50 * 1024 * 1024;
      if (!extension || !Number.isSafeInteger(size) || size < 1 || size > maxSize || !request.body) {
        return reply({ error: "MEDIA_UPLOAD_INVALID", message: isImage ? "الصورة يجب أن تكون JPG أو PNG أو WebP وبحجم لا يتجاوز 10 ميغابايت" : "الفيديو يجب أن يكون MP4 أو WebM أو MOV وبحجم لا يتجاوز 50 ميغابايت" }, 400);
      }
      const visibility = url.searchParams.get("visibility") ?? "public";
      if (!["public","followers","private"].includes(visibility)) return reply({ error: "VISIBILITY_INVALID" }, 400);
      const caption = (url.searchParams.get("caption") ?? "").slice(0,2000);
      const durationMs = isImage ? 0 : Math.max(0,Math.min(600000,Number(url.searchParams.get("duration_ms") ?? 0) || 0));
      const usage = await env.AMIZOK_DB.prepare("SELECT COALESCE(SUM(size_bytes),0) AS total FROM videos WHERE status<>'removed'").first<any>();
      if (Number(usage?.total ?? 0) + size > 900 * 1024 * 1024) {
        return reply({ error: "FREE_STORAGE_LIMIT_REACHED", message: "تم الوصول إلى حد التخزين المجاني المخصص للتطبيق؛ أوقف الرفع واحذف فيديوهات غير لازمة قبل المتابعة" }, 413);
      }
      const videoId = id();
      const mediaKey = "videos/" + me + "/" + videoId + "." + extension;
      let failureStage = "request_body";
      let storageStatus = 0;
      let storageError = "";
      try {
        // Buffer only after enforcing the declared and absolute byte limits
        // while reading. Content-Length is client-controlled; arrayBuffer()
        // alone could allocate far beyond the accepted upload size.
        // Allocate exactly the already-validated declared size, then copy
        // each chunk directly into it. This avoids retaining a second full
        // copy of the upload in an array of chunks.
        const uploadReader = request.body!.getReader();
        const uploadBytes = new Uint8Array(size);
        let receivedBytes = 0;
        while (true) {
          const chunk = await uploadReader.read();
          if (chunk.done) break;
          if (receivedBytes + chunk.value.byteLength > size ||
              receivedBytes + chunk.value.byteLength > maxSize) {
            await uploadReader.cancel().catch(() => {});
            throw new Error("VIDEO_UPLOAD_SIZE_MISMATCH");
          }
          uploadBytes.set(chunk.value, receivedBytes);
          receivedBytes += chunk.value.byteLength;
        }
        if (receivedBytes !== size) throw new Error("VIDEO_UPLOAD_SIZE_MISMATCH");
        failureStage = "storage_upload";
        const stored = await fetch(storageObjectUrl(env, mediaKey), {
          method: "POST",
          headers: (() => {
            const h = storageHeaders(env, contentType);
            h.set("x-upsert", "false");
            h.set("cache-control", "3600");
            return h;
          })(),
          body: uploadBytes
        });
        storageStatus = stored.status;
        if (!stored.ok) {
          storageError = (await stored.text().catch(() => "")).slice(0, 500);
          throw new Error("SUPABASE_MEDIA_UPLOAD_FAILED:" + stored.status);
        }
        failureStage = "database_insert";
        await env.AMIZOK_DB.prepare(
          "INSERT INTO videos (id,user_id,caption,media_key,media_type,duration_ms,visibility,status,size_bytes) VALUES (?,?,?,?,?,?,?,?,?)"
        ).bind(videoId,me,caption,mediaKey,isImage ? "image" : "video",durationMs,visibility,"published",size).run();
      } catch (error) {
        console.error("VIDEO_UPLOAD_FAILED", {
          stage: failureStage,
          storageStatus,
          error: error instanceof Error ? error.message : String(error),
          storageError
        });
        await deleteMediaObjects(env, [mediaKey]).catch(deleteError =>
          console.error("VIDEO_UPLOAD_CLEANUP_FAILED", deleteError)
        );
        return reply({
          error: "VIDEO_UPLOAD_FAILED",
          message: failureStage === "storage_upload"
            ? "تعذر حفظ الملف في التخزين. تم الاحتفاظ بالنسخة الأصلية والمسودة؛ حاول لاحقاً."
            : failureStage === "database_insert"
              ? "تم استلام الملف لكن تعذر تسجيل المنشور. احتفظ بالمسودة وأعد المحاولة."
              : "تعذر قراءة الملف كاملاً. احتفظ بالمسودة وأعد المحاولة.",
          stage: failureStage,
          storageStatus: storageStatus || undefined,
          storageError: storageError || undefined
        }, 500);
      }
      return reply({ ok:true, videoId, mediaUrl:"/videos/"+videoId+"/media", mediaType:isImage ? "image" : "video", sizeBytes:size }, 201);
    }

    const mediaMatch = path.match(/^\/videos\/([^/]+)\/media$/);
    if (mediaMatch && method === "GET") {
      const videoId = decodeURIComponent(mediaMatch[1]);
      if (!(await canViewVideo(env,me,videoId))) return reply({ error:"VIDEO_UNAVAILABLE" },404);
      if (!env.SUPABASE_URL || !env.SUPABASE_SECRET_KEY) return reply({ error:"MEDIA_STORAGE_NOT_CONFIGURED" },503);
      const video = await env.AMIZOK_DB.prepare("SELECT media_key FROM videos WHERE id=?").bind(videoId).first<any>();
      if (!video?.media_key) return reply({ error:"MEDIA_NOT_FOUND" },404);
      try {
        const upstreamHeaders = storageHeaders(env);
        // Preserve conditional byte-range requests so seeking still works
        // when the player supplies an If-Range validator.
        for (const name of ["Range","If-Range"]) {
          const value = request.headers.get(name);
          if (value) upstreamHeaders.set(name,value);
        }
        const stored = await fetch(storageObjectUrl(env, String(video.media_key)), {
          method: "GET",
          headers: upstreamHeaders
        });
        if (stored.status === 404) return reply({ error:"MEDIA_NOT_FOUND" },404);
        if (!stored.ok) return reply({ error:"MEDIA_READ_FAILED" },502);
        const responseHeaders = new Headers();
        for (const name of ["Content-Type","Content-Length","Content-Range","ETag","Last-Modified"]) {
          const value = stored.headers.get(name);
          if (value) responseHeaders.set(name,value);
        }
        responseHeaders.set("Accept-Ranges","bytes");
        responseHeaders.set("Cache-Control","private, max-age=3600");
        responseHeaders.set("Access-Control-Allow-Origin","*");
        return new Response(stored.body,{status:stored.status,headers:responseHeaders});
      } catch {
        return reply({ error:"MEDIA_READ_FAILED" },500);
      }
    }

    const deleteVideoMatch = path.match(/^\/videos\/([^/]+)$/);
    if (method === "DELETE" && deleteVideoMatch) {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const videoId = decodeURIComponent(deleteVideoMatch[1]);
      const video = await env.AMIZOK_DB.prepare("SELECT user_id,media_key FROM videos WHERE id=?").bind(videoId).first<any>();
      if (!video || video.user_id !== me) return reply({ error:"VIDEO_NOT_FOUND" },404);
      // Hide the video and durably queue its media in one D1 batch. Storage outages
      // must not leave a deleted video visible or lose the key needed for cleanup.
      await env.AMIZOK_DB.batch([
        env.AMIZOK_DB.prepare(
          "INSERT OR IGNORE INTO media_deletion_queue (media_key) SELECT media_key FROM videos WHERE id=? AND user_id=? AND media_key IS NOT NULL UNION SELECT thumbnail_key FROM videos WHERE id=? AND user_id=? AND thumbnail_key IS NOT NULL"
        ).bind(videoId,me,videoId,me),
        env.AMIZOK_DB.prepare("UPDATE videos SET status='removed' WHERE id=? AND user_id=?").bind(videoId,me)
      ]);
      await purgeQueuedMedia(env).catch(error => console.error("VIDEO_MEDIA_DELETE_QUEUED",error));
      return reply({ ok:true });
    }

    if (method === "GET" && path === "/profile/content") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const url = new URL(request.url);
      const tab = url.searchParams.get("tab") ?? "videos";
      const sort = url.searchParams.get("sort") === "trending" ? "trending" : "latest";
      if (!["videos","private","reposts","saved","liked"].includes(tab)) return reply({ error:"PROFILE_TAB_INVALID" },400);
      let source = "videos v";
      let ownership = "v.user_id=?";
      if (tab === "reposts") { source = "video_reposts r JOIN videos v ON v.id=r.video_id"; ownership = "r.user_id=?"; }
      if (tab === "saved") { source = "saves s JOIN videos v ON v.id=s.video_id"; ownership = "s.user_id=?"; }
      if (tab === "liked") { source = "likes l JOIN videos v ON v.id=l.video_id"; ownership = "l.user_id=?"; }
      const visibility = tab === "private" ? " AND v.visibility='private'" : tab === "videos" ? " AND v.visibility<>'private'" : "";
      const order = sort === "trending" ? "like_count DESC, v.created_at DESC" : "v.created_at DESC";
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.media_type,v.duration_ms,v.created_at,
          u.handle,u.display_name,
          (SELECT COUNT(*) FROM likes x WHERE x.video_id=v.id) AS like_count,
          (SELECT COUNT(*) FROM comments x WHERE x.video_id=v.id) AS comment_count,
          (SELECT COUNT(*) FROM video_shares x WHERE x.video_id=v.id) AS share_count,
          EXISTS(SELECT 1 FROM likes x WHERE x.video_id=v.id AND x.user_id=?) AS liked
        FROM ${source} JOIN users u ON u.id=v.user_id
        WHERE ${ownership} AND v.status='published'${visibility}
          AND (v.visibility='public' OR (v.visibility='followers' AND EXISTS (SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=v.user_id AND f.status='accepted')) OR v.user_id=?)
          AND (u.is_private=0 OR u.id=? OR EXISTS (SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=u.id AND f.status='accepted'))
          AND NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id=? AND b.blocked_id=u.id) OR (b.blocker_id=u.id AND b.blocked_id=?))
        ORDER BY ${order} LIMIT 100
      `).bind(me,me,me,me,me,me,me,me).all();
      return reply({ videos: rows.results ?? [], tab, sort });
    }

    if (method === "GET" && path === "/creator/analytics") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const totals = await env.AMIZOK_DB.prepare(`
        SELECT
          (SELECT COUNT(*) FROM videos WHERE user_id=? AND status='published') AS videos,
          (SELECT COUNT(*) FROM video_views vv JOIN videos v ON v.id=vv.video_id WHERE v.user_id=?) AS views,
          (SELECT COUNT(*) FROM video_views vv JOIN videos v ON v.id=vv.video_id WHERE v.user_id=? AND vv.view_day>=date('now','-6 days')) AS views_7d,
          (SELECT COUNT(*) FROM likes l JOIN videos v ON v.id=l.video_id WHERE v.user_id=?) AS likes,
          (SELECT COUNT(*) FROM comments c JOIN videos v ON v.id=c.video_id WHERE v.user_id=?) AS comments,
          (SELECT COUNT(*) FROM video_shares vs JOIN videos v ON v.id=vs.video_id WHERE v.user_id=?) AS shares,
          (SELECT COUNT(*) FROM video_reposts r JOIN videos v ON v.id=r.video_id WHERE v.user_id=?) AS reposts,
          (SELECT COUNT(*) FROM follows WHERE followed_id=? AND status='accepted') AS followers,
          (SELECT COUNT(*) FROM follows WHERE follower_id=? AND status='accepted') AS following,
          (SELECT COUNT(*) FROM profile_visits WHERE profile_id=?) AS profile_views,
          COALESCE((SELECT creator_earnings_coins FROM wallet_accounts WHERE user_id=?),0) AS gift_earnings_coins
      `).bind(me,me,me,me,me,me,me,me,me,me,me).first();
      const viewsTrend = await env.AMIZOK_DB.prepare(`
        WITH RECURSIVE days(day,n) AS (
          SELECT date('now','-6 days'),0
          UNION ALL SELECT date(day,'+1 day'),n+1 FROM days WHERE n<6
        ), daily AS (
          SELECT vv.view_day AS day,COUNT(*) AS views
          FROM video_views vv JOIN videos v ON v.id=vv.video_id
          WHERE v.user_id=? AND vv.view_day>=date('now','-6 days')
          GROUP BY vv.view_day
        )
        SELECT days.day,COALESCE(daily.views,0) AS views
        FROM days LEFT JOIN daily ON daily.day=days.day ORDER BY days.day ASC
      `).bind(me).all();
      const topVideos = await env.AMIZOK_DB.prepare(`
        SELECT v.id,v.caption,
          (SELECT COUNT(*) FROM video_views vv WHERE vv.video_id=v.id) AS views,
          (SELECT COUNT(*) FROM likes l WHERE l.video_id=v.id) AS likes,
          (SELECT COUNT(*) FROM comments c WHERE c.video_id=v.id) AS comments,
          (SELECT COUNT(*) FROM video_shares vs WHERE vs.video_id=v.id) AS shares,
          (SELECT COUNT(*) FROM video_reposts r WHERE r.video_id=v.id) AS reposts
        FROM videos v WHERE v.user_id=? AND v.status='published'
        ORDER BY views DESC,v.created_at DESC LIMIT 10
      `).bind(me).all();
      return reply({ totals, viewsTrend:viewsTrend.results ?? [], topVideos:topVideos.results ?? [] });
    }

    if (method === "GET" && path === "/creator/visitors") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT u.id,u.handle,u.display_name,MAX(pv.created_at) AS last_visit
        FROM profile_visits pv JOIN users u ON u.id=pv.visitor_id
        WHERE pv.profile_id=? AND pv.visitor_id<>?
          AND NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id=? AND b.blocked_id=u.id) OR (b.blocker_id=u.id AND b.blocked_id=?))
        GROUP BY u.id,u.handle,u.display_name
        ORDER BY MAX(pv.created_at) DESC LIMIT 50
      `).bind(me,me,me,me).all();
      return reply({ visitors:rows.results ?? [] });
    }

    const videoMatch = path.match(/^\/videos\/([^/]+)\/(like|comments|save|view|share|repost)$/);
    if (videoMatch && videoMatch[2] === "repost" && (method === "POST" || method === "DELETE")) {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const videoId = decodeURIComponent(videoMatch[1]);
      if (!(await canViewVideo(env,me,videoId))) return reply({ error:"VIDEO_UNAVAILABLE" },404);
      if (method === "POST") {
        const inserted = await env.AMIZOK_DB.prepare("INSERT OR IGNORE INTO video_reposts (user_id,video_id) VALUES (?,?)").bind(me,videoId).run();
        if (inserted.meta.changes) {
          const owner = await env.AMIZOK_DB.prepare("SELECT user_id FROM videos WHERE id=?").bind(videoId).first<any>();
          if (owner?.user_id && owner.user_id !== me) {
            await env.AMIZOK_DB.prepare("INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES (?,?,?,?,?)")
              .bind(id(),owner.user_id,me,"repost",videoId).run();
          }
        }
      } else {
        await env.AMIZOK_DB.prepare("DELETE FROM video_reposts WHERE user_id=? AND video_id=?").bind(me,videoId).run();
      }
      const count = await env.AMIZOK_DB.prepare("SELECT COUNT(*) AS reposts FROM video_reposts WHERE video_id=?").bind(videoId).first<any>();
      return reply({ ok:true, reposted:method === "POST", reposts:Number(count?.reposts ?? 0) });
    }
    if (videoMatch && videoMatch[2] === "share" && method === "POST") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const videoId = decodeURIComponent(videoMatch[1]);
      if (!(await canViewVideo(env,me,videoId))) return reply({ error:"VIDEO_UNAVAILABLE" },404);
      await env.AMIZOK_DB.prepare(
        "INSERT INTO video_shares (id,video_id,sharer_id) VALUES (?,?,?)"
      ).bind(id(),videoId,me).run();
      const owner = await env.AMIZOK_DB.prepare("SELECT user_id FROM videos WHERE id=?").bind(videoId).first<any>();
      if (owner?.user_id && owner.user_id !== me) {
        await env.AMIZOK_DB.prepare("INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES (?,?,?,?,?)")
          .bind(id(),owner.user_id,me,"share",videoId).run();
      }
      const count = await env.AMIZOK_DB.prepare(
        "SELECT COUNT(*) AS shares FROM video_shares WHERE video_id=?"
      ).bind(videoId).first<any>();
      return reply({ ok:true, shares:Number(count?.shares ?? 0) },201);
    }

    if (videoMatch && videoMatch[2] === "view" && method === "POST") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const videoId = decodeURIComponent(videoMatch[1]);
      if (!(await canViewVideo(env,me,videoId))) return reply({ error:"VIDEO_UNAVAILABLE" },404);
      const videoOwner = await env.AMIZOK_DB.prepare("SELECT user_id FROM videos WHERE id=?").bind(videoId).first<any>();
      if (videoOwner?.user_id === me) return reply({ ok:true,ignored:true });
      const b = await bodyJson(request);
      const watchedMs = Math.max(0,Math.min(600000,Number(b?.watchedMs ?? 0) || 0));
      if (watchedMs < 1000) return reply({ error:"VIEW_TOO_SHORT" },400);
      await env.AMIZOK_DB.prepare(`
        INSERT INTO video_views (video_id,viewer_id,view_day,watched_ms)
        VALUES (?,?,date('now'),?)
        ON CONFLICT(video_id,viewer_id,view_day)
        DO UPDATE SET watched_ms=MAX(video_views.watched_ms,excluded.watched_ms),created_at=CURRENT_TIMESTAMP
      `).bind(videoId,me,watchedMs).run();
      return reply({ ok:true });
    }

    if (videoMatch && videoMatch[2] === "like" && method === "POST") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const videoId = decodeURIComponent(videoMatch[1]);
      if (!(await canViewVideo(env, me, videoId))) return reply({ error: "VIDEO_UNAVAILABLE" }, 404);
      const inserted = await env.AMIZOK_DB.prepare("INSERT OR IGNORE INTO likes (user_id,video_id) VALUES (?,?)").bind(me,videoId).run();
      if (inserted.meta.changes) {
        const owner = await env.AMIZOK_DB.prepare("SELECT user_id FROM videos WHERE id=?").bind(videoId).first<any>();
        if (owner?.user_id && owner.user_id !== me) {
          await env.AMIZOK_DB.prepare("INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES (?,?,?,?,?)")
            .bind(id(),owner.user_id,me,"like",videoId).run();
        }
      }
      return reply({ ok: true });
    }
    if (videoMatch && videoMatch[2] === "like" && method === "DELETE") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      await env.AMIZOK_DB.prepare("DELETE FROM likes WHERE user_id=? AND video_id=?").bind(me,decodeURIComponent(videoMatch[1])).run();
      return reply({ ok: true });
    }
    if (videoMatch && videoMatch[2] === "save" && (method === "POST" || method === "DELETE")) {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const videoId = decodeURIComponent(videoMatch[1]);
      if (!(await canViewVideo(env,me,videoId))) return reply({ error: "VIDEO_UNAVAILABLE" },404);
      if (method === "POST") {
        await env.AMIZOK_DB.prepare("INSERT OR IGNORE INTO saves (user_id,video_id) VALUES (?,?)").bind(me,videoId).run();
      } else {
        await env.AMIZOK_DB.prepare("DELETE FROM saves WHERE user_id=? AND video_id=?").bind(me,videoId).run();
      }
      return reply({ ok:true });
    }

    const historyItemMatch = path.match(/^\/history\/([^/]+)$/);
    if (method === "DELETE" && historyItemMatch) {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const videoId = decodeURIComponent(historyItemMatch[1]);
      await env.AMIZOK_DB.prepare(
        "DELETE FROM video_views WHERE viewer_id=? AND video_id=?"
      ).bind(me,videoId).run();
      return reply({ ok:true, removed:true });
    }

    if (method === "DELETE" && path === "/history") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      await env.AMIZOK_DB.prepare("DELETE FROM video_views WHERE viewer_id=?").bind(me).run();
      return reply({ ok:true, historyCleared:true });
    }

    if (method === "GET" && path === "/history") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.media_type,v.duration_ms,
          MAX(vv.created_at) AS created_at,u.handle,u.display_name
        FROM video_views vv
        JOIN videos v ON v.id=vv.video_id
        JOIN users u ON u.id=v.user_id
        WHERE vv.viewer_id=? AND v.status='published'
        GROUP BY v.id
        ORDER BY MAX(vv.created_at) DESC
        LIMIT 100
      `).bind(me).all();
      const visible = [];
      for (const video of rows.results ?? []) {
        if (await canViewVideo(env,me,String(video.id))) visible.push(video);
      }
      return reply({ videos:visible });
    }

    if (method === "GET" && path === "/saved") {
      if (!me) return reply({ error: "UNAUTHORIZED" },401);
      const rows = await env.AMIZOK_DB.prepare(
        "SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.media_type,v.duration_ms,v.created_at,u.handle,u.display_name FROM saves s JOIN videos v ON v.id=s.video_id JOIN users u ON u.id=v.user_id WHERE s.user_id=? AND v.status='published' ORDER BY s.created_at DESC LIMIT 100"
      ).bind(me).all();
      const visible = [];
      for (const video of rows.results ?? []) {
        if (await canViewVideo(env,me,String(video.id))) visible.push(video);
      }
      return reply({ videos:visible });
    }

    if (videoMatch && videoMatch[2] === "comments" && method === "GET") {
      const videoId = decodeURIComponent(videoMatch[1]);
      if (!(await canViewVideo(env, me, videoId))) return reply({ error: "VIDEO_UNAVAILABLE" }, 404);
      const rows = await env.AMIZOK_DB.prepare(`
        SELECT c.id,c.parent_id,c.body,c.created_at,u.handle,u.display_name
        FROM comments c JOIN users u ON u.id=c.user_id
        WHERE c.video_id=?
          AND (? IS NULL OR NOT EXISTS (
            SELECT 1 FROM blocks b
            WHERE (b.blocker_id=? AND b.blocked_id=c.user_id)
               OR (b.blocker_id=c.user_id AND b.blocked_id=?)
          ))
        ORDER BY c.created_at ASC LIMIT 100
      `).bind(videoId,me,me,me).all();
      return reply({ comments: rows.results ?? [] });
    }
    const commentDeleteMatch = path.match(/^\/videos\/([^/]+)\/comments\/([^/]+)$/);
    if (commentDeleteMatch && method === "DELETE") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const videoId = decodeURIComponent(commentDeleteMatch[1]);
      const commentId = decodeURIComponent(commentDeleteMatch[2]);
      if (!(await canViewVideo(env,me,videoId))) return reply({ error:"VIDEO_UNAVAILABLE" },404);
      const comment = await env.AMIZOK_DB.prepare(
        "SELECT c.user_id,v.user_id AS video_owner FROM comments c JOIN videos v ON v.id=c.video_id WHERE c.id=? AND c.video_id=?"
      ).bind(commentId,videoId).first<any>();
      if (!comment) return reply({ error:"COMMENT_NOT_FOUND" },404);
      if (comment.user_id !== me && comment.video_owner !== me) return reply({ error:"FORBIDDEN" },403);
      await env.AMIZOK_DB.prepare("DELETE FROM comments WHERE id=?").bind(commentId).run();
      return reply({ ok:true });
    }

    if (videoMatch && videoMatch[2] === "comments" && method === "POST") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request); const text = String(b?.body ?? "").trim();
      if (!text || text.length > 1000) return reply({ error: "COMMENT_INVALID" }, 400);
      const videoId = decodeURIComponent(videoMatch[1]);
      if (!(await canViewVideo(env, me, videoId))) return reply({ error: "VIDEO_UNAVAILABLE" }, 404);
      const parentId = b?.parentId ? String(b.parentId) : null;
      let parentOwnerId: string | null = null;
      if (parentId) {
        const parent = await env.AMIZOK_DB.prepare("SELECT id,user_id FROM comments WHERE id=? AND video_id=?").bind(parentId,videoId).first<any>();
        if (!parent) return reply({ error:"PARENT_COMMENT_NOT_FOUND" },404);
        // Do not allow replies to comments hidden by a block. The comments
        // feed omits these authors, so the write endpoint must enforce the
        // same visibility rule even when a client guesses a comment ID.
        const parentBlocked = await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
        ).bind(me,parent.user_id,parent.user_id,me).first();
        if (parentBlocked) return reply({ error:"PARENT_COMMENT_NOT_FOUND" },404);
        parentOwnerId = String(parent.user_id);
      }
      const commentId = id();
      await env.AMIZOK_DB.prepare("INSERT INTO comments (id,video_id,user_id,parent_id,body) VALUES (?,?,?,?,?)").bind(commentId,videoId,me,parentId,text).run();
      const owner = await env.AMIZOK_DB.prepare("SELECT user_id FROM videos WHERE id=?").bind(videoId).first<any>();
      const recipients = new Set<string>();
      if (owner?.user_id && owner.user_id !== me) recipients.add(String(owner.user_id));
      if (parentOwnerId && parentOwnerId !== me) recipients.add(parentOwnerId);
      for (const recipientId of recipients) {
        await env.AMIZOK_DB.prepare("INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES (?,?,?,?,?)")
          .bind(id(),recipientId,me,parentId ? "comment_reply" : "comment",videoId).run();
      }
      return reply({ ok: true, id: commentId }, 201);
    }

    if (method === "POST" && path === "/reports") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request);
      const type = String(b?.targetType ?? "");
      const targetId = String(b?.targetId ?? "");
      const reason = String(b?.reason ?? "").trim().slice(0,500);
      if (!["user","video","comment","message","story"].includes(type) || !targetId || !reason) return reply({ error: "REPORT_INVALID" }, 400);
      if (type === "user") {
        const target = await env.AMIZOK_DB.prepare("SELECT id FROM users WHERE id=?").bind(targetId).first<any>();
        if (!target) return reply({ error:"USER_NOT_FOUND" },404);
        if (target.id === me) return reply({ error:"CANNOT_REPORT_OWN_CONTENT" },400);
      }
      if (type === "video") {
        const target = await env.AMIZOK_DB.prepare("SELECT user_id FROM videos WHERE id=? AND status='published'").bind(targetId).first<any>();
        if (!target) return reply({ error:"VIDEO_NOT_FOUND" },404);
        if (target.user_id === me) return reply({ error:"CANNOT_REPORT_OWN_CONTENT" },400);
        // A report must refer to content the reporter can actually access.
        // This prevents guessed IDs from bypassing private/follower/block visibility.
        if (!(await canViewVideo(env,me,targetId))) return reply({ error:"VIDEO_NOT_FOUND" },404);
      }
      if (type === "comment") {
        const target = await env.AMIZOK_DB.prepare("SELECT user_id FROM comments WHERE id=?").bind(targetId).first<any>();
        if (!target) return reply({ error:"COMMENT_NOT_FOUND" },404);
        if (target.user_id === me) return reply({ error:"CANNOT_REPORT_OWN_CONTENT" },400);
        const commentVideo = await env.AMIZOK_DB.prepare("SELECT video_id FROM comments WHERE id=?").bind(targetId).first<any>();
        if (!commentVideo || !(await canViewVideo(env,me,String(commentVideo.video_id)))) {
          return reply({ error:"COMMENT_NOT_FOUND" },404);
        }
        // Match the comments feed: comments by users blocked in either direction are not reportable.
        const commentBlocked = await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
        ).bind(me,target.user_id,target.user_id,me).first();
        if (commentBlocked) return reply({ error:"COMMENT_NOT_FOUND" },404);
      }
      if (type === "message") {
        const target = await env.AMIZOK_DB.prepare(
          "SELECT sender_id,conversation_id FROM messages WHERE id=?"
        ).bind(targetId).first<any>();
        if (!target) return reply({ error:"MESSAGE_NOT_FOUND" },404);
        if (target.sender_id === me) return reply({ error:"CANNOT_REPORT_OWN_CONTENT" },400);
        const participant = await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM conversation_members WHERE conversation_id=? AND user_id=?"
        ).bind(target.conversation_id,me).first();
        if (!participant) return reply({ error:"MESSAGE_NOT_AVAILABLE" },404);
        // Match message reads: a conversation hidden by a block in either
        // direction is no longer an available reporting target.
        const messageRecipient = await env.AMIZOK_DB.prepare(
          "SELECT user_id FROM conversation_members WHERE conversation_id=? AND user_id<>? LIMIT 1"
        ).bind(target.conversation_id,me).first<any>();
        if (!messageRecipient) return reply({ error:"MESSAGE_NOT_AVAILABLE" },404);
        const messageBlocked = await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
        ).bind(me,messageRecipient.user_id,messageRecipient.user_id,me).first();
        if (messageBlocked) return reply({ error:"MESSAGE_NOT_AVAILABLE" },404);
      }
      if (type === "story") {
        const story = await env.AMIZOK_DB.prepare(
          "SELECT user_id FROM stories WHERE id=? AND expires_at>CURRENT_TIMESTAMP"
        ).bind(targetId).first<any>();
        if (!story) return reply({ error:"STORY_NOT_FOUND" },404);
        if (story.user_id === me) return reply({ error:"CANNOT_REPORT_OWN_CONTENT" },400);
        const storyOwner = await env.AMIZOK_DB.prepare("SELECT is_private FROM users WHERE id=?").bind(story.user_id).first<any>();
        const storyBlocked = await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)"
        ).bind(me,story.user_id,story.user_id,me).first();
        const storyFollow = await env.AMIZOK_DB.prepare(
          "SELECT 1 FROM follows WHERE follower_id=? AND followed_id=? AND status='accepted'"
        ).bind(me,story.user_id).first();
        if (storyBlocked || (Number(storyOwner?.is_private ?? 0) === 1 && !storyFollow)) {
          return reply({ error:"STORY_NOT_FOUND" },404);
        }
      }
      // A repeated tap or network retry must not create duplicate moderation reports.
      const insertedReport = await env.AMIZOK_DB.prepare(
        "INSERT OR IGNORE INTO reports (id,reporter_id,target_type,target_id,reason) VALUES (?,?,?,?,?)"
      ).bind(id(),me,type,targetId,reason).run();
      if (!Number(insertedReport.meta?.changes ?? 0)) {
        return reply({ ok:true,duplicate:true,message:"تم استلام بلاغك مسبقاً." },200);
      }
      return reply({ ok:true }, 201);
    }

    if (method === "GET" && path === "/blocks") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const rows = await env.AMIZOK_DB.prepare(
        "SELECT u.id, u.handle, u.display_name, u.avatar_key, b.created_at FROM blocks b JOIN users u ON u.id=b.blocked_id WHERE b.blocker_id=? ORDER BY b.created_at DESC LIMIT 200"
      ).bind(me).all<any>();
      const users = (rows.results ?? []).map((user:any) => {
        const { avatar_key, ...publicUser } = user;
        return { ...publicUser, avatar_url: avatar_key ? "/users/" + user.handle + "/avatar" : null };
      });
      return reply({ users });
    }

    if (method === "POST" && path === "/blocks") {
      if (!me) return reply({ error: "UNAUTHORIZED" }, 401);
      const b = await bodyJson(request); const targetHandle = String(b?.handle ?? "").replace(/^@/,"").toLowerCase();
      const target = await env.AMIZOK_DB.prepare("SELECT id FROM users WHERE lower(handle)=?").bind(targetHandle).first<any>();
      if (!target || target.id === me) return reply({ error: "USER_NOT_FOUND" }, 404);
      await env.AMIZOK_DB.prepare("INSERT OR IGNORE INTO blocks (blocker_id,blocked_id) VALUES (?,?)").bind(me,target.id).run();
      await env.AMIZOK_DB.prepare("DELETE FROM follows WHERE (follower_id=? AND followed_id=?) OR (follower_id=? AND followed_id=?)").bind(me,target.id,target.id,me).run();
      return reply({ ok: true });
    }

    if (method === "DELETE" && path === "/blocks") {
      if (!me) return reply({ error:"UNAUTHORIZED" },401);
      const b = await bodyJson(request);
      const handle = String(b?.handle ?? "").replace(/^@/,"").toLowerCase();
      if (!handle) return reply({ error:"HANDLE_REQUIRED" },400);
      await env.AMIZOK_DB.prepare("DELETE FROM blocks WHERE blocker_id=? AND blocked_id=(SELECT id FROM users WHERE lower(handle)=?)").bind(me,handle).run();
      return reply({ ok:true });
    }

    return reply({ error: "NOT_FOUND" }, 404);
  },
};
