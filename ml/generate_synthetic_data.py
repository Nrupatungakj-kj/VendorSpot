"""Reproducible Synthetic Market Simulator for VendorSpot (AI Phase 1).

Generates synthetic scenario records across the 6 existing Bengaluru demo zones.
IMPORTANT:
  - ALL generated data is SYNTHETIC and does NOT represent real-world
    Bengaluru footfall, customer counts, sales, or vendor behaviour.
  - Consumer demand ground truth is generated strictly from demand-side
    features and stochastic noise, INDEPENDENTLY of vendor competition.
"""

from __future__ import annotations

import csv
import math
import random
from pathlib import Path

SEED = 42
RECORDS_PER_ZONE = 400  # 6 zones * 400 = 2,400 synthetic scenarios

# Mirrors existing svp_test zone metadata (read-only reference)
ZONES = [
    {"zone_id": 1, "code": "BLR-KRM", "area_type": "MARKET", "total_slots": 10, "vending_allowed": 1, "footfall_base": 72.0},
    {"zone_id": 2, "code": "BLR-MAJ", "area_type": "BUS_STAND", "total_slots": 8, "vending_allowed": 1, "footfall_base": 82.0},
    {"zone_id": 3, "code": "BLR-BSV", "area_type": "PARK", "total_slots": 6, "vending_allowed": 1, "footfall_base": 50.0},
    {"zone_id": 4, "code": "RESTRICTED-4", "area_type": "SCHOOL", "total_slots": 4, "vending_allowed": 0, "footfall_base": 45.0},
    {"zone_id": 5, "code": "BLR-JYN", "area_type": "MARKET", "total_slots": 6, "vending_allowed": 1, "footfall_base": 68.0},
    {"zone_id": 6, "code": "BLR-GNB", "area_type": "MARKET", "total_slots": 6, "vending_allowed": 1, "footfall_base": 64.0},
]

CATEGORIES = [
    "Fruits & vegetables",
    "Flowers",
    "Food & beverages",
    "Clothing",
]

SHIFTS = ["MORNING", "EVENING"]
DAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"]
WEATHERS = ["CLEAR", "CLOUDY", "RAINY"]

# Domain-motivated synthetic priors (NOT empirical Bengaluru measurements)
AREA_CATEGORY_AFFINITY = {
    ("MARKET", "Fruits & vegetables"): 14.0,
    ("MARKET", "Flowers"): 10.0,
    ("MARKET", "Food & beverages"): 8.0,
    ("MARKET", "Clothing"): 9.0,
    ("BUS_STAND", "Food & beverages"): 16.0,
    ("BUS_STAND", "Flowers"): 5.0,
    ("BUS_STAND", "Fruits & vegetables"): 3.0,
    ("BUS_STAND", "Clothing"): 4.0,
    ("PARK", "Food & beverages"): 12.0,
    ("PARK", "Flowers"): 6.0,
    ("PARK", "Fruits & vegetables"): 2.0,
    ("PARK", "Clothing"): -2.0,
    ("SCHOOL", "Food & beverages"): 7.0,
    ("SCHOOL", "Flowers"): -4.0,
    ("SCHOOL", "Fruits & vegetables"): -3.0,
    ("SCHOOL", "Clothing"): -5.0,
}

CATEGORY_SHIFT_EFFECT = {
    ("Fruits & vegetables", "MORNING"): 9.0,
    ("Fruits & vegetables", "EVENING"): 2.0,
    ("Flowers", "MORNING"): 11.0,
    ("Flowers", "EVENING"): 3.0,
    ("Food & beverages", "MORNING"): 4.0,
    ("Food & beverages", "EVENING"): 12.0,
    ("Clothing", "MORNING"): 1.0,
    ("Clothing", "EVENING"): 9.0,
}

WEATHER_EFFECT = {"CLEAR": 5.0, "CLOUDY": 0.0, "RAINY": -16.0}


def clamp(value: float, lo: float, hi: float) -> float:
    return max(lo, min(hi, value))


def demand_level_from_score(score: float) -> str:
    if score >= 70.0:
        return "HIGH"
    if score >= 40.0:
        return "MEDIUM"
    return "LOW"


def compute_competition_and_opportunity(
    vending_allowed: int,
    total_slots: int,
    active_vendors: int,
    pending_applications: int,
    available_slots: int,
    demand_score: float,
) -> tuple[float, str, float, str]:
    """Transparent, separate competition and opportunity indicators.

    Does NOT guarantee vendor sales or profit.
    """
    if not vending_allowed or total_slots <= 0:
        return 0.0, "RESTRICTED", 0.0, "RESTRICTED"

    safe_active = max(0, active_vendors)
    safe_pending = max(0, pending_applications)
    safe_avail = max(0, min(total_slots, available_slots))

    # Weighted active + pending load normalized by slot capacity
    competition_ratio = clamp((safe_active + 0.5 * safe_pending) / total_slots, 0.0, 2.0)
    if competition_ratio >= 0.85:
        competition_level = "HIGH"
    elif competition_ratio >= 0.45:
        competition_level = "MEDIUM"
    else:
        competition_level = "LOW"

    # When zero slots are available in a permitted zone, opportunity is blocked (0.0 / LOW)
    if safe_avail <= 0:
        return round(competition_ratio, 3), competition_level, 0.0, "LOW"

    capacity_ratio = clamp(safe_avail / total_slots, 0.0, 1.0)
    # 50% demand potential, 30% low-competition headroom, 20% free slot capacity
    headroom = clamp(1.0 - competition_ratio, 0.0, 1.0) * 100.0
    opportunity_score = round(0.50 * clamp(demand_score, 0.0, 100.0) + 0.30 * headroom + 0.20 * (capacity_ratio * 100.0), 2)

    if opportunity_score >= 65.0:
        opportunity_level = "HIGH"
    elif opportunity_score >= 42.0:
        opportunity_level = "MEDIUM"
    else:
        opportunity_level = "LOW"

    return round(competition_ratio, 3), competition_level, opportunity_score, opportunity_level


