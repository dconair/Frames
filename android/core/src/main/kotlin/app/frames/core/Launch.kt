package app.frames.core

import kotlin.random.Random

/** Eine Start-Animation. Welche beim Start läuft, entscheidet [LaunchPool]. `millis`: so lange bleibt sie stehen. */
enum class LaunchStyle(val raw: String, val label: String, val millis: Int) {
    /** Die drei Einzelbilder gleiten übereinander. */
    STAPEL("stapel", "STAPEL", 2000),

    /** Drei Bilder liegen nebeneinander und rücken zusammen. */
    FILMSTREIFEN("filmstreifen", "FILMSTREIFEN", 2400),

    /** Das leuchtende Bild zuerst, die anderen fächern sich dahinter auf, die Wortmarke wird getippt. */
    AUFFAECHERN("auffaechern", "AUFFÄCHERN", 2600),

    /** Die Rahmen werden Strich für Strich gezeichnet. */
    ZEICHNEN("zeichnen", "ZEICHNEN", 2400),

    /** Ein Blitz füllt den Bildschirm und zieht sich zum Logo zusammen. */
    BLITZ("blitz", "BLITZ", 2000),

    /** Eine Abtastlinie fährt über den Bildschirm und deckt das Logo auf. */
    ABTASTER("abtaster", "ABTASTER", 2200),

    /** Ein Filmvorspann zählt von 3 herunter. */
    COUNTDOWN("countdown", "COUNTDOWN", 2800),

    /** Das leuchtende Bild fällt herein und federt nach. */
    HUEPFER("huepfer", "HÜPFER", 2200);

    companion object {
        fun of(raw: String?): LaunchStyle? = entries.firstOrNull { it.raw == raw }
    }
}

object LaunchPool {
    /** Der Text, unter dem „jedes Mal eine andere“ gespeichert wird. */
    const val ROTATING = "wechselnd"

    /** Die Animation für diesen Start. Ohne feste Wahl eine zufällige, aber nie dieselbe wie beim letzten Start. */
    fun next(fixed: LaunchStyle?, last: LaunchStyle?, random: Random = Random.Default): LaunchStyle =
        fixed ?: LaunchStyle.entries.filter { it != last }.random(random)
}

/** Ein wählbares App-Symbol. „Einzelbilder“ ist das Standardsymbol der App. */
enum class AppIconChoice(val raw: String, val label: String) {
    EINZELBILDER("einzelbilder", "EINZELBILDER"), EINZELBILDER_LIMETTE("einzelbilderLimette", "EINZELBILDER LIMETTE"),
    SCHRAEGSTRICH("schraegstrich", "SCHRÄGSTRICH"), SUCHER("sucher", "SUCHER"), BALKEN_F("balkenF", "BALKEN-F"),
    ZEITLEISTE("zeitleiste", "ZEITLEISTE"), KONTAKTBOGEN("kontaktbogen", "KONTAKTBOGEN");

    companion object {
        fun of(raw: String?): AppIconChoice = entries.firstOrNull { it.raw == raw } ?: EINZELBILDER
    }
}
