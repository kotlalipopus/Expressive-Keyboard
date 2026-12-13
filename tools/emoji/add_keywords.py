"""
Adds emoji names and keywords of another language from Unicode CLDR to an existing emoji.txt,
without rebuilding the catalog or the style sheets.

  python -I tools/emoji/add_keywords.py <annotations.json> <annotationsDerived.json> app/src/main/assets/emoji/emoji.txt

The two JSON files come from the npm packages cldr-annotations-full and cldr-annotations-derived-full
(annotations/<lang>/annotations.json and annotationsDerived/<lang>/annotations.json), Unicode License v3.

The words go to the end of the keyword column (the 5th), so the file format and the sprite numbering stay
the same: search and emoji suggestions read every word of that column. Running it again adds nothing new.
"""
import json
import sys

SKIN = {0x1F3FB, 0x1F3FC, 0x1F3FD, 0x1F3FE, 0x1F3FF}


def key(s):
    return "-".join("%X" % ord(c) for c in s if ord(c) != 0xFE0F)


def load(path, root):
    data = json.load(open(path, encoding="utf8"))[root]["annotations"]
    return {key(e): v.get("tts", []) + v.get("default", []) for e, v in data.items()}


def clean(w):
    return w.replace("\t", " ").replace("\n", " ").replace("|", " ").strip(" .,;:").lower()


def main(ann, der, catalog):
    words = load(der, "annotationsDerived")
    words.update(load(ann, "annotations"))
    lines = open(catalog, encoding="utf8").read().split("\n")
    added = 0
    out = []
    for line in lines:
        p = line.split("\t")
        if len(p) < 5 or (line.startswith("#") and "\t" not in line):
            out.append(line)
            continue
        extra = words.get(key(p[0]))
        if extra is None:
            # tone variants carry no words of their own: try the base without the skin tone
            extra = words.get(key("".join(c for c in p[0] if ord(c) not in SKIN)), [])
        have = [w for w in p[4].split(" | ") if w]
        seen = set(have)
        for w in extra:
            w = clean(w)
            if w and not w.isdigit() and w not in seen:
                seen.add(w)
                have.append(w)
                added += 1
        p[4] = " | ".join(have)
        out.append("\t".join(p))
    with open(catalog, "w", encoding="utf8", newline="\n") as f:
        f.write("\n".join(out))
    print("words added:", added)


if __name__ == "__main__":
    main(*sys.argv[1:4])
