use serde::Deserialize;
#[derive(Debug,Deserialize)] #[allow(dead_code)] struct C{id:i64,name:String,city:Option<String>,limit:Option<f64>}
#[derive(Debug,Deserialize)] #[allow(dead_code)] struct D{id:i64,name:String,city:String}
fn go<T:for<'a> Deserialize<'a>+std::fmt::Debug>(s:&str){let mut r=csv::Reader::from_reader(s.as_bytes());for x in r.deserialize::<T>(){match x{Ok(m)=>println!("  {:?}",m),Err(e)=>println!("  ERR {}",e)}}}
fn main(){println!("extra column");go::<C>("id,name,city,limit,phone\n1,Ann,,,5\n");println!("missing column optional");go::<C>("id,name\n1,Ann\n");println!("missing column");go::<D>("id,name\n1,Ann\n");println!("wrong");go::<C>("id,name,city,limit\n1,Ann,Rome,2.5\n2,Bob,Oslo,2;5\n x,Cid,,\n");}
