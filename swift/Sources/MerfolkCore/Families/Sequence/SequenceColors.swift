// Whether a sequence diagram box's colour is one CSS reads: Mermaid's parseBoxData keeps the first word
// (or an rgb(), rgba(), hsl(), hsla() call) as the colour when `CSS.supports('color', …)` says so, and
// otherwise makes the whole line the title. Internal. Port changes line by line to SequenceColors.kt.
//
// The oracle answers CSS.supports with jsdom's CSS parser; this follows what it accepts for the forms
// parseBoxData can hand over: a word (`\w*`: a colour name, a system colour, `transparent`,
// `currentcolor` and the CSS-wide keywords) and the four functions, with comma or space syntax.

enum SequenceColors {
    /// True when CSS reads `value` (UTF-16 units) as a colour (see the file comment).
    static func isCssColor(_ value: [UInt16]) -> Bool {
        if value.isEmpty { return false }
        var lower: [UInt16] = []
        lower.reserveCapacity(value.count)
        for c in value { lower.append(c >= ch("A") && c <= ch("Z") ? c + 32 : c) }
        if names.contains(lower) { return true }
        guard let open = value.firstIndex(of: ch("(")) else { return false }
        if value.last != ch(")") { return false }
        let fn = utf16String(value[0..<open])
        let args = Array(value[(open + 1)..<(value.count - 1)])
        switch fn {
        case "rgb", "rgba": return rgbArgs(args)
        case "hsl", "hsla": return hslArgs(args)
        default: return false
        }
    }

    private static let number = 1
    private static let percent = 2
    private static let angle = 3
    private static let none = 4

    /// The kinds of the arguments, split at commas (legacy syntax) or spaces and one `/` (modern), or nil.
    private struct Args {
        let kinds: [Int]
        let commas: Bool
        let slash: Int
    }

    private static func split(_ args: [UInt16]) -> Args? {
        var parts: [[UInt16]] = []
        var commas = false
        var slash = -1
        if args.contains(ch(",")) {
            commas = true
            var current: [UInt16] = []
            for c in args {
                if c == ch(",") {
                    parts.append(trimCss(current))
                    current = []
                } else {
                    current.append(c)
                }
            }
            parts.append(trimCss(current))
            if args.contains(ch("/")) { return nil }
        } else {
            var i = 0
            let n = args.count
            while i < n {
                while i < n && isCssSpace(args[i]) { i += 1 }
                if i >= n { break }
                if args[i] == ch("/") {
                    if slash >= 0 { return nil }
                    slash = parts.count
                    i += 1
                    continue
                }
                let s = i
                while i < n && !isCssSpace(args[i]) && args[i] != ch("/") { i += 1 }
                parts.append(Array(args[s..<i]))
            }
        }
        var kinds: [Int] = []
        for p in parts {
            let kind = kindOf(p)
            if kind == 0 { return nil }
            kinds.append(kind)
        }
        return Args(kinds: kinds, commas: commas, slash: slash)
    }

    private static func rgbArgs(_ args: [UInt16]) -> Bool {
        guard let a = split(args) else { return false }
        let k = a.kinds
        if a.commas {
            if k.count != 3 && k.count != 4 { return false }
            let first = k[0]
            if first != number && first != percent { return false }
            if k[1] != first || k[2] != first { return false }
            return k.count == 3 || k[3] == number || k[3] == percent
        }
        if a.slash < 0 {
            if k.count != 3 { return false }
        } else if a.slash != 3 || k.count != 4 {
            return false
        }
        for x in k where x != number && x != percent && x != none { return false }
        return true
    }

    private static func hslArgs(_ args: [UInt16]) -> Bool {
        guard let a = split(args) else { return false }
        let k = a.kinds
        if a.commas {
            if k.count != 3 && k.count != 4 { return false }
            if k[0] != number && k[0] != angle { return false }
            if k[1] != percent || k[2] != percent { return false }
            return k.count == 3 || k[3] == number || k[3] == percent
        }
        if a.slash < 0 {
            if k.count != 3 { return false }
        } else if a.slash != 3 || k.count != 4 {
            return false
        }
        if k[0] != number && k[0] != angle && k[0] != none { return false }
        for i in 1..<k.count where k[i] != number && k[i] != percent && k[i] != none { return false }
        return true
    }

    /// A number, a percentage, an angle or `none`; 0 for anything else.
    private static func kindOf(_ s: [UInt16]) -> Int {
        if s.isEmpty { return 0 }
        var lower: [UInt16] = []
        for c in s { lower.append(c >= ch("A") && c <= ch("Z") ? c + 32 : c) }
        if lower == Array("none".utf16) { return none }
        let end = numberEnd(s)
        if end <= 0 { return 0 }
        if end == s.count { return number }
        let unit = utf16String(lower[end...])
        if unit == "%" { return percent }
        if unit == "deg" || unit == "grad" || unit == "rad" || unit == "turn" { return angle }
        return 0
    }

    // [+-]?(digits(.digits*)?|.digits)([eE][+-]?digits)?
    private static func numberEnd(_ s: [UInt16]) -> Int {
        var i = 0
        func digit(_ k: Int) -> Bool { k < s.count && s[k] >= ch("0") && s[k] <= ch("9") }
        if i < s.count && (s[i] == ch("+") || s[i] == ch("-")) { i += 1 }
        let start = i
        while digit(i) { i += 1 }
        let intDigits = i - start
        var fracDigits = 0
        if i < s.count && s[i] == ch(".") {
            i += 1
            let f = i
            while digit(i) { i += 1 }
            fracDigits = i - f
        }
        if intDigits == 0 && fracDigits == 0 { return -1 }
        if i < s.count && (s[i] == ch("e") || s[i] == ch("E")) {
            var j = i + 1
            if j < s.count && (s[j] == ch("+") || s[j] == ch("-")) { j += 1 }
            let d = j
            while digit(j) { j += 1 }
            if j == d { return -1 }
            i = j
        }
        return i
    }

    private static func isCssSpace(_ c: UInt16) -> Bool { c == ch(" ") || c == ch("\t") || c == ch("\n") || c == 0x0C || c == ch("\r") }

    private static func trimCss(_ s: [UInt16]) -> [UInt16] {
        var a = 0
        var b = s.count
        while a < b && isCssSpace(s[a]) { a += 1 }
        while b > a && isCssSpace(s[b - 1]) { b -= 1 }
        return Array(s[a..<b])
    }

    /// CSS colour names, system colours, `transparent`, `currentcolor` and the CSS-wide keywords, lower case.
    private static let names: Set<[UInt16]> = Set([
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
    ].map { Array($0.utf16) })
}
