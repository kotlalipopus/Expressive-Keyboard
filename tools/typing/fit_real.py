"""Fine-tune a SKNN v1 encoder on FUTO Swipe and synthetic RU/EN batches."""
import argparse
import gzip
from itertools import groupby
import json
from pathlib import Path
import numpy as np
import torch
from train_swipe import DEVICE, Encoder, Gestures, MAX_LEN, STEPS, cost


class Recorded:
    def __init__(self, base, split):
        keys = json.loads((base / "layout").read_text())["keys"]
        labels = {key["letter"]: i + 1 for i, key in enumerate(keys)}
        self.keys = torch.tensor([[k["cx"], k["cy"], k["rx"] * 2, k["ry"] * 2] for k in keys], device=DEVICE)
        records = []
        f = np.linspace(0, 1, STEPS)
        for file in sorted((base / "data").glob(split + ".jsonl.*.gz")):
            with gzip.open(file, "rt", encoding="utf-8") as lines:
                for line in lines:
                    word, aspect, points = json.loads(line)
                    word = word.lower().replace("'", "").replace("-", "")
                    seq = [labels.get(c, -1) for c, _ in groupby(word)]
                    if not (2 <= len(seq) <= MAX_LEN and min(seq) > 0 and
                            0.1 < aspect < 1 and 3 <= len(points) <= 1500):
                        continue
                    a = np.array(points)
                    if not np.isfinite(a).all() or not (20 <= a[-1, 2] <= 9000):
                        continue
                    a[:, 0] *= 10
                    a[:, 1] *= 10 * aspect
                    s = np.r_[0, np.hypot(*np.diff(a[:, :2], axis=0).T).cumsum()]
                    if s[-1] < .35:
                        continue
                    sample = np.stack([np.interp(f * s[-1], s, col) for col in a.T], axis=1)
                    sample[0] = a[0]
                    records.append((sample, aspect, seq + [0]*(MAX_LEN-len(seq))))
        a, aspect, labels = zip(*records)
        self.samples = torch.tensor(np.stack(a), dtype=torch.float, device=DEVICE)
        self.aspect = torch.tensor(aspect, device=DEVICE)
        self.labels = torch.tensor(labels, device=DEVICE)
        print(split, len(records), flush=True)

    def batch(self, indices):
        xyz = self.samples[indices]
        labels = self.labels[indices]
        u = torch.stack([torch.full_like(self.aspect[indices], 10), 10*self.aspect[indices]], -1)
        pos = xyz[:, :, :2]
        delta = xyz.diff(dim=1, prepend=xyz[:, :1])
        lengths = delta[:, :, :2].norm(dim=2, keepdim=True)
        fraction = torch.linspace(0, 1, STEPS, device=DEVICE)[None, :, None]
        features = torch.cat((pos/u[:, None], delta[:, :, :2], delta[:, :, 2:].clamp(min=0).log1p()/4,
                              fraction.expand(len(xyz), -1, -1), lengths/2,
                              lengths.sum(1, keepdim=True).log1p().expand(-1, STEPS, -1)/3), dim=2)
        keys = self.keys[None] * u[:, None].repeat(1, 1, 2)
        rel = pos[:, :, None] - keys[:, None, :, :2]
        return features, torch.cat([rel, keys[:, None, :, 2:].expand_as(rel)], -1), labels, (labels > 0).sum(1)


@torch.no_grad()
def evaluate(net, data):
    loss = 0.
    exact = 0
    count = len(data.labels)
    for i in range(0, count, 96):
        batch = data.batch(slice(i, i + 96))
        loss += cost(net, batch).item()*len(batch[0])
        predicted = net(*batch[:2]).argmax(-1).tolist()
        for row, expected in zip(predicted, batch[2].tolist()):
            exact += [v for v, _ in groupby(row) if v] == [v for v in expected if v]
    return round(loss/count, 5), exact, count


def run(args):
    torch.manual_seed(715)
    torch.set_num_threads(3)
    model = Encoder(args.source).to(DEVICE)
    test = Recorded(args.base, "test")
    print("before test", evaluate(model, test), flush=True)
    data = Recorded(args.base, "train")
    dev = Recorded(args.base, "dev")
    ru, en = Gestures("ru"), Gestures("en")
    check = [s.batch(96, True) for s in (ru, en) for _ in range(5)]
    batches = torch.randperm(len(data.labels), device=DEVICE).split(96)
    opt = torch.optim.AdamW(model.parameters(), lr=0.000075, weight_decay=.003)
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(opt, len(batches), eta_min=.00001)
    best = float("inf")
    for step in range(len(batches)+1):
        if step % 50 == 0 or step == len(batches):
            with torch.no_grad():
                dv = evaluate(model, dev)
                syn = [torch.stack([cost(model,b) for b in group]).mean().item() for group in (check[:5],check[5:])]
                score = dv[0] + sum(syn)*.75
                print(step, "dev", dv, "synthetic", syn, flush=True)
                if score < best:
                    model.save(args.target)
                    best = score
        if step == len(batches):
            break
        opt.zero_grad(set_to_none=True)
        err = .55*cost(model, data.batch(batches[step])) + .30*cost(model, ru.batch(64)) + .15*cost(model,en.batch(32))
        err.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 3., error_if_nonfinite=True)
        opt.step()
        scheduler.step()
    print("after test", evaluate(Encoder(args.target).to(DEVICE), test), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for name in ("source", "target", "base"):
        parser.add_argument(name, type=Path)
    run(parser.parse_args())
