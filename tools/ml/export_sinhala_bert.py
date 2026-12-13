#!/usr/bin/env python3
"""Sinhala AI suggestions model: Ransaka/sinhala-bert-small (MIT) -> ONNX INT8 for the "ai-model-si" pack.

  pip install torch transformers onnx onnxruntime
  export_sinhala_bert.py [--out app/src/main/assets/ml]

Writes sinhala_bert_small_int8.onnx (~21 MB) and sinhala_bert_small_vocab.txt.

* Mask-only head, the same contract as ruBERT-tiny2 (OrtMaskModel): inputs input_ids [1, n] and mask_index [1],
  output = vocabulary logits at the [MASK] position only (no [32000 x n] tensor).
* Dynamic INT8 quantization stores the word embedding twice (uint8 for Gather, int8 transposed for the LM head).
  We keep only the transposed copy and feed Gather through a Transpose node (ORT folds it once at load):
  33.7 MB -> 21.4 MB with the same top predictions.
* The tokenizer drops ZWJ (ශ්‍රී -> ශ්රී). Whole-word vocab entries get their ZWJ back from dict/si*.txt, so
  predicted words match the dictionary; NeuralLM strips ZWJ again when it looks tokens up.
"""
import argparse
import os
import tempfile

import onnx
import torch
from onnx import helper
from onnxruntime.quantization import QuantType, quantize_dynamic
from transformers import AutoModelForMaskedLM, AutoTokenizer

MODEL = "Ransaka/sinhala-bert-small"
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
DICT = os.path.join(ROOT, "app", "src", "main", "assets", "dict")
ZWJ = "‍"
EMB = "bert.embeddings.word_embeddings.weight"


class MaskOnly(torch.nn.Module):
    def __init__(self, mlm):
        super().__init__()
        self.bert, self.cls = mlm.bert, mlm.cls

    def forward(self, input_ids, mask_index):
        h = self.bert(input_ids=input_ids, attention_mask=torch.ones_like(input_ids)).last_hidden_state
        return self.cls(h[:, mask_index[0]])


def share_embedding(path):
    m = onnx.load(path)
    g = m.graph
    for n in list(g.initializer):
        if n.name in (EMB + "_quantized", EMB + "_scale", EMB + "_zero_point"):
            g.initializer.remove(n)
    idx = next(i for i, n in enumerate(g.node) if n.op_type == "Gather" and n.input[0] == EMB + "_quantized")
    g.node[idx].input[0] = EMB + "_shared"
    g.node.insert(idx, helper.make_node("Transpose", [EMB + "_Transposed_quantized"], [EMB + "_shared"], perm=[1, 0], name="emb_shared_T"))
    for n in g.node:
        for k, v in enumerate(n.input):
            if v == EMB + "_scale":
                n.input[k] = EMB + "_Transposed_scale"
            elif v == EMB + "_zero_point":
                n.input[k] = EMB + "_Transposed_zero_point"
    onnx.checker.check_model(m)
    onnx.save(m, path)


def vocab_with_zwj(tok):
    restore = {}
    for name in ("si.txt", "si_more.txt"):
        p = os.path.join(DICT, name)
        if not os.path.exists(p):
            continue
        with open(p, encoding="utf-8") as f:
            for line in f:
                w = line.strip()
                if ZWJ in w:
                    restore.setdefault(w.replace(ZWJ, ""), w)  # files are sorted by frequency
    tokens = [t for t, _ in sorted(tok.get_vocab().items(), key=lambda kv: kv[1])]
    return [t if t.startswith("##") else restore.get(t, t) for t in tokens]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(ROOT, "app", "src", "main", "assets", "ml"))
    a = ap.parse_args()
    tok = AutoTokenizer.from_pretrained(MODEL)
    mlm = AutoModelForMaskedLM.from_pretrained(MODEL).eval()
    ids = tok("මම ගෙදර [MASK]", return_tensors="pt").input_ids
    with tempfile.TemporaryDirectory() as tmp:
        fp32 = os.path.join(tmp, "fp32.onnx")
        torch.onnx.export(MaskOnly(mlm), (ids, torch.tensor([3])), fp32, input_names=["input_ids", "mask_index"],
                          output_names=["logits"], dynamic_axes={"input_ids": {1: "seq"}}, opset_version=17, dynamo=False)
        out = os.path.join(a.out, "sinhala_bert_small_int8.onnx")
        quantize_dynamic(fp32, out, weight_type=QuantType.QInt8)
    share_embedding(out)
    with open(os.path.join(a.out, "sinhala_bert_small_vocab.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(vocab_with_zwj(tok)) + "\n")
    print(out, os.path.getsize(out) // 1024, "KB")


if __name__ == "__main__":
    main()
