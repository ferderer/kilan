# How many circles of imports are also circles of calls or of types? python3 calls.py <jar>...
import sys,re,subprocess,collections,zipfile,tempfile,os
sys.setrecursionlimit(100000)
import threading; threading.stack_size(512*1024*1024)
from cycles import scc,level
def split(edges):   # a circle on a level: (parent, set of directories)
    return [(p,set(s)) for p,q in level(edges).items() for s in scc(q)]
def across(components,parent,dirs,pack):
    n=len(parent.split('.')) if parent else 0
    for c in components:
        ds=set()
        for v in c:
            x=pack(v).split('.')
            if (not parent or x[:n]==parent.split('.')) and len(x)>n and x[n] in dirs: ds.add(x[n])
        if len(ds)>1: return ds
    return None
def main():
    tot=collections.Counter()
    for jar in sys.argv[1:]:
        with tempfile.TemporaryDirectory() as d:
            with zipfile.ZipFile(jar) as z: names=[n for n in z.namelist() if n.endswith('.class') and not n.startswith('META-INF') and not n.endswith('module-info.class')]; z.extractall(d,names)
            out=''
            for i in range(0,len(names),800): out+=subprocess.run(['javap','-c','-p','-s']+names[i:i+800],cwd=d,capture_output=True,text=True).stdout
        own={n[:-6].replace('/','.') for n in names}
        top=lambda c:c.split('$')[0]
        pk=lambda c:c.rpartition('.')[0]
        P=set();C=collections.defaultdict(set);S={};D=collections.defaultdict(set);M=collections.defaultdict(set);cls=meth=None
        for l in out.split('\n'):
            if l and l[0]!=' ' and l.rstrip().endswith('{'):
                m=re.search(r'(?:class|interface) ([\w.$]+)',l); cls=m[1] if m else None; meth=None
                if cls: S[cls]=[x for x in re.findall(r'[\w$]+(?:\.[\w$]+)+',re.sub(r'<[^<>]*>','',re.sub(r'<[^<>]*>','',re.sub(r'<[^<>]*>','',l)))) if x!=cls]
            elif l.startswith('  ') and len(l)>2 and l[2]!=' ' and cls and l.rstrip().endswith(';'):
                m=re.search(r'([\w.$<>]+)\(',l); meth=m and m[1].split('.')[-1]; 
            if not cls: continue
            if l.startswith('    descriptor: ') and meth is not None: meth=(cls,('<init>' if meth==cls.split('.')[-1] else meth)+l.split(': ')[1].strip()); D[cls].add(meth[1])
            refs={r.replace('/','.') for r in re.findall(r'L([\w/$]+);',l)}|{r.replace('/','.') for r in re.findall(r'(?:class|Method|Field) "?\[*L?([\w/$]+)',l)}|set(re.findall(r'[\w$]+(?:\.[\w$]+)+',l) if l[:1]!=' ' or l[2:3]!=' ' else ())
            for r in refs&own:
                if pk(r)!=pk(cls): P.add((pk(cls),pk(r)))
                if top(r)!=top(cls): C[top(cls)].add(top(r))
            m=re.search(r'// (?:Interface)?Method (?:([\w/$]+)\.)?"?([\w$<>]+)"?:(\S+)',l)
            if m and isinstance(meth,tuple):
                t=(m[1] or cls).replace('/','.')
                if t in own: M[meth].add((t,m[2]+m[3]))
        def resolve(c,m,seen=()):    # the class that declares an inherited method
            if m in D[c]: return c
            for s in S.get(c,()):
                if s in own:
                    r=resolve(s,m)
                    if r: return r
        sub=collections.defaultdict(set)
        for c in own:
            todo=list(S.get(c,()));seen=set()
            while todo:
                s=todo.pop()
                if s in own and s not in seen: seen.add(s);sub[s].add(c);todo+=S.get(s,())
        G=collections.defaultdict(set);V=collections.defaultdict(set)
        for v,ws in list(M.items()):
            for c,m in ws:
                r=resolve(c,m)
                if r: G[v].add((r,m));V[v].add((r,m))
                V[v]|={(x,m) for x in sub[c] if m in D[x]}
        for c in own:
            for m in D[c]:
                if m.startswith('lambda$'):
                    n=m.split('$')[1]
                    for o in D[c]:
                        if o.split('(')[0]==n or n=='new' and o.startswith('<init>'): G[(c,o)].add((c,m));V[(c,o)].add((c,m))
        circles=split(P); cs=scc(C); ms=scc(G); vs=scc(V)
        a=b=e=0; names_=[]
        for p,s in circles:
            x=across(cs,p,s,pk); y=across(ms,p,s,lambda v:pk(v[0]))
            a+=x is not None; e+=across(vs,p,s,lambda v:pk(v[0])) is not None; b+=y is not None
            if len(sys.argv)==2 or len(s)<4: names_.append((p,sorted(s),'classes' if x else '-','calls' if y else '-'))
        tot.update(imports=len(circles),classes=a,calls=b,possible=e,din=sum(len(s) for _,s in circles))
        print(f'{os.path.basename(jar)}: circles of imports {len(circles)}, with a circle of classes {a}, with a circle of calls {b}, at most {e}',names_ if len(names_)<5 else '')
    print(dict(tot))
x=threading.Thread(target=main); x.start(); x.join()
