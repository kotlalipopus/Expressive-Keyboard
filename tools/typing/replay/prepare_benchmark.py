"""Prepare fixed, paired Android trials. No training or user-input collection."""
from pathlib import Path
import math
import random
from prepare import traces, ROOT

OUT = ROOT / "build/bench3/fixture/assets"
ru = """из-за из-под кто-то что-то как-то где-то когда-то почему-то кто-нибудь что-нибудь по-моему всё-таки
вертит верит верить вертеть вертел крутится крутиться проверь поверь опечатки отпечатки выключается включается переключается пишет напишет исправляет
привет сегодня завтра хорошо сейчас пожалуйста спасибо телефон клавиатура встреча работа вечером погода сообщение приложение автобус домой друзья время""".split()
ru_taps = """изза=из-за изпод=из-под ктото=кто-то чтото=что-то почем=почем
првиет=привет спсибо=спасибо сегоня=сегодня клавитура=клавиатура собщение=сообщение
докпжешь=докажешь бпигады=бригады нейтралтную=нейтральную операуионный=операционный
доукмент=документ телфон=телефон пормежуток=промежуток встреач=встреча
музкыа=музыка заврта=завтра хоршо=хорошо проврека=проверка
вертит верить выслушат отправит отправить пишу все мир привет работа приложение""".split()
en_taps = """teh=the hlelo=hello wrold=world freind=friend recieve=receive
keybord=keyboard mesage=message tomorow=tomorrow becuase=because poeple=people
pleasr=please thnks=thanks beforr=before adress=address
meetign=meeting minite=minute probelm=problem imporant=important
exmaple=example languge=language neigbor=neighbor remeber=remember
its well form from their there were weather home message right today""".split()


def point(c, lang):
    if c == ' ':
        return 600, 2210
    rows = ['йцукенгшщзх', 'фывапролджэ', 'ячсмитьбю'] if lang == 'ru' else ['qwertyuiop','asdfghjkl','zxcvbnm']
    i, j = next((i, r.index(c)) for i, r in enumerate(rows) if c in r)
    pitch = (90 if i == 2 else 96) if lang == 'ru' else 106
    return round(540 + (j - (len(rows[i])-1)/2)*pitch), [1740,1900,2060][i]


def swipes():
    for index, word in enumerate(ru):
        anchors = []
        for c in word.replace('-', '').replace('ё','е'):
            xy = point(c, 'ru')
            if not anchors or anchors[-1] != xy:
                anchors.append(xy)
        pts = [(*anchors[0], 0)]
        for (x,y),(u,v) in zip(anchors, anchors[1:]):
            n = 6 + int(math.hypot(u-x,v-y)/90)
            for i in range(1,n+1):
                f = i/n
                f = f*f*(3-2*f)
                pts.append((round(x+(u-x)*f),round(y+(v-y)*f),9*len(pts)))
        yield f"ru{index} {word} glide " + " ".join(str(v) for p in pts for v in p)


def taps(items, lang):
    for i, case in enumerate(items):
        typed, expected = (case.split("=") if "=" in case else (case, case))
        kind = 'keep' if typed == expected else 'typo'
        coords = [point(c, lang) for c in typed+' ']
        yield f"{kind}{i} {expected} tap " + " ".join(f"{x} {y} {j*86}" for j,(x,y) in enumerate(coords))


if __name__ == "__main__":
    OUT.mkdir(exist_ok=True, parents=True)
    # Exclude both previous replay panels by index before sampling.
    data = list(traces())
    assert len(data) == 1284
    remaining = set(range(len(data))) - set(random.Random(42).sample(range(len(data)), 64))
    remaining -= set(random.Random(2027).sample(sorted(remaining), 160))
    ids = random.Random(29041).sample(sorted(remaining), 100)

    for file, lines in [('english', [f"{i} {data[i]}" for i in ids]), ('russian', swipes()),
                        ('entap', taps(en_taps, 'en')), ('rutap', taps(ru_taps, 'ru'))]:
        (OUT / (file+'.txt')).write_bytes(("\n".join(lines)+"\n").encode())
