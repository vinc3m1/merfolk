// Mermaid's colour maths: a port of the parts of khroma 2.1.0 that Mermaid 12.2.0's redux-color and
// redux-dark-color themes use (khroma: MIT License, Copyright (c) 2019-present Fabio Spampinato,
// Andrew Maney; the full notice is in THIRD_PARTY_NOTICES.md).
// Internal. Port changes line by line to ThemeColor.kt.
//
// Each khroma method returns a string, which the next one parses again. ThemeColor holds the parse
// of that string instead, which is the same value: hex, rgb() and keywords give RGB channels, hsl()
// gives HSL channels, and khroma's own rounding (10 decimals, rounded as JavaScript rounds) is applied
// where it prints. Only + - * /, %, floor and comparisons are used, so Kotlin and Swift agree to the bit.
// conformance/README.md ("Theme colours") lists where merfolk differs from khroma.
//
// Mermaid derives colours with khroma, but hands every value string to the browser's CSS in the end.
// So the derivation reads colours as khroma does, and `ThemeColor.toRgba` reads them as CSS does.

/// A colour as khroma holds it after parsing: red, green, blue (0–255) when `isHsl` is false, else
/// hue (degrees, as written, possibly negative), saturation and lightness (0–100); and alpha (0–1).
///
/// `css` is how CSS reads the text this colour was parsed from, where that can differ from khroma's
/// reading; nil for colours khroma printed. `kind` is `khroma`, or `cssOnly` for a CSS colour khroma
/// cannot read (Mermaid throws when it derives from one), or `empty` for an empty value (falsy in
/// JavaScript, and khroma cannot read it either), or `failed` for what a khroma method gave for a
/// `cssOnly` or `empty` colour. `origin` is the override a `cssOnly`, `empty` or `failed` colour came
/// from.
struct ThemeColor: Hashable, Sendable, CustomStringConvertible {
    let isHsl: Bool
    private let c1: Double
    private let c2: Double
    private let c3: Double
    let a: Double
    private let css: Rgba?
    let kind: Int
    let origin: Int

    private init(_ isHsl: Bool, _ c1: Double, _ c2: Double, _ c3: Double, _ a: Double, _ css: Rgba?, _ kind: Int, _ origin: Int) {
        self.isHsl = isHsl
        self.c1 = c1
        self.c2 = c2
        self.c3 = c3
        self.a = a
        self.css = css
        self.kind = kind
        self.origin = origin
    }

    /// A colour khroma can read.
    static let khroma = 0

    /// A CSS colour khroma cannot read.
    static let cssOnly = 1

    /// A khroma method's result for a `cssOnly` or `empty` colour: where Mermaid throws.
    static let failed = 2

    /// An empty value, as Mermaid's sanitizeDirective leaves one: JavaScript reads it as false.
    static let empty = 3

    var r: Double { isHsl ? hsl2rgb(0) : c1 }
    var g: Double { isHsl ? hsl2rgb(1) : c2 }
    var b: Double { isHsl ? hsl2rgb(2) : c3 }
    var h: Double { isHsl ? c1 : rgb2hsl(0) }
    var s: Double { isHsl ? c2 : rgb2hsl(1) }
    var l: Double { isHsl ? c3 : rgb2hsl(2) }

    /// The colour as a browser paints its text (CSS Color 4): a hue taken into 0–360 before HSL is
    /// converted, channels rounded as JavaScript rounds and clamped to 0–255 (see the README).
    func toRgba() -> Rgba {
        if let css { return css }
        if isHsl { return Self.cssHsl(c1, c2, c3, a) }
        return Rgba(Self.channel8(c1), Self.channel8(c2), Self.channel8(c3), Self.alpha8(a))
    }

    /// A copy of a `cssOnly` or `empty` colour that came from override `index`; any other colour as it is.
    func withOrigin(_ index: Int) -> ThemeColor {
        kind == Self.cssOnly || kind == Self.empty ? ThemeColor(isHsl, c1, c2, c3, a, css, kind, index) : self
    }

    /// What a khroma method gives for this colour when khroma cannot read it (Mermaid throws).
    private func failedResult() -> ThemeColor { ThemeColor(isHsl, c1, c2, c3, a, css, Self.failed, origin) }

    var description: String {
        isHsl ? "hsl(\(c1), \(c2)%, \(c3)%, \(a))" : "rgb(\(c1), \(c2), \(c3), \(a))"
    }

