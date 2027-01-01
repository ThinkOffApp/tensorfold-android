#define _GNU_SOURCE
#include "labread.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
int main(void) {
    static unsigned char record[987136], w[786432], s[196608], trailer[4096];
    FILE *f=tmpfile();
    assert(f);
    for(unsigned i=0;i<sizeof record;i++)record[i]=(i*7+i/503)%251;
    off_t offset=5LL*1024*1024*1024+4096;
    assert(pwrite(fileno(f),record,sizeof record,offset)==sizeof record);
    assert(lf_read_q2(fileno(f),offset,w,sizeof w,s,sizeof s,trailer,sizeof trailer));
    assert(!memcmp(w,record,sizeof w));
    assert(!memcmp(s,record+sizeof w,sizeof s));
    assert(!memcmp(trailer,record+sizeof w+sizeof s,sizeof trailer));
    assert(!lf_read_q2(fileno(f),offset+4096,w,sizeof w,s,sizeof s,trailer,sizeof trailer));
    assert(!lf_read_q2(-1,offset,w,sizeof w,s,sizeof s,trailer,sizeof trailer));
    fclose(f);
    puts("PASS vector read above 4 GiB, exact weights/scales/trailer, short read and bad fd");
}
