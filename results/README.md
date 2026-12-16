# Results

Aggregated results of the simulation runs used in the paper, as CSV files (separator `;`). Only two sets of simulations were run: the final runs (experiments L0–L6) and the sensitivity runs (L7). All other folders are further evaluations of the raw data of the final runs; no new simulations were run for them. Raw run data and evaluation scripts are not included. The calls of all runs are listed in `experiments.md`; every result number of the paper is listed in `paper-values.csv`, with its location in these files or the calculation from them (only the measured runtimes and the number of calls have no file).

All runs used the simulation code of this repository (see the main README for its relation to the original code version), ten seeds and the four weeks 21–27 January, 15–21 April, 15–21 July and 14–20 October 2019. Unless stated otherwise: forecast errors σ_PV = 20 %, σ_load = 50 %; context-aware manipulation with thresholds Δ_sell = 4 ct/kWh, Δ_buy = 10 ct/kWh (named `ds=04_db=10`, `price_condition` or `trigger` in the files; `always` = static manipulation). Gains are in EUR/week relative to the same household bidding truthfully (`Own limit`), unless the file says otherwise.

Column names, names of measures and the values of categorical columns are English; the scenario names are `MA_Reference` (all households follow MA), `Manipulator` (manipulating household) and `Own limit` (the same household bidding truthfully). Weeks are named `Winter`, `Spring`, `Summer`, `Autumn`; `all` is the mean of the four weeks.

File types: `units.csv` has one row per unit of evaluation (household or group × seed × week); `result.csv` has the means over these units with 95 % intervals (`lower_bound`, `upper_bound`), bootstrap over households or t-interval over seeds as stated in the paper; other files are named after their content.

## `final-runs/`
| Folder | Experiment | Paper |
|---|---|---|
| `l0-selection/` | L0: choice of the thresholds on the eleven prosumers with odd index (grid 0–25 ct/kWh) | III-C |
| `e1-e3-report/` | L1: each prosumer alone, truthful vs. MA, context-aware and static manipulation, terms of the gain | Table II, IV-B, IV-C |
| `e2-pv-error/` | L2: static manipulation over σ_PV ∈ {0, 2.5, 5, 10, 15, 20} % without load error | Fig. 2, IV-C |
| `e4-groups/` | L1 by resource type and feed-in tariff | Fig. 1, IV-B |
| `e5-l3/`, `e5-l3-groups/`, `e5-slots/` | L3: withholding alone and in groups of 3, 6, 9 sellers, with and without forecast errors | IV-B, IV-D |
| `e6-collusion/` | L4: groups of k = 2–10 and 22 manipulators, collusion effect, FGP of the others, welfare; also single static manipulators (k = 1) | Fig. 3, IV-D |
| `e7-distinction/` | Detectability: order prices and quantity deviations of manipulating vs. non-manipulating households (in rows with `table=crosstab`, `mean` holds a count, not a mean) | IV-C |
| `e8-composition/` | L5: ratios of prosumers to consumers 28:5 to 5:28 | IV-D |
| `e9-quantity_condition/` | Variant that suppresses manipulation at a small forecast surplus | IV-C |
| `l6-report/`, `l6-comparison/` | L6: consumers as manipulating buyers | IV-B |

### `final-runs/additional/` – further evaluations of the final runs
| Folder | Content | Paper |
|---|---|---|
| `net-energy-costs/` | Net energy costs of the households under MA per week | IV-B |
| `decomposition-by-composition/` | Decomposition of the effect per household composition (z0–z4) and behavior | IV-D |
| `purchase-surplus-k22/` | k = 22: additional purchases of the manipulators and the part not consumed | IV-D |
| `welfare-decomposition-k/` | Decomposition of the welfare change over k = 1–10 and 22 (incl. unconsumed energy) and displacement of the other buyers per interval | IV-D |
| `static-ask-at-pmin/` | Single static manipulator: orders at p_min, additional local volume, share near p_min, served share of the bid quantity, per week | IV-D |

## `sensitivity/`
| Folder | Experiment | Paper |
|---|---|---|
| `report-pv10/`, `report-pv15/`, `report-sl25/` | L7: σ_PV = 10 %, σ_PV = 15 %, σ_load = 25 %, one parameter changed at unchanged thresholds | IV-C |
