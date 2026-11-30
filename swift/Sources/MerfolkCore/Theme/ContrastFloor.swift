// The contrast floor (docs/design/2026-11-30-host-styling.md, section 3): with high contrast, text
// is painted at least 4.5:1 and strokes at least 3:1 against what is behind them, by moving a colour
// that falls short toward opaque black or white. Applied when painting,
// so it is a repaint. Integers and + - * / only, so both cores paint the same colours. Internal tier.
// Port changes line by line to ContrastFloor.kt.

/// WCAG's contrast ratio, and the colours the floor paints a scene's ops with.
package enum ContrastFloor {
    /// Text against what is behind it (WCAG 2.2, 1.4.3).
    package static let textRatio = 4.5

    /// Outlines, edges and dividers against what is behind them (WCAG 2.2, 1.4.11).
    package static let lineRatio = 3.0

    /// A colour that falls short moves toward black or white in this many equal steps (5% each).
    private static let steps = 20

    private static let white = Rgba(255, 255, 255, 255)
    private static let black = Rgba(0, 0, 0, 255)

    /// Each 8-bit channel value's linear light, khroma's `toLinear` (ThemeColor), built once.
    private static let linear: [Double] = {
        var table = [Double](repeating: 0.0, count: 256)
        for c in 0..<256 { table[c] = ThemeColor.linear(c) }
        return table
    }()

    /// WCAG's relative luminance of `c`'s channels (its alpha left out), as khroma's `luminance`.
    package static func luminance(_ c: Rgba) -> Double {
        let t = linear
        return 0.2126 * t[c.red] + 0.7152 * t[c.green] + 0.0722 * t[c.blue]
    }

    /// The contrast ratio of two opaque colours: the lighter's luminance plus 0.05 over the darker's.
    package static func ratio(_ a: Rgba, _ b: Rgba) -> Double {
        let la = luminance(a)
        let lb = luminance(b)
        return la >= lb ? (la + 0.05) / (lb + 0.05) : (lb + 0.05) / (la + 0.05)
    }

    /// `c` painted over the opaque `under`, each channel rounded to the nearest integer.
    package static func over(_ c: Rgba, _ under: Rgba) -> Rgba {
        let a = c.alpha
        if a == 255 { return c }
        return Rgba(blend(c.red, under.red, a), blend(c.green, under.green, a), blend(c.blue, under.blue, a), 255)
    }

    private static func blend(_ c: Int, _ under: Int, _ a: Int) -> Int { (c * a + under * (255 - a) + 127) / 255 }

    /// `color` when, painted over the opaque `backdrop`, it reaches `ratio` against it; else the first
    /// 5% step from it toward opaque black or white that does. Black first when it is darker than the
    /// backdrop, white first otherwise, and the other when the first cannot reach `ratio` at all (one
    /// of the two always can: the better of them is at least 4.58:1 against any colour).
    package static func raise(_ color: Rgba, _ backdrop: Rgba, _ ratio: Double) -> Rgba {
        let seen = over(color, backdrop)
        if Self.ratio(seen, backdrop) >= ratio { return color }
        let first = luminance(seen) <= luminance(backdrop) ? 0 : 255
        let other = 255 - first
        return step(color, backdrop, ratio, first) ?? step(color, backdrop, ratio, other) ?? Rgba(other, other, other, 255)
    }

    /// The first step from `color` toward the opaque grey `end` (0 or 255) that reaches `ratio` against `backdrop`, or nil.
    private static func step(_ color: Rgba, _ backdrop: Rgba, _ ratio: Double, _ end: Int) -> Rgba? {
        for k in 1...steps {
            let c = Rgba(toward(color.red, end, k), toward(color.green, end, k), toward(color.blue, end, k), toward(color.alpha, 255, k))
            if Self.ratio(over(c, backdrop), backdrop) >= ratio { return c }
        }
        return nil
    }

    /// Channel `c` moved `k` steps of `steps` toward `end`; integer division, which truncates toward zero in both cores.
    private static func toward(_ c: Int, _ end: Int, _ k: Int) -> Int { c + (end - c) * k / steps }

    /// The colours to paint `ops` with under the floor, for `palette` in the light or dark scheme: two
    /// entries per drawn op (a path, rectangle, ellipse or text), in draw order with groups flattened
    /// depth first, as the renderers flatten them. The first is the text colour of a text, the second
    /// the stroke colour of a shape; each is nil where the op keeps its own colour (it reaches the
    /// floor, or the floor does not apply). A shape's fill is never changed, so its first entry is nil.
    ///
    /// The diagram's background is `palette`'s `background` over white (light) or black (dark). A text
    /// or a stroke is measured against its backdrop: the last fill drawn before it (in its own element's
    /// group or another's, such as a sequence `rect` behind a message; for a shape, before its own fill)
    /// whose box holds the centre of the op's box; the background when there is none. A translucent fill
    /// (a node's shadow, a Gantt chart's section band) counts as painted over its own backdrop. Not floored: a stroke with no paint (alpha 0) or 0 wide, a gradient stroke, and a
    /// colour the palette lacks (not drawn).
    package static func paint(_ ops: [DrawOp], _ palette: Palette, dark: Bool) -> [Rgba?] {
        let page = over(palette.color(Tokens.background) ?? Rgba(0, 0, 0, 0), dark ? black : white)
        var out: [Rgba?] = []
        let colors = Colors(palette)
        // The fills drawn so far, in draw order.
        var fills: [Backdrop] = []
        // Groups nest; an explicit stack keeps deep nesting off the call stack.
        var stack: [(ops: [DrawOp], next: Int)] = [(ops, 0)]
        while let top = stack.last {
            if top.next >= top.ops.count {
                stack.removeLast()
                continue
            }
            let op = top.ops[top.next]
            stack[stack.count - 1].next += 1
            switch op {
            case .group(let g): stack.append((g.ops, 0))
            case .path(let p): shape(p.fill, p.stroke, pathBox(p.commands), colors, page, &fills, &out)
            case .rect(let r): shape(r.fill, r.stroke, Box(r.x, r.y, r.width, r.height), colors, page, &fills, &out)
            case .ellipse(let e):
                shape(
                    e.fill, e.stroke, Box(e.centerX - e.radiusX, e.centerY - e.radiusY, 2.0 * e.radiusX, 2.0 * e.radiusY),
                    colors, page, &fills, &out
                )
            case .text(let t):
                if let color = colors.of(t.color) {
                    let raised = raise(color, backdrop(t.box, fills, page), textRatio)
                    out.append(raised == color ? nil : raised)
                } else {
                    out.append(nil)
                }
                out.append(nil)
            }
        }
        return out
    }

    /// A filled op's box and its fill painted over what was behind it.
    private struct Backdrop {
        let box: Box
        let color: Rgba
    }

    private static func shape(
        _ fill: ColorRef?, _ stroke: Stroke?, _ box: Box, _ colors: Colors, _ page: Rgba, _ fills: inout [Backdrop], _ out: inout [Rgba?]
    ) {
        out.append(nil)
        var raised: Rgba?
        if let stroke, stroke.gradient == nil, stroke.width > 0.0 {
            if let color = colors.of(stroke.color), color.alpha > 0 {
                let r = raise(color, backdrop(box, fills, page), lineRatio)
                if r != color { raised = r }
            }
        }
        out.append(raised)
        if let fill, let color = colors.of(fill), color.alpha > 0 {
            fills.append(Backdrop(box: box, color: color.alpha == 255 ? color : over(color, backdrop(box, fills, page))))
        }
    }

    /// The last of `fills` whose box holds the centre of `box`, else `page`.
    private static func backdrop(_ box: Box, _ fills: [Backdrop], _ page: Rgba) -> Rgba {
        let x = box.x + box.width / 2.0
        let y = box.y + box.height / 2.0
        var i = fills.count - 1
        while i >= 0 {
            let b = fills[i].box
            if x >= b.x && x <= b.x + b.width && y >= b.y && y <= b.y + b.height { return fills[i].color }
            i -= 1
        }
        return page
    }

    /// The box of every point of `commands`, control points included.
    private static func pathBox(_ commands: [PathCommand]) -> Box {
        var minX = Double.infinity
        var minY = Double.infinity
        var maxX = -Double.infinity
        var maxY = -Double.infinity
        func add(_ px: Double, _ py: Double) {
            if px < minX { minX = px }
            if px > maxX { maxX = px }
            if py < minY { minY = py }
            if py > maxY { maxY = py }
        }
        for c in commands {
            switch c {
            case .moveTo(let x, let y): add(x, y)
            case .lineTo(let x, let y): add(x, y)
            case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                add(x1, y1)
                add(x2, y2)
                add(x, y)
            case .close: break
            }
        }
        if minX > maxX { return Box(0.0, 0.0, -1.0, -1.0) }
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    /// `palette`'s colours by token, each looked up once (a palette is a list).
    private final class Colors {
        let palette: Palette
        private var known: [ThemeName: Rgba] = [:] // lookup only, never iterated
        private var missing: Set<ThemeName> = [] // lookup only, never iterated

        init(_ palette: Palette) { self.palette = palette }

        func of(_ ref: ColorRef) -> Rgba? {
            switch ref {
            case .literal(let c): return c
            case .token(let name):
                let key = ThemeName(name)
                if let hit = known[key] { return hit }
                if missing.contains(key) { return nil }
                let c = palette.color(name)
                if let c { known[key] = c } else { missing.insert(key) }
                return c
            }
        }
    }
}
