# Compares the numbers of the interpreter with the Decimal128 of Python. In the root directory, after 'mvn package':
#   javac -cp target/classes -d target/comparison docs/measurements/Decimal128.java && python3 docs/measurements/decimal128.py
import random,subprocess,struct
from decimal import *
setcontext(Context(prec=34,rounding=ROUND_HALF_EVEN,Emin=-6143,Emax=6144,clamp=0,traps=[]))
random.seed(5); R=random
def num():
    d=R.choice([1,2,5,17,33,34]); m=R.choice([lambda:R.randrange(10**d),lambda:10**d-1,lambda:5*10**(d-1),lambda:10**(d-1)+1])()
    k=R.random(); e=R.randrange(-40,10) if k<.6 else R.randrange(-6176,-6176+80) if k<.75 else R.randrange(6144-90,6144-33) if k<.85 else R.randrange(-3200,-3000) if k<.95 else 0
    return Decimal((R.randrange(2),tuple(map(int,str(m))),e))
cases=[];want=[]
def s(x): return 'defect' if not x.is_finite() else x
for _ in range(400000):
    k=R.random()
    if k<.85:
        a,b,o=num(),num(),R.choice('+-*/'); 
        r={'+':lambda:a+b,'-':lambda:a-b,'*':lambda:a*b,'/':lambda:a/b if b else Decimal('Infinity')}[o]()
        cases.append(f"{o} {a} {b}"); want.append(s(r))
    elif k<.95:
        a=num(); p=R.randrange(-8,45); n,m=R.choice([('HalfUp',ROUND_HALF_UP),('HalfEven',ROUND_HALF_EVEN),('Up',ROUND_UP),('Down',ROUND_DOWN)])
        big=Context(prec=20000,Emin=-99999,Emax=99999); r=a.quantize(Decimal(1).scaleb(-p),rounding=m,context=big) if a.as_tuple().exponent< -p else a
        cases.append(f"{n} {a} {p}"); want.append(Decimal('Infinity') if r.adjusted()>6144 else r)
        want[-1]=s(want[-1])
    else:
        f=0.0
        while True:
            f=struct.unpack('d',R.randbytes(8))[0] if R.random()<.5 else R.uniform(-1e6,1e6)
            if f==f and abs(f)!=float('inf'): break
        cases.append(f"f {f!r}"); want.append(f)
got=subprocess.run("java -cp target/classes:target/comparison dev.kilan.run.Decimal128",shell=True,input="\n".join(cases),capture_output=True,text=True).stdout.split("\n")
bad=0; defects=0
for c,w,g in zip(cases,want,got):
    ok = g==w if isinstance(w,str) else (g!='defect' and (float(g)==w and len(g.replace('-','').replace('.','').split('e')[0].strip('0'))<=17 if isinstance(w,float) else Decimal(g)==w))
    defects+= w=='defect'
    if not ok:
        bad+=1
        if bad<8: print(c,'want',w,'got',g)
print(len(cases),"cases, bad",bad,"defects",defects, "small", sum(1 for w in want if isinstance(w,Decimal) and w and w.adjusted()<-6143))
