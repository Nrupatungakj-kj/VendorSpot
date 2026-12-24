"""Reproducible Prediction Exporter for VendorSpot (Stage AI-2a).

Loads the trained synthetic Random Forest demand pipeline and exports:
  1. artifacts/slot_demand_export.json       (10 zone+shift aggregate records)
  2. artifacts/category_demand_export.json   (category-specific predictions)

IMPORTANT:
  - Does NOT connect to MySQL or execute SQL.
  - Does NOT fabricate live vendor/permit/competition counts.
  - All outputs are SYNTHETIC model estimates, not measured Bengaluru demand.
"""

from __future__ import annotations

import json
import math
import os
import tempfile
from datetime import datetime, timezone
from pathlib import Path

import joblib
import pandas as pd

from generate_synthetic_data import DAYS, SHIFTS, ZONES, clamp, demand_level_from_score

BASE_DIR = Path(__file__).parent
DEFAULT_MODEL_PATH = BASE_DIR / "artifacts" / "demand_rf_model.joblib"
DEFAULT_SLOT_EXPORT_PATH = BASE_DIR / "artifacts" / "slot_demand_export.json"
DEFAULT_CATEGORY_EXPORT_PATH = BASE_DIR / "artifacts" / "category_demand_export.json"

MODEL_VERSION = "rf-synth-v1"

DEMAND_FEATURES = [
    "zone_id",
    "area_type",
    "shift",
    "day_of_week",
    "category",
    "weather",
    "is_weekend",
    "local_event",
    "footfall_proxy",
    "estimated_demand_signal",
]

WEATHER_WEIGHTS = {
    "CLEAR": 0.55,
    "CLOUDY": 0.25,
    "RAINY": 0.20,
}

WEEKDAY_DAYS = ["MON", "TUE", "WED", "THU", "FRI"]
WEEKEND_DAYS = ["SAT", "SUN"]
WEEKDAY_TOTAL_WEIGHT = 5.0 / 7.0
WEEKEND_TOTAL_WEIGHT = 2.0 / 7.0

# Verified zone metadata & allowed categories matching svp_test (read-only reference)
ZONE_METADATA = {
    1: {
        "zone_name": "Market Road",
        "allowed_categories": ["Clothing", "Flowers", "Food & beverages", "Fruits & vegetables"],
    },
    2: {
        "zone_name": "Bus Stand",
        "allowed_categories": ["Food & beverages", "Fruits & vegetables"],
    },
    3: {
        "zone_name": "Lake View Park",
        "allowed_categories": ["Flowers", "Food & beverages"],
    },
    4: {
        "zone_name": "School Gate",
        "allowed_categories": [],
    },
    5: {
        "zone_name": "Jayanagar 4th Block",
        "allowed_categories": ["Clothing", "Flowers", "Food & beverages", "Fruits & vegetables"],
    },
    6: {
        "zone_name": "Gandhi Bazaar",
        "allowed_categories": ["Flowers", "Food & beverages", "Fruits & vegetables"],
    },
}


def day_weight(day: str) -> float:
    if day in WEEKDAY_DAYS:
        return WEEKDAY_TOTAL_WEIGHT / len(WEEKDAY_DAYS)
    if day in WEEKEND_DAYS:
        return WEEKEND_TOTAL_WEIGHT / len(WEEKEND_DAYS)
    raise ValueError(f"Unsupported day_of_week: {day}")


def load_model(model_path: Path = DEFAULT_MODEL_PATH):
    path = Path(model_path)
    if not path.exists():
        raise FileNotFoundError(f"Trained model artifact not found: {path}")
    try:
        model = joblib.load(path)
    except Exception as ex:
        raise RuntimeError(f"Failed to load model artifact from {path}: {ex}") from ex
    if not hasattr(model, "predict"):
        raise ValueError("Loaded artifact does not expose a predict() method.")
    return model


def build_feature_row(zone: dict, shift: str, category: str, day: str, weather: str) -> dict:
    is_weekend = 1 if day in WEEKEND_DAYS else 0
    footfall_shift = 8.0 if shift == "EVENING" else -3.0
    footfall_weekend = 10.0 if is_weekend else 0.0
    footfall_weather = -18.0 if weather == "RAINY" else (2.0 if weather == "CLEAR" else -2.0)
    footfall_proxy = round(
        clamp(zone["footfall_base"] + footfall_shift + footfall_weekend + footfall_weather, 5.0, 100.0),
        2,
    )
    estimated_demand_signal = round(
        clamp(0.45 * footfall_proxy + (6.0 if is_weekend else 0.0), 0.0, 100.0),
        2,
    )
    return {
        "zone_id": int(zone["zone_id"]),
        "area_type": str(zone["area_type"]),
        "shift": str(shift),
        "day_of_week": str(day),
        "category": str(category),
        "weather": str(weather),
        "is_weekend": int(is_weekend),
        "local_event": 0,
        "footfall_proxy": float(footfall_proxy),
        "estimated_demand_signal": float(estimated_demand_signal),
    }


