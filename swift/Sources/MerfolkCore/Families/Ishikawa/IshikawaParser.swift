// The Ishikawa diagram's parser: internal. Port changes line by line to IshikawaParser.kt. Its
// tokens are IshikawaLexer's (IshikawaLexer.swift).
//
// After Mermaid 12.2.0's ishikawa.jison (diagrams/ishikawa/parser/) and IshikawaDB (ishikawaDb.ts),
// MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md. merfolk's
// changes: merfolk's diagnostics, statement spans, limits and lenient mode.
//
// The grammar:
//
//   start     : ishikawa | spaceLines ishikawa
//   spaceLines: SPACELINE | spaceLines SPACELINE | spaceLines NL
//   ishikawa  : ISHIKAWA document | ISHIKAWA NL document
//   stop      : NL | EOF | SPACELINE | stop NL | stop EOF
//   document  : document statement stop | statement stop
//   statement : SPACELIST TEXT | TEXT | SPACELINE | SPACELIST
//
// so a diagram needs one statement after its header (`ishikawa` alone, with no line break after it,
// is rejected; `ishikawa` and a line break is an empty diagram), and a blank line or a comment as a
// statement needs a stop after it: a blank line right after the header, before an indented line, is
// rejected. `SPACELIST TEXT` and `TEXT` add a node with the indentation's length (0 for none) and the
// text trimmed, as IshikawaDB.addNode does.

