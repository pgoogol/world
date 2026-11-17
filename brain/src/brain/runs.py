"""Stage 4: one brains server for several copies of a world.

The judge runs trials: copies of the main world (run 0), each with its own brains. The first request
of a new run carries a Fork: the run starts with a copy of another run's brains as they are at that
moment (with everything the NPCs remember), reseeded, frozen and never saved. Finished runs are dropped.
"""

import copy

from brain.proto import brain_pb2 as pb


class RunDispatcher:
    def __init__(self, main):
        self.runs = {0: main}

    @property
    def main(self):
        return self.runs[0]

    def step(self, request: pb.StepRequest) -> pb.StepResponse:
        for run_id in request.finished_run_ids:
            if run_id != 0:
                self.runs.pop(run_id, None)
        group = self.runs.get(request.run_id)
        if group is None:
            group = self.runs[request.run_id] = self._fork(request)
        return group.step(request)

    def save(self) -> None:
        self.main.save()

    def _fork(self, request: pb.StepRequest):
        if not request.HasField("fork"):
            raise ValueError(f"Run {request.run_id} is new but its first request has no fork")
        source = self.runs.get(request.fork.from_run_id)
        if source is None:
            raise ValueError(f"Run {request.run_id} forks from run {request.fork.from_run_id}, which does not exist")
        group = copy.deepcopy(source)
        # A trial learns nothing and saves nothing; it only differs from its source in its luck.
        freeze = getattr(group, "freeze", None)
        if freeze is not None:
            freeze()
        reseed = getattr(group, "reseed", None)
        if reseed is not None:
            reseed(request.fork.seed)
        return group
