from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
ANDROID_API = (ROOT / "app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
WORKER = (ROOT / "backend/cloudflare/src/index.ts").read_text()

CONTRACTS = [
    ("/auth/register", 'method === "POST" && path === "/auth/register"'),
    ("/auth/login", 'method === "POST" && path === "/auth/login"'),
    ("/auth/google/nonce", 'method === "POST" && path === "/auth/google/nonce"'),
    ("/auth/google", 'method === "POST" && path === "/auth/google"'),
    ("/auth/change-password", 'method === "POST" && path === "/auth/change-password"'),
    ('"/account"', 'method === "DELETE" && path === "/account"'),
    ('"/auth/me"', 'method === "GET" && path === "/auth/me"'),
    ('"/profile/avatar"', 'method === "POST" && path === "/profile/avatar"'),
    ('"/profile"', 'method === "POST" && path === "/profile"'),
    ('"/feed', 'method === "GET" && path === "/feed"'),
    ('"/search?q=', 'method === "GET" && path === "/search"'),
    ('"/trending"', 'method === "GET" && path === "/trending"'),
    ('"/users/${enc(handle.removePrefix("@"))}"', 'method === "GET" && path.startsWith("/users/")'),
    ('"/follow"', 'method === "POST" && path === "/follow"'),
    ('"/follow/requests"', 'method === "POST" && path === "/follow/requests"'),
    ('"/conversations"', 'method === "POST" && path === "/conversations"'),
    ('"/conversations/${enc(conversationId)}"', 'const conversationDeleteMatch = path.match(/^\\/conversations\\/([^/]+)$/)'),
    ('"/conversations/${enc(conversationId)}/messages"', 'const conversationMatch = path.match(/^\\/conversations\\/([^/]+)\\/messages$/)'),
    ('"/notifications"', 'method === "GET" && path === "/notifications"'),
    ('"/notifications/read"', 'method === "POST" && path === "/notifications/read"'),
    ('"/blocks"', 'method === "POST" && path === "/blocks"'),
    ('"/reports"', 'method === "POST" && path === "/reports"'),
    ('"/videos/${enc(videoId)}/like"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/${enc(videoId)}/comments"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/${enc(videoId)}/save"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/${enc(videoId)}/view"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/${enc(videoId)}/share"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/${enc(videoId)}/repost"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/${enc(videoId)}/comments/${enc(commentId)}"', 'const commentDeleteMatch = path.match(/^\\/videos\\/([^/]+)\\/comments\\/([^/]+)$/)'),
    ('"/videos/${enc(videoId)}"', 'const deleteVideoMatch = path.match(/^\\/videos\\/([^/]+)$/)'),
    ('"/videos/upload?', 'method === "POST" && path === "/videos/upload"'),
    ('"/stories"', 'method === "GET" && path === "/stories"'),
    ('"/stories/upload?', 'method === "POST" && path === "/stories/upload"'),
    ('"/stories/${enc(storyId)}/view"', 'const storyMatch = path.match(/^\\/stories\\/([^/]+)(?:\\/(media|view|views))?$/)'),
    ('"/stories/${enc(storyId)}/views"', 'const storyMatch = path.match(/^\\/stories\\/([^/]+)(?:\\/(media|view|views))?$/)'),
    ('"/stories/${enc(storyId)}"', 'const storyMatch = path.match(/^\\/stories\\/([^/]+)(?:\\/(media|view|views))?$/)'),
    ('"/creator/analytics"', 'method === "GET" && path === "/creator/analytics"'),
    ('"/creator/visitors"', 'method === "GET" && path === "/creator/visitors"'),
    ('"/wallet"', 'method === "GET" && path === "/wallet"'),
    ('"/wallet/gifts"', 'method === "POST" && path === "/wallet/gifts"'),
    ('"/subscription-plans?', 'method === "GET" && path === "/subscription-plans"'),
    ('"/creator/subscription-plan"', 'method === "POST" && path === "/creator/subscription-plan"'),
    ('"/subscriptions/checkout"', 'method === "POST" && path === "/subscriptions/checkout"'),
    ('"/advertiser/me"', 'method === "GET" && path === "/advertiser/me"'),
    ('"/advertiser/apply"', 'method === "POST" && path === "/advertiser/apply"'),
    ('"/advertiser/campaigns"', 'method === "POST" && path === "/advertiser/campaigns"'),
    ('"/ads/active?', 'method === "GET" && path === "/ads/active"'),
    ('"/admin/overview"', 'method === "GET" && path === "/admin/overview"'),
    ('"/admin/advertising"', 'path.startsWith("/admin/") && method === "GET" && path === "/admin/advertising"'),
    ('"/admin/expenses"', 'method === "POST" && path === "/admin/expenses"'),
]

missing = []
for client_marker, worker_marker in CONTRACTS:
    if client_marker not in ANDROID_API:
        missing.append(f"Android API marker missing: {client_marker}")
    if worker_marker not in WORKER:
        missing.append(f"Worker route marker missing: {worker_marker}")

if missing:
    raise AssertionError("\n".join(missing))

print(f"PASS: {len(CONTRACTS)} Android-to-Worker API route contracts are present.")


# Advertiser payment idempotency binds the key to the complete audited payment payload.
for marker in [
    "prior.reference !== reference",
    "prior.note !== note",
    "prior.received_by !== me",
    "prior.campaign_id !== campaignId",
    "Number(prior.amount_iqd) !== amount",
]:
    assert marker in WORKER, f"Advertiser payment retry fingerprint missing: {marker}"
print("PASS: advertiser payment retries reject changed audit details or a different admin actor.")

# Authentication/session and monetization safety contracts.
# These are source-level regression checks; device/provider integration is
# deliberately left to the final end-to-end test stage.
SESSION_STORE = (ROOT / "app/src/main/java/com/ameer/amizok/data/SecureSessionStore.kt").read_text()

for marker in [
    'const val TRANSFORMATION = "AES/GCM/NoPadding"',
    'Cipher.getInstance(TRANSFORMATION)',
    'KeyStore.getInstance(ANDROID_KEYSTORE)',
    'KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT',
    'setRandomizedEncryptionRequired(true)',
    'securePrefs.edit().putString(TOKEN_VALUE, encrypted).putString(TOKEN_IV, iv).commit()',
]:
    assert marker in SESSION_STORE, f"Encrypted Android session-storage contract missing: {marker}"

for marker in [
    'payload.exp > Math.floor(Date.now()/1000)',
    'crypto.subtle.verify("HMAC"',
    'head.alg !== "HS256"',
    'Math.floor(Date.now()/1000) + 1209600',
]:
    assert marker in WORKER, f"Signed/expiring server session contract missing: {marker}"

google_auth = WORKER.split('if (method === "POST" && path === "/auth/google")', 1)[1].split('if (method === "POST" && path === "/auth/change-password")', 1)[0]
assert 'DELETE FROM google_auth_nonces WHERE nonce=? AND expires_at>=?' in google_auth
assert 'if (!consumed.meta.changes)' in google_auth
assert 'claims.nonce !== expectedNonce' in WORKER
assert 'claims.aud !== expectedAudience' in WORKER
assert 'crypto.subtle.verify(' in WORKER
print("PASS: Android sessions are encrypted with Android Keystore; Worker sessions are signed and expire; Google login consumes a verified one-time nonce.")

account_guard = WORKER.split('const me = await currentUser(request, env);', 1)[1].split('const policy = rateLimitPolicyFor', 1)[0]
assert 'if (!accountState) return reply({ error: "UNAUTHORIZED" }, 401)' in account_guard
assert 'accountState.is_suspended' in account_guard
assert 'path !== "/auth/me" && path !== "/account"' in account_guard
print("PASS: deleted and suspended accounts are rejected by the authenticated request guard.")

checkout = WORKER.split('if (method === "POST" && path === "/subscriptions/checkout")', 1)[1].split('if (method === "GET" && path === "/wallet")', 1)[0]
assert 'PAYMENT_PROVIDER_NOT_CONFIGURED' in checkout
assert 'paymentsEnabled:false' in WORKER
assert 'topUpsEnabled:false' in WORKER
assert 'payoutsEnabled:false' in WORKER
assert 'creatorPayoutsEnabled: false' in WORKER
print("PASS: paid checkout, wallet top-ups and creator payouts remain explicitly disabled without provider integration.")


# Platform expenses must be retry-safe across Android, Worker and D1.
expense_api = Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
expense_ui = Path("../../app/src/main/java/com/ameer/amizok/ui/AdvertiserDashboard.kt").read_text()
expense_worker = Path("src/index.ts").read_text()
expense_worker = expense_worker.split('if (method === "POST" && path === "/admin/expenses")', 1)[1].split("const advertiserReviewMatch", 1)[0]
assert "fun platformExpenseIdempotencyKey(" in expense_api
assert "fun clearPlatformExpenseIdempotencyKey(" in expense_api
assert '.put("idempotencyKey",idempotencyKey)' in expense_api
assert "api.platformExpenseIdempotencyKey(" in expense_ui
assert "api.clearPlatformExpenseIdempotencyKey(" in expense_ui
assert "WHERE idempotency_key=?" in expense_worker
assert "IDEMPOTENCY_KEY_REUSED" in expense_worker
assert "INSERT OR IGNORE INTO platform_expenses" in expense_worker
assert "platform_expenses_idempotency_unique" in Path("migrations/0021_platform_expense_idempotency.sql").read_text()
print("PASS: platform expense retries are idempotent across Android, Worker and D1.")


# The Android API client must explain the rare expense persistence failure.
assert '"EXPENSE_SAVE_FAILED"' in Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
print("PASS: platform expense persistence failures have actionable Arabic feedback.")


# The gift idempotency key must survive a failed wallet refresh. Clearing it
# immediately after POST /wallet/gifts would allow a second debit on retry.
gift_ui = Path("../../app/src/main/java/com/ameer/amizok/ui/AmizokApp.kt").read_text()
gift_start = gift_ui.index("val giftRequestId = api.giftIdempotencyKey(giftRecipient,selectedGift)")
gift_end = gift_ui.index('giftRecipient = ""', gift_start)
gift_flow = gift_ui[gift_start:gift_end]
assert gift_flow.index("api.sendGift(") < gift_flow.index("walletData = api.wallet()")
assert gift_flow.index("walletData = api.wallet()") < gift_flow.index("api.clearGiftIdempotencyKey(")
print("PASS: wallet gift idempotency key is retained until wallet refresh succeeds.")

# Direct-message writes must enforce blocks in both directions before either
# the message row or its notification can be created. Reads alone are not enough.
message_route = WORKER.split('const conversationMatch = path.match', 1)[1].split('if (method === "GET" && path === "/stories")', 1)[0]
message_post = message_route.split('const b = await bodyJson(request);', 1)[1]
assert 'SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)' in message_post
assert 'if (blocked) return reply({ error: "MESSAGING_UNAVAILABLE" }, 403);' in message_post
assert message_post.index('if (blocked) return reply({ error: "MESSAGING_UNAVAILABLE" }, 403);') < message_post.index('INSERT INTO messages')
assert message_post.index('if (blocked) return reply({ error: "MESSAGING_UNAVAILABLE" }, 403);') < message_post.index('INSERT INTO notifications')
print("PASS: direct-message writes reject either-direction blocks before creating messages or notifications.")

# Money-in and cash-out must remain fail-closed until a real payment provider
# and signed webhook lifecycle are implemented; balances cannot be self-funded.
assert 'PAYMENT_PROVIDER_NOT_CONFIGURED' in WORKER
assert 'topUpsEnabled:false,payoutsEnabled:false' in WORKER
assert 'creator_earnings_coins' in WORKER
assert 'if (method === "POST" && path === "/subscriptions/checkout")' in WORKER
assert 'الاشتراكات المدفوعة غير متاحة حالياً' in WORKER
print("PASS: paid subscriptions, coin top-ups and cash payouts remain disabled without a verified payment provider.")


# Video uploads enforce declared and absolute limits while streaming and
# copy chunks directly into one bounded destination buffer.
video_upload = WORKER.split('if (method === "POST" && path === "/videos/upload")', 1)[1].split('const mediaMatch = path.match', 1)[0]
assert 'request.body!.getReader()' in video_upload
assert 'receivedBytes + chunk.value.byteLength > size' in video_upload
assert 'receivedBytes + chunk.value.byteLength > maxSize' in video_upload
assert 'await uploadReader.cancel()' in video_upload
assert 'if (receivedBytes !== size)' in video_upload
assert 'const uploadBytes = new Uint8Array(size)' in video_upload
assert 'uploadBytes.set(chunk.value, receivedBytes)' in video_upload
assert 'request.arrayBuffer()' not in video_upload
print("PASS: video uploads enforce streamed size limits and use one bounded buffer without a duplicate full-file copy.")


# Comment reads must respect either-direction blocks just like feeds, profiles,
# notifications and media access. Anonymous public reads remain supported.
comments_read = WORKER.split('if (videoMatch && videoMatch[2] === "comments" && method === "GET")', 1)[1].split('const commentDeleteMatch', 1)[0]
assert 'b.blocker_id=? AND b.blocked_id=c.user_id' in comments_read
assert 'b.blocker_id=c.user_id AND b.blocked_id=?' in comments_read
assert ').bind(videoId,me,me,me).all()' in comments_read
print("PASS: video comment reads hide authors who are blocked in either direction while preserving anonymous public reads.")


# Avatar uploads must enforce actual streamed bytes instead of forwarding an
# untrusted request stream based only on Content-Length.
avatar_upload = WORKER.split('if (method === "POST" && path === "/profile/avatar")', 1)[1].split('if (method === "GET" && path === "/profile/avatar")', 1)[0]
assert 'request.body!.getReader()' in avatar_upload
assert 'receivedBytes + chunk.value.byteLength > size' in avatar_upload
assert 'receivedBytes + chunk.value.byteLength > 5 * 1024 * 1024' in avatar_upload
assert 'await avatarReader.cancel()' in avatar_upload
assert 'if (receivedBytes !== size)' in avatar_upload
assert 'body:avatarBytes' in avatar_upload
assert 'body:request.body' not in avatar_upload
print("PASS: avatar uploads enforce the actual streamed byte count and the 5 MiB cap.")


# Video media must forward both Range and If-Range so seeking remains
# efficient when the player sends a cache validator.
video_media = WORKER.split('const mediaMatch = path.match', 1)[1].split('const deleteVideoMatch', 1)[0]
assert 'for (const name of ["Range","If-Range"])' in video_media
assert 'request.headers.get(name)' in video_media
print("PASS: video media forwards conditional byte-range headers for efficient seeking.")
