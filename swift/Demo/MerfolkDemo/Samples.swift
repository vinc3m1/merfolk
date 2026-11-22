/// A demo diagram.
struct Sample: Identifiable, Sendable {
    let id: String
    let title: String
    let source: String
}

/// The demo's diagrams: the same as the Android demo's (kotlin/demo/.../Samples.kt). All four
/// directions, every milestone-1 shape and edge kind, labels and subgraphs.
enum Samples {
    static let all: [Sample] = [
        Sample(
            id: "shapes", title: "Top down: every shape",
            source: """
                flowchart TD
                  A[Rectangle] --> B(Round)
                  B --> C([Stadium])
                  C --> D{Diamond}
                  D -->|yes| E((Circle))
                  D -.->|no| A
                """
        ),
        Sample(
            id: "lr", title: "Left to right: edge kinds",
            source: """
                flowchart LR
                  A[Request] ==> B(Validate)
                  B -->|ok| C([Store])
                  B -.->|invalid| D{Retry?}
                  D --- E[Give up]
                  D -- again --> B
                """
        ),
        Sample(
            id: "bt", title: "Bottom to top",
            source: """
                graph BT
                  A[Foundation] --> B[Walls] --> C[Roof]
                  B --> D((Windows))
                  A -.- E([Cellar])
                """
        ),
        Sample(
            id: "rl", title: "Right to left",
            source: """
                flowchart RL
                  A[Start] -->|step 1| B(Middle)
                  B -->|step 2| C([End])
                  C ==> D{Again?}
                """
        ),
        Sample(
            id: "labels", title: "Labels: wrapping and line breaks",
            source: """
                flowchart TD
                  A["A node label that is long enough to wrap onto more lines"] --> B[One<br>Two<br>Three]
                  B -- an edge label that is quite long as well --> C{Short?}
                  C -->|yes| D(Done)
                  C ==>|no| A
                """
        ),
        Sample(
            id: "subgraphs", title: "Subgraphs: nested, with their own direction",
            source: """
                flowchart TD
                  A([Order placed]) --> checkout
                  subgraph checkout [Checkout]
                    pay[Take payment] --> ok{Paid?}
                    ok -->|no| pay
                  end
                  subgraph fulfil [Fulfilment]
                    direction LR
                    pick[Pick] --> pack(Pack) --> ship[Ship]
                  end
                  checkout -->|paid| fulfil
                  fulfil --> done((Done))
                """
        ),
    ]

    /// Typed out character by character by the demo's Stream button (the Android demo's too).
    static let streaming = Sample(
        id: "stream", title: "Streaming: typed out as a chat reply would arrive",
        source: """
            flowchart TD
              Q[User asks a question] --> R(Model drafts a reply)
              R --> D{Needs a diagram?}
              D -->|yes| M([Stream Mermaid text])
              M --> V((Draw as statements complete))
              D -- no --> T[Plain text]
              V --> T

            """
    )

    /// What the Stream button types out: `streaming`, or `broken` with `-streamSample broken`.
    static var streamed: Sample {
        DemoSettings.streamSample == "broken" ? Sample(id: "stream", title: "Streaming: not a flowchart", source: broken.source + "\n") : streaming
    }

    /// A source with an error, for the failed state.
    static let broken = Sample(id: "broken", title: "Failed state: not a flowchart", source: "sequenceDiagram\n  Alice->>Bob: Hi")

    /// Every sample the demo shows, or only `-sample <id>` when the app is launched with it.
    static var shown: [Sample] {
        let everything = all + [broken]
        guard let only = DemoSettings.onlySample else { return everything }
        return everything.filter { $0.id == only }
    }
}
