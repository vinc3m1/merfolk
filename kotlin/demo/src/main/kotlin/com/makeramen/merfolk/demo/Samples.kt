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
     * State diagrams: composite states with concurrent regions, a note and labelled transitions; and a
     * left-to-right one with a fork, a join, a choice and a classDef, which runs down on a phone. Not in
     * [all], which the list screen's rows and the tests index.
     */
    val states: List<Sample> = listOf(
        Sample(
            "state", "State diagram: composite states, regions, a note",
            """
            stateDiagram-v2
              [*] --> A
              A : Idle
              A --> Working : start
              state Working {
                [*] --> Fetching
                Fetching --> Parsing : data
                --
                [*] --> Logging
              }
              Working --> Done : finish
              Working --> A : cancel
              note right of Done : All work saved
              Done --> [*]
            """.trimIndent(),
        ),
        Sample(
            "stateLr", "State diagram: fork, join and choice, left to right",
            """
            stateDiagram-v2
              direction LR
              [*] --> A
              A : Order
              state split <<fork>>
              A --> split
              split --> Pack
              split --> Bill
              state merge <<join>>
              Pack --> merge
              Bill --> merge
              state paid <<choice>>
              merge --> paid
              paid --> Ship : paid
              paid --> Cancel : refused
              classDef warn fill:#fee2e2,stroke:#dc2626,color:#7f1d1d
              class Cancel warn
              Ship --> [*]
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
     * Class diagrams: classes with members and methods, generics, annotations, every relation marker,
     * cardinalities, a namespace, a note and a lollipop interface. Not in [all], which the list
     * screen's rows and the tests index; shown after [wide], as in the iOS demo.
     */
    val classes: List<Sample> = listOf(
        Sample(
            "classes", "Class diagram: members, generics, relations and a namespace",
            """
            classDiagram
              namespace Shapes {
                class Shape {
                  <<interface>>
                  +area() double
                  +name String
                }
                class Circle {
                  -double radius
                  +area() double
                }
              }
              class Square~T~ {
                -List~T~ points$
                +add(T point) bool*
              }
              Shape <|.. Circle : implements
              Shape <|.. Square
              Canvas "1" *-- "many" Shape : draws
              Canvas o-- Layer
              Canvas ..> Renderer : uses
              Renderer --() Drawable
              note for Canvas "Owns every shape\nit draws"
            """.trimIndent(),
        ),
        Sample(
            "classes-lr", "Class diagram left to right: a domain model",
            """
            classDiagram
              direction LR
              Customer "1" --> "*" Order : places
              Order *-- "1..*" LineItem
              LineItem --> Product
              Order --> Payment
              class Payment {
                <<abstract>>
                +amount Money
                +pay()*
              }
              CardPayment --|> Payment
              Invoice ..> Order : bills
            """.trimIndent(),
        ),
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

    /**
     * Pie charts: Mermaid's docs example with its values in the legend, and a donut with its legend
     * below, a highlighted slice and the percentages nearer the middle. Shown after [er]; not in [all].
     */
    val pie: List<Sample> = listOf(
        Sample(
            "pie", "Pie: pets adopted by volunteers",
            """
            pie showData
              title Pets adopted by volunteers
              "Dogs" : 386
              "Cats" : 85
              "Rats" : 15
            """.trimIndent(),
        ),
        Sample(
            "pie-donut", "Pie: a donut, its legend below and one slice highlighted",
            """
            ---
            config:
              pie:
                donutHole: 0.45
                legendPosition: bottom
                textPosition: 0.72
                highlightSlice: Sleep
            ---
            pie title What koalas do in a day
              accTitle: A koala's day
              accDescr: Most of it is sleep
              "Sleep" : 20
              "Eat" : 3
              "Roam" : 1
            """.trimIndent(),
        ),
    )

    /**
     * Mindmaps and timelines: a mindmap with every node shape, Markdown and an icon; a timeline with
     * sections across, and one running down. Shown after [er]; not in [all], which the list screen's
     * rows and the tests index.
     */
    val mindmapsAndTimelines: List<Sample> = listOf(
        Sample(
            "mindmap", "Mindmap: branches both sides, every node shape",
            """
            mindmap
              root((Mobile app))
                Goals
                  Ship 1.0
                  Grow to **10k** users
                Risks
                  Budget))tight((
                  Timeline slips
                  ::icon(fa fa-clock)
                People
                  Design[Design]
                  Engineering
                    iOS
                    Android
                Ideas)Cloud sync(
                  {{Offline first}}
            """.trimIndent(),
        ),
        Sample(
            "timeline", "Timeline: sections, periods and their events",
            """
            timeline
              title England's History Timeline
              section Stone Age
                7600 BC : Britain's oldest known house was built in Orkney, Scotland
                6000 BC : Sea levels rise and Britain becomes an island.
              section Bronze Age
                2300 BC : People arrive from Europe and settle in Britain.
                        : They bring farming and metalworking.
                2200 BC : The last major building works are completed at Stonehenge.
            """.trimIndent(),
        ),
        Sample(
            "timeline-td", "Timeline running down (timeline TD)",
            """
            timeline TD
              title Releases
              section Beta
                March : Private beta
                June : Public beta : Feedback round
              section Launch
                September : 1.0
                December : 1.1 : Widgets
            """.trimIndent(),
        ),
    )

    /**
     * Git graphs: branches, merges with tags, every commit type and a cherry-pick, left to right
     * (turned to run down on a phone) and top to bottom. Shown after [er]; not in [all].
     */
    val git: List<Sample> = listOf(
        Sample(
            "git", "Git graph: a release with a hotfix and a cherry-pick",
            """
            gitGraph
              commit id: "init"
              commit id: "setup" tag: "v0.1"
              branch develop
              checkout develop
              commit id: "feat-a"
              commit id: "feat-b" type: HIGHLIGHT
              checkout main
              merge develop tag: "v1.0"
              branch hotfix
              commit id: "fix" type: REVERSE
              checkout main
              merge hotfix id: "release" tag: "v1.0.1"
              checkout develop
              commit id: "feat-c"
              cherry-pick id: "fix"
            """.trimIndent(),
        ),
        Sample(
            "git-tb", "Git graph: top to bottom, parallel commits",
            """
            ---
            config:
              gitGraph:
                parallelCommits: true
            ---
            gitGraph TB:
              commit id: "1"
              branch feature
              commit id: "2"
              checkout main
              commit id: "3" tag: "rc"
              checkout feature
              commit id: "4"
              checkout main
              merge feature id: "ship"
            """.trimIndent(),
        ),
    )

    /**
     * A user journey (Mermaid's row of tasks; stacked as cards on a phone), a quadrant chart (fitted to a
     * phone's width), two XY charts (laid out at a phone's width, crowded labels turned), a radar chart
     * (its legend below on a phone), an architecture diagram (its grid tightened on a phone) and a packet
     * diagram (its rows split to fewer bits on a phone). Shown after [er]; not in [all], which the list
     * screen's rows and the tests index.
     */
    val charts: List<Sample> = listOf(
        Sample(
            "journey", "User journey: sections, scores and people",
            """
            journey
              title A day of work
              section Go to work
                Make tea: 5: Me
                Go upstairs: 3: Me
                Do work: 1: Me, Cat
              section Go home
                Go downstairs: 5: Me
                Sit down: 4: Me, Cat
            """.trimIndent(),
        ),
        Sample(
            "quadrant", "Quadrant chart: axes, quadrants and styled points",
            """
            quadrantChart
              title Reach and engagement of campaigns
              x-axis Low Reach --> High Reach
              y-axis Low Engagement --> High Engagement
              quadrant-1 We should expand
              quadrant-2 Need to promote
              quadrant-3 Re-evaluate
              quadrant-4 May be improved
              Campaign A: [0.3, 0.6]
              Campaign B: [0.45, 0.23]
              Campaign C: [0.57, 0.69]
              Campaign D: [0.78, 0.34]
              Campaign E: [0.40, 0.34]
              Campaign F: [0.35, 0.78]
              Launch:::big: [0.85, 0.85]
              classDef big color: #ea580c, radius: 9, stroke-color: #7c2d12, stroke-width: 2px
            """.trimIndent(),
        ),
        Sample(
            "xychart", "XY chart: monthly sales, bars and a trend line",
            """
            xychart-beta
              title "Sales Revenue"
              x-axis [jan, feb, mar, apr, may, jun, jul, aug, sep, oct, nov, dec]
              y-axis "Revenue (in $)" 4000 --> 11000
              bar "Sales" [5000, 6000, 7500, 8200, 9500, 10500, 11000, 10200, 9200, 8500, 7000, 6000]
              line "Trend" [5000, 6000, 7500, 8200, 9500, 10500, 11000, 10200, 9200, 8500, 7000, 6000]
            """.trimIndent(),
        ),
        Sample(
            "xychart-horizontal", "XY chart: horizontal bars with point labels",
            """
            xychart-beta horizontal
              title "Downloads by platform"
              x-axis [Android, iOS, Web, Desktop]
              y-axis "Thousands" 0 --> 100
              bar "2025" [82, 64, 40, 18]
              line "2024" [70 "70k", 55 "55k", 46 "46k", 20 "20k"]
            """.trimIndent(),
        ),
        Sample(
            "radar", "Radar chart: two curves over five skills",
            """
            radar-beta
              title Team skills
              axis d["Design"], c["Code"], t["Testing"], o["Ops"], w["Writing"]
              curve a["Alice"]{4, 5, 3, 2, 4}
              curve b["Bob"]{d: 2, c: 3, t: 5, o: 4, w: 3}
              max 5
              ticks 5
            """.trimIndent(),
        ),
        Sample(
            "architecture", "Architecture: groups, services, junctions and arrows",
            """
            architecture-beta
              group api(cloud)[API]
              service db(database)[Database] in api
              service disk1(disk)[Storage] in api
              service disk2(disk)[Storage] in api
              service server(server)[Server] in api
              service gateway(internet)[Gateway]
              junction hub
              db:L -- R:server
              disk1:T -- B:server
              disk2:T -- B:db
              server{group}:L <-[requests]- R:hub
              hub:L -- R:gateway
            """.trimIndent(),
        ),
        Sample(
            "packet", "Packet: a TCP header in rows of bits",
            """
            packet
              title TCP Packet
              0-15: "Source Port"
              16-31: "Destination Port"
              32-63: "Sequence Number"
              64-95: "Acknowledgment Number"
              96-99: "Data Offset"
              100-105: "Reserved"
              106: "URG"
              107: "ACK"
              108: "PSH"
              109: "RST"
              110: "SYN"
              111: "FIN"
              112-127: "Window"
              128-143: "Checksum"
              144-159: "Urgent Pointer"
            """.trimIndent(),
        ),
    )

    /**
     * Sankey diagrams: a household budget (three columns; on a phone drawn as wide as the screen with
     * its labels wrapped) and Mermaid's docs energy flow in part, with outlined labels and a suffix
     * (five columns; on a phone kept as authored, to pan and zoom), then `nodeColors` colours (a CSS
     * name khroma lacks among them) with gradient links and with links in their target's colour. Shown
     * after [charts].
     */
    val sankey: List<Sample> = listOf(
        Sample(
            "sankey", "Sankey: a monthly budget",
            """
            sankey
              Salary,Budget,4000
              Freelance,Budget,1200
              Budget,Housing,1500
              Budget,Food,600
              Budget,Transport,300
              Budget,Savings,1800
              Budget,Fun and games,1000
            """.trimIndent(),
        ),
        Sample(
            "sankey-energy", "Sankey: energy flows, outlined labels",
            """
            ---
            config:
              sankey:
                labelStyle: outlined
                suffix: " TWh"
            ---
            sankey-beta
              Agricultural 'waste',Bio-conversion,124.729
              Bio-conversion,Liquid,0.597
              Bio-conversion,Losses,26.862
              Bio-conversion,Solid,280.322
              Bio-conversion,Gas,81.144
              Biofuel imports,Liquid,35
              Biomass imports,Solid,35
              Coal imports,Coal,11.606
              Coal reserves,Coal,63.965
              Coal,Solid,75.571
              District heating,Industry,10.639
              District heating,Heating and cooling - commercial,22.505
              District heating,Heating and cooling - homes,46.184
              Electricity grid,Over generation / exports,104.453
              Electricity grid,Heating and cooling - homes,113.726
              Electricity grid,H2 conversion,27.14
              Gas,Electricity grid,40
            """.trimIndent(),
        ),
        Sample(
            "sankey-node-colors", "Sankey: node colours, gradient links",
            """
            ---
            config:
              sankey:
                nodeColors:
                  Salary: "#2e7d32"
                  Budget: steelblue
                  Savings: tomato
            ---
            sankey
              Salary,Budget,4000
              Freelance,Budget,1200
              Budget,Housing,1500
              Budget,Food,600
              Budget,Savings,1800
            """.trimIndent(),
        ),
        Sample(
            "sankey-link-target", "Sankey: links in their target's colour",
            """
            ---
            config:
              sankey:
                linkColor: target
                nodeColors:
                  Housing: "#6a1b9a"
                  Savings: tomato
            ---
            sankey
              Salary,Budget,4000
              Freelance,Budget,1200
              Budget,Housing,1500
              Budget,Food,600
              Budget,Savings,1800
            """.trimIndent(),
        ),
    )

    /**
     * Block diagrams: a service map with spans, a space row, a composite, a block arrow and links;
     * and the block shapes with every link kind. Mermaid's grid as written; on a phone the grids are
     * reflowed to fewer columns. Shown after [charts]; not in [all].
     */
    val blocks: List<Sample> = listOf(
        Sample(
            "block", "Block diagram: columns, spans, a composite and links",
            """
            block-beta
              columns 3
              Frontend["Web app"]:2 Mobile(["Mobile app"])
              space:3
              block:services:3
                columns 3
                Gateway{{"API gateway"}} Auth["Auth"] Billing["Billing"]
              end
              space arrow<[" "]>(down) space
              Users[("Users")] Orders[("Orders")] Invoices[("Invoices")]
              Frontend --> Gateway
              Mobile --> Gateway
              Gateway --> Auth
              Billing -- "charges" --> Invoices
              classDef store fill:#ecfeff,stroke:#0891b2
              class Users,Orders,Invoices store
            """.trimIndent(),
        ),
        Sample(
            "block-shapes", "Block diagram: shapes, arrows and link kinds",
            """
            block-beta
              columns 4
              a["Square"] b("Round") c(("Circle")) d>"Flag"]
              e[/"Lean"/] f{"Choice"} g[["Subroutine"]] h(["Stadium"])
              i<["Next"]>(right) j<["Both"]>(x) space k((("Done")))
              a --> b
              b -.-> c
              c ==> d
              g --x h
              style k fill:#dcfce7,stroke:#16a34a
            """.trimIndent(),
        ),
    )

    /**
     * A kanban board (Mermaid's row of columns; one column after another on a phone) and a requirement
     * diagram (Pele's layout of Mermaid's requirement boxes). Shown after [charts]; not in [all], which
     * the list screen's rows and the tests index.
     */
    val boards: List<Sample> = listOf(
        Sample(
            "kanban", "Kanban board: columns, tickets, assignees and priorities",
            """
            kanban
              todo[Todo]
                docs[Create documentation]
                blog[Write the blog post about the new diagram]@{ assigned: 'knsv' }
              doing[In progress]
                renderer[Draw the board on phones]@{ ticket: MC-2038, assigned: 'K.Sveidqvist', priority: 'High' }
              review[Ready for review]
                grammar[Design grammar]@{ priority: 'Very Low', assigned: 'knsv' }
              done[Done]
                db[Update DB function]@{ ticket: MC-2037, assigned: knsv, priority: 'Very High' }
                tests[Create parsing tests]
            """.trimIndent(),
        ),
        Sample(
            "requirement", "Requirement diagram: requirements, elements and relationships",
            """
            requirementDiagram

              requirement test_req {
              id: 1
              text: the test text.
              risk: high
              verifymethod: test
              }

              functionalRequirement test_req2 {
              id: 1.1
              text: the second test text.
              risk: low
              verifymethod: inspection
              }

              element test_entity {
              type: simulation
              }

              element test_entity2 {
              type: word doc
              docRef: reqs/test_entity
              }

              test_entity - satisfies -> test_req2
              test_req - traces -> test_req2
              test_req - contains -> test_entity2
              test_req <- copies - test_entity2
            """.trimIndent(),
        ),
    )

    /**
     * C4 diagrams: a system context and a container diagram, in Mermaid's rows (wrapped to a phone's
     * width). Shown after [boards]; not in [all].
     */
    val c4: List<Sample> = listOf(
        Sample(
            "c4-context", "C4 context: people, systems, a boundary and relationships",
            """
            C4Context
              title System Context diagram for Internet Banking System
              Enterprise_Boundary(b0, "Bank") {
                Person(customer, "Banking Customer", "A customer of the bank, with personal bank accounts.")
                System(banking, "Internet Banking System", "Allows customers to view their accounts and make payments.")
                SystemDb_Ext(mainframe, "Mainframe Banking System", "Stores the core banking information.")
              }
              System_Ext(mail, "E-mail system", "The internal Microsoft Exchange e-mail system.")
              Rel(customer, banking, "Uses")
              Rel(banking, mainframe, "Reads and writes", "XML/HTTPS")
              Rel(banking, mail, "Sends e-mails", "SMTP")
              Rel_Back(customer, mail, "Sends e-mails to")
              UpdateRelStyle(customer, banking, ${"$"}textColor="blue", ${"$"}lineColor="blue")
            """.trimIndent(),
        ),
        Sample(
            "c4-container", "C4 containers: a database, a queue and technologies",
            """
            C4Container
              title Containers of the Internet Banking System
              Person(customer, "Customer", "A customer of the bank")
              Container_Boundary(c1, "Internet Banking") {
                Container(spa, "Single-Page App", "JavaScript, Angular", "The banking functions in the browser")
                Container(api, "API Application", "Java, Spring MVC", "Banking functions over a JSON API")
                ContainerDb(db, "Database", "SQL Database", "Users, hashed credentials, access logs")
                ContainerQueue(events, "Events", "Kafka", "Account events")
              }
              System_Ext(bank, "Mainframe Banking System", "The core banking information")
              Rel(customer, spa, "Uses", "HTTPS")
              BiRel(spa, api, "Calls", "JSON/HTTPS")
              Rel(api, db, "Reads from and writes to", "JDBC")
              Rel(api, events, "Publishes to")
              Rel(api, bank, "Uses", "XML/HTTPS")
              UpdateLayoutConfig(${"$"}c4ShapeInRow="2", ${"$"}c4BoundaryInRow="1")
            """.trimIndent(),
        ),
    )

    /** An info diagram: the Mermaid version merfolk follows, as Mermaid draws its own. Shown after [c4]; not in [all]. */
    val info: List<Sample> = listOf(
        Sample("info", "Info: the Mermaid version merfolk follows", "info showInfo\n"),
    )

    /**
     * An Ishikawa (fishbone) diagram: Mermaid's fishbone, an outline running down on a phone. Shown after
     * [info]; not in [all].
     */
    val ishikawa: List<Sample> = listOf(
        Sample(
            "ishikawa", "Ishikawa diagram: an effect and its causes, as a fishbone",
            """
            ishikawa
              Blurry Photo
              Process
                Out of focus
                Shutter speed too slow
                Protective film not removed
              User
                Shaky hands
              Equipment
                Lens
                  Inappropriate lens
                  Dirty lens
                Sensor
                  Damaged sensor
              Environment
                Subject moved too quickly
                Too dark
            """.trimIndent(),
        ),
    )

    /**
     * An event modeling diagram: Mermaid's swimlanes along a timeline, turned to run down a phone.
     * Shown after [ishikawa]; not in [all].
     */
    val eventModeling: List<Sample> = listOf(
        Sample(
            "eventmodeling", "Event modeling: a checkout's screens, commands, events and read models",
            """
            eventmodeling
              tf 01 ui CartScreen
              tf 02 cmd AddItem `json` { "sku": "A-42", "quantity": 1 }
              tf 03 evt ItemAdded
              tf 04 rmo CartItems ->> 03
              tf 05 cmd Checkout
              tf 06 evt PaymentRequested
              tf 07 pcr PaymentGateway ->> 06
              tf 08 evt PaymentSettled
            """.trimIndent(),
        ),
    )

    /**
     * Treemaps: a budget in sections and a flat list with classes, in d3's squarified tiles (laid out
     * narrower and taller on a phone). Shown after [eventModeling]; not in [all].
     */
    val treemaps: List<Sample> = listOf(
        Sample(
            "treemap-budget", "Treemap: a budget by department and team",
            """
            treemap
              title Engineering budget, k$
              "Platform"
                "Infrastructure": 420
                "Developer tools": 180
                "Security": 150
              "Product"
                "Mobile": 380
                "Web": 310
                "Design": 120
              "Research"
                "Models": 260
                "Data": 140
            """.trimIndent(),
        ),
        Sample(
            "treemap-classes", "Treemap: classes and a currency format",
            """
            ---
            config:
              treemap:
                valueFormat: "$0,0"
            ---
            treemap
              "Revenue"
                "Subscriptions": 1250000:::strong
                "Services": 480000
                "Hardware": 210000:::weak
                "Licences": 95000
              classDef strong fill:#2e7d32,color:#ffffff,stroke:#1b5e20
              classDef weak fill:#ffcdd2,stroke:#c62828,stroke-dasharray:4 2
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

    /**
     * Sequence diagrams, as in the iOS demo: a conversation with every kind of statement, taller than a
     * phone's screen so the participant row stays pinned while it scrolls (the Transcript chip lists
     * the messages instead), and the participant types in boxes. Not in [all], which the tests index.
     */
    val sequence: List<Sample> = listOf(
        Sample(
            "sequence", "Sequence: a checkout, with blocks, notes and activations",
            """
            sequenceDiagram
              autonumber
              actor C as Customer
              participant W as Web shop
              participant P as Payments
              participant S as Warehouse
              C->>+W: Check out the basket
              W->>+P: Authorise the card
              P-->>-W: Authorised
              Note over W,P: The card is charged only when the order ships
              alt everything in stock
                W->>S: Reserve the items
                S-->>W: Reserved
                W-->>C: Order confirmed
              else something is missing
                W-->>C: Sorry, one item is out of stock
              end
              loop until delivered
                S->>S: Track the parcel
              end
              S-)C: Delivered
              W-->>-C: Receipt
            """.trimIndent(),
        ),
        Sample(
            "sequence-types", "Sequence: participant types in boxes",
            """
            sequenceDiagram
              box Aqua Front end
                actor U as User
                participant App@{ "type": "boundary" }
              end
              box rgb(255, 240, 220) Back end
                participant API@{ "type": "control" }
                participant DB@{ "type": "database" }
                participant Q@{ "type": "queue" }
              end
              U->>App: Tap "Save"
              App->>API: PUT /notes/42
              API->>DB: UPDATE notes
              API--)Q: note.saved
              API-->>App: 200 OK
            """.trimIndent(),
        ),
    )

    /**
     * Gantt charts, as in the iOS demo: a release plan with sections, done, active and critical tasks,
     * dependencies, milestones and weekends left out; and a sprint by the hour with a vertical marker
     * and a link. On a phone the task names stay pinned on the left while the timeline pans. Drawn
     * with the clock at [ganttNow], so the today line is in the same place on every run. Not in [all],
     * which the list screen's rows and the tests index.
     */
    val gantt: List<Sample> = listOf(
        Sample(
            "gantt", "Gantt: a release plan, with dependencies and a today line",
            """
            gantt
              title Release 2.0
              dateFormat YYYY-MM-DD
              excludes weekends
              section Design
                Research          :done, research, 2026-11-02, 5d
                Wireframes        :done, wires, after research, 4d
                Visual design     :active, visual, after wires, 6d
              section Build
                Parser            :crit, active, parser, 2026-11-12, 8d
                Renderer          :crit, renderer, after parser, 10d
                Phone layout      :phone, after visual, 7d
              section Ship
                Beta              :milestone, beta, after renderer, 0d
                Store review      :review, after beta, 3d
                Launch            :milestone, after review, 0d
            """.trimIndent(),
        ),
        Sample(
            "gantt-sprint", "Gantt: a sprint by the hour, with a vertical marker",
            """
            gantt
              title Sprint 48
              dateFormat YYYY-MM-DD HH:mm
              axisFormat %a %d
              tickInterval 1day
              section Team A
                Planning          :done, plan, 2026-11-16 09:00, 3h
                Search API        :active, search, after plan, 2d
                Code freeze       :vert, freeze, 2026-11-19 17:00, 0h
              section Team B
                Onboarding flow   :crit, onboard, 2026-11-16 13:00, 3d
                Release notes     :notes, after onboard, 1d
                Demo              :milestone, 2026-11-20 15:00, 0h
              click search href "https://example.com/search"
            """.trimIndent(),
        ),
    )

    /**
     * The clock the demo gives every view: 2026-11-18T12:00Z, inside both Gantt charts. merfolk never
     * reads the clock; an app passes `System.currentTimeMillis()`.
     */
    const val ganttNow: Long = 1_795_003_200_000L

    /** A source with an error, for the failed state. */
    val broken: Sample = Sample("broken", "Failed state: not a diagram merfolk draws", "venn-beta\n  set A")

    /** The long-list screen's rows: the samples above in turn, each with a row number node so no two are alike. */
    val list: List<Sample> = (1..30).map { i ->
        val base = all[(i - 1) % all.size]
        Sample("row$i", "$i. ${base.title}", base.source + "\n  A --> R$i[Row $i]")
    }
}
