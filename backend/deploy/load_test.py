"""Hundreds of people bid on a few auctions at once. Afterwards every accepted bid must be there."""
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

from stack import ENV, bidders, auctions, check, eventually, load_sample_data, value

USERS = int(os.environ.get("LOAD_USERS", "300"))
K6 = "grafana/k6:1.3.0"

load_sample_data()
people = bidders(USERS)
products = auctions(5, 3600)

with tempfile.TemporaryDirectory(dir=Path(sys.argv[1]).parent) as work:
    os.chmod(work, 0o755)
    Path(work, "load.json").write_text(json.dumps({"tokens": [token for _, token in people], "products": products}))
    result = subprocess.run(
        ["docker", "run", "--rm", "--network", f"{os.environ['COMPOSE_PROJECT_NAME']}_default",
         "--user", f"{os.getuid()}:{os.getgid()}", "-v", f"{work}:/work",
         "-v", f"{Path(__file__).parent / 'load.js'}:/load.js:ro",
         K6, "run", "--quiet", "--summary-export", "/work/summary.json", "/load.js"])
    metrics = json.loads(Path(work, "summary.json").read_text())["metrics"]
check(f"{USERS} bidders at once: no failed bid, 95% within half a second", result.returncode == 0)

accepted = int(metrics["bids_accepted"]["count"])
ids = ",".join(map(str, products))
check(f"all {accepted} accepted bids are stored", int(value(
    f"SELECT COUNT(*) FROM bids WHERE product_id IN ({ids}) AND idempotency_key IS NOT NULL")) == accepted)
wrong = value(f"""
    SELECT p.id, p.highest_bidder_id, best.bidder_id, p.current_price, best.max_amount
    FROM products p JOIN (
        SELECT *, ROW_NUMBER() OVER (PARTITION BY product_id ORDER BY max_amount DESC, placed_bid_id) AS place
        FROM proxy_bids) best ON best.product_id = p.id AND best.place = 1
    WHERE p.id IN ({ids}) AND (p.highest_bidder_id <> best.bidder_id OR p.current_price > best.max_amount)""")
check("the highest maximum leads every auction", wrong == "", wrong)
eventually("every event was sent", lambda: value("SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL") == "0")
