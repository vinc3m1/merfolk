# Third-party notices

merfolk contains code derived from the software below. Each derived file names its source in a header.

## Pele

- Source: https://github.com/obsidianmd/pele, commit `3a2f075` (release 1.13.0)
- Used for: the layout engine. `src/layout/layered.ts`, `src/layout/compound.ts` and the route geometry of `src/svg/edges.ts` are ported to Kotlin (`kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core/layout/pele/`) and Swift (`swift/Sources/MerfolkCore/Layout/Pele/`).
- License: MIT

```
MIT License

Copyright (c) 2026 kepano

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
