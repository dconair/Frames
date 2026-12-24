import Foundation

/// Maße im Player, die von der Größe des Bildschirms abhängen. Hier und nicht in der Ansicht,
/// damit sich ohne Simulator prüfen lässt, dass sich Hülle, Tasten und Vorschau nicht verdecken.
public enum PlayerLayout {
    /// Breite der Hülle oben rechts, solange angehalten ist.
    ///
    /// Die Tasten stehen in der Mitte. Die Hülle endet entweder über ihnen oder beginnt rechts daneben,
    /// je nachdem, wo mehr Platz ist. Unter `minimum` lohnt sie sich nicht, dann kommt `nil`.
    ///
    /// - Parameters:
    ///   - stage: Bildschirm ohne die sicheren Ränder.
    ///   - top: Abstand der Hülle zum oberen Rand.
    ///   - trailing: Abstand der Hülle zum rechten Rand.
    ///   - controls: Breite und Höhe der Tasten in der Mitte.
    ///   - aspect: Höhe der Hülle geteilt durch ihre Breite.
    ///   - overhang: Wie weit die Disc neben der Hülle herausschaut, als Anteil der Hüllenbreite.
    public static func sleeveWidth(
        preferred: Double, stage: (width: Double, height: Double), top: Double, trailing: Double,
        controls: (width: Double, height: Double), aspect: Double, overhang: Double,
        gap: Double = 16, minimum: Double = 72
    ) -> Double? {
        guard stage.width > 0, stage.height > 0 else { return nil }
        let above = (stage.height / 2 - controls.height / 2 - gap - top) / aspect
        let beside = (stage.width / 2 - controls.width / 2 - gap - trailing) / (1 + overhang)
        let width = min(preferred, max(above, beside))
        return width >= minimum ? width.rounded(.down) : nil
    }
}
