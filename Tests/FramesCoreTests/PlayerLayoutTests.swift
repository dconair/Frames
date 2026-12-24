import XCTest
@testable import FramesCore

/// Die Hülle beim Pausieren darf die Tasten in der Mitte nie verdecken.
final class PlayerLayoutTests: XCTestCase {
    private let controls = (width: 296.0, height: 52.0)
    private let aspect = 342.0 / 270.0
    private let overhang = 0.89 * 0.6

    private func sleeve(_ width: Double, _ height: Double, top: Double) -> Double? {
        PlayerLayout.sleeveWidth(
            preferred: 140, stage: (width, height), top: top, trailing: 45,
            controls: controls, aspect: aspect, overhang: overhang
        )
    }

    /// Alle Größen ohne sichere Ränder: iPhone SE, 17 Pro, 17 Pro Max und iPad, jeweils hochkant und quer.
    func testSleeveKeepsClearOfControls() throws {
        let stages: [(Double, Double, Double)] = [
            (375, 647, 150), (402, 778, 150), (440, 860, 150), (820, 1136, 78),
            (667, 375, 78), (750, 381, 78), (832, 419, 78), (1180, 776, 78),
        ]
        for (width, height, top) in stages {
            let sleeve = try XCTUnwrap(sleeve(width, height, top: top), "\(width) × \(height)")
            XCTAssertLessThanOrEqual(sleeve, 140)
            let bottom = top + sleeve * aspect
            let leading = width - 45 - sleeve * (1 + overhang)
            let isAbove = bottom <= height / 2 - controls.height / 2
            let isBeside = leading >= width / 2 + controls.width / 2
            XCTAssertTrue(isAbove || isBeside, "Die Hülle verdeckt die Tasten bei \(width) × \(height).")
        }
    }

    func testSleeveIsLeftOutWithoutRoom() {
        XCTAssertNil(sleeve(320, 300, top: 150))
        XCTAssertNil(sleeve(0, 0, top: 150))
    }
}
