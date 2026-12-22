"""Build offline vocabulary and n-gram packs. No device input is used."""
import bz2
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
import gzip
import hashlib
import json
from pathlib import Path
import re
import sys
import time
import unicodedata

import requests

ROOT = Path(__file__).resolve().parents[2]
CACHE = ROOT / "build/real/corpora"
OUTPUT = ROOT / "build/real/assets/typing/v1"
FREQ = "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018"
TATOEBA = "https://downloads.tatoeba.org/exports/per_language"
# Codes used by FrequencyWords and the keyboard, excluding bundled RU and EN.
FREQUENCY = set("af ar bg bn br bs ca cs da de el eo es et eu fa fi fr gl he hi hr hu hy id is it ka kk ko lt lv mk ml ms nl no pl pt ro si sk sl sq sr sv ta te th tl tr uk ur vi".split())
# Explicit local-to-corpus codes. No fallback to a related language.
CODES = dict(s.split("=") for s in """
uk=ukr be=bel kk=kaz ky=kir tg=tgk tt=tat ba=bak mn=mon bg=bul sr=srp mk=mkd
de=deu fr=fra es=spa it=ita pt=por nl=nld pl=pol cs=ces sk=slk sl=slv hr=hrv bs=bos sq=sqi hu=hun ro=ron tr=tur
az=aze uz=uzb sv=swe fi=fin no=nob da=dan is=isl et=est lv=lav lt=lit ca=cat eu=eus gl=glg eo=epo mt=mlt ga=gle cy=cym
af=afr id=ind ms=msa tl=tgl sw=swa vi=vie el=ell ka=kat hy=hye he=heb ar=ara fa=pes ur=urd hi=hin mr=mar ne=nep th=tha
my=mya km=khm lo=lao si=sin ps=pus ckb=ckb ug=uig cv=chv sah=sah os=oss ce=che kbd=kbd av=ava udm=udm mhr=mhr kv=kom bua=bua
tyv=tyv kjh=kjh crh=crh gag=gag oc=oci co=cos ast=ast rm=roh sc=srd rw=kin sn=sna ny=nya st=sot tn=tsn ig=ibo om=orm ln=lin
ak=aka ee=ewe ff=ful bm=bam wo=wol kab=kab hmn=hmn sm=smo to=ton fj=fij qu=que gn=grn bn=ben pa=pan gu=guj or=ori ta=tam te=tel
kn=kan ml=mal br=bre la=lat lb=ltz fy=fry fo=fao gd=gla ht=hat mi=mri haw=haw so=som yo=yor ha=hau zu=zul xh=xho jv=jav su=sun
ceb=ceb mg=mlg tk=tuk ku=kur ti=tir myv=myv mdf=mdf xal=xal alt=alt krc=krc kum=kum nog=nog ady=ady inh=inh lez=lez dar=dar
lbe=lbe tab=tab ab=abk kaa=kaa hsb=hsb dsb=dsb szl=szl csb=csb se=sme kl=kal wa=wln li=lim scn=scn vec=vec fur=fur lij=lij an=arg
ia=ina io=ido lg=lug rn=run ki=kik nso=nso ss=ssw ve=ven ts=tso sg=sag kg=kon tpi=tpi bi=bis ty=tah ch=cha ay=aym nah=nah pap=pap
sd=snd dv=div bo=bod yi=yid sa=san mai=mai as=asm ko=kor
""".split())


def fetch(pair):
    key, url = pair
    dest = CACHE / key
    if dest.exists():
        return
    for attempt in range(3):
        try:
            with requests.get(url, timeout=30, stream=True) as response:
                if response.status_code == 404:
                    break
                response.raise_for_status()
                if key.endswith(".bz2"):
                    # Stop after the first few complete bzip2 blocks.
                    buf = bytearray()
                    for chunk in response.iter_content(65536):
                        buf.extend(chunk)
                        if len(buf) >= 800000:
                            break
                    if not buf.startswith(b"BZh"):
                        raise ValueError("Non-bzip2 response")
                else:
                    buf = response.content
                    if b"<html" in buf[:200]:
                        raise ValueError("Non-dictionary response")
                dest.write_bytes(buf)
                print(key, len(buf), flush=True)
                return
        except (requests.RequestException, ValueError):
            time.sleep(2 + attempt)
    print("unavailable", key, flush=True)


def collect():
    CACHE.mkdir(parents=True, exist_ok=True)
    index = requests.get(TATOEBA + "/", timeout=20)
    index.raise_for_status()
    langs = set(re.findall('href="([a-z]{3})/"', index.text))
    jobs = [(c+".txt", f"{FREQ}/{c}/{c}_50k.txt") for c in sorted(FREQUENCY)]
    jobs += [(c+".bz2", f"{TATOEBA}/{iso}/{iso}_sentences_detailed.tsv.bz2")
             for c, iso in CODES.items() if iso in langs]
    with ThreadPoolExecutor(4) as pool:
        list(pool.map(fetch, jobs))
        fallback = [(c+".txt", f"{FREQ}/{c}/{c}_full.txt") for c in sorted(FREQUENCY)
                    if not (CACHE/(c+".txt")).exists()]
        list(pool.map(fetch, fallback))


