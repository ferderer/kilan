import csv,glob
for f in sorted(glob.glob('in/*')):
    try: r=list(csv.DictReader(open(f,encoding='utf-8',newline='')))
    except Exception as e: r=repr(e)
    print(f[3:-4],r)
