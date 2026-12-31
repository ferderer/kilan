import java.math.*; import java.util.*;
class Vectors{ static Object sink; interface R{Object run();}
 static void time(String n,int runs,R r){ long b=Long.MAX_VALUE; for(int i=0;i<runs;i++){long t=System.nanoTime(); sink=r.run(); b=Math.min(b,System.nanoTime()-t);} System.out.printf("%-44s %8.1f ms%n",n,b/1e6);}
 static double finite(double x){ if(x-x!=0) throw new ArithmeticException("not finite"); return x; }
 public static void main(String[] a){ int rows=10_000,dim=1536; var r=new Random(1); double[][] v=new double[rows][dim]; double[] q=new double[dim];
  for(var row:v)for(int i=0;i<dim;i++)row[i]=r.nextGaussian(); for(int i=0;i<dim;i++)q[i]=r.nextGaussian();
  time("search, double",15,()->{double best=-1e300;for(var row:v){double s=0;for(int i=0;i<dim;i++)s+=row[i]*q[i];best=Math.max(best,s);}return best;});
  time("search, double, each result checked",15,()->{double best=-1e300;for(var row:v){double s=0;for(int i=0;i<dim;i++)s=finite(s+finite(row[i]*q[i]));best=Math.max(best,s);}return best;});
  MathContext m=MathContext.DECIMAL128; int part=500; BigDecimal[][] b=new BigDecimal[part][dim]; BigDecimal[] bq=new BigDecimal[dim];
  for(int k=0;k<part;k++)for(int i=0;i<dim;i++)b[k][i]=new BigDecimal(Double.toString(v[k][i])); for(int i=0;i<dim;i++)bq[i]=new BigDecimal(Double.toString(q[i]));
  time("search, Decimal, 500 rows only",8,()->{BigDecimal best=null;for(var row:b){BigDecimal s=BigDecimal.ZERO;for(int i=0;i<dim;i++)s=s.add(row[i].multiply(bq[i],m),m);if(best==null||s.compareTo(best)>0)best=s;}return best;});
  int n=1_000_000; double[] d=new double[n]; for(int i=0;i<n;i++)d[i]=1+r.nextInt(10000);
  time("1e6 square roots, double",15,()->{double s=0;for(double x:d)s+=Math.sqrt(x);return s;});
  time("1e4 square roots, Decimal",8,()->{BigDecimal s=BigDecimal.ZERO;for(int i=0;i<10_000;i++)s=s.add(BigDecimal.valueOf(d[i]).sqrt(m),m);return s;});
  // errors
  double s=0; long c=0; int wrong=0; for(int i=0;i<1_000_000;i++){int k=r.nextInt(100_000_00);s+=k/100.0;c+=k;} System.out.println("sum of a million amounts: "+s+" exact "+BigDecimal.valueOf(c,2));
  for(int cents=1;cents<=1_000_000;cents++){ double g=cents/100.0*0.19; long f=Math.round(g*100); long e=new BigDecimal(cents).multiply(new BigDecimal("0.19")).setScale(0,RoundingMode.HALF_UP).longValue(); if(f!=e)wrong++; }
  System.out.println("19 % tax for 0.01 to 10,000.00: wrong cents "+wrong);
  int diff=0; for(int i=0;i<1_000_000;i++){double x=r.nextDouble()*100; if(Math.sin(x)!=StrictMath.sin(x))diff++;} System.out.println("Math.sin != StrictMath.sin: "+diff+" of 1000000");
  double[] w={3,Double.NaN,1,2}; System.out.println((Double.NaN==Double.NaN)+" "+new HashSet<>(List.of(Double.NaN)).contains(Double.NaN)+" "+Double.valueOf(0.0).equals(-0.0)+" "+(0.0==-0.0));
 }}
