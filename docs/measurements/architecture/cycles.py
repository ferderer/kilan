# Circles between modules, and between the directories of one level. An edge is an import.
import sys,os,re,collections
def scc(g):
    idx={};low={};st=[];on=set();out=[];sys.setrecursionlimit(100000)
    def go(v):
        idx[v]=low[v]=len(idx);st.append(v);on.add(v)
        for w in g.get(v,()):
            if w not in idx: go(w);low[v]=min(low[v],low[w])
            elif w in on: low[v]=min(low[v],idx[w])
        if low[v]==idx[v]:
            c=[]
            while True:
                w=st.pop();on.discard(w);c.append(w)
                if w==v: break
            if len(c)>1: out.append(sorted(c))
    for v in list(g): 
        if v not in idx: go(v)
    return out
def level(edges):
    """Edges between the directories below a common parent, by parent"""
    r=collections.defaultdict(lambda: collections.defaultdict(set))
    for a,b in edges:
        x,y=a.split('.') if a else [],b.split('.') if b else []
        k=0
        while k<min(len(x),len(y)) and x[k]==y[k]: k+=1
        if k<len(x) and k<len(y): r['.'.join(x[:k])][x[k]].add(y[k])
    return r
def report(name,edges):
    g=collections.defaultdict(set); mods=set()
    for a,b in edges:
        mods|={a,b}
        if a!=b: g[a].add(b)
    c=scc(g); l=[(p or '(root)',s) for p,q in level(edges).items() for s in scc(q)]
    print(f'{name}: {len(mods)} modules, in a circle {sum(map(len,c))} (largest {max(map(len,c),default=0)}); circles between directories of one level: {len(l)}, directories in them {sum(len(s) for _,s in l)}')
    return c,l
if __name__=='__main__':
    root=sys.argv[1]; prefix=sys.argv[2] if len(sys.argv)>2 else ''
    E=set()
    for d,_,fs in os.walk(root):
        m='.'.join(x for x in [prefix]+os.path.relpath(d,root).split('/') if x and x!='.')
        for f in fs:
            if f.endswith('.kl'):
                for i in re.findall(r'^import ([\w.]+) \{',open(os.path.join(d,f)).read(),re.M):
                    if prefix or not i.startswith('skl'): E.add((m,i))
    c,l=report(root,E); print('  modules:',c); print('  levels:',l)
