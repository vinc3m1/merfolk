package com.makeramen.merfolk.demo

/** A demo diagram. */
class Sample(val id: String, val title: String, val source: String)

/**
 * The demo's diagrams: all four directions, every milestone-1 shape and edge kind, labels and subgraphs,
 * then styles (classDef, style, linkStyle, Markdown labels, a click link, accessibility) and a source theme.
 */
object Samples {
    val all: List<Sample> = listOf(
        Sample(
            "shapes", "Top down: every shape",
            """
            flowchart TD
              A[Rectangle] --> B(Round)
              B --> C([Stadium])
              C --> D{Diamond}
              D -->|yes| E((Circle))
              D -.->|no| A
            """.trimIndent(),
        ),
        Sample(
            "lr", "Left to right: edge kinds",
            """
            flowchart LR
              A[Request] ==> B(Validate)
              B -->|ok| C([Store])
              B -.->|invalid| D{Retry?}
              D --- E[Give up]
              D -- again --> B
            """.trimIndent(),
        ),
        Sample(
            "bt", "Bottom to top",
            """
            graph BT
              A[Foundation] --> B[Walls] --> C[Roof]
              B --> D((Windows))
              A -.- E([Cellar])
            """.trimIndent(),
        ),
        Sample(
            "rl", "Right to left",
            """
            flowchart RL
              A[Start] -->|step 1| B(Middle)
              B -->|step 2| C([End])
              C ==> D{Again?}
            """.trimIndent(),
        ),
        Sample(
            "labels", "Labels: wrapping and line breaks",
            """
            flowchart TD
              A["A node label that is long enough to wrap onto more lines"] --> B[One<br>Two<br>Three]
              B -- an edge label that is quite long as well --> C{Short?}
              C -->|yes| D(Done)
              C ==>|no| A
            """.trimIndent(),
        ),
        Sample(
            "subgraphs", "Subgraphs: nested, with their own direction",
            """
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
            """.trimIndent(),
        ),
        Sample(
            "styled", "Styles: classDef, style, linkStyle, Markdown, click",
            """
            flowchart LR
              accTitle: Deploy pipeline
              accDescr: Code goes from build to test to deploy
              subgraph ci ["`**CI**`"]
                A["`**Build** _fast_`"]:::step --> test[Test]:::step
              end
              test --> deploy(Deploy)
              deploy --> done((Done))
              classDef step fill:#e0f2fe,stroke:#0284c7,color:#075985
              style done fill:#dcfce7,stroke:#16a34a,stroke-width:3px
              linkStyle 1 stroke:#f97316,stroke-width:3px
              click deploy href "https://example.com/deploy" "Open the deploy page"
            """.trimIndent(),
        ),
        Sample(
            "themed", "Source theme: frontmatter themeVariables and a linear curve",
            """
            ---
            title: Themed
            config:
              themeVariables:
                primaryColor: "#fef3c7"
                lineColor: "#b45309"
              flowchart:
                curve: linear
            ---
            flowchart TD
              A[Warm] --> B{Choose}
              B -->|left| C[One]
              B -->|right| D[Two]
              C -.-> E((End))
              D ==> E
            """.trimIndent(),
        ),
    )

    /**
     * A long left-to-right pipeline, far wider than a phone, as in the iOS demo: adapted to the width
     * (the default) it runs down and reads without panning; as authored it pans sideways. Not in
     * [all], which the list screen's rows and the tests index.
     */
    val wide: Sample = Sample(
        "wide", "Wide left to right: readable on a phone",
        """
        flowchart LR
          A[Write the code] --> B[Open a pull request] --> C{Review passes?}
          C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]
          C -->|no| G(Fix the comments) --> B
          F --> H((Done))
        """.trimIndent(),
    )

    /**
     * Entity relationship diagrams: attribute tables with keys and comments, every kind of crow's
     * foot, a self-relationship, aliases, a subgraph and a class. Shown after [wide]; not in [all],
     * which the list screen's rows and the tests index.
     */
    val er: List<Sample> = listOf(
        Sample(
            "er", "Entity relationship: a shop's tables",
            """
            erDiagram
              CUSTOMER ||--o{ ORDER : places
              CUSTOMER {
                string id PK
                string name
                string email UK "used to sign in"
              }
              ORDER ||--|{ LINE-ITEM : contains
              ORDER {
                int number PK
                string customerId FK
                date placed
              }
              LINE-ITEM }o--|| PRODUCT : "refers to"
              LINE-ITEM {
                string sku FK
                int quantity
              }
              PRODUCT {
                string sku PK
                List~string~ tags
              }
            """.trimIndent(),
        ),
        Sample(
            "er-org", "Entity relationship: left to right, a self-relationship and a subgraph",
            """
            erDiagram
              direction LR
              emp[Employee] {
                int id PK
                int managerId FK
              }
              emp |o--o{ emp : manages
              emp }|..|| dept : "works in"
              subgraph org [Organisation]
                dept[Department]
                team[Team]
                dept ||--o{ team : has
              end
              classDef warm fill:#fff7ed,stroke:#ea580c,color:#7c2d12
              class dept warm
            """.trimIndent(),
        ),
    )

    /** Typed out character by character by the demo's Stream button. */
    val streaming: Sample = Sample(
        "stream", "Streaming: typed out as a chat reply would arrive",
        """
        flowchart TD
          Q[User asks a question] --> R(Model drafts a reply)
          R --> D{Needs a diagram?}
          D -->|yes| M([Stream Mermaid text])
          M --> V((Draw as statements complete))
          D -- no --> T[Plain text]
          V --> T
        """.trimIndent() + "\n",
    )

    /** A source with an error, for the failed state. */
    val broken: Sample = Sample("broken", "Failed state: not a flowchart", "sequenceDiagram\n  Alice->>Bob: Hi")

    /** The long-list screen's rows: the samples above in turn, each with a row number node so no two are alike. */
    val list: List<Sample> = (1..30).map { i ->
        val base = all[(i - 1) % all.size]
        Sample("row$i", "$i. ${base.title}", base.source + "\n  A --> R$i[Row $i]")
    }
}
