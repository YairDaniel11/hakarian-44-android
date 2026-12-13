#!/usr/bin/env python3
"""Extract fixed phrases and names that the main app (ozer-ishi-android) speaks.

Reads the Java sources only (never runs them) and prints one phrase per line:
  - names arrays: Parasha.NAMES, Zmanim.NAMES, DafYomi.NAMES, RambamYomi.NAMES
  - holiday names: the first argument of `new Holiday("...")`
  - complete string literals given to `speech = "...";` and `new Reply("...")`
    (only literals that are not part of a concatenation)

Usage:
  python3 extract_app_phrases.py /path/to/ozer-ishi-android > app_phrases.txt
"""
import re
import sys
from pathlib import Path

NAME_ARRAYS = ["Parasha.java", "Zmanim.java", "DafYomi.java", "RambamYomi.java"]

# A Java string literal (no escapes beyond \" and \\, which is all the app uses).
LIT = r'"((?:[^"\\\n]|\\.)*)"'


def unescape(s: str) -> str:
    return s.replace('\\"', '"').replace("\\n", "\n").replace("\\\\", "\\")


def clean(s: str) -> str:
    s = re.sub(r"\([^)]*\)", " ", s)  # "(16.1°)" etc. is not spoken as is
    s = s.replace("•", " ")
    return re.sub(r"\s+", " ", s).strip()


def names_array(text: str):
    m = re.search(r"static final String\[\] NAMES\s*=\s*\{(.*?)\};", text, re.S)
    if not m:
        return []
    return [unescape(x) for x in re.findall(LIT, m.group(1))]


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    src = Path(sys.argv[1]) / "app/src/main/java/il/ozerishi"
    if not src.is_dir():
        print(f"not found: {src}", file=sys.stderr)
        return 1
    out = []
    for name in NAME_ARRAYS:
        f = src / name
        if f.is_file():
            out += names_array(f.read_text(encoding="utf-8"))
    for f in sorted(src.glob("*.java")):
        text = f.read_text(encoding="utf-8")
        out += [unescape(x) for x in re.findall(r"new Holiday\(" + LIT, text)]
        # literal followed directly by ; , or ) - not by + (concatenation)
        out += [unescape(x) for x in re.findall(r"speech\s*=\s*" + LIT + r"\s*;", text)]
        out += [unescape(x) for x in re.findall(r"new Reply\(" + LIT + r"\s*[,)]", text)]
    seen = set()
    for p in out:
        for line in p.split("\n"):
            c = clean(line)
            if c and c not in seen:
                seen.add(c)
                print(c)
    return 0


if __name__ == "__main__":
    sys.exit(main())
