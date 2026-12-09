// Where an event modeling diagram's frames go: internal. Port changes line by line to
// EventModelingLayout.kt. Arithmetic and floor only (tools/check-float-ops.sh).
//
// The arithmetic is Mermaid 12.2.0's db.getState() (diagrams/eventmodeling/db.ts, MIT, Copyright (c)
// 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md): its swimlanes (calculateSwimlaneProps,
// findNextAvailableIndex), its box positions (evolveFramePositioned, calculateX, calculateMaxRight)
// and its relations (decidePositionRelation, findBoxByLineIndex), and the anchors its renderer draws
// them between (renderer.ts). `structure` needs no sizes; `authored` places boxes of given sizes as
// Mermaid does; `turned` is merfolk's timeline running down, for a phone.

enum EventModelingLayout {
    // Mermaid's diagramProps.
    static let swimlaneMinHeight = 70.0
    static let swimlanePadding = 15.0
    static let swimlaneGap = 10.0
    static let boxPadding = 10.0
    static let boxOverlap = 90.0
    static let boxMinWidth = 80.0
    static let boxMaxWidth = 450.0
    static let boxMinHeight = 80.0
    static let boxMaxHeight = 750.0
    static let contentStartX = 250.0
    static let textMaxWidth = 430.0
    static let boxTextPadding = 10.0

    // The model entity kinds, by the type keyword.
    static let ui = 0
    static let processor = 1
    static let readModel = 2
    static let command = 3
    static let event = 4

    /// The kind of a type keyword as written (`ui`, `pcr`, `processor`, …); an unknown one is an event, as Mermaid's `default` branch.
    static func kind(_ entityType: String) -> Int {
        // parity: the grammar's ASCII type keywords, compared whole.
        switch entityType {
        case "ui": return ui
        case "pcr", "processor": return processor
        case "rmo", "readmodel": return readModel
        case "cmd", "command": return command
        default: return event
        }
    }

    /// The namespace of a qualified name: its first part when it has exactly two (Mermaid's extractNamespace).
    static func namespace(_ identifier: String) -> String? {
        let u = Array(identifier.utf16)
        guard let dot = u.firstIndex(of: ch(".")) else { return nil }
        if u[(dot + 1)...].contains(ch(".")) { return nil }
        return utf16String(Array(u[..<dot]))
    }

    /// The name a box shows: the second part of a two-part name, else the whole name (Mermaid's extractName).
    static func displayName(_ identifier: String) -> String {
        let u = Array(identifier.utf16)
        guard let dot = u.firstIndex(of: ch(".")) else { return identifier }
        if u[(dot + 1)...].contains(ch(".")) { return identifier }
        return utf16String(Array(u[(dot + 1)...]))
    }

    /// What getState decides without sizes: the swimlanes in drawing order (`laneIndex`, Mermaid's index:
    /// 0 `UI/Automation`, 100 `Command/Read Model`, 200 `Events`, and 1, 101, 201, … for namespaces;
    /// `laneLabel`), each frame's lane (`laneOf`, a position in those lists), and the relations in drawing
    /// order (frame indices `source` and `target`).
    struct Structure {
        let laneIndex: [Int]
        let laneLabel: [String]
        let laneOf: [Int]
        let source: [Int]
        let target: [Int]

        var lanes: Int { laneIndex.count }
        var relations: Int { source.count }
    }

