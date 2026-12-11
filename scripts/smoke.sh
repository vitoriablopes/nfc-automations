#!/usr/bin/env bash
# Teste de fumaça no emulador: instala o APK, abre cada tela por rota e captura a tela.
# Falha se o processo do app travar (FATAL EXCEPTION / ANR).
set -u
APK="$1"
OUT="$2"
PKG=br.vitoria.nfcautomations
mkdir -p "$OUT"
adb install -r -g "$APK" > "$OUT/install.txt" 2>&1 || { cat "$OUT/install.txt"; exit 1; }
adb logcat -c
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
routes="home automations nfc integrations settings editor/new editor/new?template=study editor/new?template=toggle history permissions diagnostics docs http intent spotify webapps webapp/new credentials backup variables nfc/1 nfc/2 nfc/3"
i=0
for r in $routes; do
  i=$((i+1))
  adb shell am start -W -n $PKG/.MainActivity --es route "$r" -f 0x10008000 > /dev/null 2>&1
  sleep 4
  name=$(printf "%02d_%s" $i "$(echo "$r" | tr '/?=&' '____')")
  adb exec-out screencap -p > "$OUT/$name.png"
done
# Leitura do histórico de execuções e crashes
adb logcat -d -v brief > "$OUT/logcat.txt"
grep -E "FATAL EXCEPTION|ANR in $PKG|AndroidRuntime" -A 25 "$OUT/logcat.txt" > "$OUT/crashes.txt" || true
pid=$(adb shell pidof $PKG | tr -d '\r')
echo "pid=$pid" > "$OUT/result.txt"
if [ -s "$OUT/crashes.txt" ]; then echo "crash=yes" >> "$OUT/result.txt"; cat "$OUT/crashes.txt"; exit 1; fi
echo "crash=no" >> "$OUT/result.txt"
