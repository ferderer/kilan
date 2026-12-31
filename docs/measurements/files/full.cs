using System;using System.IO;using System.Text;
try{ using(var w=new StreamWriter(new FileStream("/dev/full",FileMode.Open,FileAccess.Write))) w.Write("0123456789"); Console.WriteLine("c#: silent"); }catch(IOException e){Console.WriteLine("c#: "+e.Message);}
try{ try{ using(var w=new StreamWriter(new FileStream("/dev/full",FileMode.Open,FileAccess.Write))){ w.Write("0123456789"); throw new InvalidOperationException("the first error");} }catch(Exception e){Console.WriteLine("c#, two errors: "+e.Message);} }finally{}
File.WriteAllBytes("/tmp/io/bad.txt",new byte[]{0x61,0xff,0x62});
Console.WriteLine("c# invalid UTF-8: "+BitConverter.ToString(Encoding.UTF8.GetBytes(File.ReadAllText("/tmp/io/bad.txt"))));
Console.WriteLine("c# combine: "+Path.Combine("/data","/etc/passwd")+" "+Path.Combine("/data","../etc"));
