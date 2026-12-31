use std::io::*;use std::fs::*;
fn main(){ let r=(||->Result<()>{ let mut w=BufWriter::new(OpenOptions::new().write(true).open("/dev/full")?); w.write_all(b"0123456789")?; Ok(()) })(); println!("rust BufWriter, dropped: {:?}",r);
 let r=(||->Result<()>{ let mut w=BufWriter::new(OpenOptions::new().write(true).open("/dev/full")?); w.write_all(b"0123456789")?; w.flush() })(); println!("rust with flush: {:?}",r);}
