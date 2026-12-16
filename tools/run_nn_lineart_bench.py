#!/usr/bin/env python3
"""
Benchmark 4 lightweight ONNX line-art neural networks on 1116x2480 wallpaper:
  1. lineart.onnx         (17.3 MB - Informative Drawings / ControlNet Lineart)
  2. lineart_coarse.onnx  (17.3 MB - ControlNet Lineart Coarse)
  3. pidi.onnx            ( 3.4 MB - PiDiNet)
  4. teed.onnx            (0.25 MB - TEED 58K params!)
Outputs pure monochrome white-on-black line maps + 2x2 comparison sheet so we can
compare pure pixel-aligned stroke cleanliness before coloring!
"""
import os
import sys
import time
import numpy as np
import onnxruntime as ort
from PIL import Image

W, H = 1116, 2480


def run_model(model_path, im_rgb, run_w=512):
    t0 = time.time()
    sess = ort.InferenceSession(model_path, providers=["CPUExecutionProvider"])
    inp = sess.get_inputs()[0]
    outs = sess.get_outputs()
    name = os.path.basename(model_path)
    print(f"[{name}] in={inp.name} shape={inp.shape} type={inp.type} | outs={[(o.name, o.shape) for o in outs]}", flush=True)

    # Determine target spatial size (multiple of 32 for U-Net/ResNet models, or fixed model size)
    sh = inp.shape
    is_nhwc = (len(sh) == 4 and sh[3] == 3)
    h_dim = sh[1] if is_nhwc else sh[2]
    w_dim = sh[2] if is_nhwc else sh[3]

    if isinstance(w_dim, int) and isinstance(h_dim, int):
        tw, th = w_dim, h_dim
    else:
        tw = (run_w // 32) * 32
        th = int(round(tw * (H / float(W)) / 32.0)) * 32

    im_r = im_rgb.resize((tw, th), Image.Resampling.LANCZOS)
    arr = np.asarray(im_r, dtype=np.float32)

    # Model-specific normalization:
    # - deepghs lineart / lineart_coarse: [0, 1] NCHW RGB (outputs 0..1 lines)
    # - deepghs pidi: [0, 1] NCHW RGB (or ImageNet norm — let's check dynamic range!)
    # - teed: BGR minus mean [104.007, 116.669, 122.679] in [0..255] NCHW
    if "teed" in name:
        x = arr[:, :, ::-1].copy()
        x[:, :, 0] -= 103.939
        x[:, :, 1] -= 116.779
        x[:, :, 2] -= 123.68
        x = x.transpose(2, 0, 1)[None, ...]
    elif "pidi" in name:
        x = arr / 255.0
        mean = np.array([0.485, 0.456, 0.406], dtype=np.float32)
        std = np.array([0.229, 0.224, 0.225], dtype=np.float32)
        x = ((x - mean) / std).transpose(2, 0, 1)[None, ...]
    else:
        # lineart / lineart_coarse (Informative Drawings): 0..1 NCHW
        x = (arr / 255.0)
        if not is_nhwc:
            x = x.transpose(2, 0, 1)
        x = x[None, ...]

    res = sess.run(None, {inp.name: x.astype(np.float32)})
    y = res[-1]  # fused output for multi-head nets like TEED/PiDiNet; single output for lineart
    y = np.squeeze(y).astype(np.float32)
    if y.ndim == 3:
        y = y[0] if y.shape[0] <= 4 else y[:, :, 0]

    # For TEED/PiDiNet logits -> sigmoid if range outside [0, 1]
    if y.min() < -0.2 or y.max() > 1.5:
        y = 1.0 / (1.0 + np.exp(-np.clip(y, -20.0, 20.0)))

    # Normalize to [0, 1] and ensure white lines on black background (median should be near 0!)
    ymin, ymax = float(y.min()), float(y.max())
    if ymax > ymin + 1e-5:
        y = (y - ymin) / (ymax - ymin)
    if float(np.median(y)) > 0.5:
        y = 1.0 - y

    # Resize back to exact 1116x2480
    out_im = Image.fromarray(np.clip(np.round(y * 255.0), 0, 255).astype(np.uint8), mode="L")
    out_im = out_im.resize((W, H), Image.Resampling.BICUBIC)
    dt = time.time() - t0
    print(f"  -> done in {dt:.2f}s | size={tw}x{th} | raw=[{ymin:.3f},{ymax:.3f}] | mean={np.asarray(out_im).mean()/255:.3f}", flush=True)
    return out_im


def main(img_path, model_dir, out_dir):
    os.makedirs(out_dir, exist_ok=True)
    im = Image.open(img_path).convert("RGB")
    models = [
        ("lineart", "lineart.onnx", 768),
        ("lineart_coarse", "lineart_coarse.onnx", 768),
        ("pidi", "pidi.onnx", 768),
        ("teed", "teed.onnx", 768),
    ]
    outs = []
    for tag, fname, rw in models:
        mp = os.path.join(model_dir, fname)
        if not os.path.exists(mp):
            continue
        try:
            res = run_model(mp, im, run_w=rw)
            res.save(os.path.join(out_dir, f"nn_{tag}_raw.png"))
            outs.append((tag, res))
        except Exception as e:
            print(f"ERR {tag}: {e}", flush=True)

    # 2x2 comparison contact sheet (raw white-on-black neural outputs!)
    sheet = Image.new("RGB", (W, H), (0, 0, 0))
    for i, (tag, res) in enumerate(outs[:4]):
        thumb = res.convert("RGB").resize((W // 2, H // 2), Image.Resampling.LANCZOS)
        sheet.paste(thumb, ((i % 2) * (W // 2), (i // 2) * (H // 2)))
    sheet.save(os.path.join(out_dir, "nn_4models_compare.png"))
    print("Saved nn_4models_compare.png", flush=True)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3])