    /// khroma's `Channel.rgb2hsl` (SOURCE in khroma: gist.github.com/mjackson/5311256).
    private func rgb2hsl(_ channel: Int) -> Double {
        let r = c1 / 255.0
        let g = c2 / 255.0
        let b = c3 / 255.0
        var max = r
        if g > max { max = g }
        if b > max { max = b }
        var min = r
        if g < min { min = g }
        if b < min { min = b }
        let l = (max + min) / 2.0
        if channel == 2 { return l * 100.0 }
        if max == min { return 0.0 } // achromatic
        let d = max - min
        let s = l > 0.5 ? d / (2.0 - max - min) : d / (max + min)
        if channel == 1 { return s * 100.0 }
        if max == r { return ((g - b) / d + (g < b ? 6.0 : 0.0)) * 60.0 }
        if max == g { return ((b - r) / d + 2.0) * 60.0 }
        return ((r - g) / d + 4.0) * 60.0
    }

    /// khroma's `Channel.hsl2rgb`.
    private func hsl2rgb(_ channel: Int) -> Double {
        if c2 == 0.0 { return c3 * 2.55 } // achromatic
        let h = c1 / 360.0
        let s = c2 / 100.0
        let l = c3 / 100.0
        let q = l < 0.5 ? l * (1.0 + s) : (l + s) - (l * s)
        let p = 2.0 * l - q
        switch channel {
        case 0: return Self.hue2rgb(p, q, h + Self.oneThird) * 255.0
        case 1: return Self.hue2rgb(p, q, h) * 255.0
        default: return Self.hue2rgb(p, q, h - Self.oneThird) * 255.0
        }
    }

    private static let oneThird = 1.0 / 3.0
    private static let oneSixth = 1.0 / 6.0
    private static let twoThirds = 2.0 / 3.0

    /// The colour as khroma parses it, or nil where khroma throws.
    static func parse(_ text: String) -> ThemeColor? { ThemeColorParser.parse(text) }

    /// An override's colour: as khroma parses it, or a `cssOnly` colour for a CSS colour name
    /// khroma lacks; nil if neither.
    static func parseOverride(_ text: String) -> ThemeColor? { ThemeColorParser.parseOverride(text) }

    /// A colour from RGB channels, as khroma parses them (no clamping or rounding here).
    static func rgbChannels(_ r: Double, _ g: Double, _ b: Double, _ a: Double) -> ThemeColor {
        ThemeColor(false, r + 0.0, g + 0.0, b + 0.0, a + 0.0, nil, khroma, -1)
    }

    /// A colour from HSL channels, as khroma parses them (no clamping or rounding here).
    static func hslChannels(_ h: Double, _ s: Double, _ l: Double, _ a: Double) -> ThemeColor {
        ThemeColor(true, h + 0.0, s + 0.0, l + 0.0, a + 0.0, nil, khroma, -1)
    }

    /// A colour khroma parsed from text that CSS reads as `css`.
    static func withCss(_ color: ThemeColor, _ css: Rgba) -> ThemeColor {
        ThemeColor(color.isHsl, color.c1, color.c2, color.c3, color.a, css, color.kind, color.origin)
    }

    /// The empty value. Nothing draws it: `ThemeResolver` leaves its token at merfolk's default.
    static func emptyColor() -> ThemeColor { ThemeColor(false, 0.0, 0.0, 0.0, 0.0, nil, empty, -1) }

    /// A CSS colour khroma cannot read, from whole RGB channels.
    static func cssOnlyColor(_ r: Int, _ g: Int, _ b: Int) -> ThemeColor {
        ThemeColor(false, Double(r), Double(g), Double(b), 1.0, nil, cssOnly, -1)
    }

    // khroma's `_.channel.clamp`.
    static func clampRgb(_ v: Double) -> Double { v >= 255.0 ? 255.0 : (v < 0.0 ? 0.0 : v) }

    static func clampHue(_ v: Double) -> Double { v.truncatingRemainder(dividingBy: 360.0) }

    static func clampPercent(_ v: Double) -> Double { v >= 100.0 ? 100.0 : (v < 0.0 ? 0.0 : v) }

    static func clampAlpha(_ v: Double) -> Double { v >= 1.0 ? 1.0 : (v < 0.0 ? 0.0 : v) }

    /// JavaScript's rounding (Math round): halves toward +∞; -0 comes back as 0, as it prints.
    static func jsRound(_ x: Double) -> Double {
        let f = x.rounded(.down)
        return (x - f >= 0.5 ? f + 1.0 : f) + 0.0
    }

    /// khroma's `_.lang.round`: 10 decimals, as it prints channels.
    static func round10(_ x: Double) -> Double { jsRound(x * 10000000000.0) / 10000000000.0 }

    static func isInteger(_ x: Double) -> Bool { x == x.rounded(.down) }

    private static func channel8(_ v: Double) -> Int {
        let n = jsRound(v)
        // parity: from 0 to 255, checked.
        return n >= 255.0 ? 255 : (n <= 0.0 ? 0 : Int(n))
    }

    /// An alpha of 0–1 as 0–255.
    static func alpha8(_ a: Double) -> Int { a < 1.0 ? channel8(a * 255.0) : 255 }

