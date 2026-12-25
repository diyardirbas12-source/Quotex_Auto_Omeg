#!/usr/bin/env python3
"""Collect Quotex-only OTC 1m data from OTCFeed and accumulate by symbol.

No-key mode: public delayed short previews for each discovered Quotex OTC symbol.
Free-key mode: up to five symbols/day and up to three days of delayed history.
Raw price streams are NEVER merged across different symbols.
"""
import csv
import json
import math
import os
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

BASE = "https://otcfeed.com"
OUT = Path(os.environ.get("OTC_OUT", "quotex-pair-scan"))
OUT.mkdir(parents=True, exist_ok=True)
KEY = os.environ.get("OTCFEED_API_KEY", "").strip()
REQUEST_GAP = 1.1
MAX_ROWS_PER_SYMBOL = 200000
MAX_RESPONSE_BYTES = 12 * 1024 * 1024

def api_get(path, params=None):
    url = BASE + path
    if params:
        url += "?" + urllib.parse.urlencode(params)
    headers = {"User-Agent": "QuotexLens-Research/0.3", "Accept": "application/json"}
    if KEY:
        headers["Authorization"] = "Bearer " + KEY
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=40) as response:
        payload = response.read(MAX_RESPONSE_BYTES + 1)
        if len(payload) > MAX_RESPONSE_BYTES:
            raise RuntimeError("API response exceeded 12 MB")
        return json.loads(payload.decode("utf-8"))

def valid_ohlc(c):
    try:
        o, h, l, close = (float(c[k]) for k in ("open", "high", "low", "close"))
        if not all(math.isfinite(v) and v > 0 for v in (o, h, l, close)):
            return None
        if h < max(o, close) or l > min(o, close) or h < l:
            return None
        return [o, h, l, close]
    except Exception:
        return None

def read_old_archive(path):
    archive = {}
    if not path.is_file():
        return archive
    with path.open("r", newline="", encoding="utf-8") as source:
        for row in csv.DictReader(source):
            try:
                dt = datetime.fromisoformat(row["datetime"].replace("Z", "+00:00"))
                stamp = int(dt.timestamp())
                vals = [float(row[k]) for k in ("open", "high", "low", "close")]
                if all(math.isfinite(v) and v > 0 for v in vals):
                    o, h, l, close = vals
                    if h >= max(o, close) and l <= min(o, close) and h >= l:
                        archive[stamp] = vals
            except Exception:
                continue
    return archive

def write_archive(path, archive):
    if len(archive) > MAX_ROWS_PER_SYMBOL:
        for stamp in sorted(archive)[:len(archive) - MAX_ROWS_PER_SYMBOL]:
            del archive[stamp]
    temp = path.with_suffix(path.suffix + ".part")
    with temp.open("w", newline="", encoding="utf-8") as target:
        writer = csv.writer(target)
        writer.writerow(["datetime", "open", "high", "low", "close"])
        for stamp in sorted(archive):
            writer.writerow([
                datetime.fromtimestamp(stamp, timezone.utc).isoformat(),
                *[format(v, ".12g") for v in archive[stamp]]
            ])
    temp.replace(path)

