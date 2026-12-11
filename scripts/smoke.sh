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
# ---------- Fluxos ponta a ponta (sem hardware NFC) ----------
UI="python3 scripts/ui.py"
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
route() { adb shell am start -W -n $PKG/.MainActivity --es route "$1" -f 0x10008000 > /dev/null 2>&1; sleep 4; }
swipe_up() { adb shell input swipe 540 1900 540 500 300; sleep 1; }

# E2E 1: modelo "Alternar entre dois estados" → salvar e testar (1ª execução: inicia sessão)
route "editor/new?template=toggle"
swipe_up; swipe_up
$UI tap "Salvar e testar" | tee -a "$OUT/e2e.txt"
sleep 6; shot "e2e_01_run_toggle_1"
$UI tap "Fechar" >> "$OUT/e2e.txt" 2>&1; sleep 1
# 2ª execução pela lista (deve encerrar a sessão e mostrar a duração)
route "automations"
$UI tap "Executar" | tee -a "$OUT/e2e.txt"
sleep 6; shot "e2e_02_run_toggle_2"
$UI tap "Detalhes" >> "$OUT/e2e.txt" 2>&1 || true
sleep 3; shot "e2e_03_execution_detail"
route "history"; shot "e2e_04_history"
route "variables"; shot "e2e_05_variables"

# E2E 2: modelo "Pomodoro" (Não Perturbe sem permissão → bloqueado, sem travar)
route "editor/new?template=pomodoro"
swipe_up; swipe_up
$UI tap "Salvar e testar" | tee -a "$OUT/e2e.txt"
sleep 6; shot "e2e_06_run_pomodoro_blocked"
$UI tap "Fechar" >> "$OUT/e2e.txt" 2>&1 || true
route "home"; shot "e2e_07_home_after"

# E2E 3: editor — adicionar ação "Definir volume" e testar isoladamente
route "editor/new"
$UI tap "Adicionar ação ou bloco" | tee -a "$OUT/e2e.txt"; sleep 2
$UI tap "Áudio e mídia" | tee -a "$OUT/e2e.txt"; sleep 1
$UI tap "Definir volume" | tee -a "$OUT/e2e.txt"; sleep 2
shot "e2e_08_step_sheet"
$UI tap "Testar ação" | tee -a "$OUT/e2e.txt"; sleep 4
shot "e2e_09_step_test"

# Leitura do histórico de execuções e crashes
adb logcat -d -v brief > "$OUT/logcat.txt"
grep -E "FATAL EXCEPTION|ANR in $PKG|AndroidRuntime" -A 25 "$OUT/logcat.txt" > "$OUT/crashes.txt" || true
pid=$(adb shell pidof $PKG | tr -d '\r')
echo "pid=$pid" > "$OUT/result.txt"
if [ -s "$OUT/crashes.txt" ]; then echo "crash=yes" >> "$OUT/result.txt"; cat "$OUT/crashes.txt"; exit 1; fi
echo "crash=no" >> "$OUT/result.txt"
