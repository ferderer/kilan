import java.math.*; 
class Decimals{ static Object sink;
 interface R{Object run();}
 static void time(String name,int ops,R r){ long best=Long.MAX_VALUE; for(int i=0;i<12;i++){long t=System.nanoTime(); sink=r.run(); best=Math.min(best,System.nanoTime()-t);} System.out.printf("%-34s %8.1f ns/op%n",name,(double)best/ops);}
 public static void main(String[] a){ int n=1_000_000; MathContext m=MathContext.DECIMAL128;
  long[] c=new long[n]; double[] d=new double[n]; BigDecimal[] b=new BigDecimal[n]; var r=new java.util.Random(1);
  for(int i=0;i<n;i++){c[i]=r.nextInt(100_000_00); d[i]=c[i]/100.0; b[i]=BigDecimal.valueOf(c[i],2);}
  time("sum, long cents",n,()->{long s=0;for(long x:c)s=Math.addExact(s,x);return s;});
  time("sum, double",n,()->{double s=0;for(double x:d)s+=x;return s;});
  time("sum, BigDecimal exact",n,()->{BigDecimal s=BigDecimal.ZERO;for(var x:b)s=s.add(x);return s;});
  time("sum, BigDecimal 34 digits",n,()->{BigDecimal s=BigDecimal.ZERO;for(var x:b)s=s.add(x,m);return s;});
  time("sum, 34 digits, normalised",n,()->{BigDecimal s=BigDecimal.ZERO;for(var x:b)s=s.add(x,m).stripTrailingZeros();return s;});
  time("dot product, double",n,()->{double s=0;for(double x:d)s+=x*x;return s;});
  time("dot product, 34 digits",n,()->{BigDecimal s=BigDecimal.ZERO;for(var x:b)s=s.add(x.multiply(x,m),m);return s;});
  BigDecimal three=new BigDecimal("3");
  time("divide by 3, 34 digits",n/10,()->{BigDecimal s=null;for(int i=0;i<n/10;i++)s=b[i].divide(three,m);return s;});
  // loan: 360 months, rate per month 0.291667 %
  BigDecimal f=new BigDecimal("1.00291667"), pay=new BigDecimal("1500.00");
  for(int months:new int[]{360,3600}){ int k=months;
   R exact=()->{BigDecimal s=new BigDecimal("300000.00");for(int i=0;i<k;i++)s=s.multiply(f).subtract(pay);return s;};
   R rounded=()->{BigDecimal s=new BigDecimal("300000.00");for(int i=0;i<k;i++)s=s.multiply(f,m).subtract(pay,m);return s;};
   time("loan "+k+" steps, exact",k,exact); System.out.println("   digits: "+((BigDecimal)sink).precision());
   var e=(BigDecimal)sink; time("loan "+k+" steps, 34 digits",k,rounded); System.out.println("   relative error: "+e.subtract((BigDecimal)sink).abs().divide(e.abs(),new MathContext(3)));
  }
  double x=0;for(int i=0;i<10;i++)x+=0.1; System.out.println(x);
 }}
