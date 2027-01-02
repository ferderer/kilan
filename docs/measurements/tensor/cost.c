/* How long OpenBLAS computes, and how long it takes to copy what goes in and out. */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
void scipy_cblas_dgemm64_(int, int, int, int64_t, int64_t, int64_t, double, const double *, int64_t, const double *, int64_t, double, double *, int64_t);
void scipy_cblas_daxpy64_(int64_t, double, const double *, int64_t, double *, int64_t);
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1e6 + t.tv_nsec / 1e3; }
static double *numbers(int64_t n) { double *a = malloc(n * 8); for (int64_t i = 0; i < n; i++) a[i] = (double) (i % 97) / 97; return a; }
#define BEST(result, ...) double result = 1e18; for (int run = 0; run < 7; run++) { double start = now(); __VA_ARGS__; double time = now() - start; if (time < result) result = time; }
int main(void) {
    puts("product of two matrices, n x n");
    for (int64_t n = 10; n <= 2000; n = n == 10 ? 100 : n == 100 ? 500 : n + 500 + 500 * (n == 1000)) {
        double *a = numbers(n * n), *b = numbers(n * n), *c = numbers(n * n);
        BEST(compute, scipy_cblas_dgemm64_(101, 111, 111, n, n, n, 1, a, n, b, n, 0, c, n))
        BEST(copy, { double *x = malloc(n * n * 8), *y = malloc(n * n * 8), *z = malloc(n * n * 8); memcpy(x, a, n * n * 8); memcpy(y, b, n * n * 8); memcpy(z, c, n * n * 8); __asm__ volatile("" : : "r"(x), "r"(y), "r"(z) : "memory"); free(x); free(y); free(z); })
        printf("  n = %4ld: computes %9.1f us, copies %8.1f us, %5.1f %%\n", (long) n, compute, copy, 100 * copy / compute);
    }
    puts("sum of two vectors");
    for (int64_t n = 1000; n <= 10000000; n *= 100) {
        double *a = numbers(n), *b = numbers(n);
        BEST(compute, scipy_cblas_daxpy64_(n, 0.5, a, 1, b, 1))
        BEST(copy, { double *x = malloc(n * 8), *y = malloc(n * 8), *z = malloc(n * 8); memcpy(x, a, n * 8); memcpy(y, b, n * 8); memcpy(z, b, n * 8); __asm__ volatile("" : : "r"(x), "r"(y), "r"(z) : "memory"); free(x); free(y); free(z); })
        printf("  n = %8ld: computes %9.1f us, copies %9.1f us, %5.1f %%\n", (long) n, compute, copy, 100 * copy / compute);
    }
}