if __name__ == "__main__" and "fetch" in sys.argv:
    collect()

def normalize(code, text):
    if code in ("tr","az"):
        text = text.replace("I","ı").replace("İ","i")
    text = unicodedata.normalize("NFC", text.lower()).replace("’","'").replace("ʼ","'")
    if code == "ro":
        text = text.translate(str.maketrans("şţ","șț"))
    return text


def words(text):
    token = ""
    for ch in text + " ":
        if ch.isalpha() or (token and (ch in "'-\u200c" or unicodedata.category(ch).startswith("M"))):
            token += ch
        elif token:
            token = token.rstrip("'-\u200c")
            if 1 <= len(token) <= 32:
                yield token
            token = ""


def tables(rows, ranks, limit):
    grouped = defaultdict(list)
    for pair,count in rows.most_common():
        if count < 3:
            break
        if not all(w in ranks for w in pair):
            continue
        key = " ".join(pair[:-1])
        if len(grouped[key]) < 8:
            grouped[key].append((pair[-1],count))
        if len(grouped)>=limit:
            break
    import math
    lines = []
    for key, entries in grouped.items():
        total = sum(v for _, v in entries)
        # Sparse samples must not give an accidental pair probability 1.
        denom = 3*total+70
        line = " ".join(w+"/"+str(max(6,round(2*math.log(denom/v)))) for w,v in entries)
        lines.append(key+" "+line)
    return "\n".join(sorted(lines))


def build(code):
    counts, bi, tri, credits = Counter(), Counter(), Counter(), set()
    freq = CACHE/(code+".txt")
    tat = CACHE/(code+".bz2")
    if tat.exists():
        raw = bz2.BZ2Decompressor().decompress(tat.read_bytes(),max_length=5_000_000)
        for line in raw.decode("utf-8","ignore").splitlines()[:55000]:
            fields=line.split("\t")
            if len(fields)<4:
                continue
            _,_,sentence,author=fields[:4]
            if author and author!="\\N":
                credits.add(author)
            tokens = list(words(normalize(code,sentence)))
            counts.update(tokens)
            bi.update(zip(tokens,tokens[1:]))
            tri.update(zip(tokens,tokens[1:],tokens[2:]))
    vocab = {}
    if freq.exists():
        for line in freq.read_text(encoding="utf-8-sig").splitlines():
            if len(vocab)>=50000:
                break
            w=normalize(code,line.split(" ")[0])
            if list(words(w))==[w]:
                vocab[w]=None
    # Corpus-only packs require repeated evidence. Too-small lists stay disabled.
    for w,n in counts.most_common():
        if n<2 or len(vocab)>=50000:
            break
        vocab[w]=None
    if len(vocab)<500:
        return
    a,b=tables(bi,vocab,3500),tables(tri,vocab,1500)
    payload = ("\n".join(vocab)+"\n#2\n"+a+"\n#3\n"+b+"\n").encode()
    binary = gzip.compress(payload,mtime=0)
    assert len(payload)<4_000_000 and len(binary)<1_000_000
    sha=hashlib.sha256(binary).hexdigest()
    filename=code+"-"+sha[:16]+".pack"
    (OUTPUT/filename).write_bytes(binary)
    if credits:
        (OUTPUT/(code+"-credits.txt")).write_text("Tatoeba contributors (CC BY 2.0 FR)\n"+"\n".join(sorted(credits)),encoding="utf-8")
    print(code,len(vocab),len(binary),len(a.splitlines()),len(b.splitlines()),flush=True)
    return code,sha,len(binary),len(vocab),freq.exists(),bool(credits)


def generate():
    OUTPUT.mkdir(exist_ok=True,parents=True)
    lines=[]
    notice=["Expressive Keyboard language packages", "",
        "Modified frequency tables, normalized, filtered and compressed. Redistributed under CC BY-SA 4.0.",
        "https://creativecommons.org/licenses/by-sa/4.0/",
        "FrequencyWords by Hermit Dave and contributors, based on OpenSubtitles 2018.",
        "https://github.com/hermitdave/FrequencyWords/tree/master/content/2018",
        "Co-occurrence counts and vocabulary from Tatoeba sentence exports, CC BY 2.0 FR.",
        "https://tatoeba.org/en/downloads", "https://creativecommons.org/licenses/by/2.0/fr/",
        "Source identifiers and author lists by language follow. No sentences are included.", ""]
    for code in sorted(CODES):
        row=build(code)
        if not row:
            continue
        _,sha,size,count,freq,tat=row
        lines.append(f"{code} {size} {count} {sha}\n")
        notice.append(f"{code} "+("FrequencyWords " if freq else "")+(
            f"{TATOEBA}/{CODES[code]}/ {code}-credits.txt" if tat else ""))
    (OUTPUT/"index.txt").write_bytes("".join(lines).encode())
    (OUTPUT/"NOTICE.txt").write_text("\n".join(notice),encoding="utf-8")


if __name__=="__main__" and "build" in sys.argv:
    generate()
