"""Unit tests for Stage AI-2a prediction exporter (no MySQL connections)."""

from __future__ import annotations

import copy
import json
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path
from unittest import mock

import numpy as np

import export_predictions as ep
from generate_synthetic_data import ZONES


class _ConstantModel:
    def __init__(self, value: float):
        self.value = value

    def predict(self, df):
        return np.full(len(df), self.value, dtype=float)


class _WeatherWeightedModel:
    def predict(self, df):
        mapping = {"CLEAR": 80.0, "CLOUDY": 50.0, "RAINY": 20.0}
        return np.array([mapping[w] for w in df["weather"]], dtype=float)


class _DayWeightedModel:
    def predict(self, df):
        return np.array([100.0 if w == 1 else 30.0 for w in df["is_weekend"]], dtype=float)


class _CategoryWeightedModel:
    def predict(self, df):
        mapping = {
            "Clothing": 40.0,
            "Flowers": 60.0,
            "Food & beverages": 80.0,
            "Fruits & vegetables": 100.0,
        }
        return np.array([mapping[c] for c in df["category"]], dtype=float)


class _BadModel:
    def __init__(self, value: float):
        self.value = value

    def predict(self, df):
        return np.full(len(df), self.value, dtype=float)


class ExportPredictionsTest(unittest.TestCase):
    FIXED_NOW = datetime(2026, 12, 24, 0, 0, 0, tzinfo=timezone.utc)
    PERMITTED = [z for z in ZONES if z["vending_allowed"] == 1]

    def test_missing_model_artifact_raises(self) -> None:
        with self.assertRaises(FileNotFoundError):
            ep.load_model(Path(tempfile.gettempdir()) / "does_not_exist_rf.joblib")

    def test_model_loading_failure_raises_runtime_error(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            bad_file = Path(td) / "corrupt.joblib"
            bad_file.write_text("not a valid joblib artifact", encoding="utf-8")
            with self.assertRaises(RuntimeError):
                ep.load_model(bad_file)

    def test_zone_and_shift_coverage_and_exact_10_aggregates(self) -> None:
        slot_exp, cat_exp = ep.generate_exports(_ConstantModel(55.0), self.FIXED_NOW)
        self.assertEqual(len(slot_exp["zones"]), 5)
        agg_pairs = [(z["zone_id"], sh["shift"]) for z in slot_exp["zones"] for sh in z["shifts"]]
        self.assertEqual(len(agg_pairs), 10)
        self.assertEqual(len(set(agg_pairs)), 10)
        for zid in (1, 2, 3, 5, 6):
            self.assertIn((zid, "MORNING"), agg_pairs)
            self.assertIn((zid, "EVENING"), agg_pairs)

    def test_zone_4_excluded(self) -> None:
        slot_exp, cat_exp = ep.generate_exports(_ConstantModel(55.0), self.FIXED_NOW)
        self.assertNotIn(4, [z["zone_id"] for z in slot_exp["zones"]])
        self.assertNotIn(4, [p["zone_id"] for p in cat_exp["predictions"]])

    def test_allowed_categories_and_coverage(self) -> None:
        _, cat_exp = ep.generate_exports(_ConstantModel(50.0), self.FIXED_NOW)
        expected_total = sum(len(ep.ZONE_METADATA[z["zone_id"]]["allowed_categories"]) for z in self.PERMITTED) * 2
        self.assertEqual(len(cat_exp["predictions"]), expected_total)
        for p in cat_exp["predictions"]:
            self.assertIn(p["category"], ep.ZONE_METADATA[p["zone_id"]]["allowed_categories"])

    def test_weather_weighting(self) -> None:
        # 0.55*80 + 0.25*50 + 0.20*20 = 44 + 12.5 + 4 = 60.5
        slot_exp, _ = ep.generate_exports(_WeatherWeightedModel(), self.FIXED_NOW)
        self.assertAlmostEqual(slot_exp["zones"][0]["shifts"][0]["demand_score"], 60.5, places=2)

    def test_weekday_weekend_weighting(self) -> None:
        # (5/7)*30 + (2/7)*100 = 350/7 = 50.0
        slot_exp, _ = ep.generate_exports(_DayWeightedModel(), self.FIXED_NOW)
        self.assertAlmostEqual(slot_exp["zones"][0]["shifts"][0]["demand_score"], 50.0, places=2)

    def test_equal_category_weighting(self) -> None:
        # Zone 1 has 4 cats (40+60+80+100)/4 = 70.0; Zone 2 has 2 cats (80+100)/2 = 90.0
        slot_exp, _ = ep.generate_exports(_CategoryWeightedModel(), self.FIXED_NOW)
        by_zone = {z["zone_id"]: z["shifts"][0]["demand_score"] for z in slot_exp["zones"]}
        self.assertAlmostEqual(by_zone[1], 70.0, places=2)
        self.assertAlmostEqual(by_zone[2], 90.0, places=2)

    def test_demand_level_classification(self) -> None:
        s_low, _ = ep.generate_exports(_ConstantModel(39.99), self.FIXED_NOW)
        s_med, _ = ep.generate_exports(_ConstantModel(40.0), self.FIXED_NOW)
        s_high, _ = ep.generate_exports(_ConstantModel(70.0), self.FIXED_NOW)
        self.assertEqual(s_low["zones"][0]["shifts"][0]["demand_level"], "LOW")
        self.assertEqual(s_med["zones"][0]["shifts"][0]["demand_level"], "MEDIUM")
        self.assertEqual(s_high["zones"][0]["shifts"][0]["demand_level"], "HIGH")

    def test_non_finite_and_out_of_range_predictions_rejected(self) -> None:
        for bad_val in (float("nan"), float("inf"), -1.0, 105.0):
            with self.assertRaises(ValueError):
                ep.generate_exports(_BadModel(bad_val), self.FIXED_NOW)

    def test_duplicate_record_rejected_by_validator(self) -> None:
        slot_exp, cat_exp = ep.generate_exports(_ConstantModel(50.0), self.FIXED_NOW)
        dup_slot = copy.deepcopy(slot_exp)
        dup_slot["zones"][0]["shifts"].append(copy.deepcopy(dup_slot["zones"][0]["shifts"][0]))
        with self.assertRaises(ValueError):
            ep.validate_exports(dup_slot, cat_exp, self.PERMITTED)

        dup_cat = copy.deepcopy(cat_exp)
        dup_cat["predictions"].append(copy.deepcopy(dup_cat["predictions"][0]))
        with self.assertRaises(ValueError):
            ep.validate_exports(slot_exp, dup_cat, self.PERMITTED)

    def test_deterministic_output(self) -> None:
        s1, c1 = ep.generate_exports(_CategoryWeightedModel(), self.FIXED_NOW)
        s2, c2 = ep.generate_exports(_CategoryWeightedModel(), self.FIXED_NOW)
        self.assertEqual(json.dumps(s1, sort_keys=True), json.dumps(s2, sort_keys=True))
        self.assertEqual(json.dumps(c1, sort_keys=True), json.dumps(c2, sort_keys=True))

    def test_atomic_write_leaves_existing_file_intact_on_failure(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            target = Path(td) / "slot_demand_export.json"
            target.write_text('{"original": true}', encoding="utf-8")
            with mock.patch("export_predictions.os.replace", side_effect=OSError("disk error")):
                with self.assertRaises(OSError):
                    ep.atomic_write_json(target, {"new": True})
            self.assertEqual(target.read_text(encoding="utf-8"), '{"original": true}')
            self.assertEqual(list(Path(td).glob("*.tmp")), [])


if __name__ == "__main__":
    unittest.main()
