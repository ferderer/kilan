# Where values stand in real HTML templates. Usage: contexts.py <kind> <directory>, kind is 'go' or 'oky'.
import pathlib, re, sys
kind, root = sys.argv[1:]
URLS = {'href', 'src', 'action', 'formaction', 'poster', 'data-url', 'data-href', 'hx-get', 'hx-post'}
CONTROL = re.compile(r'^-?\s*(if|else|end|range|with|define|block|template|break|continue|/\*|\$\w+\s*:?=|\$\w+\s*,)')
found, files, unbalanced = {}, 0, []

def pieces(text):
    if kind == 'go':
        at = 0
        for m in re.finditer(r'\{\{(.*?)\}\}', text, re.S):
            yield 'text', text[at:m.start()]
            yield ('code' if CONTROL.match(m[1].strip()) else 'value'), m[1].strip()
            at = m.end()
        yield 'text', text[at:]
    else:
        for i, part in enumerate(re.split(r'(?<!\\)`', text)):
            if i % 2 == 0: yield 'code', part; continue
            for j, p in enumerate(re.split(r'(?<!\\)\{([^{}]*)\}', part)): yield ('value' if j % 2 else 'text'), p

def step(state, text):
    """state: text, tag, (attribute, quote or ' ', characters so far), script, style, comment"""
    i = 0
    while i < len(text):
        c = text[i]
        if state == 'text':
            if text.startswith('<!--', i): state = 'comment'
            elif m := re.compile(r'</?([a-zA-Z][\w-]*)').match(text, i): state, step.name, i = 'tag', m[0].lower(), m.end() - 1
        elif state == 'comment':
            if text.startswith('-->', i): state = 'text'
        elif state in ('script', 'style'):
            if text.startswith('</' + state, i): state, step.name = 'tag', '/'
        elif state == 'tag':
            if c == '>': state = {'<script': 'script', '<style': 'style'}.get(step.name, 'text')
            elif m := re.compile(r'([\w:@.-]+)\s*=\s*(["\']?)').match(text, i):
                state, i = (m[1].lower(), m[2] or ' ', 0), m.end() - 1
        else:
            name, quote, count = state
            if c == quote or quote == ' ' and c in ' \n\t': state = 'tag'
            elif quote == ' ' and c == '>': state = 'text'
            else: state = (name, quote, count + 1)
        i += 1
    return state
step.name = ''

for path in sorted(pathlib.Path(root).rglob('*.tmpl' if kind == 'go' else '*.oky')):
    files += 1
    state = 'text'
    for what, text in pieces(path.read_text()):
        if what == 'text': state = step(state, text)
        if what == 'value':
            if isinstance(state, tuple):
                name, quote, count = state
                where = 'attribute without quotes' if quote == ' ' else 'start of a URL' if name in URLS and count == 0 \
                    else 'handler or style attribute' if name.startswith('on') or name == 'style' else 'quoted attribute'
                state = (name, quote, count + 1)
            else: where = {'text': 'text', 'tag': 'inside of a tag'}.get(state, state)
            found[where] = found.get(where, 0) + 1
    if state != 'text': unbalanced.append(path.name)
total = sum(found.values())
print(files, 'files,', total, 'values')
for where, n in sorted(found.items(), key=lambda e: -e[1]): print(f'{n:6} {n / total:6.1%}  {where}')
print(len(unbalanced), 'files do not end in text', unbalanced[:6])
