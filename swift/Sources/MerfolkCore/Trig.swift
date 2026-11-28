// Sine, cosine and tangent of a fraction of a turn without transcendental maths, for the families
// that draw angles: the pie chart's slices, the radar chart's axes and the xy chart's turned labels.
// Internal. Port changes line by line to Trig.kt. Arithmetic and floor only
// (tools/check-float-ops.sh).
//
// Mermaid draws with JavaScript's sine and cosine, which differ between platforms in the last
// bit; merfolk's two cores must agree to the bit. So angles are kept in turns, and the sine and cosine
// of a turn are computed with + - * / only: the turn is reduced to an eighth of a circle exactly (a
// power-of-two multiply and a floor), and two Taylor polynomials with fixed coefficients (1/3!, 1/5!,
// … 1/17! and 1/2!, … 1/16!, each the quotient of two exact integers) are evaluated in Horner form,
// the same operations in the same order in both languages. On an eighth of a circle the first term
// left out is below 2^-60, so the results are the correctly rounded ones to within an ulp or two.

/// Sine, cosine and tangent of a fraction of a turn, in arithmetic only (see the file comment).
enum Trig {
    private static let halfPi = 1.5707963267948966

    private static let s1 = -1.0 / 6.0
    private static let s2 = 1.0 / 120.0
    private static let s3 = -1.0 / 5040.0
    private static let s4 = 1.0 / 362880.0
    private static let s5 = -1.0 / 39916800.0
    private static let s6 = 1.0 / 6227020800.0
    private static let s7 = -1.0 / 1307674368000.0
    private static let s8 = 1.0 / 355687428096000.0

    private static let c1 = -1.0 / 2.0
    private static let c2 = 1.0 / 24.0
    private static let c3 = -1.0 / 720.0
    private static let c4 = 1.0 / 40320.0
    private static let c5 = -1.0 / 3628800.0
    private static let c6 = 1.0 / 479001600.0
    private static let c7 = -1.0 / 87178291200.0
    private static let c8 = 1.0 / 20922789888000.0

    /// sin x for |x| ≤ π/4.
    private static func kernelSin(_ x: Double) -> Double {
        let x2 = x * x
        return x + x * x2 * (s1 + x2 * (s2 + x2 * (s3 + x2 * (s4 + x2 * (s5 + x2 * (s6 + x2 * (s7 + x2 * s8)))))))
    }

    /// cos x for |x| ≤ π/4.
    private static func kernelCos(_ x: Double) -> Double {
        let x2 = x * x
        return 1.0 + x2 * (c1 + x2 * (c2 + x2 * (c3 + x2 * (c4 + x2 * (c5 + x2 * (c6 + x2 * (c7 + x2 * c8)))))))
    }

    /// The sine of `t` turns (2π `t` radians), for a finite `t`.
    static func sinTurn(_ t: Double) -> Double { sincos(t, true) }

    /// The cosine of `t` turns, for a finite `t`.
    static func cosTurn(_ t: Double) -> Double { sincos(t, false) }

    /// The sine (`.0`) and cosine (`.1`) of `num`/`den` turns, for `num` at least 0 and `den` above 0, as
    /// a radar chart's axes need them: the quarter turn counted exactly in whole numbers
    /// (`4 num / den`), how far into it as one correctly rounded division (`(4 num mod den) / den`), so a
    /// multiple of a quarter turn is exactly 0 or ±1 and equal fractions give equal results.
    static func sinCosFraction(_ num: Int, _ den: Int) -> (Double, Double) {
        if den <= 0 || num < 0 { return (0.0, 1.0) }
        let q4 = 4 * num
        let quadrant = (q4 / den) % 4
        let f = Double(q4 % den) / Double(den)
        return (fromQuarter(quadrant, f, true), fromQuarter(quadrant, f, false))
    }

    private static func sincos(_ t: Double, _ sine: Bool) -> Double {
        // The quarter turn t falls in, and how far into it (both exact: 4t is a power-of-two multiply).
        let u = t * 4.0
        let q = u.rounded(.down)
        let f = u - q
        let r = q - (q / 4.0).rounded(.down) * 4.0
        // parity: finite and below 8, checked.
        var quadrant = r.isFinite && abs(r) < 8.0 ? Int(r) : 0
        if quadrant < 0 { quadrant += 4 }
        return fromQuarter(quadrant, f, sine)
    }

    /// The sine or cosine of `quadrant` quarter turns and `f` of the next.
    private static func fromQuarter(_ quadrant: Int, _ f: Double, _ sine: Bool) -> Double {
        let s: Double
        let c: Double
        if f <= 0.5 {
            let x = f * halfPi
            s = kernelSin(x)
            c = kernelCos(x)
        } else {
            // The sine of a quarter turn less x is the cosine of x: the rest of the quarter is under an eighth.
            let x = (1.0 - f) * halfPi
            s = kernelCos(x)
            c = kernelSin(x)
        }
        switch quadrant {
        case 0: return sine ? s : c
        case 1: return sine ? c : -s
        case 2: return sine ? -s : -c
        default: return sine ? -c : s
        }
    }

    /// The tangent of `t` turns, for |`t`| ≤ 1/32 (a quarter of a piece of arc).
    static func tanTurn(_ t: Double) -> Double { sinTurn(t) / cosTurn(t) }
}
