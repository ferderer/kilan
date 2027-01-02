# Writes a Kilan program that calls 'parse' for the pieces that the compiler has found.
import sys
blocks = {}
for line in dict.fromkeys(open(sys.argv[1]).read().splitlines()):
    id, block, kind, text = line.split('\t')
    blocks.setdefault(block, []).append((id, kind, text))
quote = lambda t: '"' + t.replace('"', '\\"').replace('{', '\\{').replace('}', '\\}') + '"'
print('''import blocks { Code, Hole, Mistake, Piece, Text }
import html { Html }
import skl { print }
import skl.collections { Vector }

fn show(ids: Vector<String>, pieces: Vector<Piece>) {
    match Html.parse(pieces) {
        mistake: Mistake => { print("mistake in {ids[mistake.piece]}: {mistake.message}") }
        changed: Vector<Piece> => {
            for index in 0..changed.size() {
                match changed[index] {
                    Text(text) => { print("{ids[index]}\\t{text.replace("\\\\", "\\\\\\\\").replace("\\n", "\\\\n")}") }
                    hole: Hole => { print("{ids[index]}\\t{hole.function}\\t{hole.name}") }
                    Code => {}
                }
            }
        }
    }
}

fn main() {''')
for pieces in blocks.values():
    values = [f'Text({quote(t)})' if k == 'Text' else 'Hole {}' if k == 'Hole' else 'Code' for _, k, t in pieces]
    print(f'    show([{", ".join(quote(i) for i, _, _ in pieces)}], [{", ".join(values)}])')
print('}')
