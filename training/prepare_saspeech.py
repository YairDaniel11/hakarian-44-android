#!/usr/bin/env python3
"""Turn SASPEECH transcripts into Piper training CSV lines "file.wav|phonemes".

The phonemes come from the app's own HebrewG2P (Java), so the voice is trained on
exactly what the device will feed it.

  python3 prepare_saspeech.py saspeech_manual/metadata.csv saspeech_manual/wav out/metadata.csv \
      --g2p-classes ../build/voice-classes [--niqqud dataset|nakdimon]

--niqqud dataset (default): use the dataset's own niqqud, with every extra mark removed
  (cantillation/stress marks, meteg, separators). Hand-checked niqqud teaches cleaner phonemes.
--niqqud nakdimon: strip the niqqud and diacritize again with Nakdimon, the same model the
  device uses (needs: pip install piper-tts).

Rows with digits or Latin letters are dropped (the voice should never see them; the app
turns numbers into words before speaking).
"""
import argparse
import os
import re
import subprocess
import sys
import unicodedata

HEB = re.compile("[א-ת]")
# kept: letters, niqqud U+05B0..U+05BC, shin/sin dots, qamats qatan, geresh, gershayim, punctuation
KEEP = re.compile("[^א-תְ-ׇּׁׂ׳״' .,?!\"-]")
NIQQUD_ANY = re.compile("[֑-ׇ]")
BAD = re.compile("[0-9A-Za-z]")


def read_rows(path):
    with open(path, encoding="utf-8") as f:
        first = f.readline()
        delim = "\t" if "\t" in first else "|"
        lines = [first] + f.readlines()
    for line in lines:
        cols = line.rstrip("\n").split(delim)
        if len(cols) < 2 or cols[0].strip().lower() in ("file_id", "id", "file"):
            continue
        yield cols[0].strip(), cols[1].strip()


def clean(text):
    text = unicodedata.normalize("NFC", text).replace("־", " ").replace("|", "")
    text = KEEP.sub("", text)
    return re.sub(r"\s+", " ", text).strip()


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("metadata")
    ap.add_argument("wav_dir")
    ap.add_argument("out_csv")
    ap.add_argument("--g2p-classes", required=True, help="classpath with il.hakarian.voice.HebrewG2P")
    ap.add_argument("--niqqud", choices=["dataset", "nakdimon"], default="dataset")
    args = ap.parse_args()

    diacritize = None
    if args.niqqud == "nakdimon":
        from piper_tts.hebrew import NakdimonDiacritizer

        diacritize = NakdimonDiacritizer()

    rows, dropped = [], {"digits/latin": 0, "no wav": 0, "no hebrew": 0, "no phonemes": 0}
    for file_id, text in read_rows(args.metadata):
        if BAD.search(text):
            dropped["digits/latin"] += 1
            continue
        wav = file_id if file_id.lower().endswith(".wav") else file_id + ".wav"
        if not os.path.isfile(os.path.join(args.wav_dir, wav)):
            dropped["no wav"] += 1
            continue
        t = clean(text)
        if diacritize is not None:
            t = diacritize(NIQQUD_ANY.sub("", t))
        if not HEB.search(t):
            dropped["no hebrew"] += 1
            continue
        rows.append((wav, t))

    lines = "".join(f"{i}|{t}\n" for i, (_, t) in enumerate(rows))
    res = subprocess.run(["java", "-cp", args.g2p_classes, "il.hakarian.voice.HebrewG2P"],
                         input=lines, capture_output=True, text=True, encoding="utf-8", check=True)
    phonemes = {}
    for line in res.stdout.splitlines():
        i, _, ph = line.partition("|")
        phonemes[int(i)] = ph.strip()

    try:
        from piper_tts.phoneme_ids import DEFAULT_PHONEME_ID_MAP as id_map
    except ImportError:
        id_map = None
    unknown = {}
    os.makedirs(os.path.dirname(os.path.abspath(args.out_csv)), exist_ok=True)
    kept = 0
    with open(args.out_csv, "w", encoding="utf-8") as out:
        for i, (wav, _) in enumerate(rows):
            ph = phonemes.get(i, "")
            if not ph:
                dropped["no phonemes"] += 1
                continue
            if id_map is not None:
                for c in unicodedata.normalize("NFD", ph):
                    if c not in id_map:
                        unknown[c] = unknown.get(c, 0) + 1
            out.write(f"{wav}|{ph}\n")
            kept += 1

    print(f"kept {kept} rows; dropped {dropped}", file=sys.stderr)
    if unknown:
        print(f"WARNING: phonemes not in Piper's default id map (they will be skipped): {unknown}", file=sys.stderr)
    return 0 if kept else 1


if __name__ == "__main__":
    sys.exit(main())
