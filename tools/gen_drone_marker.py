#!/usr/bin/env python3
"""Генератор marker_drone.png — метки дрона для полноэкранной карты.

Запуск из корня репозитория: python3 tools/gen_drone_marker.py (нужен Pillow).

Стиль сверен с marker_vehicle.png: белый силуэт на прозрачном, 64x64, сглаженный;
на карте тинтуется цветом своей фракции, поэтому цвет здесь ровно белый. Рисуется
квадрокоптер сверху: четыре луча по диагоналям, кольца винтов, ромб корпуса в центре —
ромб общий с меткой техники, он и держит семейство меток вместе.

Сглаживание — суперсэмплингом x8 с уменьшением: рисовать сразу в 64px значит получить
рваные кольца, а векторного пайплайна для одной иконки заводить незачем.
"""
from pathlib import Path

from PIL import Image, ImageDraw

S = 8                      # коэффициент суперсэмплинга
N = 64                     # итоговый размер (как у остальных marker_*.png)
D = N * S
C = D / 2
WHITE = (255, 255, 255, 255)

ROTOR_R = 9.0 * S          # радиус кольца винта
ROTOR_STROKE = 2.6 * S     # толщина кольца
ARM_W = 3.4 * S            # толщина луча
OFFSET = 20.0 * S          # смещение центра винта от центра по каждой оси
BODY = 6.0 * S             # полудиагональ ромба корпуса

OUT = (Path(__file__).resolve().parent.parent
       / "src/client/resources/assets/pjmbasemod/textures/gui/map/marker_drone.png")

img = Image.new("RGBA", (D, D), (255, 255, 255, 0))
dr = ImageDraw.Draw(img)

# Лучи — первыми, кольца лягут поверх и скроют их торцы.
for sx in (-1, 1):
    for sz in (-1, 1):
        dr.line([(C, C), (C + sx * OFFSET, C + sz * OFFSET)], fill=WHITE, width=int(ARM_W))

for sx in (-1, 1):
    for sz in (-1, 1):
        cx, cy = C + sx * OFFSET, C + sz * OFFSET
        dr.ellipse([cx - ROTOR_R, cy - ROTOR_R, cx + ROTOR_R, cy + ROTOR_R],
                   outline=WHITE, width=int(ROTOR_STROKE))

dr.polygon([(C, C - BODY), (C + BODY, C), (C, C + BODY), (C - BODY, C)], fill=WHITE)

img.resize((N, N), Image.LANCZOS).save(OUT)
print(f"записано {OUT}")
