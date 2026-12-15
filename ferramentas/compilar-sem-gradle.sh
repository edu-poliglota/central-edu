#!/usr/bin/env bash
# Compila, testa e assina um APK de teste sem Gradle nem internet (só para conferir o código).
# Precisa de aapt, dalvik-exchange, zipalign, apksigner, junit4 e android.jar (variável ANDROID_JAR).
# O aapt do apt não lê os recursos do Android 14 em diante: aponte RES_JAR para o android.jar do 13.
set -euo pipefail
cd "$(dirname "$0")/.."
B=build/teste; V=${1:-0.0.0}; IFS=. read -r a b c <<< "$V"; N=$((a*10000+b*100+c)); [ $N -gt 0 ] || N=1
rm -rf $B; mkdir -p $B/{gen/com/edupoliglota/central,classes,testes}
sed 's/<manifest /<manifest package="com.edupoliglota.central" /' app/src/main/AndroidManifest.xml > $B/AndroidManifest.xml
echo "package com.edupoliglota.central; final class BuildConfig { static final String VERSION_NAME = \"$V\"; }" > $B/gen/com/edupoliglota/central/BuildConfig.java
aapt package -f -m -J $B/gen -M $B/AndroidManifest.xml -S app/src/main/res -A app/src/main/assets -I "${RES_JAR:-$ANDROID_JAR}" \
  --min-sdk-version 26 --target-sdk-version 35 --version-code $N --version-name "$V" -F $B/base.apk
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$ANDROID_JAR" -d $B/classes \
  $(find app/src/main/java $B/gen -name '*.java')
J=/usr/share/java; CP=$J/junit4.jar:$J/hamcrest.jar:$J/com.android.json.jar
javac -nowarn -encoding UTF-8 -cp "$CP:$B/classes" -d $B/testes $(find app/src/test -name '*.java')
(cd app && java -cp "../$B/testes:../$B/classes:$CP" org.junit.runner.JUnitCore com.edupoliglota.central.RegrasTest)
dalvik-exchange --dex --min-sdk-version=26 --output=$B/classes.dex $B/classes
(cd $B && zip -q base.apk classes.dex)
zipalign -f 4 $B/base.apk $B/alinhado.apk
[ -f build/teste.keystore ] || keytool -genkeypair -keystore build/teste.keystore -storepass android -alias t -keyalg RSA -dname CN=Teste -validity 9999 2>/dev/null
apksigner sign --ks build/teste.keystore --ks-pass pass:android --out $B/central.apk $B/alinhado.apk
ls -l $B/central.apk
