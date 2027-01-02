#include <cstdlib>
#include <cstring>
#include <exception>
#include <optional>
#include <span>
#include <string>
#include <string_view>
#include <type_traits>
#include <vector>
namespace kl {
inline const char *copy(std::string_view text) { char *result = (char *) std::malloc(text.size() + 1); std::memcpy(result, text.data(), text.size()); result[text.size()] = 0; return result; }
inline void raise(kl_error *error, const char *variant, std::string_view message = "") { *error = {variant, copy(message)}; }
template <class T> kl_bytes returned(const T &value) {
    if constexpr (requires { value.has_value(); }) return value ? returned(*value) : kl_bytes {nullptr, 0};
    else return {(const uint8_t *) copy({(const char *) value.data(), value.size()}), (int64_t) value.size()};
}
template <class T> T given(kl_bytes value) {
    if constexpr (requires (T t) { t.has_value(); }) return value.bytes ? T(given<typename T::value_type>(value)) : T();
    else return T((typename T::const_pointer) value.bytes, (size_t) value.length);
}
}
