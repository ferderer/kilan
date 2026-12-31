# Which bracket groups are broken in existing code, and would a rule based on width agree?
# python3 width.py 120 $(find src/main example -name '*.kl')
import re,sys,collections
TOK=re.compile(r'''//.*|b?'(?:\\u\{[^}]*\}|\\x..|\\.|[^'\\])'|"(?:\\.|\{(?:[^{}"]|"(?:\\.|[^"\\])*")*\}|[^"\\{])*"|[A-Za-z_\u00c0-\uffff][\w]*|\d[\w.]*(?:e[-+]?\d+)?|\.\.|[-+*/%=!<>]=|=>|->|&&|\|\||\S''')
O,C='([{',')]}'
r=collections.Counter(); ex=collections.defaultdict(list)
for f in sys.argv[2:]:
    W=int(sys.argv[1]); T=open(f,encoding='utf8').read().split('\n')
    toks=[]
    for i,l in enumerate(T):
        for m in TOK.finditer(l): toks.append((m.group(),i,m.start()))
    st=[];pairs=[]
    for k,(t,i,c) in enumerate(toks):
        if t in O: st.append(k)
        elif t in C and st: pairs.append((st.pop(),k))
    for a,b in pairs:
        t,i,c=toks[a]; _,j,_=toks[b]
        inner=toks[a+1:b]
        if i==j or not inner: continue
        if any(x[0].startswith('//') for x in inner): r['has comment']+=1; continue
        # statement blocks contain several lines without commas at depth 0
        depth=0;commas=0
        for x in inner:
            if x[0] in O: depth+=1
            elif x[0] in C: depth-=1
            elif x[0]==',' and depth==0: commas+=1
        block = t=='{' and not commas
        if block:
            body=[l for l in T[i+1:j]]
            single=len([l for l in body if l.strip()])==1
            if single:
                joined=T[i].rstrip()+' '+body[0].strip()+' '+T[j].strip()
                r['block with one line, broken: '+('fits' if len(joined)<=W else 'does not fit')]+=1
            continue
        joined=T[i].rstrip()+' '.join(l.strip() for l in T[i+1:j])+T[j].strip()
        kind='list' if t!='{' else 'fields or variants'
        fits=len(joined)<=W
        r[kind+' broken: '+('fits' if fits else 'does not fit')]+=1
        if fits and len(ex[kind])<4: ex[kind].append((f,i+1,joined.strip()[:110]))
    for i,l in enumerate(T):
        if len(l)>W: r['line too long']+=1
        if re.match(r'\s*(pub |default |provide |pure )*(fn|if|while|for|impl|test|verify)\b.*\{ .*\}$',l): r['block on one line: '+re.search(r'\b(fn|if|while|for|impl|test|verify)\b',l).group()]+=1
        if re.match(r'\s*\.\w',l): r['line starts with a dot']+=1
print(W); [print('  ',k,v) for k,v in sorted(r.items())]
for k,v in ex.items(): print(k); [print('   ',*x) for x in v]
