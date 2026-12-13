#!/usr/bin/env python3
"""Build bank.bin (the phrase bank) from phrases.tsv with a Piper voice.

Runs on a PC or in GitHub Actions (CPU is enough; ~1,000 short clips).

  pip install "piper-tts>=1.6"            # 1.6.0 added the Hebrew (Nakdimon) phonemizer
  python3 -m piper_tts.download_voices he_IL-saspeech-medium
  java -cp <voice classes> il.hakarian.voice.BankPhrases app_phrases.txt > phrases.tsv
  python3 build_bank.py phrases.tsv bank.bin --model he_IL-saspeech-medium.onnx

Then copy bank.bin to the device (see README.md in this folder).

--fake builds a bank of tones without Piper, to test the format and the app.

For our own voice (trained with --data.phoneme_type text, see training/), add
--g2p-classes <dir with compiled il.hakarian.voice classes>: phrases are diacritized
with Nakdimon and turned into phonemes by the app's own HebrewG2P.
"""
import argparse
import re
import sys
import wave
from typing import Dict, List

import numpy as np

sys.path.insert(0, __import__("os").path.dirname(__import__("os").path.abspath(__file__)))
import ima_adpcm  # noqa: E402

NIQQUD = re.compile("[֑-ֽֿ-ׇ]")


def read_phrases(path: str) -> Dict[str, str]:
    out: Dict[str, str] = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line or line.startswith("#"):
                continue
            key, _, text = line.partition("\t")
            out[key] = text or key
    return out


def read_overrides(path: str) -> Dict[str, str]:
    """word_niqqud.tsv: undotted word TAB dotted spelling (for words Nakdimon gets wrong)."""
    out: Dict[str, str] = {}
    try:
        with open(path, encoding="utf-8") as f:
            for line in f:
                line = line.rstrip("\n")
                if not line or line.startswith("#"):
                    continue
                word, _, dotted = line.partition("\t")
                if dotted:
                    out[word] = dotted
    except FileNotFoundError:
        pass
    return out