    static func structure(_ model: EventModelingModel) -> Structure {
        let frames = model.frames
        // Mermaid's swimlanes, by index, in the order they were made.
        var made: [Int] = []
        var labels: [String] = []
        var indexOf = [Int](repeating: 0, count: frames.count)
        for i in frames.indices {
            let f = frames[i]
            let ns = namespace(f.identifier)
            let k = kind(f.entityType)
            let base: Int
            var label: String
            switch k {
            case ui, processor:
                base = 0
                label = "UI/Automation"
            case readModel, command:
                base = 100
                label = "Command/Read Model"
            default:
                base = 200
                label = "Events"
            }
            var index = base
            // Mermaid looks for a lane of the namespace, but its lanes never record one: every namespaced
            // frame takes the next free index after the type's others.
            if let ns {
                var top = base
                for m in made where m > base && m < base + 100 && m > top { top = m }
                index = top + 1
                switch k {
                case ui, processor: label = "UI/A: " + ns
                case readModel, command: label = "C/RM: " + ns
                default: label = "Stream: " + ns
                }
            }
            if !made.contains(index) {
                made.append(index)
                labels.append(label)
            }
            indexOf[i] = index
        }
        // Drawn in index order.
        var order = Array(made.indices)
        StableSort.sort(&order, 0, order.count) { a, b in made[a] < made[b] ? -1 : (made[a] > made[b] ? 1 : 0) }
        let laneIndex = order.map { made[$0] }
        var laneLabel: [String] = []
        laneLabel.reserveCapacity(order.count)
        for o in order { laneLabel.append(labels[o]) }
        var laneOf = [Int](repeating: 0, count: frames.count)
        for i in frames.indices {
            var p = 0
            while p < laneIndex.count && laneIndex[p] != indexOf[i] { p += 1 }
            laneOf[i] = p
        }
        // Relations: from each named source frame that has a box already (in frame order), else from
        // the last box before in another lane (none for the first frame and for a reset frame).
        var source: [Int] = []
        var target: [Int] = []
        for i in frames.indices {
            let f = frames[i]
            if !f.sources.isEmpty {
                let named = Set(f.sources.map { Array($0.utf16) }) // lookup only, never iterated
                for j in 0...i where named.contains(Array(frames[j].name.utf16)) {
                    source.append(j)
                    target.append(i)
                }
                continue
            }
            if i == 0 || f.reset { continue }
            var k = i - 1
            while k >= 0 && laneOf[k] == laneOf[i] { k -= 1 }
            if k >= 0 {
                source.append(k)
                target.append(i)
            }
        }
        return Structure(laneIndex: laneIndex, laneLabel: laneLabel, laneOf: laneOf, source: source, target: target)
    }

    /// Boxes placed: each frame's `x`, `y`, `width` and `height`; each lane's rectangle (`laneX`, `laneY`,
    /// `laneWidth`, `laneHeight`); each relation's ends (`fromX`, `fromY`, `toX`, `toY`); and the whole
    /// drawing's `totalWidth` and `totalHeight` (without the canvas padding).
    struct Placement {
        let x: [Double]
        let y: [Double]
        let width: [Double]
        let height: [Double]
        let laneX: [Double]
        let laneY: [Double]
        let laneWidth: [Double]
        let laneHeight: [Double]
        let fromX: [Double]
        let fromY: [Double]
        let toX: [Double]
        let toY: [Double]
        let totalWidth: Double
        let totalHeight: Double
    }

    /// Mermaid's layout of boxes `w` wide and `h` tall (already between Mermaid's bounds): the first at
    /// 250; one in the lane of the box before it 10 right of that lane's last box; any other 70 left of
    /// the right edge of the box before it, but never left of 10 past the last box of its own lane
    /// (Mermaid draws such a box over that one, hiding its text). Lanes are `max(70, tallest box) + 30`
    /// tall, 10 apart, as wide as Mermaid's `maxR` plus 15.
    static func authored(_ s: Structure, _ w: [Double], _ h: [Double]) -> Placement {
        let n = w.count
        let lanes = s.lanes
        var x = [Double](repeating: 0.0, count: n)
        var y = [Double](repeating: 0.0, count: n)
        var laneR = [Double](repeating: 0.0, count: lanes)
        var laneMade = [Bool](repeating: false, count: lanes)
        var tallest = [Double](repeating: swimlaneMinHeight, count: lanes)
        var maxR = 0.0
        for i in 0..<n {
            let lane = s.laneOf[i]
            if i == 0 {
                x[i] = contentStartX
            } else if s.laneOf[i - 1] == lane && laneR[lane] != 0.0 {
                x[i] = laneR[lane] + boxPadding
            } else {
                x[i] = (x[i - 1] + w[i - 1] + boxPadding) - boxOverlap + boxPadding
            }
            if laneMade[lane] && x[i] < laneR[lane] + boxPadding { x[i] = laneR[lane] + boxPadding }
            let r = x[i] + w[i] + boxPadding
            var m = r
            for k in 0..<lanes where laneMade[k] && laneR[k] > m { m = laneR[k] }
            maxR = m
            laneR[lane] = x[i] + w[i]
            laneMade[lane] = true
            if h[i] > tallest[lane] { tallest[lane] = h[i] }
        }
        var laneY = [Double](repeating: 0.0, count: lanes)
        var laneHeight = [Double](repeating: 0.0, count: lanes)
        var top = 0.0
        for k in 0..<lanes {
            laneY[k] = top
            laneHeight[k] = tallest[k] + 2.0 * swimlanePadding
            top = top + laneHeight[k] + swimlaneGap
        }
        for i in 0..<n { y[i] = laneY[s.laneOf[i]] + swimlanePadding }
        let laneWidth = maxR + swimlanePadding
        let m = s.relations
        var fromX = [Double](repeating: 0.0, count: m)
        var fromY = [Double](repeating: 0.0, count: m)
        var toX = [Double](repeating: 0.0, count: m)
        var toY = [Double](repeating: 0.0, count: m)
        for r in 0..<m {
            let a = s.source[r]
            let b = s.target[r]
            fromX[r] = x[a] + (w[a] * 2.0) / 3.0
            toX[r] = x[b] + w[b] / 3.0
            // Upwards when the source's lane is lower: from its top to the target's bottom.
            if y[a] > y[b] {
                fromY[r] = y[a]
                toY[r] = y[b] + h[b]
            } else {
                fromY[r] = y[a] + h[a]
                toY[r] = y[b]
            }
        }
        let bottom = lanes == 0 ? 0.0 : laneY[lanes - 1] + laneHeight[lanes - 1]
        return Placement(
            x: x, y: y, width: w, height: h, laneX: [Double](repeating: 0.0, count: lanes), laneY: laneY,
            laneWidth: [Double](repeating: laneWidth, count: lanes), laneHeight: laneHeight, fromX: fromX, fromY: fromY, toX: toX, toY: toY,
            totalWidth: laneWidth, totalHeight: bottom
        )
    }

