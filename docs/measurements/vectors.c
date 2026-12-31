#include <stdio.h>
#include <stdlib.h>
#include <time.h>
#define R 10000
#define D 1536
static double v[R][D],q[D]; static double now(){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec*1e3+t.tv_nsec/1e6;}
static inline double f(double x){
#ifdef CHECK
 if(__builtin_expect(x-x!=0,0))abort();
#endif
 return x;}
int main(){for(int i=0;i<R;i++)for(int j=0;j<D;j++)v[i][j]=rand()/1e9-1;for(int j=0;j<D;j++)q[j]=rand()/1e9-1; double best=1e9,m=0;
 for(int k=0;k<10;k++){double t=now();m=-1e300;for(int i=0;i<R;i++){double s=0;for(int j=0;j<D;j++)s=f(s+f(v[i][j]*q[j]));if(s>m)m=s;}t=now()-t;if(t<best)best=t;}printf("%.1f ms  %.17g\n",best,m);}
