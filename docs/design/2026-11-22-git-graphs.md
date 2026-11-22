# Git graphs

How merfolk parses, lays out and draws Mermaid's git graphs (`gitGraph`), in both cores. It plugs into the shared plumbing of the [diagram families design](2026-11-22-diagram-families.md) as the sixth family.

- **Date**: 2026-11-22T10:30-08:00
- **Status**: built in both cores and all four views; strict mode agrees with Mermaid 12.2.0 on all 250 harvested git graph sources and on 16,000 generated ones.

## What is read

Everything Mermaid 12.2.0's git graph grammar (`gitGraph.langium` in `@mermaid-js/parser` 2.0.1) and database (`gitGraphAst.ts`) read:

- the header `gitGraph`, `gitGraph:`, `gitGraph :` and `gitGraph LR:`, `TB:`, `BT:` (left to right by default); a statement may follow on the same line;
- `commit` with `id:`, `msg:` or a bare string, any number of `tag:`, and `type: NORMAL`, `REVERSE` or `HIGHLIGHT`, in any order and repeated (the last id, message and type win);
- `branch` with a name (a word of letters, digits, `_`, `-`, `.`, `/` that does not end in `.` or `/`, or a quoted string) and `order:`;
- `checkout` and `switch`;
- `merge` with `id:`, `tag:` and `type:`;
- `cherry-pick` with `id:`, `tag:` and `parent:`;
- `title`, `accTitle`, `accDescr` (its block form too), `%%` comments, frontmatter and directives, and YAML blocks after the header (Langium's hidden tokens);
- the `gitGraph` settings `mainBranchName`, `mainBranchOrder`, `showBranches`, `showCommitLabel`, `rotateCommitLabel` and `parallelCommits` (frontmatter `config:` or a directive; a directive's top-level `config` moves to `gitGraph`); the others are `MF2008`.

The model (`GitGraphModel`, preview tier) holds what Mermaid's database holds: the commits in `seq` order (a later commit with the same id replaces the earlier, as in Mermaid's map), each with its id, message, type and merge type, tags, parents and branch; the branches in drawing order with their heads; the current branch and head; the direction and the settings.

## Choices

1. **A Langium lexer by hand.** Mermaid parses git graphs with Langium, whose lexer is Chevrotain's: token types are tried in a fixed order and the first match wins, except that a keyword gives way to a longer REFERENCE. The order was read off Mermaid's own built lexer (keywords longest first, then ACC_DESCR, ACC_TITLE, TITLE, INT, STRING, NEWLINE, WHITESPACE, YAML, DIRECTIVE, comment, REFERENCE) and every pattern is matched by hand in linear time (`GitGraphLexer`). Its quirks follow: `titles` is a TITLE then `s`, which the grammar rejects; `12.0` is the INT `1` then `2.0` (the INT pattern's `(?!\.)` backtracks a digit); `commits`, `LRx` and `cherry-pickx` are names. Pele's git lexer (obsidianmd/pele@3a2f075) keeps `titles` a name; Mermaid does not, and merfolk follows Mermaid.
2. **Syntax first, then the database.** Mermaid parses the whole text before its database runs a statement, so strict mode reports the first syntax error if there is one and otherwise the first statement the database throws on (`MF1501`, with Mermaid's own message). Lenient mode skips each bad statement to the end of its line.
3. **Made-up commit ids are deterministic.** Mermaid names a commit without an id `<seq>-` and seven random hex digits. merfolk keeps the form and derives the digits from `seq` (Pele's hash: the low 32 bits of `(seq + 1) × 2654435761`, the first seven hex digits, stepped again past an id already taken), so the same text always draws the same labels and stream ids stay stable. The oracle cannot compare random ids, so its projection and the comparison both rename such an id, wherever it appears, to `generated-<seq>`. Two consequences of the difference: a source that writes an id merfolk would make up (`id: "1-3c6ef36"` on the second commit) collides with merfolk's id where Mermaid's random one almost never would, and a merge whose `id:` equals a made-up id is rejected by merfolk alone. No harvested or generated source does either.
4. **Not ported: DOMPurify.** Mermaid sanitises ids, messages, tags and branch names; a string with `<`, `>` or `&` may differ (`html-label`), and two names that only DOMPurify makes equal are two branches in merfolk. A `mainBranchName` that is not text is ignored (`MF2008`), where Mermaid would key the main branch by that value.
5. **Layout: Pele's git renderer.** Pele draws git graphs (src/diagrams/git/render.ts), and merfolk's graph families lay out as Pele does, so `GitGraphScene` ports its geometry: commits along the main axis, 44 apart or as far as their ids and tags need (with `parallelCommits`, one step after their furthest parent), lanes across it spaced by what hangs off each, branch labels before the lanes, curves between lanes that keep off lanes with commits in the way (taking the strip between two lanes), commit ids turned 45 degrees, tags as notched flags. Fonts are neo-lite's 14 points with Pele's 0.75 and 0.875 sizes for ids and tags (11) and branch names (12).
6. **Turning text without trigonometry.** A turned commit id is a text op with a `TextRotation` (degrees about a pivot), a new optional field of the scene's text op that both renderers apply (Android's canvas and CoreGraphics turn about the pivot). The layout needs the turned extent, and 45 degrees needs only sqrt(1/2) for its sine and cosine, so the float rule holds.
7. **Colours and symbols: Mermaid's redux-color.** The main branch draws in `nodeBorder`; branch k in `borderColorArray[(k − 1) mod 7 + 1]` (Mermaid's eight commit colour classes, the first kept for the main branch); its label is filled with `borderColorArray[(k − 1) mod 11 + 1]` (twelve label classes) in light and `mainBkg` in dark, outlined in the slot's colour, with the neo look's shadow, the main branch's label `mainBkg` outlined in `nodeBorder`; lanes are dashed 4 and 2 in `commitLineColor`; commit ids in `nodeBorder` at weight 600 with no background (`commit-label-bkg` is transparent under redux); tags on `mainBkg` outlined in `nodeBorder`, text in `tagLabelColor`, with no shadow (the rule names a filter git graphs never define). Commits are Mermaid's redux symbols, radius 7: a dot; a merge as a ring; a reversed commit as a dot crossed in `mainBkg`; a highlighted one as a square with a `mainBkg` hole (on the main branch, an outlined square); a cherry-pick always in `nodeBorder` with two cherries on their stalks in `mainBkg` (Mermaid's literal white or black). Under redux-color Mermaid's styles never read `git0` to `git7`, so those theme variables change nothing, as in Mermaid. New palette tokens: `commitLineColor`, `tagLabelColor`, `textColor`, and the derived `gitBranchLabelFill[k]`. A line from a cherry-picked commit is dashed (Pele's).
8. **Phone fit.** Under `adaptive`, a left-to-right graph wider than the width class allows at readable size runs top to bottom instead when that is narrower (Pele's turnToFit), reported as `flipDirection`, held while streaming with a prior turn. Top-to-bottom and bottom-to-top graphs are drawn as authored; the views' readable fit and pan and zoom apply as for any scene. `transcript` draws as `adaptive`.
9. **Streaming.** Every statement ends at its line break (a string may span lines). An opener whose closer has not arrived yet (a quote, `accDescr {`, a YAML block's `---`, a directive's `%%{`) could turn everything after it into one token, so no statement from there on is complete until it is closed. The direction is in the header, so nothing is held.
10. **Limits.** `maxNodes` counts commits, `maxEdges` parent links, `maxSubgraphs` branches (the main branch included); Mermaid has none of these.
11. **The size guess** counts commits and branches: 44 apart along, 44 across, room for branch labels and turned ids.

## Elements and accessibility

Commits are nodes, `node:` + id; the lines from their parents are edges, `edge:` + parent + `->` + child + `#n`; branches are clusters, `cluster:` + name, when `showBranches` is on (a branch's bounds hold its commits). Reading order: the branches, then each commit followed by the lines into it. A commit reads "Commit init on main: message, tag v1", "Merge of develop into main, release", "Cherry-pick of fix onto develop", with ", reverse" or ", highlighted"; a line "setup to feat-a", with ", merge" or ", cherry-pick"; a branch "Branch develop".

## Checked by

- `conformance/fixtures/mermaid-gitgraph/`: 250 sources from Mermaid's e2e fixtures, docs, demo pages, its database tests and the Langium parser's tests, with Mermaid's verdict and database; all agree in both languages.
- `gitgraph-parse` (30), `gitgraph-scene` (19, three of them phone fit through the `adapt` stage) and `gitgraph-stream` (4).
- A differential run, not in the repo: 16,000 generated git graphs (mostly valid histories, and broken statements, lexer edge cases and settings) through Mermaid 12.2.0 and both cores' strict mode; every verdict and every database agreed.
- The fuzzers' structured generator makes git graph statements of every kind.
- Looked at next to Mermaid's own render (headless Chrome, `redux-color`, `look: neo`): colours and symbols match; the spacing is Pele's, roomier than Mermaid's, and the commit ids are a point larger.