    /// The gap between two boxes of a lane, and between lanes, in the turned layout.
    static let turnedGap = 10.0

    /// A box's inset from its column's sides in the turned layout.
    static let turnedColumnPadding = 4.0

    /// merfolk's timeline running down: each lane a column `columnWidth` wide, `turnedGap` apart, with a
    /// header `header` tall; the boxes `h` tall and as wide as their column less `turnedColumnPadding`
    /// each side. A box in the lane of the box before it goes `turnedGap` below that lane's last box;
    /// any other starts at the middle of the box before it, and never above its own lane's last box.
    /// Relations between columns run from the source's side facing the target, two thirds down, to the
    /// target's facing side, one third down; within a column, from the source's bottom middle to the
    /// target's top middle.
    static func turned(_ s: Structure, _ columnWidth: Double, _ header: Double, _ h: [Double]) -> Placement {
        let n = h.count
        let lanes = s.lanes
        let boxWidth = columnWidth - 2.0 * turnedColumnPadding
        var x = [Double](repeating: 0.0, count: n)
        var y = [Double](repeating: 0.0, count: n)
        let w = [Double](repeating: boxWidth, count: n)
        var laneBottom = [Double](repeating: 0.0, count: lanes)
        var laneMade = [Bool](repeating: false, count: lanes)
        var laneX = [Double](repeating: 0.0, count: lanes)
        for k in 0..<lanes { laneX[k] = Double(k) * (columnWidth + turnedGap) }
        var bottom = header
        for i in 0..<n {
            let lane = s.laneOf[i]
            x[i] = laneX[lane] + turnedColumnPadding
            if i == 0 {
                y[i] = header
            } else if s.laneOf[i - 1] == lane {
                y[i] = laneBottom[lane] + turnedGap
            } else {
                let middle = y[i - 1] + h[i - 1] / 2.0
                let below = laneMade[lane] ? laneBottom[lane] + turnedGap : header
                y[i] = middle > below ? middle : below
            }
            laneBottom[lane] = y[i] + h[i]
            laneMade[lane] = true
            if laneBottom[lane] > bottom { bottom = laneBottom[lane] }
        }
        let total = bottom + turnedColumnPadding
        let m = s.relations
        var fromX = [Double](repeating: 0.0, count: m)
        var fromY = [Double](repeating: 0.0, count: m)
        var toX = [Double](repeating: 0.0, count: m)
        var toY = [Double](repeating: 0.0, count: m)
        for r in 0..<m {
            let a = s.source[r]
            let b = s.target[r]
            let la = s.laneOf[a]
            let lb = s.laneOf[b]
            if la == lb {
                fromX[r] = x[a] + w[a] / 2.0
                fromY[r] = y[a] + h[a]
                toX[r] = x[b] + w[b] / 2.0
                toY[r] = y[b]
                continue
            }
            if lb > la {
                fromX[r] = x[a] + w[a]
                toX[r] = x[b]
            } else {
                fromX[r] = x[a]
                toX[r] = x[b] + w[b]
            }
            fromY[r] = y[a] + (h[a] * 2.0) / 3.0
            toY[r] = y[b] + h[b] / 3.0
        }
        let width = lanes == 0 ? 0.0 : Double(lanes) * columnWidth + Double(lanes - 1) * turnedGap
        return Placement(
            x: x, y: y, width: w, height: h, laneX: laneX, laneY: [Double](repeating: 0.0, count: lanes),
            laneWidth: [Double](repeating: columnWidth, count: lanes), laneHeight: [Double](repeating: total, count: lanes), fromX: fromX, fromY: fromY,
            toX: toX, toY: toY, totalWidth: width, totalHeight: total
        )
    }
}
