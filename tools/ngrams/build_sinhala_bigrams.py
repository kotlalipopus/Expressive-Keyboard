#!/usr/bin/env python3
"""Сингальские пары слов для подсказки следующего слова — из предложений Leipzig Corpora Collection (CC BY 4.0).

  build_sinhala_bigrams.py <выход si_bi.txt> <корпус.tar.gz> [<корпус.tar.gz> …] [--top 12] [--min 2]

Корпуса: https://downloads.wortschatz-leipzig.de/corpora/sin_wikipedia_{2011,2014,2016,2021}_100K.tar.gz
(других сингальских у Лейпцига нет). Одинаковые предложения разных лет считаются один раз.
Словарь — dict/si.txt: первое слово пары среди 30 000 самых частых, второе — среди всех 50 000.
Пара — только два сингальских слова подряд: знак препинания, цифра или латиница рвут цепочку.

Формат как у ru_bi.txt: «слово следующее/вес …», вес — round(-2·ln P(следующее | слово)), по возрастанию веса.
"""
import argparse
import collections
import io
import math
import os
import re
import sys
import tarfile
import unicodedata

ASSETS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "assets", "dict")
PREV_WORDS = 30000
# ්+ZWJ проверяется первым, иначе «ප්‍රකාශ» рвётся на «ප්» и «රකාශ»
WORD = "[අ-ෆ](?:්‍|[අ-ෆ්-ෟෲෳංඃ])*"
TOKEN = re.compile(f"({WORD})|\\S")


def sentences(paths):
    seen = set()
    for p in paths:
        with tarfile.open(p, "r:gz") as t:
            for m in t:
                if not m.name.endswith("-sentences.txt"):
                    continue
                with io.TextIOWrapper(t.extractfile(m), encoding="utf-8", errors="replace") as f:
                    for line in f:
                        s = unicodedata.normalize("NFC", line.split("\t", 1)[-1].strip())
                        h = hash(s)
                        if s and h not in seen:
                            seen.add(h)
                            yield s


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("corpora", nargs="+")
    ap.add_argument("--top", type=int, default=12)
    ap.add_argument("--min", type=int, default=2)
    a = ap.parse_args()
    with open(os.path.join(ASSETS, "si.txt"), encoding="utf-8") as f:
        words = [w.strip() for w in f if w.strip()]
    prev_vocab, next_vocab = set(words[:PREV_WORDS]), set(words)

    left = collections.Counter()      # сколько раз слово стояло перед другим сингальским словом
    pairs = collections.Counter()
    n = 0
    for s in sentences(a.corpora):
        n += 1
        prev = None
        for m in TOKEN.finditer(s):
            w = m.group(1)
            if w is None:
                prev = None
                continue
            if prev is not None and prev in prev_vocab:
                left[prev] += 1
                if w in next_vocab:
                    pairs[(prev, w)] += 1
            prev = w

    rows = collections.defaultdict(list)
    for (p, w), c in pairs.items():
        if c >= a.min:
            rows[p].append((w, c))
    out = []
    for p in sorted(rows, key=lambda x: -left[x]):
        best = sorted(rows[p], key=lambda x: -x[1])[: a.top]
        cells = [f"{w}/{min(127, round(-2 * math.log(c / left[p])))}" for w, c in best]
        out.append(p + " " + " ".join(cells))
    with open(a.out, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out) + "\n")
    print(f"{n} предложений, {len(out)} слов с продолжениями, {sum(len(r.split()) - 1 for r in out)} пар")


if __name__ == "__main__":
    main()
