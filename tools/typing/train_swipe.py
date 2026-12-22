"""Fine-tune a local SKNN v1 model on synthetic Russian/English gestures."""
import argparse
import itertools
from pathlib import Path
import struct

import numpy as np
import torch
from torch import nn
import torch.nn.functional as F

ROOT = Path(__file__).resolve().parents[2]
DEVICE = "cuda" if torch.cuda.is_available() else "cpu"
STEPS = 64
MAX_LEN = 13
ROWS = {"ru": ("йцукенгшщзх", "фывапролджэ", "ячсмитьбю"),
        "en": ("qwertyuiop", "asdfghjkl", "zxcvbnm")}


class Encoder(nn.Module):
    """Same tensor order and gates as swipekb/swipe_net.cpp."""
    def __init__(self, path):
        super().__init__()
        self.conv = nn.Sequential(nn.Conv1d(8, 96, 5, padding=2), nn.ReLU(),
                                  nn.Conv1d(96, 96, 5, padding=2), nn.ReLU())
        self.gru = nn.GRU(96, 128, num_layers=2, batch_first=True, bidirectional=True)
        self.state = nn.Linear(256, 32)
        self.key = nn.Linear(4, 32)
        self.point = nn.Linear(32, 1)
        self.blank = nn.Linear(256, 1)
        data = path.read_bytes()
        header = struct.unpack_from("<4s12I", data)
        self.shape = (STEPS, 8, 4, 2, 5, 128, 2, 32, 96, 96)
        if header[:2] != (b"SKNN", 1) or header[2] not in (0, 1) or header[3:] != self.shape:
            raise ValueError("Unexpected swipe model header")
        w = np.frombuffer(data, dtype="<f2" if header[2] else "<f4", offset=52).astype(np.float32)
        pos = 0
        with torch.no_grad():
            for p in self.parameters():
                p.copy_(torch.from_numpy(w[pos:pos+p.numel()]).reshape_as(p))
                pos += p.numel()
        assert pos == len(w)

    def save(self, path):
        weights = [p.detach().cpu().numpy().ravel() for p in self.parameters()]
        packed = np.concatenate(weights).astype("<f2")
        assert np.isfinite(packed).all()
        path.write_bytes(struct.pack("<4s12I", b"SKNN", 1, 1, *self.shape) + packed.tobytes())

    def forward(self, features, relative):
        x = self.conv(features.transpose(1, 2)).transpose(1, 2)
        h = self.gru(x)[0]
        scores = self.point(torch.tanh(self.state(h).unsqueeze(2) + self.key(relative))).squeeze(-1)
        return torch.cat((self.blank(h), scores), -1).log_softmax(-1)


