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

from onnxruntime.quantization import QuantType, quantize_dynamic
from onnxruntime.quantization.shape_inference import quant_pre_process


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("input")
    ap.add_argument("output")
    ap.add_argument("--matmul-only", action="store_true", help="quantize only MatMul (not Conv)")
    args = ap.parse_args()
    ops = ["MatMul"] if args.matmul_only else ["MatMul", "Conv"]
    with tempfile.TemporaryDirectory() as tmp:
        # folds weights that the exporter wrote as computed values (e.g. shared flow weights)
        # into plain initializers, which the quantizer needs
        pre = str(Path(tmp) / "pre.onnx")
        quant_pre_process(args.input, pre, skip_symbolic_shape=True)
        # ConvInteger in onnxruntime 1.16 takes uint8 weights
        quantize_dynamic(pre, args.output, op_types_to_quantize=ops, weight_type=QuantType.QUInt8)
    cfg = Path(args.input + ".json")
    if cfg.exists():
        shutil.copyfile(cfg, args.output + ".json")
    a, b = Path(args.input).stat().st_size, Path(args.output).stat().st_size
    print(f"wrote {args.output}: {b / 1e6:.1f} MB (was {a / 1e6:.1f} MB), ops {ops}")


if __name__ == "__main__":
    main()
