use std::{fs::*,io::*,os::unix::fs::FileExt,time::*};
fn main(){ write("pages",vec![7u8;100_000_000]).unwrap(); let f=File::open("pages").unwrap(); let n=200_000u64; let mut b=[0u8;4096]; let at=|i:u64|(i*7919%24_000)*4096;
 for _ in 0..2{ let t=Instant::now(); for i in 0..n{ (&f).seek(SeekFrom::Start(at(i))).unwrap(); (&f).read_exact(&mut b).unwrap(); } println!("cursor: {:.2} us",t.elapsed().as_secs_f64()*1e6/n as f64);
 let t=Instant::now(); for i in 0..n{ f.read_exact_at(&mut b,at(i)).unwrap(); } println!("offset: {:.2} us",t.elapsed().as_secs_f64()*1e6/n as f64); }
 // two threads share one file
 for mode in ["cursor","offset"]{ let f=std::sync::Arc::new(OpenOptions::new().read(true).write(true).create(true).truncate(true).open("two").unwrap()); for p in 0..1000u64{ f.write_all_at(&[(p%251) as u8;4096],p*4096).unwrap(); }
  let h:Vec<_>=(0..4u64).map(|k|{let f=f.clone();std::thread::spawn(move||{let mut wrong=0;let mut b=[0u8;4096];for i in 0..50_000u64{let p=(i*7+k*131)%1000; if mode=="cursor"{(&*f).seek(SeekFrom::Start(p*4096)).unwrap(); if (&*f).read_exact(&mut b).is_err(){wrong+=1;continue}}else{f.read_exact_at(&mut b,p*4096).unwrap();} if b[0]!=(p%251) as u8{wrong+=1;}} wrong})}).collect(); println!("4 threads, {mode}: {} of 200000 wrong pages",h.into_iter().map(|h|h.join().unwrap()).sum::<i32>()); } }
