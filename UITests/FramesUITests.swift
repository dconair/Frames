import XCTest

/// Startet Frames im Simulator und bedient die App wie ein Mensch. Alles läuft gegen die echten Server.
/// Zeilen mit „FRAMES-UI“ landen im Protokoll der CI, die Bilder im Ergebnispaket.
final class FramesUITests: XCTestCase {
    #if os(tvOS)
    private let sections = ["Home", "Filme", "Serien", "Bibliothek", "Suche", "Addons", "Einstellungen"]
    #else
    /// Untere Leiste und die Auswahl oben auf der Seite.
    /// Auf dem iPad steht stattdessen die Seitenleiste wie auf dem Fernseher.
    private let sections = [
        "Home", "Suche", "Bibliothek", "Mehr", "ALLE", "FILME", "SERIEN", "EINSTELLUNGEN", "ADDONS",
        "Filme", "Serien", "Addons", "Einstellungen",
    ]
    #endif
    private let sampleMP4 = "https://media.w3.org/2010/05/sintel/trailer.mp4"
    private let sampleMKV = "https://test-videos.co.uk/vids/jellyfish/mkv/1080/Jellyfish_1080_10s_5MB.mkv"

    override func setUp() {
        continueAfterFailure = true
    }

    // MARK: Rundgang ohne Konto

    /// Home mit den Katalogen der Standard-Addons, eine Detailseite, dann die übrigen Bereiche.
    func testRundgangOhneKonto() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast"]
        app.launch()
        snap("00-Start")

        XCTAssertTrue(waitForContent(in: app, seconds: 60), "Auf Home sind keine Kataloge erschienen.")
        sleep(5)
        snap("01-Home")
        note("Home", texts(in: app))

        openFirstTitle(in: app)
        sleep(6)
        snap("02-Detail")
        let detail = texts(in: app)
        note("Detail", detail)
        XCTAssertFalse(detail.isEmpty, "Die Detailseite ist leer.")

        let play = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'ABSPIELEN'")).firstMatch
        if play.exists {
            activate(play, in: app)
            sleep(8)
            snap("03-Quellen")
            note("Quellen", texts(in: app))
            goBack(in: app)
        }
        goBack(in: app)

