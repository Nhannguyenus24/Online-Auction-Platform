"""One auction from registration to the closing mails, against a running stack."""
import base64
import json
import re
import urllib.request
import uuid

from stack import (API, CHAT, ENV, MAIL, PASSWORD, PROMETHEUS, Client, access_token, app_code, check, eventually, fetch,
                   load_sample_data, mails, refresh, sql, value)

load_sample_data()

# --- An account: registration, code by mail, sessions -------------------------
email = "smoke@example.com"
new = Client()
status, answer = new.call("POST", "/api/auth/register", {
    "email": email, "password": PASSWORD, "fullName": "Smoke Test",
    "phoneNumber": "0912345678", "address": "12 Some Street"})
check("register", status == 200, answer)
mail = next(iter(eventually("the code arrives by mail", lambda: mails(email)).values()))
code = re.search(r">\s*(\d{6})\s*<", fetch(f"{MAIL}/message/{mail}")[1]["HTML"]).group(1)
status, answer = new.call("POST", "/api/auth/verify-otp", {"email": email, "otp": code})
check("verify the code", status == 200, answer)
new.login(email)
first = new.cookie
status, second = refresh(first)
check("refresh gives a new refresh token", status == 200 and second != first)
new.cookie = second
check("log out", new.call("POST", "/api/auth/logout", {})[0] == 200)
check("a session is over after logout", refresh(second)[0] == 401)

# --- An auction ---------------------------------------------------------------
value(f"UPDATE users u JOIN users s ON s.email = '{email}' SET u.password_hash = s.password_hash")
value("UPDATE products SET starts_at = '2020-01-01', ends_at = NOW() + INTERVAL 2 DAY WHERE status = 'active'")
product, seller = value(
    "SELECT p.id, u.email FROM products p JOIN users u ON u.id = p.seller_id"
    " WHERE p.status = 'active' ORDER BY p.id LIMIT 1").split("\t")
ann, bob = (Client().login(address) for address in value(
    "SELECT email FROM users WHERE role = 'bidder' ORDER BY id LIMIT 2").split("\n"))

# --- Two-step login, which admins must use ------------------------------------
boss = value("SELECT email FROM users WHERE role = 'admin' LIMIT 1")
admin = Client().login(boss)
status, answer = admin.call("GET", "/api/admin/users")
check("an admin needs two-step login", status == 403 and answer["data"]["mfaMissing"], answer)
check("a wrong password gives no secret", admin.call("POST", "/api/auth/mfa/setup", {"password": "x"})[0] == 400)
status, answer = admin.call("POST", "/api/auth/mfa/setup", {"password": PASSWORD})
check("set up two-step login", status == 200, answer)
secret = answer["data"]["secret"]
status, answer = admin.call("POST", "/api/auth/mfa/enable", {"code": app_code(secret, -1)})
check("turn it on", status == 200 and len(answer["data"]["recoveryCodes"]) == 10, answer)
recovery = answer["data"]["recoveryCodes"][0]
check("that ends the session", refresh(admin.cookie)[0] == 401)
stored = value("SELECT secret FROM user_mfa")
check("the secret is stored encrypted", secret not in stored and base64.b32decode(secret) not in base64.b64decode(stored))
password = {"email": boss, "password": PASSWORD}
status, answer = Client().call("POST", "/api/auth/login", password)
check("a password alone gives no token", status == 200 and answer["data"].get("mfaRequired") and "accessToken" not in answer["data"], answer)
code = app_code(secret)
admin = Client().login(boss, code)
status, answer = Client().call("POST", "/api/auth/login", {**password, "mfaCode": code})
check("a code works once", status == 401, answer)
Client().login(boss, recovery)
status, answer = Client().call("POST", "/api/auth/login", {**password, "mfaCode": recovery})
check("a recovery code works once", status == 401, answer)
status, admin.cookie = refresh(admin.cookie)
check("the session goes on", status == 200)

# --- Bidding ------------------------------------------------------------------
bids = f"/api/bidder/products/{product}/bids"


def bid(client, key=None):
    minimum = client.call("GET", f"/api/bidder/products/{product}")[1]["data"]["product"]["nextMinBid"]
    return client.call("POST", bids, {"bidAmount": minimum, "confirmed": True}, Idempotency_Key=key or str(uuid.uuid4()))


# The list of events may only be read with a limit, because the stream has no end
live = urllib.request.urlopen(f"{API}/api/guest/products/{product}/live", timeout=20)
key = str(uuid.uuid4())
status, answer = bid(ann, key)
check("place a bid", status == 200 and answer["data"]["isHighestBidder"], answer)
amount = float(value(f"SELECT max_amount FROM proxy_bids WHERE product_id = {product} ORDER BY max_amount DESC LIMIT 1"))
again = ann.call("POST", bids, {"bidAmount": amount, "confirmed": True}, Idempotency_Key=key)[1]
check("a repeated request is the same bid", again["data"]["bidId"] == answer["data"]["bidId"], again)
while not (line := live.readline().decode()).startswith("data:"):
    pass
