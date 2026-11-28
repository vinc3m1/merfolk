@_spi(Preview) @testable import MerfolkCore

// The git graph family's conformance hooks (see FamilyConformance.swift).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/gitgraph/GitGraphConformance.kt.
//
// `model.json` writes the model in Mermaid's field order. The `mermaidDb` comparison builds, from the
// model, the projection tools/oracle/families.mjs records from Mermaid's git graph database
// (`projectGit`, then the family's `compact`: null, false, empty lists and empty objects left out, the
// listed keys kept), with the same renaming of made-up ids: an id `<seq>-` and seven hex digits on the
// commit with that seq (not a merge with its own id) becomes `generated-<seq>` wherever it appears.
// Mermaid's ids are random and merfolk's derived, so only their form is compared. A difference in a
// string where either side holds `<`, `>` or `&` is `html-label` (Mermaid's DOMPurify, not ported).

enum GitGraphConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { GitGraphFamily.self }

        static let always: Set<String> = [
            "diagramType", "commits", "branches", "config", "direction", "currentBranch", "id", "type", "parents", "branch", "seq",
            "name", "mainBranchName", "showBranches", "showCommitLabel", "rotateCommitLabel", "parallelCommits", "mainBranchOrder",
            "message",
        ]

        private func strings(_ list: [String]) -> JsonValue { .array(list.map { .string($0) }) }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .gitGraph(let m) = model else { return .null }
            var o: [String: JsonValue] = [:]
            o["type"] = .string("gitGraph")
            o["direction"] = .string(m.direction.rawValue)
            o["commits"] = .array(
                m.commits.map { c in
                    var j: [String: JsonValue] = [:]
                    j["id"] = .string(c.id)
                    j["elementId"] = .string(c.elementId)
                    if c.generatedId { j["generatedId"] = .bool(true) }
                    j["seq"] = Json.integer(c.seq)
                    j["type"] = .string(c.type.rawValue)
                    if let t = c.customType { j["customType"] = .string(t.rawValue) }
                    if c.customId { j["customId"] = .bool(true) }
                    if !c.message.isEmpty { j["message"] = .string(c.message) }
                    if !c.tags.isEmpty { j["tags"] = strings(c.tags) }
                    j["parents"] = strings(c.parents)
                    j["branch"] = .string(c.branch)
                    if let b = c.mergedBranch { j["mergedBranch"] = .string(b) }
                    if let p = c.pickedCommit { j["pickedCommit"] = .string(p) }
                    j["range"] = Fixtures.rangeJson(c.range)
                    return .object(j)
                }
            )
            o["branches"] = .array(
                m.branches.map { b in
                    var j: [String: JsonValue] = [:]
                    j["name"] = .string(b.name)
                    j["elementId"] = .string(b.elementId)
                    j["order"] = Hooks.order(b.order)
                    if let h = b.head { j["head"] = .string(h) }
                    if let r = b.range { j["range"] = Fixtures.rangeJson(r) }
                    return .object(j)
                }
            )
            o["currentBranch"] = .string(m.currentBranch)
            if let h = m.head { o["head"] = .string(h) }
            let cfg = m.config
            if cfg.mainBranchName != "main" || cfg.mainBranchOrder != 0.0 || !cfg.showBranches || !cfg.showCommitLabel || !cfg.rotateCommitLabel
                || cfg.parallelCommits
            {
                var j: [String: JsonValue] = [:]
                if cfg.mainBranchName != "main" { j["mainBranchName"] = .string(cfg.mainBranchName) }
                if cfg.mainBranchOrder != 0.0 { j["mainBranchOrder"] = Hooks.order(cfg.mainBranchOrder) }
                if !cfg.showBranches { j["showBranches"] = .bool(false) }
                if !cfg.showCommitLabel { j["showCommitLabel"] = .bool(false) }
                if !cfg.rotateCommitLabel { j["rotateCommitLabel"] = .bool(false) }
                if cfg.parallelCommits { j["parallelCommits"] = .bool(true) }
                o["config"] = .object(j)
            }
            if let v = m.accTitle { o["accTitle"] = .string(v) }
            if let v = m.accDescr { o["accDescr"] = .string(v) }
            if let v = m.title { o["title"] = .string(v) }
            if let v = m.frontmatterTitle { o["frontmatterTitle"] = .string(v) }
            if !m.themeVariables.isEmpty {
                o["themeVariables"] = .array(
                    m.themeVariables.map { v in .object(["name": .string(v.name), "value": .string(v.value), "range": Fixtures.rangeJson(v.range)]) }
                )
            }
            return .object(o)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .gitGraph(let m) = model else { return [] }
            return GitGraphFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .gitGraph(let m) = model else {
                c.bug("not a git graph")
                return
            }
            diff("", .object(truthyConfig(db)), strip(projection(m)), &c)
        }

        /// An order: a decimal, or for one `model.json` cannot write (infinite, 10^15 or more) JavaScript's String() of it.
        private static func order(_ d: Double) -> JsonValue {
            if d.isFinite && abs(d) < 1e15, let j = try? Json.decimal(d) { return j }
            return .string(JsNumber.string(d))
        }

        /// A number as families.mjs's `plain` records it: finite as a number, otherwise its String().
        private static func plainNumber(_ d: Double) -> JsonValue { d.isFinite ? .number(JsNumber.string(d)) : .string(JsNumber.string(d)) }

        /// Mermaid's `mainBranchOrder` as its branch sort reads it (`a.order - b.order`): JavaScript's
        /// Number() of the value, recorded as `plain` records a number; a value that is NaN as it is.
        private func sortOrder(_ v: JsonValue) -> JsonValue {
            let d: Double?
            switch v {
            case .number(let t): d = JsNumber.parse(t)
            case .string(let s): d = JsNumber.parse(s)
            case .bool(let b): d = b ? 1.0 : 0.0
            default: d = nil
            }
            guard let d, !d.isNaN else { return v }
            return Hooks.plainNumber(d)
        }

        /// Mermaid's settings as JavaScript reads them: its renderer tests the four flags for truth, so a
        /// flag given as a string or a number is compared as true or false, and its branch sort subtracts
        /// `mainBranchOrder`, so that is compared as a number (`sortOrder`).
        private func truthyConfig(_ db: [String: JsonValue]) -> [String: JsonValue] {
            guard case .object(let config)? = db["config"] else { return db }
            var flags: [String: JsonValue] = [:]
            for (k, v) in config {
                flags[k] = k == "mainBranchName" ? v : (k == "mainBranchOrder" ? sortOrder(v) : .bool(truthy(v)))
            }
            var out = db
            out["config"] = .object(flags)
            return out
        }

        private func truthy(_ v: JsonValue) -> Bool {
            switch v {
            case .bool(let b): return b
            case .string(let s): return !s.isEmpty
            case .number(let t):
                guard let d = Double(t) else { return false }
                return d != 0.0 && !d.isNaN
            case .null: return false
            default: return true
            }
        }

        /// What families.mjs's `projectGit` records for `m`, every key, made-up ids renamed.
        func projection(_ m: GitGraphModel) -> JsonValue {
            func s(_ v: String?) -> JsonValue { v.map { .string($0) } ?? .null }
            var renamed: [[UInt16]: String] = [:] // lookup only, never iterated
            for c in m.commits where madeUp(c.id, c.seq) && !(c.type == .merge && c.customId) {
                renamed[Array(c.id.utf16)] = "generated-\(c.seq)"
            }
            func rename(_ id: String?) -> JsonValue {
                guard let id else { return .null }
                if let r = renamed[Array(id.utf16)] { return .string(r) }
                return .string(renameInside(id, renamed))
            }
            let commits: [JsonValue] = m.commits.map { c in
                .object([
                    "branch": .string(c.branch),
                    "customId": .bool(c.customId),
                    "customType": s(c.customType?.rawValue),
                    "id": rename(c.id),
                    "message": .string(c.message),
                    "parents": .array(c.parents.map { rename($0) }),
                    "seq": Json.integer(c.seq),
                    "tags": .array(c.tags.map { rename($0) }),
                    "type": .string(c.type.rawValue),
                ])
            }
            let branches: [JsonValue] = m.branches.map { b in .object(["head": rename(b.head), "name": .string(b.name)]) }
            let cfg = m.config
            let config: JsonValue = .object([
                "mainBranchName": .string(cfg.mainBranchName),
                "mainBranchOrder": Hooks.plainNumber(cfg.mainBranchOrder),
                "parallelCommits": .bool(cfg.parallelCommits),
                "rotateCommitLabel": .bool(cfg.rotateCommitLabel),
                "showBranches": .bool(cfg.showBranches),
                "showCommitLabel": .bool(cfg.showCommitLabel),
            ])
            return .object([
                "accDescr": s(m.accDescr),
                "accTitle": s(m.accTitle),
                "title": s(m.title),
                "branches": .array(branches),
                "commits": .array(commits),
                "config": config,
                "currentBranch": .string(m.currentBranch),
                "diagramType": .string("gitGraph"),
                "direction": .string(m.direction.rawValue),
                "head": rename(m.head),
            ])
        }

        private static func isHexDigit(_ u: UInt16) -> Bool { (u >= ch("0") && u <= ch("9")) || (u >= ch("a") && u <= ch("f")) }

        /// `^(\d+)-[0-9a-f]{7}$` with the digits `seq`.
        private func madeUp(_ id: String, _ seq: Int) -> Bool {
            let u = Array(id.utf16)
            guard let dash = u.firstIndex(of: ch("-")), dash > 0, u.count == dash + 8 else { return false }
            for i in 0..<dash where !CharClasses.isDigit(u[i]) { return false }
            for i in (dash + 1)..<u.count where !Hooks.isHexDigit(u[i]) { return false }
            return utf16String(u[0..<dash]) == String(seq)
        }

        /// `s.replace(/\d+-[0-9a-f]{7}/g, …)`: each such run that is a renamed id becomes its new name.
        private func renameInside(_ s: String, _ renamed: [[UInt16]: String]) -> String {
            if renamed.isEmpty { return s }
            let u = Array(s.utf16)
            var out: [UInt16] = []
            out.reserveCapacity(u.count)
            var i = 0
            while i < u.count {
                if CharClasses.isDigit(u[i]) {
                    var d = i
                    while d < u.count && CharClasses.isDigit(u[d]) { d += 1 }
                    if d < u.count && u[d] == ch("-") && d + 8 <= u.count {
                        var ok = true
                        for q in (d + 1)..<(d + 8) where !Hooks.isHexDigit(u[q]) { ok = false }
                        if ok {
                            let token = Array(u[i..<(d + 8)])
                            if let r = renamed[token] { out.append(contentsOf: r.utf16) } else { out.append(contentsOf: token) }
                            i = d + 8
                            continue
                        }
                    }
                    out.append(contentsOf: u[i..<d])
                    i = d
                    continue
                }
                out.append(u[i])
                i += 1
            }
            return utf16String(out)
        }

        /// families.mjs's `strip`: null, false, empty lists and empty objects left out, except `always` keys.
        private func strip(_ v: JsonValue) -> JsonValue {
            switch v {
            case .array(let items): return .array(items.map { strip($0) })
            case .object(let members):
                var out: [String: JsonValue] = [:]
                for (k, x) in members {
                    let sv = strip(x)
                    var empty = false
                    switch sv {
                    case .null: empty = true
                    case .bool(let b): empty = !b
                    case .array(let a): empty = a.isEmpty
                    case .object(let o): empty = o.isEmpty
                    default: empty = false
                    }
                    if Hooks.always.contains(k) || !empty { out[k] = sv }
                }
                return .object(out)
            default: return v
            }
        }

        private func hasHtml(_ s: String) -> Bool { s.contains("<") || s.contains(">") || s.contains("&") }

        private func htmlIn(_ v: JsonValue) -> Bool {
            switch v {
            case .string(let s): return hasHtml(s)
            case .array(let a): return a.contains { htmlIn($0) }
            case .object(let o): return o.values.contains { htmlIn($0) }
            default: return false
            }
        }

        private func written(_ v: JsonValue) -> String {
            var s = Json.write(v)
            while s.hasSuffix("\n") { s.removeLast() }
            return s
        }

        /// Adds each difference between Mermaid's `a` and merfolk's `b` at `path` to `c`.
        private func diff(_ path: String, _ a: JsonValue, _ b: JsonValue, _ c: inout MermaidOracle.Comparison) {
            if case .object(let x) = a, case .object(let y) = b {
                for k in Set(x.keys).union(y.keys).sorted() {
                    let p = path.isEmpty ? k : "\(path).\(k)"
                    switch (x[k], y[k]) {
                    case (nil, let yv?):
                        let only = "\(p): only merfolk has \(written(yv))"
                        if htmlIn(yv) { c.html(only) } else { c.bug(only) }
                    case (let xv?, nil):
                        if htmlIn(xv) { c.html("\(p): only Mermaid has it") } else { c.bug("\(p): only Mermaid has \(written(xv))") }
                    case (let xv?, let yv?): diff(p, xv, yv, &c)
                    default: break
                    }
                }
                return
            }
            if case .array(let x) = a, case .array(let y) = b {
                if x.count != y.count {
                    c.bug("\(path): Mermaid has \(x.count), merfolk \(y.count)")
                    return
                }
                for i in 0..<x.count { diff("\(path)[\(i)]", x[i], y[i], &c) }
                return
            }
            if a == b { return }
            let problem = "\(path): Mermaid \(written(a)), merfolk \(written(b))"
            var html = false
            if case .string(let s) = a, hasHtml(s) { html = true }
            if case .string(let s) = b, hasHtml(s) { html = true }
            if html { c.html(problem) } else { c.bug(problem) }
        }
    }
}
