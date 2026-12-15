#!/usr/bin/env bash
# Instala a central num emulador, abre, tira prints e falha se ela fechar sozinha.
set -euo pipefail
P=com.edupoliglota.central; mkdir -p build/emulador
adb install -r "$1"
adb logcat -c
adb shell am start -W -n $P/.Tela
sleep 12; adb exec-out screencap -p > build/emulador/boas-vindas.png
adb shell am force-stop $P
adb shell am start -W -n $P/.Tela --ez apps true
sleep 12; adb exec-out screencap -p > build/emulador/apps.png
adb logcat -d > build/emulador/log.txt
adb shell pidof $P
! grep -E "FATAL EXCEPTION|chromium.*(Uncaught|Refused)" build/emulador/log.txt
