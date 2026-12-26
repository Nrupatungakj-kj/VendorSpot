"""Prediction interface for VendorSpot AI Phase 1.

Predicts consumer demand potential with the trained Random Forest artifact and
calculates competition and opportunity indicators separately.
Designed for future Spring Boot / HTTP / batch integration.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import joblib
import pandas as pd

from generate_synthetic_data import compute_competition_and_opportunity, demand_level_from_score

MODEL_PATH = Path(__file__).parent / "artifacts" / "demand_rf_model.joblib"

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


def predict_scenario(payload: dict, model=None) -> dict:
    rf = model if model is not None else joblib.load(MODEL_PATH)
    row = {k: payload[k] for k in DEMAND_FEATURES}
    predicted_demand = float(max(0.0, min(100.0, rf.predict(pd.DataFrame([row]))[0])))
    predicted_demand = round(predicted_demand, 2)
    predicted_level = demand_level_from_score(predicted_demand)

    comp_ratio, comp_level, opp_score, opp_level = compute_competition_and_opportunity(
        vending_allowed=int(payload.get("vending_allowed", 1)),
        total_slots=int(payload.get("total_slots", 6)),
        active_vendors=int(payload.get("active_vendors", 0)),
        pending_applications=int(payload.get("pending_applications", 0)),
        available_slots=int(payload.get("available_slots", 0)),
        demand_score=predicted_demand,
    )

    return {
        "is_synthetic_model": True,
        "not_a_profit_guarantee": True,
        "zone_id": payload["zone_id"],
        "shift": payload["shift"],
        "category": payload["category"],
        "demand_score_predicted": predicted_demand,
        "demand_level_predicted": predicted_level,
        "competition_ratio": comp_ratio,
        "competition_level": comp_level,
        "available_slots": int(payload.get("available_slots", 0)),
        "opportunity_score": opp_score,
        "opportunity_level": opp_level,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Predict VendorSpot demand, competition, and opportunity.")
    parser.add_argument("--zone-id", type=int, default=5)
    parser.add_argument("--area-type", default="MARKET")
    parser.add_argument("--vending-allowed", type=int, default=1)
    parser.add_argument("--total-slots", type=int, default=6)
    parser.add_argument("--shift", default="EVENING", choices=["MORNING", "EVENING"])
    parser.add_argument("--day-of-week", default="SAT")
    parser.add_argument("--category", default="Food & beverages")
    parser.add_argument("--weather", default="CLEAR", choices=["CLEAR", "CLOUDY", "RAINY"])
    parser.add_argument("--local-event", type=int, default=0)
    parser.add_argument("--footfall-proxy", type=float, default=75.0)
    parser.add_argument("--estimated-demand-signal", type=float, default=62.0)
    parser.add_argument("--active-vendors", type=int, default=2)
    parser.add_argument("--pending-applications", type=int, default=1)
    parser.add_argument("--available-slots", type=int, default=4)
    args = parser.parse_args()

    payload = {
        "zone_id": args.zone_id,
        "area_type": args.area_type,
        "vending_allowed": args.vending_allowed,
        "total_slots": args.total_slots,
        "shift": args.shift,
        "day_of_week": args.day_of_week,
        "is_weekend": 1 if args.day_of_week in ("SAT", "SUN") else 0,
        "category": args.category,
        "weather": args.weather,
        "local_event": args.local_event,
        "footfall_proxy": args.footfall_proxy,
        "estimated_demand_signal": args.estimated_demand_signal,
        "active_vendors": args.active_vendors,
        "pending_applications": args.pending_applications,
        "available_slots": args.available_slots,
    }
    print(json.dumps(predict_scenario(payload), indent=2))


if __name__ == "__main__":
    main()
