# Banco de pruebas en el teléfono (fase 0)

(Versión en inglés, al día: `README.md`.) El banco es `BenchActivity`, que solo está en las builds debug
(`app/src/debug/AndroidManifest.xml`). Carga un `.litertlm` con la configuración que
recibe por extras, corre las pruebas de `files/bench/plan.json`, agrega una línea JSON por prueba a
`files/bench/results.jsonl` y se cierra. Cada configuración corre en un proceso limpio.

## Pruebas (`make_plan.py` → `plan/`)

| id | qué mide |
|----|----------|
| `digits_short` | copiar 30 valores (DNI, registros, decimales) con ~500 tokens de contexto; greedy, sin penalizaciones |
| `digits_long`  | lo mismo detrás de ~7,6 mil caracteres de historia clínica (~2150 tokens de prefill) |
| `digits_xl`    | lo mismo con ~21 mil caracteres (~5500 tokens) |
| `hemograma`    | foto del hemograma sintético de `../prueba_vision/` con el prompt y sampler de la app |
| `rx`           | radiografía de neumonía (CC0) |
| `rx_s11`, `rx_s23` | `rx` con las semillas 11 y 23 |
| `rx_rgb`       | `rx` con la imagen convertida a RGB |
| `rx_card`, `rx_card_s11`, `rx_card_s23` | la radiografía con el prompt y el sampler de la ficha de MedGemma 2: sin system prompt, "Describe this X-ray", temperatura 1,0, top-p 0,95, top-k 64; semillas 7, 11 y 23 |
| `rx_card_es`   | lo mismo, en español |
| `rx_think`, `normal_think` | la radiografía con neumonía y la normal (`rx_normal.jpg`), con razonamiento: tiempo en GPU y veredicto |
| `conv_2img`    | tres turnos en la MISMA conversación: hemograma con razonamiento, una repregunta de texto y la radiografía con razonamiento (¿`maxNumImages` es por mensaje o por conversación?) |
| `think_filter` | radiografía con razonamiento y una repregunta, con `filterChannelContentFromKvCache`: si el contexto después del turno 1 no incluye el razonamiento, el filtro funciona |
| `digits_app`   | `digits_long` con el sampler de la app (0,45/40/0,9) y `NoRepeatNgramConfig(24, 512)` |
| `fill`         | turnos de relleno de ~800 tokens hasta pasar la ventana de 8192: qué hace el runtime al llenarse |

Las pruebas de varios turnos guardan cada turno en `turns` (contexto, tiempos, razonamiento aparte) y lo anotan
en `files/bench/progress_<tag>.txt` (el orquestador lo copia como `progress_<tag>.txt`), por si el proceso muere.

## Configuraciones (`en_telefono.sh`)

| tag | texto | visión | activaciones | pruebas |
|-----|-------|--------|--------------|---------|
| A   | GPU | GPU | por defecto (lo que usa IA) | todas |
| A16 | GPU | GPU | FLOAT16 explícito | dígitos |
| B   | GPU | GPU | FLOAT32 | todas (va última: #4825) |
| C   | CPU | CPU | por defecto | todas |
| D   | CPU | GPU | por defecto | imágenes |
| A2  | GPU | GPU | por defecto | `digits_short`, `digits_long` (prueba de humo) |
| Ax  | GPU | GPU | por defecto | variantes de la radiografía (`rx_card*`, `rx_s*`, `rx_rgb`) |
| A280 | GPU | GPU | por defecto, 280 tokens por imagen | `hemograma`, `rx`, `rx_card` |
| Ci  | CPU | CPU | por defecto | `rx_card`, `rx`, `hemograma`, con la caché XNNPACK ya armada |
| E   | GPU | GPU | por defecto, `maxNumImages` 4 (la app) | `rx_think`, `normal_think`, `conv_2img`, `think_filter`, `digits_app` |
| E1  | GPU | GPU | por defecto, `maxNumImages` 1 | `conv_2img` |
| F   | GPU | GPU | por defecto, `maxNumImages` 4 | `fill` (va sola: llenar la ventana puede matar el proceso) |

## Uso

```bash
# 1. compilar e instalar (desde la raíz de MiDoc)
gradle assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk
# 2. modelo en files/models/ (lo hace scripts/banco/bajar_medgemma2.sh, o a mano):
adb push M /data/local/tmp/ && adb shell run-as ar.com.mt0.midoc cp /data/local/tmp/M files/models/
# 3. plan y orquestador
python3 -I scripts/banco/make_plan.py
D=/data/local/tmp/midoc-bench; adb shell mkdir -p $D
adb push scripts/banco/plan/* scripts/banco/en_telefono.sh $D/ && adb shell chmod 644 "$D/*"
for b in plan.json digits_expected.json hemograma.jpg hemo_app.jpg rx.jpg rx_rgb.jpg rx_normal.jpg; do adb shell run-as ar.com.mt0.midoc cp $D/$b files/bench/$b; done
# 4. correr desacoplado del adb (sigue aunque se corte el Wi-Fi); MODELO BUDGET CONFIGS
adb shell "setsid nohup sh $D/en_telefono.sh gemma-4-E4B-it.litertlm 280 A,C,D,A16,B > /dev/null 2>&1 < /dev/null &"
# 5. esperar y bajar (reconecta si cambia el puerto de depuración inalámbrica)
scripts/banco/esperar_y_bajar.sh IP:PUERTO scripts/banco/resultados/<carpeta>
# 6. resumen
python3 -I scripts/banco/puntuar.py scripts/banco/resultados/<carpeta>/results.jsonl --answers
```

Para MedGemma 2: `en_telefono.sh medgemma-2-e4b-it.litertlm 1120` (y 280 para comparar).

Notas:
- El ahorro de batería del teléfono (`low_power=1`) puede bajar las velocidades: tomarlas como piso. Los
  dígitos no dependen de eso.
- Si se toca o bloquea el teléfono durante la corrida, la actividad deja de estar en primer plano y los
  tiempos de CPU dejan de valer.
- La caché de kernels de GPU ocupa 20–50 MB por combinación (`cache/lrt-<texto>-<visión>-<act>`); la primera
  carga en GPU es en frío (12,6 s con Gemma 4 E4B y 13 s con MedGemma 2), las siguientes en caliente (~8 s).
- La CPU arma una caché XNNPACK de 2,75 GB por carpeta (`cache/lrt-cpu-*`). Para liberar espacio:
  `adb shell run-as ar.com.mt0.midoc rm -rf cache/lrt-cpu-cpu-default cache/lrt-cpu-gpu-default`.
- Con texto y visión en CPU a 1120 tokens la app no llega a responder: Heimdall (Samsung) la mata al pasar
  6 GB de memoria anónima, o se va a swap. `run.log` lo anota como `murio-sin-terminar`, igual que si se la
  detiene a mano con `am force-stop`.
- `resultados/`: `gemma4_e4b_280_parcial/` (Gemma 4, configuración A), `medgemma2_e4b_1120/` (MedGemma 2:
  A, C, D, A16 y B) y `medgemma2_diag/` (MedGemma 2: Ax, A280 y Ci).
