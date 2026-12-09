# Git graphs: what merfolk supports

Every feature of Mermaid's git graphs, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:54-08:00
- **Revised**: 2026-12-09T03:21-08:00 (review fixes: which look the Supported rows compare with; an `id:` that spells a made-up id, for commits and merges; a theme colour that is not a colour, which Mermaid accepts in a git graph; `lineColor` and `primaryColor`; the directions a git graph does not take)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 268 sources, 241 accepted and 27 rejected)

| | |
|---|---|
| What it is | Commits on branches, drawn along a line per branch, with the branches, checkouts, merges and cherry-picks between them. |
| Starts with | `gitGraph` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [268 of 268](../../conformance/fixtures/mermaid-gitgraph/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (241 accepted, 27 rejected), and on the 241 it reads the same diagram: the same commits in the same order, with their ids, messages, types, tags, parents and branches, the same branches in the same drawing order with the same heads, the same current branch, direction, title and accessibility text, and the same `gitGraph` settings (`mainBranchName`, `mainBranchOrder`, `showBranches`, `showCommitLabel`, `rotateCommitLabel`, `parallelCommits`). Commit ids Mermaid makes up at random are compared by position only. This checks reading only. Drawing is checked against merfolk's own golden images, not against Mermaid (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Mermaid 12.2.0 draws git graphs in its older `default` theme and `classic` look; merfolk draws them in its one look, with the colours and commit symbols of Mermaid's `redux-color` theme, so the classic branch colours (`git0` to `git7` and the rest) change nothing. The layout is merfolk's own, a port of the git graph layout of Pele (another Mermaid renderer): commits and branches are spaced by what hangs off them, as far apart as their ids and tags need and generally roomier than Mermaid's fixed steps, so positions differ from Mermaid's ([below](#layout)). Bottom to top, commit ids turn the other way; top to bottom and bottom to top, tags lie flat; the line from a cherry-picked commit is dashed; `<`, `>` and `=` in names, `<br>` in branch names and entity codes such as `#9829;` are drawn as written; at a phone's width a left-to-right graph may run top to bottom instead ([below](#at-a-phones-width)). |
| Drawn differently | Made-up commit ids; the line from a cherry-picked commit (dashed); bottom to top, and tags top to bottom and bottom to top; the look (merfolk's colours, not Mermaid's older default theme), more than eight branches, `nodeBorder` and `mainBkg`; `<`, `>`, `=` and `<br>` in ids, tags and branch names, and character codes (drawn as written); where commits, branches and lines go (spaced as Pele spaces them); a wide graph run top to bottom and the diagram as a list at a phone's width; and texts longer than 2,000 characters (cut). |
| Data only | None. |
| Ignored | A `mainBranchOrder` that is not a number, every named theme, the branch, label, commit, tag and highlight colours (`git0`…, `gitBranchLabel0`…, `commitLabelColor`, `commitLabelBackground`, `tagLabelBackground`, `tagLabelBorder`, `gitInv0`…), `commitLabelFontSize`, `tagLabelFontSize`, `lineColor`, `primaryColor`, `titleTopMargin`, `diagramPadding`, `useMaxWidth`, `arrowMarkerAbsolute`, and `theme` and `look` in the `gitGraph:` section. |
| Not supported | An `id:` that spells one of merfolk's made-up ids; a `mainBranchName` that is not text; a theme colour that is not a colour (strict mode rejects it, Mermaid does not); more than 2,000 commits, 1,000 branches or 500 parent links (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/gitgraph.html) · [merfolk's git graph design](../design/2026-11-22-git-graphs.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#git-graphs) |

The tables follow the headings of Mermaid 12.2.0's git graph page, then list [every git graph setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), [the layout](#layout), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement. `MF1581` carries Mermaid's own message for a statement its git graph database throws on. Two kinds of source go the other way, rejected by merfolk's strict parser and accepted by Mermaid: [a merge `id:` that spells a made-up id](#adding-custom-commit-id) and [a theme colour that is not a colour](#customize-using-theme-variables). The opposite, a source strict mode accepts and Mermaid rejects, is [a `mainBranchName` that is not text](#customizing-main-branch-name).

The Supported rows about drawing compare merfolk with what Mermaid 12.2.0 draws when the source sets `theme: redux-color`, the look merfolk draws every type in. A source that names no theme gets Mermaid's older `default` theme and `classic` look in a git graph: each branch in its own `git0` to `git7` colour, larger commit circles, ids on a pale background, a highlighted commit as a filled square, dashed lines with shorter dashes. That difference is one row, [under Themes](#themes), and is not repeated on each row.

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| The header | `gitGraph` | Supported | |
| The header in lower case, as Mermaid's page writes it in its prose | `gitgraph` | Supported | Mermaid rejects it (no diagram type matches), and so does merfolk: error `MF1001`, with the hint to write `gitGraph`. |
| A `main` branch to start on | `gitGraph` then `commit` | Supported | Every graph starts with the branch `main` checked out, as in Mermaid; it is drawn even when it has no commits. |
| `commit` | `commit` | Supported | Adds a commit to the current branch, drawn as a dot on that branch's line. |
| Made-up commit ids | `commit` | Drawn differently | A commit without an id gets one of Mermaid's form, its number, `-` and seven hex digits (`0-9e3779b`), drawn under the commit. Mermaid picks the digits at random, so its ids change on every render; merfolk derives them from the commit's number, so the same source always draws the same ids, and they never change while a diagram streams in. Why: deliberate ([git graph design](../design/2026-11-22-git-graphs.md), choice 3). The price: an `id:` that spells one of them ([below](#adding-custom-commit-id)). |
| `branch`, `checkout`, `merge` | `branch develop` … `checkout main` … `merge develop` | Supported | Each has its own heading below. |
| `switch` for `checkout` | `switch develop` | Supported | The same as `checkout`, as Mermaid's page says. |
| A frontmatter title | `---` `title: Example Git diagram` `---` | Supported | Drawn centred above the graph, as Mermaid draws it, when there is no `title` statement ([below](#not-in-mermaids-docs)); also the diagram's accessibility label when there is no `accTitle`. |

## Adding custom commit id

| Feature | Example | Status | Details |
|---|---|---|---|
| `id:` with a quoted id | `commit id: "Alpha"` | Supported | The id is drawn under the commit. |
| Single quotes | `commit id: 'Alpha'` | Supported | |
| An id without quotes | `commit id: Alpha` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a string after 'id:'"). |
| An `id:` that spells one of merfolk's made-up ids | `commit` then `commit id: "0-9e3779b"`; `commit` `branch dev` `commit` `checkout main` `commit` `merge dev id: "0-9e3779b"` | Not supported | merfolk's first commit without an id is always `0-9e3779b` ([above](#syntax)), so the id is taken. On a `commit`, the later commit replaces the earlier one, as for [an id given twice](#not-in-mermaids-docs): one dot fewer, with warning `MF2581` in both modes (its message, "Mermaid keeps only the later commit", is true of an id written twice, not of this case). On a `merge`, strict mode rejects the source with error `MF1581` ("Commit with id:0-9e3779b already exists"), and `merfolk check` says Mermaid rejects it too, which is wrong; the views draw the graph without the merge. Mermaid accepts both sources and keeps every commit, since its random ids almost never collide. Why: deliberate, the price of ids that never change ([git graph design](../design/2026-11-22-git-graphs.md), choice 3). Avoid ids of the form number, `-`, seven hex digits. |

## Modifying commit type

| Feature | Example | Status | Details |
|---|---|---|---|
| `NORMAL` | `commit type: NORMAL` | Supported | A filled dot, the default. |
| `REVERSE` | `commit id: "Reverse" type: REVERSE` | Supported | A dot with a cross through it. |
| `HIGHLIGHT` | `commit id: "Highlight" type: HIGHLIGHT` | Supported | A square with a hole; on the main branch an outlined square, as Mermaid's `redux-color` theme draws it. |
| Another type, or one in lower case | `commit type: MERGE`, `commit type: reverse` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected NORMAL, REVERSE or HIGHLIGHT"). |

## Adding Tags

| Feature | Example | Status | Details |
|---|---|---|---|
| `tag:` | `commit id: "Normal" tag: "v1.0.0"` | Supported | Drawn as a notched flag over the commit (across) or beside it (top to bottom). |
| `id:`, `type:` and `tag:` together, in any order | `commit id: "Reverse" type: REVERSE tag: "RC_1"` | Supported | |
| Several tags on one commit | `commit tag: "v1" tag: "stable"` | Supported | Stacked, the first furthest from the commit, as in Mermaid. |

## Create a new branch

| Feature | Example | Status | Details |
|---|---|---|---|
| `branch` | `branch develop` | Supported | Starts a branch at the current commit and checks it out. Each branch gets its own line, label and colour. |
| Branch names with `-`, `_`, `.` and `/` | `branch feature/login-v2.1` | Supported | A name without quotes is letters, digits, `_`, `-`, `.` and `/`, starting with a letter, digit or `_` and not ending in `.` or `/`, as Mermaid's grammar has it. |
| A quoted branch name | `branch "cherry-pick"`, `branch "my branch"` | Supported | Any text, as Mermaid's page suggests for a name that is also a keyword. `checkout` and `merge` take the quoted name too. |
| A keyword as a name, without quotes | `branch cherry-pick` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected a branch name"). A name that only starts with a keyword (`branch commits`) is fine. |
| Letters outside ASCII without quotes | `branch café` | Supported | Mermaid rejects it, and so does merfolk (`MF1004`, "Unrecognized text 'é'"). Quoted, `branch "café"` is fine. |
| A branch that already exists | `branch develop` twice, or `branch main` | Supported | Mermaid rejects it, and so does merfolk (`MF1581`, "Trying to create an existing branch"). |
| A branch made before any commit | `gitGraph` then `branch dev` then `commit` | Supported | |

## Checking out an existing branch

| Feature | Example | Status | Details |
|---|---|---|---|
| `checkout` | `checkout main` | Supported | Later commits go on that branch. |
| A branch that does not exist | `checkout nope` | Supported | Rejected, as in Mermaid. Mermaid's page says this logs a console error; in fact Mermaid rejects the diagram, and so does merfolk (`MF1581`, "Trying to checkout branch which is not yet created"). |

## Merging two branches

| Feature | Example | Status | Details |
|---|---|---|---|
| `merge` | `merge develop` | Supported | A merge commit on the current branch, drawn as a ring, with a line from the merged branch's head. Its made-up id is not drawn, as in Mermaid. |
| `id:`, `tag:` and `type:` on a merge | `merge develop id: "customID" tag: "customTag" type: REVERSE` | Supported | A merge with its own `id:` shows it; `type:` draws the merge as that commit type instead of a ring. |
| `msg:` on a merge | `merge develop msg: "hi"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). A merge's message is always Mermaid's `merged branch develop into main`. |
| Merging the current branch into itself | `merge main` while on `main` | Supported | Mermaid rejects it, and so does merfolk (`MF1581`, "Cannot merge branch 'main' into itself."). |
| Merging a branch that does not exist | `merge nope` | Supported | Mermaid rejects it, and so does merfolk (`MF1581`). |
| Merging into a branch with no commits, or two branches with the same head | `branch dev` `commit` `checkout main` `merge dev` with no commit on `main`; `commit` `branch dev` `checkout main` `merge dev` | Supported | Mermaid rejects it, and so does merfolk (`MF1581`, "Current branch (main)has no commits", "Both branches have same head"). |
| A merge `id:` already used | `commit id: "x"` … `merge dev id: "x"` | Supported | Mermaid rejects it, and so does merfolk (`MF1581`, "Commit with id:x already exists"). |

## Cherry Pick commit from another branch

| Feature | Example | Status | Details |
|---|---|---|---|
| `cherry-pick` | `cherry-pick id: "B"` | Supported | A new commit on the current branch, drawn with Mermaid's cherry symbol and a tag `cherry-pick:B`, and no id, as in Mermaid. |
| The line from the picked commit | `cherry-pick id: "B"` | Drawn differently | merfolk dashes it (Pele's choice), so it does not read as a merge; Mermaid draws it solid, like any other line. Why: deliberate ([git graph design](../design/2026-11-22-git-graphs.md), choice 7). |
| Cherry-picking a merge, with `parent:` | `cherry-pick id: "MERGE" parent: "B"` | Supported | The tag reads `cherry-pick:MERGE\|parent:B`, as in Mermaid. |
| `tag:` on a cherry-pick | `cherry-pick id: "B" tag: "picked"` | Supported | Replaces the `cherry-pick:` tag; `tag: ""` leaves the commit with no tag, as in Mermaid. Several `tag:`s are kept in order. |
| `type:` on a cherry-pick | `cherry-pick id: "B" type: REVERSE` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A commit that does not exist, no `id:`, or one already on the current branch | `cherry-pick id: "zzz"` | Supported | Mermaid rejects it, and so does merfolk (`MF1581`, "Source commit id should exist and provided", "Source commit is already on current branch"). |
| Cherry-picking onto a branch with no commits | `branch dev` … `checkout main` then `cherry-pick id: "b"` | Supported | Mermaid rejects it, and so does merfolk (`MF1581`, "Current branch (main)has no commits"). |
| A merge without `parent:`, or with a `parent:` that is not its parent | `cherry-pick id: "M"`, `cherry-pick id: "M" parent: "zz"` | Supported | Mermaid rejects it, and so does merfolk (`MF1581`, "an immediate parent commit must be specified", "not an immediate parent"). |

## GitGraph specific configuration options

Mermaid's page lists five settings here; each has its own heading below, and every key of the `gitGraph:` section is under [Settings](#settings).

## Hiding Branch names and lines

| Feature | Example | Status | Details |
|---|---|---|---|
| `showBranches: false` | `config:` `gitGraph:` `showBranches: false` | Supported | No branch lines and no branch labels; the commits, ids and tags stay. A screen reader then gets no branch elements either. |

## Commit labels Layout: Rotated or Horizontal

| Feature | Example | Status | Details |
|---|---|---|---|
| Ids turned 45 degrees (the default) | `rotateCommitLabel: true` | Supported | Turned up to the right, as Mermaid turns them, left to right and top to bottom. Bottom to top they turn the other way ([below](#orientation-v1030)). |
| Ids flat | `rotateCommitLabel: false` | Supported | Centred under each commit (left of it, top to bottom). merfolk moves the commits apart as far as their ids need, so flat ids never overlap; Mermaid keeps its fixed spacing, and long flat ids run into each other. |

## Hiding commit labels

| Feature | Example | Status | Details |
|---|---|---|---|
| `showCommitLabel: false` | `config:` `gitGraph:` `showCommitLabel: false` | Supported | No commit ids are drawn; tags stay, as in Mermaid. |

## Customizing main branch name

| Feature | Example | Status | Details |
|---|---|---|---|
| `mainBranchName` | `mainBranchName: 'MetroLine1'` | Supported | The first branch is called that, so `checkout MetroLine1` returns to it and `checkout main` is rejected (`MF1581`), as in Mermaid. |
| A `mainBranchName` that is not text | `mainBranchName: 5` | Not supported | Info `MF2008` ("it is not text"), and the branch keeps the name `main`. Mermaid names it with the number, draws the label `5`, and then rejects `checkout main`, which merfolk accepts: one of the few sources strict mode accepts and Mermaid rejects. Why: deliberate, since no statement can check out a branch Mermaid keys by a number ([git graph design](../design/2026-11-22-git-graphs.md), choice 4). Quote it: `mainBranchName: '5'`. |

## Customizing branch ordering

| Feature | Example | Status | Details |
|---|---|---|---|
| `order:` on a branch | `branch test1 order: 3` | Supported | Branches without an `order:` come first in the order they were made, then the rest by `order:`, as Mermaid's page describes. |
| `mainBranchOrder` | `mainBranchOrder: 2` | Supported | Moves the main branch among the ordered ones. Read as Mermaid's sort reads it, as JavaScript's `Number()`: `" 2 "` is 2, `true` is 1, and a value too big for a number puts the main branch last. |
| A `mainBranchOrder` that is not a number | `mainBranchOrder: "abc"` | Ignored | Info `MF2008` ("it is not a number"), and the main branch stays first. In Mermaid the order is then whatever its sort makes of comparing with `NaN`. |
| A negative or decimal `order:` | `branch a order: -1`, `branch a order: 1.5` | Supported | Mermaid rejects it, and so does merfolk (`MF1004` for the `-`, `MF1003` for the decimal). |

## Orientation (v10.3.0+)

| Feature | Example | Status | Details |
|---|---|---|---|
| Left to right (the default) | `gitGraph LR:` | Supported | Commits run left to right, branches stacked top to bottom. |
| Top to bottom | `gitGraph TB:` | Supported | Commits run down, branches side by side. |
| Bottom to top | `gitGraph BT:` | Drawn differently | Commits run up, as in Mermaid, but merfolk draws the graph as its top-to-bottom layout mirrored, so turned commit ids turn the other way (+45 degrees, reading down to the right) where Mermaid turns them −45 degrees in every direction. Why: deliberate, so the ids keep clear of the lines coming into each commit ([git graph design](../design/2026-11-22-git-graphs.md), choice 5). |
| Tags top to bottom and bottom to top | `gitGraph TB:` then `commit tag: "v1"` | Drawn differently | merfolk draws the flags flat, in a row beside the commit; Mermaid turns them 45 degrees. Why: deliberate, merfolk's layout is Pele's, not ported from Mermaid's renderer (choice 5). |
| A direction without its colon | `gitGraph TB` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected ':' after the direction"). |
| Right to left, or a direction in lower case | `gitGraph RL:`, `gitGraph lr:` | Supported | Mermaid rejects them, and so does merfolk (`MF1003`, "Expected a line break, found 'RL'"). A git graph takes only `LR`, `TB` and `BT`, in capitals. |

## Parallel commits (v10.8.0+)

| Feature | Example | Status | Details |
|---|---|---|---|
| Commits in time order (the default) | `parallelCommits: false` | Supported | Each commit one step further along than the one before it, whatever its branch. |
| Parallel commits | `parallelCommits: true` | Supported | Each commit one step after its furthest parent, so branches that grow side by side share positions. |

## Themes

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's default appearance for git graphs (the `default` theme, `classic` look) | `gitGraph` | Drawn differently | Mermaid 12.2.0 draws a git graph in its older `default` theme unless the source names another: each branch in its own `git0` to `git7` colour, large commit circles and ids on a pale background. merfolk draws its one look, neo-lite, with the colours and symbols Mermaid's `redux-color` theme gives a git graph: the main branch in the outline colour, other branches from the palette, merges as rings. Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Each named theme: `redux-color`, `redux-dark-color`, `redux`, `redux-dark`, `default`, `neutral`, `dark`, `forest`, `neo`, `neo-dark`, `base` | `config:` `theme: 'forest'` | Ignored | Info `MF2008` ("merfolk draws one look, in light or dark"). Light or dark comes from the system or the app ([one look](../differences-from-mermaid.md#one-look)). |

## Customize using Theme Variables

Set in the frontmatter's `config:` `themeVariables:` or a directive. In Mermaid these take effect under its `default` theme, its default for git graphs; merfolk draws Mermaid's `redux-color` colours, which read only some of them.

| Feature | Example | Status | Details |
|---|---|---|---|
| Branch colours, `git0` to `git7` | `themeVariables:` `git0: '#ff0000'` | Ignored | No note. Mermaid colours branch k's commits and line with `git<k>`; merfolk colours the main branch with `nodeBorder` and the others from its palette (`borderColorArray`), as Mermaid's `redux-color` theme does. An app recolours branches with `MermaidToken.gitBranch(slot)` ([theming guide](../theming.md#which-token-paints-what)); a source cannot, since Mermaid drops a source's `borderColorArray` (info `MF2008`, "Mermaid does not know it"). Why: deliberate ([one look](../differences-from-mermaid.md#one-look)). A value that is not a colour: [below](#a-theme-colour-that-is-not-a-colour). |
| More than eight branches | nine `branch` statements | Drawn differently | Mermaid reuses its eight colours, so the ninth branch takes the main branch's colour. merfolk never gives another branch the main branch's colour: commits and lines cycle through seven palette colours after it, branch labels through eleven. |
| Branch label colours, `gitBranchLabel0` to `gitBranchLabel7` | `gitBranchLabel0: '#ffffff'` | Ignored | No note. In light, merfolk fills each branch's label with a palette colour (`borderColorArray`, cycling through eleven after the main branch) and in dark with `mainBkg`, outlined in the same palette colour; the main branch's label is `mainBkg` outlined in `nodeBorder`. Same reason. |
| Commit label colours, `commitLabelColor` and `commitLabelBackground` | `commitLabelColor: '#ff0000'` | Ignored | No note. merfolk draws ids in `nodeBorder`, bold, with no background, as Mermaid's `redux-color` theme does. Same reason. |
| `commitLabelFontSize` | `commitLabelFontSize: '16px'` | Ignored | No note. Ids are at three quarters of the app's text size. Why: deliberate, the app sets fonts ([fonts](../differences-from-mermaid.md#fonts)). |
| `tagLabelFontSize` | `tagLabelFontSize: '16px'` | Ignored | No note. Tags are at three quarters of the app's text size. Same reason. |
| `tagLabelColor` | `tagLabelColor: '#ff0000'` | Supported | The text of the tags. |
| Tag fill and border, `tagLabelBackground` and `tagLabelBorder` | `tagLabelBackground: '#00ff00'` | Ignored | No note. merfolk fills tags with `mainBkg` and outlines them in `nodeBorder`, as Mermaid's `redux-color` theme does. Same reason as the branch colours. |
| Highlighted commit colours, `gitInv0` to `gitInv7` | `gitInv0: '#ff0000'` | Ignored | No note. A highlighted commit takes its branch's colour, with a `mainBkg` hole. Same reason. |
| `nodeBorder` and `mainBkg` | `nodeBorder: '#d03030'` | Drawn differently | merfolk reads them as Mermaid's `redux-color` theme does: `nodeBorder` for the main branch, the ids, the tag outlines and cherry-picks, `mainBkg` for the holes in the symbols, the tag fill and the main branch's label. Under Mermaid's `default` theme a git graph does not use them that way. |
| `textColor` | `textColor: '#ff0000'` | Supported | The hole in each tag, and the title. |
| `lineColor` | `lineColor: '#ff0000'` | Ignored | No note. In its `default` theme, Mermaid draws the dashed branch lines in `commitLineColor`, which that theme leaves unset, so they take `lineColor`. merfolk draws them in `commitLineColor`, grey, as Mermaid's `redux-color` theme does, and `lineColor` changes nothing in a git graph. Same reason as the branch colours. |
| `primaryColor` | `primaryColor: '#00ff00'` | Ignored | No note. In its `default` theme, Mermaid fills merge rings, the cross of a reversed commit and the inner square of a highlighted commit with it. merfolk fills them with `mainBkg`, as Mermaid's `redux-color` theme does, and in that theme `mainBkg` does not follow `primaryColor`, so it changes nothing in a git graph. Same reason. |
| `commitLineColor` | `commitLineColor: '#ff0000'` | Supported | Mermaid drops it from a source, and so does merfolk (info `MF2008`, "Mermaid does not know it"), so the dashed branch lines keep their grey. An app sets it with `MermaidToken("commitLineColor")`. |
| <a id="a-theme-colour-that-is-not-a-colour"></a>A theme colour that is not a colour | `git0: notacolor`, `primaryColor: notacolor` | Not supported | Mermaid accepts the source and draws the graph: in a git graph it keeps its `default` theme and computes no colour from the source's values. merfolk's strict mode rejects it with error `MF4001` ("The value of theme colour git0 is not a colour"), and `merfolk check` says Mermaid rejects it, which is wrong here; the views draw the graph with merfolk's colour. Only when the source also names a theme (`theme: base`) does Mermaid compute from the value, and reject it ("Unsupported color format"), as merfolk does. Why: not yet; merfolk checks every type's theme colours as Mermaid checks them for flowcharts, in its `redux-color` theme ([common features](common.md#settings)). |

## Settings

Every key of the `gitGraph:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `gitGraph:` …) or a directive (`%%{init: {"gitGraph": {…}}}%%`). A directive's top-level `config` stands for this section, as in Mermaid. The four flags are read as JavaScript reads them for truth, as Mermaid reads them, so `showBranches: "false"` (text) counts as true.

| Feature | Example | Status | Details |
|---|---|---|---|
| `showBranches` | `showBranches: false` | Supported | [Above](#hiding-branch-names-and-lines). |
| `showCommitLabel` | `showCommitLabel: false` | Supported | [Above](#hiding-commit-labels). |
| `rotateCommitLabel` | `rotateCommitLabel: false` | Supported | [Above](#commit-labels-layout-rotated-or-horizontal). |
| `mainBranchName` | `mainBranchName: 'trunk'` | Supported | [Above](#customizing-main-branch-name); not text: Not supported. |
| `mainBranchOrder` | `mainBranchOrder: 2` | Supported | [Above](#customizing-branch-ordering). |
| `parallelCommits` | `parallelCommits: true` | Supported | [Above](#parallel-commits-v1080). |
| `titleTopMargin` | `titleTopMargin: 50` | Ignored | Info `MF2008` ("merfolk does not use it"). The title sits at merfolk's own distance above the graph. |
| `diagramPadding` | `diagramPadding: 30` | Ignored | Info `MF2008`. merfolk pads every diagram the same. |
| `nodeLabel` | `nodeLabel: {width: 100}` | Supported | Info `MF2008`. Mermaid 12.2.0's git graph renderer does not use it either. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `arrowMarkerAbsolute` | `arrowMarkerAbsolute: true` | Ignored | Info `MF2008`. In Mermaid it only changes how an SVG refers to its arrowheads, and git graphs have none. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Ignored | Info `MF2008`. In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's git graph renderer has one layout too, so it changes nothing there either. |
| A key Mermaid does not know | `fooBar: 1` | Supported | Mermaid drops it, and so does merfolk (info `MF2008`, "Mermaid does not know it"). |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its git graph page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `title` | `title Release flow` | Supported | Drawn centred above the graph, as Mermaid draws it; when the frontmatter has a title too, this one is drawn. |
| `title:` with a colon | `title: Release flow` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). Only the frontmatter's `title:` takes a colon. |
| `accTitle` and `accDescr` | `accTitle: Release flow` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). Each commit, line and branch is its own screen-reader element too: "Commit init on main: fix the bug, tag v1", "Merge of develop into main", "Branch develop". |
| A description over several lines | `accDescr {` … `}` | Supported | |
| A commit message, `msg:` or a bare string | `commit msg: "fix the bug"`, `commit "fix the bug"` | Supported | Read, and not drawn, as in Mermaid. The screen reader reads it with the commit, and the app finds it in the parsed diagram (`GitGraphModel.commits[i].message`, from `Merfolk().parse(source).model`; preview API: `@OptIn(MerfolkPreview::class)` in Kotlin, `@_spi(Preview) import MerfolkCore` in Swift). |
| An attribute given twice | `commit id: "a" id: "b" type: REVERSE type: HIGHLIGHT` | Supported | The last one wins, as in Mermaid; every `tag:` is kept. |
| Attributes without spaces | `commit id:"a"tag:"t"` | Supported | |
| A space before the colon | `commit id :"a"` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| Escapes and line breaks in strings | `commit id: "say \"hi\""`, a string over two lines | Supported | Read as Mermaid reads them. |
| `<`, `>` and `=` in ids, tags and branch names | `commit id: "a=b"`, `branch "a<b"` | Drawn differently | merfolk draws them as written. Mermaid stores them escaped (`a&equals;b`, `a&lt;b`) and draws the escape as text, so its picture shows `a&equals;b`. Why: deliberate ([DOMPurify is not ported](../differences-from-mermaid.md#dompurify-is-not-ported)). The corpus counts the two as the same reading. |
| `<br>` in a branch name | `branch "one<br>two"` | Drawn differently | Mermaid breaks a branch label at `<br>` (and at a written `\n`); merfolk draws `<br>` as written, on one line. In commit ids and tags neither breaks the line. Why: not yet; no decision records it. |
| Character codes by number or name | `commit id: "I #9829; you"` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |
| Markdown | `commit id: "**bold**"` | Supported | Drawn as written, as in Mermaid: git graph text is not Markdown. |
| A commit id given twice | `commit id: "a"` … `commit id: "a"` | Supported | Mermaid keeps only the later commit and draws no dot for the earlier one, and so does merfolk, with warning `MF2581` so the lost commit is noticed. |
| A statement on the header's line | `gitGraph commit`, `gitGraph TB:commit` | Supported | |
| `gitGraph:` and `gitGraph :` | `gitGraph:` | Supported | The same as `gitGraph`. |
| `%%` comments | `%% a comment`, `commit %% at the end` | Supported | |
| `#` | `# not a comment` | Supported | Rejected, as in Mermaid. Not a comment in a git graph: Mermaid rejects it, and so does merfolk (`MF1004`). |
| A YAML block between statements | `---` `foo: bar` `---` after `commit` | Supported | Skipped, as Mermaid's grammar skips it. |
| Keywords in another case | `COMMIT`, `Branch dev` | Supported | Mermaid rejects them, and so does merfolk (`MF1003`, "Expected a statement"). |
| `;` between statements, or two on a line | `commit; commit`, `commit commit` | Supported | Mermaid rejects both, and so does merfolk (`MF1004`, `MF1003`). Each statement takes its own line. |
| A word that only starts like `title` | `titles` | Supported | Mermaid's lexer reads `title` and then `s`, and rejects it; so does merfolk (`MF1003`). |
| A statement Mermaid does not know | `rebase main` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A graph with no commits | `gitGraph` alone | Supported | The `main` branch's line and label, as Mermaid draws it. Unlike most types, merfolk draws it rather than its empty placeholder. |

## Layout

| Feature | Example | Status | Details |
|---|---|---|---|
| Where commits, branches and the lines between them go | any graph | Drawn differently | Mermaid steps commits a fixed 50 apart and branches 90 apart (50 with flat ids, and half the branch label's width more top to bottom). merfolk places commits at least 44 apart and further where their ids and tags need room, spaces each branch by what hangs off it, and curves a line between branches through the strip between two lanes when a lane has commits in the way. The order of commits and branches is Mermaid's. Why: deliberate, merfolk lays git graphs out as Pele does, which keeps ids and tags from overlapping ([git graph design](../design/2026-11-22-git-graphs.md), choice 5). |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written. The scene reports the step it took (`flipDirection`). Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| A wide graph runs top to bottom | a long left-to-right history, in a narrow view | Drawn differently | `flipDirection`, taken only when the graph is too wide to read at the view's width and the top-to-bottom layout is narrower. Once turned, it turns back only when there is clearly room again (the shared rule for every type that turns), and while the diagram streams in it stays turned. |
| A top-to-bottom or bottom-to-top graph | `gitGraph TB:` | Supported | Never turned; it is fitted to the width as written. |
| The diagram as a list | `MermaidAdaptation.TRANSCRIPT` (Swift `.transcript`) | Drawn differently | A git graph has no list form: it is drawn as with `ADAPTIVE`. |

## Limits

Mermaid has no size limits on a git graph. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 500 parent links | 502 `commit` lines | Not supported | Error `MF3003` ("More than 500 parent links"). Every commit but the first has a link to its parent, and a merge or cherry-pick has two, so this is the limit a long history meets first: about 500 commits. |
| More than 2,000 commits | | Not supported | Error `MF3002`. With the default link limit, a graph fails at that one first. |
| More than 1,000 branches | 1,000 `branch` lines (the main branch counts) | Not supported | Error `MF3008` ("More than 1000 branches"). |
| A commit id, tag or branch name longer than 2,000 characters | `commit id: "xxx…"` | Drawn differently | Drawn as its first 1,999 characters and `…`, with warning `MF3011` ([common features](common.md#labels-and-text)). A long commit message warns of nothing, since it is not drawn. |
