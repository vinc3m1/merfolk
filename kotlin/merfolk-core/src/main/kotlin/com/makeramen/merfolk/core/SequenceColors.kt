package com.makeramen.merfolk.core

// Whether a sequence diagram box's colour is one CSS reads: Mermaid's parseBoxData keeps the first word
// (or an rgb(), rgba(), hsl(), hsla() call) as the colour when `CSS.supports('color', …)` says so, and
// otherwise makes the whole line the title. Internal. Port changes line by line to SequenceColors.swift.
//
// The oracle answers CSS.supports with jsdom's CSS parser; this follows what it accepts for the forms
// parseBoxData can hand over: a word (`\w*`: a colour name, a system colour, `transparent`,
// `currentcolor` and the CSS-wide keywords) and the four functions, with comma or space syntax.

internal object SequenceColors {
    /** True when CSS reads [value] as a colour (see the file comment). */
    fun isCssColor(value: String): Boolean {
        if (value.isEmpty()) return false
        val lower = value.lowercase()
        if (lower in NAMES) return true
        val open = value.indexOf('(')
        if (open < 0 || !value.endsWith(")")) return false
        val fn = value.substring(0, open)
        val args = value.substring(open + 1, value.length - 1)
        return when (fn) {
            "rgb", "rgba" -> rgbArgs(args)
            "hsl", "hsla" -> hslArgs(args)
            else -> false
        }
    }

    private const val NUMBER = 1
    private const val PERCENT = 2
    private const val ANGLE = 3
    private const val NONE = 4

    /** The kinds of the arguments, split at commas (legacy syntax) or spaces and one `/` (modern), or null. */
    private class Args(val kinds: IntArray, val commas: Boolean, val slash: Int)

    private fun split(args: String): Args? {
        val parts = ArrayList<String>()
        var commas = false
        var slash = -1
        if (args.indexOf(',') >= 0) {
            commas = true
            for (p in args.split(',')) parts.add(trimCss(p))
            if (args.indexOf('/') >= 0) return null
        } else {
            var i = 0
            val n = args.length
            while (i < n) {
                while (i < n && isCssSpace(args[i])) i++
                if (i >= n) break
                if (args[i] == '/') {
                    if (slash >= 0) return null
                    slash = parts.size
                    i++
                    continue
                }
                val s = i
                while (i < n && !isCssSpace(args[i]) && args[i] != '/') i++
                parts.add(args.substring(s, i))
            }
        }
        val kinds = IntArray(parts.size)
        for (k in parts.indices) {
            val kind = kindOf(parts[k])
            if (kind == 0) return null
            kinds[k] = kind
        }
        return Args(kinds, commas, slash)
    }

    private fun rgbArgs(args: String): Boolean {
        val a = split(args) ?: return false
        val k = a.kinds
        if (a.commas) {
            if (k.size != 3 && k.size != 4) return false
            val first = k[0]
            if (first != NUMBER && first != PERCENT) return false
            if (k[1] != first || k[2] != first) return false
            return k.size == 3 || k[3] == NUMBER || k[3] == PERCENT
        }
        if (a.slash < 0) {
            if (k.size != 3) return false
        } else if (a.slash != 3 || k.size != 4) {
            return false
        }
        for (x in k) {
            if (x != NUMBER && x != PERCENT && x != NONE) return false
        }
        return true
    }

    private fun hslArgs(args: String): Boolean {
        val a = split(args) ?: return false
        val k = a.kinds
        if (a.commas) {
            if (k.size != 3 && k.size != 4) return false
            if (k[0] != NUMBER && k[0] != ANGLE) return false
            if (k[1] != PERCENT || k[2] != PERCENT) return false
            return k.size == 3 || k[3] == NUMBER || k[3] == PERCENT
        }
        if (a.slash < 0) {
            if (k.size != 3) return false
        } else if (a.slash != 3 || k.size != 4) {
            return false
        }
        if (k[0] != NUMBER && k[0] != ANGLE && k[0] != NONE) return false
        for (i in 1 until k.size) {
            if (k[i] != NUMBER && k[i] != PERCENT && k[i] != NONE) return false
        }
        return true
    }

    /** A number, a percentage, an angle or `none`; 0 for anything else. */
    private fun kindOf(s: String): Int {
        if (s.isEmpty()) return 0
        if (s.equals("none", ignoreCase = true)) return NONE
        val end = numberEnd(s)
        if (end <= 0) return 0
        if (end == s.length) return NUMBER
        val unit = s.substring(end).lowercase()
        if (unit == "%") return PERCENT
        if (unit == "deg" || unit == "grad" || unit == "rad" || unit == "turn") return ANGLE
        return 0
    }

