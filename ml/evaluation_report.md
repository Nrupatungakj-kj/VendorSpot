# VendorSpot AI Phase 1 — Model Evaluation Report (Synthetic Benchmark)

> **Disclosure:** All metrics below are measured strictly on **synthetic simulator data**
> generated with fixed seed `42`. They do **NOT** represent real-world Bengaluru footfall
> or empirical vendor sales accuracy.

- **Dataset size:** 2400 scenarios (1920 train / 480 stratified test)
- **Demand class distribution:** {'MEDIUM': 1562, 'HIGH': 439, 'LOW': 399}
- **Model features (demand-only):** `zone_id, area_type, shift, day_of_week, category, weather, is_weekend, local_event, footfall_proxy, estimated_demand_signal`
- **Excluded competition/capacity features:** `active_vendors, pending_applications, available_slots, category_concentration, competition_ratio, competition_level, opportunity_score, opportunity_level`

## Baseline vs. Random Forest (Held-Out Stratified 80/20 Test Set)

| Model | MAE | RMSE | R² | Derived Level Accuracy | Derived Macro-F1 |
|---|---:|---:|---:|---:|---:|
| Baseline: Global Mean | 12.703 | 16.075 | -0.0 | 0.65 | 0.263 |
| Baseline: `area_type` Mean | 11.304 | 14.437 | 0.193 | 0.65 | 0.263 |
| **Random Forest Regressor** | **7.158** | **8.943** | **0.69** | **0.733** | **0.637** |

## Grouped Impurity-Based Feature Importance (Random Forest)

| Feature | Importance |
|---|---:|
| `footfall_proxy` | 0.3645 |
| `weather` | 0.2987 |
| `category` | 0.0960 |
| `estimated_demand_signal` | 0.0699 |
| `area_type` | 0.0605 |
| `shift` | 0.0269 |
| `is_weekend` | 0.0261 |
| `zone_id` | 0.0259 |
| `day_of_week` | 0.0255 |
| `local_event` | 0.0060 |

## Permutation Importance (Held-Out Test Set, `neg_mean_absolute_error`, 15 repeats)

> Permutation importance measures how much test MAE increases when a single feature is
> randomly shuffled. Unlike impurity-based importance, it is less biased toward high-cardinality
> or continuous features. Neither method proves real-world causation.

| Feature | Mean MAE Increase | Std Dev |
|---|---:|---:|
| `weather` | 3.2229 | 0.2629 |
| `footfall_proxy` | 2.6200 | 0.1847 |
| `category` | 1.8455 | 0.1653 |
| `area_type` | 1.2082 | 0.1186 |
| `shift` | 0.5254 | 0.0693 |
| `zone_id` | 0.1434 | 0.0383 |
| `is_weekend` | 0.0258 | 0.0617 |
| `local_event` | 0.0229 | 0.0186 |
| `estimated_demand_signal` | 0.0095 | 0.0573 |
| `day_of_week` | -0.0648 | 0.0286 |

## Leave-One-Zone-Out (LOZO) Synthetic Unseen-Zone Diagnostic

> Trains on 5 zones and evaluates on the excluded 6th zone (dropping `zone_id` so transfer
> relies on `area_type` and remaining demand features). Zones whose `area_type` is unique in
> the simulator (`BUS_STAND`, `PARK`, `SCHOOL`) naturally show higher error. This is a
> synthetic diagnostic only, not proof of real-world generalisation.

| Excluded Zone | Area Type | Test Rows | MAE | RMSE | R² |
|---:|---|---:|---:|---:|---:|
| 1 | `MARKET` | 400 | 6.729 | 8.438 | 0.632 |
| 2 | `BUS_STAND` | 400 | 7.437 | 9.297 | 0.524 |
| 3 | `PARK` | 400 | 8.442 | 10.490 | 0.503 |
| 4 | `SCHOOL` | 400 | 10.794 | 13.023 | 0.326 |
| 5 | `MARKET` | 400 | 7.045 | 8.698 | 0.610 |
| 6 | `MARKET` | 400 | 7.223 | 8.908 | 0.614 |
| **Aggregate (pooled)** | ALL | 2400 | **7.945** | **9.936** | **0.608** |
| **Mean across zones** | — | — | 7.945 | 9.809 | — |

## Limitations & Notes
- Noise level (`sigma=7.5` on `demand_score_target`) creates an irreducible error floor; MAE near ~6–7 is expected on this synthetic data.
- Before claiming real-world accuracy, the simulator must be replaced or calibrated with actual municipal footfall, permit, and vendor outcome data.
- Zone 4 (`SCHOOL`) is restricted (`vending_allowed=0`); its demand estimate is kept for analysis only, while competition/opportunity indicators are always `RESTRICTED`.
