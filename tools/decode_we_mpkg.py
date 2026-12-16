#!/usr/bin/env python3
"""
Extract and decode active frame from Wallpaper Engine Android .mpkg (PKGM / TEXV / ETC2_RGBA8 or PNG/JPG).
Vectorized pure-NumPy ETC2 RGB decoder (Individual, Differential, T, H, Planar modes).
"""
import json
import os
import struct
import sys
import lz4.block
import numpy as np
from PIL import Image

MOD_TABLE = np.array([
    [2, 8, -2, -8],
    [5, 17, -5, -17],
    [9, 29, -9, -29],
    [13, 42, -13, -42],
    [18, 60, -18, -60],
    [24, 80, -24, -80],
    [33, 106, -33, -106],
    [47, 183, -47, -183],
], dtype=np.int32)

DIST_TABLE = np.array([3, 6, 11, 16, 23, 32, 41, 64], dtype=np.int32)


def _s3(v):
    return np.where(v >= 4, v - 8, v)


def _ext4(v):
    return (v << 4) | v


def _ext5(v):
    return (v << 3) | (v >> 2)


def decode_etc2_rgb_blocks(b8):
    """Decode array of shape (..., 8) uint8 ETC2 RGB blocks -> (..., 4, 4, 3) uint8."""
    orig_shape = b8.shape[:-1]
    b = b8.reshape(-1, 8).astype(np.int32)
    N = b.shape[0]

    # Big-endian 64-bit block: b[:,0] is MSB (bits 63..56), b[:,7] is LSB (bits 7..0)
    b0, b1, b2, b3, b4, b5, b6, b7 = [b[:, i] for i in range(8)]
    diff = (b3 >> 1) & 1
    flip = b3 & 1

    # Differential color components (5-bit base + 3-bit signed delta)
    R = (b0 >> 3) & 0x1f
    dR = _s3(b0 & 0x07)
    G = (b1 >> 3) & 0x1f
    dG = _s3(b1 & 0x07)
    B = (b2 >> 3) & 0x1f
    dB = _s3(b2 & 0x07)

    r_ovf = (R + dR < 0) | (R + dR > 31)
    g_ovf = (G + dG < 0) | (G + dG > 31)
    b_ovf = (B + dB < 0) | (B + dB > 31)

    is_T = (diff == 1) & r_ovf
    is_H = (diff == 1) & (~r_ovf) & g_ovf
    is_P = (diff == 1) & (~r_ovf) & (~g_ovf) & b_ovf
    is_etc1 = (~is_T) & (~is_H) & (~is_P)

    # Pixel index bits (MSB in b4..b5, LSB in b6..b7). ETC scans column-major: idx = x*4 + y!
    msb_word = (b4 << 8) | b5
    lsb_word = (b6 << 8) | b7

    # Build (N, 4, 4) pixel index in [0..3] (y, x)
    # ETC2 pixel index mapping: bit position = x*4 + y
    pidx = np.zeros((N, 4, 4), dtype=np.int32)
    for y in range(4):
        for x in range(4):
            bit = x * 4 + y
            m = (msb_word >> bit) & 1
            l = (lsb_word >> bit) & 1
            # For ETC1: msb=0,lsb=0 -> table[0](+s); 0,1 -> table[1](+l); 1,0 -> table[2](-s); 1,1 -> table[3](-l)
            # For T/H: value is (m<<1)|l
            pidx[:, y, x] = (m << 1) | l

    out = np.zeros((N, 4, 4, 3), dtype=np.int32)

    # 1) ETC1 (Individual + Differential)
    if np.any(is_etc1):
        idx1 = np.where(is_etc1)[0]
        df = diff[idx1]
        fl = flip[idx1]
        # Base colors
        r1 = np.where(df == 0, _ext4((b0[idx1] >> 4) & 0xf), _ext5(R[idx1]))
        r2 = np.where(df == 0, _ext4(b0[idx1] & 0xf), _ext5(R[idx1] + dR[idx1]))
        g1 = np.where(df == 0, _ext4((b1[idx1] >> 4) & 0xf), _ext5(G[idx1]))
        g2 = np.where(df == 0, _ext4(b1[idx1] & 0xf), _ext5(G[idx1] + dG[idx1]))
        b1c = np.where(df == 0, _ext4((b2[idx1] >> 4) & 0xf), _ext5(B[idx1]))
        b2c = np.where(df == 0, _ext4(b2[idx1] & 0xf), _ext5(B[idx1] + dB[idx1]))

        t1 = (b3[idx1] >> 5) & 7
        t2 = (b3[idx1] >> 2) & 7

        # Subblock mask: flip==0 -> left/right (x<2 is sub0), flip==1 -> top/bottom (y<2 is sub0)
        yy, xx = np.meshgrid(np.arange(4), np.arange(4), indexing='ij')
        sub2 = np.where(fl[:, None, None] == 0, xx[None, :, :] >= 2, yy[None, :, :] >= 2)

        br = np.where(sub2, r2[:, None, None], r1[:, None, None])
        bg = np.where(sub2, g2[:, None, None], g1[:, None, None])
        bb = np.where(sub2, b2c[:, None, None], b1c[:, None, None])
        tbl = np.where(sub2, t2[:, None, None], t1[:, None, None])
        mod = MOD_TABLE[tbl, pidx[idx1]]

        out[idx1, :, :, 0] = br + mod
        out[idx1, :, :, 1] = bg + mod
        out[idx1, :, :, 2] = bb + mod

    # 2) T-mode
    if np.any(is_T):
        idxT = np.where(is_T)[0]
        r1 = _ext4((((b0[idxT] >> 3) & 3) << 2) | (b0[idxT] & 3))
        g1 = _ext4((b1[idxT] >> 4) & 0xf)
        b1c = _ext4(b1[idxT] & 0xf)
        r2 = _ext4((b2[idxT] >> 4) & 0xf)
        g2 = _ext4(b2[idxT] & 0xf)
        b2c = _ext4((b3[idxT] >> 4) & 0xf)
        da = ((b3[idxT] >> 2) & 3) << 1 | (b3[idxT] & 1)
        d = DIST_TABLE[da]

        # 4 paint colors: [c1, c2+d, c2, c2-d]
        pr = np.stack([r1, r2 + d, r2, r2 - d], axis=-1)
        pg = np.stack([g1, g2 + d, g2, g2 - d], axis=-1)
        pb = np.stack([b1c, b2c + d, b2c, b2c - d], axis=-1)
        pi = pidx[idxT]
        n_idx = np.arange(len(idxT))[:, None, None]
        out[idxT, :, :, 0] = pr[n_idx, pi]
        out[idxT, :, :, 1] = pg[n_idx, pi]
        out[idxT, :, :, 2] = pb[n_idx, pi]

    # 3) H-mode
    if np.any(is_H):
        idxH = np.where(is_H)[0]
        r1 = _ext4((b0[idxH] >> 3) & 0xf)
        g1 = _ext4(((b0[idxH] & 7) << 1) | ((b1[idxH] >> 4) & 1))
        b1c = _ext4(((b1[idxH] & 8)) | (b1[idxH] & 7)) # wait: bits 51, 50..48 -> b1 bit 3, and b1 bits 2..0? No:
        # Exact H-mode bit layout (bits 63..32 = b0..b3):
        # R1a: 62..59 = (b0>>3)&0xf
        # G1a: 58..56 = b0&7, G1b: 52 = (b1>>4)&1 -> G1 = ((b0&7)<<1)|((b1>>4)&1)
        # B1a: 51 = (b1>>3)&1, B1b: 49..47 = ((b1&3)<<1)|((b2>>7)&1) -> B1 = (((b1>>3)&1)<<3)|((b1&3)<<1)|((b2>>7)&1)
        # R2:  46..43 = (b2>>3)&0xf
        # G2:  42..39 = ((b2&7)<<1)|((b3>>7)&1)
        # B2:  38..35 = (b3>>3)&0xf
        # da:  34 = (b3>>2)&1, db: 32 = b3&1
        b1c = _ext4((((b1[idxH] >> 3) & 1) << 3) | ((b1[idxH] & 3) << 1) | ((b2[idxH] >> 7) & 1))
        r2 = _ext4((b2[idxH] >> 3) & 0xf)
        g2 = _ext4(((b2[idxH] & 7) << 1) | ((b3[idxH] >> 7) & 1))
        b2c = _ext4((b3[idxH] >> 3) & 0xf)
        c1_val = (r1 << 16) | (g1 << 8) | b1c
        c2_val = (r2 << 16) | (g2 << 8) | b2c
        lsb = np.where(c1_val >= c2_val, 1, 0)
        d_idx = (((b3[idxH] >> 2) & 1) << 2) | ((b3[idxH] & 1) << 1) | lsb
        d = DIST_TABLE[d_idx]
        pr = np.stack([r1 + d, r1 - d, r2 + d, r2 - d], axis=-1)
        pg = np.stack([g1 + d, g1 - d, g2 + d, g2 - d], axis=-1)
        pb = np.stack([b1c + d, b1c - d, b2c + d, b2c - d], axis=-1)
        pi = pidx[idxH]
        n_idx = np.arange(len(idxH))[:, None, None]
        out[idxH, :, :, 0] = pr[n_idx, pi]
        out[idxH, :, :, 1] = pg[n_idx, pi]
        out[idxH, :, :, 2] = pb[n_idx, pi]

    # 4) Planar mode
    if np.any(is_P):
        idxP = np.where(is_P)[0]
        # Bits 63..0 across b0..b7:
        w = (b0[idxP].astype(np.uint64) << 56) | (b1[idxP].astype(np.uint64) << 48) | \
            (b2[idxP].astype(np.uint64) << 40) | (b3[idxP].astype(np.uint64) << 32) | \
            (b4[idxP].astype(np.uint64) << 24) | (b5[idxP].astype(np.uint64) << 16) | \
            (b6[idxP].astype(np.uint64) << 8)  | b7[idxP].astype(np.uint64)
        def bits(hi, lo):
            return ((w >> np.uint64(lo)) & np.uint64((1 << (hi - lo + 1)) - 1)).astype(np.int32)
        ro = bits(62, 57)
        go = (bits(56, 56) << 6) | bits(54, 49)
        bo = (bits(48, 48) << 5) | (bits(44, 43) << 3) | bits(41, 39)
        rh = (bits(38, 34) << 1) | bits(32, 32)
        gh = bits(31, 25)
        bh = bits(24, 19)
        rv = bits(18, 13)
        gv = bits(12, 6)
        bv = bits(5, 0)
        # Expand 6/7-bit to 8-bit
        ro = (ro << 2) | (ro >> 4); rh = (rh << 2) | (rh >> 4); rv = (rv << 2) | (rv >> 4)
        go = (go << 1) | (go >> 6); gh = (gh << 1) | (gh >> 6); gv = (gv << 1) | (gv >> 6)
        bo = (bo << 2) | (bo >> 4); bh = (bh << 2) | (bh >> 4); bv = (bv << 2) | (bv >> 4)

        yy, xx = np.meshgrid(np.arange(4), np.arange(4), indexing='ij')
        xx = xx[None, :, :]; yy = yy[None, :, :]
        out[idxP, :, :, 0] = (xx * (rh - ro)[:, None, None] + yy * (rv - ro)[:, None, None] + 4 * ro[:, None, None] + 2) >> 2
        out[idxP, :, :, 1] = (xx * (gh - go)[:, None, None] + yy * (gv - go)[:, None, None] + 4 * go[:, None, None] + 2) >> 2
        out[idxP, :, :, 2] = (xx * (bh - bo)[:, None, None] + yy * (bv - bo)[:, None, None] + 4 * bo[:, None, None] + 2) >> 2

    return np.clip(out, 0, 255).astype(np.uint8).reshape(orig_shape + (4, 4, 3))