    // [+-]?(digits(.digits*)?|.digits)([eE][+-]?digits)?
    private fun numberEnd(s: String): Int {
        var i = 0
        if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
        val start = i
        while (i < s.length && s[i] in '0'..'9') i++
        val intDigits = i - start
        var fracDigits = 0
        if (i < s.length && s[i] == '.') {
            i++
            val f = i
            while (i < s.length && s[i] in '0'..'9') i++
            fracDigits = i - f
        }
        if (intDigits == 0 && fracDigits == 0) return -1
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            var j = i + 1
            if (j < s.length && (s[j] == '+' || s[j] == '-')) j++
            val d = j
            while (j < s.length && s[j] in '0'..'9') j++
            if (j == d) return -1
            i = j
        }
        return i
    }

    private fun isCssSpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\u000C' || c == '\r'

    private fun trimCss(s: String): String {
        var a = 0
        var b = s.length
        while (a < b && isCssSpace(s[a])) a++
        while (b > a && isCssSpace(s[b - 1])) b--
        return s.substring(a, b)
    }

    /** CSS colour names, system colours, `transparent`, `currentcolor` and the CSS-wide keywords, lower case. */
    private val NAMES: Set<String> = hashSetOf(
        "aliceblue", "antiquewhite", "aqua", "aquamarine", "azure", "beige", "bisque", "black", "blanchedalmond", "blue",
        "blueviolet", "brown", "burlywood", "cadetblue", "chartreuse", "chocolate", "coral", "cornflowerblue", "cornsilk",
        "crimson", "cyan", "darkblue", "darkcyan", "darkgoldenrod", "darkgray", "darkgreen", "darkgrey", "darkkhaki",
        "darkmagenta", "darkolivegreen", "darkorange", "darkorchid", "darkred", "darksalmon", "darkseagreen",
        "darkslateblue", "darkslategray", "darkslategrey", "darkturquoise", "darkviolet", "deeppink", "deepskyblue",
        "dimgray", "dimgrey", "dodgerblue", "firebrick", "floralwhite", "forestgreen", "fuchsia", "gainsboro",
        "ghostwhite", "gold", "goldenrod", "gray", "green", "greenyellow", "grey", "honeydew", "hotpink", "indianred",
        "indigo", "ivory", "khaki", "lavender", "lavenderblush", "lawngreen", "lemonchiffon", "lightblue", "lightcoral",
        "lightcyan", "lightgoldenrodyellow", "lightgray", "lightgreen", "lightgrey", "lightpink", "lightsalmon",
        "lightseagreen", "lightskyblue", "lightslategray", "lightslategrey", "lightsteelblue", "lightyellow", "lime",
        "limegreen", "linen", "magenta", "maroon", "mediumaquamarine", "mediumblue", "mediumorchid", "mediumpurple",
        "mediumseagreen", "mediumslateblue", "mediumspringgreen", "mediumturquoise", "mediumvioletred", "midnightblue",
        "mintcream", "mistyrose", "moccasin", "navajowhite", "navy", "oldlace", "olive", "olivedrab", "orange",
        "orangered", "orchid", "palegoldenrod", "palegreen", "paleturquoise", "palevioletred", "papayawhip", "peachpuff",
        "peru", "pink", "plum", "powderblue", "purple", "rebeccapurple", "red", "rosybrown", "royalblue", "saddlebrown",
        "salmon", "sandybrown", "seagreen", "seashell", "sienna", "silver", "skyblue", "slateblue", "slategray",
        "slategrey", "snow", "springgreen", "steelblue", "tan", "teal", "thistle", "tomato", "turquoise", "violet",
        "wheat", "white", "whitesmoke", "yellow", "yellowgreen",
        "transparent", "currentcolor", "inherit", "initial", "unset", "revert",
        "accentcolor", "accentcolortext", "activetext", "buttonborder", "buttonface", "buttontext", "canvas",
        "canvastext", "field", "fieldtext", "graytext", "highlight", "highlighttext", "linktext", "mark", "marktext",
        "selecteditem", "selecteditemtext", "visitedtext", "activeborder", "activecaption", "appworkspace", "background",
        "buttonhighlight", "buttonshadow", "captiontext", "inactiveborder", "inactivecaption", "inactivecaptiontext",
        "infobackground", "infotext", "menu", "menutext", "scrollbar", "threeddarkshadow", "threedface",
        "threedhighlight", "threedlightshadow", "threedshadow", "window", "windowframe", "windowtext",
    )
}
