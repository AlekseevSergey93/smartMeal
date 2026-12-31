"""Smoke test for the isolated Compose project. Does not send notifications or start imports."""
import base64
import json
from pathlib import Path
import re
import subprocess
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
DASHBOARDS = ("night", "stores", "prices", "errors", "server", "images", "cover-search", "coverage")
COMPOSE = ["docker", "compose", "-p", "smartmeal-phase13-test",
           "-f", "docker-compose.yml", "-f", "docker-compose.monitoring.yml",
           "-f", "monitoring/compose.test.yml"]


def service(name, port):
    address = subprocess.check_output(COMPOSE + ["port", name, str(port)], cwd=ROOT, text=True).strip()
    assert address.startswith("127.0.0.1:")
    return "http://" + address


grafana = service("grafana", 3000)
password = (ROOT / ".secrets/grafana_password").read_bytes().strip()
auth = "Basic " + base64.b64encode(b"admin:" + password).decode()


def api(path, body=None):
    request = Request(grafana + path, json.dumps(body).encode() if body else None,
                      headers={"Content-Type": "application/json", "Authorization": auth})
    try:
        with urlopen(request, timeout=15) as result:
            return json.load(result)
    except HTTPError as error:
        if path == "/api/ds/query":
            print(error.read().decode()[:600], file=sys.stderr)
        raise


def ready():
    with urlopen(service("prometheus", 9090) + "/api/v1/targets", timeout=5) as response:
        targets = json.load(response)["data"]["activeTargets"]
    assert {t["labels"]["job"] for t in targets if t["health"] == "up"} == {"node", "smartmeal", "prometheus"}
    rules = [r for g in api("/api/prometheus/grafana/api/v1/rules")["data"]["groups"] for r in g["rules"]]
    assert len(rules) == 18 and all(r.get("health") == "ok" for r in rules), [
        (r["name"], r.get("lastError")) for r in rules if r.get("health") != "ok"]
    assert {d["uid"] for d in api("/api/search?type=dash-db")} == {"sm-" + uid for uid in DASHBOARDS}


def query(targets):
    now = int(time.time() * 1000)
    for t in targets:
        t.update(intervalMs=15000, maxDataPoints=300)
        if "rawSql" in t:
            t["rawSql"] = re.sub(r"\$\{\w+:sqlstring\}", "'*'", t["rawSql"])
    data = api("/api/ds/query", {"queries": targets, "from": str(now - 3600000), "to": str(now)})
    for result in data["results"].values():
        assert not result.get("error"), result["error"]


for attempt in range(24):
    try:
        ready()
        break
    except (AssertionError, URLError, ConnectionError):
        if attempt == 23:
            raise
        time.sleep(3)

for url in (grafana + "/api/search", service("application", 8080) + "/actuator/prometheus"):
    try:
        urlopen(url, timeout=5)
        raise AssertionError("Unexpected public endpoint " + url)
    except HTTPError as e:
        assert e.code in (401, 403, 404)

assert all(route["receiver"] != "smartmeal-telegram"
           for route in api("/api/v1/provisioning/policies")["routes"])
for uid in ("smartmeal-db", "smartmeal-prom"):
    assert api("/api/datasources/uid/" + uid + "/health")["status"] == "OK"
for uid in DASHBOARDS:
    dashboard = api("/api/dashboards/uid/sm-" + uid)["dashboard"]
    for panel in dashboard["panels"]:
        query(panel["targets"])
    print(dashboard["title"], len(dashboard["panels"]), "OK")

subprocess.run(COMPOSE + ["exec", "-T", "postgres", "psql", "-X", "-U", "smart_meal", "-d", "smart_meal",
                          "-v", "ON_ERROR_STOP=1"], cwd=ROOT, check=True, text=True, input="""
SET ROLE smartmeal_grafana;
SELECT count(*) FROM monitoring.nights;
SELECT count(*) FROM monitoring.recipe_coverage;
DO $$
BEGIN
 IF EXISTS (SELECT FROM pg_class WHERE relnamespace = 'public'::regnamespace
            AND relkind IN ('r','v') AND has_table_privilege(oid, 'SELECT,INSERT,UPDATE,DELETE'))
    OR has_table_privilege('monitoring.runs','INSERT,UPDATE,DELETE') THEN
    RAISE EXCEPTION 'Excessive database privileges';
 END IF;
END $$;
""")
print("18 rules, 3 scrape targets, private endpoints and database grants OK")
