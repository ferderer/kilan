package dev.okygraph.maven;
public class Run { public static void main(String[] a) throws Exception { System.out.print(Transpiler.process(java.nio.file.Files.readString(java.nio.file.Path.of(a[0])))); } }
