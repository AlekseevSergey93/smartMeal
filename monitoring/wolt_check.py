"""Reconcile a Cyprus pilot night with the corresponding Wolt cards and Grafana panels."""
import argparse
import base64
import csv
from collections import Counter, defaultdict
from datetime import date, datetime, time, timedelta
from decimal import Decimal, ROUND_HALF_UP
import io
import json
from pathlib import Path
import re
import subprocess
from urllib.request import Request, urlopen
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parents[1]
CARDS = ROOT / "data/wolt-analysis/cards"
ZONE = ZoneInfo("Asia/Nicosia")
COMPOSE = ["docker", "compose", "-f", "docker-compose.yml", "-f", "docker-compose.monitoring.yml",
           "-f", "monitoring/compose.analysis.yml"]


def command(*args, stdin=None):
    return subprocess.check_output(COMPOSE + list(args), cwd=ROOT, input=stdin, text=True, timeout=90)


def query(sql, **params):
    flags = [flag for key, value in params.items() for flag in ("-v", f"{key}={value}")]
    result = command("exec", "-T", "postgres", "psql", "-Xq", "--csv", "-U", "smart_meal",
                     "-v", "ON_ERROR_STOP=1", *flags, stdin=f"BEGIN READ ONLY;\n{sql}\nCOMMIT;")
    return list(csv.DictReader(io.StringIO(result)))


def prepare(source, through):
    # Revisit discrepancies plus one known control per venue, preferring a discounted card.
    with source.open(encoding="utf-8-sig", newline="") as file:
        rows = list(csv.DictReader(file))
    cards = defaultdict(list)
    for row in rows:
        if row["comparison"] != "MATCH":
            cards[row["store"]].append(row["external_id"])
    for venue in sorted({row["store"] for row in rows}):
        matched = [r for r in rows if r["store"] == venue and r["comparison"] == "MATCH"]
        if matched:
            cards[venue].append(max(matched, key=lambda r: bool(r["promo_19"]))["external_id"])
    CARDS.mkdir(parents=True, exist_ok=True)
    (CARDS / "targets.json").write_text(json.dumps({"through": str(through), "cards": cards}, indent=2) + "\n")
    print(len(cards), "venues,", sum(map(len, cards.values())), "selected cards")


def prices(card):
    def cents(value):
        amount = Decimal(value)
        if card["grams_per_step"] is not None:
            amount *= Decimal(card["grams_per_step"]) / 1000
        return amount.quantize(1, rounding=ROUND_HALF_UP) / 100

    current = cents(card["price_per_kg"] if card["grams_per_step"] is not None else card["price"])
    regular = max(current, cents(card["original_price"] or "0"))
    promo = current if regular > current else None
    until = (card["end_date"] or "") if promo is not None else ""
    if len(until) > 10:
        until = str(datetime.fromisoformat(until.replace("Z", "+00:00")).astimezone(ZONE).date())
    balance = card["purchasable_balance"]
    available = (not card["disabled"] and card["is_wolt_plus_only"] == "false"
                 and (balance is None or Decimal(balance) > 0))
    return regular, promo, until, available


def compare_cards(night):
    targets = json.loads((CARDS / "targets.json").read_text())
    rows = query("""
        SELECT t.key AS slug, x.id, r.id AS run, ss.regular_price, ss.promo_price, ss.promo_until, ss.available
        FROM jsonb_each(:'targets'::jsonb) t CROSS JOIN LATERAL jsonb_array_elements_text(t.value) x(id)
        LEFT JOIN store s ON s.wolt_slug = t.key
        LEFT JOIN scrape_run r ON r.store_id = s.id AND r.wolt_night = :'night' AND r.status = 'SUCCESS'
        LEFT JOIN store_product_snapshot ss ON ss.run_id = r.id AND ss.external_id = x.id
        ORDER BY t.key, x.id;
        """, targets=json.dumps(targets["cards"]), night=night)
    totals = Counter()
    samples = {}
    for row in rows:
        run, item = row["run"], row["id"]
        if run and run not in samples:
            path = CARDS / f"{run}.jsonl"
            samples[run] = [json.loads(line) for line in path.read_text().splitlines()] if path.exists() else []
        copies = [c for c in samples.get(run, []) if c["id"] == item]
        selected = [c for c in copies if c["decision"] == "SELECTED"]
        if not run:
            state = "NO_SUCCESS"
        elif not samples[run]:
            state = "NO_SAMPLE"
        elif not selected and not row["regular_price"]:
            state = "FILTERED" if copies else "NOT_OBSERVED"
        elif len(selected) != 1:
            state = "CHECK_SAMPLE"
        elif not row["regular_price"]:
            state = "MISSING_IN_SNAPSHOT"
        else:
            snapshot = (Decimal(row["regular_price"]), Decimal(row["promo_price"]) if row["promo_price"] else None,
                        row["promo_until"], row["available"] == "t")
            state = "MATCH" if prices(selected[0]) == snapshot else "MISMATCH"
            if any(prices(c) != snapshot for c in copies if c["decision"] == "DUPLICATE"):
                totals["DIFFERENT_DUPLICATE"] += 1
        totals[state] += 1
        if state != "MATCH":
            print(row["slug"], item, state)
    print(night, "sample", dict(totals))


