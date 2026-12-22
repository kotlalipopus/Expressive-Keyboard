"""Compare isolated PackAudit exports saved as before-*.tsv / after-*.tsv."""
import csv
from pathlib import Path
import sys


def load(root, tag, panel):
    lines = (root / f"{tag}-{panel}.tsv").read_text(encoding="utf-8-sig").splitlines()
    if not lines:
        raise ValueError(f"Empty {tag}-{panel}")
    return [line.split("\t") for line in lines]


def measure(row, panel):
    if panel == "gestures":
        return row[1] == row[2], row[1] != row[2]
    _, kind, target, typed, result = row
    if kind == "known":
        return result == "-", result != "-"
    return result == target, result not in (typed, target, "-")


def compare(root):
    output = []
    for panel in ["centered", "multilingual", "gestures"]:
        before, after = [load(root, tag, panel) for tag in ("before", "after")]
        if [x[:-1] for x in before] != [x[:-1] for x in after]:
            raise ValueError(f"Unpaired inputs for {panel}")
        totals = {}
        for a, b in zip(before, after):
            group = "swipe" if panel == "gestures" else a[1]
            old, bad_old = measure(a, panel)
            new, bad_new = measure(b, panel)
            counts = totals.setdefault((group, a[0]), [0]*5)
            for i, value in enumerate((1, old, new, bad_old, bad_new)):
                counts[i] += value
        for (group, code), counts in sorted(totals.items()):
            output.append([panel, group, code, *counts])
        for group in sorted({key[0] for key in totals}):
            blocks = [counts for (kind, _), counts in totals.items() if group == kind]
            print(panel, group, *(sum(v) for v in zip(*blocks)))
    with (root / "languages.csv").open("w", encoding="utf-8-sig", newline="") as out:
        writer = csv.writer(out)
        writer.writerow(["panel", "kind", "language", "n", "previous", "updated", "previousWrong", "updatedWrong"])
        writer.writerows(output)


if __name__ == "__main__":
    compare(Path(sys.argv[1]))
