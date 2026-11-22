package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals

// JavaScript's String() of a number. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/JsNumberTests.swift. The expected strings are V8's (Node 24); the
// port was also checked against V8 on 49,000 doubles of every kind.
class JsNumberTest {
    private val cases = listOf(
        0x0000000000000001L to "5e-324",
        0x444b1ae4d6e2ef50L to "1e+21",
        0x3e7ad7f29abcaf48L to "1e-7",
        0x3eb0c6f7a0b5ed8dL to "0.000001",
        0x3fd3333333333334L to "0.30000000000000004",
        0x41678c29d0000000L to "12345678.5",
        0x7fefffffffffffffL to "1.7976931348623157e+308",
        0x0010000000000000L to "2.2250738585072014e-308",
        0x0020000000000000L to "4.450147717014403e-308",
        0x0008000000000000L to "1.1125369292536007e-308",
        0x43b0000000000000L to "1152921504606847000",
        0x44f0000000000000L to "1.2089258196146292e+24",
        0x4415af1d78b58c40L to "100000000000000000000",
        0x3c36b082c2148b8eL to "1.23e-18",
        0xc004000000000000UL.toLong() to "-2.5",
        0x430c6bf526340004L to "1000000000000000.5",
        0x4011666666666666L to "4.35",
        0x4340000000000000L to "9007199254740992",
        0x44b52d02c7e14af6L to "1e+23",
        0x447c7e83209e90b2L to "8.41e+21",
    )

    @Test
    fun writesWhatJavaScriptWrites() {
        for ((bits, want) in cases) assertEquals(want, JsNumber.string(Double.fromBits(bits)))
        assertEquals("0", JsNumber.string(-0.0))
        assertEquals("-7", JsNumber.string(-7.0))
        assertEquals("NaN", JsNumber.string(Double.NaN))
        assertEquals("-Infinity", JsNumber.string(Double.NEGATIVE_INFINITY))
    }

    /**
     * `Number(text)`: the expected values are V8's (Node 24), null for NaN; `0x20000000000001`, past
     * 2^53, rounds to 9007199254740992 as V8 rounds it.
     */
    @Test
    fun parse() {
        val cases = listOf<Pair<String, Double?>>(
            "" to 0.0,
            " \t\n" to 0.0,
            " 2 " to 2.0,
            "\u00a02\u3000" to 2.0,
            "\ufeff-3.5" to -3.5,
            "+.5" to 0.5,
            "5." to 5.0,
            "1e400" to Double.POSITIVE_INFINITY,
            "-1e400" to Double.NEGATIVE_INFINITY,
            "1E-400" to 0.0,
            "-Infinity" to Double.NEGATIVE_INFINITY,
            "+Infinity" to Double.POSITIVE_INFINITY,
            "infinity" to null,
            "0x1F" to 31.0,
            "0X1f" to 31.0,
            "0o17" to 15.0,
            "0b101" to 5.0,
            "-0x10" to null,
            "0x" to null,
            "1_000" to null,
            "2d" to null,
            "NaN" to null,
            "1e" to null,
            "." to null,
            "+" to null,
            "0x20000000000000" to 9007199254740992.0,
            "0x20000000000001" to 9007199254740992.0,
            "first" to null,
            "00012" to 12.0,
            "12abc" to null,
            "1.0000000000000002220446049250313" to 1.0000000000000002,
        )
        for ((text, expected) in cases) assertEquals(expected, JsNumber.parse(text).let { if (it.isNaN()) null else it }, text)
    }

    /** `parseFloat` as V8 reads each text (recorded with Node 24). */
    @Test
    fun parseFloatReadsTheLongestNumberPrefix() {
        val cases = listOf(
            "12abc" to "12", "1e" to "1", "1e+" to "1", "1.5.5" to "1.5", "0x10" to "0", "abc" to "NaN", "." to "NaN",
            "-" to "NaN", "" to "NaN", "  -.5e-1x" to "-0.05", "+Infinityx" to "Infinity", "Infinity" to "Infinity",
            "-0" to "0", "1e400" to "Infinity", "1." to "1", ".5" to "0.5", "\t\n 7" to "7", " 1e-400" to "0",
            "123456789012345678901234567890" to "1.2345678901234568e+29", "0.1e1e2" to "1", "-Infinity" to "-Infinity",
            "infinity" to "NaN", "+.e1" to "NaN", "5e-324" to "5e-324",
        )
        for ((text, expected) in cases) assertEquals(expected, JsNumber.string(JsNumber.parseFloat(text)), text)
        assertEquals(true, 1.0 / JsNumber.parseFloat("-0") < 0.0)
    }
}
