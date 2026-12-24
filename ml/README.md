# VendorSpot — AI Phase 1 (Synthetic Market Simulator + Demand Pipeline)

This folder is completely isolated from the Java backend and MySQL databases. No SQL is executed and no production/test tables are modified.

> **Disclosure:** All data and evaluation metrics in this phase are **synthetic** and exist to validate the ML pipeline design before any real-world calibration.

## Reproduce Pipeline

```powershell
cd C:\Users\Nrupatunga\Projects\VendorSpot-Integration\VendorSpot\ml
py generate_synthetic_data.py
py train_demand_model.py
py predict_opportunity.py --zone-id 5 --area-type MARKET --shift EVENING --day-of-week SAT --category "Food & beverages" --active-vendors 2 --pending-applications 1 --available-slots 4
```

## Outputs
- `data/synthetic_market_scenarios.csv` — 2,400 reproducible synthetic scenarios (seed `42`)
- `artifacts/demand_rf_model.joblib` — trained scikit-learn `Pipeline` (`OneHotEncoder` + `RandomForestRegressor`)
- `artifacts/metrics.json` — baseline vs. Random Forest metrics & grouped feature importance
- `evaluation_report.md` — human-readable evaluation report
- `DATA_DICTIONARY.md` — full column definitions & assumptions

## Future Spring Boot Integration Contract
`predict_opportunity.py` returns JSON separating the three concepts:
- `demand_score_predicted` / `demand_level_predicted`
- `competition_ratio` / `competition_level`
- `available_slots` / `opportunity_score` / `opportunity_level`
- Explicit flags: `is_synthetic_model: true`, `not_a_profit_guarantee: true`

For Spring Boot integration in the next phase, run batch scoring to produce an idempotent `slot_demand` update (or expose a local prediction endpoint) without modifying P1 allocation/eligibility logic.
