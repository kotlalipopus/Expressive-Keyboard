"""Summarize paired results from test.replay. Latency uses only correct final words."""
from collections import defaultdict
from pathlib import Path
from statistics import mean, median
import math
import sys


def load(filename, expected=(64, 160)):
    raw = Path(filename).read_bytes()
    text = raw.decode("utf-16" if raw.startswith(b"\xff\xfe") else "utf-8-sig")
    if "INSTRUMENTATION_CODE: -1" not in text:
        raise ValueError(f"Incomplete run {filename}")
    rows = {}
    for line in text.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: trial="):
            idx, target, result, ms = line.split("trial=", 1)[1].split("|")
            if idx in rows:
                raise ValueError(f"Duplicate trace {idx}")
            rows[idx] = (target.lower(), result.lower(), int(ms))
    if len(rows) not in expected:
        raise ValueError(f"Expected {expected} trials, found {len(rows)}")
    return rows


def by_word(rows):
    # Score each distinct target once, averaging the repetitions of that target.
    outcomes = defaultdict(list)
    for target, result, _ in rows.values():
        outcomes[target].append(target == result)
    return len(outcomes), mean(mean(group) for group in outcomes.values())


def stats(times):
    if not times:
        return "no timings"
    return f"n={len(times)}, median={median(times)}ms, p95={sorted(times)[math.ceil(len(times)*.95)-1]}ms"


if __name__ == "__main__":
    left, right = [load(p) for p in sys.argv[1:]]
    if {k: v[0] for k, v in left.items()} != {k: v[0] for k, v in right.items()}:
        raise ValueError("Mismatched traces")
    common = set(left)
    for name, result in zip(sys.argv[1:], [left, right]):
        ok = {k for k, (w, actual, _) in result.items() if w == actual}
        print(name, f"{len(ok)}/{len(result)} ({100*len(ok)/len(result):.2f}%)")
        count, score = by_word(result)
        print(f"Equal weight for each of {count} words: {score:.2%}")
        common &= {k for k in ok if result[k][2] >= 0}
    wins = [0, 0]
    for key, (target, guess, _) in left.items():
        first = target == guess
        second = target == right[key][1]
        if first != second:
            wins[int(second)] += 1
    n = sum(wins)
    p = min(1., 2 * sum(math.comb(n, k) for k in range(min(wins) + 1)) / (2 ** n))
    print("Only first / only second correct:", *wins, f"exact McNemar p={p:.4f}")
    print("Both correct with a measured edit after release")
    if common:
        print("Median paired difference (ms)", median(left[i][2] - right[i][2] for i in common))
    for result in [left, right]:
        print(stats([result[i][2] for i in common]))
