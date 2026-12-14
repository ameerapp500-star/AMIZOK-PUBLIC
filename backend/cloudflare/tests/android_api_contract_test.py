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
    ('"/users/\${enc(handle.removePrefix("@"))}"', 'method === "GET" && path.startsWith("/users/")'),
    ('"/follow"', 'method === "POST" && path === "/follow"'),
    ('"/follow/requests"', 'method === "POST" && path === "/follow/requests"'),
    ('"/conversations"', 'method === "POST" && path === "/conversations"'),
    ('"/conversations/\${enc(conversationId)}"', 'const conversationDeleteMatch = path.match(/^\\/conversations\\/([^/]+)$/)'),
    ('"/conversations/\${enc(conversationId)}/messages"', 'const conversationMatch = path.match(/^\\/conversations\\/([^/]+)\\/messages$/)'),
    ('"/notifications"', 'method === "GET" && path === "/notifications"'),
    ('"/notifications/read"', 'method === "POST" && path === "/notifications/read"'),
    ('"/blocks"', 'method === "POST" && path === "/blocks"'),
    ('"/reports"', 'method === "POST" && path === "/reports"'),
    ('"/videos/\${enc(videoId)}/like"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/\${enc(videoId)}/comments"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/\${enc(videoId)}/save"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/\${enc(videoId)}/view"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/\${enc(videoId)}/share"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/\${enc(videoId)}/repost"', 'const videoMatch = path.match(/^\\/videos\\/([^/]+)\\/(like|comments|save|view|share|repost)$/)'),
    ('"/videos/\${enc(videoId)}/comments/\${enc(commentId)}"', 'const commentDeleteMatch = path.match(/^\\/videos\\/([^/]+)\\/comments\\/([^/]+)$/)'),
    ('"/videos/\${enc(videoId)}"', 'const deleteVideoMatch = path.match(/^\\/videos\\/([^/]+)$/)'),
    ('"/videos/upload?', 'method === "POST" && path === "/videos/upload"'),
    ('"/stories"', 'method === "GET" && path === "/stories"'),
    ('"/stories/upload?', 'method === "POST" && path === "/stories/upload"'),
    ('"/stories/\${enc(storyId)}/view"', 'const storyMatch = path.match(/^\\/stories\\/([^/]+)(?:\\/(media|view|views))?$/)'),
    ('"/stories/\${enc(storyId)}/views"', 'const storyMatch = path.match(/^\\/stories\\/([^/]+)(?:\\/(media|view|views))?$/)'),
    ('"/stories/\${enc(storyId)}"', 'const storyMatch = path.match(/^\\/stories\\/([^/]+)(?:\\/(media|view|views))?$/)'),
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
