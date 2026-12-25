// Host-only Vulkan boundary test. Calls the real binding bookkeeping and
// trim with fake handles. No phone, drivers or model weights required.
#include <assert.h>
#include "vk_layer0.c"
#define HANDLE(t,n) ((t)(uintptr_t)(n))
static int step, idle_fail;
VkResult vkDeviceWaitIdle(VkDevice dev) {
    assert(step==0);
    if (idle_fail) return VK_ERROR_DEVICE_LOST;
    step=1; return VK_SUCCESS;
}
VkResult vkAllocateDescriptorSets(VkDevice d,const VkDescriptorSetAllocateInfo *a,VkDescriptorSet *s){
    *s=HANDLE(VkDescriptorSet,30); return VK_SUCCESS;
}
void vkUpdateDescriptorSets(VkDevice d,uint32_t n,const VkWriteDescriptorSet *writes,
                            uint32_t c,const VkCopyDescriptorSet *copies) {
    if (!step) return;
    assert(step++==1 && n==10);
    for (unsigned i=0;i<n;i++){
        assert(writes[i].pBufferInfo->buffer==HANDLE(VkBuffer,1));
        assert(writes[i].dstBinding==2 && writes[i].pBufferInfo->range==819ull*1024*1024);
    }
}
void vkUnmapMemory(VkDevice d,VkDeviceMemory m){assert(step++==2);}
void vkDestroyBuffer(VkDevice d,VkBuffer b,const VkAllocationCallbacks *a){
    assert(step++==3 && b==HANDLE(VkBuffer,2));
}
void vkFreeMemory(VkDevice d,VkDeviceMemory m,const VkAllocationCallbacks *a){
    assert(step++==4 && m==HANDLE(VkDeviceMemory,9));
}
int main(void) {
    VkCtx *c=calloc(1,sizeof(*c));
    assert(c);
    const int64_t bytes=819ull*1024*1024;
    c->buf_count=2; c->pipe_count=1; c->pipes[0].bindings=3;
    c->bufs[0]=(VkBuf){.buffer=HANDLE(VkBuffer,1),.size=bytes};
    c->bufs[1]=(VkBuf){.buffer=HANDLE(VkBuffer,2),.memory=HANDLE(VkDeviceMemory,9),
        .mapped=c,.size=bytes,.allocated=bytes};
    c->lab_allocated=bytes*2;
    for(int i=0;i<10;i++)assert(tf_vk_l0_make_set(c,0,(int32_t[]){0,0,1},3)==i);
    assert(tf_lab_drop_upper(c,1,1)==-3);
    c->bufs[1].refs++;
    assert(tf_lab_drop_upper(c,0,1)==-6 && step==0);
    c->bufs[1].refs--;
    idle_fail=1;
    assert(tf_lab_drop_upper(c,0,1)==-7 && step==0 && c->lab_allocated==2*bytes);
    idle_fail=0;
    assert(tf_lab_drop_upper(c,0,1)==bytes && step==5 && c->lab_allocated==bytes);
    assert(tf_lab_drop_upper(c,0,1)==-4 && step==5);
    drop_buf(c,&c->bufs[1]);
    assert(step==5);
    free(c);
    puts("PASS trim preflight, queue failure, descriptor replacement and single free");
}
