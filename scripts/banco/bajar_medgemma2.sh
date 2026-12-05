#!/bin/bash
# Consigue medgemma-2-e4b-it.litertlm, verifica tamaño y SHA-256 contra los que publica Hugging Face y lo
# copia a files/models/ de MiDoc en el teléfono (verificando el hash también allá).
#
# El repo es "gated" (términos HAI-DEF): antes hay que aceptar los términos con la cuenta de Hugging Face en
# https://huggingface.co/litert-community/medgemma-2-e4b-it-litert-lm (la aprobación es automática).
# Origen del archivo, en este orden:
#   1. ya bajado: dist/, ~/Descargas/ o ~/Downloads/ (por ejemplo, desde el navegador);
#   2. si no, lo baja con el token de $HF_TOKEN o ~/.cache/huggingface/token.
# uso: ANDROID_SERIAL=IP:PUERTO scripts/banco/bajar_medgemma2.sh
set -euo pipefail
REPO=litert-community/medgemma-2-e4b-it-litert-lm
F=medgemma-2-e4b-it.litertlm
PKG=ar.com.mt0.midoc
TMP=/data/local/tmp/midoc-bench
DIST="$(cd "$(dirname "$0")/../.." && pwd)/dist"
mkdir -p "$DIST"

TOKEN=${HF_TOKEN:-}
for t in "${HF_HOME:-$HOME/.cache/huggingface}/token" "$HOME/.cache/huggingface/token"; do
  if [ -z "$TOKEN" ] && [ -s "$t" ]; then TOKEN=$(tr -d '[:space:]' < "$t"); fi
done
# El token va en un archivo de cabeceras (no en la línea de comandos, que se ve con ps).
HDR=$(mktemp); chmod 600 "$HDR"; trap 'rm -f "$HDR"' EXIT
[ -n "$TOKEN" ] && printf 'Authorization: Bearer %s\n' "$TOKEN" > "$HDR"

# Tamaño y SHA-256 publicados. En un repo gated, Hugging Face muestra el SHA-256 solo con un token que
# tenga acceso (sin token devuelve asteriscos); el tamaño es público.
read -r WANT_SIZE WANT_SHA < <(curl -fsS -H @"$HDR" "https://huggingface.co/api/models/$REPO/tree/main" | python3 -I -c "
import json, sys
for f in json.load(sys.stdin):
    if f['path'] == '$F':
        print(f['size'], f['lfs']['oid'])")
[[ $WANT_SHA =~ ^[0-9a-f]{64}$ ]] || WANT_SHA=""

SRC=""
for c in "$DIST/$F" "$HOME/Descargas/$F" "$HOME/Downloads/$F"; do
  if [ -f "$c" ] && [ "$(stat -c %s "$c")" = "$WANT_SIZE" ]; then SRC=$c; break; fi
done

if [ -z "$SRC" ]; then
  [ -n "$TOKEN" ] || { echo "Falta el token de Hugging Face (o el archivo bajado en ~/Descargas)."; exit 3; }
  URL="https://huggingface.co/$REPO/resolve/main/$F"
  code=$(curl -s -o /dev/null -w '%{http_code}' -I -H @"$HDR" "$URL")
  case $code in
    200|302) ;;
    401) echo "El token no es válido (401)."; exit 4 ;;
    403) echo "Sin acceso (403): falta aceptar los términos HAI-DEF en https://huggingface.co/$REPO"; exit 5 ;;
    *)   echo "Respuesta inesperada de Hugging Face: $code"; exit 6 ;;
  esac
  ok=no
  for i in 1 2 3 4 5; do
    if curl -fL -C - --retry 5 --retry-delay 5 -H @"$HDR" -o "$DIST/$F.part" "$URL"; then ok=si; break; fi
    echo "reintento $i"; sleep 10
  done
  [ "$ok" = si ] || { echo "no se pudo bajar"; exit 6; }
  mv "$DIST/$F.part" "$DIST/$F"
  SRC=$DIST/$F
fi

echo "verificando $SRC ($WANT_SIZE bytes)"
[ "$(stat -c %s "$SRC")" = "$WANT_SIZE" ] || { echo "ERROR: tamaño distinto del publicado"; exit 7; }
LOCAL_SHA=$(sha256sum "$SRC" | cut -d' ' -f1)
if [ -n "$WANT_SHA" ]; then
  [ "$LOCAL_SHA" = "$WANT_SHA" ] || { echo "ERROR: SHA-256 distinto del publicado"; exit 7; }
  echo "ok: tamaño y SHA-256 coinciden con Hugging Face"
else
  echo "ok: el tamaño coincide (sin token no se ve el SHA-256 publicado; en el teléfono se compara con el de este archivo)"
fi

# Al teléfono: nombre provisorio, hash verificado allá y recién entonces el nombre final.
adb get-state > /dev/null
adb shell mkdir -p $TMP
adb push "$SRC" "$TMP/$F" | tail -1
adb shell chmod 644 "$TMP/$F"
adb shell run-as $PKG mkdir -p files/models
adb shell run-as $PKG cp "$TMP/$F" "files/models/$F.part"
adb shell rm -f "$TMP/$F"
got=$(adb shell run-as $PKG sha256sum "files/models/$F.part" | cut -d' ' -f1)
[ "$got" = "$LOCAL_SHA" ] || { echo "ERROR: en el teléfono llegó con otro hash (queda files/models/$F.part)"; exit 8; }
adb shell run-as $PKG mv "files/models/$F.part" "files/models/$F"
echo "ok: files/models/$F en el teléfono"
adb shell run-as $PKG ls -la files/models