class Gestures:
    def __init__(self, code):
        rows = ROWS[code]
        self.width = len(rows[0])
        coords = {c: (x + (self.width-len(row))/2, y) for y, row in enumerate(rows)
                  for x, c in enumerate(row)}
        self.keys = torch.tensor(list(coords.values()), device=DEVICE)
        labels = {c: i+1 for i, c in enumerate(coords)}
        words = (ROOT / f"app/src/main/assets/dict/{code}.txt").read_text(encoding="utf-8").split()
        excluded = (ROOT / f"app/src/test/resources/phrases_{code}.txt").read_text(encoding="utf-8")
        def encode(word):
            text = word.replace("ё", "е").replace("ъ", "ь").replace("'", "").replace("-", "")
            return tuple(labels.get(c, -1) for c, _ in itertools.groupby(text))
        seen = {encode(w.lower()) for w in excluded.split()}
        encoded = []
        for word in words:
            seq = encode(word)
            if seq not in seen and 2 <= len(seq) <= MAX_LEN and min(seq) > 0:
                encoded.append(seq + (0,) * (MAX_LEN - len(seq)))
                seen.add(seq)
        pool = torch.tensor(encoded, device=DEVICE)
        self.test = pool[::17]
        self.train = pool[torch.arange(len(pool), device=DEVICE) % 17 != 0]

    def batch(self, n, test=False):
        pool = self.test if test else self.train
        labels = pool[torch.randint(len(pool), (n,), device=DEVICE)]
        lengths = (labels > 0).sum(1)
        def rand(*shape):
            return torch.rand(n, *shape, device=DEVICE)
        pitch = 1.15 + rand(1) * 0.88
        width = 0.9 + rand(1) * 0.12
        scale = torch.cat((torch.ones_like(pitch), pitch), -1)[:, None]
        size = torch.cat((width, pitch * 0.9), -1)[:, None]
        keys = self.keys * scale + size / 2
        keys[:, :, 0] += (keys[:, :, 1] > 2 * pitch).float() * (self.keys[:, 0] - (self.width-1)/2) * (rand(1)-0.6) * 0.10
        canvas = torch.cat((self.width - 1 + width, pitch * 2.9), 1)
        anchors = keys.gather(1, (labels-1).clamp(min=0).unsqueeze(2).expand(-1, -1, 2))
        spread = 0.08 + rand(1, 1) * 0.37
        anchors += (torch.randn_like(anchors) * 0.87 + torch.randn_like(scale) * 0.6) * spread * scale
        last = (lengths-1)[:, None, None]
        idx = torch.arange(MAX_LEN, device=DEVICE)[None, :, None]
        anchors = anchors.gather(1, torch.minimum(idx, last).expand(-1, -1, 2))

        # Variable speed and rounded turns. Arc-length sampling below mirrors buildInput().
        pieces = 12
        t = torch.arange(pieces, device=DEVICE) / pieces
        ease = rand(1, 1, 1)
        u = t[None, None, :, None]
        u = u * (1 - ease) + u.square() * (3 - 2*u) * ease
        legs = anchors[:, 1:] - anchors[:, :-1]
        curve = (anchors[:, :-1, None] + legs[:, :, None] * u).flatten(1, 2)
        curve = torch.cat((curve, anchors[:, -1:]), dim=1)
        radius = int(torch.randint(1, 6, ()).item())
        smooth = F.avg_pool1d(F.pad(curve.transpose(1, 2), (radius, radius), mode="replicate"),
                              radius * 2 + 1, stride=1).transpose(1, 2)
        end = last * pieces
        k = torch.arange(curve.size(1), device=DEVICE)[None, :, None]
        smooth += 0.018 * torch.randn_like(smooth)
        curve = torch.where(k == 0, anchors[:, :1], torch.where(k >= end, anchors[:, -1:], smooth))
        duration = (38 + legs.norm(dim=-1) * (10 + 26 * rand(1))) * (0.72 + 0.56 * rand(MAX_LEN - 1))
        times = torch.cat((torch.zeros_like(duration[:, :1]),
                           (duration/pieces).repeat_interleave(pieces, 1).cumsum(1)), dim=1)
        distances = F.pad(curve.diff(dim=1).norm(dim=-1).cumsum(1), (1, 0))
        fraction = torch.linspace(0, 1, STEPS, device=DEVICE)
        target = distances[:, -1:] * fraction
        right = torch.searchsorted(distances, target).clamp(1, curve.size(1) - 1)
        lo = distances.gather(1, right-1)
        ratio = (target - lo) / (distances.gather(1, right) - lo).clamp(min=1e-6)
        xyz = torch.cat((curve, times.unsqueeze(-1)), -1)
        steps = right.unsqueeze(-1).expand(-1, -1, 3)
        samples = torch.lerp(xyz.gather(1, steps-1), xyz.gather(1, steps), ratio.unsqueeze(-1))
        pos = samples[:, :, :2]
        delta = F.pad(samples.diff(dim=1), (0, 0, 1, 0))
        features = torch.cat((pos/canvas[:, None], delta[:, :, :2], delta[:, :, 2:].clamp(min=0).log1p()/4,
                              fraction[None, :, None].expand(n, -1, -1), delta[:, :, :2].norm(dim=-1, keepdim=True)/2,
                              distances[:, -1:, None].log1p().expand(-1, STEPS, -1)/3), dim=2)
        rel = pos[:, :, None, :] - keys[:, None, :, :]
        return features, torch.cat((rel, size[:, None].expand_as(rel)), dim=-1), labels, lengths


def cost(net, batch):
    features, rel, labels, lengths = batch
    probs = net(features, rel)
    return F.ctc_loss(probs.transpose(0, 1), labels, torch.full_like(lengths, STEPS), lengths)


@torch.no_grad()
def reference_scores(path):
    """Reference for tools/typing/check_swipe.cpp, using PyTorch on CPU."""
    x = torch.linspace(0.125, 0.875, STEPS, dtype=torch.float64)
    dx = torch.full_like(x, 3 / (STEPS - 1))
    dx[0] = 0
    dt = torch.full_like(x, 4)
    dt[0] = 0
    features = torch.stack((x, torch.full_like(x, 0.5), dx, torch.zeros_like(x),
                            dt.log1p() / 4, (x - 0.125) / 0.75, dx / 2,
                            torch.full_like(x, np.log(4) / 3)), -1).float()
    relative = torch.zeros(STEPS, 4, 4)
    relative[:, :, 0] = (4 * x.float())[:, None] - (torch.arange(4) + 0.5)
    relative[:, :, 2:] = 1
    return Encoder(path)(features[None], relative[None])[0, [0, 16, 32, 63]]


def run(args):
    torch.manual_seed(49381)
    torch.set_num_threads(3)
    net = Encoder(args.source).to(DEVICE)
    streams = [Gestures(code) for code in ROWS]
    checks = [[s.batch(96, True) for _ in range(3)] for s in streams]
    optimizer = torch.optim.AdamW(net.parameters(), lr=0.00023, weight_decay=0.004)
    schedule = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, args.steps, eta_min=0.000025)
    best = None
    for step in range(args.steps + 1):
        if step % 100 == 0 or step == args.steps:
            with torch.no_grad():
                scores = [float(torch.stack([cost(net, b) for b in group]).mean()) for group in checks]
                print(step, "RU/EN held-out CTC loss", scores, flush=True)
                if best is None or sum(scores) < sum(best):
                    net.save(args.target)
                    best = scores
        if step == args.steps:
            break
        optimizer.zero_grad(set_to_none=True)
        loss = cost(net, streams[step % 2].batch(args.batch_size))
        loss.backward()
        nn.utils.clip_grad_norm_(net.parameters(), 3.0, error_if_nonfinite=True)
        optimizer.step()
        schedule.step()
    Encoder(args.target)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("target", type=Path)
    parser.add_argument("--steps", type=int, default=1200)
    parser.add_argument("--batch-size", type=int, default=96)
    run(parser.parse_args())
