// The architecture diagram's built-in icons: internal. Port changes line by line to
// ArchitectureIcons.kt. Arithmetic only (tools/check-float-ops.sh).
//
// The five icons Mermaid 12.2.0 draws without an icon pack (diagrams/architecture/
// architectureIcons.ts, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md):
// `database`, `server`, `disk`, `internet` and `cloud`, white on an #087ebf square of 80 units. Each
// SVG element is kept as data, its path commands made absolute and its smooth curves written out as
// cubic curves (a script did this once; the numbers are Mermaid's, rounded to four decimals). Any other
// name is an icon pack's, which merfolk never fetches: the scene draws a placeholder square labelled
// with the name instead (Mermaid draws its `?` icon).

enum ArchitectureIcons {
    /// The square behind every icon, Mermaid's #087ebf.
    static let square = Rgba(0x08, 0x7e, 0xbf, 0xff)

    /// The glyphs' colour, white.
    static let glyph = Rgba(0xff, 0xff, 0xff, 0xff)

    /// The side of Mermaid's icon squares, which the shapes below are drawn in.
    private static let unit = 80.0

    /// Each icon's shapes, one after another: a kind (0 a path, 1 a rectangle, 2 an ellipse), whether it
    /// is filled white, its white outline's width (0 for none), how many numbers follow, then the
    /// numbers: a path's commands (0 move to x y, 1 line to x y, 2 cubic x1 y1 x2 y2 x y, 3 close), a
    /// rectangle's x, y, width, height and corner radius, an ellipse's centre and radii.
    // parity: fixed icon names, ASCII.
    private static let shapes: [String: [Double]] = [
        "database": [
            0.0, 0.0, 2.0, 17.0, 0.0, 20.0, 57.86, 2.0, 20.0, 61.8, 28.95, 65.0, 40.0, 65.0,
            2.0, 51.05, 65.0, 60.0, 61.8, 60.0, 57.86, 0.0, 0.0, 2.0, 17.0, 0.0, 20.0, 45.95,
            2.0, 20.0, 49.89, 28.95, 53.09, 40.0, 53.09, 2.0, 51.05, 53.09, 60.0, 49.89, 60.0, 45.95,
            0.0, 0.0, 2.0, 17.0, 0.0, 20.0, 34.05, 2.0, 20.0, 37.99, 28.95, 41.19, 40.0, 41.19,
            2.0, 51.05, 41.19, 60.0, 37.99, 60.0, 34.05, 2.0, 0.0, 2.0, 4.0, 40.0, 22.14, 20.0,
            7.14, 0.0, 0.0, 2.0, 6.0, 0.0, 20.0, 57.86, 1.0, 20.0, 22.14, 0.0, 0.0, 2.0,
            6.0, 0.0, 60.0, 57.86, 1.0, 60.0, 22.14,
        ],
        "server": [
            1.0, 0.0, 2.0, 5.0, 17.5, 17.5, 45.0, 45.0, 2.0, 0.0, 0.0, 2.0, 6.0, 0.0,
            17.5, 32.5, 1.0, 62.5, 32.5, 0.0, 0.0, 2.0, 6.0, 0.0, 17.5, 47.5, 1.0, 62.5,
            47.5, 0.0, 1.0, 0.0, 38.0, 0.0, 56.25, 25.0, 2.0, 56.25, 25.27, 55.8, 25.5, 55.25,
            25.5, 1.0, 44.75, 25.5, 2.0, 44.2, 25.5, 43.75, 25.27, 43.75, 25.0, 2.0, 43.75, 24.73,
            44.2, 24.5, 44.75, 24.5, 1.0, 55.25, 24.5, 2.0, 55.8, 24.5, 56.25, 24.73, 56.25, 25.0,
            3.0, 0.0, 0.0, 1.0, 38.0, 0.0, 56.25, 25.0, 2.0, 56.25, 25.27, 55.8, 25.5, 55.25,
            25.5, 1.0, 44.75, 25.5, 2.0, 44.2, 25.5, 43.75, 25.27, 43.75, 25.0, 2.0, 43.75, 24.73,
            44.2, 24.5, 44.75, 24.5, 1.0, 55.25, 24.5, 2.0, 55.8, 24.5, 56.25, 24.73, 56.25, 25.0,
            3.0, 0.0, 1.0, 0.0, 38.0, 0.0, 56.25, 40.0, 2.0, 56.25, 40.27, 55.8, 40.5, 55.25,
            40.5, 1.0, 44.75, 40.5, 2.0, 44.2, 40.5, 43.75, 40.27, 43.75, 40.0, 2.0, 43.75, 39.73,
            44.2, 39.5, 44.75, 39.5, 1.0, 55.25, 39.5, 2.0, 55.8, 39.5, 56.25, 39.73, 56.25, 40.0,
            3.0, 0.0, 0.0, 1.0, 38.0, 0.0, 56.25, 40.0, 2.0, 56.25, 40.27, 55.8, 40.5, 55.25,
            40.5, 1.0, 44.75, 40.5, 2.0, 44.2, 40.5, 43.75, 40.27, 43.75, 40.0, 2.0, 43.75, 39.73,
            44.2, 39.5, 44.75, 39.5, 1.0, 55.25, 39.5, 2.0, 55.8, 39.5, 56.25, 39.73, 56.25, 40.0,
            3.0, 0.0, 1.0, 0.0, 38.0, 0.0, 56.25, 55.0, 2.0, 56.25, 55.27, 55.8, 55.5, 55.25,
            55.5, 1.0, 44.75, 55.5, 2.0, 44.2, 55.5, 43.75, 55.27, 43.75, 55.0, 2.0, 43.75, 54.73,
            44.2, 54.5, 44.75, 54.5, 1.0, 55.25, 54.5, 2.0, 55.8, 54.5, 56.25, 54.73, 56.25, 55.0,
            3.0, 0.0, 0.0, 1.0, 38.0, 0.0, 56.25, 55.0, 2.0, 56.25, 55.27, 55.8, 55.5, 55.25,
            55.5, 1.0, 44.75, 55.5, 2.0, 44.2, 55.5, 43.75, 55.27, 43.75, 55.0, 2.0, 43.75, 54.73,
            44.2, 54.5, 44.75, 54.5, 1.0, 55.25, 54.5, 2.0, 55.8, 54.5, 56.25, 54.73, 56.25, 55.0,
            3.0, 2.0, 1.0, 1.0, 4.0, 32.5, 25.0, 0.75, 0.75, 2.0, 1.0, 1.0, 4.0, 27.5,
            25.0, 0.75, 0.75, 2.0, 1.0, 1.0, 4.0, 22.5, 25.0, 0.75, 0.75, 2.0, 1.0, 1.0,
            4.0, 32.5, 40.0, 0.75, 0.75, 2.0, 1.0, 1.0, 4.0, 27.5, 40.0, 0.75, 0.75, 2.0,
            1.0, 1.0, 4.0, 22.5, 40.0, 0.75, 0.75, 2.0, 1.0, 1.0, 4.0, 32.5, 55.0, 0.75,
            0.75, 2.0, 1.0, 1.0, 4.0, 27.5, 55.0, 0.75, 0.75, 2.0, 1.0, 1.0, 4.0, 22.5,
            55.0, 0.75, 0.75,
        ],
        "disk": [
            1.0, 0.0, 2.0, 5.0, 20.0, 15.0, 40.0, 50.0, 1.0, 2.0, 0.0, 2.0, 4.0, 24.0,
            19.17, 0.8, 0.83, 2.0, 0.0, 2.0, 4.0, 56.0, 19.17, 0.8, 0.83, 2.0, 0.0, 2.0,
            4.0, 24.0, 60.83, 0.8, 0.83, 2.0, 0.0, 2.0, 4.0, 56.0, 60.83, 0.8, 0.83, 2.0,
            0.0, 2.0, 4.0, 40.0, 33.75, 14.0, 14.58, 2.0, 1.0, 2.0, 4.0, 40.0, 33.75, 4.0,
            4.17, 0.0, 1.0, 0.0, 34.0, 0.0, 37.51, 42.52, 1.0, 32.68, 55.74, 2.0, 32.42, 56.45,
            31.58, 56.76, 30.92, 56.38, 1.0, 26.74, 53.96, 2.0, 26.08, 53.58, 25.93, 52.7, 26.41, 52.12,
            1.0, 35.42, 41.32, 2.0, 36.3, 40.27, 37.98, 41.24, 37.51, 42.52, 3.0,
        ],
        "internet": [
            2.0, 0.0, 2.0, 4.0, 40.0, 40.0, 22.5, 22.5, 0.0, 0.0, 2.0, 6.0, 0.0, 40.0,
            17.5, 1.0, 40.0, 62.5, 0.0, 0.0, 2.0, 6.0, 0.0, 17.5, 40.0, 1.0, 62.5, 40.0,
            0.0, 0.0, 2.0, 10.0, 0.0, 39.99, 17.51, 2.0, 24.71, 28.61, 24.71, 51.39, 39.99, 62.49,
            0.0, 0.0, 2.0, 10.0, 0.0, 40.01, 17.51, 2.0, 55.29, 28.61, 55.29, 51.39, 40.01, 62.49,
            0.0, 0.0, 2.0, 6.0, 0.0, 19.75, 30.1, 1.0, 60.25, 30.1, 0.0, 0.0, 2.0, 6.0,
            0.0, 19.75, 49.9, 1.0, 60.25, 49.9,
        ],
        "cloud": [
            0.0, 0.0, 2.0, 91.0, 0.0, 65.0, 47.5, 2.0, 65.0, 50.26, 62.76, 52.5, 60.0, 52.5,
            1.0, 20.0, 52.5, 2.0, 17.24, 52.5, 15.0, 50.26, 15.0, 47.5, 2.0, 15.0, 45.63, 16.03,
            43.99, 17.56, 43.14, 2.0, 17.52, 42.93, 17.5, 42.72, 17.5, 42.5, 2.0, 17.5, 39.9, 19.98,
            37.76, 23.15, 37.53, 2.0, 24.8, 33.02, 29.49, 29.77, 35.0, 29.77, 2.0, 35.86, 29.77, 36.69,
            29.85, 37.5, 30.0, 2.0, 39.59, 28.43, 42.19, 27.5, 45.0, 27.5, 2.0, 51.1, 27.5, 56.19,
            31.88, 57.28, 37.67, 2.0, 59.42, 38.23, 61.0, 40.18, 61.0, 42.5, 2.0, 61.0, 42.53, 61.0,
            42.57, 60.99, 42.6, 2.0, 63.28, 43.06, 65.0, 45.08, 65.0, 47.5, 3.0,
        ],
    ]

