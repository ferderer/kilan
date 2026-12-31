#include <sys/mman.h>
#include <fcntl.h>
#include <unistd.h>
#include <stdio.h>
int main(){int f=open("map",O_RDWR|O_CREAT|O_TRUNC,0600);ftruncate(f,8192);char*p=mmap(0,8192,PROT_READ,MAP_SHARED,f,0);printf("read %d\n",p[5000]);fflush(stdout);ftruncate(f,0);printf("read %d\n",p[5000]);}
