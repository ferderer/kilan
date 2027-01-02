/* Calls the adapter as a program from QBE would: through C only. */
#include "torch.h"
#include <stdio.h>
#include <stdlib.h>
static kl_error error;
static int failed(const char *what) {
    if (!error.variant) return 0;
    printf("%s: %s: %.110s\n", what, *error.variant ? error.variant : "defect", error.message);
    free((void *) error.message); error = (kl_error) {0}; return 1;
}
int main(void) {
    kl_bytes version = dev_kilan_torch_version(&error);
    printf("LibTorch %.*s\n", (int) version.length, version.bytes);
    int64_t a = dev_kilan_torch_random(2, 3, 7, &error), b = dev_kilan_torch_random(3, 2, 8, &error), c = dev_kilan_torch_product(a, b, &error);
    for (int64_t i = 0; i < dev_kilan_torch_size(c, &error); i++) printf("%s%.9g", i ? ", " : "product: ", dev_kilan_torch_value_at(c, i, &error));
    puts("");
    dev_kilan_torch_product(a, a, &error); failed("wrong shape");
    dev_kilan_torch_size(99, &error); failed("closed handle");
    kl_bytes bytes = dev_kilan_torch_saved(c, &error); printf("saved: %ld bytes\n", (long) bytes.length);
    printf("name: %s\n", dev_kilan_torch_name_of(c, &error).bytes ? "some" : "none");
    /* learn y = 2 x1 - 3 x2 + 1 */
    int64_t x = dev_kilan_torch_random(200, 2, 3, &error), y = dev_kilan_torch_zeros(200, 1, &error), model = dev_kilan_torch_linear(2, 1, &error);
    for (int64_t i = 0; i < 200; i++) dev_kilan_torch_set(y, i, 2 * dev_kilan_torch_value_at(x, 2 * i, &error) - 3 * dev_kilan_torch_value_at(x, 2 * i + 1, &error) + 1, &error);
    for (int step = 0; step <= 2000; step++) { double loss = dev_kilan_torch_learn(model, x, y, 0.1, &error); if (step % 500 == 0) printf("step %4d: %.3g\n", step, loss); }
    failed("learning");
}
