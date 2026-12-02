# Markdown fences: splitting a message into text and diagrams

- **Date**: 2026-11-30T07:02-08:00
- **Status**: accepted; written before the code
- **Revised**: 2026-12-01T01:56-08:00 (setext heading underlines end their paragraph; the text after a diagram in a list item ends where a line leaves the item; an empty line after a lone `\r` keeps its own line break; found by the [second pass over implicit state machines](../research/2026-12-01-implicit-state-machines-second-pass.md)); 2026-12-01T09:51-08:00 (a paragraph of only link reference definitions takes no setext underline, found by a differential fuzz against commonmark.js); 2026-12-01T10:04-08:00 (the text after a diagram in a list item keeps a lazy underline the paragraph's text and its tabs' widths); 2026-12-01T20:39-08:00 (a last line with no line break, empty once its indentation or markers are off, is a line break, found by the differential fuzz against commonmark.js); 2026-12-01T20:41-08:00 (a lazy underline after a `>` with no space is written 5 columns in, as the marker takes one, found by the same fuzz); 2026-12-01T21:06-08:00 (a line whose indentation past its block's start decides what it is, a fence's line that would close it or a code line leaving an item, has that indentation's tabs written as spaces where their width changes); 2026-12-01T21:22-08:00 (a lazy line under items opened after the diagram, indented for some of them but not all, is written past all of them, found by the same fuzz)
- **Evidence**: section 6 of the [API review by use case](../research/2026-11-29-api-use-case-review.md) (the splitter is a copy-paste helper with a confirmed bug) and section 5 (diagnostics carry ranges a host wants to show in the message)

## The problem

Every chat app that shows Markdown replies cuts each message into Markdown text and ```` ```mermaid ```` fences, on every token while it streams, and draws the fences with merfolk's views. Today each app copies a helper from [the recipes](../recipes/README.md), and the helper is wrong in ways a model's replies hit:

- A ```` ```mermaid ```` example inside a ```` ````markdown ```` fence (four backticks) is split out, leaving the outer fence dangling, so the rest of the message is drawn as code.
- An info string `Mermaid` (capital M) is not a diagram.
- A fence inside a list item or a block quote stays code text. Models nest diagrams in numbered steps often.
- It has no stable id per diagram to use as the view's content id, and no way to map a diagnostic's range from `validate` or a view back into the message.
- CRLF line endings break it (the opener's info string keeps its `\r`).

## The API

One call in each core, ported line by line (Kotlin `api/MermaidMarkdown.kt`, Swift `Api/MermaidMarkdown.swift`), stable tier.

| | Kotlin (`com.makeramen.merfolk.core`) | Swift (`MerfolkCore`) |
|---|---|---|
| The call | `MermaidMarkdown.split(markdown: String, isComplete: Boolean = true): List<MarkdownPart>` (an `object`; `@JvmStatic`, `@JvmOverloads`) | `MermaidMarkdown.split(_ markdown: String, isComplete: Bool = true) -> [MarkdownPart]` (an `enum` with no cases) |
| A part | `sealed class MarkdownPart`, with `range: SourceRange` | `enum MarkdownPart: Hashable, Sendable`, with `var range: SourceRange` |
| Markdown text | `MarkdownPart.Text`: `markdown: String`, `range` | `case text(MarkdownPart.Text)`: `markdown`, `range` |
| A mermaid fence | `MarkdownPart.Diagram`: `source: String`, `isComplete: Boolean`, `index: Int`, `range` | `case diagram(MarkdownPart.Diagram)`: `source`, `isComplete`, `index`, `range` |
| Map a place in `source` to the message | `diagram.messageOffset(sourceOffset: Int): Int`, `diagram.messageRange(range: SourceRange): SourceRange` | `diagram.messageOffset(_:) -> Int`, `diagram.messageRange(_:) -> SourceRange` |

- `isComplete` (the call's) is the message's: false while it is still arriving, then true once.
- `source` is the fence's body: the lines between the opening and the closing fence, each with its line ending, with the indentation and the container markers (below) taken off. It is what a view's `setSource` takes.
- `Diagram.isComplete` is true when the fence has closed (a closing fence, or the end of the list item or block quote it is in), or when the whole message is complete. Pass it as the view's `isComplete`: a diagram that has closed finishes (and shows its errors) before the message ends.
- `index` is the fence's place among the message's mermaid fences, 0 for the first. A fence keeps its index as the message grows, so `"$messageId-${part.index}"` is the view's content id.
- `range` is where the part is in the message, in the form a diagnostic's range has: UTF-16 offsets (end exclusive) and 1-based lines and columns. A diagram's range runs from the start of its opening fence's line to the end of its closing fence's line, line ending included. The parts are in message order and do not overlap; between them are only the left-out blank texts and, at the end, a held-back line (below).
- `messageOffset` and `messageRange` map an offset or a `SourceRange` in `source` (a diagnostic of `validate`, `parse` or a view's failure) to the same place in the message, lines and columns included. A body line is a piece of one message line, with its start cut, so one start offset per body line maps every offset exactly; an offset outside `source` is clamped to it.

Text parts that are only spaces, tabs and line breaks are left out. Two fences with only a blank line between them give two diagrams and no text.

### Why these names, and not the suggested ones

The task suggested `key` and a `bodyOffset` with the body's first line. `index` says what the number is (the n-th fence) and is used the same way. A single body offset cannot map a diagnostic in a fence inside a list item or a block quote, where every body line has lost its indentation or its `>`: the second line's offset is no longer the first line's plus a length. So the mapping is two functions on the part, which hold one entry per body line.

`MarkdownPart.Diagram` and `MarkdownPart.Text` are nested, so neither clashes with Compose's or SwiftUI's `Text` in a host's file.

## The rules

Fenced code blocks as [CommonMark 0.31](https://spec.commonmark.org/0.31.2/#fenced-code-blocks) has them, in the containers CommonMark nests them in, read line by line in one pass (linear in the message's length).

**Lines.** A line ends at `\n`, `\r\n` or a lone `\r`, as in CommonMark and in merfolk's own ranges. A tab moves to the next multiple of 4 columns. Where CommonMark would take only part of a tab as indentation, the splitter takes the whole tab off a body line, so every body line is still a piece of its message line (whitespace in a Mermaid source does not matter); a text line that loses a list item's indentation keeps the rest of such a tab as spaces, as CommonMark does (below). A line that ends with a lone `\r`, followed by one that is empty once its indentation or markers are off, would end in `\r\n` in the body or the text, one line break for two lines: the empty line's `\n` is written as `\r` there, so the lines stay one to one with the message's. And the message's last line, when it has no line break and is empty once its indentation or markers are off (`1. ```mermaid\n   A\n   `, or `>` in a block quote), is still a line in CommonMark, the fence's last and empty one; written as nothing it would be lost, so it is a line break in the body or the text (`\r` after a lone `\r`), whose start and end both map to the message's end. These two are the only places a body line is not a piece of its message line. While the message streams, such a line is held back (below), so only the complete split writes it.

**Fences.**

- An opening fence is 3 or more backticks, or 3 or more tildes, after at most 3 columns of indentation (relative to its container). The rest of the line is the info string; after backticks it must not contain a backtick (else the line is inline code, not a fence).
- The info string's first word, up to a space or tab, compared to `mermaid` without regard to ASCII case, makes a mermaid fence: `mermaid`, `Mermaid`, `MERMAID`, `mermaid title="x"`. `mermaidjs`, `mermaid-js` and `{mermaid}` are not.
- A closing fence uses the same character, is at least as long as the opening one, has at most 3 columns of indentation and nothing after it but spaces and tabs.
- Every fence is followed, whatever its language: a longer outer fence holds shorter inner ones, so a ```` ```mermaid ```` example inside a ```` ````markdown ```` fence is part of that fence's text, and a mermaid fence of four backticks can hold a line of three.
- The body loses as many columns of indentation as the opening fence had, at most, from each line.
- A line indented 4 or more columns cannot open a fence (it is an indented code block, or continues a paragraph).
- An unclosed fence runs to the end of its container or of the message.

**Containers.** Block quotes and list items, nested in any order, as CommonMark reads them:

- A block quote is `>` after at most 3 columns of indentation, and one following space or tab is part of the marker. A line continues it only with its own `>`.
- A list item is `-`, `+` or `*`, or 1 to 9 digits and `.` or `)`, after at most 3 columns of indentation, then 1 to 4 columns of spaces or tabs, after which its content starts; when the line ends after the marker, or 5 or more columns follow it, the content starts one column after the marker. A line continues the item when it is indented at least that far, or is blank (unless the item began with a blank line and nothing has followed it).
- A line of three or more `-`, `*` or `_`, with spaces between, is a thematic break, not a list item.
- An ordered item that starts at a number other than 1, or an empty item, does not interrupt a paragraph.
- A setext heading's underline (a run of `=`, or of `-`, then only spaces and tabs, after at most 3 columns, in the same containers as a paragraph's last line) makes the paragraph a heading, which ends it: an empty item or one numbered 10 may start on the next line. A lone `-` under a paragraph is an underline, not an empty item.
- Except under a paragraph made only of link reference definitions. CommonMark takes the definitions off the paragraph's start before it reads an underline, and makes a heading only of the text left; with none left, `===`, `-` or `--` is the paragraph's text and the paragraph goes on (`---` is then a thematic break). So `[a]: /u`, `===`, `2. x`, a fence indented 4 is one paragraph and no diagram. A definition is a label (`[`, at most 999 units without an unescaped bracket and not only white space, `]`), `:`, a destination (`<…>` on one line, or units up to white space with balanced parentheses), and an optional title (`"…"`, `'…'` or `(…)`, after a space, a tab or a line break), then nothing more on its line; each part may start on the next line, and a title may run over several. A definition whose title has more after it on its line ends with its destination if that is the line's end. The splitter keeps a paragraph's text (each line from its first unit that is not a space or tab) only while its first line starts with `[`, and reads it once, at the first underline. As commonmark.js 0.31 reads definitions, except that tabs count as spaces around their parts, as the spec has it (commonmark.js takes spaces only, so it reads `[a]:\t/u` as text).
- A paragraph's lazy continuation line (one that does not start another block) keeps its containers open.
- A fence inside a container ends when a line does not continue the container (no lazy lines in code). The diagram is then complete.
- The body loses each line's container markers and indentation: `>`, the item's indentation, then the fence's own.
- Text after a fence that closed inside a list item, while the item continues, loses the item's indentation (a block quote's `>` stays). Otherwise a paragraph indented 4 columns after the diagram, common in a nested list, would be read as an indented code block once it is a separate text part. Every other text part is the message's text as written.
- Two things change their meaning once that indentation is gone, and that text is written so that they do not. A tab after it spans other columns from a new start (after `1. `, the tab of a nested `-\t` spans 4 columns, and 3 once the 3 columns before it are gone): on such a line, the tabs up to where its leaf block's text starts (after its markers and indentation; 4 columns in for an indented code block, past the fence's indentation in a fence) are written as the spaces they span in the message, and a tab that runs past that point all of it, as CommonMark makes the rest of a tab it takes in part spaces. A tab inside the block's text (past that point, such as in a code block's line) is kept, so code shows as written: CommonMark's code text is then the same string in the message and in the text part. Its width can still change, and on two kinds of line the indentation past that point decides what the line is: a fence's line that would close the fence but for its indentation (`> ` and a tab spanning 4 columns, which spans 2 once the item's 2 are gone and makes the line the closing fence), and a code line that leaves an item opened after the diagram (6 columns, short of the item's 7, where a tab spanning 2 would span 4 and reach it). On those, when the tabs' widths in the text would put the indentation on the other side of that line (4 columns, or the item's width) than in the message, the whole indentation is written as the spaces it spans in the message, so the line reads as it does there; its code text then has spaces where the message has a tab. Otherwise the tabs stay. And a lazy line, one that continues a paragraph without the item's indentation, is the paragraph's text in the message, as no lazy line can be a setext underline; in the text, where the item is gone, `===` or `--` would make the paragraph a heading. Likewise a lazy line indented 4 columns or more starts no block in the message, but in the text the items opened after the diagram that it is indented for (in order, as many as it reaches) may take all but 1 to 3 of those columns, and a fence, heading, thematic break, block quote or list item would then start. Such a line, when nothing else keeps it lazy there (a missing `>`, or too little indentation for the first item opened after the diagram), is written 4 columns further in, and as many more as the widths of the items opened after the diagram that it falls short of, so that it is in all of them with 4 columns left (5 after a `>` with no space, whose marker takes the first), which a paragraph's line ignores: `This shows X.\n+ \n===` becomes `This shows X.\n+ \n    ===`, one paragraph as in the message. Escaping the `=` would read the same in CommonMark, but adds a character a host's renderer may show; cutting the text before it would make two paragraphs of one.
- That text part ends at the first line, other than a lazy one, that leaves such an item: a later item of the same list, or a line not indented enough. The next text part starts with that line. A host's Markdown library reads each text part on its own, without the list around it, so the cut keeps what follows the item reading as it does in the message: in `1. step, the diagram, "This shows X.", 2. …, 3. …`, the part `2. …\n3. …` is a list that starts at 2, where after `This shows X.` it would be more of that paragraph (an item numbered other than 1 cannot interrupt one); a `---` stays a thematic break instead of making the paragraph a heading; and an open code fence in the item ends with it. A line that leaves only a block quote does not cut the text: its `>` markers are in the text, so the quote reads the same.
- At most 64 containers are open at once; a marker past that is text. This bounds the work on a hostile message (a line of 50,000 nested `- ` items, then 50,000 blank lines) to a constant per line.

Not handled, and read as ordinary lines: HTML blocks (a fence inside `<pre>` or an HTML comment is still a fence) and other extensions' containers (footnotes, admonitions, `:::` blocks).

**Streaming.** With `isComplete` false:

- The last line is *unfinished* while it has no line ending yet, or ends with a lone `\r` at the very end of the text (the first half of `\r\n`).
- An unfinished line is held back, in no part, when it could still change what the message's parts are:
  - outside a fence, when it is, or could still become, an opening mermaid fence: such as `` ` ``, ` `` `, ` ``` `, ` ```mer `, ` ```mermaid `, ` ```Mermaid title `, also after container markers (`- ``` `, `> ~~`). The diagram appears when the line ends;
  - inside a fence, when it is only spaces and tabs, perhaps with a run of the fence's character: it may still become the closing fence, and keeping it out keeps the body clean;
  - when its container markers are missing and the line so far is only spaces and tabs (it may still continue the block quote or the list item).
- Any other unfinished line is used as it is: a text part ends with it, and a body ends with it, without a line break. merfolk's streaming session draws a statement only once its line has ended.
- An unclosed fence at the end is a diagram with `isComplete` false.

So, as a message grows: diagrams are only added, never removed; a diagram's index and start never change; a complete diagram never changes again; and an incomplete diagram's source only grows at its end. The conformance runners check all four on every prefix of every fixture.

With `isComplete` true nothing is held back, every fence is complete, and an unclosed one runs to the end.

## Tests

A new conformance stage, `markdown`, in a new shared folder `conformance/fixtures/markdown/` that every scoped run has: the input is `message.txt` (the message, bytes kept, CRLF included; `.gitattributes` keeps its line endings), the expected file `markdown.json` is `{"complete": [...], "streaming": [...]}`, the parts of `split(message, true)` and `split(message, false)`. Each text is `kind`, `markdown` and `range`; each diagram `kind`, `index`, `isComplete`, `source`, `range` and `map`, which is `messageRange` at the start of each of the source's lines and at its end (`source`, `offset`, `line`, `column`). The runners also check, not in the file: each source line maps onto the same text in the message (a line break may be written as another, and a last empty line is a line break at the message's end, as above); the parts are in order, inside the message and do not overlap; the indexes count from 0; and the four streaming promises above, for every prefix of the message that does not split a surrogate pair.

The fixtures cover plain backtick and tilde fences, a capital `Mermaid`, info strings with more words and ones that are not `mermaid`, a four-backtick outer fence holding a mermaid fence, a longer mermaid fence, indented fences and a 4-space line that is not one, list items (bullet, ordered, nested, a fence on the marker's line, text after the fence, with lazy lines and tabs), block quotes (and a quote in a list item), fences ended by their container, unclosed fences while streaming and complete, a half-typed opening and closing fence, CRLF and a lone `\r`, a last line with no line break that is only indentation (in a diagram and in a text's code fence), two diagrams, an empty fence, setext underlines (and a paragraph of only link reference definitions, which takes none), tabs, and text with characters outside the Basic Multilingual Plane, whose offsets map back.

The recipes are not compiled in CI (they need Markwon, MarkdownUI and the others). Each core's tests compile the part of a recipe that uses merfolk: the loop over `split`'s parts with the content id, `messageRange` on a `validate` diagnostic.

## The recipes

The splitter in the recipes' README goes; every recipe calls `MermaidMarkdown.split`, passes `"$messageId-${part.index}"` as the content id and a `MermaidStyle`. The two recipes whose libraries parse the fences themselves (mikepenz's renderer, MarkdownUI) split too, for the same reasons: a fence that has closed finishes before the message does, and each diagram has a content id.
