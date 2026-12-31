#!/usr/bin/env python3
"""Immersive Aircraft の biplane.json を縮めて mini_biplane.json を作る。

使い方: tools/gen_data.py <biplane.json> <出力先>
SCALE を変えたら MiniBiplaneMod.SCALE も同じ値にすること。
"""
import json, sys

SCALE = 0.19          # 元の全長 約5.4 ブロック → 約1 ブロック
ENGINE_SPEED = 0.0111 # 水平飛行で秒速 約5.4 ブロック
LIFT = 0.37           # 遅くても浮くように、速さに反比例して上げる

d = json.load(open(sys.argv[1]))
d["properties"]["engineSpeed"] = ENGINE_SPEED
d["properties"]["lift"] = LIFT
d["properties"]["pushSpeed"] = 0.012 # 地上でゆっくり進む力も速さに合わせる
# 武器とロケット花火の加速は付けない
d["inventorySlots"] = [s for s in d["inventorySlots"] if s["type"] not in ("weapon", "booster")]
d["weaponMounts"] = []
for group in (d["boundingBoxes"], d["trails"], *d["passengerPositions"]):
    for e in group:
        for k in ("x", "y", "z", "width", "height", "size"):
            if k in e:
                e[k] = round(e[k] * SCALE, 5)
json.dump(d, open(sys.argv[2], "w"), indent=2)
