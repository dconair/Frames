#!/bin/bash
# Richtet einmalig den Signierschlüssel für die Android- und Fire-TV-APKs ein.
#
# Der Schlüssel entsteht auf diesem Mac, wird in ~/Documents/Frames-Signierschluessel gesichert und als
# GitHub Secret hinterlegt. Er landet weder im Repo noch in einem Chat und wird nie angezeigt.
#
# Aufruf: scripts/android-schluessel.sh
# Ist die GitHub-Befehlszeile `gh` angemeldet, geht alles von selbst. Sonst öffnet sich die Seite bei GitHub,
# und die beiden Werte liegen nacheinander in der Zwischenablage.
set -euo pipefail
umask 077

REPO="dconair/Frames"
ZIEL="${FRAMES_SCHLUESSEL:-$HOME/Documents/Frames-Signierschluessel}"
SPEICHER="$ZIEL/frames.p12"
KENNWORT="$ZIEL/kennwort.txt"

if [ -f "$SPEICHER" ] && [ -f "$KENNWORT" ]; then
  echo "Vorhandener Schlüssel wird weiterverwendet: $ZIEL"
else
  if [ -e "$SPEICHER" ] || [ -e "$KENNWORT" ]; then
    echo "In $ZIEL liegt nur ein Teil des Schlüssels. Bitte erst aus der Sicherung ergänzen."
    exit 1
  fi
  mkdir -p "$ZIEL"
  ARBEIT="$(mktemp -d)"
  trap 'rm -rf "$ARBEIT"' EXIT
  # Erst fertig bauen, dann verschieben: Ein Abbruch hinterlässt so keinen halben Schlüssel.
  openssl rand -hex 24 | tr -d '\n' > "$ARBEIT/kennwort.txt"
  # 30 Jahre: Android nimmt Aktualisierungen nur mit demselben Schlüssel an.
  openssl req -x509 -newkey rsa:4096 -sha256 -days 10950 -nodes -subj "/CN=Frames" \
    -keyout "$ARBEIT/schluessel.pem" -out "$ARBEIT/zertifikat.pem" 2>/dev/null
  openssl pkcs12 -export -name frames -inkey "$ARBEIT/schluessel.pem" -in "$ARBEIT/zertifikat.pem" \
    -out "$ARBEIT/frames.p12" -passout "file:$ARBEIT/kennwort.txt"
  mv "$ARBEIT/kennwort.txt" "$KENNWORT"
  mv "$ARBEIT/frames.p12" "$SPEICHER"
  echo "Neuer Schlüssel gespeichert: $ZIEL"
fi

if command -v gh >/dev/null && gh auth status >/dev/null 2>&1; then
  base64 < "$SPEICHER" | tr -d '\n' | gh secret set FRAMES_KEYSTORE_BASE64 --repo "$REPO"
  gh secret set FRAMES_KEYSTORE_PASSWORD --repo "$REPO" < "$KENNWORT"
elif command -v pbcopy >/dev/null; then
  trap 'printf "" | pbcopy' INT TERM
  open "https://github.com/$REPO/settings/secrets/actions/new"
  base64 < "$SPEICHER" | tr -d '\n' | pbcopy
  echo
  echo "1. Im Browser bei „Name“ eintragen:  FRAMES_KEYSTORE_BASE64"
  echo "   Bei „Secret“ einfügen (Cmd+V) und auf „Add secret“ klicken."
  read -r -p "   Fertig? Dann hier die Eingabetaste drücken. " _
  open "https://github.com/$REPO/settings/secrets/actions/new"
  pbcopy < "$KENNWORT"
  echo "2. Noch einmal, mit dem Namen:  FRAMES_KEYSTORE_PASSWORD"
  read -r -p "   Fertig? Dann hier die Eingabetaste drücken. " _
  printf '' | pbcopy
else
  echo "Weder gh noch pbcopy gefunden. Bitte auf dem Mac ausführen oder gh anmelden."
  exit 1
fi

echo
echo "Fertig. Sichere den Ordner $ZIEL, zum Beispiel im Passwortmanager:"
echo "Ohne ihn lässt sich eine installierte App nicht mehr aktualisieren, nur neu installieren."
