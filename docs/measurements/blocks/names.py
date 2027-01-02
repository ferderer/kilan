# How often two libraries have a public class with the same simple name. Usage: names.py <jar>...
import collections, itertools, pathlib, struct, sys, zipfile

def is_public(data):
    """The access flags of a class file stand behind its constants."""
    count, at, i = struct.unpack('>H', data[8:10])[0], 10, 1
    while i < count:
        tag = data[at]
        if tag == 1: at += 3 + struct.unpack('>H', data[at + 1:at + 3])[0]
        elif tag in (5, 6): at += 9; i += 1
        elif tag in (7, 8, 16, 19, 20): at += 3
        elif tag == 15: at += 4
        else: at += 5
        i += 1
    return struct.unpack('>H', data[at:at + 2])[0] & 1

classes = {}
for path in sys.argv[1:]:
    with zipfile.ZipFile(path) as jar:
        names = {n.split('/')[-1][:-6] for n in jar.namelist() if n.endswith('.class') and '$' not in n and '-' not in n and '/internal' not in n and is_public(jar.read(n))}
    classes[pathlib.Path(path).name] = names
owners = collections.defaultdict(set)
for jar, names in classes.items():
    for name in names: owners[name].add(jar)
shared = {n: o for n, o in owners.items() if len(o) > 1}
pairs = list(itertools.combinations(classes, 2))
print(len(classes), 'libraries,', len(owners), 'names,', len(shared), 'of them in more than one')
print(sum(bool(classes[a] & classes[b]) for a, b in pairs), 'of', len(pairs), 'pairs share at least one name')
print(sorted(shared, key=lambda n: -len(shared[n]))[:25])