def validate_score(score: float, context: str) -> float:
    if isinstance(score, bool) or not isinstance(score, (int, float)):
        raise ValueError(f"Non-numeric prediction for {context}: {score!r}")
    val = float(score)
    if not math.isfinite(val):
        raise ValueError(f"Non-finite prediction for {context}: {val!r}")
    if val < 0.0 or val > 100.0:
        raise ValueError(f"Out-of-range prediction [0, 100] for {context}: {val}")
    return val


def validate_exports(slot_export: dict, category_export: dict, permitted_zones: list[dict]) -> None:
    if not slot_export.get("is_synthetic_model") or not category_export.get("is_synthetic_model"):
        raise ValueError("Missing is_synthetic_model=true metadata.")
    for key in ("model_version", "generated_at", "scored_on", "aggregation_method", "assumptions", "zones"):
        if key not in slot_export:
            raise ValueError(f"Missing required slot_demand_export key: {key}")
    for key in ("model_version", "generated_at", "assumptions", "predictions"):
        if key not in category_export:
            raise ValueError(f"Missing required category_demand_export key: {key}")

    expected_zone_ids = {z["zone_id"] for z in permitted_zones}
    if 4 in expected_zone_ids:
        raise ValueError("Restricted Zone 4 must never be included in exports.")

    seen_zone_shifts: set[tuple[int, str]] = set()
    for z in slot_export["zones"]:
        zid = z["zone_id"]
        if zid == 4 or not z.get("vending_allowed"):
            raise ValueError(f"Restricted zone {zid} found in slot_demand_export.")
        if zid not in expected_zone_ids:
            raise ValueError(f"Unexpected zone_id {zid} in slot_demand_export.")
        allowed = set(ZONE_METADATA[zid]["allowed_categories"])
        if set(z["allowed_categories"]) != allowed:
            raise ValueError(f"Zone {zid} allowed_categories mismatch.")
        for sh in z["shifts"]:
            pair = (zid, sh["shift"])
            if pair in seen_zone_shifts:
                raise ValueError(f"Duplicate aggregate record for {pair}.")
            seen_zone_shifts.add(pair)
            score = validate_score(sh["demand_score"], f"zone={zid}, shift={sh['shift']}")
            if sh["demand_level"] != demand_level_from_score(score):
                raise ValueError(f"Demand level mismatch for {pair}: {sh['demand_level']} vs {score}")

    if len(seen_zone_shifts) != len(expected_zone_ids) * len(SHIFTS):
        raise ValueError(f"Expected {len(expected_zone_ids) * len(SHIFTS)} aggregate records, got {len(seen_zone_shifts)}.")

    seen_cat_keys: set[tuple[int, str, str]] = set()
    for p in category_export["predictions"]:
        zid = p["zone_id"]
        if zid == 4:
            raise ValueError("Restricted Zone 4 found in category_demand_export.")
        if zid not in expected_zone_ids:
            raise ValueError(f"Unexpected zone_id {zid} in category_demand_export.")
        if p["category"] not in ZONE_METADATA[zid]["allowed_categories"]:
            raise ValueError(f"Disallowed category '{p['category']}' for zone {zid}.")
        key = (zid, p["shift"], p["category"])
        if key in seen_cat_keys:
            raise ValueError(f"Duplicate category prediction for {key}.")
        seen_cat_keys.add(key)
        score = validate_score(p["demand_score"], f"zone={zid}, shift={p['shift']}, cat={p['category']}")
        if p["demand_level"] != demand_level_from_score(score):
            raise ValueError(f"Demand level mismatch for {key}: {p['demand_level']} vs {score}")

    # Verify JSON serializability
    json.dumps(slot_export)
    json.dumps(category_export)


def atomic_write_json(target_path: Path, payload: dict) -> None:
    target_path.parent.mkdir(parents=True, exist_ok=True)
    serialized = json.dumps(payload, indent=2)
    fd, tmp_name = tempfile.mkstemp(prefix=target_path.stem + "_", suffix=".tmp", dir=str(target_path.parent))
    tmp_path = Path(tmp_name)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(serialized)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp_path, target_path)
    except Exception:
        if tmp_path.exists():
            tmp_path.unlink(missing_ok=True)
        raise