    // JavaScript's min and max, on these values (never NaN).
    private static func jsMin(_ x: Double, _ y: Double) -> Double { y < x ? y : x }

    private static func jsMax(_ x: Double, _ y: Double) -> Double { y > x ? y : x }

    /// `hsl()` as CSS reads it: CSS Color 4's sample `hslToRgb`, which takes the hue into 0–360
    /// first (khroma's `hsl2rgb` does not, and goes wrong below −240°), then `channel8` of 255 ×
    /// each channel. `h` in degrees, `s` and `l` 0–100, as parsed (already clamped).
    static func cssHsl(_ h: Double, _ s: Double, _ l: Double, _ a: Double) -> Rgba {
        var hue = h.truncatingRemainder(dividingBy: 360.0)
        if hue < 0.0 { hue += 360.0 }
        let sat = s / 100.0
        let light = l / 100.0
        let chroma = sat * jsMin(light, 1.0 - light)
        return Rgba(
            channel8(cssHslChannel(0.0, hue, light, chroma) * 255.0),
            channel8(cssHslChannel(8.0, hue, light, chroma) * 255.0),
            channel8(cssHslChannel(4.0, hue, light, chroma) * 255.0),
            alpha8(a)
        )
    }

    /// The sample code's `f(n)`; `chroma` is its `a`.
    private static func cssHslChannel(_ n: Double, _ hue: Double, _ light: Double, _ chroma: Double) -> Double {
        let k = (n + hue / 30.0).truncatingRemainder(dividingBy: 12.0)
        return light - chroma * jsMax(-1.0, jsMin(jsMin(k - 3.0, 9.0 - k), 1.0))
    }

    /// `rgb()` channels as CSS reads them: a percentage of 255 (khroma multiplies by 2.55).
    static func cssRgb(_ r: Double, _ g: Double, _ b: Double, _ a: Double) -> Rgba {
        Rgba(channel8(r), channel8(g), channel8(b), alpha8(a))
    }

    private static func hue2rgb(_ p: Double, _ q: Double, _ t0: Double) -> Double {
        var t = t0
        if t < 0.0 { t += 1.0 }
        if t > 1.0 { t -= 1.0 }
        if t < oneSixth { return p + (q - p) * 6.0 * t }
        if t < 0.5 { return q }
        if t < twoThirds { return p + (q - p) * (twoThirds - t) * 6.0 }
        return p
    }

    /// What khroma prints for HSL channels (`HSL.stringify`), parsed again: hue, saturation and
    /// lightness rounded to 10 decimals; alpha printed as is.
    static func printedHsl(_ h: Double, _ s: Double, _ l: Double, _ a: Double) -> ThemeColor {
        hslChannels(clampHue(round10(h)), clampPercent(round10(s)), clampPercent(round10(l)), a < 1.0 ? clampAlpha(a) : 1.0)
    }

    /// What khroma prints for RGB channels (`RGB.stringify`, or `Hex.stringify` for whole
    /// channels with no alpha, which parses back the same), parsed again.
    static func printedRgb(_ r: Double, _ g: Double, _ b: Double, _ a: Double) -> ThemeColor {
        rgbChannels(clampRgb(round10(r)), clampRgb(round10(g)), clampRgb(round10(b)), a < 1.0 ? clampAlpha(round10(a)) : 1.0)
    }

    /// x^2.4 for x in about 0.05 to 1: x² times the fifth root of x², by Newton's method from 1.
    private static func pow24(_ x: Double) -> Double {
        let a = x * x
        var y = 1.0
        for _ in 0..<48 {
            let y2 = y * y
            let y4 = y2 * y2
            y = (4.0 * y + a / y4) / 5.0
        }
        return a * y
    }

    /// khroma's `Channel.toLinear`, with `pow24` for the power 2.4 (JavaScript: Math pow).
    private static func toLinear(_ c: Double) -> Double {
        let n = c / 255.0
        return c > 0.03928 ? pow24((n + 0.055) / 1.055) : n / 12.92
    }

    /// khroma's `Channel.toLinear` of an 8-bit `channel` (0 to 255): the contrast floor's table (``ContrastFloor``).
    static func linear(_ channel: Int) -> Double { toLinear(Double(channel)) }

    /// khroma's `luminance` of `c`'s channels (its alpha left out).
    static func luminance(_ c: Rgba) -> Double {
        0.2126 * toLinear(Double(c.red)) + 0.7152 * toLinear(Double(c.green)) + 0.0722 * toLinear(Double(c.blue))
    }

    // khroma's methods. Each takes and returns the parse of khroma's string.

    /// `isDark(color)`: luminance, rounded to 10 decimals, below 0.5.
    static func isDark(_ color: ThemeColor) -> Bool {
        // A colour khroma cannot read: the caller's next khroma call on it reports the failure.
        if color.kind != khroma { return false }
        let luminance = 0.2126 * toLinear(color.r) + 0.7152 * toLinear(color.g) + 0.0722 * toLinear(color.b)
        return !(round10(luminance) >= 0.5)
    }

