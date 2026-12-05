#!/system/bin/sh
# Corre EN EL TELÉFONO, desacoplado del adb (sigue aunque se corte la conexión por Wi-Fi):
#   adb shell "setsid nohup sh /data/local/tmp/midoc-bench/en_telefono.sh [MODELO] [BUDGET] [CONFIGS] \
#              > /dev/null 2>&1 < /dev/null &"
# Lanza BenchActivity una vez por configuración (proceso limpio cada vez), espera files/bench/done_<tag>,
# guarda el logcat de cada corrida y al final copia results.jsonl a /data/local/tmp/midoc-bench/.
# Progreso: /data/local/tmp/midoc-bench/run.log (la última línea es "== todo listo").
PKG=ar.com.mt0.midoc
D=/data/local/tmp/midoc-bench
MODEL=${1:-gemma-4-E4B-it.litertlm}
BUDGET=${2:-280}
# Orden: B (GPU FP32) al final porque en este teléfono es el caso que se sabe que falla (#4825):
# si se cuelga en initialize() solo demora el cierre, no las demás corridas.
CONFIGS=${3:-A,C,D,A16,B}
LOG=$D/run.log

log() { echo "$(date +%H:%M:%S) $*" >> $LOG; }
temp() { dumpsys battery | grep -m1 'temperature' | tr -dc 0-9; }          # décimas de °C
thermal() { dumpsys thermalservice | grep -m1 'Thermal Status' | tr -dc 0-9; }

# Enfría hasta batería <= 35,0 °C (máx. 6 min) para que el orden de las corridas no sesgue tanto.
cool() {
  i=0
  while [ "$(temp)" -gt 350 ] && [ $i -lt 36 ]; do sleep 10; i=$((i + 1)); done
}

runcfg() {
  tag=$1; shift
  cool
  log "inicio $tag temp=$(temp) thermal=$(thermal) $*"
  since=$(date '+%m-%d %H:%M:%S.000')
  input keyevent KEYCODE_WAKEUP
  am start -S -W -n $PKG/.BenchActivity --es tag "$tag" --es model "$MODEL" --ei budget "$BUDGET" \
    --ei maxTokens 8192 "$@" >> $LOG 2>&1
  sleep 3
  pid=$(pidof $PKG)
  t=0; st=""
  while :; do
    if run-as $PKG ls files/bench/done_$tag > /dev/null 2>&1; then
      st=$(run-as $PKG cat files/bench/done_$tag); break
    fi
    if [ -z "$(pidof $PKG)" ]; then
      sleep 3
      run-as $PKG ls files/bench/done_$tag > /dev/null 2>&1 && continue
      st="murio-sin-terminar"; break
    fi
    if [ $t -ge 1800 ]; then st="timeout-30min"; am force-stop $PKG; break; fi
    sleep 5; t=$((t + 5))
  done
  log "fin $tag estado=$st ${t}s temp=$(temp) thermal=$(thermal) pid=$pid"
  [ -n "$pid" ] && logcat -d --pid="$pid" > $D/logcat_$tag.txt 2>&1
  run-as $PKG cat files/bench/progress_$tag.txt > $D/progress_$tag.txt 2>/dev/null
  logcat -d -b crash -t "$since" > $D/crash_$tag.txt 2>&1
  sleep 5
}

