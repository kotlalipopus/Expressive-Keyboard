"""Reproduce the English isolated-word ranking fit. Input is local FUTO train, never test."""
import argparse
import json
import random

from prepare import BASE, traces


def prepare():
    keys = json.loads((BASE / "layout").read_text())["keys"]
    with (BASE / "keys.txt").open("w", encoding="utf-8") as out:
        for key in keys:
            print(key["letter"], key["cx"] * 1000, key["cy"] * 1000, file=out)
    records = random.Random(69).sample(list(traces("train")), 3200)
    (BASE / "calibration.txt").write_text("\n".join(records) + "\n", encoding="utf-8")


def fit():
    import numpy as np
    from scipy.optimize import minimize

    rows = np.loadtxt(BASE / "candidates.txt")
    groups, expected, *features = rows.T
    start = np.r_[0, np.flatnonzero(np.diff(groups)) + 1]
    # The reranker can only learn from gestures with the target in its short list.
    available = np.add.reduceat(expected, start) == 1
    keep = available[np.cumsum(np.r_[0, np.diff(groups) != 0])]
    groups, expected = groups[keep], expected[keep]
    x = np.stack(features, axis=1)[keep]
    start = np.r_[0, np.flatnonzero(np.diff(groups)) + 1]
    idx = np.cumsum(np.r_[0, np.diff(groups) != 0])

    def loss(weights):
        logits = -x @ weights
        peak = np.maximum.reduceat(logits, start)
        raw = np.exp(logits - peak[idx])
        z = np.add.reduceat(raw, start)
        value = (np.log(z) + peak).sum() - logits @ expected + .3 * weights @ weights
        return value, (expected - raw / z[idx]) @ x + .6 * weights

    result = minimize(loss, np.full(x.shape[1], .3), jac=True, method="L-BFGS-B",
                      bounds=[(0, None)] * x.shape[1])
    if not result.success:
        raise RuntimeError(result.message)
    print("Training groups", len(start))
    print("cost, prior, CTC gap, negative evidence, distance x14, missing CTC")
    print(np.round(result.x, 3))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--fit", action="store_true")
    if parser.parse_args().fit:
        fit()
    else:
        prepare()
