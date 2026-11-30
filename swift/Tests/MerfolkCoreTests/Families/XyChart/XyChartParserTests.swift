import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/xychart/XyChartParserTest.kt.
// The XY chart database's axes as statements replace them.
struct XyChartParserTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func model(_ source: String) throws -> XyChartModel {
        guard let parsed = Merfolk().parse(source).model, let model = XyChartFamily.model(parsed) else { throw Failure(description: "no model") }
        return model
    }

    /// An axis as `kind title [categories] min..max`, numbers as Kotlin writes them.
    private func axis(_ a: XyChartAxis) -> String {
        "\(a.kind == XyChartAxisKind.band ? "BAND" : "LINEAR") \(a.title) [\(a.categories.joined(separator: ", "))] \(number(a.min))..\(number(a.max))"
    }

    private func number(_ d: Double) -> String { d == Double.infinity ? "Infinity" : d == -Double.infinity ? "-Infinity" : "\(d)" }

    /// A series' `x=value` pairs.
    private func data(_ p: XyChartPlot) -> String { p.data.map { "\($0.x)=\($0.value.map(number) ?? "null")" }.joined(separator: " ") }

    private func plot(_ m: XyChartModel, _ i: Int) throws -> XyChartPlot {
        guard i < m.plots.count else { throw Failure(description: "no plot \(i)") }
        return m.plots[i]
    }

    @Test func bandAxisAfterARangeKeepsNoNumbers() throws {
        let m = try model("xychart-beta\n  x-axis \"X\" 0 --> 10\n  x-axis [a, b]\n  bar [1, 2, 3]\n")
        #expect(axis(m.xAxis) == "BAND  [a, b] 0.0..0.0")
        #expect(axis(m.yAxis) == "LINEAR  [] 1.0..2.0")
        #expect(data(try plot(m, 0)) == "a=1.0 b=2.0")
    }

    @Test func rangeAfterABandAxisKeepsNoCategories() throws {
        let m = try model("xychart-beta\n  x-axis [a]\n  x-axis 0 --> 4\n  line [1, 2, 3]\n")
        #expect(axis(m.xAxis) == "LINEAR  [] 0.0..4.0")
        #expect(data(try plot(m, 0)) == "0=1.0 2=2.0 4=3.0")
    }

    @Test func yAxisRangeAfterASeriesStopsTheSeriesGrowingIt() throws {
        let m = try model("xychart-beta\n  bar [1, 5]\n  y-axis \"Y\" 0 --> 3\n  line [9, -2]\n  y-axis \"Z\"\n")
        #expect(axis(m.xAxis) == "LINEAR  [] 1.0..2.0")
        #expect(axis(m.yAxis) == "LINEAR Z [] 0.0..3.0")
        #expect(data(try plot(m, 1)) == "1=9.0 2=-2.0")
    }

    @Test func seriesGrowTheYAxisUntilARangeIsWritten() throws {
        #expect(axis(try model("xychart-beta\n  x-axis [a]\n").yAxis) == "LINEAR  [] Infinity..-Infinity")
        #expect(axis(try model("xychart-beta\n  bar [1, 5]\n  line [9, -2]\n").yAxis) == "LINEAR  [] -2.0..9.0")
    }
}