    /// `adjust(color, {h, s, l})`: each non-zero amount is added to that channel (khroma skips
    /// zero), the result clamped; an HSL colour. With no amount the colour is unchanged.
    static func adjustHsl(_ color: ThemeColor, _ dh: Double, _ ds: Double, _ dl: Double) -> ThemeColor {
        if color.kind != khroma { return color.failedResult() }
        if dh == 0.0 && ds == 0.0 && dl == 0.0 { return color }
        let h = dh != 0.0 ? clampHue(color.h + dh) : color.h
        let s = ds != 0.0 ? clampPercent(color.s + ds) : color.s
        let l = dl != 0.0 ? clampPercent(color.l + dl) : color.l
        return printedHsl(h, s, l, color.a)
    }

    /// `adjust(color, {r, g, b})`: as `adjustHsl`, on the RGB channels; an RGB colour.
    static func adjustRgb(_ color: ThemeColor, _ dr: Double, _ dg: Double, _ db: Double) -> ThemeColor {
        if color.kind != khroma { return color.failedResult() }
        if dr == 0.0 && dg == 0.0 && db == 0.0 { return color }
        let r = dr != 0.0 ? clampRgb(color.r + dr) : color.r
        let g = dg != 0.0 ? clampRgb(color.g + dg) : color.g
        let b = db != 0.0 ? clampRgb(color.b + db) : color.b
        return printedRgb(r, g, b, color.a)
    }

    /// `lighten(color, amount)`: lightness plus `amount`, clamped; unchanged if that changes nothing.
    static func lighten(_ color: ThemeColor, _ amount: Double) -> ThemeColor {
        if color.kind != khroma { return color.failedResult() }
        let current = color.l
        let next = clampPercent(current + amount)
        if current == next { return color }
        return printedHsl(color.h, color.s, next, color.a)
    }

    /// `darken(color, amount)`.
    static func darken(_ color: ThemeColor, _ amount: Double) -> ThemeColor { lighten(color, -amount) }

    /// `transparentize(color, amount)`: alpha minus `amount`, clamped.
    static func transparentize(_ color: ThemeColor, _ amount: Double) -> ThemeColor {
        color.kind != khroma ? color.failedResult() : withAlpha(color, clampAlpha(color.a - amount), false)
    }

    /// `rgba(color, alpha)`: khroma's `change(color, {a})`.
    static func withAlpha(_ color: ThemeColor, _ alpha: Double) -> ThemeColor { withAlpha(color, clampAlpha(alpha), true) }

    private static func withAlpha(_ color: ThemeColor, _ alpha: Double, _ always: Bool) -> ThemeColor {
        if color.kind != khroma { return color.failedResult() }
        if !always && alpha == color.a { return color }
        // Setting alpha keeps khroma's channel type: an HSL colour prints as hsla(), others as rgba() or hex.
        return color.isHsl ? printedHsl(color.h, color.s, color.l, alpha) : printedRgb(color.r, color.g, color.b, alpha)
    }

    /// `rgba(r, g, b, a)` from numbers: each channel clamped.
    static func rgba(_ r: Double, _ g: Double, _ b: Double, _ a: Double) -> ThemeColor {
        printedRgb(clampRgb(r), clampRgb(g), clampRgb(b), clampAlpha(a))
    }

    /// `mix(color1, color2, weight)` (khroma's port of Sass's `mix`), `weight` in percent.
    static func mix(_ r1: Double, _ g1: Double, _ b1: Double, _ a1: Double, _ color2: ThemeColor, _ weight: Double) -> ThemeColor {
        if color2.kind != khroma { return color2.failedResult() }
        let r2 = color2.r
        let g2 = color2.g
        let b2 = color2.b
        let a2 = color2.a
        let weightScale = weight / 100.0
        let weightNormalized = (weightScale * 2.0) - 1.0
        let alphaDelta = a1 - a2
        let weight1combined: Double
        if (weightNormalized * alphaDelta) == -1.0 {
            weight1combined = weightNormalized
        } else {
            weight1combined = (weightNormalized + alphaDelta) / (1.0 + weightNormalized * alphaDelta)
        }
        let weight1 = (weight1combined + 1.0) / 2.0
        let weight2 = 1.0 - weight1
        let r = (r1 * weight1) + (r2 * weight2)
        let g = (g1 * weight1) + (g2 * weight2)
        let b = (b1 * weight1) + (b2 * weight2)
        let a = (a1 * weightScale) + (a2 * (1.0 - weightScale))
        return rgba(r, g, b, a)
    }

