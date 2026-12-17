#!/usr/bin/env python3
"""Make an 8-bit (int8) copy of a Piper voice, to test whether it runs faster on the device.

Dynamic quantization: the weights are stored as 8-bit integers and the activations are
quantized on the fly. Conv and MatMul are quantized; ConvTranspose (the decoder's upsampling)
stays in float, because dynamic quantization does not cover it. Quality drops a little; how
much speed it buys on a 32-bit ARM phone is what the test measures.

Use onnxruntime 1.16.x (the version the app ships), so the output loads in the app:
  pip install onnxruntime==1.16.3 onnx==1.14.1
  python3 quantize_int8.py voice.onnx voice-int8.onnx            # Conv + MatMul
  python3 quantize_int8.py voice.onnx voice-int8mm.onnx --matmul-only
The .onnx.json next to the input is copied next to the output.
"""
import argparse
import shutil
import tempfile
from pathlib import Path

import numpy as np
from onnxruntime.quantization import CalibrationDataReader, QuantFormat, QuantType, quantize_dynamic, quantize_static
from onnxruntime.quantization.shape_inference import quant_pre_process


class RandomIds(CalibrationDataReader):
    def __init__(self, n=8, length=60):
        rng = np.random.default_rng(0)
        self.items = iter([{
            "input": rng.integers(1, 60, size=(1, length)).astype(np.int64),
            "input_lengths": np.array([length], np.int64),
            "scales": np.array([0.667, 1.0, 0.8], np.float32),
        } for _ in range(n)])

    def get_next(self):
        return next(self.items, None)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("input")
    ap.add_argument("output")
    ap.add_argument("--matmul-only", action="store_true", help="quantize only MatMul (not Conv)")
    ap.add_argument("--static", action="store_true",
                    help="static QDQ quantization (QLinearConv), calibrated on random phoneme ids: "
                         "good enough to time; a real voice needs real sentences for calibration")
    args = ap.parse_args()
    ops = ["MatMul"] if args.matmul_only else ["MatMul", "Conv"]
    if args.static:
        ops = ["MatMul", "Conv", "ConvTranspose"]
    with tempfile.TemporaryDirectory() as tmp:
        # folds weights that the exporter wrote as computed values (e.g. shared flow weights)
        # into plain initializers, which the quantizer needs
        pre = str(Path(tmp) / "pre.onnx")
        quant_pre_process(args.input, pre, skip_symbolic_shape=True)
        if args.static:
            quantize_static(pre, args.output, RandomIds(), quant_format=QuantFormat.QDQ,
                            op_types_to_quantize=ops, activation_type=QuantType.QUInt8,
                            weight_type=QuantType.QUInt8, per_channel=False)
        else:
            # ConvInteger in onnxruntime 1.16 takes uint8 weights
            quantize_dynamic(pre, args.output, op_types_to_quantize=ops, weight_type=QuantType.QUInt8)
    cfg = Path(args.input + ".json")
    if cfg.exists():
        shutil.copyfile(cfg, args.output + ".json")
    a, b = Path(args.input).stat().st_size, Path(args.output).stat().st_size
    print(f"wrote {args.output}: {b / 1e6:.1f} MB (was {a / 1e6:.1f} MB), ops {ops}")


if __name__ == "__main__":
    main()
