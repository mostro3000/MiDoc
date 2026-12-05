#!/bin/bash
# Espera a que en_telefono.sh termine ("== todo listo" en run.log) y baja resultados y logcat.
# Tolera cortes del adb por Wi-Fi: reintenta connect y, si el puerto de depuración inalámbrica cambió,
# lo vuelve a buscar con nmap (TCP connect, 30000-50000).
# uso: esperar_y_bajar.sh IP:PUERTO DESTINO [MINUTOS_MAX]
set -u
S=$1; DEST=$2; MAXMIN=${3:-75}
IP=${S%%:*}
D=/data/local/tmp/midoc-bench
mkdir -p "$DEST"

reconectar() {
  adb -s "$S" get-state > /dev/null 2>&1 && return 0
  timeout 15 adb connect "$S" > /dev/null 2>&1
  adb -s "$S" get-state > /dev/null 2>&1 && return 0
  local p
  p=$(timeout 300 nmap -Pn -sT -T4 --min-rate 1500 --max-retries 1 -p 30000-50000 "$IP" 2>/dev/null \
      | awk '/\/tcp +open/{split($1,a,"/"); print a[1]; exit}')
  if [ -n "$p" ]; then
    S=$IP:$p
    timeout 15 adb connect "$S" > /dev/null 2>&1
    sleep 2
    timeout 15 adb connect "$S" > /dev/null 2>&1   # el primer handshake TLS a veces falla
  fi
  adb -s "$S" get-state > /dev/null 2>&1
}

fin=$(( $(date +%s) + MAXMIN * 60 ))
listo=no
while [ "$(date +%s)" -lt "$fin" ]; do
  if reconectar && adb -s "$S" shell cat $D/run.log 2> /dev/null | grep -q 'todo listo'; then listo=si; break; fi
  sleep 30
done
echo "serial=$S listo=$listo"
reconectar || { echo "sin conexión con el teléfono"; exit 2; }
adb -s "$S" shell cat $D/run.log | grep -v -E '^(Stopping|Starting|Status|LaunchState|Activity|TotalTime|WaitTime|Complete)' \
  | tee "$DEST/run.log"
adb -s "$S" pull $D/results.jsonl "$DEST/results.jsonl" > /dev/null && echo "bajado results.jsonl"
for f in $(adb -s "$S" shell "ls $D" | tr -d '\r' | grep -E '^(logcat|crash)_.*\.txt$'); do
  adb -s "$S" pull "$D/$f" "$DEST/$f" > /dev/null
done
ls -la "$DEST"
[ "$listo" = si ]