    /// `invert(color)`: 255 minus each RGB channel, mixed 100% with the colour.
    static func invert(_ color: ThemeColor) -> ThemeColor {
        color.kind != khroma ? color.failedResult() : mix(255.0 - color.r, 255.0 - color.g, 255.0 - color.b, color.a, color, 100.0)
    }

    /// Mermaid's `mkBorder` (theme-helpers.js), for a light theme (the redux themes never set `darkMode`).
    static func mkBorder(_ color: ThemeColor, _ darkMode: Bool) -> ThemeColor {
        darkMode ? adjustHsl(color, 0.0, -40.0, 10.0) : adjustHsl(color, 0.0, -40.0, -10.0)
    }

    /// `rad` hue units: degrees = radians × 180 / π, in khroma's order.
    static func radiansToDegrees(_ x: Double) -> Double { x * 180.0 / Double.pi }
}

/// khroma's parser (`Color.parse`: hex, then rgb(), then hsl(), then keywords), written out by hand so
/// it matches JavaScript's regular expressions exactly (`$` is the end of the text, `\s` is
/// JavaScript's white space). merfolk trims white space first, as browsers do; khroma would throw.
/// Works on UTF-16 code units, as Kotlin's strings do.
enum ThemeColorParser {
    static func parse(_ text: String) -> ThemeColor? {
        guard let s = trimmed(text) else { return nil }
        if let c = hex(s) { return c }
        if let c = rgb(s) { return c }
        if let c = hsl(s) { return c }
        return keyword(s)
    }

    /// `parse`, or one of `cssOnlyKeywords` as a `cssOnly` colour.
    static func parseOverride(_ text: String) -> ThemeColor? {
        guard let s = trimmed(text) else { return nil }
        if let c = hex(s) { return c }
        if let c = rgb(s) { return c }
        if let c = hsl(s) { return c }
        if let c = keyword(s) { return c }
        return cssOnlyKeyword(s)
    }

    private static func trimmed(_ text: String) -> [UInt16]? {
        let units = Array(text.utf16)
        var start = 0
        var end = units.count
        while start < end && isJsSpace(units[start]) { start += 1 }
        while end > start && isJsSpace(units[end - 1]) { end -= 1 }
        if start == end { return nil }
        return Array(units[start..<end])
    }

    /// `\s` in a JavaScript regular expression (and `String.prototype.trim`).
    static func isJsSpace(_ u: UInt16) -> Bool {
        u == 0x20 || (u >= 0x09 && u <= 0x0d) || u == 0xa0 || u == 0x1680 || (u >= 0x2000 && u <= 0x200a) ||
            u == 0x2028 || u == 0x2029 || u == 0x202f || u == 0x205f || u == 0x3000 || u == 0xfeff
    }

    private static func hexDigit(_ c: UInt16) -> Int {
        if c >= 0x30 && c <= 0x39 { return Int(c) - 0x30 }
        if c >= 0x61 && c <= 0x66 { return Int(c) - 0x61 + 10 }
        if c >= 0x41 && c <= 0x46 { return Int(c) - 0x41 + 10 }
        return -1
    }

    /// `Hex.parse`: `#rgb`, `#rgba`, `#rrggbb` or `#rrggbbaa`.
    private static func hex(_ s: [UInt16]) -> ThemeColor? {
        guard let first = s.first, first == 0x23 else { return nil } // '#'
        let length = s.count - 1
        if length != 3 && length != 4 && length != 6 && length != 8 { return nil }
        var dec: Int64 = 0
        for i in 1..<s.count {
            let d = hexDigit(s[i])
            if d < 0 { return nil }
            // parity: d is a hex digit's value.
            dec = dec * 16 + Int64(d)
        }
        let hasAlpha = length % 4 == 0
        let isFullLength = length > 4
        let multiplier: Int64 = isFullLength ? 1 : 17
        let bits = isFullLength ? 8 : 4
        let bitsOffset = hasAlpha ? 0 : -1
        let mask: Int64 = isFullLength ? 255 : 15
        let r = ((dec >> (bits * (bitsOffset + 3))) & mask) * multiplier
        let g = ((dec >> (bits * (bitsOffset + 2))) & mask) * multiplier
        let b = ((dec >> (bits * (bitsOffset + 1))) & mask) * multiplier
        let a = hasAlpha ? Double((dec & mask) * multiplier) / 255.0 : 1.0
        return ThemeColor.rgbChannels(Double(r), Double(g), Double(b), a)
    }

    /// A cursor over one candidate string.
    private struct Scanner {
        let s: [UInt16]
        var i = 0

        init(_ s: [UInt16]) {
            self.s = s
        }

        func atEnd() -> Bool { i >= s.count }

        func peek() -> UInt16 { i < s.count ? s[i] : 0 }

        mutating func skipSpaces() -> Int {
            let from = i
            while i < s.count && isJsSpace(s[i]) { i += 1 }
            return i - from
        }

