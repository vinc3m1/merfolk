import MerfolkCore

// `merfolk check`: Merfolk.validate from a shell, for a server gate, a CI step or an MCP tool
// (docs/design/2026-11-29-validation.md, "The command line"). Both command lines print the same bytes
// for the same input, which conformance/cli/ checks. Port changes line by line to
// kotlin/merfolk-cli/src/main/kotlin/com/makeramen/merfolk/cli/Check.kt.
//
// No Foundation here: the executable (swift/CLI/MerfolkCLI/main.swift) reads the files and writes the
// output; this is the rest, which the tests run without a process.

/// What `merfolk check` reads, so the tests can run it without a process.
public struct CheckInput {
    /// Standard input, read to its end.
    public let stdin: () -> [UInt8]
    /// The bytes of the file at a path as given, or nil when it cannot be read.
    public let file: (String) -> [UInt8]?

    public init(stdin: @escaping () -> [UInt8], file: @escaping (String) -> [UInt8]?) {
        self.stdin = stdin
        self.file = file
    }
}

/// What one run printed, and its exit status.
public struct CheckOutput {
    public let exit: Int32
    public let stdout: String
    public let stderr: String
}

public enum Check {
    /// Every input draws.
    public static let draws: Int32 = 0

    /// Some input draws with warnings.
    public static let drawsWithWarnings: Int32 = 1

    /// Some input fails (or, with `--strict`, Mermaid rejects it or merfolk cannot tell).
    public static let fails: Int32 = 2

    /// A usage error (sysexits' `EX_USAGE`).
    public static let usageError: Int32 = 64

    /// An input that cannot be read or is not UTF-8 text (sysexits' `EX_NOINPUT`): no verdict on a diagram.
    public static let noInput: Int32 = 66

    public static let usage: String =
        "usage: merfolk check [--json] [--strict] [file ...]\n"
        + "\n"
        + "Checks Mermaid diagrams the way merfolk draws them on a phone. Reads each file, or\n"
        + "standard input when there is none or the file is '-', as UTF-8 text.\n"
        + "\n"
        + "  --json     one line of JSON per input: the file, the verdict and the diagnostics\n"
        + "             in the Language Server Protocol's shape\n"
        + "  --strict   also fail a source Mermaid " + Merfolk.mermaidVersion + " rejects, or one merfolk cannot\n"
        + "             check against it\n"
        + "  --help     this text\n"
        + "\n"
        + "Exit status, the worst over the inputs: 0 every input draws; 1 some input draws\n"
        + "with warnings; 2 some input fails (with --strict, also when Mermaid rejects it or\n"
        + "merfolk cannot tell); 64 a usage error; 66 an input that cannot be read or is not\n"
        + "UTF-8 text.\n"

    /// Runs `merfolk` with `args` (the first is the command, `check`).
    public static func run(_ args: [String], _ input: CheckInput) -> CheckOutput {
        if args.isEmpty { return usageError("no command given") }
        let command = args[0]
        if command == "--help" || command == "-h" || command == "help" { return CheckOutput(exit: 0, stdout: usage, stderr: "") }
        if command != "check" { return usageError("unknown command '\(command)'") }
        var json = false
        var strict = false
        var options = true
        var files: [String] = []
        for a in args.dropFirst() {
            if options && a == "--" {
                options = false
            } else if options && (a == "--help" || a == "-h") {
                return CheckOutput(exit: 0, stdout: usage, stderr: "")
            } else if options && a == "--json" {
                json = true
            } else if options && a == "--strict" {
                strict = true
            } else if options && a.utf16.count > 1 && a.utf16.first == 0x2D {
                return usageError("unknown option '\(a)'")
            } else {
                files.append(a)
            }
        }
        if files.isEmpty { files.append("-") }
        var out = ""
        var err = ""
        let merfolk = Merfolk()
        var exit = draws
        var first = true
        for f in files {
            let name = f == "-" ? "<stdin>" : f
            let bytes = f == "-" ? input.stdin() : input.file(f)
            let text = bytes.flatMap(utf8)
            guard let text else {
                err += "merfolk: " + name + (bytes == nil ? ": cannot be read\n" : ": is not UTF-8 text\n")
                if noInput > exit { exit = noInput }
                continue
            }
            let v = merfolk.validate(text)
            var status: Int32
            switch v.verdict {
            case .draws: status = draws
            case .drawsWithWarnings: status = drawsWithWarnings
            case .fails: status = fails
            }
            if strict && !v.mermaidAccepts { status = fails }
            if status > exit { exit = status }
            if json {
                // The validation's JSON with the file as its first key.
                let body = Array(v.toJson().utf16)
                var line: [UInt16] = Array("{\"file\":".utf16)
                quote(name, &line)
                line.append(0x2C)
                line.append(contentsOf: body[1...])
                line.append(0x0A)
                out += String(decoding: line, as: UTF16.self)
            } else {
                if !first { out += "\n" }
                out += name + ": " + v.toPromptText()
            }
            first = false
        }
        return CheckOutput(exit: exit, stdout: out, stderr: err)
    }

    private static func usageError(_ problem: String) -> CheckOutput {
        CheckOutput(exit: usageError, stdout: "", stderr: "merfolk: \(problem)\n\n\(usage)")
    }

    /// `bytes` as UTF-8 text (a byte order mark kept as U+FEFF), or nil when they are not UTF-8.
    private static func utf8(_ bytes: [UInt8]) -> String? {
        var codec = UTF8()
        var iterator = bytes.makeIterator()
        var scalars = String.UnicodeScalarView()
        while true {
            switch codec.decode(&iterator) {
            case .scalarValue(let s): scalars.append(s)
            case .emptyInput: return String(scalars)
            case .error: return nil
            }
        }
    }

    private static let hex = Array("0123456789abcdef".utf16)

    /// `s` as a JSON string, with the core's rules (ValidationForms.quote).
    private static func quote(_ s: String, _ out: inout [UInt16]) {
        out.append(0x22)
        let u = Array(s.utf16)
        var i = 0
        while i < u.count {
            let c = u[i]
            switch c {
            case 0x22: out.append(contentsOf: "\\\"".utf16)
            case 0x5C: out.append(contentsOf: "\\\\".utf16)
            case 0x08: out.append(contentsOf: "\\b".utf16)
            case 0x0C: out.append(contentsOf: "\\f".utf16)
            case 0x0A: out.append(contentsOf: "\\n".utf16)
            case 0x0D: out.append(contentsOf: "\\r".utf16)
            case 0x09: out.append(contentsOf: "\\t".utf16)
            default:
                if c < 0x20 || c == 0x2028 || c == 0x2029 {
                    out.append(contentsOf: "\\u".utf16)
                    let n = Int(c)
                    out.append(hex[(n >> 12) & 15])
                    out.append(hex[(n >> 8) & 15])
                    out.append(hex[(n >> 4) & 15])
                    out.append(hex[n & 15])
                } else if UTF16.isLeadSurrogate(c) && i + 1 < u.count && UTF16.isTrailSurrogate(u[i + 1]) {
                    out.append(c)
                    out.append(u[i + 1])
                    i += 1
                } else if UTF16.isLeadSurrogate(c) || UTF16.isTrailSurrogate(c) {
                    out.append(0xFFFD)
                } else {
                    out.append(c)
                }
            }
            i += 1
        }
        out.append(0x22)
    }
}
