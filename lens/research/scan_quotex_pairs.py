#!/usr/bin/env python3
"""Collect additional Quotex OTC 1m candles from OTCFeed.

Without OTCFEED_API_KEY: public delayed short previews for each discovered Quotex OTC
symbol (never substitutes another broker).
With OTCFEED_API_KEY: up to five Quotex OTC symbols, free-plan history bounds apply.
The collector always saves per-symbol CSVs and does not pool symbols into one price series.
"""
import csv
import json
import os
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, timezone, timedelta
from pathlib import Path

BASE = "https://otcfeed.com"
OUT = Path(os.environ.get("OTC_OUT", "quotex-pair-scan"))
OUT.mkdir(parents=True, exist_ok=True)
KEY = os.environ.get("OTCFEED_API_KEY", "").strip()
REQUEST_GAP = 1.1

def api_get(path, params=None):
    url = BASE + path
    if params:
        url += "?" + urllib.parse.urlencode(params)
    headers = {"User-Agent": "QuotexLens-Research/0.2", "Accept": "application/json"}
    if KEY:
        headers["Authorization"] = "Bearer " + KEY
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as response:
        data = response.read(12 * 1024 * 1024 + 1)
        if len(data) > 12 * 1024 * 1024:
            raise RuntimeError("API response exceeded 12 MB")
        return json.loads(data.decode("utf-8"))

def main():
    report = {
        "provider": "OTCFeed independent source",
        "broker_filter": "quotex",
        "symbol_filter": "endswith _otc",
        "api_key_supplied": bool(KEY),
        "data_delay": "15 minutes" if KEY else "15 minutes; public preview is short",
        "free_plan_limits": "up to 3 days history; five symbols/day; 50 requests/day" if KEY else "public no-key preview only",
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
        # Canonicalize and order by available history. Do not include forex or any other broker.
        quotex.sort(key=lambda x: int(x.get("bars_1m") or 0), reverse=True)
        report["symbols_discovered"] = len(quotex)
        if KEY:
            chosen = quotex[:5]  # free plan allows five different symbols per day
            now = int(time.time())
            start = now - 3 * 86400
        else:
            chosen = quotex
            now = int(time.time())
            start = None

        for idx, item in enumerate(chosen):
            symbol = str(item.get("symbol", ""))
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
                rows = {}
                invalid = incomplete = duplicates = 0
                for c in candles:
                    try:
                        if not c.get("complete", False):
                            incomplete += 1
                            continue
                        t = int(c["time"])
                        vals = [float(c[k]) for k in ("open", "high", "low", "close")]
                        o, h, l, close = vals
                        if not all(v > 0 and v == v and abs(v) != float("inf") for v in vals):
                            invalid += 1
                            continue
                        if h < max(o, close) or l > min(o, close) or h < l:
                            invalid += 1
                            continue
                        if t in rows:
                            duplicates += 1
                        rows[t] = vals
                    except Exception:
                        invalid += 1
                ordered = sorted(rows.items())
                csv_path = OUT / (symbol + "_1m.csv")
                with csv_path.open("w", newline="", encoding="utf-8") as f:
                    writer = csv.writer(f)
                    writer.writerow(["datetime", "open", "high", "low", "close"])
                    for t, vals in ordered:
                        writer.writerow([datetime.fromtimestamp(t, timezone.utc).isoformat(),
                                         *[format(v, ".12g") for v in vals]])
                rec = {
                    "broker": "quotex", "symbol": symbol, "timeframe": "1m",
                    "api_sandbox": False,
                    "history_limited": bool(data.get("history_limited", False)),
                    "history_days": data.get("history_days"),
                    "candles_returned": len(candles),
                    "complete_valid_candles": len(ordered),
                    "incomplete": incomplete, "invalid_ohlc": invalid,
                    "duplicate_timestamps": duplicates,
                    "first_utc": datetime.fromtimestamp(ordered[0][0], timezone.utc).isoformat() if ordered else None,
                    "last_utc": datetime.fromtimestamp(ordered[-1][0], timezone.utc).isoformat() if ordered else None,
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

        report["total_complete_valid_candles"] = sum(
            x.get("complete_valid_candles", 0) for x in report["symbols"].values())
        report["total_symbols_with_data"] = sum(
            1 for x in report["symbols"].values() if x.get("complete_valid_candles", 0) > 0)
        report["note"] = (
            "Data files are separated per Quotex OTC symbol. Do not merge pairs as if they were one price stream. "
            "No Pocket Option, IQ Option, BinoDex or normal Forex candles were accepted."
        )
    except Exception as exc:
        report["fatal_error"] = str(exc)
    (OUT / "pair_scan_report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    (OUT / "README.txt").write_text(
        "OTCFeed Quotex OTC pair scan\n"
        "Every CSV is a separate 1-minute Quotex OTC symbol. Never join symbol streams.\n"
        "The source is independent, not official Quotex. Public no-key calls return only a short delayed preview.\n"
        "A free key is limited to five symbols per day and up to three days of delayed history.\n"
        "See pair_scan_report.json for all counts, gaps, rejections and source limitations.\n",
        encoding="utf-8")
    print(json.dumps({k: report.get(k) for k in (
        "api_key_supplied", "symbols_discovered", "symbols_requested",
        "total_symbols_with_data", "total_complete_valid_candles", "errors", "fatal_error"
    )}, indent=2))
    if report.get("fatal_error"):
        sys.exit(0)  # Keep the report artifact even if provider access is restricted.

if __name__ == "__main__":
    main()
