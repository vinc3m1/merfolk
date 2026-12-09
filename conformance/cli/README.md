# Command-line cases

The cases both `merfolk check` command lines run, so they print the same bytes for the same input: the Kotlin jar (`kotlin/merfolk-cli`, `CheckTest`) and the Swift executable (`swift/CLI`, `MerfolkCLITests`). The command line itself is in [the validation design](../../docs/design/2026-11-29-validation.md), "The command line".

- **Date**: 2026-11-30T00:10-08:00
- **Revised**: 2026-12-09T04:17-08:00 (a Venn diagram, a type Mermaid calls beta that merfolk does not read, and Mermaid's `error` diagram: the first line says merfolk cannot tell whether Mermaid accepts them)

## Layout

```
conformance/cli/
├── inputs/                 # the diagrams the cases name, read relative to conformance/cli/
└── cases/<name>/
    ├── args                # the arguments, one per line, the command (check) first
    ├── stdin.mmd           # optional: standard input, else an empty one
    ├── stdout.txt          # expected standard output, exactly
    ├── stderr.txt          # expected standard error, exactly
    └── exit                # expected exit status, and a line break
```

The inputs are the API review's eight model mistakes (`mistake-*.mmd`, section 5.3 of [the review](../../docs/research/2026-11-29-api-use-case-review.md)), three valid diagrams, a sequence message with a `;` in its text and the same with `#59;` (`message-semicolon*.mmd`), a closing code fence, a file name with quotes, a file with a byte order mark, one that is not UTF-8 (`latin1.mmd`), a Venn diagram, which Mermaid calls beta and merfolk does not read (`beta-venn.mmd`), and Mermaid's `error` diagram (`error-diagram.mmd`).

## Running and regenerating

| Language | Run | Rewrite the expected files |
|---|---|---|
| Kotlin | `cd kotlin && ./gradlew :merfolk-cli:test` (part of `./gradlew check`) | `./gradlew :merfolk-cli:test -Pmerfolk.regenCli` |
| Swift | `swift test --filter MerfolkCLITests` | `MERFOLK_REGEN_CLI=1 swift test --filter MerfolkCLITests`, which must change nothing |

As with the corpus, Kotlin writes the expected files and Swift must match them. A new case is a folder with `args` (and `stdin.mmd`); run the Kotlin rewrite, review the output, then run the Swift tests.
