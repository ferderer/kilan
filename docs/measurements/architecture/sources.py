# The same for the sources of Java projects: python3 sources.py <directory>...
import sys,os,re,glob
from cycles import report
for root in sys.argv[1:]:
    files=[f for f in glob.glob(root+'/**/src/main/java/**/*.java',recursive=True) if '/src/test/' not in f]
    own={};E=set()
    for f in files:
        t=open(f,encoding='utf8',errors='replace').read(); m=re.search(r'^package ([\w.]+);',t,re.M)
        if m: own[f]=(m[1],t)
    packs={p for p,_ in own.values()}
    for p,t in own.values():
        for i in re.findall(r'^import (?:static )?([\w.]+)(?:\.\*)?;',t,re.M):
            while i and i not in packs: i=i.rpartition('.')[0]
            if i and i!=p: E.add((p,i))
    c,l=report(root.rstrip('/').split('/')[-1],E)
    for p,s in l: print('   ',p,s)
