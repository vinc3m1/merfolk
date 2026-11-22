import Testing
@testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../JsNumberTest.kt.
// JavaScript's String() of a number. The expected strings are V8's (Node 24); the port was also
// checked against V8 on 49,000 doubles of every kind.
struct JsNumberTests {
    private let cases: [(UInt64, String)] = [
        (0x0000000000000001, "5e-324"),
        (0x444b1ae4d6e2ef50, "1e+21"),
        (0x3e7ad7f29abcaf48, "1e-7"),
        (0x3eb0c6f7a0b5ed8d, "0.000001"),
        (0x3fd3333333333334, "0.30000000000000004"),
        (0x41678c29d0000000, "12345678.5"),
        (0x7fefffffffffffff, "1.7976931348623157e+308"),
        (0x0010000000000000, "2.2250738585072014e-308"),
        (0x0020000000000000, "4.450147717014403e-308"),
        (0x0008000000000000, "1.1125369292536007e-308"),
        (0x43b0000000000000, "1152921504606847000"),
        (0x44f0000000000000, "1.2089258196146292e+24"),
        (0x4415af1d78b58c40, "100000000000000000000"),
        (0x3c36b082c2148b8e, "1.23e-18"),
        (0xc004000000000000, "-2.5"),
        (0x430c6bf526340004, "1000000000000000.5"),
        (0x4011666666666666, "4.35"),
        (0x4340000000000000, "9007199254740992"),
        (0x44b52d02c7e14af6, "1e+23"),
        (0x447c7e83209e90b2, "8.41e+21"),
    ]

    @Test func writesWhatJavaScriptWrites() {
        for (bits, want) in cases { #expect(JsNumber.string(Double(bitPattern: bits)) == want) }
        #expect(JsNumber.string(-0.0) == "0")
        #expect(JsNumber.string(-7.0) == "-7")
        #expect(JsNumber.string(Double.nan) == "NaN")
        #expect(JsNumber.string(-Double.infinity) == "-Infinity")
    }

    /// `Number(text)`: the expected values are V8's (Node 24), nil for NaN; `0x20000000000001`, past 2^53,
    /// rounds to 9007199254740992 as V8 rounds it.
    @Test func parse() {
        let cases: [(String, Double?)] = [
            ("", 0.0),
            (" \t\n", 0.0),
            (" 2 ", 2.0),
            ("\u{00a0}2\u{3000}", 2.0),
            ("\u{feff}-3.5", -3.5),
            ("+.5", 0.5),
            ("5.", 5.0),
            ("1e400", Double.infinity),
            ("-1e400", -Double.infinity),
            ("1E-400", 0.0),
            ("-Infinity", -Double.infinity),
            ("+Infinity", Double.infinity),
            ("infinity", nil),
            ("0x1F", 31.0),
            ("0X1f", 31.0),
            ("0o17", 15.0),
            ("0b101", 5.0),
            ("-0x10", nil),
            ("0x", nil),
            ("1_000", nil),
            ("2d", nil),
            ("NaN", nil),
            ("1e", nil),
            (".", nil),
            ("+", nil),
            ("0x20000000000000", 9007199254740992.0),
            ("0x20000000000001", 9007199254740992.0),
            ("first", nil),
            ("00012", 12.0),
            ("12abc", nil),
            ("1.0000000000000002220446049250313", 1.0000000000000002),
        ]
        for (text, expected) in cases {
            let d = JsNumber.parse(text)
            #expect((d.isNaN ? nil : d) == expected, "\(text)")
        }
    }

    /// `parseFloat` as V8 reads each text (recorded with Node 24).
    @Test func parseFloatReadsTheLongestNumberPrefix() {
        let cases: [(String, String)] = [
            ("12abc", "12"), ("1e", "1"), ("1e+", "1"), ("1.5.5", "1.5"), ("0x10", "0"), ("abc", "NaN"), (".", "NaN"),
            ("-", "NaN"), ("", "NaN"), ("  -.5e-1x", "-0.05"), ("+Infinityx", "Infinity"), ("Infinity", "Infinity"),
            ("-0", "0"), ("1e400", "Infinity"), ("1.", "1"), (".5", "0.5"), ("\t\n 7", "7"), (" 1e-400", "0"),
            ("123456789012345678901234567890", "1.2345678901234568e+29"), ("0.1e1e2", "1"), ("-Infinity", "-Infinity"),
            ("infinity", "NaN"), ("+.e1", "NaN"), ("5e-324", "5e-324"),
        ]
        for (text, expected) in cases { #expect(JsNumber.string(JsNumber.parseFloat(text)) == expected, "\(text)") }
        #expect(1.0 / JsNumber.parseFloat("-0") < 0.0)
    }
}