        mutating func take(_ c: UInt16) -> Bool {
            if i < s.count && s[i] == c {
                i += 1
                return true
            }
            return false
        }

        /// Case-insensitive ASCII `word` (lowercase).
        mutating func takeWord(_ word: [UInt16]) -> Bool {
            if i + word.count > s.count { return false }
            for k in 0..<word.count {
                let c = s[i + k]
                let lower = (c >= 0x41 && c <= 0x5a) ? c + 32 : c
                if lower != word[k] { return false }
            }
            i += word.count
            return true
        }

        private static func isDigit(_ c: UInt16) -> Bool { c >= 0x30 && c <= 0x39 }

        private mutating func digits() -> Int {
            let from = i
            while i < s.count && Self.isDigit(s[i]) { i += 1 }
            return i - from
        }

        /// `-?(?:\d+(?:\.\d+)?|(?:\.\d+))` then `(?:e\d+)?` (or `(?:e-?\d+)?` when `signedExponent`):
        /// the number's text, or nil.
        mutating func number(_ signedExponent: Bool) -> String? {
            let from = i
            _ = take(0x2d) // '-'
            if digits() > 0 {
                if peek() == 0x2e && i + 1 < s.count && Self.isDigit(s[i + 1]) {
                    i += 1
                    _ = digits()
                }
            } else {
                if !take(0x2e) || digits() == 0 {
                    i = from
                    return nil
                }
            }
            let beforeExponent = i
            if peek() == 0x65 || peek() == 0x45 { // 'e', 'E'
                i += 1
                if signedExponent { _ = take(0x2d) }
                if digits() == 0 { i = beforeExponent }
            }
            return String(decoding: s[from..<i], as: UTF16.self)
        }

        /// `\s*?(?:,|\s)\s*?`: a comma, or at least one white space character.
        mutating func separator() -> Bool {
            let spaces = skipSpaces()
            if take(0x2c) {
                _ = skipSpaces()
                return true
            }
            return spaces > 0
        }

        /// `\s*?(?:,|\/)\s*?`.
        mutating func alphaSeparator() -> Bool {
            _ = skipSpaces()
            if take(0x2c) || take(0x2f) {
                _ = skipSpaces()
                return true
            }
            return false
        }

        /// `\s*?\)$`.
        mutating func close() -> Bool {
            _ = skipSpaces()
            return take(0x29) && atEnd()
        }
    }

    /// The scanner only passes number text the grammar above allows, which Swift parses as JavaScript does.
    private static func float(_ text: String) -> Double { Double(text) ?? Double.nan }

    private static let rgbWord = Array("rgb".utf16)
    private static let hslWord = Array("hsl".utf16)
    private static let degWord = Array("deg".utf16)
    private static let gradWord = Array("grad".utf16)
    private static let radWord = Array("rad".utf16)
    private static let turnWord = Array("turn".utf16)

    /// `RGB.parse`: `rgb(r, g, b)` or `rgba(r, g, b, a)`, channels as numbers or percentages.
    private static func rgb(_ s: [UInt16]) -> ThemeColor? {
        guard let first = s.first, first == 0x72 || first == 0x52 else { return nil } // 'r', 'R'
        var sc = Scanner(s)
        if !sc.takeWord(rgbWord) { return nil }
        if sc.peek() == 0x61 || sc.peek() == 0x41 { sc.i += 1 } // 'a', 'A'
        if !sc.take(0x28) { return nil } // '('
        _ = sc.skipSpaces()
        var values = [0.0, 0.0, 0.0]
        var cssValues = [0.0, 0.0, 0.0]
        for k in 0..<3 {
            if k > 0 && !sc.separator() { return nil }
            guard let n = sc.number(false) else { return nil }
            let percent = sc.take(0x25) // '%'
            values[k] = ThemeColor.clampRgb(percent ? float(n) * 2.55 : float(n))
            cssValues[k] = ThemeColor.clampRgb(percent ? float(n) * 255.0 / 100.0 : float(n))
        }
        let mark = sc.i
        var a = 1.0
        if sc.alphaSeparator() {
            _ = sc.take(0x2b) // '+'
            guard let n = sc.number(false) else { return nil }
            let percent = sc.take(0x25)
            a = ThemeColor.clampAlpha(percent ? float(n) / 100.0 : float(n))
        } else {
            sc.i = mark
        }
        if !sc.close() { return nil }
        let css = ThemeColor.cssRgb(cssValues[0], cssValues[1], cssValues[2], a)
        return ThemeColor.withCss(ThemeColor.rgbChannels(values[0], values[1], values[2], a), css)
    }

