"""Writes what the compiler would generate for a file in C++: the border in C. Usage: border.py <file.kl> <module>"""
import pathlib
import re
import sys

source, module = pathlib.Path(sys.argv[1]), sys.argv[2].replace(".", "_")
cpp = source.with_suffix(".cpp").name
types = {"Bool": "bool", "Int": "int64_t", "Float": "double", "String": "std::string", "Buffer<Byte>": "std::vector<uint8_t>",
         "Option<String>": "std::optional<std::string>", "Option<Buffer<Byte>>": "std::optional<std::vector<uint8_t>>", "": "void"}
given = types | {"String": "std::string_view", "Buffer<Byte>": "std::span<const uint8_t>", "Option<String>": "std::optional<std::string_view>",
                 "Option<Buffer<Byte>>": "std::optional<std::span<const uint8_t>>"}
text = source.read_text()
records = {name: re.findall(r"(\w+): (\w+)", fields) for name, fields in re.findall(r"record (\w+) \{(.*?)\}", text)}
enums = {name: (records.get(under, []), re.findall(r"\w+", variants)) for name, under, variants in re.findall(r"enum (\w+)(?:: (\w+))? \{(.*?)\}", text)}
basic = lambda kind: kind in ("Bool", "Int", "Float")
in_c = lambda kind: types[kind] if basic(kind) or not kind else "kl_bytes"
header, body = [], []
for name, parameters, result, error in re.findall(r"foreign fn (\w+)\((.*?)\)(?: -> (\S+))?(?: raises (\w+))?", text):
    parameters = re.findall(r"(\w+): ([^,]+)", parameters)
    c = ", ".join([f"{in_c(kind)} {parameter}" for parameter, kind in parameters] + ["kl_error *error"])
    header.append(f"{in_c(result)} {module}_{name}({c}) KL_NOEXCEPT;")
    wanted = f"{types[result]} (*)({', '.join(given[kind] for _, kind in parameters)})"
    readable = f"{types[result]} {name}({', '.join(given[kind] for _, kind in parameters)})"
    call = f"{module}::{name}({', '.join(parameter if basic(kind) else f'kl::given<{given[kind]}>({parameter})' for parameter, kind in parameters)})"
    body += [f'static_assert(std::is_same_v<decltype(&{module}::{name}), {wanted}>, "\'{cpp}\' needs \'{readable}\'");',
             f"{in_c(result)} {module}_{name}({c}) noexcept {{", f"    try {{ {'return ' if result else ''}{call if basic(result) or not result else f'kl::returned({call})'}; }}"]
    for variant in enums[error][1] if error else []:
        fields = "".join(f", e.{field}" for field, _ in enums[error][0])
        body.append(f'    catch (const {module}::{variant} &e) {{ kl::raise(error, "{variant}"{fields}); }}')
    body += ['    catch (const std::exception &e) { kl::raise(error, "", e.what()); }', '    catch (...) { kl::raise(error, "", "unknown exception"); }']
    body += ["    return {};" if result else "", "}", ""]
source.with_suffix(".h").write_text("#include \"kilan.h\"\n#ifdef __cplusplus\nextern \"C\" {\n#endif\n" + "\n".join(header) + "\n#ifdef __cplusplus\n}\n#endif\n")
source.with_name(source.stem + "_border.cpp").write_text(f'#include "{source.stem}.h"\n#include "kilan.hpp"\n#include "{cpp}"\n\n' + "\n".join(line for line in body) + "\n")
