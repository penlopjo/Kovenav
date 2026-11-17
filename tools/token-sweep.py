#!/usr/bin/env python3
"""Applies the shared ramp to the Compose UI files.

Every hand-written size in the UI files is replaced by the slot of the shared ramp in
`ui/theme/KoveDesign.kt` that it was closest to, so the phone, the menu and the panels draw
on the same table:

  text   8,9 -> KoveSp.CREDIT      10,11 -> KoveSp.META
         12,13 -> KoveSp.BODY      14,15 -> KoveSp.CARD   16 -> KoveSp.SECTION
  spacing 4 -> XS  6,8 -> SM  10 -> GAP  12 -> MD  16,20 -> LG
  radius  8 -> FIELD  10 -> ACTION  14 -> CARD  18 -> PANEL  22 -> PILL

Run from the repo root: `python3 tools/token-sweep.py`. It edits `ui/*.kt` (never the token
file itself), and after the sweep it adds the `ui.theme` imports each file now needs.
"""

import re, glob, sys

FILES = sorted(glob.glob("app/src/main/java/es/penlopjo/kovenav/ui/*.kt"))
SKIP = {"KoveDesign.kt", "KoveStyle.kt", "Theme.kt", "Color.kt", "Type.kt"}

TEXT = {"8": "CREDIT", "9": "CREDIT", "10": "META", "11": "META",
        "12": "BODY", "13": "BODY", "14": "CARD", "15": "CARD", "16": "SECTION"}
SPAC = {"4": "XS", "6": "SM", "8": "SM", "10": "GAP", "12": "MD", "16": "LG", "20": "LG"}
RADIUS = {"8": "FIELD", "10": "ACTION", "12": "CARD", "14": "CARD",
          "18": "PANEL", "22": "PILL"}

TOKEN_IMPORTS = {
    "KoveSp": "es.penlopjo.kovenav.ui.theme.KoveSp",
    "KoveSpace": "es.penlopjo.kovenav.ui.theme.KoveSpace",
    "KoveShape": "es.penlopjo.kovenav.ui.theme.KoveShape",
    "KoveType": "es.penlopjo.kovenav.ui.theme.KoveType",
    "KoveStroke": "es.penlopjo.kovenav.ui.theme.KoveStroke",
    "KoveElev": "es.penlopjo.kovenav.ui.theme.KoveElev",
    "KoveSize": "es.penlopjo.kovenav.ui.theme.KoveSize",
}


def swap(table: dict, prefix: str, src: str, pattern: str, group: int) -> str:
    def sub(m):
        tok = table.get(m.group(group))
        if tok is None:
            return m.group(0)  # a number with no ramp slot stays as it is
        return m.group(0).replace(f"{m.group(group)}.dp", f"{prefix}.{tok}.dp").replace(f"{m.group(group)}.sp", f"{prefix}.{tok}.sp")
    return re.sub(pattern, sub, src)


def sweep(src: str) -> str:
    src = swap(TEXT, "KoveSp", src, r"fontSize = (\d+)\.sp", 1)
    src = swap(SPAC, "KoveSpace", src, r"spacedBy\((\d+)\.dp\)", 1)
    src = swap(RADIUS, "KoveShape", src, r"RoundedCornerShape\((\d+)\.dp\)", 1)
    src = swap(RADIUS, "KoveShape", src, r"remoteUiRing\((.*?), (\d+)\.dp\)", 2)
    src = re.sub(r"padding\((\d+)\.dp\)", lambda m: f"padding(KoveSpace.PAD.dp)" if m.group(1) in SPAC else m.group(0), src)
    src = swap(SPAC, "KoveSpace", src, r"padding\(horizontal = (\d+)\.dp", 1)
    src = swap(SPAC, "KoveSpace", src, r"padding\(vertical = (\d+)\.dp", 1)
    src = swap(SPAC, "KoveSpace", src, r"horizontal = (\d+)\.dp", 1)
    src = swap(SPAC, "KoveSpace", src, r"vertical = (\d+)\.dp", 1)
    src = swap(SPAC, "KoveSpace", src, r"padding\(\s*\n(\s*)horizontal = (\d+)\.dp", 2)
    src = swap(SPAC, "KoveSpace", src, r"padding\(\s*\n(\s*)vertical = (\d+)\.dp", 2)
    return src


def add_imports(src: str) -> str:
    lines = src.split("\n")
    used = [tok for tok, imp in TOKEN_IMPORTS.items()
            if re.search(rf"\b{tok}\.", src) and f"import {imp}" not in src]
    if not used:
        return src
    idx = max(i for i, l in enumerate(lines) if l.startswith("import "))
    for tok in sorted(used, key=lambda t: TOKEN_IMPORTS[t]):
        lines.insert(idx + 1, f"import {TOKEN_IMPORTS[tok]}")
        idx += 1
    return "\n".join(lines)


for path in FILES:
    name = path.split("/")[-1]
    if name in SKIP:
        continue
    with open(path, "r", encoding="utf-8") as f:
        old = f.read()
    new = add_imports(sweep(old))
    if new != old:
        with open(path, "w", encoding="utf-8") as f:
            f.write(new)
        print("swept", name)
