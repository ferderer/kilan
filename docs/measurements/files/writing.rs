use std::fs::*;use std::io::*;use std::time::*;
fn main(){ let d="many";let _=create_dir(d);let b=vec![7u8;4096];
 for mode in ["in place","rename","rename+sync"]{ for i in 0..1000{write(format!("{d}/{i}"),&b).unwrap();} let t=Instant::now();
  for i in 0..1000{ let p=format!("{d}/{i}"); if mode=="in place"{write(&p,&b).unwrap();}else{ let n=format!("{p}.new"); let mut f=File::create(&n).unwrap(); f.write_all(&b).unwrap(); if mode=="rename+sync"{f.sync_all().unwrap();} drop(f); rename(&n,&p).unwrap(); } }
  println!("{mode}: {:.0} us per file",t.elapsed().as_secs_f64()*1e6/1000.0); }
 let big=vec![7u8;100_000_000]; write("big",&big).unwrap(); 
 for s in [512usize,4096,16384,65536,262144,1<<20]{ let mut best=1e9f64; for _ in 0..5{ let t=Instant::now(); let mut f=File::open("big").unwrap(); let mut o=File::create("copy").unwrap(); let mut b=vec![0u8;s]; loop{let n=f.read(&mut b).unwrap(); if n==0{break} o.write_all(&b[..n]).unwrap();} best=best.min(t.elapsed().as_secs_f64());} println!("copy 100 MB, chunks of {s}: {:.0} ms",best*1e3);} }