/// Parses an Ishikawa diagram as Mermaid's grammar does and applies each line as IshikawaDB.addNode
/// does: the first line is the effect, whatever its indentation; the first cause's indentation is the
/// base, so a cause's level is its indentation less the base, plus 1, and at least 1; a cause hangs
/// from the last node before it with a smaller level, or from the effect. The database never throws.
final class IshikawaParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private var tokens = IshikawaTokens(types: [], starts: [], ends: [])

    // The database, as IshikawaDB keeps it: the nodes, the first cause's indentation, and the stack
    // of nodes that can still take children (strictly increasing levels).
    private var nodes: [IshikawaNode] = []
    private var baseLevel = -1
    private var stackLevels: [Int] = []
    private var stackNodes: [Int] = []

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
    }

    func parse() -> ParseResult {
        let section = IshikawaConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        var lexer = IshikawaLexer(text)
        tokens = lexer.tokenize()
        var i = header()
        while !ctx.stopped {
            if !ctx.step(start(i)) { break }
            if type(i) == IshikawaTok.end { break }
            i = statement(i)
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(.ishikawa(model(reader, section)))
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : IshikawaTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.starts[i] : text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.ends[i] : text.count }

    private func units(_ s: Int, _ e: Int) -> [UInt16] { text.checkedSlice(s, e, fault: &ctx.fault) }

    private func tokenUnits(_ i: Int) -> [UInt16] { units(start(i), end(i)) }

    private func tokenText(_ i: Int) -> String { utf16String(tokenUnits(i)) }

    private func isStop(_ t: Int) -> Bool { t == IshikawaTok.spaceline || t == IshikawaTok.nl || t == IshikawaTok.eof }

    /// Where `needle` first starts from `from` until `to`, or -1: a scan that stops at `to`.
    private func find(_ needle: String, _ from: Int, _ to: Int) -> Int {
        var k = from
        while k < to {
            if MermaidSource.startsWith(text, needle, k) { return k }
            k += 1
        }
        return -1
    }

    private func hasComment(_ i: Int) -> Bool { find("%%", start(i), end(i)) >= 0 }

    private func hasNewline(_ i: Int) -> Bool { find("\n", start(i), end(i)) >= 0 }

    /// Whether the SPACELINE `i` starts with white space on the line before it, not with a line break or a comment.
    private func endsHeaderLine(_ i: Int) -> Bool {
        !hasComment(i) && find("\n", start(i), start(i) + 1) < 0 && find("\r", start(i), start(i) + 1) < 0
    }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case IshikawaTok.nl: return "a line break"
        case IshikawaTok.spaceline: return hasComment(i) ? "a comment" : "a blank line"
        case IshikawaTok.eof, IshikawaTok.end: return "the end of the input"
        case IshikawaTok.spacelist: return "white space"
        default: return "'" + ctx.quote(tokenUnits(i)) + "'"
        }
    }

    /// The stop (or the end) of the line token `i` is on: where lenient mode goes on after a problem.
    private func lineEndToken(_ i: Int) -> Int {
        var k = i
        while true {
            let t = type(k)
            if t == IshikawaTok.end || t == IshikawaTok.eof || t == IshikawaTok.nl { return k }
            // A SPACELINE with a line break in it; a comment alone runs to the line break that follows.
            if t == IshikawaTok.spaceline && hasNewline(k) { return k }
            k += 1
        }
    }

    /// After a problem at token `at` in the statement that starts at token `first`: in strict mode
    /// parsing has stopped; in lenient mode the rest of the line is skipped and recorded as a skipped
    /// statement. Returns the token to go on from.
    private func skip(_ first: Int, _ at: Int) -> Int {
        if ctx.stopped { return tokens.size }
        let e = lineEndToken(at)
        let t = type(e)
        if t == IshikawaTok.end || t == IshikawaTok.eof {
            ctx.addStatement(start(first), max(start(first), ctx.virtualNewline), .skipped, false)
            return after(e)
        }
        ctx.addStatement(start(first), separatorEnd(e, end(e)), .skipped, complete(e))
        return after(e)
    }

    /// Where a statement whose stop is token `i` ends: after the first line break of the stop.
    private func separatorEnd(_ i: Int, _ fallback: Int) -> Int {
        let nl = find("\n", start(i), end(i))
        return nl >= 0 ? nl + 1 : fallback
    }

    /// Whether the source holds the line break of the stop at token `i` (not the appended one).
    private func complete(_ i: Int) -> Bool {
        let t = type(i)
        if t == IshikawaTok.end || t == IshikawaTok.eof { return false }
        let nl = find("\n", start(i), end(i))
        return nl >= 0 && nl < ctx.virtualNewline
    }

    // MARK: Grammar

    /// `spaceLines? ISHIKAWA NL?`: the index of the first statement token.
    private func header() -> Int {
        var i = 0
        if type(0) == IshikawaTok.spaceline {
            i += 1
            while type(i) == IshikawaTok.spaceline || type(i) == IshikawaTok.nl { i += 1 }
        }
        if type(i) != IshikawaTok.ishikawa {
            ctx.problem(.unexpectedToken, "Expected 'ishikawa' or 'ishikawa-beta', found \(describe(i))", start(i), max(end(i), start(i)))
            return skip(i, i)
        }
        let keyword = i
        i += 1
        if type(i) == IshikawaTok.nl {
            ctx.addStatement(start(keyword), end(i), .header, start(i) < ctx.virtualNewline)
            return i + 1
        }
        ctx.addStatement(start(keyword), end(keyword), .header, false)
        return i
    }

    /// One `statement stop`, then the stop's extra `NL` and `EOF` tokens: the index after them. The
    /// statement is applied to the database once its stop has been read.
    private func statement(_ first: Int) -> Int {
        var i = first
        var level = 0
        let indented = type(i) == IshikawaTok.spacelist
        if indented {
            level = end(i) - start(i)
            i += 1
        }
        let t = type(i)
        if t == IshikawaTok.text {
            // The text runs to its line break, so a stop always follows it.
            var s = start(i)
            var e = end(i)
            while s < e && CharClasses.isJsSpace(text[s]) { s += 1 }
            while e > s && CharClasses.isJsSpace(text[e - 1]) { e -= 1 }
            i += 1
            if !isStop(type(i)) {
                ctx.problem(.unexpectedToken, "Expected a line break after the text, found \(describe(i))", start(i), max(end(i), start(i)))
                return skip(first, i)
            }
            if !addNode(level, units(s, e), s, e) { return skipStatement(first, i) }
            return finish(first, i, .declaration)
        }
        if t == IshikawaTok.ishikawa {
            // `ishikawa` where a token starts is the keyword, even as the first word of a line's text.
            let word = tokenText(i)
            ctx.problem(
                IshikawaFamily.keywordLine,
                "A line cannot start with the word '\(word)': Mermaid reads it as the diagram's keyword",
                start(i), end(i)
            )
            return skip(first, i)
        }
        if indented {
            // White space alone before a stop: only at the very end of the input.
            if !isStop(t) {
                ctx.problem(.unexpectedToken, "Expected a cause, found \(describe(i))", start(i), max(end(i), start(i)))
                return skip(first, i)
            }
            return after(i)
        }
        if t == IshikawaTok.spaceline {
            // A blank line (or a comment) as a statement needs a stop after it: so Mermaid rejects a
            // blank line right after `ishikawa` before an indented line. Lenient mode goes on.
            if !isStop(type(i + 1)) {
                let message: String
                if i > 0 && type(i - 1) == IshikawaTok.ishikawa && endsHeaderLine(i) {
                    // White space after the header and the line break after it lex as one SPACELINE,
                    // which then needs a stop: the header line's trailing white space, not a blank line.
                    let nl = find("\n", start(i), end(i))
                    let blank = find("\n", nl + 1, end(i)) >= 0 ? ", nor a blank line after it" : ""
                    message = "Mermaid does not allow white space at the end of the line of '\(ctx.quote(tokenUnits(i - 1)))'\(blank)"
                } else {
                    let afterHeader = i > 0 && (type(i - 1) == IshikawaTok.ishikawa || type(i - 1) == IshikawaTok.nl)
                    let what = hasComment(i) ? "a comment" : "a blank line"
                    let place = afterHeader ? "right after 'ishikawa'" : "before \(describe(i + 1))"
                    message = "Mermaid does not allow \(what) \(place)"
                }
                ctx.problem(.unexpectedToken, message, start(i), end(i))
                return ctx.stopped ? tokens.size : i + 1
            }
            return after(i + 1)
        }
        let what = nodes.isEmpty ? "the effect" : "a cause"
        ctx.problem(.unexpectedToken, "Expected \(what), found \(describe(i))", start(i), max(end(i), start(i)))
        // Nothing after the header but its line break: no statement to skip.
        if t == IshikawaTok.eof { return ctx.stopped ? tokens.size : after(i) }
        return skip(first, i)
    }

    /// The statement from `first` ends with the stop `stop`: its span, and the index after its stop.
    private func finish(_ first: Int, _ stop: Int, _ kind: StatementKind) -> Int {
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), kind, complete(stop))
        return after(stop)
    }

    /// A statement lenient mode leaves out after a limit: skipped, and the index after its stop.
    private func skipStatement(_ first: Int, _ stop: Int) -> Int {
        if ctx.stopped { return tokens.size }
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), .skipped, complete(stop))
        return after(stop)
    }

    /// After the stop `stop`: the `stop NL` and `stop EOF` tokens that extend it, then the next statement.
    private func after(_ stop: Int) -> Int {
        var i = stop + 1
        while type(i) == IshikawaTok.nl || type(i) == IshikawaTok.eof { i += 1 }
        return i
    }

    /// IshikawaDB.addNode with the indentation `rawLevel` and the trimmed `label` at `s` to `e`: false
    /// when a limit stops the parse.
    private func addNode(_ rawLevel: Int, _ label: [UInt16], _ s: Int, _ e: Int) -> Bool {
        let isRoot = nodes.isEmpty
        if ctx.overLimit(nodes.count, ctx.limits.maxNodes, .tooManyNodes, "nodes", s, e) { return false }
        if !isRoot && ctx.overLimit(nodes.count - 1, ctx.limits.maxEdges, .tooManyEdges, "bones", s, e) { return false }
        let index = nodes.count
        if isRoot {
            nodes.append(IshikawaNode(0, IshikawaFamily.effectId, utf16String(label), 0, nil, ctx.range(s, e)))
            stackLevels.append(0)
            stackNodes.append(0)
            return true
        }
        // The first cause's indentation is the base, so the causes keep their relative indentation
        // even when the effect is indented more than they are.
        if baseLevel < 0 { baseLevel = rawLevel }
        var level = rawLevel - baseLevel + 1
        if level <= 0 { level = 1 }
        // Pop until the top has a strictly lower level: the parent.
        while stackLevels.count > 1 && stackLevels[stackLevels.count - 1] >= level {
            stackLevels.removeLast()
            stackNodes.removeLast()
        }
        let parent = stackNodes[stackNodes.count - 1]
        nodes.append(IshikawaNode(index, IshikawaFamily.causeId(index), utf16String(label), level, parent, ctx.range(s, e)))
        stackLevels.append(level)
        stackNodes.append(index)
        return true
    }

    private func model(_ reader: ConfigReader?, _ section: IshikawaConfigSection) -> IshikawaModel {
        IshikawaModel(
            nodes, title: reader?.title, themeVariables: reader?.themeVariables() ?? [],
            diagramPadding: section.diagramPadding ?? IshikawaModel.defaultPadding
        )
    }
}
