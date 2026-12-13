#!/usr/bin/env python3
"""Сингальский словарь подсказок из «A Word Frequency List for Sinhala» (NLPC, University of Moratuwa, CC BY 4.0).

  build_sinhala_wordlist.py <word_frequency_list_2M.zip> <папка dict> [--main 50000] [--more 150000] [--min 20]

Источник: https://github.com/nlpcuom/Word-Frequency-List-for-Sinhala (word_frequency_list_2M.zip, строки «слово POS число»).
Список FrequencyWords (OpenSubtitles) для сингальского непригоден: в нём у всех 12 000 слов потеряны огласовки
(«කරනව» вместо «කරනවා»), и после любой огласовки подсказок не было.

Пишет <папка>/si.txt — частые слова по убыванию частоты (как остальные dict/*.txt) и <папка>/si_more.txt — редкие
слова «слово место-в-base36» (как en_more.txt). Слова приводятся к NFC (ෙ + ා → ො — так их вводит клавиатура),
одно слово с разными частями речи складывается.
"""
import argparse
import collections
import io
import re
import sys
import unicodedata
import zipfile

# буква, затем буквы, огласовки и ZWJ только после ් (්‍ය, ්‍ර); ්+ZWJ проверяется первым
WORD = re.compile("^[අ-ෆ](?:්‍|[අ-ෆ්-ෟෲෳංඃ])*$")


def fragment(w):
    """«ක්», «ප්»: обрывок слова, разрезанного на ZWJ (ප්‍ර → ප් + ර) — отдельным словом не бывает."""
    return len(w) == 2 and w[1] == "\u0dca"


def counts(path):
    c = collections.Counter()
    with zipfile.ZipFile(path) as z:
        name = next(n for n in z.namelist() if n.endswith(".si"))
        with io.TextIOWrapper(z.open(name), encoding="utf-8", errors="replace") as f:
            for line in f:
                p = line.split()
                if len(p) < 2 or not p[-1].isdigit():
                    continue
                w = unicodedata.normalize("NFC", p[0])
                if WORD.match(w) and not fragment(w):
                    c[w] += int(p[-1])
    return c


def to36(n):
    s = ""
    while True:
        n, r = divmod(n, 36)
        s = "0123456789abcdefghijklmnopqrstuvwxyz"[r] + s
        if n == 0:
            return s


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("zip")
    ap.add_argument("out_dir")
    ap.add_argument("--main", type=int, default=50000)
    ap.add_argument("--more", type=int, default=150000)
    ap.add_argument("--min", type=int, default=20)
    a = ap.parse_args()
    c = counts(a.zip)
    ranked = [w for w, n in c.most_common() if n >= a.min]
    main_words = ranked[: a.main]
    more_words = ranked[a.main: a.main + a.more]
    with open(f"{a.out_dir}/si.txt", "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(main_words) + "\n")
    with open(f"{a.out_dir}/si_more.txt", "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(f"{w} {to36(i)}" for i, w in enumerate(more_words)) + "\n")
    print(f"{len(main_words)} частых + {len(more_words)} редких слов (из {len(c)} разных, порог {a.min})")


if __name__ == "__main__":
    main()
