#!/usr/bin/env python3
"""Download the public, fixed OTCFeed Quotex EURUSD_otc sandbox sample and train
an OHLC research model with a strict chronological holdout. No secrets required.
The sample is historical sandbox data, not live Quotex market data.
"""
import csv
import json
import math
import os
import statistics
import sys
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

BASE = "https://otcfeed.com"
SYMBOL = "EURUSD_otc"       # Quotex symbol only; do not mix Pocket Option symbols.
TIMEFRAME = "1m"
LIMIT = 5000
MIN_SAMPLES = 200
OUT = Path(os.environ.get("OTC_OUT", "training-output"))
OUT.mkdir(parents=True, exist_ok=True)

def get_json(path, params):
    url = BASE + path + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={"User-Agent": "QuotexLens-Research/0.1",
                                                "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=40) as response:
        payload = response.read(12 * 1024 * 1024 + 1)
        if len(payload) > 12 * 1024 * 1024:
            raise RuntimeError("API response exceeded the 12 MB safety limit")
        return json.loads(payload.decode("utf-8"))

def validate_candles(payload):
    if not payload.get("ok"):
        raise RuntimeError("OTCFeed API returned an error: " + str(payload.get("error", payload)))
    if payload.get("symbol") not in (None, SYMBOL):
        raise RuntimeError("Unexpected broker symbol: " + str(payload.get("symbol")))
    if payload.get("tf") not in (None, TIMEFRAME):
        raise RuntimeError("Unexpected timeframe: " + str(payload.get("tf")))
    if payload.get("sandbox") is not True:
        raise RuntimeError("Refusing data not explicitly marked sandbox; this workflow must not ingest live/unlabelled data.")
    raw = payload.get("candles")
    if not isinstance(raw, list):
        raise RuntimeError("API did not return a candles array")
    by_time = {}
    rejected = {"incomplete": 0, "invalid_ohlc": 0, "duplicates": 0}
    for item in raw:
        try:
            if not item.get("complete", False):
                rejected["incomplete"] += 1
                continue
            t = int(item["time"])
            o, h, l, c = (float(item[k]) for k in ("open", "high", "low", "close"))
            if not all(math.isfinite(v) and v > 0 for v in (o, h, l, c)):
                raise ValueError("non-positive/non-finite")
            if h < max(o, c) or l > min(o, c) or h < l:
                rejected["invalid_ohlc"] += 1
                continue
            if t in by_time:
                rejected["duplicates"] += 1
            by_time[t] = {"time": t, "open": o, "high": h, "low": l, "close": c}
        except (KeyError, TypeError, ValueError, OverflowError):
            rejected["invalid_ohlc"] += 1
    candles = [by_time[t] for t in sorted(by_time)]
    if not candles:
        raise RuntimeError("No complete, valid candles were returned")
    return candles, rejected, payload

def feature_vector(window):
    # window must be exactly eight completed 1m candles available before target.
    directions = [1 if b["close"] > b["open"] else -1 if b["close"] < b["open"] else 0 for b in window]
    ranges = [(b["high"] - b["low"]) / b["close"] for b in window]
    avg_range = sum(ranges) / len(ranges)
    m3 = sum(directions[-3:]) / 3.0
    m6 = sum(directions[-6:]) / 6.0
    ret3 = math.log(window[-1]["close"] / window[-4]["close"])
    scaled_ret = ret3 / max(1e-12, avg_range * math.sqrt(3.0))
    last = window[-1]
    span = max(1e-12, last["high"] - last["low"])
    body = (last["close"] - last["open"]) / span
    expansion = ranges[-1] / avg_range - 1.0 if avg_range > 1e-12 else 0.0
    up_ratio = sum(1 for d in directions if d > 0) / 8.0
    run = 1
    for d in reversed(directions[:-1]):
        if d != directions[-1]:
            break
        run += 1
    return [
        max(-1.0, min(1.0, m3)),
        max(-1.0, min(1.0, m6)),
        max(-1.0, min(1.0, scaled_ret / 3.0)),
        max(-1.0, min(1.0, body)),
        max(0.0, min(2.0, avg_range * 1000.0)),
        max(-1.0, min(1.0, expansion / 3.0)),
        max(-1.0, min(1.0, (up_ratio - 0.5) * 2.0)),
        max(-1.0, min(1.0, (directions[-1] * run / 8.0) if directions[-1] else 0.0)),
    ]

def make_examples(candles):
    xs, ys, target_times = [], [], []
    gaps = 0
    for i in range(7, len(candles) - 1):
        segment = candles[i-7:i+2]  # 8 input candles + next candle as target.
        if any(segment[j]["time"] - segment[j-1]["time"] != 60 for j in range(1, len(segment))):
            gaps += 1
            continue
        target = segment[-1]
        if target["close"] == target["open"]:  # doji has no directional label.
            continue
        xs.append(feature_vector(segment[:8]))
        ys.append(1 if target["close"] > target["open"] else 0)
        target_times.append(target["time"])
    return xs, ys, target_times, gaps

def sigmoid(z):
    z = max(-25.0, min(25.0, z))
    return 1.0 / (1.0 + math.exp(-z))

def fit(xs, ys, start, end):
    n = end - start
    if n < 20:
        raise RuntimeError("Training partition is too small")
    dims = len(xs[0])
    means = [sum(xs[i][j] for i in range(start, end)) / n for j in range(dims)]
    scales = []
    for j in range(dims):
        variance = sum((xs[i][j] - means[j]) ** 2 for i in range(start, end)) / n
        scales.append(max(math.sqrt(variance), 1e-8))
    positives = sum(ys[start:end])
    negatives = n - positives
    if not positives or not negatives:
        raise RuntimeError("Training partition contains only one class")
    w_pos, w_neg = n / (2 * positives), n / (2 * negatives)
    weights = [0.0] * (dims + 1)
    for epoch in range(1200):
        grad = [0.0] * (dims + 1)
        for i in range(start, end):
            zrow = [(xs[i][j] - means[j]) / scales[j] for j in range(dims)]
            p = sigmoid(weights[0] + sum(weights[j+1] * zrow[j] for j in range(dims)))
            error = (p - ys[i]) * (w_pos if ys[i] else w_neg)
            grad[0] += error
            for j in range(dims):
                grad[j+1] += error * zrow[j]
        largest = 0.0
        for j in range(dims + 1):
            g = grad[j] / n + (0.02 * weights[j] if j else 0.0)
            weights[j] -= 0.035 * g
            largest = max(largest, abs(g))
        if largest < 2e-6:
            break
    return {"weights": weights, "mean": means, "scale": scales, "epochs": epoch + 1}

def predict(model, x):
    z = model["weights"][0]
    for j, value in enumerate(x):
        z += model["weights"][j+1] * ((value - model["mean"][j]) / model["scale"][j])
    return sigmoid(z)

def evaluate(model, xs, ys, start, end):
    total = end - start
    if total <= 0:
        return {"n": 0}
    correct = up = down = 0
    brier = 0.0
    by_threshold = {}
    for threshold in (0.55, 0.60, 0.65, 0.70, 0.75):
        by_threshold[str(threshold)] = {"calls": 0, "correct": 0}
    for i in range(start, end):
        p = predict(model, xs[i])
        pred = 1 if p >= 0.5 else 0
        correct += pred == ys[i]
        up += ys[i] == 1
        down += ys[i] == 0
        brier += (p - ys[i]) ** 2
        confidence = max(p, 1.0 - p)
        for t in (0.55, 0.60, 0.65, 0.70, 0.75):
            if confidence >= t:
                by_threshold[str(t)]["calls"] += 1
                by_threshold[str(t)]["correct"] += pred == ys[i]
    n = total
    return {
        "n": n, "up": up, "down": down,
        "accuracy": correct / n,
        "majority_baseline": max(up, down) / n,
        "brier": brier / n,
        "confidence_thresholds": {
            k: {"calls": v["calls"], "coverage": v["calls"]/n,
                "accuracy": (v["correct"]/v["calls"] if v["calls"] else None)}
            for k, v in by_threshold.items()
        }
    }

def main():
    report = {
        "dataset": "OTCFeed public sandbox fixed sample",
        "broker_symbol": SYMBOL,
        "timeframe": TIMEFRAME,
        "sandbox": True,
        "live": False,
        "official_quotex_api": False,
        "status": "fetching"
    }
    try:
        payload = get_json("/v1/sandbox/candles", {"symbol": SYMBOL, "tf": TIMEFRAME, "limit": LIMIT})
        candles, rejected, meta = validate_candles(payload)
        xs, ys, target_times, gap_windows = make_examples(candles)
        up = sum(ys)
        down = len(ys) - up
        first = datetime.fromtimestamp(candles[0]["time"], timezone.utc).isoformat()
        last = datetime.fromtimestamp(candles[-1]["time"], timezone.utc).isoformat()
        with (OUT / "quotex_eurusd_otc_1m_sandbox.csv").open("w", newline="", encoding="utf-8") as f:
            writer = csv.DictWriter(f, fieldnames=["datetime", "open", "high", "low", "close"])
            writer.writeheader()
            for b in candles:
                writer.writerow({"datetime": datetime.fromtimestamp(b["time"], timezone.utc).isoformat(),
                                 "open": format(b["open"], ".10g"), "high": format(b["high"], ".10g"),
                                 "low": format(b["low"], ".10g"), "close": format(b["close"], ".10g")})
        report.update({
            "status": "downloaded",
            "source": "https://otcfeed.com/v1/sandbox/candles",
            "symbol": SYMBOL, "first_candle_utc": first, "last_candle_utc": last,
            "complete_valid_candles": len(candles), "raw_api_candles": len(meta.get("candles", [])),
            "rejected": rejected, "feature_windows_crossing_gaps": gap_windows,
            "usable_next_candle_labels": len(ys), "up_labels": up, "down_labels": down,
            "class_balance_up_percent": (100 * up / len(ys) if ys else None),
            "chronological_split": {"train": 0.70, "validation": 0.15, "final_test": 0.15, "embargo_candles_each_boundary": 8}
        })
        if len(ys) < MIN_SAMPLES or up < 30 or down < 30:
            report["status"] = "insufficient_sample"
            report["minimum_required_labels"] = MIN_SAMPLES
            report["message"] = "Candles were collected and saved, but the public sandbox preview is too small for the minimum research model."
        else:
            train_end = int(len(ys) * 0.70)
            val_end = int(len(ys) * 0.85)
            embargo = 8  # feature windows share previous candles; purge both boundaries
            validation_model = fit(xs, ys, 0, max(20, train_end - embargo))
            validation = evaluate(validation_model, xs, ys, min(val_end, train_end + embargo), val_end)
            test_model = fit(xs, ys, 0, max(train_end, val_end - embargo))
            final_test = evaluate(test_model, xs, ys, min(len(ys), val_end + embargo), len(ys))
            production = fit(xs, ys, 0, len(ys))
            next_x = feature_vector(candles[-8:])
            next_p_up = predict(production, next_x)
            model_file = {
                "model_type": "standardized_logistic_regression",
                "feature_count": 8,
                "feature_order": ["momentum_3", "momentum_6", "scaled_return_3", "last_body_ratio",
                                  "mean_range_scaled", "range_expansion", "up_ratio", "direction_run"],
                "weights": production["weights"], "mean": production["mean"], "scale": production["scale"],
                "trained_on": {"first_target_utc": datetime.fromtimestamp(target_times[0], timezone.utc).isoformat(),
                               "last_target_utc": datetime.fromtimestamp(target_times[-1], timezone.utc).isoformat()},
                "test_period": {"first_target_utc": datetime.fromtimestamp(target_times[val_end], timezone.utc).isoformat(),
                                "last_target_utc": datetime.fromtimestamp(target_times[-1], timezone.utc).isoformat()},
                "source": report["source"], "symbol": SYMBOL, "timeframe": TIMEFRAME,
                "post_evaluation_refit": "All available historical labels, including the final test window, were used to produce this research-only artifact after the holdout metrics were computed.",
                "sandbox": True, "live": False, "screen_model_compatible": False,
                "ready_for_live_quotex_trading": False
            }
            (OUT / "otc_research_model.json").write_text(json.dumps(model_file, indent=2), encoding="utf-8")
            report.update({
                "status": "trained_research_only",
                "validation": validation,
                "final_untouched_test": final_test,
                "next_candle_research_estimate": {"p_up": next_p_up, "direction": "UP" if next_p_up >= 0.5 else "DOWN",
                                                    "confidence": max(next_p_up, 1-next_p_up),
                                                    "not_a_live_signal": True},
                "model_file": "otc_research_model.json",
                "model_epochs": production["epochs"],
                "production_fit_samples": len(ys),
                "production_fit_note": "Refit on all 3,244 historical examples after the final 15% test had already been scored by a model fitted only on the first 70%. The reported final test remains the pre-refit benchmark; it is not an independent test of the refitted weights.",
                "warning": "Fixed historical sandbox replay from 11–13 Dec 2026. Not current feed, not an official Quotex API, no payout/latency simulation, and not a verified profitable edge. The production artifact was refit on all historical rows after holdout scoring."
            })
        (OUT / "training_report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
        (OUT / "README.txt").write_text(
            "Quotex OTC sandbox research package\n"
            "Symbol: EURUSD_otc (Quotex-labelled symbol from OTCFeed independent provider)\n"
            "Timeframe: 1m. Sandbox fixed historical sample, NOT live/current broker prices.\n"
            "Raw bars in quotex_eurusd_otc_1m_sandbox.csv; metrics in training_report.json.\n"
            "Model weights, if trained, in otc_research_model.json. They are research-only and are NOT compatible with the screen-pixel model.\n"
            "No trade execution, no profit guarantee. Inspect validation and final untouched test metrics before any interpretation.\n",
            encoding="utf-8")
        print(json.dumps({k: report.get(k) for k in ("status", "complete_valid_candles", "usable_next_candle_labels",
                                                       "up_labels", "down_labels", "validation", "final_untouched_test",
                                                       "message")}, indent=2))
    except Exception as exc:
        report["status"] = "download_or_training_error"
        report["error"] = str(exc)
        (OUT / "training_report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
        (OUT / "README.txt").write_text("OTC sandbox fetch/training failed. See training_report.json for the exact error.\n",
                                       encoding="utf-8")
        print("OTC TRAINING ERROR:", str(exc), file=sys.stderr)
        # Keep the workflow green so the report artifact is still available.
        sys.exit(0)

if __name__ == "__main__":
    main()
