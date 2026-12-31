import pandas,polars,duckdb
for n,r in (('pandas',pandas.read_csv('types.csv').to_dict('records')),('polars',polars.read_csv('types.csv').to_dicts()),('duckdb',duckdb.sql("select * from 'types.csv'").fetchall())): print(n,r[0])
open('late.csv','w').write('id,code\n'+''.join(f'{i},{i}\n' for i in range(300000))+'x,A1\n')
for n,g in (('pandas',lambda:pandas.read_csv('late.csv').dtypes.to_dict()),('polars',lambda:polars.read_csv('late.csv').schema),('duckdb',lambda:duckdb.sql("select * from 'late.csv'").fetchall()[-1])):
    try:print(n,g())
    except Exception as e:print(n,'ERR',str(e)[:200].replace('\n',' '))