    /// `HSL.parse`: `hsl(h, s%, l%)` or `hsla(h, s%, l%, a)`, the hue in deg, grad, rad or turn.
    private static func hsl(_ s: [UInt16]) -> ThemeColor? {
        guard let first = s.first, first == 0x68 || first == 0x48 else { return nil } // 'h', 'H'
        var sc = Scanner(s)
        if !sc.takeWord(hslWord) { return nil }
        if sc.peek() == 0x61 || sc.peek() == 0x41 { sc.i += 1 }
        if !sc.take(0x28) { return nil }
        _ = sc.skipSpaces()
        guard let hueText = sc.number(true) else { return nil }
        // khroma's unit switch is case-sensitive: other spellings (DEG, Rad) count as degrees.
        let unitStart = sc.i
        let unit: [UInt16]
        if sc.takeWord(degWord) {
            unit = degWord
        } else if sc.takeWord(gradWord) {
            unit = gradWord
        } else if sc.takeWord(radWord) {
            unit = radWord
        } else if sc.takeWord(turnWord) {
            unit = turnWord
        } else {
            unit = []
        }
        let written = Array(s[unitStart..<sc.i])
        let hue: Double
        if unit == gradWord && written == gradWord {
            hue = ThemeColor.clampHue(float(hueText) * 0.9)
        } else if unit == radWord && written == radWord {
            hue = ThemeColor.clampHue(ThemeColor.radiansToDegrees(float(hueText)))
        } else if unit == turnWord && written == turnWord {
            hue = ThemeColor.clampHue(float(hueText) * 360.0)
        } else {
            hue = ThemeColor.clampHue(float(hueText))
        }
        // CSS reads the unit in any case.
        let cssHue: Double
        if unit == gradWord {
            cssHue = float(hueText) * 0.9
        } else if unit == radWord {
            cssHue = ThemeColor.radiansToDegrees(float(hueText))
        } else if unit == turnWord {
            cssHue = float(hueText) * 360.0
        } else {
            cssHue = float(hueText)
        }
        var percents = [0.0, 0.0]
        for k in 0..<2 {
            if !sc.separator() { return nil }
            guard let n = sc.number(true) else { return nil }
            if !sc.take(0x25) { return nil }
            percents[k] = ThemeColor.clampPercent(float(n))
        }
        let mark = sc.i
        var a = 1.0
        if sc.alphaSeparator() {
            _ = sc.take(0x2b)
            guard let n = sc.number(true) else { return nil }
            let percent = sc.take(0x25)
            a = ThemeColor.clampAlpha(percent ? float(n) / 100.0 : float(n))
        } else {
            sc.i = mark
        }
        if !sc.close() { return nil }
        // A hue khroma turns into NaN (such as 1e400) is not a colour.
        if hue != hue { return nil }
        let css = ThemeColor.cssHsl(cssHue, percents[0], percents[1], a)
        return ThemeColor.withCss(ThemeColor.hslChannels(hue, percents[0], percents[1], a), css)
    }

    /// `Keyword.parse`: a CSS colour name as khroma lists them, lowercased as JavaScript does.
    private static func keyword(_ s: [UInt16]) -> ThemeColor? {
        let lower = lowercase(s)
        var i = 0
        while i + 1 < keywords.count {
            if keywords[i] == lower { return hex([0x23] + keywords[i + 1]) }
            i += 2
        }
        return nil
    }

