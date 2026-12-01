"""Compare old Earth and Chunks3 traces produced from the same saved crash point."""
import argparse
import json
from pathlib import Path


def checkpoints(path):
    if not (path.parent / "COMPLETE").is_file():
        raise ValueError(f"Incomplete server run in {path.parent}")
    return [json.loads(line) for line in path.read_text().splitlines()]


def compare(old, current):
    labels = ["start", "disk-on-arrival", "verify.adopted"]
    labels += [f"verify.t{tick}" for tick in (*range(1, 13), 20, 30, 40)]
    labels += ["verify.closed"]
    for trace in (old, current):
        if [event["label"] for event in trace] != labels:
            raise ValueError("Expected all 19 aligned restart checkpoints in order")
    for previous, candidate in zip(old[1:], current[1:]):
        label = previous["label"]
        fields = ["tick", "gameTime", "liveEffects", "carrierScheduledBlockTicks", "carrierScheduledFluidTicks", "carrierDiagnostics"]
        if label != "verify.t40":
            fields.append("durableCubes")
        for field in fields:
            if previous[field] != candidate[field]:
                raise ValueError(f"{label}: {field} differs")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("old_trace", type=Path)
    parser.add_argument("candidate_trace", type=Path)
    args = parser.parse_args()
    compare(checkpoints(args.old_trace), checkpoints(args.candidate_trace))
