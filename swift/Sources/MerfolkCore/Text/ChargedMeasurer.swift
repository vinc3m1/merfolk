// Measured text charged to the work budget: internal. Port changes line by line to ChargedMeasurer.kt.

/// The host's `measurer` with the text it is asked to measure charged to a render's `control`: one
/// unit for every `textPerUnit` UTF-16 units of each request's text (as cut to the label length
/// limit), on top of the unit a family charges for each request it makes. The platform's measuring
/// takes time in proportion to the text, which a unit per request does not see
/// (docs/design/2026-12-01-render-limits.md, "Text measured").
///
/// A batch reaches the host in pieces of at most `pieceRequests` requests and `pieceText` UTF-16
/// units of text, each charged, and so checked, before it is measured: a batch of thousands of
/// requests never runs long without a check. Once the render has stopped, the rest of the batch is
/// measured as empty text: a stopped render has no scene, so what the family makes of it is never
/// drawn, and the host does not spend its time on it.
///
/// The one place measured text is charged: `Families.scene` hands every family this measurer.
struct ChargedMeasurer: TextMeasurer {
    let measurer: any TextMeasurer
    let control: Control

    init(_ measurer: any TextMeasurer, _ control: Control) {
        self.measurer = measurer
        self.control = control
    }

    var fingerprint: String { measurer.fingerprint }

    func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
        var result: [TextMeasurement] = []
        result.reserveCapacity(batch.count)
        var start = 0
        while start < batch.count {
            var end = start
            var text = 0
            var units = 0
            while end < batch.count && end - start < Self.pieceRequests {
                let n = batch[end].text.utf16.count
                if end > start && text + n > Self.pieceText { break }
                text += n
                units += n / Self.textPerUnit
                end += 1
            }
            _ = control.charge(units)
            let stopped = control.stopReason != nil
            if !stopped && start == 0 && end == batch.count { return measurer.measure(batch) }
            if stopped { end = batch.count }
            let piece = stopped ? Self.blanks(batch, start) : Array(batch[start..<end])
            let measured = measurer.measure(piece)
            // A host that answers a piece with the wrong count fails the batch, as it would have whole.
            if measured.count != piece.count { return [] }
            result.append(contentsOf: measured)
            start = end
        }
        return result
    }

    /// UTF-16 units of measured text per work unit. On the JVM the test measurer takes 20 to 60 ns a
    /// unit of text (plain to wrapped), so eight cost about what the corpus's median work unit does
    /// (334 ns); the render-limits design doc has the measurements.
    static let textPerUnit = 8

    /// Most requests a piece of a batch holds: each costs the host a little, whatever its text.
    static let pieceRequests = 64

    /// Most UTF-16 units of text a piece of a batch holds, 512 work units (a request longer than
    /// this is a piece of its own; the label limit keeps it to 2,000).
    static let pieceText = 4_096

    /// What measuring `batch`'s text costs, in work units.
    static func textUnits(_ batch: [TextRequest]) -> Int {
        var units = 0
        for r in batch { units += r.text.utf16.count / textPerUnit }
        return units
    }

    /// The requests of `batch` from `start` on as empty text, in their own size, width and weight.
    private static func blanks(_ batch: [TextRequest], _ start: Int) -> [TextRequest] {
        var out: [TextRequest] = []
        out.reserveCapacity(batch.count - start)
        for k in start..<batch.count {
            let r = batch[k]
            out.append(TextRequest("", size: r.size, maxWidth: r.maxWidth, weight: r.weight))
        }
        return out
    }
}
