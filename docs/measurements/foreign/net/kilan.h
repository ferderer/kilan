#include <stdint.h>
#include <stdbool.h>
/* A text in UTF-8 or a sequence of bytes. What a function returns is allocated with malloc, and Kilan frees it. */
typedef struct { uint8_t *bytes; int64_t length; } kl_bytes;
/* Set by a function that raises an error: the variant, and its message. */
typedef struct { const char *variant; const char *message; } kl_error;
