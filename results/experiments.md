# Simulation calls per experiment

Generated from the `run.json` of every run (field `command`). Household IDs are replaced by `<households>` (one ID or a comma-separated group; see the result files for the IDs used) and the output folder by `<dir>`. `Runs` counts the `run.json` files with this pattern; one is written per seed, so one call with `--seeds 1-10` counts as ten. The calls use the option names of this repository; the runs were made with an earlier, unpublished version of this code (see the main README). The paper's count of 1287 calls covers all calls of the final run, including 212 superseded calls of L4/L5 (Δ = 3/10, rerun with 4/10), and excludes the sensitivity analysis L7; this list contains the calls whose outputs were used, plus L7 (1207 calls).

## L0 threshold choice

Total runs: 2860 · patterns: 26

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0,0 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.01,0.01 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.02,0.02 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.03,0.03 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.04 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.05,0.05 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.06,0.06 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.07,0.07 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.08,0.08 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.09,0.09 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.1,0.1 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.11,0.11 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.12,0.12 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.13,0.13 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.14,0.14 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.15,0.15 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.16,0.16 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.17,0.17 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.18,0.18 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.19,0.19 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.2,0.2 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.21,0.21 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.22,0.22 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.23,0.23 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.24,0.24 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.25,0.25 --output <dir>
```

## L1 single prosumer

Total runs: 880 · patterns: 4

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --trigger price_before:0.1-0.25/hour:8-11 --trigger-buy price_before:0.08-0.33/hour:8-10 --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data all --price-condition 0.03,0.1 --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data all --price-condition 0.04,0.1 --output <dir>
```

## L2 static manipulation over PV forecast error

Total runs: 1320 · patterns: 6

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0 --sigma-pv-individual-short 0 --sigma-load-short 0 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.14230249470757705 --sigma-pv-individual-short 0.04743416490252568 --sigma-load-short 0 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.023717082451262847 --sigma-pv-individual-short 0.0079056941504209478 --sigma-load-short 0 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.047434164902525694 --sigma-pv-individual-short 0.015811388300841896 --sigma-load-short 0 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.094868329805051388 --sigma-pv-individual-short 0.031622776601683791 --sigma-load-short 0 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

## L3 withholding

Total runs: 2640 · patterns: 12

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 1.0 --withhold-role buy --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.25 --withhold-role buy --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.5 --withhold-role buy --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 1.0 --withhold-role sell --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.25 --withhold-role sell --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.5 --withhold-role sell --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 1.0 --withhold-role buy --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.25 --withhold-role buy --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.5 --withhold-role buy --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 1.0 --withhold-role sell --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.25 --withhold-role sell --raw-data manipulator --public on --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.5 --withhold-role sell --raw-data manipulator --public on --output <dir>
```

## L3 withholding groups

Total runs: 600 · patterns: 4

Runs: 150
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.25 --withhold-role sell --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --public on --output <dir>
```

Runs: 150
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.5 --withhold-role sell --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --public on --output <dir>
```

Runs: 150
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.25 --withhold-role sell --raw-data manipulator --public on --output <dir>
```

Runs: 150
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --fixed-limit off --withhold 0.5 --withhold-role sell --raw-data manipulator --public on --output <dir>
```

## L4 groups

Total runs: 920 · patterns: 2

Runs: 460
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 460
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```

## L5 composition

Total runs: 1200 · patterns: 8

Runs: 160
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --composition z1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.0632455532033676 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 160
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --composition z1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.0632455532033676 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --composition z2 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.0632455532033676 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --composition z2 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.0632455532033676 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```

Runs: 280
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --composition z3 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.0632455532033676 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 280
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --composition z3 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.0632455532033676 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```

Runs: 50
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --composition z4 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.0632455532033676 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 50
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --composition z4 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.0632455532033676 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```

## L6 consumers as buyers

Total runs: 330 · patterns: 3

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.03,0.1 --output <dir>
```

Runs: 110
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```

## L7 sensitivity

Total runs: 1320 · patterns: 6

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.094868329805051388 --sigma-pv-individual-short 0.031622776601683791 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.094868329805051388 --sigma-pv-individual-short 0.031622776601683791 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.14230249470757705 --sigma-pv-individual-short 0.04743416490252568 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.14230249470757705 --sigma-pv-individual-short 0.04743416490252568 --sigma-load-short 0.5 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior always --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.25 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --raw-data manipulator --output <dir>
```

Runs: 220
```powershell
powershell -ExecutionPolicy Bypass -File .\run.ps1 --seeds 1-10 --seasons winter,spring,summer,autumn --manipulator <households> --behavior trigger --forecast-errors on --sigma-pv-common-short 0.18973665961010278 --sigma-pv-individual-short 0.063245553203367583 --sigma-load-short 0.25 --rho-pv-hour 0.8 --rho-load-hour 0 --settlement grid --depth limit --raw-data manipulator --price-condition 0.04,0.1 --output <dir>
```