mkdir -p $D
: > $LOG
# Resultados anteriores: se guardan aparte, no se pisan.
run-as $PKG sh -c 'cd files/bench && { [ -f results.jsonl ] && mv results.jsonl results_$(date +%s).jsonl; rm -f done_*; }'
log "modelo=$MODEL budget=$BUDGET configs=$CONFIGS low_power=$(settings get global low_power) bateria=$(dumpsys battery | grep -m1 'level' | tr -dc 0-9)%"
for c in $(echo "$CONFIGS" | tr ',' ' '); do
  case $c in
    # A = lo que usa ../IA (GPU, activaciones por defecto); A16 fija FLOAT16 para saber si el default lo es.
    A)   runcfg A   --es backend gpu --es vision gpu --es act default ;;
    A16) runcfg A16 --es backend gpu --es vision gpu --es act f16 --es tests digits_short,digits_long,digits_xl ;;
    B)   runcfg B   --es backend gpu --es vision gpu --es act f32 ;;
    C)   runcfg C   --es backend cpu --es vision cpu --es act default ;;
    # D: texto en CPU (= C para los dígitos), visión en GPU: solo las pruebas con imagen.
    D)   runcfg D   --es backend cpu --es vision gpu --es act default --es tests hemograma,rx ;;
    A2)  runcfg A2  --es backend gpu --es vision gpu --es act default --es tests digits_short,digits_long ;;
    # Diagnóstico de la radiografía. Ax: GPU con el prompt y el sampler de la ficha, en inglés y en español,
    # otras semillas y la imagen en RGB. A280: GPU con 280 tokens por imagen (el --ei budget repetido pisa al
    # general: am start se queda con el último). Ci: CPU con la caché XNNPACK ya armada (la 1.ª corrida de C
    # la mató Heimdall, el límite de 6 GB de memoria anónima por app de Samsung); va última por eso.
    Ax)   runcfg Ax   --es backend gpu --es vision gpu --es act default --es tests rx_card,rx_card_s11,rx_card_s23,rx_card_es,rx_s11,rx_s23,rx_rgb ;;
    A280) runcfg A280 --es backend gpu --es vision gpu --es act default --es tests hemograma,rx,rx_card --ei budget 280 ;;
    Ci)   runcfg Ci   --es backend cpu --es vision cpu --es act default --es tests rx_card,rx,hemograma ;;
    # Motor de la app: razonamiento, dos imágenes en la misma conversación (maxNumImages 4 y 1), filtro del
    # razonamiento en la caché y dígitos con el sampler de la app. F llena la ventana (puede matar el proceso: va sola).
    E)   runcfg E   --es backend gpu --es vision gpu --es act default --ei maxImages 4 --es tests rx_think,normal_think,conv_2img,think_filter,digits_app ;;
    E1)  runcfg E1  --es backend gpu --es vision gpu --es act default --ei maxImages 1 --es tests conv_2img ;;
    F)   runcfg F   --es backend gpu --es vision gpu --es act default --ei maxImages 4 --es tests fill ;;
    # TK: dónde hay que pedir el razonamiento (conversación o mensaje); solo texto.
    TK)  runcfg TK  --es backend gpu --es vision gpu --es act default --ei maxImages 4 --es tests tk_conv_true,tk_conv_true_msg_false,tk_conv_false_msg_true,tk_conv_null_msg_true,tk_conv_null_msg_false,tk_conv_null ;;
    TK2) runcfg TK2 --es backend gpu --es vision gpu --es act default --ei maxImages 4 --es tests tk2_ngram,tk2_maxout,tk2_turn2,tk2_onoff,tk2_img,tk2_app ;;
    TB)  runcfg TB  --es backend gpu --es vision gpu --es act default --ei maxImages 4 --es tests tb_b64,tb_b256_2t ;;
    SG1) runcfg SG1 --es backend gpu --es vision gpu --es act default --ei maxImages 4 --es tests sg_app,sg_guia ;;
    SG2) runcfg SG2 --es backend gpu --es vision gpu --es act default --ei maxImages 4 --es tests sg_sin_ngram,sg_s7 ;;
    E2)  runcfg E2  --es backend gpu --es vision gpu --es act default --ei maxImages 4 --es tests rx_think_s11,rx_think_s23,normal_think ;;
    # H: texto en GPU y visión en CPU. Con razonamiento, la GPU dio "normal" 0/3 ante la neumonía y la CPU de la
    # notebook 3/3: separa si es el codificador de visión. Puede matarla Heimdall (memoria anónima): no relanzar.
    H)   runcfg H   --es backend gpu --es vision cpu --es act default --ei maxImages 4 --es tests rx_think,rx_think_s11,rx_think_s23,normal_think ;;
    *)  log "config desconocida: $c" ;;
  esac
done
run-as $PKG cat files/bench/results.jsonl > $D/results.jsonl
log "== todo listo bateria=$(dumpsys battery | grep -m1 'level' | tr -dc 0-9)%"
