#include <stdbool.h>
#include <stdint.h>
#ifdef __cplusplus
#define KL_NOEXCEPT noexcept
#else
#define KL_NOEXCEPT
#endif
typedef struct { const uint8_t *bytes; int64_t length; } kl_bytes;
/* The variant is NULL if there is no error, and empty if it is a defect. */
typedef struct { const char *variant; const char *message; } kl_error;
