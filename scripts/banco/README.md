# Phone bench (phase 0)

MiDoc (`ar.com.mt0.midoc`) is the full chat app; the bench is `BenchActivity`, which is declared only in the
debug manifest (`app/src/debug/AndroidManifest.xml`), so the bench needs a debug build. It loads a `.litertlm`
with the configuration it receives as intent extras, runs the tests in `files/bench/plan.json`, appends one JSON
line per test to `files/bench/results.jsonl` and exits. Each configuration runs in a clean process.

## Tests (`make_plan.py` → `plan/`)

| id | what it measures |
|----|------------------|
| `digits_short` | copy 30 values (national ID numbers (DNI), record numbers, decimals) with ~500 tokens of context; greedy, no penalties |
| `digits_long`  | the same after ~7.6 thousand characters of clinical history (~2150 prefill tokens) |
| `digits_xl`    | the same with ~21 thousand characters (~5500 tokens) |
| `hemograma`    | photo of the synthetic blood test from `../prueba_vision/`, with the app's prompt and sampler |
| `rx`           | pneumonia X-ray (CC0) |
| `rx_s11`, `rx_s23` | `rx` with seeds 11 and 23 |
| `rx_rgb`       | `rx` with the image converted to RGB |
| `rx_card`, `rx_card_s11`, `rx_card_s23` | the X-ray with the MedGemma 2 model card's prompt and sampler: no system prompt, "Describe this X-ray", temperature 1.0, top-p 0.95, top-k 64; seeds 7, 11 and 23 |
| `rx_card_es`   | the same, in Spanish |
| `rx_think`, `normal_think` | the pneumonia X-ray and the normal one (`rx_normal.jpg`), with reasoning: time on GPU and verdict |
| `conv_2img`    | three turns in the SAME conversation: blood test with reasoning, a text follow-up question and the X-ray with reasoning (is `maxNumImages` per message or per conversation?) |
| `think_filter` | X-ray with reasoning and a follow-up question, with `filterChannelContentFromKvCache`: if the context after turn 1 does not include the reasoning, the filter works |
| `digits_app`   | `digits_long` with the app's sampler (0.45/40/0.9) and `NoRepeatNgramConfig(24, 512)` |
| `fill`         | filler turns of ~800 tokens until the 8192 window is exceeded: what the runtime does when it fills up |

Multi-turn tests save each turn in `turns` (context, times, reasoning kept separate) and log it in
`files/bench/progress_<tag>.txt` (the orchestrator copies it as `progress_<tag>.txt`), in case the process dies.

## Configurations (`en_telefono.sh`)

| tag | text | vision | activations | tests |
|-----|------|--------|-------------|-------|
| A   | GPU | GPU | default (as in the author's earlier, unpublished prototype — an on-device Gemma 4 E4B chat with RAG) | all |
| A16 | GPU | GPU | explicit FLOAT16 | digits |
| B   | GPU | GPU | FLOAT32 | all (runs last: #4825) |
| C   | CPU | CPU | default | all |
| D   | CPU | GPU | default | images |
| A2  | GPU | GPU | default | `digits_short`, `digits_long` (smoke test) |
| Ax  | GPU | GPU | default | X-ray variants (`rx_card*`, `rx_s*`, `rx_rgb`) |
| A280 | GPU | GPU | default, 280 tokens per image | `hemograma`, `rx`, `rx_card` |
| Ci  | CPU | CPU | default | `rx_card`, `rx`, `hemograma`, with the XNNPACK cache already built |
| E   | GPU | GPU | default, `maxNumImages` 4 (the app's) | `rx_think`, `normal_think`, `conv_2img`, `think_filter`, `digits_app` |
| E1  | GPU | GPU | default, `maxNumImages` 1 | `conv_2img` |
| F   | GPU | GPU | default, `maxNumImages` 4 | `fill` (runs alone: filling the window can kill the process) |

The configurations added later for the app's design (TK and TK2: where reasoning is requested; TB: the reasoning
budget; SG1 and SG2: a follow-up in a chat with an image; E2: the X-ray with reasoning; H: text on GPU with vision
on CPU) are described in [docs/DEVELOPMENT.md](../../docs/DEVELOPMENT.md#benchmark-phase-0) and their results in
[docs/ANALYSIS.md](../../docs/ANALYSIS.md).

## Usage

```bash
# 1. build and install (from the MiDoc repository root; a debug build, the only one with BenchActivity)
./gradlew assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk
# 2. model into files/models/ (scripts/banco/bajar_medgemma2.sh does it, or by hand; M = the .litertlm file):
adb push M /data/local/tmp/ && adb shell run-as ar.com.mt0.midoc cp /data/local/tmp/M files/models/
# 3. plan and orchestrator
python3 -I scripts/banco/make_plan.py
D=/data/local/tmp/midoc-bench; adb shell mkdir -p $D
adb push scripts/banco/plan/* scripts/banco/en_telefono.sh $D/ && adb shell chmod 644 "$D/*"
for b in plan.json digits_expected.json hemograma.jpg hemo_app.jpg rx.jpg rx_rgb.jpg rx_normal.jpg; do adb shell run-as ar.com.mt0.midoc cp $D/$b files/bench/$b; done
# 4. run detached from adb (it keeps going even if the Wi-Fi connection drops); MODEL BUDGET CONFIGS
adb shell "setsid nohup sh $D/en_telefono.sh gemma-4-E4B-it.litertlm 280 A,C,D,A16,B > /dev/null 2>&1 < /dev/null &"
# 5. wait and download (reconnects if the wireless debugging port changes)
scripts/banco/esperar_y_bajar.sh IP:PORT scripts/banco/resultados/<folder>
# 6. summary
python3 -I scripts/banco/puntuar.py scripts/banco/resultados/<folder>/results.jsonl --answers
```

For MedGemma 2: `en_telefono.sh medgemma-2-e4b-it.litertlm 1120` (and 280 for comparison).

Notes:
- The phone's battery saver (`low_power=1`) can lower the speeds: take them as a floor. The digits results do
  not depend on it.
- If the phone is touched or locked during the run, the activity leaves the foreground and the CPU timings are
  no longer valid.
- The GPU kernel cache takes 20–50 MB per combination (`cache/lrt-<text>-<vision>-<act>`); the first GPU load is
  cold (12.6 s with Gemma 4 E4B and 13 s with MedGemma 2), the following ones warm (~8 s).
- The CPU builds a 2.75 GB XNNPACK cache per folder (`cache/lrt-cpu-*`). To free the space:
  `adb shell run-as ar.com.mt0.midoc rm -rf cache/lrt-cpu-cpu-default cache/lrt-cpu-gpu-default`.
- With text and vision on CPU at 1120 tokens the app never gets to answer: Heimdall (Samsung) kills it when it
  goes over 6 GB of anonymous memory, or it goes to swap. `run.log` records this as `murio-sin-terminar` ("died
  without finishing"), the same as when it is stopped by hand with `am force-stop`.
- The raw results are not published (`resultados/` is not included in the repository). They covered Gemma 4 E4B
  at 280 tokens per image (configuration A, partial run), MedGemma 2 E4B at 1120 (configurations A, C, D, A16
  and B) and the MedGemma 2 X-ray diagnostics (configurations Ax, A280 and Ci).
