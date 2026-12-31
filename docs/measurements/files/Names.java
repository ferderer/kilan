import java.nio.file.*;import java.nio.charset.*;
class Names{public static void main(String[] a)throws Exception{ try(var s=Files.list(Path.of("names"))){ for(Path p:s.toList()){ System.out.println("java "+p.getFileName().toString().chars().mapToObj(Integer::toHexString).toList()+" same path: "+Files.exists(p)+", through String: "+Files.exists(Path.of(p.toString()))+" File: "+new java.io.File("names").listFiles()[0].exists()); }}
 System.out.println("java resolve "+Path.of("/data").resolve("/etc/passwd")+" "+Path.of("/data").resolve("../etc"));
 try{System.out.println(Files.readString(Path.of("bad.txt")));}catch(Exception e){System.out.println("java readString: "+e);}
 try{new java.io.FileInputStream("/tmp");}catch(Exception e){System.out.println("java FileInputStream on a directory: "+e);}
 try{Files.newInputStream(Path.of("/tmp")).read();}catch(Exception e){System.out.println("java Files on a directory: "+e);}
 try{Files.delete(Path.of("names"));}catch(Exception e){System.out.println("java delete full directory: "+e);}
}}