def generate_dataset(output_path: Path, seed: int = SEED) -> list[dict]:
    rng = random.Random(seed)
    rows: list[dict] = []
    scenario_id = 1

    for zone in ZONES:
        for _ in range(RECORDS_PER_ZONE):
            shift = rng.choice(SHIFTS)
            day = rng.choice(DAYS)
            is_weekend = 1 if day in ("SAT", "SUN") else 0
            category = rng.choice(CATEGORIES)
            weather = rng.choices(WEATHERS, weights=[0.55, 0.25, 0.20])[0]
            local_event = 1 if rng.random() < (0.25 if is_weekend else 0.08) else 0

            # Demand-side simulated footfall proxy (0-100)
            footfall_shift = 8.0 if shift == "EVENING" else -3.0
            footfall_weekend = 10.0 if is_weekend else 0.0
            footfall_event = 14.0 if local_event else 0.0
            footfall_weather = -18.0 if weather == "RAINY" else (2.0 if weather == "CLEAR" else -2.0)
            footfall_proxy = round(
                clamp(
                    zone["footfall_base"]
                    + footfall_shift
                    + footfall_weekend
                    + footfall_event
                    + footfall_weather
                    + rng.gauss(0.0, 12.0),
                    5.0,
                    100.0,
                ),
                2,
            )

            # Secondary demand signal (noisy proxy of non-vendor consumer interest)
            estimated_demand_signal = round(
                clamp(
                    0.45 * footfall_proxy
                    + (12.0 if local_event else 0.0)
                    + (6.0 if is_weekend else 0.0)
                    + rng.gauss(0.0, 10.0),
                    0.0,
                    100.0,
                ),
                2,
            )

            # Ground-truth consumer demand potential (INDEPENDENT of vendor competition)
            # Non-linear diminishing returns on footfall so high footfall != automatic HIGH demand
            footfall_component = 38.0 * math.sqrt(footfall_proxy / 100.0)
            affinity = AREA_CATEGORY_AFFINITY[(zone["area_type"], category)]
            shift_cat = CATEGORY_SHIFT_EFFECT[(category, shift)]
            weekend_cat = 6.0 if (is_weekend and category in ("Food & beverages", "Clothing", "Flowers")) else (2.0 if is_weekend else 0.0)
            event_boost = 7.0 if (local_event and category == "Food & beverages") else (3.0 if local_event else 0.0)
            weather_adj = WEATHER_EFFECT[weather] * (1.2 if category in ("Clothing", "Food & beverages") else 0.7)
            noise = rng.gauss(0.0, 7.5)

            demand_score_target = round(
                clamp(10.0 + footfall_component + affinity + shift_cat + weekend_cat + event_boost + weather_adj + noise, 0.0, 100.0),
                2,
            )
            demand_level_target = demand_level_from_score(demand_score_target)

            # Independently simulated supply/competition variables (NOT used to compute demand!)
            total_slots = zone["total_slots"]
            if zone["vending_allowed"]:
                active_vendors = rng.randint(0, total_slots)
                pending_applications = rng.randint(0, max(2, total_slots))
                available_slots = total_slots - active_vendors
                category_concentration = round(clamp(rng.betavariate(2.0, 3.0), 0.0, 1.0), 3)
            else:
                active_vendors = 0
                pending_applications = 0
                available_slots = 0
                category_concentration = 0.0

            comp_ratio, comp_level, opp_score, opp_level = compute_competition_and_opportunity(
                vending_allowed=zone["vending_allowed"],
                total_slots=total_slots,
                active_vendors=active_vendors,
                pending_applications=pending_applications,
                available_slots=available_slots,
                demand_score=demand_score_target,
            )

            rows.append(
                {
                    "scenario_id": scenario_id,
                    "is_synthetic": True,
                    "zone_id": zone["zone_id"],
                    "zone_code": zone["code"],
                    "area_type": zone["area_type"],
                    "vending_allowed": zone["vending_allowed"],
                    "total_slots": total_slots,
                    "shift": shift,
                    "day_of_week": day,
                    "is_weekend": is_weekend,
                    "category": category,
                    "weather": weather,
                    "local_event": local_event,
                    "footfall_proxy": footfall_proxy,
                    "estimated_demand_signal": estimated_demand_signal,
                    "active_vendors": active_vendors,
                    "pending_applications": pending_applications,
                    "available_slots": available_slots,
                    "category_concentration": category_concentration,
                    "competition_ratio": comp_ratio,
                    "competition_level": comp_level,
                    "demand_score_target": demand_score_target,
                    "demand_level_target": demand_level_target,
                    "opportunity_score": opp_score,
                    "opportunity_level": opp_level,
                }
            )
            scenario_id += 1

    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)

    return rows


if __name__ == "__main__":
    out = Path(__file__).parent / "data" / "synthetic_market_scenarios.csv"
    generated = generate_dataset(out)
    print(f"Generated {len(generated)} synthetic scenarios -> {out}")
