"""Stage 4: the settlement improves its rules by random proposals, round by round.

Usage (from the brain/ directory, with the database up: `docker compose up -d` in the repo root,
after `.\\mvnw.cmd verify` in world/):
    uv run python scripts/evolve.py [--rounds 15] [--at 1000] [--round-ticks 500] [--trial-ticks 2000]
                                    [--variant skills-scripted] [--set section.key=value ...]

Starts the brains server with the settlement's brains (the scenario of step 3.10 by default) and runs
`world-history.jar evolve`: every round a random proposal, the judge's trials on fresh seeds, the verdict
in the chronicle, then one round of the main world under the rules that won. The output ends with the
final rules against the starting ones on seeds no round used.
"""

import argparse
import dataclasses
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import train  # noqa: E402

from brain.config import REPO_ROOT, load_config  # noqa: E402
from brain.server import build_group, start_server  # noqa: E402

HISTORY_JAR = REPO_ROOT / "world" / "world-history" / "target" / "world-history.jar"


def main() -> int:
    parser = argparse.ArgumentParser(description="Improve the settlement's rules by random proposals")
    parser.add_argument("--variant", choices=sorted(train.VARIANTS), default="skills-scripted")
    parser.add_argument("--data-dir", type=Path, help="where a saved network lives (network variants)")
    parser.add_argument("--config", type=Path, default=REPO_ROOT / "config" / "stage-3.yaml")
    for name in ("rounds", "at", "round-ticks", "trial-ticks", "mutation-seed", "max-losses"):
        parser.add_argument("--" + name, type=int)
    parser.add_argument("--min-gain", type=float)
    parser.add_argument("--proposer", choices=["mutation", "model"],
                        help="where proposals come from (default: mutation); the model is the rules_model section")
    parser.add_argument("--set", action="append", default=[], dest="overrides")
    args = parser.parse_args()

    config_path = args.config.resolve()
    if args.overrides:
        config_path = train.write_config_copy(config_path, args.overrides, REPO_ROOT / "out" / "evolve-config.yaml")
    overrides = dict(train.VARIANTS[args.variant])
    build = overrides.pop("build", None)
    config = dataclasses.replace(load_config(config_path), **overrides)
    group = build_group(config, mode="show", data_dir=args.data_dir, build=build is not False)
    server, _ = start_server(group, config.address)
    try:
        command = [train.java_command(), "-jar", str(HISTORY_JAR), "evolve", "--config", str(config_path)]
        for name in ("rounds", "at", "round_ticks", "trial_ticks", "mutation_seed", "max_losses", "min_gain", "proposer"):
            value = getattr(args, name)
            if value is not None:
                command += ["--" + name.replace("_", "-"), str(value)]
        return subprocess.run(command, cwd=REPO_ROOT).returncode
    finally:
        server.stop(grace=1).wait()


if __name__ == "__main__":
    sys.exit(main())
