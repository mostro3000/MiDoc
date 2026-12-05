# Borra la flecha roja: máscara de píxeles rojizos dilatada + relleno con textura copiada
# de la misma zona desplazada (siguiendo el patrón de costillas) y mezcla suave en el borde.
import sys, numpy as np, cv2
im = cv2.imread(sys.argv[1])                                   # BGR
b, g, r = [im[..., i].astype(np.int32) for i in range(3)]
mask = ((r - np.maximum(g, b)) > 25).astype(np.uint8) * 255
mask = cv2.dilate(mask, np.ones((9, 9), np.uint8))
gray = cv2.cvtColor(im, cv2.COLOR_BGR2GRAY)
base = cv2.inpaint(gray, mask, 12, cv2.INPAINT_TELEA)           # estructura de baja frecuencia
# textura: alta frecuencia tomada de una zona vecina sin flecha (desplazada a la derecha/abajo)
best = None
for dx in range(-140, 141, 10):
    for dy in range(-140, 141, 10):
        if abs(dx) < 60 and abs(dy) < 60: continue
        sh = np.roll(np.roll(mask, dy, 0), dx, 1)
        if (sh & mask).any(): continue
        src = np.roll(np.roll(gray, -dy, 0), -dx, 1)
        diff = np.abs(cv2.GaussianBlur(src, (0, 0), 15).astype(np.int32) - cv2.GaussianBlur(base, (0, 0), 15).astype(np.int32))[mask > 0].mean()
        if best is None or diff < best[0]: best = (diff, dx, dy)
_, dx, dy = best
src = np.roll(np.roll(gray, -dy, 0), -dx, 1).astype(np.float32)
hf = src - cv2.GaussianBlur(src, (0, 0), 6)
fill = np.clip(base.astype(np.float32) + hf, 0, 255)
alpha = cv2.GaussianBlur((mask > 0).astype(np.float32), (0, 0), 3)
out = (alpha * fill + (1 - alpha) * gray.astype(np.float32)).astype(np.uint8)
cv2.imwrite(sys.argv[2], out, [cv2.IMWRITE_JPEG_QUALITY, 92])
print("mask px:", int((mask > 0).sum()), "offset textura:", dx, dy)
