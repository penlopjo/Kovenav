#!/usr/bin/env python3
"""Applies the shared ramp to the Kove panel (the plain view tree of the mirror).

The panel used to carry its own copy of the sizes: `skin.dp(12)`, `skin.rounded(14f, …)`,
`skin.tv(text, 11f, …)`. The sweep replaces those numbers with the same tokens the phone
reads (`KoveSpace`, `KoveShape`, `KoveStroke`, `KoveSp`, `KoveSize` in
`ui/theme/KoveDesign.kt`), so the bike screen and the phone cannot drift: a radius changed
in the table moves on both screens.

Patterns it knows (the shapes of the panel code):

  sp   `tv(text, Nf, color)` -> `KoveSp.X`      `sp(Nf)` -> `KoveSp.X`
  dp   `skin.dp(N)` -> `skin.dp(KoveSpace.X.toInt())`
  radius `skin.dpf(Nf)`, `rounded(Nf,`, `rowCard(p, Nf,`, `Card(Nf,` -> `KoveShape.X`
  stroke `px(Nf)`, `rounded(r, fill, Nf, stroke)` -> `KoveStroke.X`

Run from the repo root: `python tools/tft-token-sweep.py`.
"""

import re, glob

FILES = sorted(glob.glob("app/src/main/java/es/penlopjo/kovenav/mirror/TftPanel*.kt"))

SP = {"9": "CREDIT", "10": "META", "11": "META", "12": "BODY", "13": "BODY",
      "14": "CARD", "15": "CARD", "16": "SECTION", "20": "TITLE"}
DP = {"4": "XS", "6": "SM", "8": "SM", "10": "GAP", "12": "PAD", "16": "LG"}
RADIUS = {"10": "ACTION", "12": "TILE", "14": "CARD", "16": "CARD", "18": "PANEL",
          "20": "PANEL", "26": "PILL", "22": "PILL"}
STROKE = {"1": "HAIR", "1.5": "ACCENT", "3": "RING", "0": "NONE"}


def token(table, prefix, num, cast="", suffix="f"):
    tok = table.get(num)
    if tok is None:
        # A number with no ramp slot keeps its literal (with the `f` it was written with).
        return f"{num}{suffix}{cast}"
    return f"{prefix}.{tok}{cast}"
    return f"{prefix}.{tok}{cast}"


def sweep(src: str) -> str:
    # sp of a TextView factory: the size is the argument right before the colour.
    src = re.sub(r",\s*(\d+(?:\.\d+)?)f, (p\.|if |Color|night|0)",
                 lambda m: f", {token(SP, 'KoveSp', m.group(1))}, {m.group(2)}", src)
    src = re.sub(r"sp\((\d+(?:\.\d+)?)f\)", lambda m: f"sp({token(SP, 'KoveSp', m.group(1))})", src)
    # dp paddings and margins.
    src = re.sub(r"dp\((\d+)\)", lambda m: f"dp({token(DP, 'KoveSpace', m.group(1), '.toInt()', '')})", src)
    src = re.sub(r"dpf\((\d+(?:\.\d+)?)f\)", lambda m: f"dpf({token(RADIUS, 'KoveShape', m.group(1))})", src)
    src = re.sub(r"px\((\d+(?:\.\d+)?)f\)", lambda m: f"px({token(STROKE, 'KoveStroke', m.group(1))})", src)
    # radii handed as the first argument of a factory.
    src = re.sub(r"rounded\((\d+(?:\.\d+)?)f,", lambda m: f"rounded({token(RADIUS, 'KoveShape', m.group(1))},", src)
    src = re.sub(r"rowCard\(p, (\d+(?:\.\d+)?)f,", lambda m: f"rowCard(p, {token(RADIUS, 'KoveShape', m.group(1))},", src)
    src = re.sub(r"Card\((\d+(?:\.\d+)?)f,", lambda m: f"Card({token(RADIUS, 'KoveShape', m.group(1))},", src)
    src = re.sub(r"radiusDp = (\d+(?:\.\d+)?)f", lambda m: f"radiusDp = {token(RADIUS, 'KoveShape', m.group(1))}", src)
    # the int paddings of `rowCard(p, r, padH, padV, top)` and `Card(r, stroke, pad)`.
    src = re.sub(r"rowCard\(([^,]+), ([^,]+), (\d+), (\d+), (\d+)\)",
                 lambda m: f"rowCard({m.group(1)}, {m.group(2)}, "
                           f"{token(DP, 'KoveSpace', m.group(3), '.toInt()', '')}, "
                           f"{token(DP, 'KoveSpace', m.group(4), '.toInt()', '')}, "
                           f"{token(DP, 'KoveSpace', m.group(5), '.toInt()', '')})", src)
    src = re.sub(r"Card\(([^,]+), ([^,]+), (\d+)\)",
                 lambda m: f"Card({m.group(1)}, {m.group(2)}, {token(DP, 'KoveSpace', m.group(3), '.toInt()', '')})", src)
    # the stroke width of a `Card(radius, strokeDp, pad)`.
    src = re.sub(r"Card\(([^,]+), (\d+(?:\.\d+)?)f,", lambda m: f"Card({m.group(1)}, {token(STROKE, 'KoveStroke', m.group(2))},", src)
    # the stroke width of `rounded(radius, fill, strokeDp, stroke)`.
    src = re.sub(r"rounded\(([^,]+), ([^,]+), (\d+(?:\.\d+)?)f,",
                 lambda m: f"rounded({m.group(1)}, {m.group(2)}, {token(STROKE, 'KoveStroke', m.group(3))},", src)
    return src


TOKEN_IMPORTS = {
    "KoveSp": "es.penlopjo.kovenav.ui.theme.KoveSp",
    "KoveSpace": "es.penlopjo.kovenav.ui.theme.KoveSpace",
    "KoveShape": "es.penlopjo.kovenav.ui.theme.KoveShape",
    "KoveStroke": "es.penlopjo.kovenav.ui.theme.KoveStroke",
    "KoveSize": "es.penlopjo.kovenav.ui.theme.KoveSize",
}

for path in FILES:
    with open(path, "r", encoding="utf-8") as f:
        old = f.read()
    new = sweep(old)
    lines = new.split("\n")
    idxs = [i for i, l in enumerate(lines) if l.startswith("import ")]
    # A file with no imports (a pure interface, a data holder) has nothing to insert: the sweep is
    # about tokens the table gives, and a file that uses none of them cannot drift.
    if not idxs:
        if new != old:
            with open(path, "w", encoding="utf-8") as f:
                f.write(new)
            print("swept", path.split("\\")[-1])
        continue
    idx = max(idxs)
    for tok in sorted(TOKEN_IMPORTS, key=lambda t: TOKEN_IMPORTS[t]):
        imp = TOKEN_IMPORTS[tok]
        if re.search(rf"\b{tok}\.", new) and f"import {imp}" not in new:
            lines.insert(idx + 1, f"import {imp}")
            idx += 1
    new = "\n".join(lines)
    if new != old:
        with open(path, "w", encoding="utf-8") as f:
            f.write(new)
        print("swept", path.split("\\")[-1])
