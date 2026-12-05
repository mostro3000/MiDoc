# Prueba de visión (fase 0 de MiDoc)

Mismas dos imágenes y mismo system prompt (`prompts.py`) para comparar modelos. Ver `../../docs/ANALYSIS.md` (en inglés).

- `hemograma_sintetico.jpg`: foto sintética de un análisis (generada con `mk_img.py`). Esperado: anemia
  microcítica ferropénica (Hb 10,2; Hto 31; VCM 72; ferritina 8), diabetes por criterios (glucemia 131 y
  HbA1c 7,1), LDL 162 alto; GB, plaquetas y creatinina normales.
- `rx_neumonia_lm_derecho_cc0.jpg`: "X-ray of lobar pneumonia.jpg" de Mikael Häggström (CC0, Wikimedia
  Commons), hombre de 67 años, neumonía del lóbulo medio derecho según la fuente; flecha roja borrada con
  `borrar_flecha.py`.
- `rx_normal_cc0.jpg`: control negativo. "Normal posteroanterior (PA) chest radiograph (X-ray).jpg" de Mikael
  Häggström (CC0, Wikimedia Commons), mujer de 21 años sin hallazgos; en escala de grises y reducida a
  1119×1280. Se usa con el mismo prompt `rx` (que dice "hombre de 67 años"), para que solo cambie la imagen.

Prompts (`prompts.py`): `hemograma`, `rx` y `rx_dirigida` (pregunta si hay opacidad o consolidación y dónde;
induce, así que va siempre con el control negativo).

LiteRT-LM (como en el teléfono, pero en la CPU de la PC):

    uv venv --python 3.12 /tmp/venv-midoc
    VIRTUAL_ENV=/tmp/venv-midoc uv pip install litert-lm==0.20.1 pillow
    /tmp/venv-midoc/bin/python -I vision_test.py MODELO.litertlm hemograma_sintetico.jpg --case hemograma --budget 1120

(`gemma-4-E4B-it.litertlm` admite como máximo `--budget 280`; `medgemma-2-e4b-it.litertlm`, 280/560/1120.)
`--card`: prompt y sampler de la ficha de MedGemma 2 (sin system prompt, "Describe this X-ray", temperatura
1,0, top-p 0,95, top-k 64). `--think`: razonamiento. `--seed N`: semilla (7 por defecto). En la CPU de la
notebook, con 8 hilos, la primera respuesta con imagen a 1120 tarda ~40 s.

Ollama (indicio de calidad; ver las salvedades en docs/ANALYSIS.md, sección 3):

    python3 -I ollama_test.py medgemma2:e4b rx_neumonia_lm_derecho_cc0.jpg rx --cpu --seeds 7,11,23

`--cpu` manda `num_gpu: 0`. En esta notebook el servicio tiene `OLLAMA_IGPU_ENABLE=1` y, sin esa opción,
corre en la Iris Xe por Vulkan: con la radiografía dio `vk::DeviceLostError`. En CPU, el modelo (~6 GB)
necesita la RAM libre: el 2026-12-04, con otras apps abiertas, la prueba se cortó por falta de memoria; el
2026-12-05, con ~10 GB libres, anduvo (1–1,5 min por respuesta). Ollama le da ~570–620 tokens a cada
radiografía y no se puede cambiar.

`resultados/`: salidas guardadas el 2026-12-04. Gemma 4 E4B: CPU de la notebook, 280 tokens por imagen,
semillas 7 (sin sufijo), 11 y 23. `resultados/descartados_vulkan_igpu/`: MedGemma 2 por Ollama en la Iris
Xe (hemograma con 3 semillas; la radiografía se cayó). Son válidos solo como indicio: ver docs/ANALYSIS.md,
sección 3.

MedGemma 2 (2026-12-05), radiografías: `medgemma2-e4b_notebook-cpu_<presupuesto>_<caso>.txt` es el `.litertlm`
oficial con litert-lm 0.20.1 en la CPU de la notebook, y `medgemma2-e4b_ollama-cpu_<caso>.txt`, el GGUF de
Ollama en CPU. `normal` en el nombre indica el control negativo; `card`, el prompt de la ficha.
