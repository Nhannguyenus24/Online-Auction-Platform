"""One auction from registration to the closing mails, against a running stack.

Started by smoke-test.sh, which sets the ports. Standard library only.
"""
import base64
import hmac
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

API = f"http://localhost:{os.environ['GATEWAY_PORT']}"
CHAT = f"http://localhost:{os.environ['CHAT_PORT']}"
MAIL = f"http://localhost:{os.environ['MAIL_UI_PORT']}/api/v1"
PROMETHEUS = f"http://localhost:{os.environ['PROMETHEUS_PORT']}/api/v1"
ENV = dict(line.split("=", 1) for line in Path(sys.argv[1]).read_text().splitlines())
SAMPLE_DATA = Path(__file__).parents[2] / "docs" / "sample_data.sql"
PASSWORD = "Passw0rd!X"


def check(what, condition, detail=""):
    print("ok  " if condition else "FAIL", what, "" if condition else detail, flush=True)
    if not condition:
        sys.exit(1)


def sql(query, user="root", password=None):
    return subprocess.run(
        ["docker", "exec", "-i", "-e", f"MYSQL_PWD={password or ENV['MYSQL_ROOT_PASSWORD']}",
         f"{os.environ['COMPOSE_PROJECT_NAME']}-mysql-1", "mysql", "--default-character-set=utf8mb4",
         "-N", f"-u{user}", "auction"],
        input=query, capture_output=True, text=True)


def value(query):
    result = sql(query)
    check(f"query: {query[:60]}", result.returncode == 0, result.stderr)
    return result.stdout.strip()


def fetch(url, **kwargs):
    request = urllib.request.Request(url, **kwargs)
    try:
        response = urllib.request.urlopen(request, timeout=20)
    except urllib.error.HTTPError as error:
        response = error
    body = response.read()
    try:
        body = json.loads(body)
    except ValueError:
        pass
    return response.status, body, response.headers


def eventually(what, probe, seconds=40):
    end = time.time() + seconds
    while not (result := probe()) and time.time() < end:
        time.sleep(1)
    check(what, result, f"not within {seconds} s")
    return result


class Client:
    def __init__(self):
        self.token = self.cookie = None

    def call(self, method, path, body=None, base=API, **headers):
        headers = {key.replace("_", "-"): text for key, text in headers.items()}
        headers["Content-Type"] = "application/json"
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        if self.cookie:
            headers["Cookie"] = f"refresh_token={self.cookie}"
        data = None if body is None else json.dumps(body).encode()
        status, answer, received = fetch(base + path, method=method, data=data, headers=headers)
        cookie = re.search(r"refresh_token=([^;]+)", received.get("Set-Cookie") or "")
        self.cookie = cookie.group(1) if cookie else self.cookie
        return status, answer

    def login(self, email, code=None):
        status, answer = self.call("POST", "/api/auth/login", {"email": email, "password": PASSWORD, "mfaCode": code})
        check(f"{email} logs in", status == 200 and "accessToken" in answer["data"], answer)
        self.token = answer["data"]["accessToken"]
        return self


def refresh(cookie):
    client = Client()
    client.cookie = cookie
    return client.call("POST", "/api/auth/refresh", {})[0], client.cookie


def app_code(secret, later=0):
    """What an authenticator app shows, `later` steps of 30 seconds from now."""
    step = int(time.time()) // 30 + later
    digest = hmac.digest(base64.b32decode(secret), step.to_bytes(8, "big"), "sha1")
    start = digest[-1] & 15
    return f"{(int.from_bytes(digest[start:start + 4], 'big') & 0x7FFFFFFF) % 1_000_000:06}"


def mails(address):
    listed = fetch(f"{MAIL}/messages")[1]["messages"]
    return {m["Subject"]: m["ID"] for m in listed if m["To"][0]["Address"] == address}


# It replaces everything in the database, so it comes first
result = sql(SAMPLE_DATA.read_text())
check("load the sample data", result.returncode == 0, result.stderr)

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

attempts = [Client().call("POST", "/api/auth/login", {"email": "nobody@example.com", "password": "x"})[0] for _ in range(25)]
check("guessing passwords is limited", attempts[-1] == 429, attempts)
