# Frames für Android und Fire TV

Native Fassung von Frames in Kotlin und Compose. Aus einem Code entstehen zwei Apps:

| APK | Gerät | Vorlage | Kennung |
| --- | --- | --- | --- |
| `Frames-Android-<version>.apk` | Handy und Tablet ab Android 7.1 | iPhone und iPad | `app.frames.mobile` |
| `Frames-FireTV-<version>.apk` | Fire TV ab Fire OS 6, Android TV und Google TV ab 7.1 | Apple TV | `app.frames.tv` |

Zwei APKs, weil sich nicht nur die Größe unterscheidet: Am Fernseher gibt es Fokus und Fernbedienung statt Fingern, eine feste Seitenleiste, QR-Codes statt Browser und den Eintrag mit Banner auf dem Startbildschirm.

## Installieren

### Handy

1. APK auf das Handy laden und öffnen.
2. Android fragt einmal, ob der Browser oder Dateimanager Apps installieren darf. Erlauben, zurück, „Installieren“.

### Fire TV

1. Einstellungen › Mein Fire TV › Info: siebenmal auf den Gerätenamen drücken. Danach gibt es dort „Entwickleroptionen“.
2. Im Amazon Appstore die App „Downloader“ installieren.
3. Entwickleroptionen › „Unbekannte Apps installieren“ › Downloader einschalten.
4. In Downloader die Adresse der APK eingeben und installieren.

Oder vom Rechner aus, mit eingeschaltetem ADB-Debugging am Fire TV:

```bash
adb connect <IP des Fire TV>
```

```bash
adb install Frames-FireTV-<version>.apk
```

Geräte mit **Vega OS** (zum Beispiel der Fire TV Stick 4K Select) laufen nicht mit Android und können keine APKs installieren. Ob ein Gerät betroffen ist, steht unter Einstellungen › Mein Fire TV › Info: Dort muss „Fire OS“ stehen.

## Aufbau

| Ordner | Inhalt |
| --- | --- |
| `core/` | Stremio, Addons, Real-Debrid, Webtor, Jellyfin, Quellenwahl, Zeitmarken, X-Ray. Reines Kotlin ohne Android, mit Tests. Gegenstück zu `Sources/FramesCore`. |
| `app/` | Oberfläche und Player. `src/main` für beide Apps, `src/mobile` und `src/tv` nur mit Manifest und Symbolen. |
| `decoder-ffmpeg/` | Tondecoder für Dolby, DTS und TrueHD. Java und JNI stammen unverändert aus Media3 1.11.2. |

## Bauen

Voraussetzungen: JDK 21 und das Android-SDK mit `platforms;android-37.2`, `ndk;27.2.12479018` und `cmake;3.22.1`. `ANDROID_HOME` zeigt auf das SDK.

Einmal vorab die Tondecoder:

```bash
decoder-ffmpeg/baue-ffmpeg.sh
```

Tests:

```bash
./gradlew :core:test
```

Beide APKs:

```bash
./gradlew :app:assembleMobileRelease :app:assembleTvRelease -PframesVersion=0.8.0
```

Sie liegen danach unter `app/build/outputs/apk/<mobile|tv>/release/`.

## Signieren

Android installiert eine neue Version nur dann über die alte, wenn beide mit **demselben Schlüssel** signiert sind. Geht er verloren, muss man die App vor dem nächsten Update deinstallieren und neu einrichten. Der Schlüssel gehört deshalb gesichert, aber nie ins Repo.

### Releases über GitHub

Der Ablauf „Release“ baut und signiert beide APKs und hängt sie an das Release. Dafür braucht er einmalig den Schlüssel als GitHub Secret. Auf dem Mac, im Ordner des Repos:

```bash
scripts/android-schluessel.sh
```

Das Skript erzeugt den Schlüssel, sichert ihn in `~/Documents/Frames-Signierschluessel` und hinterlegt `FRAMES_KEYSTORE_BASE64` und `FRAMES_KEYSTORE_PASSWORD` bei GitHub. Den Ordner danach sichern, zum Beispiel im Passwortmanager. Ein zweiter Aufruf verwendet den vorhandenen Schlüssel weiter.

### Selbst signieren

Der Bau liest die Angaben aus `android/signierung.properties` (steht in `.gitignore`) oder aus gleichnamigen Umgebungsvariablen:

```properties
FRAMES_KEYSTORE=/pfad/zum/frames.p12
FRAMES_KEYSTORE_PASSWORD=…
FRAMES_KEY_ALIAS=frames
FRAMES_KEY_PASSWORD=…
```

Ohne diese Angaben entstehen unsignierte APKs, die sich nicht installieren lassen.

## Testen ohne Konto

Debug-Fassungen nehmen Startoptionen an:

```bash
adb shell am start -n app.frames.tv/app.frames.MainActivity --ez gast true --ez vorspann false
```

`gast` startet mit Stremios Grundausstattung, `--es bereich SETTINGS` öffnet einen Bereich, `--es video <adresse>` den Player und `--ez angehalten true` hält ihn beim ersten Bild an.

`-PframesTest=true` baut die verkleinerte Release-Fassung mit denselben Optionen und für x86-Emulatoren. Sie ist nur zum Testen da und darf nicht ausgeliefert werden.

## Unterschiede zur Apple-Fassung

- Beim Spulen läuft das Bild selbst mit, statt eines kleinen Vorschaubilds über der Zeitleiste.
- Der Glas-Stil für Logos ist eine dunkle Platte ohne Unschärfe des Hintergrunds.
- Das App-Symbol lässt sich nur am Handy wechseln, am Fernseher gibt es ein festes Banner.
- Eine Vorschau wie das Top Shelf am Apple TV gibt es auf Fire TV nicht.

## Lizenzen

- Schriften: Space Grotesk, JetBrains Mono, Azeret Mono und Chakra Petch, alle unter der SIL Open Font License 1.1. Texte in `app/src/main/assets/lizenzen`.
- FFmpeg 6.0.1: LGPL 2.1, gebaut ohne GPL- und Nonfree-Teile. Quelle und Bauweise stehen in `decoder-ffmpeg/baue-ffmpeg.sh`.
- Media3, Compose, OkHttp, Coil, ZXing: Apache 2.0.
