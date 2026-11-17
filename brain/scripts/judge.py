"""Stage 4: asks the judge whether a candidate rule set beats the current one.

Usage (from the brain/ directory, after `.\\mvnw.cmd verify` in world/):
    uv run python scripts/judge.py --candidate rules.json [--current rules.json] [--variant skills-scripted]
                                   [--at 1000] [--trial-ticks 2000] [--seeds 1,2,3,4,5,6,7,8]
                                   [--set section.key=value ...]

Starts the brains server with the settlement's brains (the scenario of step 3.10 by default; frozen,
nothing learns), runs the main world up to tick --at under the current rules and lets the judge run its
pairs of trials. Rule files are JSON or YAML in the format of docs/stage-4.md.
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

JUDGE_CLASS = "com.pgoogol.npcworld.app.JudgeMain"


def main() -> int:
    parser = argparse.ArgumentParser(description="Ask the judge about a candidate rule set")
    parser.add_argument("--candidate", type=Path, required=True)
    parser.add_argument("--current", type=Path)
    parser.add_argument("--variant", choices=sorted(train.VARIANTS), default="skills-scripted")
    parser.add_argument("--data-dir", type=Path, help="where a saved network lives (network variants)")
    parser.add_argument("--config", type=Path, default=REPO_ROOT / "config" / "stage-3.yaml")
    parser.add_argument("--at", type=int, default=1000)
    parser.add_argument("--trial-ticks", type=int)
    parser.add_argument("--seeds")
    parser.add_argument("--max-losses", type=int)
    parser.add_argument("--min-gain", type=float)
    parser.add_argument("--set", action="append", default=[], dest="overrides")
    args = parser.parse_args()

    config_path = args.config.resolve()
    if args.overrides:
        config_path = train.write_config_copy(config_path, args.overrides, REPO_ROOT / "out" / "judge-config.yaml")
    overrides = dict(train.VARIANTS[args.variant])
    build = overrides.pop("build", None)
    config = dataclasses.replace(load_config(config_path), **overrides)
    if build is not None and config.kind == "scripted":
        config = dataclasses.replace(config, scenario=dataclasses.replace(config.scenario, build=build))
    group = build_group(config, mode="show", data_dir=args.data_dir, build=build is not False)
    server, _ = start_server(group, config.address)
    try:
        command = [train.java_command(), "-cp", str(train.WORLD_JAR), JUDGE_CLASS, "--config", str(config_path),
                   "--candidate", str(args.candidate.resolve()), "--at", str(args.at)]
        if args.current:
            command += ["--current", str(args.current.resolve())]
        for name in ("trial_ticks", "seeds", "max_losses", "min_gain"):
            value = getattr(args, name)
            if value is not None:
                command += ["--" + name.replace("_", "-"), str(value)]
        return subprocess.run(command, cwd=REPO_ROOT).returncode
    finally:
        server.stop(grace=1).wait()


if __name__ == "__main__":
    sys.exit(main())
