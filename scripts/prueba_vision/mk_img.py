# Genera la foto (sintética) de un hemograma para probar visión + OCR + interpretación.
import sys
from PIL import Image, ImageDraw, ImageFont
W, H = 900, 1100
img = Image.new("RGB", (W, H), (250, 250, 247))
d = ImageDraw.Draw(img)
def font(sz, bold=False):
    for p in (["/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"] if bold else []) + ["/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"]:
        try: return ImageFont.truetype(p, sz)
        except OSError: pass
    return ImageFont.load_default()
d.text((40, 30), "LABORATORIO DE ANÁLISIS CLÍNICOS", font=font(30, True), fill=(20, 40, 90))
d.text((40, 80), "Paciente: J. PÉREZ   Edad: 58 años   Sexo: M   Fecha: 02/12/2026", font=font(20), fill=(0, 0, 0))
d.line((40, 120, W - 40, 120), fill=(20, 40, 90), width=2)
d.text((40, 140), "HEMOGRAMA COMPLETO Y QUÍMICA", font=font(24, True), fill=(0, 0, 0))
rows = [("Determinación", "Resultado", "Unidad", "Valores de referencia"),
        ("Hemoglobina", "10,2", "g/dL", "13,5 - 17,5"),
        ("Hematocrito", "31", "%", "41 - 53"),
        ("VCM", "72", "fL", "80 - 100"),
        ("Glóbulos blancos", "7.800", "/mm³", "4.500 - 11.000"),
        ("Plaquetas", "310.000", "/mm³", "150.000 - 450.000"),
        ("Ferritina", "8", "ng/mL", "30 - 400"),
        ("Glucemia en ayunas", "131", "mg/dL", "70 - 100"),
        ("Hemoglobina glicosilada (HbA1c)", "7,1", "%", "< 5,7"),
        ("Creatinina", "1,0", "mg/dL", "0,7 - 1,3"),
        ("Colesterol LDL", "162", "mg/dL", "< 100")]
y = 200
for i, r in enumerate(rows):
    f = font(19, i == 0)
    xs = (40, 430, 560, 680)
    for x, t in zip(xs, r):
        d.text((x, y), t, font=f, fill=(0, 0, 0))
    y += 52 if i == 0 else 46
    if i == 0: d.line((40, y - 12, W - 40, y - 12), fill=(120, 120, 120), width=1)
d.text((40, y + 30), "Valores fuera de rango marcados por el sistema: no.", font=font(17), fill=(90, 90, 90))
d.text((40, H - 60), "Bioq. responsable: M.P. 0000 — Documento de prueba sintético", font=font(16), fill=(90, 90, 90))
img = img.rotate(-2, expand=False, fillcolor=(235, 235, 230))   # foto levemente torcida
img.save(sys.argv[1], quality=88)
print("ok", img.size)
