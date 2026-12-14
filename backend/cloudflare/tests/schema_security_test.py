import sqlite3
from pathlib import Path

db = sqlite3.connect(":memory:")
db.execute("PRAGMA foreign_keys = ON")
db.executescript(Path("migrations/0001_init.sql").read_text())
db.executescript(Path("migrations/0002_google_auth.sql").read_text())
db.executescript(Path("migrations/0003_video_shares.sql").read_text())
db.executescript(Path("migrations/0004_video_reposts.sql").read_text())
db.executescript(Path("migrations/0005_stories.sql").read_text())
db.executescript(Path("migrations/0006_wallet_gifts.sql").read_text())
db.executescript(Path("migrations/0007_creator_subscriptions.sql").read_text())
db.executescript(Path("migrations/0008_user_suspension.sql").read_text())
db.executescript(Path("migrations/0009_profile_visits.sql").read_text())
db.executescript(Path("migrations/0010_advertising.sql").read_text())
db.executescript(Path("migrations/0011_platform_finances.sql").read_text())
db.executescript(Path("migrations/0012_image_posts.sql").read_text())
db.executescript(Path("migrations/0013_api_rate_limits.sql").read_text())

users = [
    ("owner_public", "public_owner", 0),
    ("owner_private", "private_owner", 1),
    ("viewer", "viewer", 0),
    ("blocked_owner", "blocked_owner", 0),
]
db.executemany(
    "INSERT INTO users (id, handle, display_name, is_private) VALUES (?, ?, ?, ?)",
    [(uid, handle, handle, private) for uid, handle, private in users],
)

# Story-report migration preserves existing reports and permits story targets.
db.execute(
    "INSERT INTO reports (id,reporter_id,target_type,target_id,reason) VALUES ('legacy_report','viewer','video','v_public','legacy')"
)
db.executescript(Path("migrations/0014_story_reports.sql").read_text())
assert db.execute("SELECT target_type,target_id FROM reports WHERE id='legacy_report'").fetchone() == ("video","v_public")
db.executescript(Path("migrations/0015_media_deletion_queue.sql").read_text())
db.executescript(Path("migrations/0016_advertiser_payment_idempotency.sql").read_text())
db.executescript(Path("migrations/0017_message_send_idempotency.sql").read_text())
db.executescript(Path("migrations/0018_ad_campaign_idempotency.sql").read_text())
db.executescript(Path("migrations/0019_report_deduplication.sql").read_text())
db.executescript(Path("migrations/0020_direct_conversation_uniqueness.sql").read_text())
db.executescript(Path("migrations/0021_platform_expense_idempotency.sql").read_text())
# A direct pair can own only one active conversation key; clearing it allows a fresh chat.
db.execute(
    "INSERT INTO conversations (id,direct_pair_key) VALUES ('direct_chat_1','owner_public:viewer')"
)
try:
    db.execute(
        "INSERT INTO conversations (id,direct_pair_key) VALUES ('direct_chat_2','owner_public:viewer')"
    )
    raise AssertionError("Direct conversation pair keys must be unique.")
except sqlite3.IntegrityError:
    pass
db.execute("UPDATE conversations SET direct_pair_key=NULL WHERE id='direct_chat_1'")
db.execute(
    "INSERT INTO conversations (id,direct_pair_key) VALUES ('direct_chat_2','owner_public:viewer')"
)
assert db.execute(
    "SELECT COUNT(*) FROM conversations WHERE direct_pair_key='owner_public:viewer'"
).fetchone()[0] == 1
db.execute(
    "INSERT INTO reports (id,reporter_id,target_type,target_id,reason) VALUES ('story_report','viewer','story','story_public','inappropriate_story')"
)
assert db.execute("SELECT target_type FROM reports WHERE id='story_report'").fetchone() == ("story",)
# The same reporter cannot create duplicate reports for the same target and reason.
db.execute(
    "INSERT INTO reports (id,reporter_id,target_type,target_id,reason) VALUES ('duplicate_report_1','viewer','video','v_public','inappropriate')"
)
db.execute(
    "INSERT OR IGNORE INTO reports (id,reporter_id,target_type,target_id,reason) VALUES ('duplicate_report_2','viewer','video','v_public','inappropriate')"
)
assert db.execute(
    "SELECT COUNT(*) FROM reports WHERE reporter_id='viewer' AND target_type='video' AND target_id='v_public' AND reason='inappropriate'"
).fetchone()[0] == 1


# Creator/public profile view totals count daily visits, not only lifetime unique people.
assert "(SELECT COUNT(*) FROM profile_visits WHERE profile_id=?) AS profile_views" in Path("src/index.ts").read_text()
assert "(SELECT COUNT(*) FROM profile_visits WHERE profile_id=?) profile_views" in Path("src/index.ts").read_text()
print("PASS: profile visit totals count repeat visits on separate days.")

# Repeated advertiser applications preserve approval only when all submitted details are unchanged.
advertiser_worker = Path("src/index.ts").read_text()
assert "THEN advertiser_profiles.status ELSE 'pending' END" in advertiser_worker
assert "THEN advertiser_profiles.reviewed_by ELSE NULL END" in advertiser_worker
print("PASS: advertiser re-submission does not revoke approval unless details change.")


# Profile visits are unique per visitor per day and exclude self-visits at the API layer.
db.execute("INSERT OR IGNORE INTO profile_visits (profile_id,visitor_id,visit_day) VALUES ('owner_public','viewer','2026-12-12')")
db.execute("INSERT OR IGNORE INTO profile_visits (profile_id,visitor_id,visit_day) VALUES ('owner_public','viewer','2026-12-12')")
assert db.execute("SELECT COUNT(*) FROM profile_visits WHERE profile_id='owner_public'").fetchone() == (1,)
db.execute("INSERT OR IGNORE INTO profile_visits (profile_id,visitor_id,visit_day) VALUES ('owner_public','owner_private','2026-12-12')")
# The same visitor on another day is a new profile visit, but still one unique visitor.
db.execute("INSERT OR IGNORE INTO profile_visits (profile_id,visitor_id,visit_day) VALUES ('owner_public','viewer','2026-12-13')")
assert db.execute("SELECT COUNT(*) FROM profile_visits WHERE profile_id='owner_public'").fetchone() == (3,)
assert db.execute("SELECT COUNT(DISTINCT visitor_id) FROM profile_visits WHERE profile_id='owner_public'").fetchone() == (2,)

db.execute("INSERT OR IGNORE INTO blocks (blocker_id,blocked_id) VALUES ('owner_public','viewer')")
visible_profile_visitors = db.execute("""
    SELECT pv.visitor_id,MAX(pv.created_at)
    FROM profile_visits pv
    WHERE pv.profile_id='owner_public' AND pv.visitor_id<>'owner_public'
      AND NOT EXISTS (
        SELECT 1 FROM blocks b
        WHERE (b.blocker_id='owner_public' AND b.blocked_id=pv.visitor_id)
           OR (b.blocker_id=pv.visitor_id AND b.blocked_id='owner_public')
      )
    GROUP BY pv.visitor_id
    ORDER BY MAX(pv.created_at) DESC
    LIMIT 50
""").fetchall()
assert {row[0] for row in visible_profile_visitors} == {"owner_private"}, visible_profile_visitors
db.execute("DELETE FROM blocks WHERE blocker_id='owner_public' AND blocked_id='viewer'")

# Account suspension defaults to active and can be reversed by an administrator.
assert db.execute("SELECT is_suspended FROM users WHERE id='viewer'").fetchone() == (0,)
db.execute("UPDATE users SET is_suspended=1 WHERE id='viewer'")
assert db.execute("SELECT is_suspended FROM users WHERE id='viewer'").fetchone() == (1,)
db.execute("UPDATE users SET is_suspended=0 WHERE id='viewer'")
assert db.execute("SELECT is_suspended FROM users WHERE id='viewer'").fetchone() == (0,)
videos = [
    ("v_public", "owner_public", "public"),
    ("v_private_account", "owner_private", "public"),
    ("v_followers", "owner_public", "followers"),
    ("v_private_video", "owner_public", "private"),
    ("v_blocked", "blocked_owner", "public"),
]
db.executemany(
    "INSERT INTO videos (id, user_id, caption, media_key, visibility, status) VALUES (?, ?, ?, ?, ?, 'published')",
    [(vid, uid, vid, vid + ".mp4", visibility) for vid, uid, visibility in videos],
)
db.execute("INSERT INTO videos (id,user_id,caption,media_key,media_type,visibility,status) VALUES ('v_image','owner_public','صورة اختبار','posts/photo.jpg','image','public','hidden')")
assert db.execute("SELECT media_type FROM videos WHERE id='v_public'").fetchone() == ("video",)
assert db.execute("SELECT media_type FROM videos WHERE id='v_image'").fetchone() == ("image",)
try:
    db.execute("INSERT INTO videos (id,user_id,media_key,media_type) VALUES ('v_bad_type','owner_public','bad.bin','audio')")
    raise AssertionError("Unsupported post media types must be rejected.")
except sqlite3.IntegrityError:
    pass
db.execute(
    "INSERT INTO follows (follower_id, followed_id, status) VALUES ('viewer', 'owner_private', 'accepted')"
)
db.execute(
    "INSERT INTO blocks (blocker_id, blocked_id) VALUES ('viewer', 'blocked_owner')"
)

feed_sql = """
SELECT v.id
FROM videos v JOIN users u ON u.id=v.user_id
WHERE v.status='published' AND v.visibility='public'
  AND (? IS NULL OR NOT EXISTS(
    SELECT 1 FROM blocks b WHERE b.blocker_id=? AND b.blocked_id=u.id
  ) AND NOT EXISTS(
    SELECT 1 FROM blocks b2 WHERE b2.blocker_id=u.id AND b2.blocked_id=?
  ))
  AND (u.is_private=0 OR u.id=? OR EXISTS(
    SELECT 1 FROM follows f
    WHERE f.follower_id=? AND f.followed_id=u.id AND f.status='accepted'
  ))
ORDER BY v.id
"""

anonymous = {row[0] for row in db.execute(feed_sql, (None, None, None, None, None))}
assert anonymous == {"v_public", "v_blocked"}, anonymous  # Anonymous viewers have no per-user block list.

viewer = {row[0] for row in db.execute(feed_sql, ("viewer", "viewer", "viewer", "viewer", "viewer"))}
assert viewer == {"v_private_account", "v_public"}, viewer

owner = {row[0] for row in db.execute(feed_sql, ("owner_private",) * 5)}
assert "v_private_account" in owner, owner
assert "v_blocked" not in viewer, viewer
assert "v_followers" not in viewer and "v_private_video" not in viewer, viewer

