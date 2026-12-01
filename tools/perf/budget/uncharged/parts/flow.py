"""Flowchart and platform-measurer candidates.

Checked and dropped (Pele charges them in proportion, ~2,000-17,000 ms per million units on a cold
JVM, or far below): 500 parallel edges, 500 self-loops, 500 labelled parallel edges, 490 edges into a
64-deep subgraph nest, and `linkStyle 0,0,0,...` with thousands of declarations.
"""

import os

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def sources():
    out = []
    # FlowParser.addClassDef: every declaration is appended once per id, and an id may repeat:
    # `classDef a,a,...(K) d1,...,dD` gives class a K x D declarations, which a node of the class then
    # compiles (ElementStyles.compile) and resolves (ElementStyles.resolve). Memory grows as K x D too.
    k, d = 6_000, 6_000
    out.append(("flowchart-classdef-repeated-ids",
                "flowchart TD\nclassDef " + ",".join(["a"] * k) + " " + ",".join(["x:1"] * d) + "\nA:::a\n"))
    # FlowParser.commitClick: LinkUrl.format (sanitize, decode rounds, WHATWG serialize) of the whole
    # link once per id, and ids may repeat: K ids x L-unit link. The id list is one token.
    out.append(("flowchart-click-repeated-ids-long-link",
                "flowchart TD\nA\nclick " + ",".join(["A"] * 12_000) + ' href "https://a.example/' + "%2541" * 5_000 + '"\n'))
    # Platform measurers (Android StaticLayoutTextMeasurer.breaks, CoreTextMeasurer.breaks) measure the
    # prefix to every break opportunity when the adaptive planner asks for breaks: O(len^2) per request,
    # 1 unit. One-letter words maximise break opportunities. Linear in TestTextMeasurer, so the JVM
    # probe shows nothing; time it on a device.
    labels = [(f"{i} " + "a " * 1_000)[:1_990] for i in range(24)]
    out.append(("flowchart-reportbreaks-one-letter-words",
                "flowchart LR\n" + "".join(f'n{i}["{t}"]\n' for i, t in enumerate(labels)) + "".join(f"n{i}-->n{i + 1}\n" for i in range(23))))
    return out
