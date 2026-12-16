# Manipulative Prosumer Behavior in a Local Electricity Market

Agent-based simulation of a local electricity market with 33 households (uniform-price call auction, 15-minute intervals, public grid as fallback) and the aggregated results of the simulation runs of the paper. Selected prosumers bid with a manipulative rule (static or context-aware, withholding, groups); all other households bid with the market-adaptive (MA) strategy. The market rules and the MA strategy follow Wagner et al. (2026); the MA code is taken from the repository `lukas-wagner/Market_Strategy_Evaluation` (commit `d72db6c`, R. Bisson / L. P. Wagner) and marked as such in the source files. Household composition, load, PV and heat pump profiles follow Löschner (2026). This repository adds the manipulative bidding behaviours, the forecast error model and the evaluation outputs.

This is the code accompanying:

> L. J. Kling, L. P. Wagner, A. Bernhard, and F. Ocker, "Assessing Manipulative Behavior of Prosumer Agents in Local Electricity Markets," [venue to be added].

## Behaviors

| Name (option in the code) | Price formation | Quantity |
|---|---|---|
| Truthful, own limit (scenario `Own limit`, run automatically for every `--manipulator`) | Own limit: feed-in tariff f (seller) or retail tariff w (buyer) | Point forecast of the net quantity |
| MA (scenario `MA_Reference`, all other households; `--behavior never` for a manipulator) | Adaptive price from market feedback (`MarketFeedbackPricing`), never beyond the own limit | Point forecast of the net quantity |
| Static manipulation (`--behavior always`) | Corridor edge in every interval (p_min as seller, p_max as buyer) | Point forecast of the net quantity |
| Context-aware manipulation (`--behavior trigger` with `--price-condition <Delta_sell>,<Delta_buy>`) | Corridor edge if the clearing price of the previous interval p indicates a gain (seller: p - f >= Delta_sell, buyer: w - p >= Delta_buy), otherwise own limit; own limit if there was no trade in the previous interval | Point forecast of the net quantity |
| Withholding (`--withhold <share>` with `--withhold-role sell\|buy`, needs `--behavior always --fixed-limit off`) | Own limit | Point forecast reduced by the share |

## Repository structure

```
src/main/java/lem/
  Main.java, DailySimulation.java   Command line, run of one week
  config/        Experiment presets, simulation constants
  data/          Input profiles, household composition, PV, heat pump and battery schedules
  forecast/      Forecast error model
  io/            CSV output, run.json, git state, input hashes
  market/        Clearing rules, allocation, settlement of quantity deviations
  metrics/       Key figures per interval and week
  model/         Participants, bids, results, seasons, scenarios
  observation/   What a household sees of the market history
  random/        Random draws (lot, forecast errors)
  strategy/      Bidding strategies; ma/ = MA strategy, r8/ = manipulative behaviours
  util/          Time helpers
src/test/java/   Regression checks (lem.data.RegressionChecks runs them all)
results/         Aggregated results of the paper (see Results)
run.ps1          Build and run
test.ps1         Build and regression checks
pom.xml          For IDE support only
```

## Requirements

- JDK 21 (only the standard library, no external dependencies)
- Windows PowerShell (build and run scripts); `pom.xml` is only provided for IDE support
- The three input profiles in `data/` (see Input data)

## Build and run

Build and test:
```powershell
powershell -ExecutionPolicy Bypass -File .\test.ps1
```
Compiles all sources with `-Xlint:all -Werror` and runs the regression checks (`lem.data.RegressionChecks`, needs `data/`). Exit code 0 means all checks passed.

Short smoke run:
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --preset smoke --seeds 1 --output output_smoke
```
Example (one context-aware manipulating prosumer P01 with Delta_sell = 4 ct/kWh, Delta_buy = 10 ct/kWh, ten seeds, four weeks, sigma_PV = 20 %, sigma_load = 50 %):
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator P01 --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data all --price-condition 0.04,0.1 --output output/p01
```
Every run writes a `run.json` with the code version, the full command, all parameters and the SHA-256 hashes of the input data.

### Configuration

The most important options (all of them: `run.ps1 --help`):

- `--preset smoke|lean_main`: smoke = summer week only, lean_main = all four weeks.
- `--seeds 1-10` (required), `--seasons winter,spring,summer,autumn`: seeds and weeks.
- `--manipulator P01[,P02,...]`: the manipulating household or group; `--behavior never|always|adaptive|trigger`.
- `--price-condition <Delta_sell>,<Delta_buy>` (with `--behavior trigger`): context-aware rule; `--depth limit|fixed:<d>|price_before|moving`: how far beyond the own limit.
- `--withhold <share>` with `--withhold-role sell|buy`: quantity withholding.
- `--forecast-errors on` with `--sigma-pv-common-short`, `--sigma-pv-individual-short`, `--sigma-load-short`, `--rho-pv-hour`, `--rho-load-hour` and `--settlement grid`: forecast error model.
- `--composition z0|z1|z2|z3|z4`: household mix of the community.
- `--raw-data off|manipulator|all`: write `single_bids.csv`; `--public on|off`: write `public.csv`.
- `--output <dir>`: output folder.

## Results

| Folder / file | Content |
|---|---|
| `results/final-runs/`, `results/sensitivity/` | Aggregated results of the simulation runs used in the paper (CSV), see `results/README.md` |
| `results/experiments.md` | Simulation calls per experiment (L0–L7) |
| `results/paper-values.csv` | Every result number of the paper with its location in the result files (`line …; column …`) or, if it is derived (`computed`), the file, rows and calculation to reproduce it |

All simulation runs of the paper used an earlier, unpublished version of this code. The `src/` folder is that code with English names (options, output fields, file and column names, identifiers, comments) and without the parts the paper does not use (other market designs and worlds, their diagnostics and options); the logic of the remaining code is unchanged. Equivalence check: for every command pattern in `results/experiments.md` (L0–L7, single households and groups, one run over all four weeks), 15 runs were executed with both versions; after mapping the names, all output files written by both versions were identical number for number. The ten diagnostic files that only the development version wrote are not used by any result of the paper; the `core_*` columns in `weekly_metrics.csv` are kept (always 0) so that the files stay identical. The development history is not published.

## Input data (`data/`, not included)

The input profiles are not redistributed here; they are subject to the terms of the respective providers. Place the following files in `data/`:
- `bdew_h25_calendar_profile_correct.csv`: base load, BDEW standard load profile H25 for households (BDEW, Standardlastprofile Strom), as calendar profile with columns `slot;day_type;month_01;…;month_12` (96 quarter-hour slots per day type), scaled to 3000 kWh/a in the simulation.
- `ninja_pv_53.5700_10.1100_corrected.csv`: PV generation for Hamburg (53.57 N, 10.11 E), 2019, from Renewables.ninja (Pfenninger & Staffell, 2016), hourly export of the Point API with the original header.
- `wp_profile_estw.csv`: heat pump load profile (VDN WPE / TMZ profile, temperature-dependent, columns `slot,time,temp_18,…`), the same profile as in `lukas-wagner/Market_Strategy_Evaluation`, scaled to 4000 kWh/a in the simulation.

## Citation

```bibtex
[to be added after publication]
```

## License

MIT, see `LICENSE`. The input data are not covered by this license.