required_tables = {
    "users", "videos", "follows", "likes", "saves", "comments",
    "notifications", "conversations", "conversation_members", "messages",
    "blocks", "reports", "sounds", "video_sounds", "video_views",
    "auth_identities", "google_auth_nonces", "video_shares", "video_reposts", "stories", "story_views", "wallet_accounts", "wallet_transactions",
    "advertiser_profiles", "ad_campaigns", "ad_campaign_events", "advertiser_payments", "advertiser_media", "platform_expenses",
    "api_rate_limits", "media_deletion_queue",
}
tables = {row[0] for row in db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
assert required_tables <= tables, required_tables - tables
assert not list(db.execute("PRAGMA foreign_key_check"))

# Re-submitting unchanged advertiser details must not revoke an existing approval.
advertiser_upsert_sql = """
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
"""
db.execute("INSERT INTO advertiser_profiles (user_id,business_name,category,phone,contact_url,province,status,reviewed_by,reviewed_at,review_note) VALUES ('blocked_owner','Demo Shop','retail','12345678','','all_iraq','approved','owner_private','2026-12-14 10:00:00','verified')")
db.execute(advertiser_upsert_sql,("blocked_owner","Demo Shop","retail","12345678","","all_iraq"))
same_profile = db.execute("SELECT status,reviewed_by,reviewed_at,review_note FROM advertiser_profiles WHERE user_id='blocked_owner'").fetchone()
assert same_profile == ("approved","owner_private","2026-12-14 10:00:00","verified"), same_profile
db.execute(advertiser_upsert_sql,("blocked_owner","Demo Shop Updated","retail","12345678","","all_iraq"))
changed_profile = db.execute("SELECT status,reviewed_by,reviewed_at,review_note FROM advertiser_profiles WHERE user_id='blocked_owner'").fetchone()
assert changed_profile == ("pending",None,None,""), changed_profile

# Rate-limit counters are isolated by endpoint, actor and fixed time window.
db.execute(
    "INSERT INTO api_rate_limits (bucket,actor_key,window_start,hit_count,expires_at) VALUES ('login','ip:test-hash',1000,1,1900)"
)
db.execute(
    """INSERT INTO api_rate_limits (bucket,actor_key,window_start,hit_count,expires_at)
       VALUES ('login','ip:test-hash',1000,1,1900)
       ON CONFLICT(bucket,actor_key,window_start)
       DO UPDATE SET hit_count=api_rate_limits.hit_count+1"""
)
assert db.execute(
    "SELECT hit_count FROM api_rate_limits WHERE bucket='login' AND actor_key='ip:test-hash' AND window_start=1000"
).fetchone() == (2,)
assert db.execute(
    "SELECT COUNT(*) FROM api_rate_limits WHERE bucket='register' AND actor_key='ip:test-hash'"
).fetchone() == (0,)
try:
    db.execute(
        "INSERT INTO api_rate_limits (bucket,actor_key,window_start,hit_count,expires_at) VALUES ('bad','actor',1000,-1,1900)"
    )
    raise AssertionError("Negative rate-limit counters must be rejected.")
except sqlite3.IntegrityError:
    pass


# Google identities are provider-scoped, unique, and cascade with their AMIZOK account.
db.execute(
    "INSERT INTO auth_identities (provider,provider_subject,user_id) VALUES ('google','google-sub-owner','owner_public')"
)
db.execute(
    "INSERT INTO google_auth_nonces (nonce,expires_at) VALUES ('one-time-nonce',strftime('%s','now')+300)"
)
assert db.execute(
    "SELECT user_id FROM auth_identities WHERE provider='google' AND provider_subject='google-sub-owner'"
).fetchone() == ("owner_public",)
try:
    db.execute(
        "INSERT INTO auth_identities (provider,provider_subject,user_id) VALUES ('google','google-sub-owner','viewer')"
    )
    raise AssertionError("duplicate Google subject must be rejected")
except sqlite3.IntegrityError:
    pass
db.execute("DELETE FROM users WHERE id='owner_public'")
assert db.execute(
    "SELECT COUNT(*) FROM auth_identities WHERE provider_subject='google-sub-owner'"
).fetchone()[0] == 0
# Restore the fixture user for the remaining inbox/search/analytics tests.
db.execute(
    "INSERT INTO users (id,handle,display_name,is_private) VALUES ('owner_public','public_owner','public_owner',0)"
)
# The cascade assertion also removed this user's videos; restore fixtures for later SQL checks.
db.executemany(
    "INSERT INTO videos (id,user_id,caption,media_key,visibility,status) VALUES (?,?,?,?,?,'published')",
    [
        ("v_public","owner_public","v_public","v_public.mp4","public"),
        ("v_followers","owner_public","v_followers","v_followers.mp4","followers"),
        ("v_private_video","owner_public","v_private_video","v_private_video.mp4","private"),
    ],
)



# Advertiser campaign prices, partial payments, outstanding balances and expenses.
db.execute(
    "INSERT INTO advertiser_profiles (user_id,business_name,category,phone,status) VALUES ('viewer','Test Shop','Retail','07800000000','approved')"
)
db.execute(
    "INSERT INTO ad_campaigns (id,advertiser_id,title,media_type,media_url,package_days,status,price_iqd) VALUES ('ad_campaign_1','viewer','Test campaign','image','https://example.test/ad.jpg',7,'pending_payment',100000)"
)
# Campaign creation retries must preserve the original campaign and reject key reuse.
db.execute(
    "INSERT INTO ad_campaigns (id,advertiser_id,title,media_type,media_url,package_days,idempotency_key) VALUES ('ad_campaign_retry_1','viewer','Retry-safe campaign','image','https://example.test/retry.jpg',7,'campaign-retry-key-0001')"
)
try:
    db.execute(
        "INSERT INTO ad_campaigns (id,advertiser_id,title,media_type,media_url,package_days,idempotency_key) VALUES ('ad_campaign_retry_2','viewer','Different campaign','image','https://example.test/other.jpg',7,'campaign-retry-key-0001')"
    )
    raise AssertionError("Campaign idempotency keys must be unique per advertiser.")
except sqlite3.IntegrityError:
    pass
assert db.execute("SELECT COUNT(*) FROM ad_campaigns WHERE advertiser_id='viewer' AND idempotency_key='campaign-retry-key-0001'").fetchone()[0] == 1
db.execute(
    "INSERT INTO advertiser_payments (id,campaign_id,advertiser_id,amount_iqd,method,received_by,idempotency_key) VALUES ('ad_payment_1','ad_campaign_1','viewer',40000,'zain_cash','owner_public','payment-retry-key-0001')"
)
try:
    db.execute(
        "INSERT INTO advertiser_payments (id,campaign_id,advertiser_id,amount_iqd,method,received_by,idempotency_key) VALUES ('ad_payment_retry','ad_campaign_1','viewer',40000,'zain_cash','owner_public','payment-retry-key-0001')"
    )
    raise AssertionError("Payment idempotency keys must be unique.")
except sqlite3.IntegrityError:
    pass
assert db.execute("SELECT COUNT(*) FROM advertiser_payments WHERE idempotency_key='payment-retry-key-0001'").fetchone()[0] == 1
db.execute(
    "INSERT INTO platform_expenses (id,amount_iqd,category,note,created_by,idempotency_key) VALUES ('expense_1',10000,'Hosting','Monthly hosting','owner_public','expense-retry-key-0001')"
)
db.execute(
    "INSERT OR IGNORE INTO platform_expenses (id,amount_iqd,category,note,created_by,idempotency_key) VALUES ('expense_duplicate',10000,'Hosting','Monthly hosting','owner_public','expense-retry-key-0001')"
)
assert db.execute("SELECT COUNT(*) FROM platform_expenses WHERE idempotency_key='expense-retry-key-0001'").fetchone()[0] == 1
try:
    db.execute(
        "INSERT INTO platform_expenses (id,amount_iqd,category,note,created_by,idempotency_key) VALUES ('expense_key_reuse',20000,'Marketing','Different expense','owner_public','expense-retry-key-0001')"
    )
    raise AssertionError("Platform expense idempotency keys must be unique.")
except sqlite3.IntegrityError:
    pass
finance = db.execute("""
    SELECT
      (SELECT COALESCE(SUM(amount_iqd),0) FROM advertiser_payments WHERE status='received'),
      (SELECT COALESCE(SUM(amount_iqd),0) FROM platform_expenses),
      (SELECT COALESCE(SUM(MAX(c.price_iqd-COALESCE((SELECT SUM(p.amount_iqd) FROM advertiser_payments p WHERE p.campaign_id=c.id AND p.status='received'),0),0)),0)
       FROM ad_campaigns c WHERE c.status IN ('pending_payment','active','paused','completed'))
""").fetchone()
assert finance == (40000,10000,60000), finance
db.execute(
    "INSERT INTO advertiser_payments (id,campaign_id,advertiser_id,amount_iqd,method,received_by) VALUES ('ad_payment_2','ad_campaign_1','viewer',60000,'superqi','owner_public')"
)
remaining = db.execute("""
    SELECT MAX(price_iqd-(SELECT COALESCE(SUM(amount_iqd),0) FROM advertiser_payments WHERE campaign_id='ad_campaign_1' AND status='received'),0)
    FROM ad_campaigns WHERE id='ad_campaign_1'
""").fetchone()[0]
assert remaining == 0, remaining
try:
    db.execute("INSERT INTO advertiser_payments (id,campaign_id,advertiser_id,amount_iqd,method,received_by) VALUES ('ad_payment_over','ad_campaign_1','viewer',1,'cash','owner_public')")
    raise AssertionError("Campaign payments must not exceed the approved campaign price.")
except sqlite3.IntegrityError:
    pass
assert db.execute("SELECT COUNT(*) FROM platform_expenses").fetchone()[0] == 1
print("PASS: advertiser campaign pricing, partial payment ledger and platform expenses.")

print(f"PASS: {len(tables)} tables, foreign keys, and private-feed visibility cases.")

# Exercise the SQL used by inbox, direct messages, follow requests, and notifications.
db.execute("INSERT INTO conversations (id) VALUES ('conversation_1')")
db.executemany(
    "INSERT INTO conversation_members (conversation_id,user_id) VALUES (?,?)",
    [("conversation_1","viewer"),("conversation_1","owner_public")],
)
db.execute(
    "INSERT INTO messages (id,conversation_id,sender_id,body) VALUES ('message_1','conversation_1','owner_public','hello')"
)
db.execute(
    "INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES ('notice_1','viewer','owner_public','message','conversation_1')"
)
inbox = db.execute("""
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
""",("viewer","viewer","viewer")).fetchone()
assert inbox[0] == "conversation_1" and inbox[2] == "hello" and inbox[4] == "public_owner", inbox
db.execute("INSERT INTO blocks (blocker_id,blocked_id) VALUES ('owner_public','viewer')")
blocked_inbox = db.execute("""
    SELECT c.id,
      (SELECT m.body FROM messages m WHERE m.conversation_id=c.id ORDER BY m.created_at DESC LIMIT 1) AS last_message
    FROM conversations c JOIN conversation_members mine ON mine.conversation_id=c.id
    WHERE mine.user_id=?
      AND NOT EXISTS (
        SELECT 1 FROM conversation_members other_member
        JOIN blocks b ON
          (b.blocker_id=mine.user_id AND b.blocked_id=other_member.user_id)
          OR (b.blocker_id=other_member.user_id AND b.blocked_id=mine.user_id)
        WHERE other_member.conversation_id=c.id AND other_member.user_id<>mine.user_id
      )
""",("viewer",)).fetchall()
assert blocked_inbox == [], blocked_inbox
db.execute("DELETE FROM blocks WHERE blocker_id='owner_public' AND blocked_id='viewer'")
message_rows = db.execute(
    "SELECT m.id,m.sender_id,m.body,m.created_at,u.handle,u.display_name FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.conversation_id=? ORDER BY m.created_at DESC LIMIT ?",
    ("conversation_1",50),
).fetchall()
assert len(message_rows) == 1 and message_rows[0][2] == "hello", message_rows
try:
    db.execute(
        "INSERT INTO messages (id,conversation_id,sender_id,body,client_message_id) VALUES ('message_retry','conversation_1','viewer','retry-safe body','client-message-key-001')"
    )
    db.execute(
        "INSERT INTO messages (id,conversation_id,sender_id,body,client_message_id) VALUES ('message_retry_duplicate','conversation_1','viewer','retry-safe body','client-message-key-001')"
    )
    raise AssertionError("A client message idempotency key must not create duplicate messages.")
except sqlite3.IntegrityError:
    pass
assert db.execute("SELECT COUNT(*) FROM messages WHERE sender_id='viewer' AND client_message_id='client-message-key-001'").fetchone()[0] == 1
notice_rows = db.execute(
    "SELECT n.id,n.kind,n.entity_id,n.is_read,n.created_at,u.handle,u.display_name FROM notifications n LEFT JOIN users u ON u.id=n.actor_id WHERE n.recipient_id=? AND (n.actor_id IS NULL OR NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id=n.recipient_id AND b.blocked_id=n.actor_id) OR (b.blocker_id=n.actor_id AND b.blocked_id=n.recipient_id))) ORDER BY n.created_at DESC LIMIT ?",
    ("viewer",30),
).fetchall()
assert len(notice_rows) == 1 and notice_rows[0][1] == "message", notice_rows

db.execute("INSERT INTO blocks (blocker_id,blocked_id) VALUES ('viewer','owner_public')")
blocked_notices = db.execute(
    "SELECT n.id,n.kind,n.entity_id,u.handle FROM notifications n LEFT JOIN users u ON u.id=n.actor_id WHERE n.recipient_id=? AND (n.actor_id IS NULL OR NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id=n.recipient_id AND b.blocked_id=n.actor_id) OR (b.blocker_id=n.actor_id AND b.blocked_id=n.recipient_id)))",
    ("viewer",),
).fetchall()
assert blocked_notices == [], blocked_notices
db.execute("DELETE FROM blocks WHERE blocker_id='viewer' AND blocked_id='owner_public'")
db.execute("INSERT INTO blocks (blocker_id,blocked_id) VALUES ('owner_public','viewer')")
reverse_blocked_notices = db.execute(
    "SELECT n.id,n.kind,n.entity_id,u.handle FROM notifications n LEFT JOIN users u ON u.id=n.actor_id WHERE n.recipient_id=? AND (n.actor_id IS NULL OR NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id=n.recipient_id AND b.blocked_id=n.actor_id) OR (b.blocker_id=n.actor_id AND b.blocked_id=n.recipient_id)))",
    ("viewer",),
).fetchall()
assert reverse_blocked_notices == [], reverse_blocked_notices
db.execute("DELETE FROM blocks WHERE blocker_id='owner_public' AND blocked_id='viewer'")
db.execute(
    "INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES ('notice_owner','owner_public','viewer','follow','viewer')"
)
db.execute("DELETE FROM notifications WHERE recipient_id=?",("viewer",))
assert db.execute("SELECT COUNT(*) FROM notifications WHERE recipient_id='viewer'").fetchone()[0] == 0
assert db.execute("SELECT COUNT(*) FROM notifications WHERE recipient_id='owner_public'").fetchone()[0] == 1
print("PASS: conversation, message, and notification query smoke tests, including account-scoped clear-all.")

notification_worker_source = Path("src/index.ts").read_text().split('if (method === "GET" && path === "/notifications")', 1)[1].split('if (method === "POST" && path === "/notifications/read")', 1)[0]
assert "n.actor_id IS NULL OR NOT EXISTS" in notification_worker_source
assert "b.blocker_id=n.recipient_id AND b.blocked_id=n.actor_id" in notification_worker_source
assert "b.blocker_id=n.actor_id AND b.blocked_id=n.recipient_id" in notification_worker_source
print("PASS: notifications hide actors when either participant blocks the other.")


# Exercise discovery search ranking: exact handles and prefixes precede partial matches.
db.execute(
    "INSERT INTO users (id,handle,display_name,is_private) VALUES ('search_partial','xpublic_owner','Partial Public Match',0)"
)
search_users = db.execute(
    """SELECT id,handle,display_name,bio,is_private FROM users
       WHERE (lower(handle) LIKE lower(?) ESCAPE '\\' OR lower(display_name) LIKE lower(?) ESCAPE '\\')
       ORDER BY CASE WHEN lower(handle)=lower(?) THEN 0
                     WHEN lower(handle) LIKE lower(?) ESCAPE '\\' THEN 1
                     WHEN lower(display_name)=lower(?) THEN 2
                     WHEN lower(display_name) LIKE lower(?) ESCAPE '\\' THEN 3
                     ELSE 4 END, lower(handle) LIMIT 20""",
    ("%public%","%public%","public","public%","public","public%"),
).fetchall()
assert search_users[0][1] == "public_owner", search_users
assert any(row[1] == "xpublic_owner" for row in search_users), search_users
# Private-account bios stay hidden in discovery until the viewer is an accepted follower.
db.execute(
    "INSERT INTO users (id,handle,display_name,bio,is_private) VALUES ('search_private','public_private','Private Search','secret bio',1)"
)
private_search_sql = """SELECT id,handle,display_name,
    CASE WHEN is_private=1 AND (? IS NULL OR id<>?)
         AND NOT EXISTS(SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=users.id AND f.status='accepted')
         THEN '' ELSE bio END AS bio,is_private
    FROM users
    WHERE (lower(handle) LIKE lower(?) ESCAPE '\\' OR lower(display_name) LIKE lower(?) ESCAPE '\\')
      AND (? IS NULL OR id<>?) AND id='search_private'
    ORDER BY CASE WHEN lower(handle)=lower(?) THEN 0
                  WHEN lower(handle) LIKE lower(?) ESCAPE '\\' THEN 1
                  WHEN lower(display_name)=lower(?) THEN 2
                  WHEN lower(display_name) LIKE lower(?) ESCAPE '\\' THEN 3
                  ELSE 4 END, lower(handle) LIMIT 20"""
def search_private_bio(viewer_id):
    return db.execute(
        private_search_sql,
        (viewer_id,viewer_id,viewer_id,"%public%","%public%",viewer_id,viewer_id,
         "public","public%","public","public%"),
    ).fetchone()
assert search_private_bio(None)[3] == "", search_private_bio(None)
assert search_private_bio("viewer")[3] == "", search_private_bio("viewer")
db.execute(
    "INSERT INTO follows (follower_id,followed_id,status) VALUES ('viewer','search_private','accepted')"
)
assert search_private_bio("viewer")[3] == "secret bio", search_private_bio("viewer")
db.execute("DELETE FROM users WHERE id='search_private'")

db.execute("DELETE FROM users WHERE id='search_partial'")
search_videos = db.execute("""
    SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.duration_ms,v.created_at,
      u.handle,u.display_name
    FROM videos v JOIN users u ON u.id=v.user_id
    WHERE v.status='published' AND v.visibility='public' AND v.caption LIKE ? ESCAPE '\\'
      AND (u.is_private=0 OR u.id=? OR EXISTS(
        SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=u.id AND f.status='accepted'
      ))
      AND (? IS NULL OR NOT EXISTS(SELECT 1 FROM blocks b WHERE b.blocker_id=? AND b.blocked_id=u.id)
        AND NOT EXISTS(SELECT 1 FROM blocks b2 WHERE b2.blocker_id=u.id AND b2.blocked_id=?))
    ORDER BY v.created_at DESC LIMIT 30
""",("%v_public%","viewer","viewer","viewer","viewer","viewer")).fetchall()
assert any(row[0] == "v_public" for row in search_videos), search_videos
trending = db.execute("""
    SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.duration_ms,v.created_at,
      u.handle,u.display_name,
      (SELECT COUNT(*) FROM likes l WHERE l.video_id=v.id) AS like_count,
      (SELECT COUNT(*) FROM comments c WHERE c.video_id=v.id) AS comment_count
    FROM videos v JOIN users u ON u.id=v.user_id
    WHERE v.status='published' AND v.visibility='public'
      AND v.created_at >= datetime('now','-7 days')
      AND (u.is_private=0 OR u.id=? OR EXISTS(
        SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=u.id AND f.status='accepted'
      ))
      AND (? IS NULL OR NOT EXISTS(SELECT 1 FROM blocks b WHERE b.blocker_id=? AND b.blocked_id=u.id)
        AND NOT EXISTS(SELECT 1 FROM blocks b2 WHERE b2.blocker_id=u.id AND b2.blocked_id=?))
    ORDER BY (like_count*2 + comment_count*3) DESC,v.created_at DESC LIMIT 30
""",("viewer","viewer","viewer","viewer","viewer")).fetchall()
assert all(row[0] != "v_blocked" for row in trending), trending
print("PASS: discovery search and trending SQL smoke tests.")

# Verify per-user daily view de-duplication and creator analytics aggregation.
view_handler_source = Path("src/index.ts").read_text().split('if (videoMatch && videoMatch[2] === "view" && method === "POST")', 1)[1].split('if (videoMatch && videoMatch[2] === "like" && method === "POST")', 1)[0]
assert 'SELECT user_id FROM videos WHERE id=?' in view_handler_source
assert 'if (videoOwner?.user_id === me) return reply({ ok:true,ignored:true });' in view_handler_source
assert view_handler_source.index("videoOwner?.user_id === me") < view_handler_source.index("INSERT INTO video_views")
db.execute(
    "INSERT INTO video_views (video_id,viewer_id,view_day,watched_ms) VALUES (?,?,date('now'),?) ON CONFLICT(video_id,viewer_id,view_day) DO UPDATE SET watched_ms=MAX(video_views.watched_ms,excluded.watched_ms),created_at=CURRENT_TIMESTAMP",
    ("v_public","viewer",12000),
)
db.execute(
    "INSERT INTO video_views (video_id,viewer_id,view_day,watched_ms) VALUES (?,?,date('now'),?) ON CONFLICT(video_id,viewer_id,view_day) DO UPDATE SET watched_ms=MAX(video_views.watched_ms,excluded.watched_ms),created_at=CURRENT_TIMESTAMP",
    ("v_public","viewer",8000),
)
assert db.execute("SELECT COUNT(*),MAX(watched_ms) FROM video_views WHERE video_id='v_public'").fetchone() == (1,12000)
analytics = db.execute("""
    SELECT
      (SELECT COUNT(*) FROM videos WHERE user_id=? AND status='published') AS videos,
      (SELECT COUNT(*) FROM video_views vv JOIN videos v ON v.id=vv.video_id WHERE v.user_id=?) AS views,
      (SELECT COUNT(*) FROM video_views vv JOIN videos v ON v.id=vv.video_id WHERE v.user_id=? AND vv.view_day>=date('now','-6 days')) AS views_7d,
      (SELECT COUNT(*) FROM likes l JOIN videos v ON v.id=l.video_id WHERE v.user_id=?) AS likes,
      (SELECT COUNT(*) FROM comments c JOIN videos v ON v.id=c.video_id WHERE v.user_id=?) AS comments
""",("owner_public",)*5).fetchone()
assert analytics[0] >= 1 and analytics[1] == 1 and analytics[2] == 1, analytics
print("PASS: daily unique view tracking and creator analytics SQL.")
trend = db.execute("""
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
""",("owner_public",)).fetchall()
assert len(trend) == 7 and sum(row[1] for row in trend) == 1, trend
print("PASS: creator views trend includes all seven days and zero-view days.")

# Verify share events persist and aggregate per video and creator.
db.executemany(
    "INSERT INTO video_shares (id,video_id,sharer_id) VALUES (?,?,?)",
    [("share_1","v_public","viewer"),("share_2","v_public","owner_private")],
)
share_count = db.execute(
    "SELECT COUNT(*) FROM video_shares WHERE video_id=?",
    ("v_public",),
).fetchone()[0]
creator_shares = db.execute(
    "SELECT COUNT(*) FROM video_shares s JOIN videos v ON v.id=s.video_id WHERE v.user_id=?",
    ("owner_public",),
).fetchone()[0]
assert share_count == 2 and creator_shares == 2, (share_count, creator_shares)
print("PASS: persistent video shares and creator share analytics.")

# Verify reposts are unique per account and removable.
db.execute("INSERT OR IGNORE INTO video_reposts (user_id,video_id) VALUES (?,?)", ("viewer","v_public"))
db.execute("INSERT OR IGNORE INTO video_reposts (user_id,video_id) VALUES (?,?)", ("viewer","v_public"))
repost_count = db.execute("SELECT COUNT(*) FROM video_reposts WHERE user_id=? AND video_id=?", ("viewer","v_public")).fetchone()[0]
assert repost_count == 1, repost_count
db.execute("DELETE FROM video_reposts WHERE user_id=? AND video_id=?", ("viewer","v_public"))
assert db.execute("SELECT COUNT(*) FROM video_reposts WHERE user_id=? AND video_id=?", ("viewer","v_public")).fetchone()[0] == 0
print("PASS: reposts are unique per user and can be undone.")


# Verify Following feed only includes accepted follows and still respects blocks/privacy.
following_feed = db.execute("""
    SELECT v.id
    FROM videos v JOIN users u ON u.id=v.user_id
    WHERE v.status='published' AND v.visibility='public'
      AND ('viewer' IS NULL OR NOT EXISTS(SELECT 1 FROM blocks b WHERE b.blocker_id='viewer' AND b.blocked_id=u.id)
        AND NOT EXISTS(SELECT 1 FROM blocks b2 WHERE b2.blocker_id=u.id AND b2.blocked_id='viewer'))
      AND (u.is_private=0 OR u.id='viewer' OR EXISTS(
        SELECT 1 FROM follows f WHERE f.follower_id='viewer' AND f.followed_id=u.id AND f.status='accepted'
      ))
      AND ('following' <> 'following' OR EXISTS(
        SELECT 1 FROM follows f2 WHERE f2.follower_id='viewer' AND f2.followed_id=u.id AND f2.status='accepted'
      ))
""").fetchall()
assert {row[0] for row in following_feed} == {"v_private_account"}, following_feed
print("PASS: Following feed only returns accepted followed accounts.");

# Verify watch history returns a single latest row per viewed video for the signed-in viewer.
db.executemany(
    "INSERT INTO video_views (video_id,viewer_id,view_day,watched_ms) VALUES (?,?,?,?)",
    [
        ("v_private_video","viewer","2026-12-10",5000),
        ("v_blocked","viewer","2026-12-11",7000),
    ],
)
history_rows = db.execute("""
    SELECT v.id,v.caption,'/videos/' || v.id || '/media' AS media_url,v.duration_ms,
      MAX(vv.created_at) AS created_at,u.handle,u.display_name
    FROM video_views vv
    JOIN videos v ON v.id=vv.video_id
    JOIN users u ON u.id=v.user_id
    WHERE vv.viewer_id=? AND v.status='published'
    GROUP BY v.id
    ORDER BY MAX(vv.created_at) DESC
    LIMIT 100
""",("viewer",)).fetchall()
history_ids = {row[0] for row in history_rows}
assert history_ids == {"v_public","v_private_video","v_blocked"}, history_ids
print("PASS: watch history is scoped to the requesting viewer and groups repeated daily views.")
db.execute("DELETE FROM video_views WHERE viewer_id=?", ("viewer",))
remaining_history = db.execute("SELECT COUNT(*) FROM video_views WHERE viewer_id=?", ("viewer",)).fetchone()[0]
assert remaining_history == 0, remaining_history
print("PASS: deleting watch history is scoped to the signed-in viewer.")

# Removing one history item must not remove another viewer's history for the same video.
db.executemany(
    "INSERT INTO video_views (video_id,viewer_id,view_day,watched_ms) VALUES (?,?,?,?)",
    [
        ("v_public","viewer","2026-12-12",3000),
        ("v_public","owner_public","2026-12-12",4000),
    ],
)
db.execute(
    "DELETE FROM video_views WHERE viewer_id=? AND video_id=?",
    ("viewer","v_public"),
)
viewer_item_count = db.execute(
    "SELECT COUNT(*) FROM video_views WHERE viewer_id=? AND video_id=?",
    ("viewer","v_public"),
).fetchone()[0]
other_viewer_item_count = db.execute(
    "SELECT COUNT(*) FROM video_views WHERE viewer_id=? AND video_id=?",
    ("owner_public","v_public"),
).fetchone()[0]
assert viewer_item_count == 0, viewer_item_count
assert other_viewer_item_count == 1, other_viewer_item_count
db.execute("DELETE FROM video_views WHERE viewer_id=?", ("owner_public",))
print("PASS: removing one history item only affects the signed-in viewer and selected video.")


# Verify threaded replies remain attached to a parent comment in the same video.
db.execute(
    "INSERT INTO comments (id,video_id,user_id,parent_id,body) VALUES (?,?,?,?,?)",
    ("comment_parent","v_public","owner_public",None,"Parent comment"),
)
db.execute(
    "INSERT INTO comments (id,video_id,user_id,parent_id,body) VALUES (?,?,?,?,?)",
    ("comment_reply","v_public","viewer","comment_parent","Reply comment"),
)
reply_row = db.execute(
    "SELECT parent_id,user_id,video_id FROM comments WHERE id=?",
    ("comment_reply",),
).fetchone()
assert reply_row == ("comment_parent","viewer","v_public"), reply_row
print("PASS: threaded replies persist with the correct parent comment and video.")

# Stories expire after 24 hours, retain unique per-viewer counts, and cascade on deletion.
db.execute(
    "INSERT INTO stories (id,user_id,media_key,media_type,caption,size_bytes,expires_at) VALUES (?,?,?,?,?,?,datetime('now','+24 hours'))",
    ("story_1","owner_public","stories/owner_public/story_1.jpg","image","Test story",1024),
)
db.execute("INSERT OR IGNORE INTO story_views (story_id,viewer_id) VALUES (?,?)", ("story_1","viewer"))
db.execute("INSERT OR IGNORE INTO story_views (story_id,viewer_id) VALUES (?,?)", ("story_1","viewer"))
assert db.execute("SELECT COUNT(*) FROM story_views WHERE story_id=?",("story_1",)).fetchone()[0] == 1
assert db.execute("SELECT COUNT(*) FROM stories WHERE id=? AND expires_at>CURRENT_TIMESTAMP",("story_1",)).fetchone()[0] == 1
db.execute("DELETE FROM stories WHERE id=?",("story_1",))
assert db.execute("SELECT COUNT(*) FROM story_views WHERE story_id=?",("story_1",)).fetchone()[0] == 0
print("PASS: stories expire, count each viewer once, and cascade view records on deletion.")

# Explicit story deletion removes the DB row while retaining a retryable media key.
db.execute(
    "INSERT INTO stories (id,user_id,media_key,media_type,size_bytes,expires_at) VALUES (?,?,?,?,?,datetime('now','+1 day'))",
    ("story_delete_queue","owner_public","stories/owner_public/retry-delete.jpg","image",128),
)
db.execute(
    "INSERT OR IGNORE INTO media_deletion_queue (media_key) SELECT media_key FROM stories WHERE id=? AND user_id=?",
    ("story_delete_queue","owner_public"),
)
db.execute("DELETE FROM stories WHERE id=? AND user_id=?",("story_delete_queue","owner_public"))
assert db.execute("SELECT COUNT(*) FROM stories WHERE id='story_delete_queue'").fetchone()[0] == 0
assert db.execute("SELECT COUNT(*) FROM media_deletion_queue WHERE media_key='stories/owner_public/retry-delete.jpg'").fetchone()[0] == 1
# The worker removes queue entries only after storage confirms deletion.
db.execute("DELETE FROM media_deletion_queue WHERE media_key=?",("stories/owner_public/retry-delete.jpg",))
assert db.execute("SELECT COUNT(*) FROM media_deletion_queue").fetchone()[0] == 0
print("PASS: explicit story deletion queues media durably for retry after storage failures.")

# Wallet gift ledger: no overdrafts, no duplicate charges, and creator earnings credit atomically.
db.executemany("INSERT INTO wallet_accounts (user_id,coins_balance) VALUES (?,?)", [("viewer",100),("owner_private",0)])
db.execute("UPDATE wallet_accounts SET coins_balance=coins_balance-30 WHERE user_id='viewer' AND coins_balance>=30 AND NOT EXISTS (SELECT 1 FROM wallet_transactions WHERE sender_id='viewer' AND idempotency_key='gift-once')")
db.execute("""INSERT INTO wallet_transactions (id,sender_id,recipient_id,gift_code,coins,idempotency_key)
SELECT 'gift_tx_1','viewer','owner_private','rose',30,'gift-once' WHERE changes()=1""")
assert db.execute("SELECT coins_balance FROM wallet_accounts WHERE user_id='viewer'").fetchone()[0] == 70
assert db.execute("SELECT creator_earnings_coins FROM wallet_accounts WHERE user_id='owner_private'").fetchone()[0] == 30
# Repeating the same idempotency key must not debit again.
db.execute("UPDATE wallet_accounts SET coins_balance=coins_balance-30 WHERE user_id='viewer' AND coins_balance>=30 AND NOT EXISTS (SELECT 1 FROM wallet_transactions WHERE sender_id='viewer' AND idempotency_key='gift-once')")
db.execute("""INSERT INTO wallet_transactions (id,sender_id,recipient_id,gift_code,coins,idempotency_key)
SELECT 'gift_tx_duplicate','viewer','owner_private','rose',30,'gift-once' WHERE changes()=1""")
assert db.execute("SELECT coins_balance FROM wallet_accounts WHERE user_id='viewer'").fetchone()[0] == 70
assert db.execute("SELECT COUNT(*) FROM wallet_transactions WHERE sender_id='viewer'").fetchone()[0] == 1
# Insufficient funds cannot create a gift transaction or credit a creator.
db.execute("UPDATE wallet_accounts SET coins_balance=coins_balance-100 WHERE user_id='viewer' AND coins_balance>=100")
db.execute("""INSERT INTO wallet_transactions (id,sender_id,recipient_id,gift_code,coins,idempotency_key)
SELECT 'gift_tx_overdraft','viewer','owner_private','crown',100,'gift-overdraft' WHERE changes()=1""")
assert db.execute("SELECT COUNT(*) FROM wallet_transactions WHERE id='gift_tx_overdraft'").fetchone()[0] == 0
assert db.execute("SELECT creator_earnings_coins FROM wallet_accounts WHERE user_id='owner_private'").fetchone()[0] == 30
print("PASS: wallet gift debits, unique idempotency, no overdrafts, and creator earnings trigger.")

# Retry safety: repeated delivery of the same gift creates one ledger row,
# one creator-earnings credit and one recipient notification.
db.execute("UPDATE wallet_accounts SET coins_balance=100 WHERE user_id='viewer'")
db.execute("INSERT OR IGNORE INTO wallet_accounts (user_id,coins_balance) VALUES ('owner_public',0)")
db.execute("UPDATE wallet_accounts SET creator_earnings_coins=0 WHERE user_id='owner_public'")
def apply_gift_retry(transaction_id, notification_id, sender, recipient, gift_code, coins, key):
    db.execute(
        "UPDATE wallet_accounts SET coins_balance=coins_balance-? WHERE user_id=? AND coins_balance>=? AND NOT EXISTS (SELECT 1 FROM wallet_transactions WHERE sender_id=? AND idempotency_key=?)",
        (coins,sender,coins,sender,key),
    )
    db.execute(
        "INSERT INTO wallet_transactions (id,sender_id,recipient_id,gift_code,coins,idempotency_key) SELECT ?,?,?,?,?,? WHERE changes()=1",
        (transaction_id,sender,recipient,gift_code,coins,key),
    )
    db.execute(
        "INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) SELECT ?,?,?,?,? WHERE changes()=1",
        (notification_id,recipient,sender,"gift",transaction_id),
    )
apply_gift_retry("gift_retry_1","gift_notice_1","viewer","owner_public","heart",50,"gift-request-key-001")
apply_gift_retry("gift_retry_2","gift_notice_2","viewer","owner_public","heart",50,"gift-request-key-001")
assert db.execute("SELECT coins_balance FROM wallet_accounts WHERE user_id='viewer'").fetchone() == (50,)
assert db.execute("SELECT creator_earnings_coins FROM wallet_accounts WHERE user_id='owner_public'").fetchone() == (50,)
assert db.execute("SELECT COUNT(*) FROM wallet_transactions WHERE sender_id='viewer' AND idempotency_key='gift-request-key-001'").fetchone() == (1,)
assert db.execute("SELECT COUNT(*) FROM notifications WHERE recipient_id='owner_public' AND kind='gift'").fetchone() == (1,)
print("PASS: concurrent-style gift retries debit and credit once and create one notification.")


# Story visibility follows private-account and block rules, and expired stories never surface.
db.executemany(
    "INSERT INTO stories (id,user_id,media_key,media_type,size_bytes,expires_at) VALUES (?,?,?,?,?,?)",
    [
        ("story_public","owner_public","stories/public.jpg","image",100,"2099-01-01 00:00:00"),
        ("story_private","owner_private","stories/private.jpg","image",100,"2099-01-01 00:00:00"),
        ("story_blocked","blocked_owner","stories/blocked.jpg","image",100,"2099-01-01 00:00:00"),
        ("story_expired","owner_public","stories/expired.jpg","image",100,"2000-01-01 00:00:00"),
    ],
)
visible_stories = db.execute("""
    SELECT s.id FROM stories s JOIN users u ON u.id=s.user_id
    WHERE s.expires_at>CURRENT_TIMESTAMP
      AND (s.user_id='viewer' OR (u.is_private=0 OR EXISTS(
        SELECT 1 FROM follows f WHERE f.follower_id='viewer' AND f.followed_id=s.user_id AND f.status='accepted'
      )))
      AND s.user_id NOT IN (
        SELECT blocked_id FROM blocks WHERE blocker_id='viewer'
        UNION SELECT blocker_id FROM blocks WHERE blocked_id='viewer'
      )
""").fetchall()
visible_ids = {row[0] for row in visible_stories}
assert "story_public" in visible_ids and "story_private" in visible_ids, visible_ids
assert "story_blocked" not in visible_ids and "story_expired" not in visible_ids, visible_ids

print("PASS: story privacy, block filtering, and expiry visibility.")

# Expiry cleanup is deliberately bounded: only rows whose media keys were
# processed in the current 500-item batch may be deleted from D1.
db.executemany(
    "INSERT INTO stories (id,user_id,media_key,media_type,size_bytes,expires_at) VALUES (?,?,?,'image',100,'2000-01-01 00:00:00')",
    [
        (f"batch_expired_{i}", "owner_public", f"stories/batch_expired_{i}.jpg")
        for i in range(502)
    ],
)
batch = db.execute(
    "SELECT id,media_key FROM stories WHERE expires_at<=CURRENT_TIMESTAMP ORDER BY expires_at ASC LIMIT 500"
).fetchall()
assert len(batch) == 500, len(batch)
db.executemany("DELETE FROM stories WHERE id=?", [(row[0],) for row in batch])
remaining_after_first_batch = db.execute(
    "SELECT COUNT(*) FROM stories WHERE expires_at<=CURRENT_TIMESTAMP"
).fetchone()[0]
assert remaining_after_first_batch == 3, remaining_after_first_batch
next_batch = db.execute(
    "SELECT id,media_key FROM stories WHERE expires_at<=CURRENT_TIMESTAMP ORDER BY expires_at ASC LIMIT 500"
).fetchall()
assert len(next_batch) == 3, len(next_batch)
db.executemany("DELETE FROM stories WHERE id=?", [(row[0],) for row in next_batch])
assert db.execute(
    "SELECT COUNT(*) FROM stories WHERE expires_at<=CURRENT_TIMESTAMP"
).fetchone()[0] == 0
print("PASS: expired-story cleanup removes only processed media rows and drains backlogs over multiple batches.")


# Creator subscription plans: validate price bounds, one plan per creator, and pending is not active.
db.execute("""INSERT INTO creator_subscription_plans
(id,creator_id,title,description,monthly_price_minor,currency,perks_json)
VALUES ('plan_owner','owner_public','Supporter','Monthly creator support',499,'USD','["Early videos"]')""")
try:
    db.execute("""INSERT INTO creator_subscription_plans
    (id,creator_id,title,monthly_price_minor) VALUES ('plan_duplicate','owner_public','Another',999)""")
    raise AssertionError("A creator must have only one active plan record.")
except sqlite3.IntegrityError:
    pass
try:
    db.execute("""INSERT INTO creator_subscription_plans
    (id,creator_id,title,monthly_price_minor) VALUES ('plan_invalid','owner_private','Invalid',50)""")
    raise AssertionError("Subscription plan price must be at least 100 minor units.")
except sqlite3.IntegrityError:
    pass
db.execute("""INSERT INTO creator_subscriptions
(id,subscriber_id,creator_id,plan_id,status) VALUES
('sub_pending','viewer','owner_public','plan_owner','pending_payment')""")
assert db.execute("SELECT status FROM creator_subscriptions WHERE id='sub_pending'").fetchone()[0] == "pending_payment"
assert db.execute("SELECT COUNT(*) FROM creator_subscriptions WHERE subscriber_id='viewer' AND creator_id='owner_public' AND status='active'").fetchone()[0] == 0
print("PASS: creator plan constraints and payment-pending subscriptions do not grant entitlements.")

# Subscription plan listings must honor creator privacy and mutual blocks.
db.execute("INSERT INTO users (id,handle,display_name,is_private) VALUES ('stranger','stranger','stranger',0)")
db.execute("""INSERT INTO creator_subscription_plans
(id,creator_id,title,monthly_price_minor) VALUES ('plan_private','owner_private','Private Supporter',599)""")
def visible_plan_ids(viewer_id, creator_id):
    return {row[0] for row in db.execute("""
        SELECT p.id FROM creator_subscription_plans p JOIN users u ON u.id=p.creator_id
        WHERE p.creator_id=? AND p.enabled=1
          AND (u.is_private=0 OR u.id=? OR EXISTS(
            SELECT 1 FROM follows f WHERE f.follower_id=? AND f.followed_id=u.id AND f.status='accepted'
          ))
          AND NOT EXISTS(
            SELECT 1 FROM blocks b WHERE (b.blocker_id=? AND b.blocked_id=u.id)
              OR (b.blocker_id=u.id AND b.blocked_id=?)
          )
    """,(creator_id,viewer_id,viewer_id,viewer_id,viewer_id)).fetchall()}
assert visible_plan_ids("stranger","owner_public") == {"plan_owner"}
assert visible_plan_ids("stranger","owner_private") == set()
assert visible_plan_ids("viewer","owner_private") == {"plan_private"}
db.execute("UPDATE creator_subscription_plans SET enabled=0 WHERE id='plan_owner'")
assert visible_plan_ids("stranger","owner_public") == set()

print("PASS: subscription plan listings respect private profiles, blocks, and disabled plans.")

# Advertiser applications and campaigns have explicit review/payment gates.
db.execute("""INSERT INTO advertiser_profiles
(user_id,business_name,category,phone,province,status)
VALUES ('owner_public','متجر بغداد','electronics','07700000000','baghdad','approved')""")
db.execute("""INSERT INTO ad_campaigns
(id,advertiser_id,title,media_type,media_url,target_province,package_days,price_iqd)
VALUES ('ad_pending','owner_public','عرض افتتاح','image','https://cdn.example.com/ad.jpg','all_iraq',7,25000)""")
assert db.execute("SELECT status FROM ad_campaigns WHERE id='ad_pending'").fetchone()[0] == "pending_review"
assert db.execute("""SELECT COUNT(*) FROM ad_campaigns
WHERE status='active' AND starts_at<=CURRENT_TIMESTAMP AND ends_at>CURRENT_TIMESTAMP""").fetchone()[0] == 0
db.execute("UPDATE ad_campaigns SET status='pending_payment' WHERE id='ad_pending'")
db.execute("""INSERT INTO advertiser_payments
(id,campaign_id,advertiser_id,amount_iqd,method,received_by)
VALUES ('payment_test','ad_pending','owner_public',25000,'cash','viewer')""")
db.execute("""UPDATE ad_campaigns SET status='active',starts_at=CURRENT_TIMESTAMP,
ends_at=datetime(CURRENT_TIMESTAMP,'+7 days') WHERE id='ad_pending'""")
assert db.execute("SELECT status FROM ad_campaigns WHERE id='ad_pending'").fetchone()[0] == "active"
assert db.execute("SELECT SUM(amount_iqd) FROM advertiser_payments WHERE campaign_id='ad_pending' AND status='received'").fetchone()[0] == 25000
db.execute("""INSERT INTO ad_campaign_events (id,campaign_id,viewer_id,event_type)
VALUES ('event_1','ad_pending','viewer','impression')""")
try:
    db.execute("""INSERT INTO ad_campaign_events (id,campaign_id,viewer_id,event_type)
    VALUES ('event_2','ad_pending','viewer','impression')""")
    raise AssertionError("A signed-in viewer must not inflate same-day impressions.")
except sqlite3.IntegrityError:
    pass
print("PASS: advertiser review, paid activation, revenue records, and per-viewer daily impression deduplication.")

# Account deletion must collect all user-owned media before cascading database rows.
db.execute(
    "INSERT INTO users (id,handle,display_name,avatar_key) VALUES (?,?,?,?)",
    ("media_cleanup_owner","media_cleanup_owner","Media Cleanup Owner","avatars/media_cleanup_owner/avatar.webp"),
)
db.execute(
    "INSERT INTO videos (id,user_id,media_key,media_type,size_bytes) VALUES (?,?,?,?,?)",
    ("cleanup_video","media_cleanup_owner","videos/media_cleanup_owner/video.mp4","video",1024),
)
db.execute(
    "INSERT INTO stories (id,user_id,media_key,media_type,size_bytes,expires_at) VALUES (?,?,?,?,?,datetime('now','+24 hours'))",
    ("cleanup_story","media_cleanup_owner","stories/media_cleanup_owner/story.jpg","image",512),
)
db.execute(
    "INSERT INTO advertiser_profiles (user_id,business_name,category,phone,status) VALUES (?,?,?,?,?)",
    ("media_cleanup_owner","Cleanup Shop","Retail","07800000000","approved"),
)
db.execute(
    "INSERT INTO advertiser_media (id,advertiser_id,media_key,media_type) VALUES (?,?,?,?)",
    ("cleanup_ad_media","media_cleanup_owner","advertiser-media/media_cleanup_owner/ad.mp4","video"),
)
db.execute(
    "INSERT INTO sounds (id,title,creator_id,media_key) VALUES (?,?,?,?)",
    ("cleanup_sound","Creator sound","media_cleanup_owner","sounds/media_cleanup_owner/sound.mp3"),
)
owned_media = {
    row[0] for row in db.execute("""
        SELECT media_key FROM videos WHERE user_id=? AND media_key IS NOT NULL
        UNION ALL
        SELECT media_key FROM stories WHERE user_id=? AND media_key IS NOT NULL
        UNION ALL
        SELECT avatar_key AS media_key FROM users WHERE id=? AND avatar_key IS NOT NULL
        UNION ALL
        SELECT media_key FROM advertiser_media WHERE advertiser_id=? AND media_key IS NOT NULL
        UNION ALL
        SELECT media_key FROM sounds WHERE creator_id=? AND media_key IS NOT NULL
    """, ("media_cleanup_owner",) * 5).fetchall()
}
assert owned_media == {
    "videos/media_cleanup_owner/video.mp4",
    "stories/media_cleanup_owner/story.jpg",
    "avatars/media_cleanup_owner/avatar.webp",
    "advertiser-media/media_cleanup_owner/ad.mp4",
    "sounds/media_cleanup_owner/sound.mp3",
}, owned_media
db.execute("DELETE FROM users WHERE id='media_cleanup_owner'")
assert db.execute("SELECT COUNT(*) FROM videos WHERE id='cleanup_video'").fetchone()[0] == 0
assert db.execute("SELECT COUNT(*) FROM stories WHERE id='cleanup_story'").fetchone()[0] == 0
assert db.execute("SELECT COUNT(*) FROM advertiser_media WHERE id='cleanup_ad_media'").fetchone()[0] == 0
assert db.execute("SELECT creator_id FROM sounds WHERE id='cleanup_sound'").fetchone()[0] is None
print("PASS: account deletion collects avatar, video, story, advertiser, and creator-sound media before DB cascades.")

# API source-level regressions: bound JSON parsing and preserve streaming ranges.
worker_source = Path("src/index.ts").read_text()

# Wallet history uses a stable (created_at,id) cursor and reports whether another page exists.
assert "const beforeCreatedAt=String(url.searchParams.get(\"before\") ?? \"\")" in worker_source

assert "t.created_at<? OR (t.created_at=? AND t.id<?)" in worker_source
assert "LIMIT 51" in worker_source and "hasMore" in worker_source and "nextCursor" in worker_source
db.execute("INSERT INTO users (id,handle,display_name) VALUES ('wallet_pager','wallet_pager','Wallet Pager')")
db.execute("INSERT INTO users (id,handle,display_name) VALUES ('wallet_receiver','wallet_receiver','Wallet Receiver')")
db.execute("INSERT INTO wallet_accounts (user_id) VALUES ('wallet_pager')")
db.execute("INSERT INTO wallet_accounts (user_id) VALUES ('wallet_receiver')")
db.executemany(
    """INSERT INTO wallet_transactions
       (id,sender_id,recipient_id,gift_code,coins,idempotency_key,created_at)
       VALUES (?,?,?,?,?,?,?)""",
    [
        ("wallet_page_a","wallet_pager","wallet_receiver","rose",10,"wallet-page-key-a","2026-12-13 10:00:00"),
        ("wallet_page_b","wallet_pager","wallet_receiver","heart",50,"wallet-page-key-b","2026-12-13 10:00:00"),
        ("wallet_page_c","wallet_receiver","wallet_pager","star",100,"wallet-page-key-c","2026-12-13 09:00:00"),
    ],
)
wallet_sql = """SELECT t.id,t.created_at
    FROM wallet_transactions t
    WHERE (t.sender_id=? OR t.recipient_id=?)
    ORDER BY t.created_at DESC,t.id DESC LIMIT 2"""
wallet_first = db.execute(wallet_sql,("wallet_pager","wallet_pager")).fetchall()
assert [row[0] for row in wallet_first] == ["wallet_page_b","wallet_page_a"], wallet_first
wallet_next = db.execute(
    """SELECT t.id,t.created_at FROM wallet_transactions t
       WHERE (t.sender_id=? OR t.recipient_id=?)
         AND (t.created_at<? OR (t.created_at=? AND t.id<?))
       ORDER BY t.created_at DESC,t.id DESC LIMIT 2""",
    ("wallet_pager","wallet_pager",wallet_first[-1][1],wallet_first[-1][1],wallet_first[-1][0]),
).fetchall()
assert [row[0] for row in wallet_next] == ["wallet_page_c"], wallet_next


# Notification inbox pagination is stable when several events share the same timestamp.
assert "n.created_at<? OR (n.created_at=? AND n.id<?)" in worker_source
assert "LIMIT ?" in worker_source and "limit+1" in worker_source
assert "hasMore" in worker_source and "nextCursor" in worker_source
db.execute("INSERT INTO users (id,handle,display_name) VALUES ('notice_pager','notice_pager','Notice Pager')")
db.executemany(
    """INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id,created_at)
       VALUES (?,?,?,?,?,?)""",
    [
        ("notice_page_a","notice_pager","owner_public","like","v1","2026-12-13 12:00:00"),
        ("notice_page_b","notice_pager","owner_public","comment","v2","2026-12-13 12:00:00"),
        ("notice_page_c","notice_pager","owner_public","follow","u1","2026-12-13 11:00:00"),
    ],
)
notice_first = db.execute(
    "SELECT id,created_at FROM notifications WHERE recipient_id=? ORDER BY created_at DESC,id DESC LIMIT 2",
    ("notice_pager",),
).fetchall()
assert [row[0] for row in notice_first] == ["notice_page_b","notice_page_a"], notice_first
notice_next = db.execute(
    """SELECT id,created_at FROM notifications
       WHERE recipient_id=? AND (created_at<? OR (created_at=? AND id<?))
       ORDER BY created_at DESC,id DESC LIMIT 2""",
    ("notice_pager",notice_first[-1][1],notice_first[-1][1],notice_first[-1][0]),
).fetchall()
assert [row[0] for row in notice_next] == ["notice_page_c"], notice_next

# A sent message and its recipient notification must commit as one D1 batch.
assert 'await env.AMIZOK_DB.batch([\n        env.AMIZOK_DB.prepare("INSERT INTO messages' in worker_source
assert 'env.AMIZOK_DB.prepare("INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) VALUES (?,?,?,?,?)")' in worker_source

assert "const MAX_JSON_BODY_BYTES = 64 * 1024;" in worker_source
assert "const reader = request.body.getReader();" in worker_source
assert "if (total > MAX_JSON_BODY_BYTES)" in worker_source
assert worker_source.count('for (const name of ["Range","If-Range"])') >= 2
assert worker_source.count('h.set("Accept-Ranges","bytes")') >= 2
assert '"/profile/avatar": { bucket: "avatar_upload"' in worker_source
# Abuse throttling also covers high-volume social mutations, not only auth and uploads.
assert "function rateLimitPolicyFor(path: string, method: string)" in worker_source
assert "const policy = rateLimitPolicyFor(path, method);" in worker_source
assert 'bucket: "comments", limit: 30, windowSeconds: 3600' in worker_source
assert 'bucket: "messages", limit: 80, windowSeconds: 600' in worker_source
assert 'bucket: "conversation_delete", limit: 30, windowSeconds: 3600' in worker_source
assert 'method === "DELETE" && /^\\/conversations\\/[^/]+$/' in worker_source
assert 'bucket: "video_engagement", limit: 180, windowSeconds: 3600' in worker_source
assert 'bucket: "wallet_gifts", limit: 30, windowSeconds: 3600' in worker_source
assert '"/auth/change-password": { bucket: "password_change", limit: 5, windowSeconds: 900' in worker_source
assert '"/account": { bucket: "account_delete", limit: 3, windowSeconds: 86400' in worker_source
assert 'bucket: "video_delete", limit: 20, windowSeconds: 3600' in worker_source
assert '"/notifications": { bucket: "notification_delete", limit: 10, windowSeconds: 600' in worker_source
assert 'bucket: "story_views", limit: 240, windowSeconds: 3600' in worker_source

# Additional high-risk mutations must remain throttled per actor.
assert '"/reports": { bucket: "reports", limit: 10, windowSeconds: 3600' in worker_source
assert '"/blocks": { bucket: "block_changes", limit: 30, windowSeconds: 3600' in worker_source
assert '"/follow": { bucket: "follow_change", limit: 50, windowSeconds: 3600' in worker_source
# Re-following a private profile must preserve an existing accepted relationship.
db.execute("INSERT INTO follows (follower_id,followed_id,status) VALUES ('viewer','owner_private','accepted') ON CONFLICT(follower_id,followed_id) DO UPDATE SET status='accepted'")
previous_follow_status = db.execute(
    "SELECT status FROM follows WHERE follower_id='viewer' AND followed_id='owner_private'"
).fetchone()[0]
private_follow_status = "pending" if previous_follow_status != "accepted" else "accepted"
db.execute(
    "INSERT INTO follows (follower_id,followed_id,status) VALUES ('viewer','owner_private',?) ON CONFLICT(follower_id,followed_id) DO UPDATE SET status=excluded.status",
    (private_follow_status,),
)
assert db.execute(
    "SELECT status FROM follows WHERE follower_id='viewer' AND followed_id='owner_private'"
).fetchone()[0] == "accepted"
assert 'target.is_private && previousFollow?.status !== "accepted" ? "pending" : "accepted"' in worker_source
print("PASS: repeating Follow does not downgrade an accepted private-account relationship.")

assert '"/videos/upload": { bucket: "video_upload", limit: 15, windowSeconds: 3600' in worker_source
assert '"/stories/upload": { bucket: "story_upload", limit: 20, windowSeconds: 3600' in worker_source
assert 'bucket: "video_views", limit: 240, windowSeconds: 3600' in worker_source
assert 'bucket: "ad_events", limit: 120, windowSeconds: 3600' in worker_source
assert 'bucket: "comment_delete", limit: 30, windowSeconds: 3600' in worker_source
assert 'const actor = await rateLimitActor(request, policy.byUser ? me : null);' in worker_source
assert 'const status = await consumeRateLimit(env, policy.bucket, actor, policy.limit, policy.windowSeconds);' in worker_source
assert 'headers: { ...headers, "Retry-After": String(status.retryAfter) }' in worker_source

assert 'if (method !== "POST" && method !== "DELETE") return null;' in worker_source
assert "SELECT id,coins,recipient_id,gift_code FROM wallet_transactions WHERE sender_id=? AND idempotency_key=?" in worker_source
assert 'error:"IDEMPOTENCY_KEY_REUSED"' in worker_source
assert "prior.recipient_id !== recipient.id || prior.gift_code !== giftCode" in worker_source
assert 'INSERT INTO notifications (id,recipient_id,actor_id,kind,entity_id) SELECT ?,?,?,?,? WHERE changes()=1' in worker_source
assert "const concurrent=await env.AMIZOK_DB.prepare(" in worker_source
assert "concurrent.recipient_id !== recipient.id || concurrent.gift_code !== giftCode" in worker_source
assert "duplicate:true,transactionId:concurrent.id" in worker_source
assert '"user","video","comment","message","story"' in worker_source
assert 'if (method === "POST" && path === "/reports")' in worker_source
assert 'SELECT user_id FROM stories WHERE id=? AND expires_at>CURRENT_TIMESTAMP' in worker_source
assert 'CANNOT_REPORT_OWN_CONTENT' in worker_source
assert 'INSERT OR IGNORE INTO reports (id,reporter_id,target_type,target_id,reason)' in worker_source
assert 'duplicate:true,message:"تم استلام بلاغك مسبقاً."' in worker_source
assert 'reports_reporter_target_reason_unique' in Path("migrations/0019_report_deduplication.sql").read_text()
assert "const maxStoryBytes = 30*1024*1024;" in worker_source
assert "request.body.pipeThrough(new TransformStream<Uint8Array,Uint8Array>" in worker_source
assert "receivedBytes > maxStoryBytes || receivedBytes > size" in worker_source
assert "if (receivedBytes !== size)" in worker_source
# Video and image uploads must enforce declared and absolute size limits
# while streaming, and use one bounded destination buffer rather than holding
# a second complete copy of the uploaded file in memory.
assert "const maxSize = isImage ? 10 * 1024 * 1024 : 50 * 1024 * 1024;" in worker_source
assert "const uploadReader = request.body!.getReader();" in worker_source
assert "receivedBytes + chunk.value.byteLength > size" in worker_source
assert "receivedBytes + chunk.value.byteLength > maxSize" in worker_source
assert "await uploadReader.cancel()" in worker_source
assert "if (receivedBytes !== size)" in worker_source
assert "const uploadBytes = new Uint8Array(size);" in worker_source
assert "uploadBytes.set(chunk.value, receivedBytes)" in worker_source
assert 'throw new Error("VIDEO_UPLOAD_SIZE_MISMATCH")' in worker_source
assert "body: uploadBytes" in worker_source
assert 'stage: failureStage' in worker_source
assert 'if (method === "DELETE" && path === "/notifications")' in worker_source
assert 'DELETE FROM notifications WHERE recipient_id=?' in worker_source
android_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AmizokApp.kt").read_text()
api_source = Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
assert '"UNAUTHORIZED", "SIGN_IN_REQUIRED"' in api_source
assert "انتهت جلسة الدخول أو لم تعد صالحة" in api_source
# Unmapped API error codes must never leak as raw English identifiers to the user.
assert 'else -> when (response.code)' in api_source
for fallback in [
    "البيانات المرسلة غير مكتملة أو غير صحيحة",
    "ما عندك صلاحية لتنفيذ هذا الإجراء حالياً",
    "المحتوى المطلوب غير موجود أو لم يعد متاحاً",
    "صار تعارض بالطلب أو تغيّرت البيانات",
    "حجم الملف أكبر من الحد المسموح",
    "طلبات كثيرة خلال وقت قصير",
    "صار خلل مؤقت بالخادم",
    "تعذر إكمال الطلب حالياً",
]:
    assert fallback in api_source, fallback
# Common media, social and account failures must be presented in Arabic rather than raw API codes.
for error_code, arabic_message in [
    ("MEDIA_STORAGE_NOT_CONFIGURED", "خدمة حفظ الصور والفيديو غير مهيأة حالياً"),
    ("MEDIA_UPLOAD_INVALID", "ملف الصورة أو الفيديو غير صالح"),
    ("FREE_STORAGE_LIMIT_REACHED", "وصل التطبيق إلى حد التخزين المتاح حالياً"),
    ("VIDEO_UPLOAD_FAILED", "تعذر رفع الفيديو وحفظه"),
    ("STORY_UPLOAD_INVALID", "ملف القصة غير مدعوم"),
    ("STORY_UPLOAD_FAILED", "تعذر رفع القصة"),
    ("AVATAR_UPLOAD_FAILED", "تعذر تحديث صورة الملف الشخصي"),
    ("COMMENT_NOT_FOUND", "التعليق غير موجود"),
    ("VIDEO_UNAVAILABLE", "هذا الفيديو غير متاح"),
    ("STORY_UNAVAILABLE", "هذه القصة غير متاحة"),
    ("LOGIN_FAILED", "بيانات تسجيل الدخول غير صحيحة"),
    ("ACCOUNT_EXISTS", "هذا الحساب أو البريد الإلكتروني مستخدم مسبقاً"),
]:
    assert f'"{error_code}" ->' in api_source, error_code
    assert arabic_message in api_source, error_code
assert '"/wallet?before=${enc(beforeCreatedAt)}&beforeId=${enc(beforeId)}"' in api_source
assert '"/notifications?before=${enc(beforeCreatedAt)}&beforeId=${enc(beforeId)}"' in api_source
assert "val notificationPage = api.notificationsPage()" in android_source
assert "val page = api.notificationsPage(beforeCreatedAt, beforeId)" in android_source
assert "var loadingMoreNotifications by remember" in android_source
assert "ActivityResultContracts.PickVisualMedia()" in android_source
assert "PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)" in android_source
assert "PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)" in android_source
assert 'else "تحميل إشعارات أقدم"' in android_source

assert "var loadingMoreWalletTransactions by remember" in android_source
assert "val page = api.wallet(beforeCreatedAt, beforeId)" in android_source
assert "val visibleTransactionCount = if (showAllWalletTransactions) transactions.length() else minOf(transactions.length(), 8)" in android_source

assert 'Text(if (loadingMoreWalletTransactions) "جارٍ تحميل المزيد..." else "تحميل عمليات أقدم")' in android_source

assert 'execute("/notifications", "DELETE")' in api_source
assert "api.clearNotifications()" in android_source
assert 'showClearNotifications = true' in android_source
assert "سيتم حذف الإشعارات من صندوقك نهائياً" in android_source
# Inbox notification categories must filter the visible notification list by kind.
assert 'var notificationTypeFilter by remember { mutableStateOf("all") }' in android_source
assert '"social" -> item.optString("kind") in setOf("like", "comment", "comment_reply", "share", "repost")' in android_source
assert '"follow" -> item.optString("kind") in setOf("follow", "follow_request", "follow_accepted")' in android_source
assert '"communication" -> item.optString("kind") in setOf("message", "gift")' in android_source
assert 'Text("تصفية الإشعارات"' in android_source and 'label = { Text(filterLabel' in android_source
assert 'Text("حساب خاص", color = Color(0xFF9CB2C1), fontSize = 10.sp)' in android_source

# Privacy changes are committed to UI state only after the API succeeds.
assert "var privacyUpdating by remember { mutableStateOf(false) }" in android_source
assert "Switch(checked = privateAccount, onCheckedChange = onPrivateChange, enabled = !privacyUpdating)" in android_source
assert "api.updateProfile(isPrivate = value)" in android_source
assert "تعذر تحديث الخصوصية؛ بقي الإعداد السابق." in android_source
assert 'put("is_private", if (value) 1 else 0)' in android_source


# Story deletion uses a durable queue and retries storage cleanup on scheduled runs.
assert "CREATE TABLE IF NOT EXISTS media_deletion_queue" in Path("migrations/0015_media_deletion_queue.sql").read_text()
assert "async function purgeQueuedMedia(env: Env)" in worker_source
assert "purgeQueuedMedia(env).catch(error => console.error(\"MEDIA_DELETION_QUEUE_FAILED\"" in worker_source
assert "INSERT OR IGNORE INTO media_deletion_queue (media_key) SELECT media_key FROM stories WHERE id=? AND user_id=?" in worker_source
assert 'SELECT thumbnail_key FROM videos WHERE id=? AND user_id=? AND thumbnail_key IS NOT NULL' in worker_source
assert 'SELECT thumbnail_key AS media_key FROM videos WHERE user_id=? AND thumbnail_key IS NOT NULL' in worker_source
assert '.bind(me,me,me,me,me,me,me,me).all()' in worker_source
assert '.bind(videoId,me,videoId,me)' in worker_source
video_delete_handler = worker_source.split('const deleteVideoMatch = path.match', 1)[1].split('if (method === "GET" && path === "/profile/content")', 1)[0]
assert 'deleteMediaObjects(env' not in video_delete_handler
assert 'purgeQueuedMedia(env)' in video_delete_handler
print("PASS: video and account deletion include thumbnail objects and keep all SQL bindings aligned.")


# Account deletion must durably queue all owned media before cascading the user row.
account_delete_handler = worker_source.split('if (method === "DELETE" && path === "/account")', 1)[1].split('if (method === "GET" && path === "/auth/me")', 1)[0]
assert 'INSERT OR IGNORE INTO media_deletion_queue (media_key)' in account_delete_handler
assert 'env.AMIZOK_DB.batch([' in account_delete_handler
assert account_delete_handler.index('media_deletion_queue') < account_delete_handler.index('DELETE FROM users WHERE id=?')
assert 'purgeQueuedMedia(env).catch(error => console.error("ACCOUNT_MEDIA_DELETE_QUEUED"' in account_delete_handler
assert 'deleteMediaObjects(env, keys)' not in account_delete_handler
# Google-only accounts must reauthenticate with a fresh one-time nonce and the exact linked provider subject.
assert 'verifyGoogleIdToken(idToken,env.GOOGLE_WEB_CLIENT_ID,nonce)' in account_delete_handler
assert 'DELETE FROM google_auth_nonces WHERE nonce=? AND expires_at>=?' in account_delete_handler
assert "SELECT user_id FROM auth_identities WHERE provider='google' AND provider_subject=?" in account_delete_handler
assert 'ACCOUNT_REAUTH_REQUIRED' in account_delete_handler
assert 'api.deleteAccountWithGoogle(idToken,nonce)' in android_source
print("PASS: account deletion atomically queues owned media and supports password or fresh linked-Google reauthentication.")

assert 'await purgeQueuedMedia(env).catch(error => console.error("VIDEO_MEDIA_DELETE_QUEUED"' in worker_source
# Video deletion is durable: mark the row removed and enqueue its media key together.
db.execute(
    "INSERT INTO videos (id,user_id,caption,media_key,thumbnail_key,status) VALUES ('video_delete_retry','owner_public','delete me','videos/owner_public/retry.mp4','videos/owner_public/retry-thumb.jpg','published')"
)
db.execute(
    "INSERT OR IGNORE INTO media_deletion_queue (media_key) SELECT media_key FROM videos WHERE id=? AND user_id=? AND media_key IS NOT NULL UNION SELECT thumbnail_key FROM videos WHERE id=? AND user_id=? AND thumbnail_key IS NOT NULL",
    ("video_delete_retry","owner_public","video_delete_retry","owner_public"),
)
db.execute(
    "UPDATE videos SET status='removed' WHERE id=? AND user_id=?",
    ("video_delete_retry","owner_public"),
)
assert db.execute("SELECT status FROM videos WHERE id='video_delete_retry'").fetchone()[0] == "removed"
assert db.execute("SELECT COUNT(*) FROM media_deletion_queue WHERE media_key='videos/owner_public/retry.mp4'").fetchone()[0] == 1
assert db.execute("SELECT COUNT(*) FROM media_deletion_queue WHERE media_key='videos/owner_public/retry-thumb.jpg'").fetchone()[0] == 1
print("PASS: video deletion hides the video and retains its media key for retryable cleanup.")

assert "await purgeQueuedMedia(env).catch(error => console.error(\"STORY_MEDIA_DELETE_QUEUED\"" in worker_source
# Message reporting is wired from the conversation UI to the authenticated reports API.
android_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AmizokApp.kt").read_text()
assert 'api.report("message", message.optString("id"), "inappropriate_message")' in android_source
assert 'reportingMessageId != message.optString("id")' in android_source
assert 'reportFeedback = "تم إرسال البلاغ للمراجعة."' in android_source

# Expired rate-limit buckets are purged without deleting active windows.
db.execute(
    "INSERT INTO api_rate_limits (bucket,actor_key,window_start,hit_count,expires_at) VALUES ('cleanup_test','expired_actor',1000,2,1500)"
)
db.execute(
    "INSERT INTO api_rate_limits (bucket,actor_key,window_start,hit_count,expires_at) VALUES ('cleanup_test','active_actor',2000,1,9000)"
)
db.execute("DELETE FROM api_rate_limits WHERE expires_at<=?", (2000,))
assert db.execute(
    "SELECT COUNT(*) FROM api_rate_limits WHERE bucket='cleanup_test' AND actor_key='expired_actor'"
).fetchone() == (0,)
assert db.execute(
    "SELECT hit_count FROM api_rate_limits WHERE bucket='cleanup_test' AND actor_key='active_actor'"
).fetchone() == (1,)

# Scheduled cleanup is wired, and anonymous rate-limit identifiers are hashed before persistence.
assert 'DELETE FROM api_rate_limits WHERE expires_at<=?' in worker_source
assert 'crypto.subtle.digest("SHA-256", new TextEncoder().encode(ip))' in worker_source
assert 'return "ip:" + b64(new Uint8Array(digest)).slice(0, 32)' in worker_source
assert 'ctx.waitUntil(Promise.all([' in worker_source

print("PASS: JSON limits, media ranges, avatar throttling, wallet retries, story and message reports, and streamed story upload bounds are present.")


# Android client/backend contract checks for inbox, block list, and wallet paging.
# Keep these routes in sync so the app does not expose actions that the Worker cannot serve.
assert 'suspend fun notificationsPage(beforeCreatedAt: String? = null, beforeId: String? = null)' in api_source
assert 'suspend fun clearNotifications(): JSONObject' in api_source
assert 'suspend fun deleteConversation(conversationId: String): JSONObject' in api_source
assert 'suspend fun blockedUsers(): JSONArray' in api_source
assert 'suspend fun wallet(beforeCreatedAt: String? = null, beforeId: String? = null)' in api_source
assert 'if (method === "DELETE" && path === "/notifications")' in worker_source
assert 'const conversationDeleteMatch = path.match(/^\\/conversations\\/([^/]+)$/)' in worker_source
assert 'if (conversationDeleteMatch && method === "DELETE")' in worker_source
assert 'if (method === "GET" && path === "/blocks")' in worker_source
# The blocked-user list must select the real avatar_key column, then expose only a safe avatar URL.
db.execute("UPDATE users SET avatar_key='avatars/blocked_owner.jpg' WHERE id='blocked_owner'")
db.execute("INSERT OR IGNORE INTO blocks (blocker_id,blocked_id) VALUES ('viewer','blocked_owner')")
blocked_rows = db.execute(
    "SELECT u.id,u.handle,u.display_name,u.avatar_key,b.created_at FROM blocks b JOIN users u ON u.id=b.blocked_id WHERE b.blocker_id=? ORDER BY b.created_at DESC LIMIT 200",
    ("viewer",),
).fetchall()
assert blocked_rows and blocked_rows[0][3] == "avatars/blocked_owner.jpg"
assert 'u.avatar_key, b.created_at FROM blocks b JOIN users u' in worker_source
assert 'avatar_url: avatar_key ? "/users/" + user.handle + "/avatar" : null' in worker_source
assert 'u.avatar_url' not in worker_source
print("PASS: blocked-user list uses the existing avatar_key schema and returns a safe avatar URL.")

assert 'if (method === "DELETE" && path === "/blocks")' in worker_source
assert 'const beforeCreatedAt=String(url.searchParams.get("before") ?? "")' in worker_source
assert 'const beforeId=String(url.searchParams.get("beforeId") ?? "")' in worker_source
assert 'nextCursor' in worker_source
assert 'api.deleteConversation(conversation.optString("id"))' in android_source
assert 'api.blockedUsers()' in android_source or 'api.block(' in android_source
assert 'direct_pair_key' in worker_source
assert 'const directPairKey = [me,other.id].sort().join(":")' in worker_source
assert 'INSERT OR IGNORE INTO conversations (id,direct_pair_key) VALUES (?,?)' in worker_source
assert 'UPDATE conversations SET direct_pair_key=NULL WHERE id=?' in worker_source
assert 'conversations_direct_pair_key_unique' in Path("migrations/0020_direct_conversation_uniqueness.sql").read_text()
print("PASS: direct conversations are unique under simultaneous create requests and can be recreated after one member deletes the chat.")

print("PASS: Android inbox, conversation deletion, block-list and wallet/notification paging contracts.")

# AMIZOK release-readiness contract checks.
# These assertions run in backend validation and do not assemble an Android APK.
# Password changes must be validated by the Android client and enforced by the Worker.
android_api_source = Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
assert 'suspend fun changePassword(currentPassword: String, newPassword: String)' in android_api_source
assert 'execute("/auth/change-password", "POST"' in android_api_source
assert 'path === "/auth/change-password"' in worker_source
assert 'CURRENT_PASSWORD_INCORRECT' in worker_source
assert 'method === "DELETE" && path === "/account"' in worker_source
assert 'checkPassword(password,user.password_hash)' in worker_source
assert 'DELETE FROM users WHERE id=?' in worker_source
assert 'SELECT media_key FROM advertiser_media' in worker_source
assert 'SELECT media_key FROM sounds' in worker_source
assert 'NEW_PASSWORD_INVALID' in worker_source

# Upload contracts: client MIME allow-lists and Worker storage validation must agree.
assert 'path = "/videos/upload?caption=' in android_api_source
assert '"video/mp4", "video/webm", "video/quicktime"' in android_api_source
assert '"image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/avif"' in android_api_source
assert '"video/mp4": "mp4", "video/webm": "webm", "video/quicktime": "mov"' in worker_source
assert '"image/jpeg": "jpg", "image/png": "png", "image/webp": "webp"' in worker_source
assert 'VIDEO_UPLOAD_SIZE_MISMATCH' in worker_source
assert 'MEDIA_UPLOAD_INVALID' in worker_source

# Paid features must fail closed until a real payment provider is configured.
assert 'suspend fun startSubscriptionCheckout(creatorHandle: String)' in android_api_source
assert 'PAYMENT_PROVIDER_NOT_CONFIGURED' in worker_source
assert 'topUpsEnabled:false,payoutsEnabled:false' in worker_source
print("PASS: password-change, media-upload and payment-provider client/backend contracts.")

# Android navigation and interaction regression checks (static source contract).
android_ui_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AmizokApp.kt").read_text()
for tab in ['Home("الرئيسية")','Discover("استكشاف")','Create("إنشاء")','Inbox("الرسائل")','Profile("حسابي")']:
    assert tab in android_ui_source, f"Missing main navigation tab: {tab}"
assert 'MainTab.Home -> VideoFeed(' in android_ui_source
assert 'MainTab.Discover -> DiscoverPage(' in android_ui_source
assert 'MainTab.Inbox -> InboxPage(' in android_ui_source
assert 'MainTab.Profile -> ProfilePage(' in android_ui_source
assert 'var showProvinceMenu by remember { mutableStateOf(false) }' in android_ui_source
assert 'onClick = { showProvinceMenu = true }' in android_ui_source
assert 'expanded = showProvinceMenu' in android_ui_source
assert 'iraqiAdProvinces.forEach { (code, label) ->' in android_ui_source
assert 'if (code != adProvince) onAdProvinceChange(code)' in android_ui_source
assert 'if (tab == MainTab.Create) {\n                                showCreateOptions = true' in android_ui_source
# Remote optimistic interactions must roll back local state when the server rejects them.
assert 'تعذر تحديث الإعجاب؛ أعدنا الحالة السابقة.' in android_ui_source
assert 'تعذر تحديث المحفوظات؛ أعدنا الحالة السابقة.' in android_ui_source
assert 'تعذر تحديث المتابعة؛ أعدنا الحالة السابقة.' in android_ui_source
# Privacy state is committed only after a successful API response.
assert '.onSuccess {\n                                    privateAccount = value' in android_ui_source
assert 'تعذر تحديث الخصوصية؛ بقي الإعداد السابق.' in android_ui_source
# Upload and story pickers are based on the system Photo Picker, not raw filesystem paths.
assert 'ActivityResultContracts.PickVisualMedia()' in android_ui_source
assert 'val storyUploadPicker = rememberLauncherForActivityResult' in android_ui_source
assert 'val imagePicker = rememberLauncherForActivityResult' in android_ui_source
assert 'val picker = rememberLauncherForActivityResult' in android_ui_source
# No visibly empty click callbacks in the primary screen source.
import re
assert not re.search(r'onClick\s*=\s*\{\s*\}', android_ui_source)
print("PASS: main navigation, create entry, optimistic action rollback, privacy and media picker UI contracts.")

# Regression contracts for the internal profile, inbox, discovery and moderation screens.
assert 'private fun ProfilePage(' in android_ui_source
assert 'api.uploadAvatar(uri)' in android_ui_source
assert 'api.changePassword(currentPasswordDraft, newPasswordDraft)' in android_ui_source
assert 'profileRequest { api.deleteAccount(deleteAccountPassword) }' in android_ui_source
assert 'حذف الحساب نهائياً' in android_ui_source
assert 'لا يمكن التراجع عنه' in android_ui_source
assert 'enabled = !deletingAccount && deleteAccountPassword.isNotBlank()' in android_ui_source
assert 'Intent(Intent.ACTION_SEND)' in android_ui_source
assert 'إرسال بلاغ عن مشكلة' in android_ui_source
assert 'android.widget.Toast.makeText(context, "تعذر فتح خيارات المشاركة."' in android_ui_source
assert 'showHelpCenter = true' in android_ui_source
assert 'showLegalInfo = true' in android_ui_source
assert 'ليس بديلاً عن وثيقة الشروط وسياسة الخصوصية الكاملة' in android_ui_source
assert 'profileRequest { api.blockedUsers() }' in android_ui_source
assert 'api.block(blocked.optString("handle"), false)' in android_ui_source
assert 'api.historyVideos()' in android_ui_source
assert 'api.removeHistoryVideo(item.id)' in android_ui_source
assert 'api.clearHistory()' in android_ui_source
assert 'api.profileContent(profileTab, profileSort)' in android_ui_source
assert 'api.creatorAnalytics()' in android_ui_source
assert 'api.creatorVisitors()' in android_ui_source
assert 'var showStorageManager by remember { mutableStateOf(false) }' in android_ui_source
assert 'عرض ومسح الملفات المؤقتة فقط' in android_ui_source
assert 'context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }' in android_ui_source
assert 'data_saver_enabled' in android_ui_source
assert 'setMaxVideoSize(854, 480)' in android_ui_source
assert 'Switch(checked = dataSaverEnabled, onCheckedChange = onDataSaverChange)' in android_ui_source
assert 'مسح الملفات المؤقتة لا يحذف حسابك أو منشوراتك أو الفيديوهات المحفوظة دون إنترنت.' in android_ui_source
assert 'showVisitors = true' in android_ui_source

assert 'private fun InboxPage(' in android_ui_source
assert 'api.notificationsPage()' in android_ui_source
assert 'api.markNotificationsRead()' in android_ui_source
assert 'api.sendMessage(conversationId, body, clientMessageId)' in android_ui_source
assert 'api.deleteConversation(conversation.optString("id"))' in android_ui_source
assert 'if (!api.isConfigured)' in android_ui_source
assert 'سجّل الدخول حتى تشوف إشعاراتك ومحادثاتك.' in android_ui_source

assert 'private fun DiscoverPage(' in android_ui_source
assert 'api.uploadStory(uri)' in android_ui_source
assert 'api.storyViews(storyId)' in android_ui_source
assert 'api.deleteStory(pendingStoryId)' in android_ui_source
assert 'api.report("story", storyId, "inappropriate_story")' in android_ui_source
assert 'private fun CommentsDialog(' in android_ui_source
assert 'api.comments(video.id)' in android_ui_source
assert 'api.deleteComment(video.id, comment.optString("id"))' in android_ui_source
print("PASS: profile tools, blocked-account recovery, history, creator stats, inbox, messaging, stories and comments UI contracts.")

# Camera and advertiser business workflows are wired to their actual platform actions.
camera_ui_source = Path("../../app/src/main/java/com/ameer/amizok/ui/CreatorCameraScreen.kt").read_text()
assert 'ActivityResultContracts.RequestMultiplePermissions()' in camera_ui_source
assert 'controller.startRecording(' in camera_ui_source
assert 'VideoRecordEvent.Finalize' in camera_ui_source
assert 'onVideoReady(Uri.fromFile(output))' in camera_ui_source
assert 'controller.setZoomRatio(zoom)' in camera_ui_source
assert 'controller.enableTorch(flashEnabled)' in camera_ui_source
assert 'selectedDurationSeconds = seconds' in camera_ui_source

advertiser_ui_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AdvertiserDashboard.kt").read_text()
assert 'api.advertiserProfile()' in advertiser_ui_source
assert 'api.applyAdvertiser(' in advertiser_ui_source
assert 'api.uploadAdvertiserMedia(uri)' in advertiser_ui_source
assert 'api.createAdCampaign(' in advertiser_ui_source
assert 'api.adminAdvertising()' in advertiser_ui_source
assert 'api.reviewAdvertiser(' in advertiser_ui_source
assert 'api.reviewAdCampaign(' in advertiser_ui_source
assert 'api.recordAdPayment(' in advertiser_ui_source
assert 'api.recordPlatformExpense(' in advertiser_ui_source
print("PASS: creator camera recording, permissions, zoom, flash, advertiser applications, campaigns and admin finance UI contracts.")

# Cross-layer validation trigger regression: Android API/UI edits must run
# the contract and privacy suite, while the Android APK workflow stays manual.
backend_workflow = Path("../../.github/workflows/backend.yml").read_text()
assert "'app/src/main/java/com/ameer/amizok/data/**'" in backend_workflow
assert "'app/src/main/java/com/ameer/amizok/ui/**'" in backend_workflow
assert "'backend/cloudflare/**'" in backend_workflow
print("PASS: Android API/UI changes trigger backend contract and privacy validation.")

# API client resilience regression: network outages and common business/API errors
# must produce actionable Arabic feedback instead of a generic host/HTTP failure.
api_client_source = Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
assert "java.net.UnknownHostException" in api_client_source
assert "java.net.SocketTimeoutException" in api_client_source
assert "java.net.ConnectException" in api_client_source
assert "تحقق من اتصال الإنترنت أو حاول لاحقاً" in api_client_source
assert "انتهت مهلة الاتصال بخادم AMIZOK" in api_client_source
assert '"ADVERTISER_NOT_APPROVED"' in api_client_source
assert '"AD_MEDIA_UPLOAD_FAILED"' in api_client_source
assert '"MESSAGING_UNAVAILABLE"' in api_client_source
assert '"SERVER_NOT_CONFIGURED"' in api_client_source
assert '"ADVERTISER_DETAILS_INVALID"' in api_client_source
assert '"CAMPAIGN_CREATE_CONFLICT"' in api_client_source
assert '"ADMIN_NOT_CONFIGURED"' in api_client_source
assert '"GOOGLE_TOKEN_INVALID"' in api_client_source
assert '"GOOGLE_NONCE_EXPIRED"' in api_client_source
assert '"REGISTRATION_DATABASE_FAILED"' in api_client_source
assert '"MEDIA_READ_FAILED"' in api_client_source
assert '"PARENT_COMMENT_NOT_FOUND"' in api_client_source
assert '"PAYMENT_PROVIDER_NOT_CONFIGURED"' in api_client_source
assert '"PAYMENT_DETAILS_INVALID"' in api_client_source
assert '"CAMPAIGN_PAYMENT_CONFLICT"' in api_client_source
assert '"CAMPAIGN_NOT_AWAITING_PAYMENT"' in api_client_source
assert '"MESSAGE_NOT_FOUND"' in api_client_source
assert '"MESSAGE_IDEMPOTENCY_KEY_REUSED"' in api_client_source
assert '"CANNOT_REPORT_OWN_CONTENT"' in api_client_source
assert "مفتاح العملية مستخدم مسبقاً لطلب مختلف" in api_client_source
print("PASS: API client gives actionable offline, timeout, advertiser, messaging and payment-provider errors.")

# APK build isolation regression:
# Deploying the Cloudflare Worker must never dispatch an Android build.
deploy_workflow = Path("../../.github/workflows/deploy-cloudflare.yml").read_text()
android_workflow = Path("../../.github/workflows/android.yml").read_text()
assert "workflow_dispatch:" in deploy_workflow
assert "workflow_dispatch:" in android_workflow
assert "actions/workflows/android.yml/dispatches" not in deploy_workflow
assert "Build Android APK with the deployed API URL" not in deploy_workflow
assert "run: gradle assembleDebug" in android_workflow
assert "push:" not in android_workflow
assert "pull_request:" not in android_workflow
print("PASS: Cloudflare deployment cannot trigger an APK build; Android build remains manual-only.")

# Android session-storage regression: tokens must remain encrypted at rest,
# use a non-exportable AES-256-GCM Android Keystore key, and migrate legacy
# plaintext only after the encrypted value has been committed successfully.
secure_session_source = Path("../../app/src/main/java/com/ameer/amizok/data/SecureSessionStore.kt").read_text()
assert 'KeyStore.getInstance(ANDROID_KEYSTORE)' in secure_session_source
assert 'KeyGenParameterSpec.Builder(' in secure_session_source
assert '.setKeySize(256)' in secure_session_source
assert '.setBlockModes(KeyProperties.BLOCK_MODE_GCM)' in secure_session_source
assert '.setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)' in secure_session_source
assert '.setRandomizedEncryptionRequired(true)' in secure_session_source
assert 'const val TRANSFORMATION = "AES/GCM/NoPadding"' in secure_session_source
assert 'TOKEN_VALUE, encrypted' in secure_session_source
assert 'TOKEN_IV, iv' in secure_session_source
assert 'putString(TOKEN_VALUE, encrypted).putString(TOKEN_IV, iv).commit()' in secure_session_source
assert 'legacyPrefs.edit().remove(LEGACY_TOKEN).apply()' in secure_session_source
assert 'require(token.isNotBlank())' in secure_session_source
assert 'fun clear()' in secure_session_source
print("PASS: Android session tokens use Keystore AES-256-GCM and migrate legacy plaintext only after encrypted persistence.")


# Messaging recovery regression: a successful send must not be presented as failed
# merely because the follow-up inbox refresh is offline. Keep the draft-clearing
# boundary after the server confirms the send, and expose a manual refresh action.
conversation_ui_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AmizokApp.kt").read_text()
conversation_dialog_source = conversation_ui_source.split("private fun ConversationDialog(", 1)[1]
send_success = conversation_dialog_source.index("api.sendMessage(conversationId, body, clientMessageId)")
draft_clear = conversation_dialog_source.index("draft = \"\"", send_success)
refresh_after_send = conversation_dialog_source.index("refreshMessages()", send_success)
assert send_success < draft_clear < refresh_after_send
assert "تم إرسال الرسالة، لكن تعذر تحديث المحادثة" in conversation_dialog_source
assert "اضغط تحديث لإظهار الرسائل الجديدة" in conversation_dialog_source
assert 'Icon(Icons.Default.Refresh, "تحديث الرسائل"' in conversation_dialog_source
assert "var refreshingMessages by remember" in conversation_dialog_source
assert "kotlinx.coroutines.delay(12_000)" in conversation_dialog_source
assert "while (true)" in conversation_dialog_source
print("PASS: message send success is preserved across refresh failures and the conversation exposes manual retry.")

# Cross-layer creator, messaging, reporting and advertiser route contracts.
api_methods_source = Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
worker_source = Path("src/index.ts").read_text()
for route in [
    'execute("/creator/analytics")',
    'execute("/creator/visitors")',
    'execute("/conversations")',
    'execute("/reports"',
    'execute("/advertiser/me")',
    'execute("/advertiser/apply"',
    'execute("/advertiser/campaigns"',
    'execute("/admin/advertising")',
    'execute("/creator/subscription-plan"',
    'execute("/subscriptions/checkout"',
]:
    assert route in api_methods_source, f"Android API route missing: {route}"
for route in [
    'path === "/creator/analytics"',
    'path === "/creator/visitors"',
    'path === "/conversations"',
    'path === "/reports"',
    'path === "/advertiser/me"',
    'path === "/advertiser/apply"',
    'path === "/advertiser/campaigns"',
    'path === "/admin/advertising"',
    'path === "/creator/subscription-plan"',
    'path === "/subscriptions/checkout"',
]:
    assert route in worker_source, f"Backend route handler missing: {route}"
print("PASS: creator, messaging, reporting, advertiser and subscription API routes have matching Worker handlers.")


# Advertisers cannot inflate their own impression or click metrics.
ad_event_source = Path("src/index.ts").read_text()
ad_event_source = ad_event_source.split('const adEventMatch = path.match', 1)[1].split('if (path.startsWith("/admin/")', 1)[0]
assert 'SELECT c.id,c.advertiser_id FROM ad_campaigns' in ad_event_source
assert 'if (campaign.advertiser_id === me) return reply({ ok:true,ignored:true });' in ad_event_source
assert 'INSERT OR IGNORE INTO ad_campaign_events' in ad_event_source
assert ad_event_source.index('if (!me) return reply({ error:"SIGN_IN_REQUIRED" },401);') < ad_event_source.index('SELECT c.id,c.advertiser_id FROM ad_campaigns')
print("PASS: advertiser self-impressions and self-clicks are excluded; duplicate viewer events remain deduplicated.")

# Report-target authorization regression: every target must exist, own-content
# reports are rejected, and message reports require the reporter to be a
# participant in the target conversation.
report_handler_source = Path("src/index.ts").read_text()
report_handler_source = report_handler_source.split('if (method === "POST" && path === "/reports")', 1)[1].split('if (method === "GET" && path === "/blocks")', 1)[0]
for contract in [
    'SELECT id FROM users WHERE id=?',
    'SELECT user_id FROM videos WHERE id=? AND status=\'published\'',
    'SELECT user_id FROM comments WHERE id=?',
    'SELECT sender_id,conversation_id FROM messages WHERE id=?',
    'SELECT 1 FROM conversation_members WHERE conversation_id=? AND user_id=?',
    'MESSAGE_NOT_FOUND',
    'MESSAGE_NOT_AVAILABLE',
    'CANNOT_REPORT_OWN_CONTENT',
]:
    assert contract in report_handler_source, f"Report authorization contract missing: {contract}"
print("PASS: report endpoints validate target existence, reject own content, and restrict message reports to conversation participants.")

# Reports for videos/comments must obey the same visibility rules as their feeds.
# Private/follower-only or blocked content cannot be reported by guessing an ID.
assert 'if (!(await canViewVideo(env,me,targetId))) return reply({ error:"VIDEO_NOT_FOUND" },404);' in report_handler_source
assert 'SELECT video_id FROM comments WHERE id=?' in report_handler_source
assert 'if (!commentVideo || !(await canViewVideo(env,me,String(commentVideo.video_id))))' in report_handler_source
assert 'SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)' in report_handler_source
assert 'if (commentBlocked) return reply({ error:"COMMENT_NOT_FOUND" },404);' in report_handler_source
print("PASS: video/comment reports are restricted to visible content and hidden blocked-comment authors.")
# Reply creation must not target comments omitted from the feed because either user blocked the other.
comment_write_source = Path("src/index.ts").read_text().split('if (videoMatch && videoMatch[2] === "comments" && method === "POST")', 1)[1].split('if (method === "POST" && path === "/reports")', 1)[0]
assert 'SELECT 1 FROM blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)' in comment_write_source
assert 'if (parentBlocked) return reply({ error:"PARENT_COMMENT_NOT_FOUND" },404);' in comment_write_source
print("PASS: replies cannot target comments hidden by a block in either direction.")
# Invalid or non-finite pagination values must fall back safely instead of reaching D1 as NaN.
pagination_helper = Path("src/index.ts").read_text()
assert "function boundedQueryInteger(url: URL, key: string, fallback: number, minimum: number, maximum: number): number" in pagination_helper
assert "if (!Number.isFinite(parsed)) return fallback;" in pagination_helper
assert 'boundedQueryInteger(url, "limit", 15, 1, 30)' in pagination_helper
assert 'boundedQueryInteger(url, "limit", 50, 1, 100)' in pagination_helper
assert 'boundedQueryInteger(url, "limit", 30, 1, 50)' in pagination_helper
print("PASS: feed, inbox and notification pagination safely handle malformed limit parameters.");
assert 'SELECT is_private FROM users WHERE id=?' in report_handler_source
assert 'if (storyBlocked || (Number(storyOwner?.is_private ?? 0) === 1 && !storyFollow))' in report_handler_source
assert 'return reply({ error:"STORY_NOT_FOUND" },404);' in report_handler_source
print("PASS: story reports enforce the same private-account and block visibility rules as story viewing.")
assert 'SELECT user_id FROM conversation_members WHERE conversation_id=? AND user_id<>? LIMIT 1' in report_handler_source
assert 'if (!messageRecipient) return reply({ error:"MESSAGE_NOT_AVAILABLE" },404);' in report_handler_source
assert 'if (messageBlocked) return reply({ error:"MESSAGE_NOT_AVAILABLE" },404);' in report_handler_source
print("PASS: message reports are hidden after a block in either direction, matching message-read authorization.");


# Manual advertiser-payment retry safety must be consistent across Android and Worker.
payment_api_source = Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
payment_ui_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AdvertiserDashboard.kt").read_text()
assert "idempotencyKey: String" in payment_api_source
assert '.put("idempotencyKey",idempotencyKey)' in payment_api_source
assert "api.adPaymentIdempotencyKey(id,amountNow,paymentMethod)" in payment_ui_source
assert "api.clearAdPaymentIdempotencyKey(id,amountNow,paymentMethod,idempotencyKey)" in payment_ui_source
assert "paymentAttempts" not in payment_ui_source
payment_worker_source = Path("src/index.ts").read_text()
payment_worker_source = payment_worker_source.split("const campaignPaymentMatch", 1)[1].split('if (method === "GET" && path === "/admin/overview")', 1)[0]
assert "WHERE idempotency_key=?" in payment_worker_source
assert "IDEMPOTENCY_KEY_REUSED" in payment_worker_source
assert "INSERT INTO advertiser_payments" in payment_worker_source
assert "c.price_iqd >=" in payment_worker_source
assert "CAMPAIGN_PAYMENT_CONFLICT" in payment_worker_source
assert "idempotency_key TEXT NOT NULL DEFAULT ''" in Path("migrations/0016_advertiser_payment_idempotency.sql").read_text()
print("PASS: manual advertiser payments are retry-safe across UI, API, Worker and a unique database key.")

assert "الدفعة محفوظة" in payment_ui_source
assert "تعذر تحديث التقرير حالياً" in payment_ui_source


# Administrative route authorization regression: every advertising and platform
# finance mutation/read path must require a session, a configured allowlist,
# and a server-side admin identity check.
admin_route_markers = [
    'path === "/admin/advertising"',
    'path === "/admin/expenses"',
    'const advertiserReviewMatch =',
    'const campaignReviewMatch =',
    'const campaignPaymentMatch =',
    'path === "/admin/overview"',
    'const adminUserMatch =',
    'const adminReportMatch =',
    'const adminVideoMatch =',
]
for marker in admin_route_markers:
    route_start = worker_source.index(marker)
    route_guard = worker_source[route_start:route_start + 1400]
    assert "if (!me)" in route_guard, f"Missing authenticated-session guard for {marker}"
    assert "ADMIN_NOT_CONFIGURED" in route_guard, f"Missing admin allowlist configuration guard for {marker}"
    assert "isAdminAccount(env" in route_guard, f"Missing server-side admin authorization for {marker}"
    assert "FORBIDDEN" in route_guard, f"Missing forbidden response for {marker}"
print("PASS: all administrative dashboards, moderation and advertiser finance routes enforce server-side admin authorization.")


# Direct-message retries must reuse the same client key and the Worker must
# return the original message rather than inserting a second row/notification.
message_api_source = Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
message_ui_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AmizokApp.kt").read_text().split("private fun ConversationDialog(", 1)[1]
assert "clientMessageId: String" in message_api_source
assert '.put("clientMessageId", clientMessageId)' in message_api_source
assert "api.messageIdempotencyKey(conversationId,body)" in message_ui_source
assert "api.clearMessageIdempotencyKey(conversationId,body,clientMessageId)" in message_ui_source
assert "pendingMessageAttempt" not in message_ui_source
message_worker_source = Path("src/index.ts").read_text().split("const conversationMatch", 1)[1].split('if (method === "GET" && path === "/stories")', 1)[0]
assert "clientMessageId" in message_worker_source
assert "MESSAGE_IDEMPOTENCY_KEY_REUSED" in message_worker_source
assert "duplicate:true" in message_worker_source
assert message_worker_source.index("if (prior)") < message_worker_source.index("INSERT INTO notifications")
assert "SELECT id,conversation_id,body FROM messages WHERE sender_id=? AND client_message_id=?" in message_worker_source
assert "client_message_id) VALUES" in message_worker_source
assert "client_message_id TEXT" in Path("migrations/0017_message_send_idempotency.sql").read_text()
print("PASS: direct-message sends are idempotent across Android retries, Worker handling and the database.")


# Conversation deletion is an idempotent per-account action: a retry after a
# lost success response must not leave a stale conversation in the inbox.
conversation_delete_source = Path("src/index.ts").read_text()
conversation_delete_source = conversation_delete_source.split("const conversationDeleteMatch", 1)[1].split('if (method === "POST" && path === "/conversations")', 1)[0]
assert "if (!member) return reply({ ok:true,alreadyDeleted:true });" in conversation_delete_source
assert "DELETE FROM conversation_members WHERE conversation_id=? AND user_id=?" in conversation_delete_source
assert "DELETE FROM conversations WHERE id=? AND NOT EXISTS" in conversation_delete_source
print("PASS: conversation deletion is safe to retry and only removes the current user's membership.")


# Account deletion must reauthenticate and durably queue every owned media type before cascading user deletion.
account_delete_source = Path("src/index.ts").read_text().split('if (method === "DELETE" && path === "/account")', 1)[1].split('if (method === "GET" && path === "/auth/me")', 1)[0]
for contract in [
    "checkPassword(password,user.password_hash)",
    "verifyGoogleIdToken(idToken,env.GOOGLE_WEB_CLIENT_ID,nonce)",
    "DELETE FROM google_auth_nonces WHERE nonce=? AND expires_at>=?",
    "SELECT user_id FROM auth_identities WHERE provider='google' AND provider_subject=?",
    "INSERT OR IGNORE INTO media_deletion_queue (media_key)",
    "FROM videos WHERE user_id=? AND media_key IS NOT NULL",
    "FROM videos WHERE user_id=? AND thumbnail_key IS NOT NULL",
    "FROM stories WHERE user_id=? AND media_key IS NOT NULL",
    "FROM users WHERE id=? AND avatar_key IS NOT NULL",
    "FROM advertiser_media WHERE advertiser_id=? AND media_key IS NOT NULL",
    "FROM sounds WHERE creator_id=? AND media_key IS NOT NULL",
    "DELETE FROM users WHERE id=?",
]:
    assert contract in account_delete_source, f"Account deletion safety contract missing: {contract}"
assert account_delete_source.index("INSERT OR IGNORE INTO media_deletion_queue") < account_delete_source.index("DELETE FROM users WHERE id=?")
assert "if (!reauthenticated) return reply({ error:" in account_delete_source
print("PASS: account deletion requires fresh identity proof and queues owned media before account cascade.")

# Inbox previews must be hidden for either-direction blocks, not merely message reads.
inbox_worker_source = Path("src/index.ts").read_text().split('if (method === "GET" && path === "/conversations")', 1)[1].split('const conversationDeleteMatch', 1)[0]
assert "AND NOT EXISTS (" in inbox_worker_source
assert "JOIN blocks b ON" in inbox_worker_source
assert "b.blocker_id=mine.user_id AND b.blocked_id=other_member.user_id" in inbox_worker_source
assert "b.blocker_id=other_member.user_id AND b.blocked_id=mine.user_id" in inbox_worker_source
print("PASS: inbox hides conversation previews when either participant blocks the other.")


# Private-story media and viewer lists must be gated before any media access or analytics response.
story_route_source = Path("src/index.ts").read_text().split("const storyMatch = path.match", 1)[1].split('if (method === "GET" && path === "/subscription-plans")', 1)[0]
assert story_route_source.index("const allowed =") < story_route_source.index("if (!allowed) return reply({ error:")
assert story_route_source.index("if (!allowed) return reply({ error:") < story_route_source.index("storageObjectUrl(env,String(story.media_key))")
assert "if (!me || me !== story.user_id) return reply({error:" in story_route_source
print("PASS: private-story media is authorization-gated and story viewer identities remain owner-only.")

# Comment deletion is restricted to the comment author or the owner of its video.
comment_delete_source = Path("src/index.ts").read_text().split("const commentDeleteMatch", 1)[1].split('if (videoMatch && videoMatch[2] === "comments" && method === "POST")', 1)[0]
assert "if (comment.user_id !== me && comment.video_owner !== me) return reply({ error:" in comment_delete_source
assert "WHERE c.id=? AND c.video_id=?" in comment_delete_source
print("PASS: comment deletion enforces author/video-owner permissions and exact video scope.")


# Android retry keys must survive Activity recreation and process death. The
# client stores only a hashed operation fingerprint and random idempotency key,
# never the private message body or payment details.
api_client_source = Path("../../app/src/main/java/com/ameer/amizok/data/AmizokApiClient.kt").read_text()
message_ui_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AmizokApp.kt").read_text()
advertiser_ui_source = Path("../../app/src/main/java/com/ameer/amizok/ui/AdvertiserDashboard.kt").read_text()
for contract in [
    'getSharedPreferences("amizok_pending_operations", Context.MODE_PRIVATE)',
    'MessageDigest.getInstance("SHA-256")',
    'preferences.edit().putString(storageKey, created).commit()',
    'fun messageIdempotencyKey(conversationId: String, body: String)',
    'fun clearMessageIdempotencyKey(conversationId: String, body: String, key: String)',
    'fun adPaymentIdempotencyKey(campaignId: String, amountIqd: Int, method: String)',
    'fun clearAdPaymentIdempotencyKey(campaignId: String, amountIqd: Int, method: String, key: String)',
    'fun giftIdempotencyKey(recipientHandle: String, giftCode: String)',
    'fun clearGiftIdempotencyKey(recipientHandle: String, giftCode: String, key: String)',
]:
    assert contract in api_client_source, f"Persistent retry-key contract missing: {contract}"
assert 'api.messageIdempotencyKey(conversationId,body)' in message_ui_source
assert 'api.clearMessageIdempotencyKey(conversationId,body,clientMessageId)' in message_ui_source
assert 'pendingMessageAttempt' not in message_ui_source
assert 'api.adPaymentIdempotencyKey(id,amountNow,paymentMethod)' in advertiser_ui_source
assert 'api.clearAdPaymentIdempotencyKey(id,amountNow,paymentMethod,idempotencyKey)' in advertiser_ui_source
assert 'paymentAttempts' not in advertiser_ui_source
assert 'api.giftIdempotencyKey(giftRecipient,selectedGift)' in message_ui_source
assert 'api.clearGiftIdempotencyKey(giftRecipient,selectedGift,giftRequestId)' in message_ui_source
assert 'java.util.UUID.randomUUID().toString()' not in message_ui_source[message_ui_source.find('api.sendGift(')-250:message_ui_source.find('api.sendGift(')+250]
assert 'fun adCampaignIdempotencyKey(' in api_client_source
assert 'fun clearAdCampaignIdempotencyKey(' in api_client_source
assert 'api.adCampaignIdempotencyKey(' in advertiser_ui_source
assert 'api.clearAdCampaignIdempotencyKey(' in advertiser_ui_source
assert 'idempotency_key' in worker_source[worker_source.index('if (method === "POST" && path === "/advertiser/campaigns")'):worker_source.index('if (method === "GET" && path === "/ads/active")')]
assert 'matchesCampaignRequest' in worker_source
assert 'CREATE UNIQUE INDEX IF NOT EXISTS ad_campaigns_idempotency_unique' in Path("migrations/0018_ad_campaign_idempotency.sql").read_text()
print("PASS: Android message, gift, advertiser-payment and campaign retries use persistent idempotency keys; campaign retries are checked by the Worker and protected by a unique database index.")
