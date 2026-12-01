"""Uncharged-work candidates for the `charts` group: xychart, radar, quadrant, pie, sankey, packet, gitgraph.

Run as a script to write each source to ../<short_name>.mmd (next to BRIEF.md).
"""
import os
import string

LIMIT = 50_000


def _packet(bits, label, bit_width=1000, bits_per_row=4096):
    # bitsPerRow 4096 as authored; bitWidth 1000 makes every row wider than a phone, so the adaptive
    # scene (PacketScene.rowBits) packs again at 1 bit a row: 4096 pieces for each parse piece, each
    # measuring the field's whole label again.
    return (
        "---\nconfig:\n  packet:\n"
        f"    bitsPerRow: {bits_per_row}\n    bitWidth: {bit_width}\n"
        "---\npacket\n"
        f'0-{bits - 1}: "{label}"\n'
    )


def packet_resplit_long_label():
    # 100 parse pieces (4096 bits each) -> 409,600 one-bit pieces, each measuring a 2,000-unit label.
    return _packet(4096 * 100, "x" * 2000)


def packet_resplit_newline_label_oom():
    # The label is 1,000 lines: each of the 24,576 pieces' measurement holds 1,000 lines -> heap exhausted.
    return _packet(4096 * 6, "x\n" * 1000)


def packet_resplit_full_oom():
    # 2,000 parse pieces (the node limit) -> 8,192,000 one-bit pieces (16.4M units, under the 50M budget):
    # the piece list and its 3 requests a piece exhaust a 2 GB heap even with a 1-character label.
    return _packet(4096 * 2000, "x")


def gitgraph_lexer_unclosed_string():
    # GitGraphLexer.string(): from every '"' the scan runs over the escaped '\"' pairs to the end of the
    # input and fails; the next '"' (two characters on) scans again: n^2/8 steps, no units.
    head = "gi" + "tGraph\n"
    return head + '"\\' * ((LIMIT - 20 - len(head)) // 2)


def sankey_prefix_suffix_per_node():
    # `prefix` and `suffix` (config, any length) are joined into every node's label text (labelText,
    # then displayText, then cut to 2,000 by TextRequest) and every node's and link's spoken text.
    body = "".join(f"a{i},b{i},1\n" for i in range(500))
    budget = LIMIT - 10 - len(body) - 120
    half = budget // 2
    fm = "---\nconfig:\n  sankey:\n    prefix: '" + "p" * half + "'\n    suffix: '" + "s" * half + "'\n---\n"
    return fm + "sankey-beta\n" + body


def radar_named_entry_indexof():
    # RadarParser.curves(): for each axis, named.indexOf(axis) over the curve's entries; 2,000 axes all
    # named `a`, one curve with ~11,500 junk entries before its `a` -> ~23M string compares, 9 units.
    axis = "axis " + ",".join(["a"] * 2000) + "\n"
    head = "radar-beta\nticks 0\n" + axis + "curve c{"
    tail = "a 1}\n"
    junk = (LIMIT - 10 - len(head) - len(tail)) // 4
    return head + "z 1," * junk + tail


def radar_spoken_axis_label():
    # RadarScene's spoken text: each curve names every axis label in full (model text, before any cut):
    # 1,999 curves x one ~38,000-unit axis label = ~76M characters copied for ~2,000 units.
    curves = "curve " + ",".join(f"c{i}{{1}}" for i in range(1999)) + "\n"
    head = "radar-beta\n"
    label = LIMIT - 10 - len(head) - len(curves) - 20
    return head + 'axis a["' + "x" * label + '"]\n' + curves


def xychart_spoken_category():
    # XyChartScene.draw: every bar's spoken text repeats its category in full; 1,990 one-value series over
    # one 33,500-unit category = ~67M characters for ~6,000 units.
    return "xychart-beta\nx-axis [" + "a" * 33500 + "]\n" + "bar [1]\n" * 1990


def _name(i, w=3):
    s = ""
    for _ in range(w):
        s = string.ascii_lowercase[i % 26] + s
        i //= 26
    return s


def quadrant_classdef_indexof():
    # QuadrantParser: each classDef looks its name up with classNames.indexOf (O(C^2) for C classDefs,
    # one unit each).
    head = "quadrantChart\n"
    out = [head]
    total = len(head)
    i = 0
    while True:
        line = f"classDef {_name(i)} radius:1\n"
        if total + len(line) > LIMIT - 10:
            break
        out.append(line)
        total += len(line)
        i += 1
    return "".join(out)


def sources():
    return [
        ("packet-resplit-long-label", packet_resplit_long_label()),
        ("packet-resplit-newline-label-oom", packet_resplit_newline_label_oom()),
        ("packet-resplit-full-oom", packet_resplit_full_oom()),
        ("gitgraph-lexer-unclosed-string", gitgraph_lexer_unclosed_string()),
        ("sankey-prefix-suffix-per-node", sankey_prefix_suffix_per_node()),
        ("radar-named-entry-indexof", radar_named_entry_indexof()),
        ("radar-spoken-axis-label", radar_spoken_axis_label()),
        ("xychart-spoken-category", xychart_spoken_category()),
        ("quadrant-classdef-indexof", quadrant_classdef_indexof()),
    ]


def _utf16_len(s):
    return len(s.encode("utf-16-le")) // 2
