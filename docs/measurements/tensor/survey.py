"""Sorts the functions of llama.h by what their types need. Usage: survey.py <llama.h>"""
import collections
import re
import sys

text = re.sub(r"/\*.*?\*/|//[^\n]*", "", open(sys.argv[1]).read(), flags=re.S)
found = collections.Counter()
for result, name, parameters in re.findall(r"LLAMA_API\s+((?:(?!LLAMA_API)[^;(])*?)\b(\w+)\s*\(([^;]*?)\)\s*;", text, re.S):
    all_types = [parameter.strip() for parameter in parameters.split(",")]
    if re.search(r"\(\s*\*|callback|_cb\b|_fn\b|custom_op", result + parameters):
        found["callback"] += 1
    elif any(re.search(r"llama_batch\b(?!\s*\*)|_params\b(?!\s*\*)\s", kind + " ") for kind in [*all_types, result]):
        found["struct by value"] += 1
    elif any("*" in kind and not re.search(r"const|struct|FILE|llama_(memory|model|context|vocab|sampler|adapter)", kind) for kind in all_types):
        found["fills memory of the caller"] += 1
    elif any(re.search(r"const\s+(float|llama_token|int32_t|uint8_t|llama_pos|size_t)\s*\*", kind) for kind in all_types):
        found["array as argument"] += 1
    elif re.search(r"(float|int\w*|llama_\w+)\s*\*$", result.strip()) and "struct" not in result:
        found["array as result"] += 1
    else:
        found["numbers, texts, handles"] += 1
print(sum(found.values()), "functions")
for kind, number in found.most_common():
    print(f"  {number} {kind}")