def main():
    report = {
        "provider": "OTCFeed independent source",
        "broker_filter": "quotex",
        "symbol_filter": "endswith _otc",
        "api_key_supplied": bool(KEY),
        "data_delay": "15 minutes",
        "free_plan_limits": "up to 3 days history; five symbols/day; 50 requests/day" if KEY
                            else "public no-key preview only; short delayed sample",
        "symbols_discovered": 0,
        "symbols_requested": [],
        "symbols": {},
        "errors": []
    }
    try:
        manifest = api_get("/v1/symbols")
        if not manifest.get("ok") or not isinstance(manifest.get("symbols"), list):
            raise RuntimeError("Symbol manifest did not return an OK symbols list")
        all_symbols = manifest["symbols"]
        quotex = [x for x in all_symbols
                  if str(x.get("broker", "")).lower() == "quotex"
                  and str(x.get("symbol", "")).lower().endswith("_otc")]
        quotex.sort(key=lambda x: int(x.get("bars_1m") or 0), reverse=True)
        report["symbols_discovered"] = len(quotex)
        now = int(time.time())
        if KEY:
            chosen = quotex[:5]
            start = now - 3 * 86400
        else:
            chosen = quotex
            start = None

        for idx, item in enumerate(chosen):
            symbol = str(item.get("symbol", "")).strip()
            report["symbols_requested"].append(symbol)
            try:
                params = {"symbol": symbol, "broker": "quotex", "tf": "1m", "limit": 5000}
                if KEY:
                    params.update({"from": start, "to": now})
                data = api_get("/v1/candles", params)
                if not data.get("ok"):
                    raise RuntimeError(data.get("error", data.get("code", "API returned ok=false")))
                returned_symbol = data.get("symbol", symbol)
                returned_broker = str(data.get("broker", "quotex")).lower()
                if returned_symbol != symbol or returned_broker != "quotex":
                    raise RuntimeError("Provider returned a symbol/broker mismatch")
                if data.get("sandbox") is True:
                    raise RuntimeError("Sandbox data is not part of this real-feed scan")
                candles = data.get("candles")
                if not isinstance(candles, list):
                    raise RuntimeError("No candles array")

                current = {}
                invalid = incomplete = duplicates = 0
                for c in candles:
                    try:
                        if not c.get("complete", False):
                            incomplete += 1
                            continue
                        stamp = int(c["time"])
                        values = valid_ohlc(c)
                        if values is None:
                            invalid += 1
                            continue
                        if stamp in current:
                            duplicates += 1
                        current[stamp] = values
                    except Exception:
                        invalid += 1

                csv_path = OUT / (symbol + "_1m.csv")
                accumulated = read_old_archive(csv_path)
                old_stamps = set(accumulated)
                for stamp, values in current.items():
                    accumulated[stamp] = values
                new_stamps = len(set(current) - old_stamps)
                write_archive(csv_path, accumulated)
                all_times = sorted(accumulated)
                rec = {
                    "broker": "quotex", "symbol": symbol, "timeframe": "1m",
                    "api_sandbox": False,
                    "history_limited": bool(data.get("history_limited", False)),
                    "history_days": data.get("history_days"),
                    "candles_returned": len(candles),
                    "complete_valid_candles_this_fetch": len(current),
                    "new_candles_added": new_stamps,
                    "accumulated_unique_candles": len(all_times),
                    "incomplete": incomplete, "invalid_ohlc": invalid,
                    "duplicate_timestamps": duplicates,
                    "first_utc": datetime.fromtimestamp(all_times[0], timezone.utc).isoformat() if all_times else None,
                    "last_utc": datetime.fromtimestamp(all_times[-1], timezone.utc).isoformat() if all_times else None,
                    "csv": csv_path.name,
                    "provider_bars_1m": item.get("bars_1m"),
                    "provider_first": item.get("first"),
                    "provider_last": item.get("last"),
                    "data_mode": "free-key delayed history" if KEY else "public no-key preview"
                }
                report["symbols"][symbol] = rec
            except Exception as exc:
                report["errors"].append({"symbol": symbol, "error": str(exc)})
            if idx + 1 < len(chosen):
                time.sleep(REQUEST_GAP)

        report["total_complete_valid_candles_this_fetch"] = sum(
            x.get("complete_valid_candles_this_fetch", 0) for x in report["symbols"].values())
        report["total_new_candles_added"] = sum(
            x.get("new_candles_added", 0) for x in report["symbols"].values())
        report["total_accumulated_unique_candles"] = sum(
            x.get("accumulated_unique_candles", 0) for x in report["symbols"].values())
        report["total_symbols_with_data"] = sum(
            1 for x in report["symbols"].values() if x.get("accumulated_unique_candles", 0) > 0)
        report["note"] = (
            "Each symbol archive is accumulated independently by UTC minute. "
            "Never join raw streams across assets. Provider is independent, not official Quotex. "
            "No Pocket Option, IQ Option, BinoDex or normal Forex candles were accepted."
        )
    except Exception as exc:
        report["fatal_error"] = str(exc)

    (OUT / "pair_scan_report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    (OUT / "README.txt").write_text(
        "OTCFeed Quotex OTC pair scan and cumulative sample cache\n"
        "Every CSV is a separate 1-minute Quotex OTC symbol, accumulated by timestamp across runs.\n"
        "No streams are combined across different symbols.\n"
        "The source is independent, not official Quotex. Public no-key calls return a short delayed preview.\n"
        "A free key is limited to five symbols/day and up to three days of delayed history.\n"
        "See pair_scan_report.json for counts, archive sizes, gaps, rejections and source limitations.\n",
        encoding="utf-8")
    print(json.dumps({k: report.get(k) for k in (
        "api_key_supplied", "symbols_discovered", "symbols_requested",
        "total_symbols_with_data", "total_complete_valid_candles_this_fetch",
        "total_new_candles_added", "total_accumulated_unique_candles", "errors", "fatal_error"
    )}, indent=2))
    if report.get("fatal_error"):
        sys.exit(0)  # Keep the report artifact even if provider access is restricted.

if __name__ == "__main__":
    main()