    /// One of `cssOnlyKeywords`, in any case.
    private static func cssOnlyKeyword(_ s: [UInt16]) -> ThemeColor? {
        let lower = lowercase(s)
        var i = 0
        while i + 1 < cssOnlyKeywords.count {
            if cssOnlyKeywords[i] == lower {
                guard let rgb = Int(String(decoding: cssOnlyKeywords[i + 1], as: UTF16.self), radix: 16) else { return nil }
                return ThemeColor.cssOnlyColor((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255)
            }
            i += 2
        }
        return nil
    }

    /// JavaScript's `toLowerCase` on a colour name: ASCII, and the Kelvin sign as `k`.
    private static func lowercase(_ s: [UInt16]) -> [UInt16] {
        var lower: [UInt16] = []
        lower.reserveCapacity(s.count)
        for c in s {
            if c >= 0x41 && c <= 0x5a {
                lower.append(c + 32)
            } else if c == 0x212a {
                lower.append(0x6b) // KELVIN SIGN: JavaScript's toLowerCase gives ASCII 'k'
            } else {
                lower.append(c)
            }
        }
        return lower
    }

    /// The CSS colour names khroma 2.1.0 lacks (CSS's 148 against khroma's table), name then hex.
    /// A browser paints them; khroma throws on them.
    private static let cssOnlyKeywords: [[UInt16]] = ["cyan", "00ffff", "steelblue", "4682b4", "tomato", "ff6347"].map { Array($0.utf16) }

    /// khroma 2.1.0's keyword table, name then hex, in its order (it has `cyanaqua`, not `cyan`).
    private static let keywords: [[UInt16]] = [
        "aliceblue", "f0f8ff", "antiquewhite", "faebd7", "aqua", "00ffff", "aquamarine", "7fffd4",
        "azure", "f0ffff", "beige", "f5f5dc", "bisque", "ffe4c4", "black", "000000",
        "blanchedalmond", "ffebcd", "blue", "0000ff", "blueviolet", "8a2be2", "brown", "a52a2a",
        "burlywood", "deb887", "cadetblue", "5f9ea0", "chartreuse", "7fff00", "chocolate", "d2691e",
        "coral", "ff7f50", "cornflowerblue", "6495ed", "cornsilk", "fff8dc", "crimson", "dc143c",
        "cyanaqua", "00ffff", "darkblue", "00008b", "darkcyan", "008b8b", "darkgoldenrod", "b8860b",
        "darkgray", "a9a9a9", "darkgreen", "006400", "darkgrey", "a9a9a9", "darkkhaki", "bdb76b",
        "darkmagenta", "8b008b", "darkolivegreen", "556b2f", "darkorange", "ff8c00", "darkorchid", "9932cc",
        "darkred", "8b0000", "darksalmon", "e9967a", "darkseagreen", "8fbc8f", "darkslateblue", "483d8b",
        "darkslategray", "2f4f4f", "darkslategrey", "2f4f4f", "darkturquoise", "00ced1", "darkviolet", "9400d3",
        "deeppink", "ff1493", "deepskyblue", "00bfff", "dimgray", "696969", "dimgrey", "696969",
        "dodgerblue", "1e90ff", "firebrick", "b22222", "floralwhite", "fffaf0", "forestgreen", "228b22",
        "fuchsia", "ff00ff", "gainsboro", "dcdcdc", "ghostwhite", "f8f8ff", "gold", "ffd700",
        "goldenrod", "daa520", "gray", "808080", "green", "008000", "greenyellow", "adff2f",
        "grey", "808080", "honeydew", "f0fff0", "hotpink", "ff69b4", "indianred", "cd5c5c",
        "indigo", "4b0082", "ivory", "fffff0", "khaki", "f0e68c", "lavender", "e6e6fa",
        "lavenderblush", "fff0f5", "lawngreen", "7cfc00", "lemonchiffon", "fffacd", "lightblue", "add8e6",
        "lightcoral", "f08080", "lightcyan", "e0ffff", "lightgoldenrodyellow", "fafad2", "lightgray", "d3d3d3",
        "lightgreen", "90ee90", "lightgrey", "d3d3d3", "lightpink", "ffb6c1", "lightsalmon", "ffa07a",
        "lightseagreen", "20b2aa", "lightskyblue", "87cefa", "lightslategray", "778899", "lightslategrey", "778899",
        "lightsteelblue", "b0c4de", "lightyellow", "ffffe0", "lime", "00ff00", "limegreen", "32cd32",
        "linen", "faf0e6", "magenta", "ff00ff", "maroon", "800000", "mediumaquamarine", "66cdaa",
        "mediumblue", "0000cd", "mediumorchid", "ba55d3", "mediumpurple", "9370db", "mediumseagreen", "3cb371",
        "mediumslateblue", "7b68ee", "mediumspringgreen", "00fa9a", "mediumturquoise", "48d1cc", "mediumvioletred", "c71585",
        "midnightblue", "191970", "mintcream", "f5fffa", "mistyrose", "ffe4e1", "moccasin", "ffe4b5",
        "navajowhite", "ffdead", "navy", "000080", "oldlace", "fdf5e6", "olive", "808000",
        "olivedrab", "6b8e23", "orange", "ffa500", "orangered", "ff4500", "orchid", "da70d6",
        "palegoldenrod", "eee8aa", "palegreen", "98fb98", "paleturquoise", "afeeee", "palevioletred", "db7093",
        "papayawhip", "ffefd5", "peachpuff", "ffdab9", "peru", "cd853f", "pink", "ffc0cb",
        "plum", "dda0dd", "powderblue", "b0e0e6", "purple", "800080", "rebeccapurple", "663399",
        "red", "ff0000", "rosybrown", "bc8f8f", "royalblue", "4169e1", "saddlebrown", "8b4513",
        "salmon", "fa8072", "sandybrown", "f4a460", "seagreen", "2e8b57", "seashell", "fff5ee",
        "sienna", "a0522d", "silver", "c0c0c0", "skyblue", "87ceeb", "slateblue", "6a5acd",
        "slategray", "708090", "slategrey", "708090", "snow", "fffafa", "springgreen", "00ff7f",
        "tan", "d2b48c", "teal", "008080", "thistle", "d8bfd8", "transparent", "00000000",
        "turquoise", "40e0d0", "violet", "ee82ee", "wheat", "f5deb3", "white", "ffffff",
        "whitesmoke", "f5f5f5", "yellow", "ffff00", "yellowgreen", "9acd32",
    ].map { Array($0.utf16) }
}
