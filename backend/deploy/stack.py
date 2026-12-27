"""What the tests of a running stack share. Standard library only.

Started through smoke-test.sh, which sets the ports and passes the settings file.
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


def access_token(user, email, role="bidder"):
    """A login without the login, for tests that need hundreds of users."""
    def part(data):
        return base64.urlsafe_b64encode(data).rstrip(b"=").decode()

    now = int(time.time())
    signed = part(b'{"alg":"HS256"}') + "." + part(json.dumps(
        {"sub": str(user), "email": email, "role": role, "type": "access", "iat": now, "exp": now + 3600}).encode())
    return signed + "." + part(hmac.digest(ENV["JWT_SECRET"].encode(), signed.encode(), "sha256"))


def bidders(count):
    """New bidders: (id, access token)."""
    first = int(value("SELECT MAX(id) + 1 FROM users"))
    value("INSERT INTO users (id, email, password_hash, full_name, role, is_email_verified) VALUES " + ",".join(
        f"({first + n}, 'load{n}@example.com', 'x', 'Load {n}', 'bidder', 1)" for n in range(count)))
    return [(first + n, access_token(first + n, f"load{n}@example.com")) for n in range(count)]


# The services store Vietnamese time, the clock of MySQL is on UTC
NOW = "(UTC_TIMESTAMP() + INTERVAL 7 HOUR)"


def auctions(count, ends_in_seconds):
    """New auctions of the first seller, starting at 100,000 with a step of 10,000."""
    first = int(value("SELECT MAX(id) + 1 FROM products"))
    value("INSERT INTO products (id, seller_id, category_id, title, description, starting_price, current_price,"
          " step_price, starts_at, ends_at, is_auto_extend, auto_extend_seconds) SELECT n.id, (SELECT MIN(id) FROM users"
          " WHERE role = 'seller'), (SELECT MIN(id) FROM categories), 'Test', '', 100000, 100000, 10000, '2020-01-01',"
          f" {NOW} + INTERVAL {ends_in_seconds} SECOND, 0, 600 FROM (" + " UNION ALL ".join(
              f"SELECT {first + n} AS id" for n in range(count)) + ") n")
    return list(range(first, first + count))


def load_sample_data():
    """Replaces everything in the database."""
    result = sql(SAMPLE_DATA.read_text())
    check("load the sample data", result.returncode == 0, result.stderr)
