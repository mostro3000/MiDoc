# Vision test (MiDoc phase 0)

The same images and the same system prompt (`prompts.py`) to compare models: two test images and a negative
control. See `../../docs/ANALYSIS.md`.

- `hemograma_sintetico.jpg`: a synthetic photo of a lab report (generated with `mk_img.py`). Expected:
  microcytic iron-deficiency anemia (Hb 10.2; Hct 31; MCV 72; ferritin 8), diabetes by criteria (glucose 131
  and HbA1c 7.1), high LDL 162; white blood cells, platelets and creatinine normal.
- `rx_neumonia_lm_derecho_cc0.jpg`: "X-ray of lobar pneumonia.jpg" by Mikael Häggström (CC0, Wikimedia
  Commons), a 67-year-old man, right middle lobe pneumonia according to the source; red arrow erased with
  `borrar_flecha.py`.
- `rx_normal_cc0.jpg`: negative control. "Normal posteroanterior (PA) chest radiograph (X-ray).jpg" by Mikael
  Häggström (CC0, Wikimedia Commons), a 21-year-old woman with no findings; converted to grayscale and downscaled
  to 1119×1280. It is used with the same `rx` prompt (which says "67-year-old man", «hombre de 67 años»), so that
  only the image changes.

Prompts (`prompts.py`, in Spanish): `hemograma`, `rx` and `rx_dirigida` (asks whether there is opacity or
consolidation and where; it is a leading question, so it always goes with the negative control).

LiteRT-LM (as on the phone, but on a laptop CPU):

    uv venv --python 3.12 /tmp/venv-midoc
    VIRTUAL_ENV=/tmp/venv-midoc uv pip install litert-lm==0.20.1 pillow
    /tmp/venv-midoc/bin/python -I vision_test.py MODEL.litertlm hemograma_sintetico.jpg --case hemograma --budget 1120

(`gemma-4-E4B-it.litertlm` accepts at most `--budget 280`; `medgemma-2-e4b-it.litertlm`, 280/560/1120.)
`--card`: the MedGemma 2 model card's prompt and sampler (no system prompt, "Describe this X-ray", temperature
1.0, top-p 0.95, top-k 64). `--think`: reasoning. `--seed N`: seed (7 by default). On the laptop CPU, with 8
threads, the first answer with an image at 1120 takes ~40 s.

Ollama (an indication of quality only; see the caveats in `../../docs/ANALYSIS.md`, section 3):

    python3 -I ollama_test.py medgemma2:e4b rx_neumonia_lm_derecho_cc0.jpg rx --cpu --seeds 7,11,23

`--cpu` sends `num_gpu: 0`. Without it, on the test laptop Ollama ran on the integrated GPU via Vulkan, and with
the X-ray it failed with `vk::DeviceLostError`. On CPU, the model (~6 GB) needs ~10 GB of free RAM; with that, it
took 1–1.5 min per answer. Ollama gives each X-ray ~570–620 tokens, and this cannot be changed.

The raw outputs are not published (`resultados/` is not included in the repository). Outputs saved on
2026-12-04: Gemma 4 E4B on the laptop CPU, 280 tokens per image, seeds 7, 11 and 23; and MedGemma 2 through
Ollama on the laptop's integrated GPU (the blood test with 3 seeds; the X-ray crashed). The latter are valid
only as an indication: see `../../docs/ANALYSIS.md`, section 3.

MedGemma 2 (2026-12-05), X-rays: outputs of the official `.litertlm` with litert-lm 0.20.1 on the laptop CPU
and of the Ollama GGUF on CPU; they include runs with the negative control (`normal` in the file name) and with
the model card prompt (`card`).
