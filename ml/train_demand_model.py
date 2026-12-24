"""Train and evaluate Random Forest demand-potential model on synthetic data.

Strictly excludes vendor competition / capacity features from model inputs
to keep consumer demand potential independent of market saturation.
"""

from __future__ import annotations

import json
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
from sklearn.compose import ColumnTransformer
from sklearn.dummy import DummyRegressor
from sklearn.ensemble import RandomForestRegressor
from sklearn.inspection import permutation_importance
from sklearn.metrics import accuracy_score, f1_score, mean_absolute_error, mean_squared_error, r2_score
from sklearn.model_selection import train_test_split
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import OneHotEncoder

BASE_DIR = Path(__file__).parent
DATA_PATH = BASE_DIR / "data" / "synthetic_market_scenarios.csv"
ARTIFACT_DIR = BASE_DIR / "artifacts"
MODEL_PATH = ARTIFACT_DIR / "demand_rf_model.joblib"
METRICS_PATH = ARTIFACT_DIR / "metrics.json"
REPORT_PATH = BASE_DIR / "evaluation_report.md"

CATEGORICAL_FEATURES = ["zone_id", "area_type", "shift", "day_of_week", "category", "weather"]
NUMERIC_FEATURES = ["is_weekend", "local_event", "footfall_proxy", "estimated_demand_signal"]
ALL_FEATURES = CATEGORICAL_FEATURES + NUMERIC_FEATURES

# Explicitly excluded to prevent leakage / conflation with competition
EXCLUDED_FEATURES = [
    "active_vendors",
    "pending_applications",
    "available_slots",
    "category_concentration",
    "competition_ratio",
    "competition_level",
    "opportunity_score",
    "opportunity_level",
]


def to_level(scores: np.ndarray) -> np.ndarray:
    return np.where(scores >= 70.0, "HIGH", np.where(scores >= 40.0, "MEDIUM", "LOW"))