def grafana(night):
    address = command("port", "grafana", "3000").strip()
    if not re.fullmatch(r"127\.0\.0\.1:\d+", address):
        raise ValueError("Expected local Grafana")
    password = (ROOT / ".secrets/grafana_password").read_bytes().strip()
    auth = "Basic " + base64.b64encode(b"admin:" + password).decode()

    def api(path, body=None):
        req = Request(f"http://{address}/api/{path}", json.dumps(body).encode() if body else None,
                      headers={"Content-Type": "application/json", "Authorization": auth})
        with urlopen(req, timeout=15) as result:
            return json.load(result)

    start = datetime.combine(night, time.min, ZONE)
    interval = {"from": str(int(start.timestamp() * 1000)),
                "to": str(int((start + timedelta(days=1)).timestamp() * 1000) - 1)}
    planned = query("""
        SELECT s.code, q.final_status, count(r.id) AS attempts, sum(r.requests) AS requests,
               sum(r.response_bytes) AS bytes, max(r.items_found) FILTER (WHERE r.status='SUCCESS') AS products
        FROM wolt_queue q JOIN store s ON s.id=q.store_id
        LEFT JOIN scrape_run r ON (r.wolt_night,r.store_id)=(q.night,q.store_id)
        WHERE q.night=:'night' GROUP BY s.code,q.final_status;
        """, night=night)
    if not planned or any(not r["final_status"] for r in planned):
        raise ValueError("No finalized Wolt plan")

    def number(value):
        return int(value) if value else None

    expected = {r["code"]: (r["final_status"], int(r["attempts"]), number(r["requests"]),
                            number(r["bytes"]), number(r["products"])) for r in planned}

    def panel_rows(uid, prefix):
        dashboard = api("dashboards/uid/sm-" + uid)["dashboard"]
        panel, = [p for p in dashboard["panels"] if p["title"].startswith(prefix)]
        target, = panel["targets"]
        sql = target["rawSql"].replace("${trigger_type:sqlstring}", "'WOLT_NIGHT'")
        target.update(intervalMs=15000, maxDataPoints=300, rawSql=re.sub(r'\$\{\w+:sqlstring\}', "'*'", sql))
        result = api("ds/query", dict(queries=[target], **interval))["results"][target["refId"]]
        frame, = result["frames"]
        fields = [f["name"] for f in frame["schema"]["fields"]]
        return [dict(zip(fields, values)) for values in zip(*frame["data"]["values"])]

    rows = panel_rows("night", "По магазинам")
    actual = {r["Магазин"]: (r["Итог"], r["Попытки"], r["Запросы"], r["Байты"], r["Товары"]) for r in rows}
    if expected != actual or len(rows) != len(expected):
        raise ValueError(f"Grafana discrepancy: {expected.items() ^ actual.items()}")
    runs = query("""
        SELECT s.code, r.wolt_attempt, r.status, r.pages, r.items_found, r.catalog_size, r.unavailable
        FROM scrape_run r JOIN store s ON s.id=r.store_id WHERE r.wolt_night=:'night';
        """, night=night)
    expected_runs = Counter((r["code"], int(r["wolt_attempt"]), r["status"], number(r["pages"]),
                             number(r["items_found"])) for r in runs)
    actual_runs = Counter((r["Магазин"], r["Попытка"], r["Статус"], r["Страницы"], r["В снимке"])
                          for r in panel_rows("stores", "Обход"))
    expected_catalog = Counter((r["code"], number(r["catalog_size"]), number(r["unavailable"]))
                               for r in runs if r["status"] == "SUCCESS")
    actual_catalog = Counter((r["Магазин"], r["Каталог"], r["Нет в наличии"])
                             for r in panel_rows("stores", "Применённые изменения"))
    if expected_runs != actual_runs or expected_catalog != actual_catalog:
        raise ValueError("Grafana sm-stores discrepancy")
    print(night, "Grafana sm-night, sm-stores and DB agree for", len(rows), "venues")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("day", type=date.fromisoformat)
    parser.add_argument("--prepare", type=Path, help="Phase 14 CSV. Day is the last night to capture.")
    parser.add_argument("--grafana-only", action="store_true")
    args = parser.parse_args()
    if args.prepare:
        prepare(args.prepare, args.day)
    else:
        if not args.grafana_only:
            compare_cards(args.day)
        grafana(args.day)