def extract_wallpaper_from_mpkg(mpkg_path, align_pos=50.0, target_w=1116, target_h=2480):
    f = open(mpkg_path, 'rb')
    mlen = struct.unpack('<I', f.read(4))[0]
    _ = f.read(mlen)
    count = struct.unpack('<I', f.read(4))[0]
    entries = {}
    for _ in range(count):
        nlen = struct.unpack('<I', f.read(4))[0]
        name = f.read(nlen).decode('utf-8', 'replace')
        off, sz = struct.unpack('<II', f.read(8))
        entries[name] = (off, sz)
    data_start = f.tell()

    # Pick largest .tex in materials/
    tex_names = [k for k in entries if k.endswith('.tex')]
    tex_names.sort(key=lambda k: entries[k][1], reverse=True)
    if not tex_names:
        raise RuntimeError("No .tex found in mpkg")
    off, sz = entries[tex_names[0]]
    f.seek(data_start + off)
    buf = f.read(sz)

    pos = 0
    def rstr():
        nonlocal pos
        end = buf.index(b'\x00', pos)
        s = buf[pos:end].decode('ascii')
        pos = end + 1
        return s

    _v1 = rstr(); _v2 = rstr()
    fmt, flags, tex_w, tex_h, img_w, img_h, _unk = struct.unpack_from('<7I', buf, pos); pos += 28
    _bver = rstr()
    img_cnt, free_fmt, is_vid = struct.unpack_from('<3I', buf, pos); pos += 12
    mip_cnt = struct.unpack_from('<I', buf, pos)[0]; pos += 4
    mw, mh, lz4_flag, uncomp_sz, comp_sz = struct.unpack_from('<5I', buf, pos); pos += 20
    mip_data = buf[pos:pos + comp_sz]

    # Check sprite frame size in TEXS tail if present
    frame_w, frame_h = img_w, img_h
    texs_idx = buf.find(b'TEXS', pos + comp_sz)
    if texs_idx != -1:
        end = buf.index(b'\x00', texs_idx) + 1
        scnt, sw, sh = struct.unpack_from('<3I', buf, end)
        if 0 < sw <= mw and 0 < sh <= mh:
            frame_w, frame_h = sw, sh

    raw = lz4.block.decompress(mip_data, uncompressed_size=uncomp_sz) if lz4_flag else mip_data

    # Decode ETC2_RGBA8 (16 bytes/block, RGB in bytes 8..15) or RGBA8888 (4 bytes/pixel)
    if uncomp_sz == mw * mh:
        bx_tot = mw // 4
        bx_f = frame_w // 4
        by_f = frame_h // 4
        blocks = np.frombuffer(raw[:by_f * bx_tot * 16], dtype=np.uint8).reshape(by_f, bx_tot, 16)[:, :bx_f, 8:16]
        rgb = decode_etc2_rgb_blocks(blocks)  # (by_f, bx_f, 4, 4, 3)
        rgb = rgb.transpose(0, 2, 1, 3, 4).reshape(by_f * 4, bx_f * 4, 3)
        im = Image.fromarray(rgb)
    elif uncomp_sz == mw * mh * 4:
        arr = np.frombuffer(raw, dtype=np.uint8).reshape(mh, mw, 4)[:frame_h, :frame_w, :3]
        im = Image.fromarray(arr)
    else:
        raise RuntimeError(f"Unsupported TEX layout: fmt={fmt} mw={mw} mh={mh} uncomp={uncomp_sz}")

    # Apply Wallpaper Engine "cover" + alignmentposition (0..100%) to target_w x target_h
    sw, sh = im.size
    scale = max(target_w / sw, target_h / sh)
    nw, nh = int(round(sw * scale)), int(round(sh * scale))
    im_scaled = im.resize((nw, nh), Image.Resampling.LANCZOS)
    x0 = int(round((nw - target_w) * (align_pos / 100.0)))
    y0 = int(round((nh - target_h) * 0.5))
    x0 = max(0, min(nw - target_w, x0))
    y0 = max(0, min(nh - target_h, y0))
    return im, im_scaled.crop((x0, y0, x0 + target_w, y0 + target_h))


if __name__ == "__main__":
    mpkg = sys.argv[1]
    out_raw = sys.argv[2]
    out_crop = sys.argv[3]
    align = float(sys.argv[4]) if len(sys.argv) > 4 else 42.476254
    raw_im, crop_im = extract_wallpaper_from_mpkg(mpkg, align_pos=align)
    raw_im.save(out_raw)
    crop_im.save(out_crop)
    print(f"Decoded raw={raw_im.size} -> cropped={crop_im.size} (align={align:.2f}%)")
