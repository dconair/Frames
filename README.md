<p align="center">
  <img src="docs/bilder/hero.webp" alt="Frames auf Apple TV und iPhone: Detailseite von Dune: Part Two und der Home-Bildschirm" width="100%">
</p>

<p align="center">
  <a href="https://github.com/dconair/Frames/releases/latest"><img alt="Neueste Version" src="https://img.shields.io/github/v/release/dconair/Frames?style=flat-square&label=version&labelColor=0E1012&color=C6F24E"></a>
  <img alt="Plattformen" src="https://img.shields.io/badge/Plattformen-iOS%20%C2%B7%20iPadOS%20%C2%B7%20tvOS%20%C2%B7%20macOS-A895FF?style=flat-square&labelColor=0E1012">
  <img alt="Swift und SwiftUI" src="https://img.shields.io/badge/Swift-SwiftUI-5FE0E6?style=flat-square&labelColor=0E1012">
  <a href="https://github.com/dconair/Frames/actions/workflows/ci.yml"><img alt="CI" src="https://img.shields.io/github/actions/workflow/status/dconair/Frames/ci.yml?branch=main&style=flat-square&label=CI&labelColor=0E1012"></a>
</p>

<p align="center">
  <b>Ein nativer Stremio-Client für iPhone, iPad, Apple TV und Mac.</b><br>
  Eine andere Oberfläche für dein bestehendes Stremio-Konto: anmelden, die dort installierten Addons werden geladen, fertig.
</p>

<p align="center">
  <a href="https://github.com/dconair/Frames/releases/latest"><b>Herunterladen</b></a> ·
  <a href="#funktionen">Funktionen</a> ·
  <a href="docs/auf-geraet-installieren.md">Installieren</a> ·
  <a href="#selbst-bauen">Selbst bauen</a>
</p>

<p align="center">
  <img src="docs/bilder/rundgang.gif" alt="Rundgang auf dem Apple TV: Start-Animation, Home mit wechselnder Bühne, Detailseite und Quellenliste" width="100%">
  <br><sub>Apple TV, aufgenommen im Simulator: Start, Home mit wechselnder Bühne, Detailseite, Quellenliste.</sub>
</p>

## Worum es geht

Frames spielt nur direkte Links ab, wie sie Debrid-Addons liefern. Torrents laufen auf dem Gerät nicht. Ist Real-Debrid verbunden, holt Frames Torrents aus Addons wie Torrentio beim Abspielen selbst über Real-Debrid ab (eigene Adresse `frames-torrent://<hash>`, aufgelöst erst im Player). Ohne Real-Debrid bleiben sie ausgeblendet.

Das Design heißt „Signal“: dunkle Flächen, eine leuchtende Signalfarbe für den Fokus und Farbcodes für die Technik einer Quelle (Limette für die Auflösung, Violett fürs Bild, Türkis für den Ton). Metadaten stehen in Mono-Schrift, wie auf einem Messgerät.

<p align="center">
  <img src="docs/bilder/iphone.webp" alt="Fünf iPhone-Bildschirme: Home, Detailseite, Quellen, Player mit X-Ray und Folgenliste" width="100%">
</p>

## Funktionen

### Home und Detailseite

Home, Filme und Serien zeigen die Katalogreihen deiner Addons, dazu „Weiter ansehen“, Bibliothek und eine Suche über alle Addons. Home gibt es in zwei Formen: hohe **Poster** oder **breite Kacheln** mit Szenenbildern und Logos, oben eine große Bühne mit wechselnden Titeln. Die Detailseite setzt das Logo des Titels über das Szenenbild, bei Serien mit Staffeln und Folgen.

<p align="center"><img src="docs/bilder/home-detail.webp" alt="Home mit breiten Kacheln auf dem Apple TV, daneben die Detailseite auf dem iPhone" width="100%"></p>

### Quellen auf einen Blick

Jede Quelle trägt Badges für Auflösung, Bild, Ton, Größe und Bitrate, die beste steht oben und ist als „Empfohlen“ markiert. Sortieren und Filtern geht nach Auflösung, Dolby Vision und HDR, Atmos und DTS, Fassung (Remux, Blu-ray, Web), Quelle und Sprache. Eigene Dateien vom Jellyfin-Server stehen ganz oben.

<p align="center"><img src="docs/bilder/quellen.webp" alt="Quellenliste mit Technik-Badges auf dem Apple TV, daneben der Filter auf dem iPhone" width="100%"></p>

### Der Player

Ein eigener Player auf allen Geräten: MKV und praktisch jedes andere Format, Dolby Vision, HDR10+ und Atmos über die Wege des Systems, Tonspuren und Untertitel. Dazu kommt, was man von Infuse und Netflix kennt:

