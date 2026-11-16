// SanitizerCoverage trace-pc-guard hooks (https://clang.llvm.org/docs/SanitizerCoverage.html).
// The definitions here override the weak ones in the Address Sanitizer runtime.

#include "MerfolkFuzzCoverage.h"

#include <string.h>

#define MERFOLK_COV_MAX (1u << 20)

static uint8_t counters[MERFOLK_COV_MAX];
static uint32_t count;

void __sanitizer_cov_trace_pc_guard_init(uint32_t *start, uint32_t *stop) {
    if (start == stop || *start) return; // already initialised
    for (uint32_t *guard = start; guard < stop; guard++) {
        // Guard 0 means "not tracked"; edges past the cap share nothing and are skipped.
        *guard = count + 1 < MERFOLK_COV_MAX ? ++count : 0;
    }
}

void __sanitizer_cov_trace_pc_guard(uint32_t *guard) {
    uint32_t g = *guard;
    if (g == 0) return;
    uint8_t c = counters[g];
    if (c != 255) counters[g] = c + 1;
}

size_t merfolk_cov_count(void) { return count == 0 ? 0 : (size_t)count + 1; }

uint8_t *merfolk_cov_counters(void) { return counters; }

void merfolk_cov_reset(void) { memset(counters, 0, (size_t)count + 1); }
