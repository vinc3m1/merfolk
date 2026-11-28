// The XY chart's scales: d3's tick, linear and band arithmetic. Internal. Port changes line by line to
// XyChartScale.kt. Arithmetic, floor and the correctly rounded decimal parse only
// (tools/check-float-ops.sh).
//
// Mermaid 12.2.0's axes (diagrams/xychart/chartBuilder/components/axis/) use d3's scaleLinear and
// scaleBand; these are their sums as d3-scale 4.0.3 and d3-array 3.2.5 compute them (ISC, Copyright
// 2010-2023 Mike Bostock; see THIRD_PARTY_NOTICES.md): `ticks(start, stop, 10)` (tickSpec), the
// linear scale's `bimap` (`r0 * (1 - t) + r1 * t`, with the ends swapped for a descending domain) and
// the band scale's `rescale` with `paddingInner(1)`, `paddingOuter(0)` and `align(0.5)`.
//
// d3's tickSpec takes the floor of the step's base-10 logarithm, which no IEEE operation gives exactly. merfolk
// takes the largest power of ten, as JavaScript parses `1e<k>`, that is not above the step: the same
// power but for a step within a few units in the last place below a power of ten, where V8's
// logarithm rounds up. There d3's power is one more and its `error` (`step / 10^power`) just under 1
// instead of just under 10, so the factor is 1 instead of 10 and the increment `10^power * factor`
// the same number: below 10^22 both products are exact, so the ticks are the same. V8's power of ten
// is the correctly rounded 10^k for every k, as the parse is.

enum XyChartScale {
    private static let e10 = (50.0).squareRoot()
    private static let e5 = (10.0).squareRoot()
    private static let e2 = (2.0).squareRoot()

    /// 10^k for k from -324 to 309, as JavaScript parses `1e<k>`: 0 at the bottom, Infinity at the top.
    private static let powers: [Double] = (0..<634).map { Double("1e" + String($0 - 324)) ?? 0.0 }

    /// JavaScript's 10 to the power `k`: the correctly rounded 10^k (0 below the smallest subnormal, Infinity above the largest double).
    static func powerOfTen(_ k: Int) -> Double { k < -324 ? 0.0 : k > 309 ? Double.infinity : powers[k + 324] }

    /// The floor of `x`'s base-10 logarithm as V8 computes it, for a finite `x` above 0, as described above.
    static func decade(_ x: Double) -> Int {
        var lo = -324
        var hi = 309
        // The largest k with 10^k <= x: 10^-324 is 0 and 10^309 is Infinity, so the answer is inside.
        while hi - lo > 1 {
            let mid = (lo + hi) / 2
            if powerOfTen(mid) <= x { lo = mid } else { hi = mid }
        }
        return lo
    }

    /// JavaScript's rounding to a whole number: the nearest integer, a half rounded up.
    static func jsRound(_ x: Double) -> Double {
        let r = x.rounded(.down)
        return x - r >= 0.5 ? r + 1.0 : r
    }

    /// d3's `ticks(start, stop, count)`: the tick values, in the domain's order. Empty for a domain that is not finite.
    static func ticks(_ start: Double, _ stop: Double, _ count: Double) -> [Double] {
        if !(count > 0.0) { return [] }
        if start == stop { return [start] }
        if start.isNaN || stop.isNaN || start.isInfinite || stop.isInfinite { return [] }
        let reverse = stop < start
        guard let spec = reverse ? tickSpec(stop, start, count) : tickSpec(start, stop, count) else { return [] }
        let i1 = spec.0
        let i2 = spec.1
        let inc = spec.2
        if !(i2 >= i1) { return [] }
        let span = i2 - i1 + 1.0
        if !(span <= Double(maxTicks)) { return [] }
        // parity: span is from 1 to maxTicks, checked above.
        let n = Int(span)
        var out: [Double] = []
        out.reserveCapacity(n)
        for i in 0..<n {
            let k = Double(i)
            if reverse {
                out.append(inc < 0.0 ? (i2 - k) / -inc : (i2 - k) * inc)
            } else {
                out.append(inc < 0.0 ? (i1 + k) / -inc : (i1 + k) * inc)
            }
        }
        return out
    }

    /// d3's tickSpec: i1, i2 and the increment (negative: its inverse). Nil where it is not finite.
    private static func tickSpec(_ start: Double, _ stop: Double, _ count: Double) -> (Double, Double, Double)? {
        var c = count
        while true {
            let step = (stop - start) / (c > 0.0 ? c : 0.0)
            if !(step > 0.0) || step.isInfinite { return nil }
            let power = decade(step)
            let error = step / powerOfTen(power)
            let factor = error >= e10 ? 10.0 : error >= e5 ? 5.0 : error >= e2 ? 2.0 : 1.0
            var i1: Double
            var i2: Double
            var inc: Double
            if power < 0 {
                inc = powerOfTen(-power) / factor
                i1 = jsRound(start * inc)
                i2 = jsRound(stop * inc)
                if i1 / inc < start { i1 += 1.0 }
                if i2 / inc > stop { i2 -= 1.0 }
                inc = -inc
            } else {
                inc = powerOfTen(power) * factor
                i1 = jsRound(start / inc)
                i2 = jsRound(stop / inc)
                if i1 * inc < start { i1 += 1.0 }
                if i2 * inc > stop { i2 -= 1.0 }
            }
            if i2 < i1 && 0.5 <= c && c < 2.0 {
                c *= 2.0
                continue
            }
            return (i1, i2, inc)
        }
    }

    /// d3's scaleLinear with domain [`d0`, `d1`] and range [`r0`, `r1`] at `x` (bimap with
    /// interpolateNumber): nil for a NaN `x`, as d3 gives `unknown`.
    static func linear(_ d0: Double, _ d1: Double, _ r0: Double, _ r1: Double, _ x: Double) -> Double? {
        if x.isNaN { return nil }
        let a: Double
        let b: Double
        let ra: Double
        let rb: Double
        if d1 < d0 {
            a = d1
            b = d0
            ra = r1
            rb = r0
        } else {
            a = d0
            b = d1
            ra = r0
            rb = r1
        }
        let span = b - a
        let t = span.isNaN ? Double.nan : span != 0.0 ? (x - a) / span : 0.5
        return ra * (1.0 - t) + rb * t
    }

    /// d3's scaleBand over `domain` (each value once, in first-seen order) and range [`r0`, `r1`] with
    /// paddingInner 1, paddingOuter 0 and align 0.5: each value's position, by its UTF-16 units.
    static func band(_ domain: [String], _ r0: Double, _ r1: Double) -> [[UInt16]: Double] {
        var index: [[UInt16]: Int] = [:]
        var order: [[UInt16]] = []
        for v in domain {
            let u = Array(v.utf16)
            if index[u] == nil {
                index[u] = order.count
                order.append(u)
            }
        }
        let n = Double(order.count)
        let reverse = r1 < r0
        var start = reverse ? r1 : r0
        let stop = reverse ? r0 : r1
        let step = (stop - start) / (n - 1.0 > 1.0 ? n - 1.0 : 1.0)
        start += (stop - start - step * (n - 1.0)) * 0.5
        var out: [[UInt16]: Double] = [:]
        let count = order.count
        for (i, value) in order.enumerated() {
            let k = reverse ? count - 1 - i : i
            out[value] = start + step * Double(k)
        }
        return out
    }

    /// More ticks than d3 ever makes for a count of 10; a domain that would give more has none.
    private static let maxTicks = 1000
}
