"""Unit tests for competition and opportunity scoring edge cases (Stage AI-1.1)."""

from __future__ import annotations

import unittest

from generate_synthetic_data import compute_competition_and_opportunity
from predict_opportunity import predict_scenario


class OpportunityScoringTest(unittest.TestCase):
    def test_restricted_zone_returns_restricted(self) -> None:
        cr, cl, os_, ol = compute_competition_and_opportunity(
            vending_allowed=0, total_slots=4, active_vendors=0,
            pending_applications=0, available_slots=4, demand_score=90.0,
        )
        self.assertEqual((cr, cl, os_, ol), (0.0, "RESTRICTED", 0.0, "RESTRICTED"))

    def test_zero_or_negative_total_slots_returns_restricted(self) -> None:
        for total in (0, -3):
            res = compute_competition_and_opportunity(
                vending_allowed=1, total_slots=total, active_vendors=0,
                pending_applications=0, available_slots=0, demand_score=80.0,
            )
            self.assertEqual(res, (0.0, "RESTRICTED", 0.0, "RESTRICTED"))

    def test_zero_available_slots_forces_zero_opportunity_score_and_low(self) -> None:
        cr, cl, os_, ol = compute_competition_and_opportunity(
            vending_allowed=1, total_slots=6, active_vendors=6,
            pending_applications=2, available_slots=0, demand_score=95.0,
        )
        self.assertEqual(os_, 0.0)
        self.assertEqual(ol, "LOW")
        self.assertEqual(cl, "HIGH")
        self.assertGreater(cr, 1.0)

    def test_negative_available_slots_treated_as_zero_capacity(self) -> None:
        _, _, os_, ol = compute_competition_and_opportunity(
            vending_allowed=1, total_slots=6, active_vendors=6,
            pending_applications=0, available_slots=-2, demand_score=88.0,
        )
        self.assertEqual(os_, 0.0)
        self.assertEqual(ol, "LOW")

    def test_excessive_vendor_counts_are_clamped_safely(self) -> None:
        cr, cl, os_, ol = compute_competition_and_opportunity(
            vending_allowed=1, total_slots=4, active_vendors=20,
            pending_applications=15, available_slots=1, demand_score=70.0,
        )
        self.assertLessEqual(cr, 2.0)
        self.assertEqual(cl, "HIGH")
        self.assertGreaterEqual(os_, 0.0)
        self.assertLessEqual(os_, 100.0)

    def test_negative_vendor_and_pending_counts_clamped_to_zero(self) -> None:
        cr, cl, os_, ol = compute_competition_and_opportunity(
            vending_allowed=1, total_slots=6, active_vendors=-5,
            pending_applications=-3, available_slots=6, demand_score=80.0,
        )
        self.assertEqual(cr, 0.0)
        self.assertEqual(cl, "LOW")
        self.assertEqual(ol, "HIGH")
        self.assertGreater(os_, 65.0)

    def test_predict_scenario_preserves_disclosure_flags(self) -> None:
        out = predict_scenario(
            {
                "zone_id": 5,
                "area_type": "MARKET",
                "vending_allowed": 1,
                "total_slots": 6,
                "shift": "EVENING",
                "day_of_week": "SAT",
                "is_weekend": 1,
                "category": "Food & beverages",
                "weather": "CLEAR",
                "local_event": 0,
                "footfall_proxy": 75.0,
                "estimated_demand_signal": 62.0,
                "active_vendors": 6,
                "pending_applications": 1,
                "available_slots": 0,
            }
        )
        self.assertTrue(out["is_synthetic_model"])
        self.assertTrue(out["not_a_profit_guarantee"])
        self.assertEqual(out["opportunity_score"], 0.0)
        self.assertEqual(out["opportunity_level"], "LOW")


if __name__ == "__main__":
    unittest.main()
