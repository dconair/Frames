# Bilder für die README

Die Bilder in `docs/bilder/` entstehen aus den Bildschirmfotos der „Simulator-Tests“ (Artefakte am Lauf auf `main`). Die Geräterahmen und das Titelbild zeichnet `collage.html`, `render.js` macht daraus WebP.

1. Die Bildschirmfotos aus den Artefakten nach `scripts/readme-bilder/quelle/` legen, mit diesen Namen (der Ordner ist von Git ausgenommen):

   | Name | Artefakt und Bild |
   | --- | --- |
   | `tv-detail.png`, `tv-home.png`, `tv-quellen.png` | `overhaul-tvOS`: `60-landscape-5-Detail`, `60-landscape-1-Home`, `60-landscape-6-Quellen` |
   | `tv-skip.png`, `tv-pause.png` | `overhaul-tvOS`: `37-Skip-Verlauf`, `38-Skip-Ansehen` |
   | `tv-naechste.png`, `tv-folgen.png`, `tv-xray.png`, `tv-jellyfin.png` | `bilder-tvOS`: `31-Folgen-Countdown`, `34-Folgen-Liste`, `31-XRay-Besetzung`, `45c-Einrichtung-Jellyfin-Code` |
   | `ip-home.png` | `overhaul-iOS`: `60-landscape-1-Home` |
   | `ip-detail.png`, `ip-quellen.png` | `farben-iOS`: `40-limette-2-Detail`, `40-limette-3-Quellen` |
   | `ip-xray.png`, `ip-folgen.png`, `ip-filter.png`, `ip-test.png`, `ip-musik.png` | `bilder-iOS`: `30-XRay-Pause`, `34-Folgen-Liste`, `31-Filter-offen`, `49-Einrichtung-Test-fertig`, `33-XRay-Musik` |
   | `fd-<schema>.png` (14 Stück) | `farben-iOS`: `40-<schema>-2-Detail` |
   | `ic-<name>.png` | `App/Assets.xcassets/…appiconset/icon-1024.png` |

2. `node scripts/readme-bilder/render.js` aus dem Repo-Wurzelordner.

`rundgang.gif` ist ein Zusammenschnitt der Apple-TV-Aufnahme aus `overhaul-tvOS` (Start, Home, Detail, Quellen), mit ffmpeg auf 820 Pixel Breite und 12 Bilder pro Sekunde gebracht.
