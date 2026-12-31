# Variant A of docs/Format-Models.md: line breaks stay, indentation and spaces follow from the tokens.
# python3 keep.py $(find src/main example -name '*.kl')
import re,sys,collections
TOK=re.compile(r'''//.*|b?'(?:\\u\{[^}]*\}|\\.|[^'\\])*'|"(?:\\u\{[^}]*\}|\\.|\{(?:[^{}"]|"(?:\\.|[^"\\])*")*\}|[^"\\{])*"|[^\W\d]\w*|\d[\d_]*(?:\.\d[\d_]*)?(?:[eE][-+]?\d+)?|=>|->|[-+*/%]=|[=!<>]=|&&|\|\||\.\.|\S''')
BIN=set('= => -> + - * / % == != <= >= && || ? | & += -= *= /= %='.split())
AFTER=BIN|{',','(','[','{',':','..','<'}
BEFORE={'.','->','?',':','using','raises','catch','else'}
def generic(line,toks):
    # '<' that belongs to type arguments: written without a space before it, after a name
    g=set();st=[]
    for k,m in enumerate(toks):
        t=m.group()
        if t=='<' and k and toks[k-1].end()==m.start() or t=='<' and k and toks[k-1].group()=='impl': st.append(k)
        elif t=='>' and st: g|={st.pop(),k}
    return g
def space(p,t,pp,gp,gt):
    if p in('(','[') or t in(')',']',',','.') or p=='.' : return False
    if t=='..' or p=='..': return False
    if gt or (gp and p=='<'): return False
    if t=='(' : return p in BIN|{',',':','{','with','in','if','while','match','return','raise','catch','using','for','<','>'} and not (gp and p=='>')
    if t=='[': return p in BIN|{',',':','{','in','return','raise','match'}
    if p=='!' : return False
    if p=='-' and (pp is None or pp in BIN|{'(','[','{',',',':','..','return','?','<','>'}): return False
    if t==':' : return None
    if t=='}' and p=='{': return False
    return True
def fmt(src):
    out=[];stack=[];prev=None;cont=False;base=0
    for line in src.split('\n'):
        ms=list(TOK.finditer(line)); 
        if not ms:
            if out and out[-1]!='' : out.append('')
            continue
        ts=[m.group() for m in ms]; g=generic(line,ms)
        code=[t for t in ts if not t.startswith('//')]
        first=ts[0]; closing=0
        while closing<len(ts) and ts[closing] in ')]}': closing+=1
        st=stack[:]
        for _ in range(closing):
            if st: st.pop()
        opened=stack[len(st)] if closing and len(st)<len(stack) else None
        ind = opened if opened is not None else (stack[-1]+1 if stack else 0)
        if not closing and code and (first in BEFORE or (prev in AFTER-{',','(','[','{'})): ind+=1
        s=''
        for k,t in enumerate(ts):
            if k==0: s=t; continue
            if t.startswith('//'): 
                s+=line[ms[k-1].end():ms[k].start()]+t; continue
            sp=space(ts[k-1],t,ts[k-2] if k>1 else None,(k-1) in g,k in g)
            if sp is None: sp = '?' in ts[:k] and ts[:k].count('?')>sum(1 for q in range(k) if ts[q]==':' and q and line[ms[q].start()-1]==' ')and line[ms[k].start()-1]==' '
            s+=(' ' if sp else '')+t
        out.append('    '*ind+s)
        for t in ts:
            if t in '([{' and len(t)==1: stack.append(ind-1 if t=='{' and first in('using','raises','->') else ind)
            elif t in ')]}' and len(t)==1 and stack: stack.pop()
        if code: prev=code[-1]
    return '\n'.join(out).rstrip('\n')+'\n'
if __name__=='__main__':
    tot=ch=idem=0;tokens=0;kinds=[]
    for f in sys.argv[1:]:
        a=open(f,encoding='utf8').read(); b=fmt(a)
        if fmt(b)!=b: idem+=1
        if [m.group() for m in TOK.finditer(a)]!=[m.group() for m in TOK.finditer(b)]: tokens+=1
        A,B=a.split('\n'),b.split('\n'); tot+=len(A)
        if len(A)!=len(B): kinds.append((f,0,'line count',len(A),len(B))); continue
        for i,(x,y) in enumerate(zip(A,B)):
            if x!=y: ch+=1; kinds.append((f.split('/')[-1],i+1,x.strip()==y.strip() and 'indent' or 'space',x,y))
    print('files',len(sys.argv)-1,'lines',tot,'changed',ch,'not idempotent',idem,'tokens changed',tokens)
    print(collections.Counter(k[2] for k in kinds))
    for k in kinds[:45]: print(k[0],k[1],k[2]); print('   -',k[3]); print('   +',k[4])