- **Skip** mit getrennt einstellbaren Intervallen für vor und zurück (5, 10 oder 20 Sekunden).
- **Rückblick und Intro überspringen**, per Taste oder automatisch: die Taste füllt sich, nach 5 Sekunden wird gesprungen. Die Zeitmarken kommen aus [IntroDB](https://introdb.app) und [TheIntroDB](https://theintrodb.org) (Serien mit IMDb-Nummer), aus [AniSkip](https://aniskip.com) (Anime aus Kitsu-Katalogen) und sonst aus Kapiteln der Datei, die „Intro“, „Opening“ oder „Abspann“ heißen.
- **Nächste Folge**: sobald der Abspann läuft, erscheint eine Karte mit 10 Sekunden Countdown. Die Quelle sucht Frames selbst aus, bevorzugt aus derselben Reihe (`bingeGroup`) und vom selben Addon.
- **Folgenliste** im Player: Staffeln und Folgen durchblättern und direkt wechseln.
- **Bildvorschau beim Spulen**, aus den schon geladenen Daten und ohne zweite Verbindung zum Debrid-Dienst.
- **Wiedergabestand** geht zurück ins Stremio-Konto. Die Wiedergabe setzt dort fort, wo sie auf einem anderen Gerät endete.

<p align="center"><img src="docs/bilder/player.webp" alt="Vier Player-Szenen auf dem Apple TV: Rückblick überspringen, nächste Folge mit Countdown, Folgenliste und Pause mit X-Ray" width="100%"></p>

Den Player treibt [AetherEngine](https://github.com/superuser404notfound/AetherEngine) an (FFmpeg liest, VideoToolbox dekodiert, AVPlayer zeigt). Die Bedienung darüber ist die von Frames.

### X-Ray

Beim Pausieren erscheinen die ersten Gesichter. Über die Taste X-RAY gibt es die Besetzung mit Fotos und Rollen (bei Serien mit den Gaststars der Folge) und den Soundtrack des Titels mit Albumcovern. Mit verbundenem Spotify-Konto legt ein Tipp den Song in die eigene Playlist „Frames“ (oder in die Lieblingssongs), ohne Spotify zu öffnen. Ohne Verbindung öffnet er Spotify, auf dem Apple TV per QR-Code. Einrichtung siehe [X-Ray und Spotify](#x-ray-und-spotify).

<p align="center"><img src="docs/bilder/xray.webp" alt="X-Ray mit Besetzung auf dem Apple TV, daneben der Soundtrack auf dem iPhone" width="100%"></p>

### Geführte Ersteinrichtung

Nach der Anmeldung führt Frames durch sechs Schritte: Stremio-Konto, Real-Debrid (Gerätecode wie am Fernseher oder API-Schlüssel), Webtor (WebTorrent in der Cloud, persönliche Addon-Adresse), Jellyfin (eigener Server per Quick Connect, optional), Addons (Vorschlag Torrentio) und ein Verbindungstest mit echter Quellenabfrage. Unter Einstellungen › Verbindungen lässt sie sich jederzeit wieder öffnen.

<p align="center"><img src="docs/bilder/einrichtung.webp" alt="Jellyfin verbinden per Quick-Connect-Code auf dem Apple TV, daneben der abgeschlossene Verbindungstest auf dem iPhone" width="100%"></p>

### 14 Farbschemata

In den Einstellungen wechselt die ganze App ihr Schema: Flächen, Signalfarbe, Leuchten und die Farbcodes der Badges. Dreizehn dunkle Schemata, darunter OLED in echtem Schwarz, und ein helles (Papier). Der Player bleibt immer dunkel. Ebenfalls wählbar: zwei Schriftpaare (Space Grotesk mit JetBrains Mono oder Chakra Petch mit Azeret Mono) und die Form der Tasten (kantig oder Kapsel).

<p align="center"><img src="docs/bilder/farbschemata.webp" alt="Die Detailseite in allen 14 Farbschemata, von Limette bis Papier" width="100%"></p>

### Start, App-Symbole und Top Shelf

Acht Start-Animationen, wechselnd oder fest, sieben App-Symbole zur Wahl und auf dem Apple TV ein Top Shelf mit „Weiter ansehen“. Details in [docs/start-symbole-top-shelf.md](docs/start-symbole-top-shelf.md).

<p align="center"><img src="docs/bilder/symbole.webp" alt="Die sieben App-Symbole von Frames" width="100%"></p>

## Installieren

Fertige Dateien für Mac, iPhone, iPad und Apple TV liegen unter [Releases](https://github.com/dconair/Frames/releases/latest). Wie sie mit einer kostenlosen Apple-ID auf die Geräte kommen, auch von Windows aus, steht in [docs/auf-geraet-installieren.md](docs/auf-geraet-installieren.md).

Für Android-Handys und Fire TV liegen dort fertig signierte APKs. Installation, Aufbau und Bau stehen in [android/LIESMICH.md](android/LIESMICH.md).

## Selbst bauen

Voraussetzungen: Xcode 27 oder neuer, Geräte ab iOS 18, tvOS 18 oder macOS 15, und [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`).

```sh
xcodegen generate
open Frames.xcodeproj
```

In Xcode das Ziel „Frames“ wählen, ein Gerät aussuchen (iPhone, iPad, Apple TV oder „My Mac“) und starten. Für ein echtes Gerät unter „Signing & Capabilities“ das eigene Team eintragen. Die ausführliche Anleitung mit kostenloser Apple-ID steht in [docs/auf-geraet-installieren.md](docs/auf-geraet-installieren.md).

### Aufbau

| Ort | Inhalt |
| --- | --- |
| `Sources/FramesCore` | Stremio-Konto-API, Addon-Protokoll, Auswertung und Reihenfolge der Streams, Einstellungen. Ohne UI, mit Tests. |
| `Sources/FramesUI` | Das Signal-Design (Farben, Schriften, Fokus, Bewegung) und alle Screens in SwiftUI. |
| `App` | Der Einstiegspunkt der App. |
| `project.yml` | Beschreibung des Xcode-Projekts für iOS, tvOS und macOS. |

### Prüfen

- `swift test` prüft den Kern mit festen Beispieldaten.
- `swift run frames-check` läuft gegen die echten Server: Anmeldung, Addons, Bibliothek, Kataloge, Suche, Details, Quellen und der Abruf des besten direkten Links. Mit `FRAMES_EMAIL` und `FRAMES_PASSWORD` in der Umgebung nimmt es das eigene Konto, sonst die Grundausstattung von Stremio. In der CI heißt der Lauf „Konto-Check“.
- „Simulator-Tests“ startet die App im iPhone- und im Apple-TV-Simulator, bedient sie, spielt ein Testvideo im Player und legt Bildschirmfotos als Paket am Lauf ab. Aus diesen Aufnahmen stammen auch die Bilder auf dieser Seite.

Die Zugangsdaten liegen als Secrets `FRAMES_EMAIL` und `FRAMES_PASSWORD` im Repo. In Protokollen stehen weder Links noch Titel aus dem Konto.

## X-Ray und Spotify

Besetzung kommt von [TVmaze](https://www.tvmaze.com/api) (CC BY-SA), der Soundtrack von [MusicBrainz](https://musicbrainz.org), die Cover aus dem [Cover Art Archive](https://coverartarchive.org). Mit Spotify-Verbindung zeigt jeder Song das Cover seines Originalalbums. Beide ohne Schlüssel. Wer in genau dieser Szene spielt oder welcher Song gerade läuft, gibt es als freie Quelle nicht. Das X-Ray zeigt deshalb Besetzung und Soundtrack des Titels.

Ohne Einrichtung öffnet ein Song die Suche in Spotify. Damit Songs mit einem Tipp in der Playlist „Frames“ landen, wie bei Shazam:

1. Auf [developer.spotify.com](https://developer.spotify.com/dashboard) eine App anlegen, API „Web API“. Spotify verlangt dafür ein Premium-Konto.
2. Als Redirect-URI `http://127.0.0.1:43821/spotify` eintragen.
3. Die Client-ID in Frames unter Einstellungen › X-Ray und Spotify einfügen und „Verbinden“ wählen.

Frames nimmt den Rücksprung von Spotify kurz auf 127.0.0.1 an, der Code verlässt das Gerät nicht. Ein Geheimnis braucht die App dank PKCE nicht. Auf dem Apple TV gibt es keinen Browser für die Anmeldung, dort zeigt jeder Song einen QR-Code fürs Handy.

## Hinweise

- Das Passwort geht nur an Stremio. Gespeichert wird allein der Sitzungsschlüssel.
- Die Adressen von Debrid-Addons enthalten den persönlichen Schlüssel. Frames schreibt sie nie in Logs oder Fehlermeldungen.
- Schriften: Space Grotesk, JetBrains Mono, Chakra Petch und Azeret Mono, alle unter der SIL Open Font License. Die Lizenztexte liegen neben den Schriftdateien.
- AetherEngine steht unter LGPL-3.0 mit App-Store-Ausnahme, FFmpeg und die übrigen Abhängigkeiten unter ihren eigenen Lizenzen.
- Die Bildschirmfotos zeigen Kataloge und Bilder aus öffentlichen Stremio-Addons. Die Rechte an Postern, Szenenbildern und Logos liegen bei den jeweiligen Studios.
- Frames ist kein offizielles Stremio-Produkt.
