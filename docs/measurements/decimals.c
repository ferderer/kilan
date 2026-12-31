#include <stdio.h>
#include <time.h>
#include <stdlib.h>
static double now(){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec*1e9+t.tv_nsec;}
#define N 1000000
static _Decimal128 q[N]; static double d[N]; volatile double vs; volatile _Decimal128 qs;
int main(){ srand(1); for(int i=0;i<N;i++){long c=rand()%10000000; q[i]=(_Decimal128)c/100; d[i]=c/100.0;}
 double t=now(); _Decimal128 s=0; for(int i=0;i<N;i++)s+=q[i]; qs=s; printf("C _Decimal128 add %.1f ns\n",(now()-t)/N);
 t=now(); double x=0; for(int i=0;i<N;i++)x+=d[i]; vs=x; printf("C double add %.1f ns\n",(now()-t)/N);
 t=now(); s=0; for(int i=0;i<N;i++)s+=q[i]*q[i]; qs=s; printf("C _Decimal128 mul+add %.1f ns\n",(now()-t)/N);
 t=now(); s=0; for(int i=0;i<N;i++)s+=q[i]/3; qs=s; printf("C _Decimal128 div+add %.1f ns\n",(now()-t)/N); printf("sizeof %zu\n",sizeof q[0]);}