    /// Whether Mermaid draws `name` without an icon pack.
    static func isBuiltIn(_ name: String) -> Bool { shapes[name] != nil }

    /// The ops of built-in icon `name` (its square too) in a square `size` wide with its top-left corner
    /// at (`x`, `y`); nil for a name Mermaid needs an icon pack for.
    static func ops(_ name: String, _ x: Double, _ y: Double, _ size: Double) -> [DrawOp]? {
        guard let data = shapes[name] else { return nil }
        let s = size / unit
        var ops: [DrawOp] = []
        ops.append(.rect(DrawOp.Rect(x, y, size, size, 0.0, .literal(square), nil)))
        func v(_ k: Int) -> Double { k >= 0 && k < data.count ? data[k] : 0.0 }
        var i = 0
        while i + 3 < data.count {
            let kind = Int(v(i))
            let fill: ColorRef? = v(i + 1) != 0.0 ? .literal(glyph) : nil
            let width = v(i + 2)
            let stroke: Stroke? = width > 0.0 ? Stroke(.literal(glyph), width * s, []) : nil
            let count = Int(v(i + 3))
            let at = i + 4
            switch kind {
            case 0:
                var commands: [PathCommand] = []
                var k = at
                while k < at + count {
                    switch Int(v(k)) {
                    case 0:
                        commands.append(.moveTo(x: x + v(k + 1) * s, y: y + v(k + 2) * s))
                        k += 3
                    case 1:
                        commands.append(.lineTo(x: x + v(k + 1) * s, y: y + v(k + 2) * s))
                        k += 3
                    case 2:
                        commands.append(
                            .cubicTo(
                                x1: x + v(k + 1) * s, y1: y + v(k + 2) * s, x2: x + v(k + 3) * s, y2: y + v(k + 4) * s, x: x + v(k + 5) * s,
                                y: y + v(k + 6) * s
                            )
                        )
                        k += 7
                    default:
                        commands.append(.close)
                        k += 1
                    }
                }
                ops.append(.path(DrawOp.Path(commands, fill, stroke)))
            case 1:
                ops.append(.rect(DrawOp.Rect(x + v(at) * s, y + v(at + 1) * s, v(at + 2) * s, v(at + 3) * s, v(at + 4) * s, fill, stroke)))
            default:
                ops.append(.ellipse(DrawOp.Ellipse(x + v(at) * s, y + v(at + 1) * s, v(at + 2) * s, v(at + 3) * s, fill, stroke)))
            }
            i = at + count
        }
        return ops
    }
}
