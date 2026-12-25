# Gantt charts: what merfolk supports

Every feature of Mermaid's Gantt charts, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:39-08:00
- **Revised**: 2026-12-09T03:14-08:00 (review fixes: the golden images as they are, other weekend and weekday words, the date formats that read nothing or stop Mermaid, unclosed links and descriptions, a task with no name, a click above its task, the pinned column's width, and the excluded-day walk where merfolk stops and Mermaid does not)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-24T19:35-08:00 (compact mode shares rows, as Mermaid does; its `vert` markers, and a phone, have rows of their own; the message for a schedule past merfolk's own bound no longer says Mermaid cannot draw the chart)

| | |
|---|---|
| What it is | A project schedule: one bar per task along a time axis, in sections, with milestones, markers and the days a schedule skips. |
| Starts with | `gantt` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [129 of 129](../../conformance/fixtures/mermaid-gantt/) sources harvested from Mermaid's own repository (its tests, docs and demos, and its Gantt database's own tests written back as sources), in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (all 129 are accepted), and reads the same chart: the same tasks, names, ids, sections, tags, links, title and accessibility text, the chart's own statements (`dateFormat`, `axisFormat`, `tickInterval`, `todayMarker`, `excludes`, `includes`, `weekday`, `inclusiveEndDates`), and the start and end Mermaid works out for every task, to the millisecond, under a fixed clock in UTC. The `gantt:` settings (`barHeight`, `displayMode`, …) and the theme are not compared: Mermaid's database does not hold them. This checks reading and scheduling only. Drawing is checked against merfolk's own golden images, not against Mermaid's pictures: three charts in Mermaid's own 1,200-point layout (sections and task states; the today line; milestones and markers), each in light and dark on Android and iOS, and Mermaid's documentation chart in a 360-point phone view, in light only. It was compared once with Mermaid's own pictures of the demo app's two Gantt samples; the 2026-11-22 side-by-side audit did not include Gantt charts (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | Positions follow Mermaid's own Gantt renderer, ported number for number. The colours are merfolk's one look, not the older `default` theme Mermaid 12.2.0 gives Gantt charts; text is in the app's font and size, and bars and gaps grow with the text unless the source sets them. The today line is drawn only when the app passes the time. On a phone the task names are pinned in a column at the left and the chart scrolls sideways ([below](#at-a-phones-width)). |
| Drawn differently | The look (merfolk's colours, not Mermaid's older default theme); a tag after the id or the start, and a task with more than three fields; `after` or `until` a task that does not exist, and the first task with no start; the date tokens `DDD`, `DDDD`, `Z`, `ZZ`, `w`, `ww`, `wo`, `gggg`, `z`, `zzz` and `%Z`, a start date nothing can read, and a `dateFormat` with no date; the today line (only when the app passes the time); the frontmatter title (not drawn); entity codes (drawn as written); a task whose excluded days Mermaid gives up on, or that walks past 20,000 days; a `vert` marker in compact mode; and compact mode, the pinned names, fixed axis and sideways scrolling at a phone's width. |
| Data only | `click` links and callbacks, alone, together and for several tasks at once: handed to the app's tap handler, never opened or called. |
| Ignored | Another theme or look, other CSS in `todayMarker`, `fontSize`, `sectionFontSize`, and `useMaxWidth` and `theme` in the `gantt:` section. |
| Not supported | CSS classes and a stylesheet; settings from the web page (`mermaid.ganttConfig`, `mermaid.initialize`); more than 2,000 tasks (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/gantt.html) · [merfolk's Gantt design](../design/2026-11-22-gantt-charts.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#gantt-charts) |

The tables follow the headings of Mermaid 12.2.0's Gantt chart page, then list [every Gantt setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the chart without the broken statement. "Mermaid draws nothing" means Mermaid accepts the source but its renderer stops with an error while it schedules the tasks.

## Default theme and look

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid's default appearance for Gantt charts (`default` theme, `classic` look) | `gantt` | Drawn differently | Mermaid 12.2.0 draws Gantt charts in its older `default` theme. merfolk draws them in its one look, neo-lite, using Mermaid's own Gantt colour names (`taskBkgColor`, `critBkgColor`, `sectionBkgColor`, …) with the values of Mermaid's `redux` themes. Sizes and positions are Mermaid's. Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). Why: deliberate ([the same look in every family](../differences-from-mermaid.md#the-same-look-in-every-family)). |
| Another theme or look | `config:` `theme: forest`, `look: handDrawn` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark ([why](../differences-from-mermaid.md#one-look)). |

## A note to users

| Feature | Example | Status | Details |
|---|---|---|---|
| One bar per task, time along the axis | `A :a, 2024-01-01, 3d` | Supported | Tasks are drawn top to bottom in the order written, each on its own row. |
| Excluded days inside a task make it longer | `excludes weekends`, then `A :a, 2024-01-01, 10d` | Supported | One day is added for each excluded day the task spans, as Mermaid's day-by-day walk adds them: this task ends on 2024-01-12 instead of 2024-01-10. The bar runs across the excluded days, which are shaded across the whole chart. |
| Excluded days between two tasks are left blank | `A :a, 2024-01-08, 5d`, then `B :b, after a, 2d`, with `excludes weekends` | Supported | `A` is drawn to the end of Friday; `B` starts on Monday, and the weekend between them is shaded and empty. |

## Syntax

| Feature | Example | Status | Details |
|---|---|---|---|
| A task: name, `:`, then its data | `Write the parser :a1, 2024-01-01, 3d` | Supported | The name runs up to the first `:`; its trailing spaces are kept, as in Mermaid. |
| A task with no data | `Write the parser` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "Expected ':' and the task's data"). |
| A task with no name | `:a, 2024-01-01, 2d` on a line of its own | Supported | Mermaid rejects it, and so does merfolk (`MF1003`, "A task needs a name before ':'"). The views draw nothing: the whole chart fails, in lenient mode too. Put a name before the `:`. |
| Tasks run one after another | `A :a, 2024-01-01, 3d`, then `B :2d` | Supported | A task with only a length starts where the task before it ends. |
| `done` | `A :done, a1, 2024-01-06, 2024-01-08` | Supported | Drawn in `doneTaskBkgColor`. |
| `active` | `A :active, a2, 2024-01-09, 3d` | Supported | Drawn in `activeTaskBkgColor`. |
| `crit` | `A :crit, 2024-01-06, 24h` | Supported | Drawn in `critBkgColor`, also with `done` or `active` (a critical border on their fill), as Mermaid's classes combine them. |
| Tags before the other fields | `A :crit, done, after a1, 2d` | Supported | Any number of tags, in any order, as long as they come first. |
| A tag after the id or the start | `A :a1, done, 2024-01-01, 2d` | Drawn differently | Mermaid's page says tags must come first. Mermaid reads such a task as having too many fields, or a tag as a date, and draws nothing; merfolk draws the tasks it can place and the rest as rows without a bar. `merfolk check` warns with `MF2521`; the views draw without a word. Why: deliberate, so a model's slightly wrong chart still shows ([`MF2521`](../../conformance/diagnostics.md#mf2521)). |
| A task with only tags | `A :done, crit` | Supported | Mermaid rejects it, and so does merfolk (`MF1521`). The views leave the task out. |
| A task with more than three fields | `A :a1, 2024-01-01, 2d, 3d` | Drawn differently | Mermaid draws nothing. merfolk draws what it can, with warning `MF2521` from `merfolk check`, as for a tag in the wrong place. |
| A word that is not a tag | `A :workaround, 1923, 1s` | Supported | Read as the task's id, as in Mermaid. |

### The task's data

Mermaid's page has a table of the fifteen forms the data can take. Each is read and scheduled as Mermaid schedules it; the corpus checks the start and end of every task to the millisecond.

| Feature | Example | Status | Details |
|---|---|---|---|
| Id, start date, end date | `A :a, 2024-01-01, 2024-01-03` | Supported | An end date is exclusive: this task is two days, 1 and 2 January. `inclusiveEndDates` changes that ([below](#not-in-mermaids-docs)). |
| Id, start date, length | `A :a, 2024-01-01, 3d` | Supported | |
| Id, `after` another task, end date or length | `A :b, after a, 2d` | Supported | Starts where task `a` ends. |
| Id, start, `until` another task | `A :d, 2024-01-01, until b` | Supported | Ends where task `b` starts. |
| Id, `after`, `until` | `A :e, after a, until c` | Supported | |
| The same forms without an id | `A :2024-01-01, 3d`, `A :after a, 2d` | Supported | The task gets Mermaid's id, `task1`, `task2`, …, which a tap on it returns. |
| An end date only | `A :2024-01-09` | Supported | Starts where the task before it ends. |
| A length only | `A :3d` | Supported | |
| `until` only | `A :until c` | Supported | |
| `after` several tasks | `cherry :c, after b a, 1d` | Supported | Starts when the last of them ends. |
| `until` several tasks | `kiwi :d, 2017-07-20, until b c` | Supported | Ends when the first of them starts. |
| `after` or `until` a task that does not exist | `B :after zz, 2d` | Drawn differently | Mermaid uses today's date from the browser's clock. merfolk uses the time the app passes (`MermaidOptions(now = …)`, Swift `MermaidOptions(now:)`), and without it 1 January 1970, so by default the task jumps to 1970. Why: deliberate, the core never reads a clock, so a chart draws the same until the app asks for today ([the today line](../differences-from-mermaid.md#gantt-the-today-line)). |
| The first task with no start | `A :2d` as the first task | Drawn differently | Mermaid draws nothing. merfolk starts the task at the app's time (1 January 1970 without one), draws the rest, and `merfolk check` warns with `MF2521`. |

### Duration format

| Feature | Example | Status | Details |
|---|---|---|---|
| `ms`, `s`, `m`, `h`, `d`, `w`, `M` and `y` | `500ms`, `30s`, `30m`, `4h`, `3d`, `2w`, `1M`, `1y` | Supported | Months and years are calendar months and years, as dayjs adds them. |
| Decimals | `1.5d`, `0.5h` | Supported | Added as Mermaid's date library adds them: days and weeks are rounded to whole days (`1.5d` is two days, `1.5w` eleven), months and years are cut to whole ones (`1.7M` is one month), and hours, minutes, seconds and milliseconds keep their decimals (`0.5h` is 30 minutes). |
| A length that is not one | `3dX` | Supported | Ignored, as Mermaid ignores it: the task has no length. |

## Title

| Feature | Example | Status | Details |
|---|---|---|---|
| `title` | `title Release plan` | Supported | Centred above the chart, with runs of spaces drawn as one, as Mermaid's SVG text draws it. |

## Excludes

| Feature | Example | Status | Details |
|---|---|---|---|
| `excludes weekends` | `excludes weekends` | Supported | Saturdays and Sundays are skipped and shaded in `excludeBkgColor`. |
| Days of the week | `excludes sunday, friday` | Supported | In any case. |
| Dates | `excludes 2024-01-10` | Supported | In `YYYY-MM-DD` or in the chart's `dateFormat`. |
| Several `excludes` lines | `excludes weekends`, then `excludes 2025-05-01` | Supported | Their days add up, as Mermaid's page describes. |
| The word `weekdays` | `excludes weekdays` | Supported | No effect, as in Mermaid (its page warns about this). |
| Shaded days on a chart longer than five years | tasks from 2000 to 2010, with `excludes weekends` | Supported | As in Mermaid, the excluded days are still skipped but not shaded when the chart spans six years or more. |

### Weekend

| Feature | Example | Status | Details |
|---|---|---|---|
| `weekend friday` | `weekend friday` | Supported | With `excludes weekends`, Friday and Saturday are skipped instead. |
| `weekend saturday` | `weekend saturday` | Supported | The default: Saturday and Sunday. |
| Any other day | `weekend sunday` | Supported | Rejected, as in Mermaid. Mermaid's grammar has only `weekend friday` and `weekend saturday`, so a weekend is Friday and Saturday or Saturday and Sunday, nothing else. Any other word makes the line a task with no data: Mermaid rejects the chart, and so does merfolk (`MF1003`, "Expected ':' and the task's data after 'weekend sunday'"). The views skip the line and keep the Saturday and Sunday weekend. To skip other days, name them: `excludes sunday, monday`. |

## Section statements

| Feature | Example | Status | Details |
|---|---|---|---|
| `section` | `section Development` | Supported | The name is drawn at the left of the section's rows, and the rows are banded in the section's colour: four colours in turn by default (`sectionBkgColor`, `altSectionBkgColor`, `sectionBkgColor2`, `altSectionBkgColor`, at Mermaid's 20% opacity). |
| A line break in a section name | `section Phase one<br>Build` | Supported | Drawn on two lines, as in Mermaid. |
| Tasks before any `section` | `A :a, 2024-01-01, 2d` right after `gantt` | Supported | Drawn without a section name, as in Mermaid. |
| `section` with no name | `section` on a line of its own | Supported | Mermaid's page says the name is required. Mermaid takes the whole next line as the name (its keyword's space can be a line break), so the task on that line is lost; merfolk does the same. |

## Milestones

| Feature | Example | Status | Details |
|---|---|---|---|
| `milestone` | `Release :milestone, m1, 2024-01-25, 0d` | Supported | A diamond, a bar's height wide, centred at the start plus half the length, as Mermaid's page describes; its name beside it in italics. |

## Vertical Markers

| Feature | Example | Status | Details |
|---|---|---|---|
| `vert` | `Deadline :vert, v1, 2024-01-20, 0d` | Supported | A line down the whole chart in `vertLineColor`, taking no row, with its name below it. At Mermaid's sizes the name is where Mermaid puts it; with the larger bars that larger text gives, merfolk moves it down with them, so it never runs into the line. |

## Setting dates

### Input date format

| Feature | Example | Status | Details |
|---|---|---|---|
| `dateFormat` | `dateFormat YYYY-MM-DD` | Supported | Read with dayjs's strict parsing and the plugins Mermaid loads, ported line by line. |
| Year: `YYYY`, `YY` | `dateFormat YY-MM-DD` | Supported | |
| Quarter: `Q` | `dateFormat YYYY Q`, `2014 3` | Supported | The first day of the quarter. |
| Month: `M`, `MM`, `MMM`, `MMMM` | `dateFormat MMM D YYYY`, `Jan 6 2014` | Supported | Month names in English, the only language Mermaid loads. |
| Day: `D`, `DD`, `Do` | `dateFormat Do MMMM YYYY`, `6th January 2014` | Supported | |
| Day of the year: `DDD`, `DDDD` | `dateFormat YYYY DDD`, `2014 40` | Drawn differently | Mermaid's page lists them, but Mermaid 12.2.0's date library cannot read them, and the date falls through to JavaScript's own reader, which cannot either: Mermaid draws nothing. merfolk reads them the same way and fails the same way, then draws the task's row without a bar, with `MF2521` from `merfolk check`. Use a month and day instead. |
| Unix time in seconds: `X` | `dateFormat X`, `A :a, 0, 71` | Supported | As in Mermaid, a start written in digits only is read as milliseconds, not seconds (`1410715640` as a start is 17 January 1970), while an end is read as seconds; Mermaid's bar chart example relies on this ([below](#examples)). A decimal, `1410715640.579`, is not read: Mermaid draws nothing, merfolk draws the row without a bar (`MF2521`). |
| Unix time in milliseconds: `x` | `dateFormat x`, `1410715640579` | Supported | |
| Time: `H`, `HH`, `h`, `hh`, `a`, `A`, `m`, `mm`, `s`, `ss`, `S`, `SS`, `SSS` | `dateFormat YYYY-MM-DD h:mm a`, `2014-01-06 1:45 pm` | Supported | |
| UTC offset: `Z`, `ZZ` | `dateFormat YYYY-MM-DDTHH:mmZ`, `2014-01-06T13:45+02:00` | Drawn differently | Read as Mermaid reads it, and placed in UTC: this date is drawn at 11:45. Mermaid moves it to the browser's time zone, so in California it draws 03:45. Why: deliberate, merfolk reads every date as Mermaid does in a browser set to UTC, so a chart never moves with the phone's time zone ([the today line](../differences-from-mermaid.md#gantt-the-today-line)). |
| A format in lower case | `dateFormat yyyy-mm-dd` | Supported | As in Mermaid, and silently wrong in both: dayjs's tokens are case-sensitive, so `yyyy` and `dd` are not the year and the day, and `mm` is minutes. A start date falls back to JavaScript's own date reader and is read; an end date is not read at all, so `B :b, 2024-01-20, 2024-01-25` has no length. Neither Mermaid nor merfolk says anything (fixture `gantt-dates/lowercase-format`). Write `YYYY-MM-DD`. |
| Localized formats: `L`, `LL`, `LLL`, `LLLL`, `LT`, `LTS`, `l`, `ll`, `lll`, `llll` | `dateFormat L`, `01/15/2024` | Supported | As in Mermaid, the format reads nothing: the English locale Mermaid loads cannot expand these, so dayjs fails on every date. A start is read by JavaScript's own date reader (`01/15/2024` and `January 15 2024` both work); an end date is not read at all, so a task written as start, end has no length. No note in either (fixture `gantt-dates/format-localized`). Give a length, or write the format out: `MM/DD/YYYY`. |
| Tokens Mermaid's page leaves out: weekday names `ddd`, `dddd`; the ISO week `W`; the hour from 1 to 24 `kk`; text in brackets, `[week]` | `dateFormat YYYY-MM-DD ddd`, `2024-01-08 Mon` | Supported | Read as Mermaid reads them (fixtures `gantt-dates/format-weekday-name` and `format-advanced-tokens`). A weekday name or week number that is not the date's own can leave the date unread: with this format, `2024-01-08 Tue` makes Mermaid draw nothing, and merfolk draws that task's row without a bar, with `MF2521` from `merfolk check`. |
| Week and time zone tokens: `w`, `ww`, `wo`, `gggg`, `z`, `zzz` | `dateFormat YYYY-ww`, or `dateFormat YYYY-MM-DD z` | Drawn differently | Mermaid does not load the dayjs plugins that write these, so writing a date back in the format stops it ("t.week is not a function"), and Mermaid draws nothing. merfolk places the dates it can read and draws the other tasks' rows without a bar, with `MF2521` from `merfolk check` ("dayjs cannot format 'w' without its week or time zone plugin"). Why: deliberate, so a chart still shows ([`MF2521`](../../conformance/diagnostics.md#mf2521)). Leave these out of `dateFormat`. |
| A date the format does not match | `2024-01-05` with `dateFormat DD-MM-YYYY` | Supported | Read by JavaScript's own date reader, as Mermaid falls back to it (V8's rules, ported). |
| A start date nothing can read | `A :a, soon, 2d` | Drawn differently | Mermaid draws nothing. merfolk draws the task's row without a bar and the rest of the chart, with `MF2521` from `merfolk check`. |

### Output date format on the axis

| Feature | Example | Status | Details |
|---|---|---|---|
| `axisFormat` | `axisFormat %Y-%m-%d` | Supported | d3's time format, ported, in d3's English locale. The default is `%Y-%m-%d`, or `%d` when `dateFormat` is `D`, as in Mermaid. |
| Names: `%a`, `%A`, `%b`, `%B`, `%p` | `axisFormat %a %d %b` | Supported | In English, as d3 writes them. |
| Numbers: `%d`, `%e`, `%H`, `%I`, `%j`, `%m`, `%M`, `%L`, `%S`, `%U`, `%w`, `%W`, `%y`, `%Y`, `%%` | `axisFormat %H:%M` | Supported | |
| `%c`, `%x`, `%X` | `axisFormat %x` | Supported | As d3 writes them, which is not what Mermaid's page says: `%c` is `3/6/2024, 12:00:00 AM` (the page says `%a %b %e %H:%M:%S %Y`), `%x` is `3/6/2024` and `%X` is `12:00:00 AM`. Mermaid draws the same. |
| `%Z` | `axisFormat %H:%M %Z` | Drawn differently | Always `+0000`, since merfolk reads dates in UTC; Mermaid writes the browser's offset, such as `-0800`. |
| d3's other directives | `%q`, `%s`, `%Q`, `%u`, `%V`, `%G`, `%f` | Supported | Not on Mermaid's page, but d3 writes them, and so does merfolk. |

### Axis ticks

| Feature | Example | Status | Details |
|---|---|---|---|
| `tickInterval` | `tickInterval 1week` | Supported | `millisecond`, `second`, `minute`, `hour`, `day`, `week` or `month`, after a whole number from 1. |
| A `tickInterval` Mermaid does not take | `tickInterval 1decade`, `tickInterval 0day` | Supported | Ignored without a note, as in Mermaid: d3's automatic ticks are drawn. |
| An interval that would give more than 10,000 ticks | `tickInterval 1millisecond` on a chart of weeks | Supported | Automatic ticks instead, as in Mermaid. |
| `weekday` for week ticks | `weekday monday` | Supported | Week ticks fall on that day; Sunday by default. The day is one of `monday`, `tuesday`, `wednesday`, `thursday`, `friday`, `saturday` and `sunday`, in full. |
| `weekday` with another word | `weekday mon` | Supported | Rejected, as in Mermaid. Mermaid's grammar has only the seven full names, so the line is read as a task with no data: Mermaid rejects the chart, and so does merfolk (`MF1003`, "Expected ':' and the task's data after 'weekday mon'"). The views skip the line and tick on Sundays. |

## Output in compact mode

| Feature | Example | Status | Details |
|---|---|---|---|
| `displayMode: compact` | `---` `displayMode: compact` `---`, or `config:` `gantt:` `displayMode: compact` | Supported | Each section's tasks share rows, as in Mermaid: in order of their start, a task goes on the first row whose last task has ended by then, so the section, its band and the chart are only as tall as the tasks that overlap need. A task merfolk cannot place, whose chart Mermaid does not draw at all, takes a row of its own below its section's shared ones. On a phone, where the task names are pinned, every task keeps its row ([below](#at-a-phones-width)). |
| `vert` markers in compact mode | `displayMode: compact` with `Freeze :vert, v1, 2024-01-10, 0d` | Drawn differently | merfolk draws the line as tall as the shared rows, with its label below the chart, as without compact mode. Mermaid makes the line as tall as the rows would be if none were shared, so the label falls below the picture's edge and is cut off. Why: deliberate, so the label shows. |

## Comments

| Feature | Example | Status | Details |
|---|---|---|---|
| `%%` comment on its own line | `%% this is a comment` | Supported | |
| `%%` after a task's data | `A :a, 2024-01-01, 2d %% note` | Supported | Mermaid's page says a comment must be on its own line. Here Mermaid reads `2d %% note` as the task's length, which is not a length, so the task has none; merfolk does the same. |

## Styling

| Feature | Example | Status | Details |
|---|---|---|---|
| CSS classes and a stylesheet: `grid.tick`, `grid.path`, `taskText`, `taskTextOutsideRight`, `taskTextOutsideLeft`, `todayMarker`, and the rest of Mermaid's Gantt classes | `.taskText { fill: white; }` | Not supported | merfolk draws natively, with no CSS. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Recolour with `themeVariables`, below, or from the app ([theming guide](../theming.md)). |
| Colours through `themeVariables` | `themeVariables:` `taskBkgColor: '#ffcc00'` | Supported | merfolk reads `taskBkgColor`, `taskBorderColor`, `taskTextColor`, `taskTextOutsideColor`, `taskTextDarkColor`, `taskTextClickableColor`, `activeTaskBkgColor`, `activeTaskBorderColor`, `doneTaskBkgColor`, `doneTaskBorderColor`, `critBkgColor`, `critBorderColor`, `sectionBkgColor`, `altSectionBkgColor`, `sectionBkgColor2`, `excludeBkgColor`, `todayLineColor`, `vertLineColor`, `titleColor` and `textColor` (the axis and the grid, at 80%). A value that is not a colour is ignored with warning `MF4001`. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| `gridColor` | `themeVariables:` `gridColor: '#ff0000'` | Supported | No note. Mermaid's stylesheet sets it on the tick groups, but d3 draws each tick line in the page's text colour, so it does not show in Mermaid either. merfolk draws the grid in `textColor` at 80%. |
| Task label inside or beside its bar | a long name on a short bar | Supported | Inside when it fits, else to the right of the bar, or to its left when the right edge is too near, as Mermaid's `taskTextOutsideRight` and `taskTextOutsideLeft` place it. |

## Today marker

| Feature | Example | Status | Details |
|---|---|---|---|
| The line at today's date | any chart that spans today | Drawn differently | Mermaid draws it from the browser's clock. merfolk draws it only when the app passes the time (`MermaidOptions(now = …)`, Swift `MermaidOptions(now:)`, with an optional time zone); without it there is no line. Why: deliberate, the core never reads a clock ([the today line](../differences-from-mermaid.md#gantt-the-today-line)). |
| `todayMarker` with a style | `todayMarker stroke-width:5px,stroke:#0f0,opacity:0.5` | Supported | merfolk reads `stroke`, `stroke-width`, `stroke-dasharray`, `opacity` and `stroke-opacity`. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| Other CSS in `todayMarker` | `todayMarker display:none` | Ignored | No note; the line is drawn. Mermaid applies any CSS there. Use `todayMarker off` to hide it. Why: deliberate, merfolk has no CSS. |
| `todayMarker off` | `todayMarker off` | Supported | No line, whatever the app's time. |

## Configuration

| Feature | Example | Status | Details |
|---|---|---|---|
| Settings from the web page (`mermaid.ganttConfig`, `mermaid.initialize`) | `mermaid.ganttConfig = { barHeight: 30 }` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each chart takes its settings from its own frontmatter or `%%{init}%%` directive ([settings](#settings)); the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |
| `mirrorActor` and `bottomMarginAdj`, which Mermaid's page lists | `gantt:` `mirrorActor: true` | Supported | Info `MF2008`. Neither is a Gantt setting in Mermaid 12.2.0 (they belong to sequence diagrams), and Mermaid's Gantt renderer does not read them either. |

## Interaction

| Feature | Example | Status | Details |
|---|---|---|---|
| `click` with a link | `click cl1 href "https://mermaidjs.github.io/"` | Data only | Never opened. A tap on the task carries it (`event.link`), cleaned as Mermaid cleans it (`javascript:` and other unsafe schemes become `about:blank`); it is also in the parsed diagram, `GanttModel.tasks[i].click` (preview API). The task's name is drawn bold in `taskTextClickableColor`, as Mermaid marks it. Why: deliberate ([links](../../README.md#links-in-diagrams-open-them-yourself-carefully)). |
| `click` with a callback | `click cl2 call printArguments("test1", "test2", test3)` | Data only | Never called. The tap event carries the name and the arguments (`callback`, `callbackArguments`), split at commas outside quotes, and the task's id when there are none, as Mermaid passes them. Mermaid runs a callback only under `securityLevel: loose`; merfolk hands it over whatever the level. |
| A link and a callback together | `click c href "https://…" call cb()` | Data only | Both are carried. |
| Several tasks at once | `click a,b href "https://…"` | Data only | Each task gets the link. |
| A `click` above its task, or naming no task | `click a href "https://x.com"`, then `A :a, 2024-01-01, 3d` | Supported | Dropped without a note, as in Mermaid: a `click` applies only to the tasks already written above it, so this task has no link, no callback and no bold name. Put `click` lines after the tasks they name. |
| A link, a callback or a description left open | `click a href "https://x`, `click a call cb(`, `accDescr {` with no `}` | Supported | Rejected, as in Mermaid. When the input ends inside a link's quotes, a callback's parentheses or a multi-line `accDescr { … }`, Mermaid rejects the chart, and so does merfolk (`MF1005`, such as "A click callback is not closed with ')' before the end of the input"). The views skip an open `click` and draw the rest of the chart; an open `accDescr {` takes the rest of the source with it, so the views draw nothing. |

## Examples

| Feature | Example | Status | Details |
|---|---|---|---|
| A bar chart drawn as a Gantt chart | `dateFormat X`, `axisFormat %s`, `71 : 0, 71` | Supported | Each bar starts at 0 and is its number of seconds long, as in Mermaid. |
| The timeline sampler | frontmatter with YAML comments, `displayMode: compact` and `themeCSS`; `tickInterval 1decade` | Drawn differently | Read as Mermaid reads it (it is in the corpus). Its `themeCSS` is ignored (info `MF2008`), `1decade` gives automatic ticks as in Mermaid, and compact mode shares rows as Mermaid does. |

## Settings

Every key of the `gantt:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `gantt:` …) or a directive (`%%{init: {"gantt": {…}}}%%`). A number outside the range merfolk takes (`useWidth` 1 to 10,000; `numberSectionStyles` 1 to 1,000; the other sizes 0 to 1,000) is moved to the nearer end, with warning `MF2008`; a value of the wrong kind is ignored with info `MF2008`.

| Feature | Example | Status | Details |
|---|---|---|---|
| `titleTopMargin` | `titleTopMargin: 30` | Supported | Where the title's baseline is, and how far the today line stays from the top and bottom. |
| `barHeight` | `barHeight: 30` | Supported | When it is not set, merfolk's default grows with the app's text size: Mermaid's 20, scaled from its 11-pixel text to the app's. |
| `barGap` | `barGap: 8` | Supported | As `barHeight`: Mermaid's 4, scaled the same way. |
| `topPadding` | `topPadding: 60` | Supported | |
| `rightPadding` | `rightPadding: 80` | Supported | |
| `leftPadding` | `leftPadding: 120` | Supported | Where the bars start; the section names are drawn in the space it leaves. |
| `gridLineStartPadding` | `gridLineStartPadding: 40` | Supported | |
| `numberSectionStyles` | `numberSectionStyles: 2` | Supported | How many section colours alternate. Above 4, as in Mermaid, which has styles for four, the fifth section and later ones get black bars and grey bands. |
| `axisFormat` | `axisFormat: '%d/%m'` | Supported | An `axisFormat` statement in the chart wins. |
| `tickInterval` | `tickInterval: 1week` | Supported | A `tickInterval` statement in the chart wins. |
| `topAxis` | `topAxis: true` | Supported | The dates are drawn above the chart as well as below. |
| `displayMode` | `displayMode: compact` | Supported | See [compact mode](#output-in-compact-mode). |
| `useWidth` | `useWidth: 800` | Supported | The chart's width as written and in views at least 600 points wide. Without it the chart is as wide as the view (Mermaid makes it as wide as the page element it is in), or 1,200 points as written. Not used on a phone, where the chart is laid out to scroll ([below](#at-a-phones-width)). |
| `fontSize` | `fontSize: 14` | Ignored | Info `MF2008` ("the host sets the font"). Why: deliberate, the app sets fonts ([fonts](../differences-from-mermaid.md#fonts)). |
| `sectionFontSize` | `sectionFontSize: 20` | Ignored | As `fontSize`. |
| `weekday` | `weekday: monday` | Supported | Info `MF2008`. It has no effect in Mermaid either: the chart's own `weekday`, Sunday unless the chart says otherwise, always wins over it. Write `weekday monday` in the chart ([axis ticks](#axis-ticks)). |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the chart to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `theme` | `theme: dark` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. In Mermaid it sets the theme for this type alone, as the global `theme` does for every type. |
| `look` | `look: classic` | Supported | Info `MF2008`. Mermaid's Gantt renderer does not read the look, so it changes nothing there either. |
| `layout` | `layout: elk` | Supported | Info `MF2008`. Mermaid's Gantt renderer has one layout too, so it changes nothing there either. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes that its Gantt page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `inclusiveEndDates` | `inclusiveEndDates` | Supported | An end date then includes its own day: `2024-01-01, 2024-01-03` is three days. |
| `includes` | `includes 2024-01-06` | Supported | Days that are never excluded, even when `excludes` names them. |
| `topAxis` as a statement | `topAxis` | Supported | Mermaid rejects it (its grammar calls a function its database does not have), and so does merfolk (`MF1522`, which says to set `gantt.topAxis` instead). The views draw the dates above the chart too. |
| No `dateFormat` | `A :a, 2024-01-01, 2024-01-03` with no `dateFormat` line | Supported | Mermaid's page says the default is `YYYY-MM-DD`, but Mermaid's database starts with no format: a start date is read by JavaScript's own date reader, and an end date is not read at all, so this task has no length. merfolk does the same. Write `dateFormat YYYY-MM-DD` when you give end dates. |
| A `dateFormat` with no date in it | `dateFormat HH:mm` | Drawn differently | The day is taken from today: Mermaid's, from the browser's clock; merfolk's, from the time the app passes, else 1 January 1970. The times are the same, so a chart whose axis shows only times looks the same. |
| A frontmatter title | `---` `title: Release plan` `---` | Drawn differently | Not drawn; used as the chart's accessibility label when there is no `accTitle` or `title`. Mermaid draws it as it draws `title`, unless the chart has a `title` too. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| `accTitle` and `accDescr` | `accTitle: Release plan` | Supported | The screen reader's label and description for the chart ([common features](common.md#accessibility)). Beyond Mermaid, each task is its own screen-reader element, read with its states and dates ("Parser, active, critical, 2026-11-12 to 2026-11-24"), and each section and marker too. |
| A description over several lines | `accDescr {` … `}` | Supported | |
| `accDescription` | `accDescription Plan` | Supported | Rejected, as in Mermaid. Mermaid's lexer has the word but its grammar has no statement for it, so Mermaid rejects it, and so does merfolk (`MF1003`, which suggests `accDescr: …`). |
| Keywords in any case | `DATEFORMAT YYYY-MM-DD`, `SECTION One`, `EXCLUDES weekends` | Supported | Every keyword after the header, as in Mermaid's grammar. The header itself must be written `gantt`: Mermaid rejects `GANTT`, and so does merfolk (`MF1001`). |
| A keyword with nothing after it | `title` or `dateFormat` alone on a line | Supported | As with `section` ([above](#section-statements)), Mermaid takes the next line as its text, and so does merfolk. |
| `;` | `A :a, 2024-01-01, 2d; B :b, 2024-01-01, 3d` | Supported | `;` does not separate statements in a Gantt chart. It ends a task's data, and what follows is read as the next task's name: here a task named `; B`. A `;` at the end of a line makes Mermaid reject the chart, and merfolk too (`MF1003`). |
| `#` after a task's data | `A :a, 2024-01-01, 2d # note` | Supported | Rejected, as in Mermaid. `#` ends a task's data, so Mermaid reads `# note` as a task with no data and rejects the chart; so does merfolk (`MF1003`). In a title or a section name, `#` is text. |
| A task name that starts with a date | `2024-01-01 release :a, 2024-01-01, 2d` | Supported | Rejected, as in Mermaid. Mermaid reads the date as a date, not a name, and rejects the chart; so does merfolk (`MF1003`, which says why). Put a word first: `Release 2024-01-01`. |
| Two tasks with the same id | `A :a, 2024-01-01, 2d`, then `B :a, 2024-02-01, 2d` | Supported | Both are drawn; `after a` means the later one, as in Mermaid. |
| Section names that are whole numbers | `section 2`, then `section 1` | Supported | Drawn as Mermaid draws them, quirk included: Mermaid places the section names in JavaScript's object key order, which puts whole numbers first, in number order, so a name can sit beside another section's tasks. Give such sections a word too (`section Phase 2`). |
| HTML in names | `<b>Bold</b> :a, 2024-01-01, 2d` | Supported | Drawn as written, tags and all, as Mermaid's Gantt renderer draws task names, section names and the title. |
| `<br>` in a task name or the title | `One<br>two :a, 2024-01-01, 2d` | Supported | Drawn as written, as in Mermaid. Only section names break lines ([above](#section-statements)). |
| Markdown | `` `**bold**` :a, 2024-01-01, 2d `` | Supported | Drawn as written, as in Mermaid: Gantt text is not Markdown. |
| Entity codes | `Fish #amp; chips :a, 2024-01-01, 2d` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#amp;` where Mermaid shows `&`. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`). `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`) draws the chart as written, 1,200 points wide unless `useWidth` says otherwise. `MermaidAdaptation.TRANSCRIPT` draws a Gantt chart as `ADAPTIVE` does. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width); [the Gantt design](../design/2026-11-22-gantt-charts.md), choice 6).

| Feature | Example | Status | Details |
|---|---|---|---|
| A view at least 600 points wide | a tablet, or a phone held sideways | Supported | Mermaid's layout, as wide as the view (rounded down to merfolk's width steps, about 10% apart), as Mermaid makes the chart as wide as the page element it is in. A view that can grow sideways draws it as written. |
| Task names in a pinned column | any chart, in a view under 600 points wide | Drawn differently | The scene reports `pinnedColumn`. Task names are drawn in a column at the left, as wide as the widest name and its padding, but no wider than 40% of the view's width, or 96 points where 40% is less; names longer than that are wrapped, and a word wider than the column is cut into pieces, while a chart with short names gets a narrow column. The column has a row for each section's name. The column stays in place while the chart pans sideways, in the view or in a scrolling parent. |
| Compact mode has no effect | `displayMode: compact`, in a view under 600 points wide | Drawn differently | Each task keeps a row of its own in the pinned layout, whose column names one task a row. |
| The axis stays at the top | a long chart in a scrolling list | Drawn differently | In the pinned layout the dates are drawn above the chart, and drawn again at the top of what is visible when the chart scrolls past them. |
| The timeline scrolls sideways | a chart of many weeks | Drawn differently | In the pinned layout a day is 12 points wide, the timeline at least as wide as the space left beside the names and at most 3,000 points; the chart pans sideways. |

## Limits

Mermaid has no limit on the number of tasks, and its only bound on the work is the excluded-day walk below. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`, and `MermaidConfiguration.workBudget`). The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 tasks | 2,001 task lines | Not supported | Error `MF3002`; the chart fails and the views draw nothing. |
| A task whose excluded days Mermaid gives up on | `A :a, 2000-01-01, 40000d` with `excludes weekends` | Drawn differently | Mermaid walks each task day by day, adding a day for each excluded one, and gives up once it has added 10,000 days: here it draws nothing. merfolk draws the tasks it can place, with `MF2521` from `merfolk check`. |
| A task whose walk passes 20,000 days, which Mermaid draws | `A :a, 2000-01-01, 20000d`, then `B :b, after a, 2d`, with `excludes weekends` | Drawn differently | Mermaid schedules this chart: its walk is about 28,000 days but adds fewer than 10,000, so `A` ends on 2076-08-28 and `B` follows it. merfolk stops one task's walk after 20,000 days (about 55 years), so the strict schedule fails, and `merfolk check` warns with `MF2521` ("The Gantt chart takes too much work to schedule"). The views end `A` where the walk stopped (2070-05-25 here) and draw every later task earlier than Mermaid does. Past 50,000 days of walking over the whole chart, the later tasks are drawn without their added days. The whole chart's walk is also charged to the work budget, a unit a day; past the budget the chart fails with `MF3004`. Why: deliberate, to bound the work on a phone (Mermaid takes seconds on a task of millennia) ([the Gantt design](../design/2026-11-22-gantt-charts.md), choice 4). |
