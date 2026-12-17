#!/usr/bin/env python3
"""Export an UNTRAINED Piper model with a given size, only to time it on the device.

Speed depends on the network's shape, not on its weights, so a random model of the same
shape runs as fast as a trained one. Copy the .onnx (and the .onnx.json written next to it)
to /sdcard/Hakarian and time it with the app (pick it with "מודל", then "הקרא"): it speaks noise, which is expected.
Compare against he_IL-saspeech-medium timed the same way, then train only the size that is
fast enough.

  pip install "piper-tts[train]==1.9.1"
  python3 export_untrained.py medium.onnx
  python3 export_untrained.py x_low.onnx --hidden 96 --inter 96 --filter 384
  python3 export_untrained.py x_low_dec128.onnx --hidden 96 --inter 96 --filter 384 --upsample-initial 128

Note: an untrained duration predictor makes random lengths, so compare the real-time factor
(synthesis seconds / audio seconds), not the raw time.
"""
import argparse
import json
from pathlib import Path

import torch


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("output")
    ap.add_argument("--hidden", type=int, default=192)
    ap.add_argument("--inter", type=int, default=192)
    ap.add_argument("--filter", type=int, default=768)
    ap.add_argument("--upsample-initial", type=int, default=256)
    ap.add_argument("--sample-rate", type=int, default=22050)
    args = ap.parse_args()

    from piper_tts.phoneme_ids import DEFAULT_PHONEME_ID_MAP
    from piper_tts.train.vits.lightning import VitsModel

    torch.manual_seed(1234)
    model = VitsModel(
        num_symbols=256,
        sample_rate=args.sample_rate,
        hidden_channels=args.hidden,
        inter_channels=args.inter,
        filter_channels=args.filter,
        upsample_initial_channel=args.upsample_initial,
        mos_metric=None,
    )
    g = model.model_g
    g.eval()
    with torch.no_grad():
        g.dec.remove_weight_norm()

    def infer_forward(text, text_lengths, scales, sid=None):
        return g.infer(text, text_lengths, noise_scale=scales[0], length_scale=scales[1],
                       noise_scale_w=scales[2], sid=sid)[0].unsqueeze(1)

    g.forward = infer_forward
    seq = torch.randint(low=0, high=256, size=(1, 50), dtype=torch.long)
    out = Path(args.output)
    out.parent.mkdir(parents=True, exist_ok=True)
    # same export settings as python3 -m piper_tts.train.export_onnx (opset 15, TorchScript exporter)
    torch.onnx.export(
        model=g,
        args=(seq, torch.LongTensor([50]), torch.FloatTensor([0.667, 1.0, 0.8]), None),
        f=str(out),
        opset_version=15,
        input_names=["input", "input_lengths", "scales", "sid"],
        output_names=["output"],
        dynamic_axes={"input": {0: "batch_size", 1: "phonemes"},
                      "input_lengths": {0: "batch_size"},
                      "output": {0: "batch_size", 2: "time"}},
        dynamo=False,
    )
    cfg = {
        "audio": {"sample_rate": args.sample_rate},
        "num_speakers": 1,
        "phoneme_type": "text",
        "phoneme_id_map": DEFAULT_PHONEME_ID_MAP,
        "inference": {"noise_scale": 0.667, "length_scale": 1.0, "noise_w": 0.8},
        "untrained": True,
    }
    Path(str(out) + ".json").write_text(json.dumps(cfg, ensure_ascii=False, indent=1), encoding="utf-8")
    params = sum(p.numel() for p in g.parameters())
    print(f"wrote {out} ({out.stat().st_size / 1e6:.1f} MB, {params / 1e6:.2f}M parameters)")


if __name__ == "__main__":
    main()
