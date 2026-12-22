"""Share identical INT8 weights in ruBERT. Run offline on the original ONNX export."""
import argparse
from pathlib import Path

import numpy as np
import onnx
from onnx import numpy_helper
import onnxruntime as ort


def compact(source, target):
    model = onnx.load(source)
    encoder, decoder = sorted(model.graph.initializer, key=lambda x: -len(x.raw_data))[:2]
    a, b = map(numpy_helper.to_array, (encoder, decoder))
    if a.ndim != 2 or not np.array_equal(a.T, b) or a.dtype != b.dtype:
        raise ValueError("Expected tied quantized input/output weights")
    model.graph.initializer.remove(decoder)
    model.graph.node.insert(0, onnx.helper.make_node(
        "Transpose", [encoder.name], [decoder.name], name="SharedWordWeights", perm=[1, 0]))
    onnx.checker.check_model(model)
    options = ort.SessionOptions()
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    options.intra_op_num_threads = 2
    data = model.SerializeToString()
    before = ort.InferenceSession(str(source), options, providers=["CPUExecutionProvider"])
    after = ort.InferenceSession(data, options, providers=["CPUExecutionProvider"])
    rng = np.random.default_rng(16)
    for n in range(1, 21):
        ids = np.array([[2, *rng.integers(10, a.shape[0], size=n), 4, 18, 3]], dtype=np.int64)
        inputs = {"input_ids": ids, "mask_index": np.array([n+1], dtype=np.int64)}
        np.testing.assert_array_equal(before.run(None, inputs)[0], after.run(None, inputs)[0])
    print("All logits identical for 20 lengths.", source.stat().st_size, "->", len(data))
    target.write_bytes(data)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("target", type=Path)
    args = parser.parse_args()
    compact(args.source, args.target)
