"""Things that break during an auction. No accepted bid may get lost, and every auction ends once."""
import json
import os
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request
import uuid
from pathlib import Path

from stack import API, NOW, Client, auctions, bidders, check, eventually, fetch, load_sample_data, mails, value

DEPLOY = Path(__file__).parent
COMPOSE_ARGS = ["--env-file", sys.argv[1], "-f", "compose.yml", "-f", "compose.smoke.yml"]


def compose(*args):
    result = subprocess.run(["docker", "compose", *COMPOSE_ARGS, *args], cwd=DEPLOY, capture_output=True, text=True)
    check(f"docker compose {' '.join(args)}", result.returncode == 0, result.stderr[-2000:])


def bid(person, product, amount):
    return person.call("POST", f"/api/bidder/products/{product}/bids", {"bidAmount": amount, "confirmed": True},
                       Idempotency_Key=str(uuid.uuid4()))


def accepted(what, answer):
    check(what, answer[0] == 200, answer)


def soon_accepted(what, person, product, amount):
    eventually(what, lambda: bid(person, product, amount)[0] == 200, 90)


def orders(product):
    return int(value(f"SELECT COUNT(*) FROM orders WHERE product_id = {product}"))


def end_now(product):
    value(f"UPDATE products SET ends_at = {NOW} - INTERVAL 1 SECOND WHERE id = {product}")


load_sample_data()
ann, bob = Client(), Client()
(ann_id, ann.token), (bob_id, bob.token) = bidders(2)
first, second, third = auctions(3, 3600)

# --- RabbitMQ is gone: bidding and closing go on, the messages arrive later ---
accepted("a bid before anything breaks", bid(ann, first, 200_000))
compose("stop", "rabbitmq")
accepted("a bid without RabbitMQ", bid(bob, first, 300_000))
end_now(first)
eventually("an auction closes without RabbitMQ", lambda: orders(first) == 1)
check("no mail yet", not mails("load1@example.com"))
compose("up", "--detach", "--wait", "rabbitmq")
eventually("the winner's mail arrives afterwards", lambda: any("Won" in s for s in mails("load1@example.com")), 120)
eventually("so does the conversation", lambda: value(
    f"SELECT c.id FROM conversations c JOIN orders o ON o.id = c.order_id WHERE o.product_id = {first}"), 120)


def price_arrives():
    """Gateways have to connect again before they pass on prices."""
    amount = int(float(value(f"SELECT current_price FROM products WHERE id = {second}"))) + 100_000
    heard = []

    def listen():
        try:
            with urllib.request.urlopen(f"{API}/api/guest/products/{second}/live", timeout=5) as live:
                while not (line := live.readline().decode()).startswith("data:"):
                    pass
                heard.append(json.loads(line[5:]))
        except OSError:
            pass  # nothing within 5 seconds

    listener = threading.Thread(target=listen)
    listener.start()
    time.sleep(1)
    bid(ann if amount // 100_000 % 2 else bob, second, amount)
    listener.join()
    return heard


eventually("live prices are back", price_arrives, 90)

# --- Redis is gone: only the rate limit needs it ------------------------------
compose("stop", "redis")
soon_accepted("a bid without Redis", ann, second, 2_000_000)
compose("up", "--detach", "--wait", "redis")

# --- products dies while an auction ends --------------------------------------
soon_accepted("a bid before products dies", bob, second, 3_000_000)
compose("kill", "products")
end_now(second)
check("bidding fails while products is down", bid(ann, second, 4_000_000)[0] >= 400)
compose("up", "--detach", "--wait", "products")
eventually("the auction ends when it is back", lambda: orders(second) == 1)
time.sleep(5)
check("only once, for the right winner", value(
    f"SELECT GROUP_CONCAT(buyer_id) FROM orders WHERE product_id = {second}") == str(bob_id))

# --- MySQL is killed right after bids -----------------------------------------
amounts = []
for turn in range(20):
    amount = 200_000 + turn * 50_000
    person = (ann, bob)[turn % 2]
    status, answer = bid(person, third, amount)
    if status == 200:
        amounts.append(amount)
check("bids before the crash", len(amounts) == 20, amounts)
compose("kill", "mysql")
compose("up", "--detach", "--wait", "mysql")
check("every accepted bid survived", int(value(
    f"SELECT COUNT(*) FROM bids WHERE product_id = {third} AND idempotency_key IS NOT NULL")) == 20)
soon_accepted("bidding goes on", ann, third, 5_000_000)

# --- A backup is worth something only if it can be restored -------------------
SERVICES = ("gateway", "products", "user", "notification", "chat")
CHECKSUM = ("CHECKSUM TABLE users, products, bids, proxy_bids, orders, conversations, refresh_tokens, user_mfa,"
            " flyway_schema_history")


def backup(action, file):
    environment = {**os.environ, "COMPOSE_ARGS": " ".join(["--env-file", sys.argv[1], "-f", "compose.smoke.yml"])}
    return subprocess.run([DEPLOY / "backup.sh", action, file], env=environment, capture_output=True, text=True)


with tempfile.TemporaryDirectory() as folder:
    file = f"{folder}/backup.sql.gz"
    result = backup("dump", file)
    check("back up while everything runs", result.returncode == 0, result.stderr)
    check("a restore is refused while services run", backup("restore", file).returncode != 0)
    compose("stop", *SERVICES)
    result = backup("dump", file)
    check("back up", result.returncode == 0, result.stderr)
    before = value(CHECKSUM)
    value("DELETE FROM outbox_events; DELETE FROM proxy_bids; DELETE FROM bids; DROP TABLE conversations")
    result = backup("restore", file)
    check("restore", result.returncode == 0, result.stderr)
    after = value(CHECKSUM)
    check("everything is back", after == before, f"{before}\n{after}")
compose("up", "--detach", "--wait")
soon_accepted("bidding goes on after the restore", bob, third, 6_000_000)
check("and logins too", fetch(f"{API}/api/guest/categories")[0] == 200)