def generate_exports(model, now_utc: datetime | None = None, zones: list[dict] | None = None) -> tuple[dict, dict]:
    ts = now_utc or datetime.now(timezone.utc)
    generated_at = ts.strftime("%Y-%m-%dT%H:%M:%SZ")
    scored_on = ts.strftime("%Y-%m-%d")
    zone_list = zones if zones is not None else ZONES
    permitted_zones = [z for z in zone_list if z.get("vending_allowed") == 1]

    assumptions = {
        "weather_weights": WEATHER_WEIGHTS,
        "weekday_days": WEEKDAY_DAYS,
        "weekend_days": WEEKEND_DAYS,
        "weekday_total_weight": round(WEEKDAY_TOTAL_WEIGHT, 6),
        "weekend_total_weight": round(WEEKEND_TOTAL_WEIGHT, 6),
        "day_weight_each": round(1.0 / 7.0, 6),
        "local_event": 0,
        "category_weighting": "equal_within_zone_allowed_categories",
        "disclaimer": (
            "Synthetic demonstration model outputs only. Not measured Bengaluru footfall, "
            "customer demand, or sales. Competition and opportunity are intentionally omitted "
            "and must be calculated live from database occupancy."
        ),
    }

    zone_entries: list[dict] = []
    category_predictions: list[dict] = []

    for zone in permitted_zones:
        zid = zone["zone_id"]
        meta = ZONE_METADATA[zid]
        allowed_cats = list(meta["allowed_categories"])
        shift_entries: list[dict] = []

        for shift in SHIFTS:
            cat_scores: list[float] = []
            for category in allowed_cats:
                rows = []
                weights = []
                for day in DAYS:
                    dw = day_weight(day)
                    for weather, ww in WEATHER_WEIGHTS.items():
                        rows.append(build_feature_row(zone, shift, category, day, weather))
                        weights.append(dw * ww)

                df = pd.DataFrame(rows, columns=DEMAND_FEATURES)
                preds = model.predict(df)
                if len(preds) != len(weights):
                    raise ValueError(f"Prediction length mismatch for zone={zid}, shift={shift}, category={category}.")

                weighted_sum = 0.0
                weight_total = 0.0
                for raw_pred, w in zip(preds, weights):
                    val = validate_score(raw_pred, f"zone={zid}, shift={shift}, cat={category}")
                    weighted_sum += val * w
                    weight_total += w

                cat_score = round(weighted_sum / weight_total, 2)
                cat_score = validate_score(cat_score, f"agg zone={zid}, shift={shift}, cat={category}")
                cat_scores.append(cat_score)
                category_predictions.append(
                    {
                        "zone_id": zid,
                        "zone_name": meta["zone_name"],
                        "shift": shift,
                        "category": category,
                        "demand_score": cat_score,
                        "demand_level": demand_level_from_score(cat_score),
                    }
                )

            zone_shift_score = round(sum(cat_scores) / len(cat_scores), 2)
            zone_shift_score = validate_score(zone_shift_score, f"zone={zid}, shift={shift}")
            shift_entries.append(
                {
                    "shift": shift,
                    "demand_score": zone_shift_score,
                    "demand_level": demand_level_from_score(zone_shift_score),
                }
            )

        zone_entries.append(
            {
                "zone_id": zid,
                "zone_name": meta["zone_name"],
                "area_type": zone["area_type"],
                "vending_allowed": True,
                "allowed_categories": allowed_cats,
                "shifts": shift_entries,
            }
        )

    slot_export = {
        "is_synthetic_model": True,
        "model_version": MODEL_VERSION,
        "generated_at": generated_at,
        "scored_on": scored_on,
        "aggregation_method": (
            "Weighted mean over MON-SUN (weekday group 5/7, weekend group 2/7; 1/7 per day) "
            "and weather (CLEAR 0.55, CLOUDY 0.25, RAINY 0.20) with local_event=0, "
            "then equal-weighted mean across each zone's allowed categories."
        ),
        "assumptions": assumptions,
        "zones": zone_entries,
    }

    category_export = {
        "is_synthetic_model": True,
        "model_version": MODEL_VERSION,
        "generated_at": generated_at,
        "assumptions": assumptions,
        "predictions": category_predictions,
    }

    validate_exports(slot_export, category_export, permitted_zones)
    return slot_export, category_export


def export_to_files(
    model_path: Path = DEFAULT_MODEL_PATH,
    slot_output_path: Path = DEFAULT_SLOT_EXPORT_PATH,
    category_output_path: Path = DEFAULT_CATEGORY_EXPORT_PATH,
) -> tuple[dict, dict]:
    model = load_model(model_path)
    slot_export, category_export = generate_exports(model)
    atomic_write_json(slot_output_path, slot_export)
    atomic_write_json(category_output_path, category_export)
    return slot_export, category_export


if __name__ == "__main__":
    slot_exp, cat_exp = export_to_files()
    agg_count = sum(len(z["shifts"]) for z in slot_exp["zones"])
    print(f"Exported {agg_count} zone/shift aggregates -> {DEFAULT_SLOT_EXPORT_PATH}")
    print(f"Exported {len(cat_exp['predictions'])} category predictions -> {DEFAULT_CATEGORY_EXPORT_PATH}")
