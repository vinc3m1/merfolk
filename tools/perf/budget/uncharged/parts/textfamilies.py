"""Uncharged-work candidates for the text families (sequence, timeline, journey, kanban, mindmap).

Each source stays within the brief's input limits (<= 50,000 UTF-16 units) and parses without errors
in lenient mode. Run as a script to write each source to the scratchpad's uncharged/ directory.
"""
import itertools
import os
import string

LIMIT = 50_000


def _utf16_len(s):
    return len(s.encode("utf-16-le")) // 2


def journey_legend_charbreak():
    # One actor name: 50 'a's (wider than the legend's 360 at 14px), then combining marks (zero width).
    # legendLines breaks the "word" one character at a time: each step concatenates onto a growing
    # string and measures it (1 unit), so the concatenation is O(len^2) and each request measures ~2000 units.
    hdr = "journey\n  title T\n  section S\n    Task: 5: "
    n = LIMIT - len(hdr) - 60
    return hdr + "a" * 50 + "́" * n + "\n"


def kanban_ticket_dollar_expand():
    # JS String.replace's "$`" pattern in a ticket inserts the base URL's prefix once per pair, so each
    # card's link is (ticket length / 2) x (prefix length) characters, built and then sanitized
    # (several full passes) per card, for 1 unit per card.
    P, T, C = 24000, 600, 38
    url = "https://e.x/" + "a" * P + "#TICKET#"
    s = f"---\nconfig:\n  kanban:\n    ticketBaseUrl: '{url}'\n---\nkanban\n  todo[Todo]\n"
    for c in range(C):
        s += f"    c{c}[C]@{{ ticket: \"{'$`' * (T // 2)}\" }}\n"
    return s


def kanban_ticket_sanitize_per_card():
    # A long ticketBaseUrl with no #TICKET# is every card's link: LinkUrl.sanitize runs over the whole
    # URL once per card. Nested "&#38;" makes its decode loop run its 33 rounds (about 10 passes each).
    P, C, nest = 20000, 1980, 40
    url = "https://e.x/" + "&" + "#38;" * nest + "a" * P
    s = f"---\nconfig:\n  kanban:\n    ticketBaseUrl: '{url}'\n---\nkanban\ntodo\n"
    s += " a@{ticket: x}\n" * C
    return s


def sequence_transcript_block_scan():
    # The transcript's block end scans every element so far and builds "block:<n>" for each:
    # O(blocks x elements). Thousands of 'else' dividers are elements and have no count limit.
    s = "sequenceDiagram\nA->B:x\nalt\n"
    B = 999
    D = (LIMIT - len(s) - 4 - 9 * B) // 5
    return s + "else\n" * D + "end\n" + "loop\nend\n" * B


def sequence_participant_lookup():
    # SequenceModel.participant(id) is a linear scan, called twice per message label: 2000 participants,
    # then ~4000 self-messages to the last one.
    ids = ["".join(t) for t in itertools.islice(itertools.product(string.ascii_lowercase, repeat=3), 2000)]
    s = "sequenceDiagram\n"
    for k in range(0, 2000, 2):
        s += f"{ids[k]}->{ids[k + 1]}:\n"
    z = ids[-1]
    line = f"{z}->{z}:\n"
    while len(s) + len(line) <= LIMIT - 10 and s.count("\n") < 4991:
        s += line
    return s


def sequence_activation_settle():
    # Ending an old activation scans and settles every activation opened after it: O(K x N). The
    # participants are declared: an activation of an undeclared one opens nothing (the first version
    # of this input, 2026-12-01, did not, and drove only the parse).
    K, N = 1040, 2270
    return ("sequenceDiagram\nparticipant a\nparticipant b\n" + "activate a\n" * K + "activate b\n" * N + "deactivate a\n" * K)[:LIMIT]


def mindmap_spaceline_hascomment():
    # A blank-line statement followed by a non-stop token calls hasComment, whose indexOf("%%")
    # scans to the end of the text when no "%%" follows: O(n) per statement, O(n^2) in all.
    rep = ":::%\n:::\n \n"
    s = "mindmap\nroot\n"
    return s + rep * ((LIMIT - len(s)) // len(rep))


def sources():
    out = [
        ("journey-legend-charbreak", journey_legend_charbreak()),
        ("kanban-ticket-dollar-expand", kanban_ticket_dollar_expand()),
        ("kanban-ticket-sanitize-per-card", kanban_ticket_sanitize_per_card()),
        ("sequence-transcript-block-scan", sequence_transcript_block_scan()),
        ("sequence-participant-lookup", sequence_participant_lookup()),
        ("sequence-activation-settle", sequence_activation_settle()),
        ("mindmap-spaceline-hascomment", mindmap_spaceline_hascomment()),
    ]
    for name, src in out:
        assert _utf16_len(src) <= LIMIT, (name, _utf16_len(src))
    return out