def trim(a: np.ndarray, rate: int, threshold_ratio: float = 0.02, pad_ms: int = 15) -> np.ndarray:
    """Same rule as Pcm.trim in Java: 10 ms windows against a fraction of the peak."""
    peak = float(np.abs(a).max()) if a.size else 0.0
    if peak <= 0:
        return a[:0]
    th = peak * threshold_ratio
    win = max(1, rate // 100)
    n = (a.size // win) * win
    frames = np.abs(a[:n]).reshape(-1, win).max(axis=1)
    loud = np.nonzero(frames >= th)[0]
    if loud.size == 0:
        return a[:0]
    first, last = loud[0] * win, (loud[-1] + 1) * win
    pad = rate * pad_ms // 1000
    return a[max(0, first - pad): min(a.size, last + pad)]


def fade(a: np.ndarray, rate: int, ms: int = 4) -> np.ndarray:
    n = min(a.size // 2, rate * ms // 1000)
    if n <= 0:
        return a
    a = a.astype(np.float32)
    ramp = np.linspace(0.0, 1.0, n, dtype=np.float32)
    a[:n] *= ramp
    a[-n:] *= ramp[::-1]
    return a


class PiperSource:
    def __init__(self, model: str, overrides: Dict[str, str], length_scale: float, g2p_classes: str = ""):
        from piper_tts import PiperVoice, SynthesisConfig  # noqa: imported here so --fake needs no piper

        self.voice = PiperVoice.load(model)
        self.rate = self.voice.config.sample_rate
        # normalize_audio off: one global gain for all clips, so loudness matches between joined clips
        self.cfg = SynthesisConfig(length_scale=length_scale, normalize_audio=False)
        self.overrides = overrides
        self.g2p_classes = g2p_classes
        # A voice trained with --data.phoneme_type text (our own voice, see training/) takes
        # phonemes, not text: we diacritize here and phonemize with the app's HebrewG2P (Java),
        # so the bank says words exactly the way the device will.
        self.text_voice = str(self.voice.config.phoneme_type.value) == "text"
        self.phonemes: Dict[str, str] = {}
        self.diacritizer = None
        if overrides or self.text_voice:
            from piper_tts.hebrew import NakdimonDiacritizer

            self.diacritizer = NakdimonDiacritizer()

    def prepare(self, text: str) -> str:
        words = text.split()
        if self.text_voice:
            dotted = self.diacritizer(text).split()
            if len(dotted) != len(words):
                return " ".join(dotted)
        elif not self.overrides or not any(NIQQUD.sub("", w).strip(",") in self.overrides for w in words):
            return text
        else:
            # Piper skips Nakdimon when any niqqud is present, so dot everything first, then override words
            dotted = self.diacritizer(text).split()
            if len(dotted) != len(words):
                return text
        for i, w in enumerate(words):
            core = NIQQUD.sub("", w).strip(",")
            if core in self.overrides:
                dotted[i] = self.overrides[core] + ("," if w.endswith(",") else "")
        return " ".join(dotted)

    def phonemize_all(self, texts: List[str]) -> None:
        """Text voice only: diacritize every phrase, then run HebrewG2P once over all of them."""
        if not self.text_voice:
            return
        import subprocess

        if not self.g2p_classes:
            raise SystemExit("this voice takes phonemes: pass --g2p-classes (compiled il.hakarian.voice classes)")
        lines = [f"{i}|{self.prepare(t)}" for i, t in enumerate(texts)]
        res = subprocess.run(
            ["java", "-cp", self.g2p_classes, "il.hakarian.voice.HebrewG2P"],
            input="\n".join(lines) + "\n", capture_output=True, text=True, encoding="utf-8", check=True,
        )
        for line in res.stdout.splitlines():
            i, _, ph = line.partition("|")
            self.phonemes[texts[int(i)]] = ph

    def synth(self, text: str) -> np.ndarray:
        inp = self.phonemes.get(text, "") if self.text_voice else self.prepare(text)
        if not inp.strip():
            return np.zeros(0, dtype=np.float32)
        parts = [c.audio_float_array for c in self.voice.synthesize(inp, self.cfg)]
        return np.concatenate(parts) if parts else np.zeros(0, dtype=np.float32)


class FakeSource:
    rate = 16000

    def synth(self, text: str) -> np.ndarray:
        n = int(self.rate * (0.12 + 0.06 * len(text.split())))
        t = np.arange(n) / self.rate
        f = 180 + (sum(map(ord, text)) % 120)
        return (0.4 * np.sin(2 * np.pi * f * t)).astype(np.float32)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("phrases")
    ap.add_argument("out")
    ap.add_argument("--model", help="Piper .onnx voice (its .onnx.json next to it)")
    ap.add_argument("--voice-id", help="stored in the bank; default: model file name")
    ap.add_argument("--overrides", default="word_niqqud.tsv")
    ap.add_argument("--length-scale", type=float, default=1.0)
    ap.add_argument("--rate", type=int, default=0, help="resample to this rate (0 = keep the voice's rate)")
    ap.add_argument("--wav-dir", help="also write every clip as .wav here, to listen")
    ap.add_argument("--fake", action="store_true", help="tones instead of Piper (format test)")
    ap.add_argument("--g2p-classes", default="", help="classpath with il.hakarian.voice.HebrewG2P (needed for a text-phoneme voice)")
    args = ap.parse_args()

    phrases = read_phrases(args.phrases)
    if args.fake:
        src = FakeSource()
        voice_id = args.voice_id or "fake"
    else:
        if not args.model:
            ap.error("--model is required (or --fake)")
        src = PiperSource(args.model, read_overrides(args.overrides), args.length_scale, args.g2p_classes)
        src.phonemize_all(list(phrases.values()))
        voice_id = args.voice_id or args.model.rsplit("/", 1)[-1].replace(".onnx", "")

    raw: Dict[str, np.ndarray] = {}
    for i, (key, text) in enumerate(phrases.items(), 1):
        a = trim(src.synth(text), src.rate)
        if a.size == 0:
            print(f"warning: empty audio for {key!r}", file=sys.stderr)
            continue
        raw[key] = a
        if i % 50 == 0:
            print(f"{i}/{len(phrases)}", file=sys.stderr)

    # one gain for the whole bank (peak at about -3 dBFS across all clips)
    peak = max(float(np.abs(a).max()) for a in raw.values())
    gain = 0.7 / peak if peak > 0 else 1.0
    rate = args.rate or src.rate
    clips: Dict[str, List[int]] = {}
    for key, a in raw.items():
        a = fade(a * gain, src.rate)
        if rate != src.rate:
            n = int(round(a.size * rate / src.rate))
            a = np.interp(np.linspace(0, a.size - 1, n), np.arange(a.size), a)
        pcm = np.clip(np.round(a * 32767), -32768, 32767).astype(np.int16)
        clips[key] = pcm.tolist()
        if args.wav_dir:
            import os

            os.makedirs(args.wav_dir, exist_ok=True)
            name = f"{len(clips):04d}.wav"
            with open(os.path.join(args.wav_dir, "index.tsv"), "a", encoding="utf-8") as idx:
                idx.write(f"{name}\t{key}\t{phrases[key]}\n")
            with wave.open(os.path.join(args.wav_dir, name), "wb") as w:
                w.setnchannels(1)
                w.setsampwidth(2)
                w.setframerate(rate)
                w.writeframes(pcm.tobytes())

    ima_adpcm.write_bank(args.out, rate, voice_id, clips)
    seconds = sum(len(c) for c in clips.values()) / rate
    print(f"wrote {args.out}: {len(clips)} clips, {seconds:.0f} s of audio, {rate} Hz, voice {voice_id}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
