import java.io.*;import java.nio.file.*;
class Full{public static void main(String[] a)throws Exception{
 try{ try(var w=Files.newBufferedWriter(Path.of("/dev/full"))){w.write("0123456789");} System.out.println("java BufferedWriter: silent");}catch(IOException e){System.out.println("java BufferedWriter: "+e);}
 try(var w=new PrintWriter("/dev/full")){w.print("0123456789");} System.out.println("java PrintWriter: silent");
}}