def main() -> None:
    df = pd.read_csv(DATA_PATH)
    X = df[ALL_FEATURES].copy()
    y = df["demand_score_target"].to_numpy(dtype=float)
    y_level = df["demand_level_target"].to_numpy()

    X_train, X_test, y_train, y_test, yl_train, yl_test = train_test_split(
        X, y, y_level, test_size=0.20, random_state=42, stratify=y_level
    )

    preprocessor = ColumnTransformer(
        transformers=[
            ("cat", OneHotEncoder(handle_unknown="ignore"), CATEGORICAL_FEATURES),
            ("num", "passthrough", NUMERIC_FEATURES),
        ]
    )

    baseline = Pipeline([("prep", preprocessor), ("model", DummyRegressor(strategy="mean"))])
    baseline.fit(X_train, y_train)
    base_pred = baseline.predict(X_test)

    # Simple area_type mean baseline (more informative than global mean)
    area_means = df.loc[X_train.index].groupby("area_type")["demand_score_target"].mean().to_dict()
    global_mean = float(y_train.mean())
    area_pred = X_test["area_type"].map(area_means).fillna(global_mean).to_numpy(dtype=float)

    rf_pipeline = Pipeline(
        [
            ("prep", preprocessor),
            (
                "model",
                RandomForestRegressor(
                    n_estimators=200,
                    max_depth=12,
                    min_samples_leaf=3,
                    random_state=42,
                    n_jobs=1,
                ),
            ),
        ]
    )
    rf_pipeline.fit(X_train, y_train)
    rf_pred = np.clip(rf_pipeline.predict(X_test), 0.0, 100.0)

    def reg_metrics(y_true: np.ndarray, y_hat: np.ndarray) -> dict:
        mae = float(mean_absolute_error(y_true, y_hat))
        rmse = float(np.sqrt(mean_squared_error(y_true, y_hat)))
        r2 = float(r2_score(y_true, y_hat))
        lv_true = to_level(y_true)
        lv_hat = to_level(y_hat)
        acc = float(accuracy_score(lv_true, lv_hat))
        f1 = float(f1_score(lv_true, lv_hat, average="macro", zero_division=0))
        return {
            "mae": round(mae, 3),
            "rmse": round(rmse, 3),
            "r2": round(r2, 3),
            "level_accuracy": round(acc, 3),
            "level_macro_f1": round(f1, 3),
        }

    m_global = reg_metrics(y_test, base_pred)
    m_area = reg_metrics(y_test, area_pred)
    m_rf = reg_metrics(y_test, rf_pred)

    # Feature importances aggregated back to logical feature name
    ohe = rf_pipeline.named_steps["prep"].named_transformers_["cat"]
    encoded_names = list(ohe.get_feature_names_out(CATEGORICAL_FEATURES)) + NUMERIC_FEATURES
    importances = rf_pipeline.named_steps["model"].feature_importances_
    grouped: dict[str, float] = {}
    for raw_name, imp in zip(encoded_names, importances):
        key = next((c for c in CATEGORICAL_FEATURES if raw_name.startswith(c + "_")), raw_name)
        grouped[key] = grouped.get(key, 0.0) + float(imp)
    top_features = sorted(grouped.items(), key=lambda kv: kv[1], reverse=True)

    # Permutation importance on held-out test set (scoring: neg_mean_absolute_error -> MAE increase when shuffled)
    perm = permutation_importance(
        rf_pipeline,
        X_test,
        y_test,
        scoring="neg_mean_absolute_error",
        n_repeats=15,
        random_state=42,
        n_jobs=1,
    )
    perm_rows = sorted(
        [
            {
                "feature": feat,
                "mean_mae_increase": round(float(mean), 4),
                "std": round(float(std), 4),
            }
            for feat, mean, std in zip(ALL_FEATURES, perm.importances_mean, perm.importances_std)
        ],
        key=lambda r: r["mean_mae_increase"],
        reverse=True,
    )

    # Leave-one-zone-out (LOZO) synthetic unseen-zone diagnostic (drops zone_id so transfer relies on area_type & other features)
    lozo_cat = [c for c in CATEGORICAL_FEATURES if c != "zone_id"]
    lozo_features = lozo_cat + NUMERIC_FEATURES
    lozo_prep = ColumnTransformer(
        transformers=[
            ("cat", OneHotEncoder(handle_unknown="ignore"), lozo_cat),
            ("num", "passthrough", NUMERIC_FEATURES),
        ]
    )
    lozo_results = []
    all_lozo_true: list[float] = []
    all_lozo_pred: list[float] = []
    for held_out_zone in sorted(df["zone_id"].unique()):
        train_mask = df["zone_id"] != held_out_zone
        test_mask = df["zone_id"] == held_out_zone
        if test_mask.sum() < 2 or train_mask.sum() < 2:
            continue
        X_tr_z = df.loc[train_mask, lozo_features]
        y_tr_z = df.loc[train_mask, "demand_score_target"].to_numpy(dtype=float)
        X_te_z = df.loc[test_mask, lozo_features]
        y_te_z = df.loc[test_mask, "demand_score_target"].to_numpy(dtype=float)
        area_type_label = str(df.loc[test_mask, "area_type"].iloc[0])

        lozo_pipe = Pipeline(
            [
                ("prep", lozo_prep),
                (
                    "model",
                    RandomForestRegressor(
                        n_estimators=150,
                        max_depth=12,
                        min_samples_leaf=3,
                        random_state=42,
                        n_jobs=1,
                    ),
                ),
            ]
        )
        lozo_pipe.fit(X_tr_z, y_tr_z)
        y_hat_z = np.clip(lozo_pipe.predict(X_te_z), 0.0, 100.0)
        r2_val = float(r2_score(y_te_z, y_hat_z)) if np.var(y_te_z) > 0 else float("nan")
        lozo_results.append(
            {
                "zone_id": int(held_out_zone),
                "area_type": area_type_label,
                "test_records": int(len(y_te_z)),
                "mae": round(float(mean_absolute_error(y_te_z, y_hat_z)), 3),
                "rmse": round(float(np.sqrt(mean_squared_error(y_te_z, y_hat_z))), 3),
                "r2": round(r2_val, 3) if not np.isnan(r2_val) else None,
            }
        )
        all_lozo_true.extend(y_te_z.tolist())
        all_lozo_pred.extend(y_hat_z.tolist())

    lozo_agg = {
        "overall_mae": round(float(mean_absolute_error(all_lozo_true, all_lozo_pred)), 3),
        "overall_rmse": round(float(np.sqrt(mean_squared_error(all_lozo_true, all_lozo_pred))), 3),
        "overall_r2": round(float(r2_score(all_lozo_true, all_lozo_pred)), 3),
        "mean_zone_mae": round(float(np.mean([r["mae"] for r in lozo_results])), 3),
        "mean_zone_rmse": round(float(np.mean([r["rmse"] for r in lozo_results])), 3),
    }

    # Class distribution summary
    class_dist = df["demand_level_target"].value_counts().to_dict()
    zone_dist = df["zone_id"].value_counts().sort_index().to_dict()

    ARTIFACT_DIR.mkdir(parents=True, exist_ok=True)
    joblib.dump(rf_pipeline, MODEL_PATH)

    summary = {
        "is_synthetic_benchmark": True,
        "dataset_records": int(len(df)),
        "train_records": int(len(X_train)),
        "test_records": int(len(X_test)),
        "demand_features": ALL_FEATURES,
        "excluded_competition_features": EXCLUDED_FEATURES,
        "class_distribution": {k: int(v) for k, v in class_dist.items()},
        "zone_distribution": {str(k): int(v) for k, v in zone_dist.items()},
        "baseline_global_mean": m_global,
        "baseline_area_type_mean": m_area,
        "random_forest": m_rf,
        "feature_importance_grouped": {k: round(v, 4) for k, v in top_features},
        "permutation_importance_mae": perm_rows,
        "leave_one_zone_out": {
            "features_used": lozo_features,
            "per_zone": lozo_results,
            "aggregate": lozo_agg,
        },
    }
    METRICS_PATH.write_text(json.dumps(summary, indent=2), encoding="utf-8")

    lines = [
        "# VendorSpot AI Phase 1 — Model Evaluation Report (Synthetic Benchmark)",
        "",
        "> **Disclosure:** All metrics below are measured strictly on **synthetic simulator data**",
        "> generated with fixed seed `42`. They do **NOT** represent real-world Bengaluru footfall",
        "> or empirical vendor sales accuracy.",
        "",
        f"- **Dataset size:** {len(df)} scenarios ({len(X_train)} train / {len(X_test)} stratified test)",
        f"- **Demand class distribution:** {class_dist}",
        f"- **Model features (demand-only):** `{', '.join(ALL_FEATURES)}`",
        f"- **Excluded competition/capacity features:** `{', '.join(EXCLUDED_FEATURES)}`",
        "",
        "## Baseline vs. Random Forest (Held-Out Stratified 80/20 Test Set)",
        "",
        "| Model | MAE | RMSE | R² | Derived Level Accuracy | Derived Macro-F1 |",
        "|---|---:|---:|---:|---:|---:|",
        f"| Baseline: Global Mean | {m_global['mae']} | {m_global['rmse']} | {m_global['r2']} | {m_global['level_accuracy']} | {m_global['level_macro_f1']} |",
        f"| Baseline: `area_type` Mean | {m_area['mae']} | {m_area['rmse']} | {m_area['r2']} | {m_area['level_accuracy']} | {m_area['level_macro_f1']} |",
        f"| **Random Forest Regressor** | **{m_rf['mae']}** | **{m_rf['rmse']}** | **{m_rf['r2']}** | **{m_rf['level_accuracy']}** | **{m_rf['level_macro_f1']}** |",
        "",
        "## Grouped Impurity-Based Feature Importance (Random Forest)",
        "",
        "| Feature | Importance |",
        "|---|---:|",
    ]
    for feat, imp in top_features:
        lines.append(f"| `{feat}` | {imp:.4f} |")

    lines += [
        "",
        "## Permutation Importance (Held-Out Test Set, `neg_mean_absolute_error`, 15 repeats)",
        "",
        "> Permutation importance measures how much test MAE increases when a single feature is",
        "> randomly shuffled. Unlike impurity-based importance, it is less biased toward high-cardinality",
        "> or continuous features. Neither method proves real-world causation.",
        "",
        "| Feature | Mean MAE Increase | Std Dev |",
        "|---|---:|---:|",
    ]
    for r in perm_rows:
        lines.append(f"| `{r['feature']}` | {r['mean_mae_increase']:.4f} | {r['std']:.4f} |")

    lines += [
        "",
        "## Leave-One-Zone-Out (LOZO) Synthetic Unseen-Zone Diagnostic",
        "",
        "> Trains on 5 zones and evaluates on the excluded 6th zone (dropping `zone_id` so transfer",
        "> relies on `area_type` and remaining demand features). Zones whose `area_type` is unique in",
        "> the simulator (`BUS_STAND`, `PARK`, `SCHOOL`) naturally show higher error. This is a",
        "> synthetic diagnostic only, not proof of real-world generalisation.",
        "",
        "| Excluded Zone | Area Type | Test Rows | MAE | RMSE | R² |",
        "|---:|---|---:|---:|---:|---:|",
    ]
    for r in lozo_results:
        r2_str = f"{r['r2']:.3f}" if r["r2"] is not None else "N/A"
        lines.append(f"| {r['zone_id']} | `{r['area_type']}` | {r['test_records']} | {r['mae']:.3f} | {r['rmse']:.3f} | {r2_str} |")

    lines += [
        f"| **Aggregate (pooled)** | ALL | {len(all_lozo_true)} | **{lozo_agg['overall_mae']:.3f}** | **{lozo_agg['overall_rmse']:.3f}** | **{lozo_agg['overall_r2']:.3f}** |",
        f"| **Mean across zones** | — | — | {lozo_agg['mean_zone_mae']:.3f} | {lozo_agg['mean_zone_rmse']:.3f} | — |",
        "",
        "## Limitations & Notes",
        "- Noise level (`sigma=7.5` on `demand_score_target`) creates an irreducible error floor; MAE near ~6–7 is expected on this synthetic data.",
        "- Before claiming real-world accuracy, the simulator must be replaced or calibrated with actual municipal footfall, permit, and vendor outcome data.",
        "- Zone 4 (`SCHOOL`) is restricted (`vending_allowed=0`); its demand estimate is kept for analysis only, while competition/opportunity indicators are always `RESTRICTED`.",
    ]
    REPORT_PATH.write_text("\n".join(lines) + "\n", encoding="utf-8")

    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
