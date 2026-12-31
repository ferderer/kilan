use std::fs;use std::path::Path;
fn main(){ let p=fs::read_dir("names").unwrap().next().unwrap().unwrap().path(); println!("rust to_str {:?} exists {}",p.to_str(),p.exists()); println!("rust join {:?} {:?}",Path::new("/data").join("/etc/passwd"),Path::new("/data").join("../etc")); println!("rust read_to_string {:?}",fs::read_to_string("bad.txt")); }
