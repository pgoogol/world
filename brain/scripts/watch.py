"""Stage 4: replays the main world of an evolution run in the window, with the rules panel.

Usage (from the brain/ directory, with the database up):
    uv run python scripts/watch.py --run ID [--tps 100] [--snapshot ../out/rules.png --snapshot-tick 1600]
                                   [--variant skills-scripted] [--set section.key=value ...]

Starts the brains server with the brains the run used (the scenario of step 3.10 by default) and opens
`world-history.jar watch`: the same seed and brains, with the rules switched at the ticks the judge
accepted them. The panel shows the rules in force, the history of versions and the latest proposal.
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
    parser = argparse.ArgumentParser(description="Replay an evolution run with its rules panel")
    parser.add_argument("--run", type=int, required=True)
    parser.add_argument("--variant", choices=sorted(train.VARIANTS), default="skills-scripted")
    parser.add_argument("--data-dir", type=Path)
    parser.add_argument("--config", type=Path, default=REPO_ROOT / "config" / "stage-3.yaml",
                        help="for the brains server; the world reads the config stored with the run")
    parser.add_argument("--tps", type=float)
    parser.add_argument("--snapshot", type=Path)
    parser.add_argument("--snapshot-tick", type=int)
    parser.add_argument("--set", action="append", default=[], dest="overrides")
    args = parser.parse_args()

    config_path = args.config.resolve()
    if args.overrides:
        config_path = train.write_config_copy(config_path, args.overrides, REPO_ROOT / "out" / "watch-config.yaml")
    overrides = dict(train.VARIANTS[args.variant])
    build = overrides.pop("build", None)
    config = dataclasses.replace(load_config(config_path), **overrides)
    group = build_group(config, mode="show", data_dir=args.data_dir, build=build is not False)
    server, _ = start_server(group, config.address)
    try:
        command = [train.java_command(), "-jar", str(HISTORY_JAR), "watch", "--run", str(args.run)]
        if args.tps:
            command += ["--tps", str(args.tps)]
        if args.snapshot:
            command += ["--snapshot", str(args.snapshot.resolve())]
        if args.snapshot_tick:
            command += ["--snapshot-tick", str(args.snapshot_tick)]
        return subprocess.run(command, cwd=REPO_ROOT).returncode
    finally:
        server.stop(grace=1).wait()


if __name__ == "__main__":
    sys.exit(main())
