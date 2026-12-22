"""Stage 4: one brains server for the main world and the judge's trials."""

import dataclasses

import pytest

from brain.brains import npc_rng
from brain.config import REPO_ROOT, load_config
from brain.proto import brain_pb2 as pb
from brain.runs import RunDispatcher
from brain.server import build_group

E, W, S = pb.CELL_EMPTY, pb.CELL_WATER, pb.CELL_STORE


def scenario():
    config = load_config(REPO_ROOT / "config" / "stage-3.yaml")
    return build_group(dataclasses.replace(config, kind="skills-scripted"), mode="show")


def request(tick, run_id=0, fork=None, finished=(), x=10, cells=None):
    observation = pb.Observation(surroundings=cells or [E] * 49, view_size=7, x=x, y=10, energy=100, season=1,
                                 season_ticks_left=400)
    message = pb.StepRequest(tick=tick, run_id=run_id, finished_run_ids=list(finished),
                             npcs=[pb.NpcView(npc_id=0, observation=observation)])
    if fork is not None:
        message.fork.CopyFrom(pb.Fork(from_run_id=fork[0], seed=fork[1]))
    return message


def with_water():
    cells = [E] * 49
    cells[0] = W
    return cells


def test_a_new_run_needs_a_fork():
    runs = RunDispatcher(scenario())

    with pytest.raises(ValueError, match="no fork"):
        runs.step(request(5, run_id=1))
    with pytest.raises(ValueError, match="does not exist"):
        runs.step(request(5, run_id=1, fork=(9, 1)))


def test_a_trial_starts_with_what_the_main_world_remembers_and_then_goes_its_own_way():
    runs = RunDispatcher(scenario())
    runs.step(request(0, cells=with_water()))

    runs.step(request(1, run_id=1, fork=(0, 7), x=30))
    trial = runs.runs[1]

    assert trial is not runs.main
    assert trial.members[0].map.places(pb.CELL_WATER) == [(7, 7)]
    assert runs.main.members[0].map.cell((30, 10)) is None      # what the trial saw stays in the trial


def test_a_trial_draws_from_its_own_seed():
    runs = RunDispatcher(scenario())
    runs.step(request(0))

    runs.step(request(1, run_id=1, fork=(0, 7)))

    trial_rng = runs.runs[1].members[0].rng
    expected = npc_rng(7, 0)
    assert trial_rng.random() == expected.random()


def test_the_same_trial_twice_makes_the_same_moves():
    def moves():
        runs = RunDispatcher(scenario())
        runs.step(request(0))
        return [runs.step(request(tick, run_id=1, fork=(0, 3) if tick == 1 else None)).actions[0].action
                for tick in range(1, 40)]

    assert moves() == moves()


def test_finished_trials_are_dropped_but_never_the_main_world():
    runs = RunDispatcher(scenario())
    runs.step(request(0))
    runs.step(request(1, run_id=1, fork=(0, 1)))
    runs.step(request(1, run_id=2, fork=(0, 2)))

    runs.step(request(2, finished=[1, 0]))

    assert set(runs.runs) == {0, 2}


def test_a_network_trial_is_frozen():
    torch = pytest.importorskip("torch")  # noqa: F841
    config = load_config(REPO_ROOT / "config" / "stage-3.yaml")
    network = dataclasses.replace(config.network, rollout_ticks=2, warmup_ticks=0)
    main = build_group(dataclasses.replace(config, kind="network", network=network), mode="train", fresh=True)
    main._save_path = None
    runs = RunDispatcher(main)
    runs.step(request(0))

    for tick in range(1, 6):
        runs.step(request(tick, run_id=1, fork=(0, 4) if tick == 1 else None))

    trial = runs.runs[1]
    assert trial._learning is False and trial._save_path is None
    assert trial.ppo.updates == 0
    assert main.ppo.updates == 0
