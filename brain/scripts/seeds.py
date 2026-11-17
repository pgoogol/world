"""Measures one brain on several seeds over five years, without learning.

Usage (from the brain/ directory):
    uv run --group nn python scripts/seeds.py --variant network --data-dir data/s3-z2-best --name net \\
                                              [--seeds 1 2 3] [--port 50051] [--set section.key=value ...]
    uv run python scripts/seeds.py --variant skills-scripted --name script --seeds 1 2 3

Each seed is a different board, different founders and different random draws of the brain. The
table says how many winters the settlement got through (at least half alive afterwards), how many NPCs
were alive after five years and whether that meets the stage 3 criterion.
"""

import argparse
import statistics
import subprocess
import sys

from brain.config import BRAIN_DIR, REPO_ROOT
from brain.winters import died_out_at, read_rows, survives, winters

FOUNDERS = 20
SEASON_TICKS = 500


def main() -> int:
    parser = argparse.ArgumentParser(description="Measure a brain on several seeds")
    parser.add_argument("--variant", required=True)
    parser.add_argument("--name", required=True, help="prefix of the output files in out/")
    parser.add_argument("--data-dir", help="where the saved network lives (network variants)")
    parser.add_argument("--seeds", type=int, nargs="+", default=list(range(1, 11)))
    parser.add_argument("--port", type=int, default=50051)
    parser.add_argument("--set", action="append", default=[], dest="overrides")
    args = parser.parse_args()

    print(f"{'seed':>4}  {'winters':>7}  {'died at':>7}  {'population':>10}  {'criterion':>9}", flush=True)
    passed, survived_counts, populations = 0, [], []
    for seed in args.seeds:
        run = f"{args.name}-seed{seed}"
        command = [sys.executable, "scripts/train.py", "--variant", args.variant, "--config", "../config/stage-3.yaml",
                   "--name", run, "--evaluate", "--settlement",
                   "--set", f"seed={seed}", "--set", f"brain.address=localhost:{args.port}"]
        if args.data_dir:
            command += ["--data-dir", args.data_dir]
        for override in args.overrides:
            command += ["--set", override]
        subprocess.run(command, cwd=BRAIN_DIR, check=True, capture_output=True)
        rows = read_rows(REPO_ROOT / "out" / f"{run}-eval-settlement.csv")
        winter_list = winters(rows, SEASON_TICKS)
        survived = sum(1 for winter in winter_list if winter.survived)
        died = died_out_at(rows)
        ok = survives(winter_list, 5, FOUNDERS, rows[-1].population)
        passed += ok
        survived_counts.append(survived)
        populations.append(rows[-1].population)
        print(f"{seed:4d}  {survived:7d}  {died if died is not None else '-':>7}  {rows[-1].population:10d}  "
              f"{'yes' if ok else 'no':>9}", flush=True)
    print(f"criterion met on {passed} of {len(args.seeds)} seeds; winters survived: mean "
          f"{statistics.fmean(survived_counts):.1f}; population after five years: median "
          f"{statistics.median(populations):.0f}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