        for (index, name) in ["Suche", "Addons", "Einstellungen"].enumerated() {
            guard openSection(name, in: app) else {
                note(name, ["nicht erreicht"])
                continue
            }
            sleep(3)
            snap("0\(index + 4)-\(name)")
            note(name, texts(in: app))
        }
    }

    // MARK: Sortieren und Filtern

    /// Öffnet die Quellenliste mit einer festen Beispielliste, sortiert nach Bitrate, filtert auf 1080p und Webtor
    /// und spielt die erste verbliebene Quelle. Die Beispielzeilen führen alle auf ein frei verfügbares Testvideo.
    func testQuellenSortierenUndFiltern() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast", "-frames-beispielquellen"]
        app.launch()
        XCTAssertTrue(waitForContent(in: app, seconds: 60), "Auf Home sind keine Kataloge erschienen.")
        sleep(4)
        openFirstTitle(in: app)
        sleep(5)
        let play = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'ABSPIELEN'")).firstMatch
        XCTAssertTrue(play.waitForExistence(timeout: 20), "Auf der Detailseite fehlt „Abspielen“.")
        activate(play, in: app)

        let toggle = app.buttons["quellen-filter"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 20), "Über der Quellenliste fehlt „Sortieren & Filtern“.")
        let state = app.staticTexts["quellen-stand"]
        sleep(3)
        snap("30-Quellen")
        print("FRAMES-UI Filter vorher: \(state.label)")
        XCTAssertTrue(state.label.contains("10 QUELLEN"), "Die Beispielliste ist nicht vollständig: \(state.label)")

        openFilters(toggle, in: app)
        sleep(2)
        snap("31-Filter-offen")
        let choices = [
            ("BITRATE", ["BESTE ZUERST", "BITRATE", "KLEINSTE", "TON", "FASSUNG"]),
            ("1080p", ["2160p", "1080p", "720p"]),
            ("WEBTOR", ["RD", "WEBTOR"]),
        ]
        for (step, (label, row)) in choices.enumerated() {
            let found = choose(label, among: row, in: app)
            XCTAssertTrue(found, "Die Auswahl „\(label)“ ließ sich nicht treffen.")
            sleep(2)
            snap("3\(step + 2)-Filter-\(label)")
            print("FRAMES-UI Filter nach \(label): \(state.label)")
        }
        XCTAssertTrue(state.label.contains("BITRATE"), "Die Sortierung steht nicht im Stand: \(state.label)")
        XCTAssertTrue(state.label.contains("2 FILTER"), "Die Filter stehen nicht im Stand: \(state.label)")
        XCTAssertTrue(state.label.contains("2 VON 10 QUELLEN"), "1080p von Webtor sind genau zwei Zeilen: \(state.label)")

        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Webtor.io'")).firstMatch
        XCTAssertTrue(row.exists, "Nach dem Filtern fehlt die Webtor-Zeile.")
        print("FRAMES-UI Filter erste Zeile: \(row.label)")
        XCTAssertTrue(row.label.contains("6,4 GB"), "Mit Sortierung nach Bitrate steht die größere Datei oben: \(row.label)")
        openRow(row, in: app)

        let status = app.descendants(matching: .any)["player-status"]
        XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
        var hasPicture = false
        for _ in 0..<60 where !hasPicture {
            hasPicture = status.label.contains("bild=true")
            if !hasPicture { sleep(1) }
        }
        print("FRAMES-UI Filter Player: \(status.label)")
        XCTAssertTrue(hasPicture, "Die gefilterte Quelle spielt nicht: \(status.label)")
        sleep(4)
        snap("35-Player-aus-gefilterter-Liste")
    }

    // MARK: Ersteinrichtung

    /// Führt die Einrichtung einmal ganz durch: Anmeldung, Real-Debrid per Gerätecode, Webtor, Torrentio, Verbindungstest.
    /// Stremio-Konto, Real-Debrid und Webtor beantwortet ein Testdienst in der App, Kataloge und Torrentio sind echt.
    func testEinrichtung() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-einrichtung"]
        app.launch()

        XCTAssertTrue(app.staticTexts["Mit Stremio anmelden"].waitForExistence(timeout: 30), "Die Anmeldung ist nicht erschienen.")
        sleep(3)
        snap("40-Einrichtung-Anmeldung")
        let login = app.buttons.matching(NSPredicate(format: "label == 'ANMELDEN'")).firstMatch
        press(login, in: app)

        let title = app.staticTexts["einrichtung-titel"]
        XCTAssertTrue(title.waitForExistence(timeout: 30), "Nach der Anmeldung fehlt die Einrichtung.")
        sleep(2)
        snap("41-Einrichtung-RealDebrid")
        note("Einrichtung Real-Debrid", texts(in: app))

        press(app.buttons["realdebrid-code"], in: app)
        let code = app.staticTexts["realdebrid-geraetecode"]
        XCTAssertTrue(code.waitForExistence(timeout: 20), "Der Gerätecode ist nicht erschienen.")
        sleep(2)
        snap("42-Einrichtung-Geraetecode")
        print("FRAMES-UI Einrichtung Code: \(code.label)")
        let connected = app.staticTexts["realdebrid-status"]
        XCTAssertTrue(connected.waitForExistence(timeout: 40), "Real-Debrid wurde nicht verbunden.")
        sleep(2)
        snap("43-Einrichtung-RealDebrid-verbunden")
        print("FRAMES-UI Einrichtung Real-Debrid: \(connected.label)")
        next(in: app)

        XCTAssertTrue(app.buttons["webtor-hinzufuegen"].waitForExistence(timeout: 10), "Der Webtor-Schritt fehlt.")
        sleep(2)
        snap("44-Einrichtung-Webtor")
        press(app.buttons["webtor-hinzufuegen"], in: app)
        let webtor = app.staticTexts["webtor-status"]
        XCTAssertTrue(webtor.waitForExistence(timeout: 30), "Webtor wurde nicht eingerichtet.")
        sleep(2)
        snap("45-Einrichtung-Webtor-verbunden")
        next(in: app)

        // Jellyfin: Server unter der vorgegebenen Adresse suchen, dann Quick Connect mit Code.
        XCTAssertTrue(app.buttons["jellyfin-suchen"].waitForExistence(timeout: 10), "Der Jellyfin-Schritt fehlt.")
        sleep(2)
        snap("45a-Einrichtung-Jellyfin")
        press(app.buttons["jellyfin-suchen"], in: app)
        XCTAssertTrue(app.buttons["jellyfin-quickconnect"].waitForExistence(timeout: 20), "Der Jellyfin-Server wurde nicht gefunden.")
        sleep(1)
        snap("45b-Einrichtung-Jellyfin-gefunden")
        press(app.buttons["jellyfin-quickconnect"], in: app)
        let jellyfinCode = app.staticTexts["jellyfin-code"]
        XCTAssertTrue(jellyfinCode.waitForExistence(timeout: 20), "Der Quick-Connect-Code ist nicht erschienen.")
        sleep(2)
        snap("45c-Einrichtung-Jellyfin-Code")
        let jellyfin = app.staticTexts["jellyfin-status"]
        XCTAssertTrue(jellyfin.waitForExistence(timeout: 40), "Jellyfin wurde nicht verbunden.")
        sleep(2)
        snap("45d-Einrichtung-Jellyfin-verbunden")
        print("FRAMES-UI Einrichtung Jellyfin: \(jellyfin.label)")
        next(in: app)

        let torrentio = app.buttons["torrentio-hinzufuegen"]
        XCTAssertTrue(torrentio.waitForExistence(timeout: 10), "Der Vorschlag für Torrentio fehlt.")
        sleep(2)
        snap("46-Einrichtung-Addons")
        press(torrentio, in: app)
        let added = app.staticTexts["addons-meldung"]
        XCTAssertTrue(added.waitForExistence(timeout: 40), "Nach „Torrentio hinzufügen“ kam keine Meldung.")
        print("FRAMES-UI Einrichtung Addons: \(added.label)")
        sleep(2)
        snap("47-Einrichtung-Addons-Torrentio")
        next(in: app)

        let result = app.staticTexts["test-ergebnis"]
        sleep(3)
        snap("48-Einrichtung-Test-laeuft")
        XCTAssertTrue(result.waitForExistence(timeout: 90), "Der Verbindungstest ist nicht fertig geworden.")
        sleep(2)
        snap("49-Einrichtung-Test-fertig")
        note("Einrichtung Test", texts(in: app))
        print("FRAMES-UI Einrichtung Ergebnis: \(result.label)")

        press(app.buttons["einrichtung-fertig"], in: app)
        XCTAssertTrue(waitForContent(in: app, seconds: 60), "Nach der Einrichtung sind keine Kataloge erschienen.")
        sleep(4)
        snap("50-Einrichtung-Home")
    }

    private func next(in app: XCUIApplication) {
        press(app.buttons["einrichtung-weiter"], in: app)
        sleep(2)
    }

    /// Drückt eine Taste: auf dem iPhone antippen, am Fernseher den Fokus hinbewegen und auswählen.
    private func press(_ element: XCUIElement, in app: XCUIApplication) {
        XCTAssertTrue(element.waitForExistence(timeout: 20), "Taste \(element) fehlt.")
        #if os(tvOS)
        let remote = XCUIRemote.shared
        // Jeder Schritt setzt den Fokus selbst auf seine Haupttaste. Erst wenn das nicht greift, wird gesucht.
        for _ in 0..<4 where !element.hasFocus { usleep(500_000) }
        let route: [XCUIRemote.Button] = Array(repeating: .down, count: 8) + Array(repeating: .right, count: 4)
            + Array(repeating: .up, count: 10) + Array(repeating: .left, count: 4)
        for direction in route where !element.hasFocus {
            remote.press(direction)
            usleep(600_000)
        }
        print("FRAMES-UI Fokus: \(focusedLabel(in: app)) für \(element.label)")
        remote.press(.select)
        #else
        for _ in 0..<4 where !element.isHittable { app.swipeUp() }
        element.tap()
        #endif
    }

    // MARK: Echtes Konto

    /// Meldet sich mit dem Konto aus den Secrets an. Es werden weder Bilder noch Titel festgehalten.
    func testAnmeldungMitKonto() throws {
        let environment = ProcessInfo.processInfo.environment
        guard let email = environment["FRAMES_EMAIL"], !email.isEmpty,
              let password = environment["FRAMES_PASSWORD"], !password.isEmpty else {
            throw XCTSkip("Keine Zugangsdaten hinterlegt.")
        }
        let app = XCUIApplication()
        app.launchEnvironment = ["FRAMES_TEST_EMAIL": email, "FRAMES_TEST_PASSWORD": password]
        app.launch()

        let loaded = waitForContent(in: app, seconds: 90)
        try skipIfPasswordResetRequired(in: app, loaded: loaded)
        let stillAtLogin = app.staticTexts["Mit Stremio anmelden"].exists
        XCTAssertFalse(stillAtLogin, "Die App steht nach der Anmeldung noch auf der Anmeldeseite.")
        XCTAssertTrue(loaded, "Nach der Anmeldung sind keine Kataloge erschienen.")
        print("FRAMES-UI Konto: angemeldet=\(!stillAtLogin) Elemente auf Home=\(app.buttons.count - sections.count)")

        if openSection("Bibliothek", in: app) {
            sleep(5)
            print("FRAMES-UI Konto: Einträge in der Bibliothek sichtbar=\(max(0, app.buttons.count - sections.count))")
        }
    }

    // MARK: Vorschau

    /// Ein Rundgang mit dem echten Konto für die Bildschirmaufnahme: Start, Home, Filme, Detail, Quellen, Player.
    /// Läuft nur, wenn die Aufnahme ausdrücklich verlangt ist.
    func testVorschauMitKonto() throws {
        let environment = ProcessInfo.processInfo.environment
        guard environment["FRAMES_VORSCHAU"] == "1",
              let email = environment["FRAMES_EMAIL"], !email.isEmpty,
              let password = environment["FRAMES_PASSWORD"], !password.isEmpty else {
            throw XCTSkip("Keine Vorschau verlangt.")
        }
        let app = XCUIApplication()
        app.launchEnvironment = ["FRAMES_TEST_EMAIL": email, "FRAMES_TEST_PASSWORD": password]
        app.launch()
        let loaded = waitForContent(in: app, seconds: 90)
        try skipIfPasswordResetRequired(in: app, loaded: loaded)
        XCTAssertTrue(loaded, "Nach der Anmeldung sind keine Kataloge erschienen.")
        sleep(5)
        browse(in: app)

        XCTAssertTrue(openSection("Filme", in: app), "Der Bereich Filme ließ sich nicht öffnen.")
        sleep(5)
        openFirstTitle(in: app)
        sleep(6)

        let play = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'ABSPIELEN'")).firstMatch
        XCTAssertTrue(play.waitForExistence(timeout: 20), "Auf der Detailseite fehlt „Abspielen“.")
        activate(play, in: app)

        let source = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'EMPFOHLEN'")).firstMatch
        let hasSource = source.waitForExistence(timeout: 40)
        print("FRAMES-UI Vorschau: Quellen gefunden=\(hasSource)")
        XCTAssertTrue(hasSource, "Für den Film kam keine abspielbare Quelle.")
        sleep(4)
        guard hasSource else { return }
        select(source, in: app)

        var picture = false
        for _ in 0..<90 where !picture {
            picture = app.activityIndicators.count == 0 && !app.staticTexts["WIEDERGABE NICHT MÖGLICH"].exists
            sleep(1)
        }
        sleep(25)
        print("FRAMES-UI Vorschau: Fehlermeldung im Player=\(app.staticTexts["WIEDERGABE NICHT MÖGLICH"].exists)")
        #if os(tvOS)
        XCUIRemote.shared.press(.right)
        sleep(6)
        XCUIRemote.shared.press(.right)
        XCUIRemote.shared.press(.right)
        sleep(8)
        XCUIRemote.shared.press(.select)
        sleep(4)
        #else
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
        sleep(2)
        let forward = app.buttons.matching(NSPredicate(format: "label CONTAINS '»'")).firstMatch
        if forward.exists, forward.isHittable {
            forward.tap()
            sleep(6)
        }
        sleep(6)
        #endif
        XCTAssertFalse(app.staticTexts["WIEDERGABE NICHT MÖGLICH"].exists, "Der Player meldet einen Fehler.")
    }

    // MARK: Player

    /// Spielt eine frei verfügbare MKV-Datei an. Das ist der Behälter, in dem die meisten Debrid-Dateien kommen.
    func testPlayerSpieltMKV() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast"]
        app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMKV]
        app.launch()

        let status = app.descendants(matching: .any)["player-status"]
        XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
        var hasPicture = false
        for _ in 0..<60 where !hasPicture {
            hasPicture = status.label.contains("bild=true")
            if !hasPicture { sleep(1) }
        }
        print("FRAMES-UI MKV nach dem Start: \(status.label)")
        XCTAssertTrue(hasPicture, "Der Player zeigt kein Bild: \(status.label)")
        snap("20-Player-MKV")
    }

    /// Spielt ein frei verfügbares Video ab und prüft, dass Bild und Zeit laufen.
    func testPlayerSpieltVideo() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast"]
        app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMP4]
        app.launch()

        let status = app.descendants(matching: .any)["player-status"]
        XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")

        var hasPicture = false
        for _ in 0..<60 where !hasPicture {
            hasPicture = status.label.contains("bild=true")
            if !hasPicture { sleep(1) }
        }
        print("FRAMES-UI Player nach dem Start: \(status.label)")
        XCTAssertTrue(hasPicture, "Der Player zeigt kein Bild: \(status.label)")
        snap("10-Player-Start")

        let before = time(in: status.label)
        sleep(6)
        let after = time(in: status.label)
        print("FRAMES-UI Player nach 6 s: \(status.label)")
        XCTAssertGreaterThan(after, before, "Die Wiedergabe läuft nicht weiter.")
        snap("11-Player-läuft")

        #if os(tvOS)
        XCUIRemote.shared.press(.right)
        sleep(3)
        print("FRAMES-UI Player nach Skip vor: \(status.label) (vorher zeit=\(after))")
        snap("12-Player-Skip")
        XCUIRemote.shared.press(.select)
        sleep(2)
        print("FRAMES-UI Player nach Pause: \(status.label)")
        snap("13-Player-Pause")
        #endif
    }

    // MARK: X-Ray

    /// Das Testvideo tritt als Folge einer bekannten Serie auf. Pausieren zeigt die Gesichter,
    /// die X-Ray-Taste öffnet Besetzung und Musik.
    func testXRay() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast", "-frames-xray"]
        app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMP4]
        app.launch()

        let status = app.descendants(matching: .any)["player-status"]
        XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
        var hasPicture = false
        for _ in 0..<60 where !hasPicture {
            hasPicture = status.label.contains("bild=true")
            if !hasPicture { sleep(1) }
        }
        sleep(4)

        // Pause: über der Zeitleiste erscheinen die ersten Gesichter.
        #if os(tvOS)
        XCUIRemote.shared.press(.select)
        #else
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
        sleep(1)
        let pause = app.buttons["PAUSE"]
        if pause.exists { pause.tap() }
        #endif
        let teaser = app.descendants(matching: .any)["xray-teaser"]
        print("FRAMES-UI X-Ray-Vorschau beim Pausieren: \(teaser.waitForExistence(timeout: 20))")
        sleep(3)
        snap("30-XRay-Pause")

        let button = app.buttons["xray-button"]
        XCTAssertTrue(button.waitForExistence(timeout: 20), "Die X-Ray-Taste fehlt.")
        #if os(tvOS)
        XCUIRemote.shared.press(.down)
        sleep(2)
        // Bei Serien steht der Fokus zuerst auf FOLGEN, X-RAY liegt rechts daneben.
        for _ in 0..<4 where !button.hasFocus {
            XCUIRemote.shared.press(.right)
            sleep(1)
        }
        print("FRAMES-UI Fokus vor X-Ray: \(focusedLabel(in: app))")
        XCUIRemote.shared.press(.select)
        #else
        if !button.isHittable {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
            sleep(1)
        }
        button.tap()
        #endif
        let cranston = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Bryan Cranston'")).firstMatch
        let hasCast = cranston.waitForExistence(timeout: 20)
        sleep(2)
        print("FRAMES-UI X-Ray Besetzung gefunden=\(hasCast)")
        XCTAssertTrue(hasCast, "Im X-Ray fehlt die Besetzung.")
        snap("31-XRay-Besetzung")

        #if os(tvOS)
        for _ in 0..<5 {
            XCUIRemote.shared.press(.down)
            sleep(1)
        }
        snap("32-XRay-Besetzung-weiter")
        for _ in 0..<8 {
            XCUIRemote.shared.press(.up)
        }
        sleep(1)
        XCUIRemote.shared.press(.right)
        sleep(1)
        XCUIRemote.shared.press(.select)
        #else
        app.swipeUp()
        sleep(2)
        snap("32-XRay-Besetzung-weiter")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'MUSIK'")).firstMatch.tap()
        #endif
        let music = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Music From the Original Series'")).firstMatch
        let hasMusic = music.waitForExistence(timeout: 30)
        print("FRAMES-UI X-Ray Musik gefunden=\(hasMusic)")
        XCTAssertTrue(hasMusic, "Im X-Ray fehlt der Soundtrack.")
        sleep(3)
        #if os(iOS)
        // Die Besetzung war gescrollt. Die Musik beginnt trotzdem oben.
        XCTAssertTrue(music.isHittable, "Die Musik öffnet mitten in der Liste.")
        #endif
        snap("33-XRay-Musik")

        #if os(tvOS)
        // Ein Song zeigt auf dem Fernseher den QR-Code für Spotify.
        for _ in 0..<2 {
            XCUIRemote.shared.press(.down)
            sleep(1)
        }
        XCUIRemote.shared.press(.select)
        sleep(3)
        snap("34-XRay-QR")
        XCUIRemote.shared.press(.menu)
        sleep(2)
        #endif
    }

    // MARK: Start-Animationen und App-Symbol

    /// Startet die App einmal je Start-Animation und hält sie mit Bildschirmfotos fest. Die CI nimmt dazu ein Video auf.
    func testStartanimationen() {
        let styles = ["stapel", "filmstreifen", "auffaechern", "zeichnen", "blitz", "abtaster", "countdown", "huepfer"]
        for style in styles {
            let app = XCUIApplication()
            app.launchArguments = ["-frames-gast", "-frames-start", style]
            app.launch()
            usleep(900_000)
            snap("20-Start-\(style)-1")
            usleep(900_000)
            snap("20-Start-\(style)-2")
            sleep(2)
            print("FRAMES-UI Start-Animation \(style) gelaufen")
            app.terminate()
        }
    }

    /// Zeigt unter Einstellungen den Bereich „Start“ mit der Wahl der Animation und der App-Symbole.
    func testStartEinstellungen() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast"]
        app.launch()
        XCTAssertTrue(waitForContent(in: app, seconds: 60), "Home ist nicht erschienen.")
        guard openSection("Einstellungen", in: app) else {
            XCTFail("Einstellungen nicht erreicht")
            return
        }
        sleep(2)
        #if os(tvOS)
        let remote = XCUIRemote.shared
        for _ in 0..<9 {
            remote.press(.down)
            usleep(300_000)
        }
        #else
        app.swipeUp()
        app.swipeUp()
        #endif
        sleep(2)
        snap("30-Einstellungen-Start-1")
        let chip = app.buttons["BLITZ"].firstMatch
        if chip.waitForExistence(timeout: 5) {
            #if os(tvOS)
            for _ in 0..<4 where !chip.hasFocus {
                XCUIRemote.shared.press(.right)
                usleep(300_000)
            }
            XCUIRemote.shared.press(.select)
            #else
            chip.tap()
            #endif
            sleep(2)
            snap("31-Einstellungen-Start-Vorschau")
            sleep(2)
            snap("32-Einstellungen-Start-Vorschau")
        } else {
            note("Start-Einstellungen", texts(in: app))
        }
        #if !os(tvOS)
        app.swipeUp()
        sleep(1)
        snap("33-Einstellungen-Symbole")
        #endif
    }

    // MARK: Farbschemata

    private let colorThemes = [
        "limette", "bernstein", "signalrot", "kobalt", "phosphor", "neon", "graphit",
        "oled", "mitternacht", "petrol", "kupfer", "aurora", "karmin", "papier",
    ]

    /// Startet die App einmal je Farbschema und hält Home, Detailseite und Quellen mit Badges fest.
    /// Läuft mit der festen Beispielliste, zeigt also nichts aus dem Konto. Im hellen Schema läuft zum Schluss
    /// noch der Player an, der dunkel bleiben soll.
    func testFarbschemata() {
        for theme in colorThemes {
            let app = XCUIApplication()
            app.launchArguments = ["-frames-gast", "-frames-beispielquellen", "-frames-farbe", theme, "-frames-start", "stapel"]
            app.launch()
            guard waitForContent(in: app, seconds: 60) else {
                XCTFail("Home ist im Schema \(theme) nicht erschienen.")
                app.terminate()
                continue
            }
            sleep(4)
            snap("40-\(theme)-1-Home")
            openFirstTitle(in: app)
            sleep(5)
            snap("40-\(theme)-2-Detail")
            let play = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'ABSPIELEN'")).firstMatch
            if play.waitForExistence(timeout: 15) {
                activate(play, in: app)
                sleep(4)
                snap("40-\(theme)-3-Quellen")
                if theme == "papier" {
                    let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Webtor.io'")).firstMatch
                    if row.waitForExistence(timeout: 5) {
                        openRow(row, in: app)
                        let status = app.descendants(matching: .any)["player-status"]
                        if status.waitForExistence(timeout: 30) {
                            sleep(6)
                            snap("40-\(theme)-4-Player")
                        }
                    }
                }
            }
            print("FRAMES-UI Farbschema \(theme) aufgenommen")
            app.terminate()
        }
    }

    /// Einstellungen › Erscheinungsbild: die Auswahl der Farbschemata, dann ein Wechsel zu Kobalt und zu Papier.
    func testFarbschemaWaehlen() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast", "-frames-farbe", "limette", "-frames-start", "stapel"]
        app.launch()
        XCTAssertTrue(waitForContent(in: app, seconds: 60), "Home ist nicht erschienen.")
        guard openSection("Einstellungen", in: app) else {
            XCTFail("Einstellungen nicht erreicht")
            return
        }
        sleep(2)
        let state = app.staticTexts["farbschema-stand"]
        for theme in ["kobalt", "papier", "neon", "limette"] {
            let tile = app.buttons["farbe-\(theme)"].firstMatch
            guard reachTheme(tile, named: theme, in: app) else {
                XCTFail("Die Kachel \(theme) ließ sich nicht erreichen.")
                note("Farbschema", texts(in: app))
                return
            }
            sleep(1)
            snap("41-Wahl-vor-\(theme)")
            #if os(tvOS)
            XCUIRemote.shared.press(.select)
            #else
            tile.tap()
            #endif
            sleep(2)
            snap("41-Wahl-\(theme)")
            print("FRAMES-UI Farbschema gewählt: \(state.label)")
            XCTAssertTrue(state.label.contains(theme.uppercased()), "Gewählt ist nicht \(theme): \(state.label)")
        }
    }

    /// Scrollt die Einstellungen bis zur Kachel und setzt auf dem Fernseher den Fokus darauf.
    private func reachTheme(_ tile: XCUIElement, named theme: String, in app: XCUIApplication) -> Bool {
        #if os(tvOS)
        let remote = XCUIRemote.shared
        // Aus der Seitenleiste erst hinüber in die Seite.
        for _ in 0..<3 where sections.contains(focusedLabel(in: app)) {
            remote.press(.right)
            usleep(600_000)
        }
        print("FRAMES-UI Farbschema Fokus vor dem Abstieg: „\(focusedLabel(in: app))“")
        for _ in 0..<16 where !colorThemes.map({ $0.uppercased() }).contains(focusedLabel(in: app)) {
            remote.press(.down)
            usleep(500_000)
        }
        print("FRAMES-UI Farbschema Fokus nach dem Abstieg: „\(focusedLabel(in: app))“")
        let labels = colorThemes.map { $0.uppercased() }
        let wanted = theme.uppercased()
        for _ in 0..<20 where focusedLabel(in: app) != wanted {
            let focused = focusedLabel(in: app)
            guard let current = labels.firstIndex(of: focused) else {
                // Der Fokus ist aus dem Raster gerutscht, meist in die Zeile darunter.
                remote.press(.up)
                usleep(500_000)
                continue
            }
            // Die Kacheln brechen um. Erst seitwärts unter oder über die Zielkachel, dann die Zeile wechseln,
            // damit der Fokus nicht aus dem Raster in die nächste Einstellung springt.
            let here = app.buttons["farbe-\(colorThemes[current])"].frame
            let there = tile.frame
            // Die fokussierte Kachel ist vergrößert, deshalb zählt die Mitte und nicht die Kanten.
            let sameRow = abs(there.midY - here.midY) < here.height / 2
            print("FRAMES-UI Farbschema Schritt: auf \(focused) \(here), Ziel \(wanted) \(there)")
            if sameRow || there.midX < here.minX || there.midX > here.maxX {
                remote.press(there.midX > here.midX ? .right : .left)
            } else {
                remote.press(there.minY > here.minY ? .down : .up)
            }
            usleep(500_000)
        }
        print("FRAMES-UI Farbschema Fokus am Ende: „\(focusedLabel(in: app))“")
        return focusedLabel(in: app) == wanted
        #else
        guard tile.waitForExistence(timeout: 5) else { return false }
        // Die Kachel kann unter- oder oberhalb des sichtbaren Bereichs liegen.
        for _ in 0..<6 where !tile.isHittable {
            if tile.frame.midY < app.frame.midY { app.swipeDown() } else { app.swipeUp() }
            usleep(500_000)
        }
        return tile.isHittable
        #endif
    }

    // MARK: Folgen

    /// Der Testfilm als erste Folge von Breaking Bad mit festen Marken: Rückblick und Intro überspringen,
    /// im Abspann der Countdown, danach startet die zweite Folge im selben Player, dann die Folgenliste.
    func testFolgen() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast", "-frames-folgen"]
        app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMP4]
        app.launch()

        let status = app.descendants(matching: .any)["player-status"]
        XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
        _ = wait(for: "bild=true", in: status, seconds: 60)
        print("FRAMES-UI Folgen Start: \(status.label)")

        // Rückblick, dann Intro: jeweils die Taste unten rechts.
        for kind in ["recap", "intro"] {
            guard wait(for: "taste=\(kind)", in: status, seconds: 25) else {
                print("FRAMES-UI Folgen: keine Taste für \(kind): \(status.label)")
                continue
            }
            sleep(1)
            snap("30-Folgen-Taste-\(kind)")
            pressSkip(in: app)
            sleep(2)
            print("FRAMES-UI Folgen nach Überspringen \(kind): \(status.label)")
        }

        // Abspann: die Karte mit dem Countdown.
        let counting = wait(for: "karte=counting", in: status, seconds: 50)
        print("FRAMES-UI Folgen Abspann: \(status.label)")
        XCTAssertTrue(counting, "Im Abspann erscheint keine Karte zur nächsten Folge.")
        sleep(2)
        snap("31-Folgen-Countdown")
        #if os(iOS)
        // „Nächste Folge“ steht in einer Zeile, auch auf dem schmalen iPhone.
        let next = app.buttons["next-episode-play"]
        if next.exists { XCTAssertGreaterThanOrEqual(visibleFrame(next).width, oneLineWidth("NÄCHSTE FOLGE  8"), "Die Taste „Nächste Folge“ bricht um.") }
        #endif
        sleep(4)
        snap("32-Folgen-Countdown-später")

        let switched = wait(for: "folge=tt0903747:1:2", in: status, seconds: 30)
        print("FRAMES-UI Folgen danach: \(status.label)")
        XCTAssertTrue(switched, "Die nächste Folge startet nicht.")
        _ = wait(for: "bild=true", in: status, seconds: 30)
        sleep(3)
        snap("33-Folgen-nächste-Folge")

        // Die Folgenliste.
        #if os(tvOS)
        XCUIRemote.shared.press(.down)
        for _ in 0..<10 where focusedLabel(in: app) != "FOLGEN" {
            usleep(300_000)
        }
        print("FRAMES-UI Folgen Fokus: \(focusedLabel(in: app))")
        XCUIRemote.shared.press(.select)
        #else
        app.tap()
        let button = app.buttons["episodes-button"]
        if button.waitForExistence(timeout: 5) { button.tap() }
        #endif
        sleep(3)
        snap("34-Folgen-Liste")
        print("FRAMES-UI Folgen Liste offen: \(app.staticTexts["S01 E02"].exists)")
        sleep(3)
    }

    /// Einstellung „Auto“: die Taste füllt sich fünf Sekunden lang, dann springt der Player von selbst,
    /// ohne dass etwas gedrückt wird.
    func testFolgenAutomatisch() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast", "-frames-folgen", "-frames-auto-skip"]
        app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMP4]
        app.launch()

        let status = app.descendants(matching: .any)["player-status"]
        XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
        _ = wait(for: "bild=true", in: status, seconds: 60)

        // Rückblick 1–10 s, Intro 14–24 s. Ohne Sprung bräuchte die Wiedergabe jeweils rund 10 Sekunden
        // vom Erscheinen der Taste bis zum Ende, mit dem Countdown von 5 Sekunden sind es etwa 5.
        for (kind, end) in [("recap", 10), ("intro", 24)] {
            XCTAssertTrue(wait(for: "taste=\(kind)", in: status, seconds: 25), "Keine Taste für \(kind): \(status.label)")
            XCTAssertFalse(status.label.contains("zaehler=-"), "Kein Countdown auf der Taste: \(status.label)")
            let shownAt = time(in: status.label)
            let started = Date()
            print("FRAMES-UI Auto \(kind) Countdown: \(status.label)")
            sleep(2)
            snap("36-Auto-Countdown-\(kind)")
            var jumped = false
            for _ in 0..<20 where !jumped {
                jumped = time(in: status.label) >= end
                if !jumped { usleep(500_000) }
            }
            print("FRAMES-UI Auto nach \(kind): \(status.label)")
            XCTAssertTrue(jumped, "\(kind) wurde nicht von selbst übersprungen: \(status.label)")
            let waited = Date().timeIntervalSince(started)
            XCTAssertLessThan(waited, Double(end - shownAt) - 2, "\(kind) lief einfach durch statt zu springen.")
        }
    }

    /// „Ansehen“ während des Verlaufs: der Rückblick läuft weiter, die Taste bleibt ohne Verlauf stehen.
    /// Beim Intro danach springt der Player wieder von selbst.
    func testSkipAnsehen() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast", "-frames-folgen", "-frames-auto-skip", "-frames-langer-rueckblick"]
        app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMP4]
        app.launch()

        let status = app.descendants(matching: .any)["player-status"]
        XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
        _ = wait(for: "bild=true", in: status, seconds: 60)

        XCTAssertTrue(wait(for: "taste=recap", in: status, seconds: 25), "Keine Taste für den Rückblick: \(status.label)")
        #if !os(tvOS)
        sleep(1)
        snap("37-Skip-Verlauf")
        #endif
        let watch = app.buttons["segment-watch"]
        XCTAssertTrue(watch.waitForExistence(timeout: 5), "Die Taste „Ansehen“ fehlt.")
        #if os(tvOS)
        for _ in 0..<6 where focusedLabel(in: app) != "ANSEHEN" {
            XCUIRemote.shared.press(.left)
            usleep(400_000)
        }
        print("FRAMES-UI Ansehen Fokus: \(focusedLabel(in: app))")
        // Solange der Fokus auf „Ansehen“ liegt, steht der Countdown, auch länger als die fünf Sekunden bis zum Sprung.
        let held = status.label
        sleep(6)
        print("FRAMES-UI Ansehen gehalten: \(held) → \(status.label)")
        XCTAssertTrue(status.label.contains("taste=recap"), "Der Player springt, obwohl „Ansehen“ gewählt ist: \(status.label)")
        XCTAssertFalse(status.label.contains("zaehler=-"), "Der Countdown ist weg, bevor gewählt wurde: \(status.label)")
        XCUIRemote.shared.press(.select)
        #else
        watch.tap()
        #endif
        sleep(1)
        print("FRAMES-UI Ansehen danach: \(status.label)")
        XCTAssertTrue(status.label.contains("zaehler=-"), "Nach „Ansehen“ läuft der Verlauf weiter: \(status.label)")
        XCTAssertTrue(status.label.contains("taste=recap"), "Nach „Ansehen“ ist die Taste weg: \(status.label)")
        sleep(2)
        snap("38-Skip-Ansehen")

        // Das Intro danach springt wieder von selbst.
        XCTAssertTrue(wait(for: "taste=intro", in: status, seconds: 30), "Keine Taste für das Intro: \(status.label)")
        sleep(2)
        snap("39-Skip-Intro-Verlauf")
        var jumped = false
        for _ in 0..<24 where !jumped {
            jumped = time(in: status.label) >= 35
            if !jumped { usleep(500_000) }
        }
        XCTAssertTrue(jumped, "Das Intro wurde nicht übersprungen: \(status.label)")
    }

    // MARK: Overhaul

    /// Home mit breiten Kacheln und Bühne, Reihen vom Jellyfin-Server (Testdienst), Detailseite mit Logo,
    /// Cover und unbeschnittenem Hintergrund, Quellenliste mit der eigenen Datei vom Server ganz oben.
    func testOverhaul() {
        for layout in ["landscape", "poster"] {
            let app = XCUIApplication()
            app.launchArguments = [
                "-frames-gast", "-frames-beispielquellen", "-frames-jellyfin-demo", "-frames-home", layout, "-frames-start", "stapel",
            ]
            app.launch()
            guard waitForContent(in: app, seconds: 60) else {
                XCTFail("Home ist mit \(layout) nicht erschienen.")
                app.terminate()
                continue
            }
            sleep(6)
            snap("60-\(layout)-1-Home")
            note("Overhaul Home \(layout)", texts(in: app))
            if layout == "landscape" {
                sleep(8)
                snap("60-\(layout)-2-Home-Buehne-weiter")
                browse(in: app)
                snap("60-\(layout)-3-Home-Reihen")
                #if os(tvOS)
                for _ in 0..<8 { XCUIRemote.shared.press(.up); usleep(300_000) }
                #endif
            }
            openFirstTitle(in: app)
            sleep(3)
            snap("60-\(layout)-4-Detail-Auftritt")
            sleep(4)
            snap("60-\(layout)-5-Detail")
            note("Overhaul Detail \(layout)", texts(in: app))
            let play = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'ABSPIELEN' OR label CONTAINS[c] 'WEITER'")).firstMatch
            if layout == "landscape", play.waitForExistence(timeout: 15) {
                activate(play, in: app)
                sleep(5)
                snap("60-\(layout)-6-Quellen")
                note("Overhaul Quellen", texts(in: app))
                goBack(in: app)
            }
            goBack(in: app)
            sleep(2)
            print("FRAMES-UI Overhaul \(layout) aufgenommen")
            app.terminate()
        }
    }

    // MARK: Logos und Disc

    /// Das Testvideo tritt als „Dune: Part Two“ in 4K auf. Jede Variante der Disc beim Pausieren einmal:
    /// Hülle oben rechts, Ruhebild nach der Wartezeit, Disc in der Mitte, dazu die Datenseite als Aufdruck.
    func testDisc() {
        let variants: [(style: String, print: String)] = [
            ("screensaver", "cover"), ("sleeve", "cover"), ("center", "cover"), ("sleeve", "data"),
        ]
        for (number, variant) in variants.enumerated() {
            let app = XCUIApplication()
            app.launchArguments = [
                "-frames-gast", "-frames-disc-film", "-frames-disc", variant.style, "-frames-disc-print", variant.print,
            ]
            app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMP4]
            app.launch()
            let name = "70-\(number)-\(variant.style)-\(variant.print)"

            let status = app.descendants(matching: .any)["player-status"]
            XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
            _ = wait(for: "bild=true", in: status, seconds: 60)
            // Bis die Angaben aus Wikidata da sind, steht nur das Addon auf der Hülle.
            let filled = wait(for: "Wikidata", in: status, seconds: 25)
            print("FRAMES-UI Disc \(variant.style) Angaben geladen=\(filled): \(status.label)")
            sleep(2)
            pausePlayer(in: app)
            sleep(3)
            snap("\(name)-1-Pause")

            if variant.style == "screensaver" {
                let resting = wait(for: "ruhe=true", in: status, seconds: 20)
                print("FRAMES-UI Disc Ruhebild erschienen=\(resting)")
                XCTAssertTrue(resting, "Das Ruhebild ist nicht erschienen.")
                sleep(3)
                snap("\(name)-2-Ruhebild")
                sleep(3)
                snap("\(name)-3-Ruhebild-dreht")
                // Eine Taste weckt, der Film bleibt angehalten.
                #if os(tvOS)
                XCUIRemote.shared.press(.up)
                #else
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
                #endif
                sleep(2)
                print("FRAMES-UI Disc nach dem Wecken: \(status.label)")
                snap("\(name)-4-geweckt")
            } else {
                let disc = app.descendants(matching: .any)["pause-disc"]
                print("FRAMES-UI Disc \(variant.style) sichtbar=\(disc.waitForExistence(timeout: 10))")
                sleep(3)
                snap("\(name)-2-dreht")
            }
            // Weiter: die Disc gleitet zurück und läuft aus.
            #if os(tvOS)
            XCUIRemote.shared.press(.playPause)
            #else
            let play = app.buttons.matching(NSPredicate(format: "label CONTAINS 'WEITER'")).firstMatch
            if play.exists, play.isHittable { play.tap() } else { app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap() }
            #endif
            sleep(2)
            snap("\(name)-5-weiter")
            app.terminate()
        }
    }

    /// Weitere echte Titel: eine Serie in 1080p, zwei Filme in 4K und 1080p. Alle Angaben kommen aus Addon, Metahub und Wikidata.
    /// Ruhebild und Hülle, auf dem iPhone und iPad zusätzlich quer.
    func testDiscTitel() {
        for title in ["breakingbad", "oppenheimer", "interstellar"] {
            for style in ["screensaver", "sleeve"] {
                let app = XCUIApplication()
                app.launchArguments = ["-frames-gast", "-frames-disc-titel", title, "-frames-disc", style]
                app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMP4]
                #if os(iOS)
                XCUIDevice.shared.orientation = .portrait
                #endif
                app.launch()
                let status = app.descendants(matching: .any)["player-status"]
                XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
                _ = wait(for: "bild=true", in: status, seconds: 60)
                let filled = wait(for: "Wikidata", in: status, seconds: 25)
                print("FRAMES-UI Disc \(title) \(style) Angaben geladen=\(filled): \(status.label)")
                sleep(2)
                pausePlayer(in: app)
                if style == "screensaver" {
                    let resting = wait(for: "ruhe=true", in: status, seconds: 20)
                    print("FRAMES-UI Disc \(title) Ruhebild=\(resting)")
                }
                sleep(4)
                snap("73-\(title)-\(style)")
                #if os(iOS)
                XCUIDevice.shared.orientation = .landscapeLeft
                sleep(4)
                snap("73-\(title)-\(style)-quer")
                XCUIDevice.shared.orientation = .portrait
                #endif
                app.terminate()
            }
        }
    }

    #if os(iOS)
    /// Der sichtbare Teil einer Taste. Der gemeldete Rahmen schließt den Fokusring ein, der auch unsichtbar
    /// 5,5 Punkte übersteht (4 Abstand und die halbe Linie).
    private func visibleFrame(_ button: XCUIElement) -> CGRect {
        button.frame.insetBy(dx: 5.5, dy: 5.5)
    }

    /// So breit ist eine Taste mindestens, deren Beschriftung in einer Zeile steht: Festbreitenschrift mit
    /// 11 Punkt (6,6 je Zeichen) und zweimal 15 Rand. Bricht sie um, ist die Taste deutlich schmaler.
    private func oneLineWidth(_ label: String) -> CGFloat {
        (CGFloat(label.count) * 6.6 + 30) * 0.95
    }

    /// In der Pause liegen Hülle, Vorschau und Tasten nebeneinander, ohne sich zu verdecken, hochkant und quer.
    /// Mit Folgen, Ton und Untertiteln sind dabei alle Tasten zu sehen, die der Player haben kann.
    func testPlayerAnordnung() {
        let app = XCUIApplication()
        app.launchArguments = [
            "-frames-gast", "-frames-disc-titel", "breakingbad", "-frames-disc", "sleeve", "-frames-spuren",
        ]
        app.launchEnvironment = ["FRAMES_TEST_VIDEO": sampleMP4]
        XCUIDevice.shared.orientation = .portrait
        defer { XCUIDevice.shared.orientation = .portrait }
        app.launch()
        let status = app.descendants(matching: .any)["player-status"]
        XCTAssertTrue(status.waitForExistence(timeout: 30), "Der Player ist nicht erschienen.")
        _ = wait(for: "bild=true", in: status, seconds: 60)
        sleep(4)
        pausePlayer(in: app)
        let sleeve = app.descendants(matching: .any)["pause-disc"].firstMatch
        XCTAssertTrue(sleeve.waitForExistence(timeout: 15), "Die Hülle fehlt.")

        for (name, orientation) in [("hochkant", UIDeviceOrientation.portrait), ("quer", .landscapeLeft)] {
            XCUIDevice.shared.orientation = orientation
            sleep(4)
            snap("74-Anordnung-\(name)")
            let play = app.buttons.matching(NSPredicate(format: "label CONTAINS 'WEITER'")).firstMatch
            let back = app.buttons.matching(NSPredicate(format: "label BEGINSWITH '«'")).firstMatch
            let forward = app.buttons.matching(NSPredicate(format: "label BEGINSWITH '10 S'")).firstMatch
            guard play.exists, back.exists, forward.exists else {
                XCTFail("In der Pause fehlen die Tasten in der Mitte (\(name)).")
                continue
            }
            // Die Tasten bleiben in der Mitte, statt bei der Pause nach oben zu springen.
            XCTAssertEqual(play.frame.midX, app.frame.midX, accuracy: 3, name)
            XCTAssertEqual(play.frame.midY, app.frame.midY, accuracy: 3, name)
            let teaser = app.descendants(matching: .any)["xray-teaser"].firstMatch
            for button in [play, back, forward] {
                let area = visibleFrame(button)
                XCTAssertFalse(sleeve.frame.intersects(area), "Die Hülle verdeckt „\(button.label)“ (\(name)).")
                if teaser.exists {
                    XCTAssertFalse(teaser.frame.intersects(area), "Die Vorschau verdeckt „\(button.label)“ (\(name)).")
                }
            }
            for label in ["FOLGEN", "NÄCHSTE FOLGE  »", "X-RAY", "TON", "UNTERTITEL"] {
                let button = app.buttons[label].firstMatch
                guard button.waitForExistence(timeout: 10) else {
                    XCTFail("„\(label)“ fehlt (\(name)).")
                    continue
                }
                let area = visibleFrame(button)
                XCTAssertGreaterThanOrEqual(area.width, oneLineWidth(label), "„\(label)“ bricht um (\(name)).")
                XCTAssertTrue(app.frame.contains(area), "„\(label)“ ragt aus dem Bild (\(name)).")
            }
            print("FRAMES-UI Anordnung \(name) gemessen: Hülle \(sleeve.frame), Weiter \(play.frame), Vorschau \(teaser.exists ? teaser.frame : .zero)")
        }
    }
    #endif

    /// Hält das Testvideo an: auf dem Fernseher mit „Auswählen“, auf dem iPhone über die Taste in der Mitte.
    private func pausePlayer(in app: XCUIApplication) {
        #if os(tvOS)
        XCUIRemote.shared.press(.select)
        #else
        // Die Bedienung blendet sich von selbst aus. Deshalb wird nie nach der Stelle der Taste gefragt: verschwindet sie
        // dabei, endet der Test mittendrin. Sie steht immer genau in der Mitte, dorthin wird getippt.
        let status = app.descendants(matching: .any)["player-status"]
        // Erst wenn der Film wirklich läuft: beim Laden steht dort ebenfalls „spielt=false“.
        for _ in 0..<20 where !status.label.contains("spielt=true") {
            usleep(500_000)
        }
        for _ in 0..<8 where !status.label.contains("spielt=false") {
            // Ohne Bedienung holt der erste Tipp sie nur hervor, der nächste hält an.
            let height = app.buttons["PAUSE"].firstMatch.exists ? 0.5 : 0.3
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: height)).tap()
            sleep(1)
        }
        XCTAssertTrue(status.label.contains("spielt=false"), "Der Film ließ sich nicht anhalten: \(status.label)")
        print("FRAMES-UI Angehalten: \(status.label.contains("spielt=false"))")
        #endif
    }

    /// Detailseiten mit festen Beispieltiteln in jeder Logo-Variante.
    func testLogos() {
        for style in ["automatic", "outline", "scrim", "glass"] {
            let app = XCUIApplication()
            app.launchArguments = ["-frames-gast", "-frames-jellyfin-demo", "-frames-logo", style, "-frames-start", "stapel"]
            app.launch()
            guard waitForContent(in: app, seconds: 60) else {
                XCTFail("Home ist mit \(style) nicht erschienen.")
                app.terminate()
                continue
            }
            sleep(5)
            snap("71-\(style)-1-Home")
            openFirstTitle(in: app)
            sleep(6)
            snap("71-\(style)-2-Detail")
            let logo = app.descendants(matching: .any)["title-logo"].firstMatch
            if logo.waitForExistence(timeout: 5) {
                print("FRAMES-UI Logo \(style): \(logo.value as? String ?? "-")")
            }
            app.terminate()
        }
    }

    /// Einstellungen › Logos und Disc mit der Vorschau, einmal mit den Vorgaben und dann mit anderen Varianten.
    func testLogoDiscEinstellungen() {
        let variants: [[String]] = [[], ["-frames-logo", "glass", "-frames-disc-print", "data"], ["-frames-logo", "outline"]]
        for (number, extra) in variants.enumerated() {
            let app = XCUIApplication()
            app.launchArguments = ["-frames-gast", "-frames-start", "stapel"] + extra
            app.launch()
            XCTAssertTrue(waitForContent(in: app, seconds: 60), "Home ist nicht erschienen.")
            guard openSection("Einstellungen", in: app) else {
                XCTFail("Einstellungen nicht erreicht")
                return
            }
            sleep(2)
            let preview = app.descendants(matching: .any)["logo-disc-vorschau"].firstMatch
            let height = app.frame.height
            func inView() -> Bool {
                preview.exists && preview.frame.minY > height * 0.05 && preview.frame.minY < height * 0.45
            }
            #if os(tvOS)
            let remote = XCUIRemote.shared
            for _ in 0..<3 where sections.contains(focusedLabel(in: app)) {
                remote.press(.right)
                usleep(600_000)
            }
            for _ in 0..<40 where !inView() {
                remote.press(.down)
                usleep(500_000)
            }
            #else
            for _ in 0..<12 where !inView() {
                if preview.exists, preview.frame.minY < height * 0.05 {
                    app.swipeDown(velocity: .slow)
                } else {
                    app.swipeUp(velocity: .slow)
                }
                usleep(600_000)
            }
            #endif
            print("FRAMES-UI Logo-Einstellungen \(extra) Vorschau sichtbar=\(inView()) \(preview.frame)")
            sleep(4)
            snap("72-\(number)-Einstellungen")
            note("Logo-Einstellungen", texts(in: app))
            app.terminate()
        }
    }

    private func wait(for text: String, in status: XCUIElement, seconds: Int) -> Bool {
        for _ in 0..<(seconds * 2) {
            if status.label.contains(text) { return true }
            usleep(500_000)
        }
        return false
    }

    private func pressSkip(in app: XCUIApplication) {
        #if os(tvOS)
        // Der Fokus springt von selbst auf die Taste.
        for _ in 0..<10 where !focusedLabel(in: app).contains("ÜBERSPRINGEN") {
            usleep(300_000)
        }
        let focused = focusedLabel(in: app)
        print("FRAMES-UI Folgen Fokus: \(focused)")
        if focused.contains("ÜBERSPRINGEN") {
            XCUIRemote.shared.press(.select)
        } else {
            print("FRAMES-UI Folgen: Taste ohne Fokus, nichts gedrückt")
        }
        #else
        let button = app.buttons["segment-skip"]
        if button.waitForExistence(timeout: 3) { button.tap() }
        #endif
    }

    // MARK: Bewegung

    /// Fährt die Wege ab, auf denen Übergänge zu sehen sind: von einer Kachel in die Detailseite und zurück,
    /// eine zweite Kachel, Scrollen auf der Detailseite, die Quellenliste mit Filtern. Läuft mit festen
    /// Beispielquellen und ohne Konto. Die CI nimmt dabei den Bildschirm auf, einmal mit dem Stand von main
    /// und einmal mit dem neuen, damit sich vorher und nachher vergleichen lassen.
    func testBewegung() {
        let app = XCUIApplication()
        app.launchArguments = ["-frames-gast", "-frames-beispielquellen", "-frames-home", "landscape", "-frames-start", "stapel"]
        app.launch()
        XCTAssertTrue(waitForContent(in: app, seconds: 60), "Auf Home sind keine Kataloge erschienen.")
        sleep(5)
        print("FRAMES-UI Bewegung: Home steht")

        #if os(tvOS)
        let remote = XCUIRemote.shared
        // Von der Bühne in die erste Reihe und dort zwei Kacheln weiter.
        for button in [XCUIRemote.Button.down, .right, .right] {
            remote.press(button)
            usleep(700_000)
        }
        sleep(1)
        print("FRAMES-UI Bewegung: öffne \(focusedLabel(in: app))")
        remote.press(.select)
        sleep(4)
        // Auf der Detailseite nach unten und wieder hoch, dann zurück.
        for button in [XCUIRemote.Button.down, .down, .up, .up] {
            remote.press(button)
            usleep(900_000)
        }
        print("FRAMES-UI Bewegung: zurück zur Kachel")
        remote.press(.menu)
        sleep(3)
        remote.press(.right)
        sleep(1)
        print("FRAMES-UI Bewegung: öffne \(focusedLabel(in: app))")
        remote.press(.select)
        sleep(4)
        #else
        app.swipeUp()
        sleep(2)
        guard let first = titleCards(in: app).first else {
            XCTFail("Keine Kachel zum Antippen gefunden.")
            return
        }
        print("FRAMES-UI Bewegung: öffne \(first.label)")
        first.tap()
        sleep(4)
        app.swipeUp()
        sleep(2)
        app.swipeDown()
        sleep(2)
        goBack(in: app)
        sleep(1)
        let cards = titleCards(in: app)
        if cards.count > 1 {
            print("FRAMES-UI Bewegung: öffne \(cards[1].label)")
            cards[1].tap()
        } else {
            cards.first?.tap()
        }
        sleep(4)
        #endif

        let play = app.buttons["detail-abspielen"]
        guard play.waitForExistence(timeout: 20) else {
            XCTFail("Auf der Detailseite fehlt „Abspielen“.")
            return
        }
        activate(play, in: app)
        let toggle = app.buttons["quellen-filter"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 20), "Die Quellenliste ist nicht erschienen.")
        sleep(3)
        openFilters(toggle, in: app)
        sleep(2)
        _ = choose("1080p", among: ["2160p", "1080p", "720p"], in: app)
        sleep(2)
        _ = choose("1080p", among: ["2160p", "1080p", "720p"], in: app)
        sleep(2)
        goBack(in: app)
        sleep(1)
        goBack(in: app)
        sleep(2)
        print("FRAMES-UI Bewegung aufgenommen")
    }

    #if !os(tvOS)
    /// Kacheln aus den Reihen, die gerade ganz zu sehen sind. Tasten der Navigation und die Bühne zählen nicht.
    private func titleCards(in app: XCUIApplication) -> [XCUIElement] {
        let frame = app.windows.firstMatch.frame
        // Nur über die Lage filtern: `isHittable` scheitert an Kacheln, die außerhalb des Bildschirms liegen.
        return app.buttons.allElementsBoundByIndex.prefix(60).filter { button in
            guard !sections.contains(button.label), button.identifier != "buehne-ansehen" else { return false }
            let box = button.frame
            return box.width > 80 && box.minX >= frame.minX && box.maxX <= frame.maxX
                && box.minY > frame.minY + 120 && box.maxY < frame.maxY - 120
        }
    }
    #endif

    // MARK: Hilfen

    /// Sperrt Stremio das Test-Konto bis zu einem neuen Passwort, ist das kein Fehler der App.
    private func skipIfPasswordResetRequired(in app: XCUIApplication, loaded: Bool) throws {
        guard !loaded else { return }
        let notice = app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] 'neues Passwort'")).firstMatch
        if notice.exists {
            print("FRAMES-UI Konto: Stremio verlangt ein neues Passwort, Test übersprungen.")
            throw XCTSkip("Stremio verlangt für das Test-Konto ein neues Passwort. Danach FRAMES_PASSWORD aktualisieren.")
        }
    }

    private func time(in label: String) -> Int {
        guard let part = label.split(separator: " ").first(where: { $0.hasPrefix("zeit=") }) else { return -1 }
        return Int(part.dropFirst(5)) ?? -1
    }

    /// Wartet, bis neben der Navigation auch Kacheln da sind.
    private func waitForContent(in app: XCUIApplication, seconds: Int) -> Bool {
        for _ in 0..<seconds {
            let tiles = app.buttons.matching(NSPredicate(format: "NOT (label IN %@)", sections))
            if tiles.count >= 3 { return true }
            sleep(1)
        }
        return false
    }

    private func texts(in app: XCUIApplication) -> [String] {
        // Alles in einem Zug lesen: die Bühne auf Home wechselt von selbst, einzeln gelesene Texte wären dann schon weg.
        guard let root = try? app.snapshot() else { return [] }
        var labels = [String]()
        var buttons = [String]()
        var open: [any XCUIElementSnapshot] = [root]
        while !open.isEmpty {
            let element = open.removeFirst()
            if element.elementType == .staticText { labels.append(element.label) }
            if element.elementType == .button { buttons.append(element.label) }
            open.insert(contentsOf: element.children, at: 0)
        }
        return (labels.prefix(40) + buttons.prefix(40)).filter { !$0.isEmpty && !sections.contains($0) }
    }

    private func note(_ title: String, _ lines: [String]) {
        print("FRAMES-UI \(title): \(lines.prefix(30).joined(separator: " | "))")
    }

    private func snap(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    #if os(tvOS)
    private func focusedLabel(in app: XCUIApplication) -> String {
        let focused = app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch
        return focused.exists ? focused.label : ""
    }

    private func openFirstTitle(in app: XCUIApplication) {
        let remote = XCUIRemote.shared
        for _ in 0..<4 {
            let label = focusedLabel(in: app)
            if !label.isEmpty, !sections.contains(label) { break }
            remote.press(.right)
            sleep(1)
        }
        print("FRAMES-UI Fokus vor dem Öffnen: \(focusedLabel(in: app))")
        remote.press(.select)
    }

    private func activate(_ element: XCUIElement, in app: XCUIApplication) {
        let remote = XCUIRemote.shared
        for _ in 0..<6 where !element.hasFocus {
            remote.press(.down)
            sleep(1)
        }
        remote.press(.select)
    }

    private func goBack(in app: XCUIApplication) {
        XCUIRemote.shared.press(.menu)
        sleep(2)
    }

    private func openFilters(_ toggle: XCUIElement, in app: XCUIApplication) {
        let remote = XCUIRemote.shared
        for _ in 0..<4 where !toggle.hasFocus {
            remote.press(.up)
            sleep(1)
        }
        remote.press(.select)
    }

    /// Geht nach unten bis in die Zeile mit diesen Tasten und dann seitwärts genau bis zur gesuchten.
    private func choose(_ label: String, among row: [String], in app: XCUIApplication) -> Bool {
        let remote = XCUIRemote.shared
        for _ in 0..<8 where !row.contains(focusedLabel(in: app)) {
            remote.press(.down)
            sleep(1)
        }
        guard let target = row.firstIndex(of: label) else { return false }
        for _ in 0..<row.count {
            guard let current = row.firstIndex(of: focusedLabel(in: app)) else { return false }
            if current == target {
                remote.press(.select)
                return true
            }
            remote.press(current < target ? .right : .left)
            sleep(1)
        }
        return false
    }

    private func openRow(_ row: XCUIElement, in app: XCUIApplication) {
        let remote = XCUIRemote.shared
        for _ in 0..<12 where !focusedLabel(in: app).hasPrefix("Webtor.io") {
            remote.press(.down)
            sleep(1)
        }
        print("FRAMES-UI Fokus vor dem Start: \(focusedLabel(in: app))")
        remote.press(.select)
    }

    private func select(_ element: XCUIElement, in app: XCUIApplication) {
        XCUIRemote.shared.press(.select)
    }

    private func browse(in app: XCUIApplication) {
        let remote = XCUIRemote.shared
        for button in [XCUIRemote.Button.right, .right, .right, .down, .right, .right, .up, .left, .left, .left, .left, .left] {
            remote.press(button)
            sleep(1)
        }
    }

    private func openSection(_ name: String, in app: XCUIApplication) -> Bool {
        let remote = XCUIRemote.shared
        for _ in 0..<8 where !sections.contains(focusedLabel(in: app)) {
            print("FRAMES-UI Fokus auf dem Weg zur Seitenleiste: „\(focusedLabel(in: app))“")
            remote.press(.left)
            sleep(1)
        }
        print("FRAMES-UI Fokus in der Seitenleiste: „\(focusedLabel(in: app))“, gesucht \(name)")
        for _ in 0..<8 where focusedLabel(in: app) != name {
            remote.press(.down)
            sleep(1)
        }
        guard focusedLabel(in: app) == name else {
            for _ in 0..<8 where focusedLabel(in: app) != name {
                remote.press(.up)
                sleep(1)
            }
            guard focusedLabel(in: app) == name else { return false }
            remote.press(.select)
            return true
        }
        remote.press(.select)
        return true
    }
    #else
    private func openFirstTitle(in app: XCUIApplication) {
        let candidates = app.buttons.allElementsBoundByIndex.prefix(30)
        guard let card = candidates.first(where: { !sections.contains($0.label) && $0.isHittable }) else {
            XCTFail("Keine Kachel zum Antippen gefunden.")
            return
        }
        print("FRAMES-UI Tippe auf: \(card.label)")
        card.tap()
    }

    private func activate(_ element: XCUIElement, in app: XCUIApplication) {
        if !element.isHittable { app.swipeUp() }
        element.tap()
    }

    private func openFilters(_ toggle: XCUIElement, in app: XCUIApplication) {
        toggle.tap()
    }

    private func choose(_ label: String, among row: [String], in app: XCUIApplication) -> Bool {
        let chip = app.buttons[label].firstMatch
        guard chip.waitForExistence(timeout: 5) else { return false }
        if !chip.isHittable { app.swipeUp() }
        guard chip.isHittable else { return false }
        chip.tap()
        return true
    }

    private func openRow(_ row: XCUIElement, in app: XCUIApplication) {
        for _ in 0..<4 where !row.isHittable { app.swipeUp() }
        row.tap()
    }

    private func select(_ element: XCUIElement, in app: XCUIApplication) {
        element.tap()
    }

    private func browse(in app: XCUIApplication) {
        app.swipeUp()
        sleep(2)
        app.swipeDown()
        sleep(2)
    }

    private func goBack(in app: XCUIApplication) {
        let back = app.navigationBars.buttons.firstMatch
        if back.exists, back.isHittable {
            back.tap()
        } else {
            app.swipeRight()
        }
        sleep(2)
    }

    private func openSection(_ name: String, in app: XCUIApplication) -> Bool {
        let path: [String]
        switch name {
        case "Filme": path = ["Home", "FILME"]
        case "Serien": path = ["Home", "SERIEN"]
        case "Addons": path = ["Mehr", "ADDONS"]
        case "Einstellungen": path = ["Mehr", "EINSTELLUNGEN"]
        default: path = [name]
        }
        // iPad: die Seitenleiste führt direkt hin.
        let side = app.buttons[name].firstMatch
        if side.exists, side.isHittable {
            side.tap()
            sleep(1)
            return true
        }
        for step in path {
            let button = app.buttons[step].firstMatch
            guard button.waitForExistence(timeout: 5), button.isHittable else { return false }
            button.tap()
            sleep(1)
        }
        return true
    }
    #endif
}
