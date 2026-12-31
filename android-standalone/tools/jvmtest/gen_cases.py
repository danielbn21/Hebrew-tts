import random, sys, json
random.seed(7)
LET = "אבגדהוזחטיכלמנסעפצקרשת" + "ךםןףץ"
VOW = [chr(c) for c in range(0x05b0, 0x05bc)] + ["\u05c7"]
def word():
    n = random.randint(1, 7)
    out = []
    for _ in range(n):
        c = random.choice(LET)
        d = []
        if c == "ש" and random.random() < .5: d.append(random.choice(["\u05c1", "\u05c2"]))
        if random.random() < .15: d.append("\u05bc")
        if random.random() < .75: d.append(random.choice(VOW))
        if random.random() < .08: d.append("\u05ab")
        if random.random() < .05: d.append("\u05bd")
        if random.random() < .04: d.append("\u05af")
        if c in "גזצת" and random.random() < .1: d.append("'")
        random.shuffle(d)
        s = c + "".join(d)
        if random.random() < .05: s += "|"
        out.append(s)
    return "".join(out)
EXTRA = ["3", "12", "100", "2024", "1,000", "3.14", "-5", "0", "1000000", "25%", "₪50", "$20", "12:30", "7:05", "5pm", "3am",
         "12/05/2024", "2024-01-31", "31.12.1999", "99:99", "צה״ל", "יאללה", "וואטסאפ", "וולטר", "1.5", "3.10", "-0.5", "123456789",
         "[hello](/hɛˈloʊ/)", "abc", "שלום.", "מה?", "כן,", "!", "א\"ב", "ג'ירפה", "ה-3", "ב5", "(7)", "17,5", "10", "11", "20", "21", "110", "1001", "2000", "22", "12", "2", "1", "999999999999"]
cases = []
hand = ["שָׁלוֹם עוֹלָם", "מָה שְׁלוֹמְךָ הַיּוֹם?", "הַיֶּלֶד אָכַל תַּפּוּחַ", "אֲנִי אוֹהֵב לִקְרֹא סְפָרִים", "יַ֫לְדָּה קְטַנָּה", "וּבַבַּיִת", "לַשָּׁוְא", "מַשְׁוִים", "בְּרֵאשִׁית בָּרָא אֱלֹהִים",
        "ירושלים", "שלום עולם 123", "היום ה-12/05/2024 בשעה 14:30", "סכום: ₪100.", "יצחק יששכר"]
cases += hand
for _ in range(2500):
    r = random.random()
    if r < .6: cases.append(" ".join(word() for _ in range(random.randint(1, 5))))
    elif r < .8: cases.append(" ".join(random.choice([word(), random.choice(EXTRA)]) for _ in range(random.randint(1, 5))))
    else: cases.append(random.choice(EXTRA) + " " + word() + random.choice([".", ",", "!", "?", ""]))
open("cases.txt", "w", encoding="utf8").write("\n".join(cases) + "\n")

segs = ["שלום world", "Hello עולם 123", "abc", "שלום, hello! מה נשמע?", "  ", "12 שלום", "hello 12 world", "א b ג d", "Test: שלום-עולם", ""]
open("cases.txt.seg", "w", encoding="utf8").write("\n".join(segs) + "\n")

# Python reference
from phonikud import phonemize
from importlib import import_module
exp = []
for c in cases:
    try: exp.append(phonemize(c))
    except Exception as e: exp.append("!!EXC:" + type(e).__name__)
open("expected.txt", "w", encoding="utf8").write("\n".join(exp) + "\n")

# python seg reference (copy of server function)
def split_segments(text):
    segments=[]; current=[]; current_lang=None
    for char in text:
        if '\u0590' <= char <= '\u05FF': lang="he"
        elif char.isascii() and char.isalpha(): lang="en"
        else: lang=current_lang or "en"
        if lang != current_lang and current_lang is not None:
            seg="".join(current).strip()
            if seg: segments.append((seg,current_lang))
            current=[]
        current_lang=lang; current.append(char)
    if current:
        seg="".join(current).strip()
        if seg: segments.append((seg,current_lang or "en"))
    return segments
open("expected.seg", "w", encoding="utf8").write("\n".join("|".join(f"{l}:{t}" for t,l in split_segments(s)) for s in segs) + "\n")
print(len(cases), "cases;", sum(e.startswith("!!EXC") for e in exp), "python exceptions")
