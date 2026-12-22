"""Reproduce the fixed, public FUTO test subset used in the emulator. No device input."""
import argparse
import gzip
from itertools import groupby
import json
import math
from pathlib import Path
import random

ROOT = Path(__file__).resolve().parents[3]
BASE = ROOT / "build/real"


def traces(split="test"):
    keys = {k["letter"] for k in json.loads((BASE / "layout").read_text())["keys"]}
    for file in sorted((BASE / "data").glob(split + ".jsonl.*.gz")):
        with gzip.open(file, "rt", encoding="utf-8") as lines:
            for line in lines:
                word, aspect, points = json.loads(line)
                letters = word.lower().replace("'", "").replace("-", "")
                seq = [c for c, _ in groupby(letters)]
                if not (2 <= len(seq) <= 13 and all(c in keys for c in seq)
                        and 0.1 < aspect < 1 and 3 <= len(points) <= 1500):
                    continue
                if not all(math.isfinite(x) for p in points for x in p) or not 20 <= points[-1][2] <= 9000:
                    continue
                length = sum(math.hypot((a[0]-b[0])*10, (a[1]-b[1])*10*aspect)
                             for a, b in zip(points, points[1:]))
                if length >= .35:
                    yield " ".join([word.lower(), str(aspect)] + [str(v) for p in points for v in p])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--second", action="store_true", help="160 records outside the initial set of 64")
    args = parser.parse_args()
    data = list(traces())
    if len(data) != 1284:
        raise ValueError(f"Expected 1284 test traces. Found {len(data)}. Check the FUTO data version.")
    ids = random.Random(42).sample(range(len(data)), 64)
    if args.second:
        remaining = sorted(set(range(len(data))) - set(ids))
        ids = random.Random(2027).sample(remaining, 160)
    dest = ROOT / "build/advance/fixture/assets/traces.txt"
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_bytes("".join(f"{i} {data[i]}\n" for i in ids).encode("utf-8"))
