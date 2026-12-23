"""Bounded host-side pilot measurements. No Docker socket in application or monitoring containers."""
import argparse
import csv
from datetime import date, datetime, time, timedelta
import fcntl
import json
import os
import re
import subprocess
from time import sleep, monotonic

from wolt_check import ROOT, ZONE, command, query, compare_cards, grafana

OUT = ROOT / "data/wolt-analysis"
SQL = ROOT / "application/src/main/resources/db/maintenance"
COUNTERS = ("rx", "tx", "read", "write")


def size(text):
    # Docker can round the counter just below 1 GB to "1e+03MB".
    match = re.fullmatch(r"(\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)([kKMGT]?)(i?)B", text.strip())
    if not match:
        raise ValueError(f"Unknown Docker size: {text!r}")
    number, unit, binary = match.groups()
    power = "KMGT".index(unit.upper()) + 1 if unit else 0
    return round(float(number) * (1024 if binary else 1000) ** power)


def sample(path):
    raw = command("stats", "--no-stream", "--format", "json")
    if not raw.strip():
        raise ValueError("No Compose statistics")
    timestamp = datetime.now(ZONE).isoformat(timespec="seconds")
    with path.open("a", newline="") as file:
        writer = csv.writer(file)
        if file.tell() == 0:
            writer.writerow(["time", "container", "id", "cpu_pct", "memory", *COUNTERS])
        for line in raw.splitlines():
            row = json.loads(line)
            try:
                rx, tx = map(size, row["NetIO"].split("/"))
                read, write = map(size, row["BlockIO"].split("/"))
                writer.writerow([timestamp, row["Name"], row["ID"], float(row["CPUPerc"].rstrip("%")),
                                 size(row["MemUsage"].split("/")[0]), rx, tx, read, write])
            except (ValueError, KeyError, OverflowError) as error:
                print(timestamp, "skipping invalid stats for", row.get("Name"), error)


def peaks(path):
    # Counters are rounded by Docker. Ignore resets and report coverage gaps.
    stats, previous = {}, {}
    with path.open() as file:
        for row in csv.DictReader(file):
            name = row["container"]
            result = stats.setdefault(name, dict(samples=0, cpu_pct=0, memory=0, max_gap_s=0, resets=0,
                                                  **{k + "_per_s": 0 for k in COUNTERS}))
            result["samples"] += 1
            result["cpu_pct"] = max(result["cpu_pct"], float(row["cpu_pct"]))
            result["memory"] = max(result["memory"], int(row["memory"]))
            old = previous.get(name)
            previous[name] = row
            if not old:
                continue
            seconds = (datetime.fromisoformat(row["time"]) - datetime.fromisoformat(old["time"])).total_seconds()
            result["max_gap_s"] = max(result["max_gap_s"], seconds)
            if row["id"] != old["id"] or any(int(row[k]) < int(old[k]) for k in COUNTERS):
                result["resets"] += 1
            elif seconds > 0:
                for k in COUNTERS:
                    rate = (int(row[k]) - int(old[k])) / seconds
                    result[k + "_per_s"] = max(result[k + "_per_s"], round(rate))
    return stats


def storage():
    row, = query("""
        SELECT now() AT TIME ZONE 'Asia/Nicosia' AS measured_at, pg_database_size(current_database()) AS db,
               pg_total_relation_size('store_product_snapshot') AS snapshots,
               pg_total_relation_size('store_product') AS catalog, pg_total_relation_size('price_history') AS history;
        """)
    for service, path in (("grafana", "/var/lib/grafana"), ("prometheus", "/prometheus")):
        row[service] = int(command("exec", "-T", service, "du", "-sk", path).split()[0]) * 1024
    return row


def report(first, day):
    for name in ("wolt_week", "wolt_pilot", "wolt_filter_review"):
        result = command("exec", "-T", "postgres", "psql", "-X", "-U", "smart_meal",
                         "-v", "ON_ERROR_STOP=1", "-v", f"first_night={first}",
                         stdin=(SQL / f"{name}.sql").read_text())
        (OUT / f"{day}-{name}.txt").write_text(result)
    for check in (compare_cards, grafana):
        try:
            check(day)
        except Exception as error:
            print(day, check.__name__, "error", type(error).__name__)


def watch(first):
    # Eight daily checkpoints spanning seven days, plus the 00:00–06:50 windows.
    with (OUT / "watch.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        (OUT / "watch.pid").write_text(f"{os.getpid()}\n")
        print(datetime.now(ZONE), "watching", first, "through", first + timedelta(days=6), flush=True)
        try:
            sample(OUT / "baseline.csv")
            print("initial storage", storage())
        except Exception as error:
            print("initial measurement error", type(error).__name__)
        for offset in range(-1, 7):
            day = first + timedelta(days=offset)
            end = datetime.combine(day, time(9), ZONE)
            if datetime.now(ZONE) >= end:
                continue
            if offset >= 0:
                path = OUT / f"{day}-stats.csv"
                wait_until(datetime.combine(day, time.min, ZONE))
                while datetime.now(ZONE) < datetime.combine(day, time(6, 50), ZONE):
                    started = monotonic()
                    try:
                        sample(path)
                    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
                        print(datetime.now(ZONE), "sample error", type(error).__name__)
                    sleep(max(0, 15 - (monotonic() - started)))
                try:
                    (OUT / f"{day}-peaks.json").write_text(json.dumps(peaks(path), indent=2) + "\n")
                except (OSError, ValueError, KeyError) as error:
                    print(day, "peaks error", type(error).__name__)
                try:
                    report(first, day)
                except Exception as error:
                    print(day, "report error", type(error).__name__)
            wait_until(end)
            try:
                with (OUT / "storage.jsonl").open("a") as file:
                    print(json.dumps(storage()), file=file)
            except Exception as error:
                print(day, "storage error", type(error).__name__)
        print(datetime.now(ZONE), "watch finished")


def wait_until(target):
    while (remaining := (target - datetime.now(ZONE)).total_seconds()) > 0:
        sleep(min(60, remaining))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--watch", type=date.fromisoformat, help="first of seven nights in Asia/Nicosia")
    args = parser.parse_args()
    OUT.mkdir(exist_ok=True, parents=True)
    if args.watch:
        watch(args.watch)
    else:
        sample(OUT / "baseline.csv")
        print(storage())
