"""Validate a head-to-head run against its ordered inputs, including misses."""
from pathlib import Path
import math
import sys
import csv
import random
from collections import defaultdict
from statistics import median
from score import by_word, load, stats


def interval(hits, n):
    z = 1.959964
    center = (hits + z*z/2) / (n + z*z)
    half = z * math.sqrt(hits * (n-hits)/n + z*z/4) / (n + z*z)
    return f"{100*(center-half):.1f}..{100*(center+half):.1f}"


def paired_words(keys, targets, a, b):
    # Resample whole targets so ten gestures for one word don't count
    # as ten independent words. The same draw is used for both IMEs.
    diffs = defaultdict(list)
    for k in keys:
        diffs[targets[k][0]].append(int(k in b) - int(k in a))
    gains = [sum(v)/len(v) for v in diffs.values()]
    n = len(gains)
    rng = random.Random(5749)
    draws = sorted(100*sum(rng.choices(gains, k=n))/n for _ in range(10000))
    return f"equal word delta pp {100*sum(gains)/n:+.2f}, paired word bootstrap95% [{draws[249]:+.2f}, {draws[9749]:+.2f}]"


def compare(asset, logs):
    rows = [line.split() for line in asset.read_text(encoding="utf-8").splitlines()]
    targets = [(r[0], r[1].lower()) for r in rows]
    if len(set(i for i, _ in targets)) != len(rows):
        raise ValueError("Duplicate input trial")
    runs = [load(log, (len(rows),)) for log in logs]
    for run in runs:
        if [(i, w) for i, (w, _, _) in run.items()] != targets:
            raise ValueError("Unpaired or reordered tests")
    typed = {}
    if rows[0][2] == "tap":
        from prepare_benchmark import en_taps, ru_taps
        cases = en_taps if asset.stem == "entap" else ru_taps
        if [case.split("=")[-1] for case in cases] != [w for k,w in targets]:
            raise ValueError("Tap labels have changed")
        typed = {k: case.split("=")[0] for (k,_),case in zip(targets,cases)}
    groups = ["typo", "keep"] if typed else [""]
    with (logs[-1].parent / (asset.stem + "-paired.csv")).open("w", newline="", encoding="utf-8-sig") as f:
        writer = csv.writer(f)
        writer.writerow(["index", "target", "typed"] + [col for log in logs for col in [log.stem, log.stem+"_ms"]])
        for i, goal in targets:
            writer.writerow([i, goal, typed.get(i, "")] + [v for run in runs for v in run[i][1:]])
    for group in groups:
        keys = [k for k, _ in targets if k.startswith(group)]
        ok = [{k for k in keys if run[k][0] == run[k][1]} for run in runs]
        print(asset.stem, group, "n", len(keys), "unique", len({runs[0][i][0] for i in keys}))
        for log, run, hit in zip(logs, runs, ok):
            equal = by_word({k: run[k] for k in keys})[1]
            if group == "typo":
                changed_wrong = sum(run[k][1] not in (typed[k], run[k][0]) for k in keys)
                print(log.stem, "changed to wrong word", changed_wrong)
            print(log.stem, len(hit), f"equal={equal:.2%}", "Wilson95%", interval(len(hit),len(keys)),
                  "empty", sum(not run[k][1] for k in keys))
        for i in range(len(runs)-1):
            a, b = ok[i], ok[-1]
            x, y = len(a-b), len(b-a)
            n = x+y
            p = min(1., 2 * sum(math.comb(n,k) for k in range(min(x,y)+1))/(2**n))
            measured = [k for k in a & b if min(runs[i][k][2], runs[-1][k][2]) >= 0]
            print(logs[i].stem, "vs", logs[-1].stem, "only correct", x, y, f"exact McNemar p={p:.6g}")
            if len({runs[0][k][0] for k in keys}) < len(keys):
                print(paired_words(keys, runs[0], a, b))
            if measured:
                for run in (runs[i], runs[-1]):
                    print(stats([run[k][2] for k in measured]))
                print("median paired delta ms",median(runs[-1][k][2] - runs[i][k][2] for k in measured))


if __name__ == "__main__":
    if len(sys.argv) < 4:
        raise SystemExit("compare.py panel.txt baseline.log [other.log] candidate.log")
    compare(Path(sys.argv[1]), [Path(p) for p in sys.argv[2:]])
