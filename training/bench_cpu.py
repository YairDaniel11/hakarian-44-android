#!/usr/bin/env python3
"""Load each Piper .onnx with onnxruntime and print its real-time factor on this CPU (2 threads).
Only a sanity check that the files load and run; the phone is what counts."""
import sys
import time

import numpy as np
import onnxruntime as ort

for path in sys.argv[1:]:
    so = ort.SessionOptions()
    so.intra_op_num_threads = 2
    so.inter_op_num_threads = 1
    s = ort.InferenceSession(path, so, providers=["CPUExecutionProvider"])
    names = [i.name for i in s.get_inputs()]
    rng = np.random.default_rng(0)
    ids = rng.integers(1, 60, size=(1, 80)).astype(np.int64)
    feeds = {"input": ids, "input_lengths": np.array([80], np.int64),
             "scales": np.array([0.0, 1.0, 0.0], np.float32)}
    if "sid" in names:
        feeds["sid"] = np.array([0], np.int64)
    s.run(None, feeds)
    best = 1e9
    for _ in range(3):
        t = time.time()
        audio = s.run(None, feeds)[0]
        best = min(best, (time.time() - t) / (audio.size / 22050))
    print(f"{path}: RTF {best:.3f} on CI CPU")