shown = json.loads(line[5:])
check("watchers see the new price", shown["currentPrice"] == answer["data"]["currentPrice"], shown)
live.close()
status, answer = bid(bob)
check("somebody else bids more", status == 200 and answer["data"]["isHighestBidder"], answer)

for client, paths in (
    (ann, (bids, f"/api/bidder/products/{product}/top-bidders", "/api/bidder/bids", "/api/bidder/orders",
           "/api/bidder/watchlist", "/api/bidder/notifications", "/api/bidder/ratings", "/api/auth/profile")),
    (admin, ("/api/admin/users", "/api/admin/upgrade-requests", "/api/admin/suspicious-bidders", "/api/admin/statistics/users",
             "/api/admin/statistics/registrations?period=monthly",
             "/api/admin/statistics/profit?period=year&year=2026")),
    (Client(), ("/api/guest/categories", "/api/guest/products/top-bids", "/api/guest/products/search?query=a"))):
    for path in paths:
        status, answer = client.call("GET", path)
        check(f"GET {path}", status == 200, answer)

value(f"UPDATE products SET ends_at = NOW() - INTERVAL 1 DAY WHERE id = {product}")
eventually("the auction closes with an order and a conversation", lambda: value(
    "SELECT c.id FROM conversations c JOIN orders o ON o.id = c.order_id"
    f" WHERE o.product_id = {product} AND o.created_at > NOW() - INTERVAL 1 HOUR"))
winner = value(f"SELECT u.email FROM users u JOIN products p ON p.highest_bidder_id = u.id WHERE p.id = {product}")
eventually("the winner gets a mail", lambda: any("Won" in subject for subject in mails(winner)))
eventually("the seller gets a mail", lambda: any("Sold" in subject for subject in mails(seller)))

# --- After the sale: rating and the steps of an order --------------------------
order, buyer_id, seller_id = value(
    f"SELECT id, buyer_id, seller_id FROM orders WHERE product_id = {product} ORDER BY id DESC LIMIT 1").split("\t")
buyer, owner, stranger = Client(), Client(), Client()
buyer.token = access_token(buyer_id, winner)
owner.token = access_token(seller_id, seller, "seller")
stranger.token = access_token(value(f"SELECT id FROM users WHERE id NOT IN ({buyer_id}, {seller_id}) AND role = 'bidder' LIMIT 1"), "x@example.com")
rating = {"productId": int(product), "like": False, "comment": ""}
status, answer = stranger.call("POST", f"/api/bidder/sellers/{seller_id}/rate", rating)
check("a stranger cannot rate the seller", status == 400, answer)
status, answer = buyer.call("POST", f"/api/bidder/sellers/{seller_id}/rate", rating)
check("the buyer can", status == 200, answer)


def step(name):
    return owner.call("PATCH", f"/api/seller/orders/{order}/status", {"status": name})


check("start on the order", step("processing")[0] == 200)
status, answer = step("shipped")
check("an unpaid order is not shipped", status == 400 and "not paid" in answer["message"], answer)
check("cancel the order", step("cancelled")[0] == 200)
status, answer = buyer.call("POST", "/api/create-payment-intent", {"orderId": int(order)})
check("a cancelled order cannot be paid", status == 409, answer)

# --- What must not work -------------------------------------------------------
status, answer = bob.call("GET", "/api/chat/conversations?userRole=BIDDER", base=CHAT)
check("chat accepts a login of the gateway", status == 200, answer)
check("chat refuses strangers", Client().call("GET", "/api/chat/conversations?userRole=BIDDER", base=CHAT)[0] == 401)
status, _ = Client().call("POST", "/api/webhooks/stripe", {}, Stripe_Signature="t=1,v1=00")
check("a forged Stripe event is refused", status == 400, status)
for forbidden in ("UPDATE bids SET bid_amount = 1", "DELETE FROM bids", "SELECT password_hash FROM users", "SELECT * FROM user_mfa"):
    result = sql(forbidden, "auction_products", ENV["DB_PRODUCTS_PASSWORD"])
    check(f"the products account cannot: {forbidden}", "denied" in result.stderr, result.stdout)

# --- Monitoring ---------------------------------------------------------------
def targets_up():
    found = fetch(f"{PROMETHEUS}/targets")[1]["data"]["activeTargets"]
    return found and all(target["health"] == "up" for target in found)


eventually("Prometheus reaches every service", targets_up)
rules = [rule for group in fetch(f"{PROMETHEUS}/rules")[1]["data"]["groups"] for rule in group["rules"]]
check("the alert rules work", rules and all(rule["health"] == "ok" for rule in rules), rules)

attempts = [Client().call("POST", "/api/auth/login", {"email": "nobody@example.com", "password": "x"})[0] for _ in range(65)]
check("guessing passwords is limited", attempts[-1] == 429, attempts)
