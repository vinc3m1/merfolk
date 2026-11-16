// Edge coverage for the Swift fuzzer (tools/fuzz/README.md). When the fuzzer is built with
// `-sanitize-coverage=edge,trace-pc-guard` (which swiftc allows only together with a sanitizer, so
// with --sanitize=address), the compiler calls the two __sanitizer_cov hooks in coverage.c and these
// counters fill in. Built without it, merfolk_cov_count() stays 0 and the fuzzer runs without
// coverage feedback.

#ifndef MERFOLK_FUZZ_COVERAGE_H
#define MERFOLK_FUZZ_COVERAGE_H

#include <stddef.h>
#include <stdint.h>

/// Number of instrumented edges (0 when the build has no coverage instrumentation).
size_t merfolk_cov_count(void);

/// One hit counter per edge, merfolk_cov_count() of them. Saturates at 255.
uint8_t *merfolk_cov_counters(void);

/// Sets every counter to 0.
void merfolk_cov_reset(void);

#endif
