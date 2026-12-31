import glob,pandas,polars,duckdb
for f in sorted(glob.glob('in/*')):
    for n,g in (('pandas',lambda:pandas.read_csv(f).to_dict('records')),('polars',lambda:polars.read_csv(f).to_dicts()),('duckdb',lambda:(lambda q:[[d[0] for d in q.description]]+q.fetchall())(duckdb.sql(f"select * from read_csv('{f}')")))):
        try:r=g()
        except Exception as e:r='ERR '+str(e).split('\n')[0][:150]
        print(n,f[3:-4],r)
