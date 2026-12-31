use std::collections::HashMap;
fn main(){let mut fs:Vec<_>=std::fs::read_dir("in").unwrap().map(|e|e.unwrap().path()).collect();fs.sort();
for f in fs{let mut r=csv::Reader::from_path(&f).unwrap();let mut v=vec![];for x in r.deserialize::<HashMap<String,String>>(){match x{Ok(m)=>{let mut p:Vec<_>=m.into_iter().collect();p.sort();v.push(format!("{:?}",p))},Err(e)=>v.push(format!("ERR {}",e))}}println!("{} {}",f.file_stem().unwrap().to_str().unwrap(),v.join(" "));}}
