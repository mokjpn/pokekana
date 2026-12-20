// PB2.BAS, AI2.BAS or E5.BAS: single Prolific PL2303GC, 300 8N1, no hardware flow.
// See Linux drivers/usb/serial/pl2303.c and usb-serial-for-android ProlificSerialDriver.
// libusb only. No reset, device reconfiguration, driver detach or nonvolatile writes.
#include <libusb.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <unistd.h>
#include <stdlib.h>
#if defined(E5) && !defined(AI2) && !defined(PB2)
#define FILE_LABEL "E5.BAS"
#define TX_FLAG "--send-E5"
static unsigned char listing[] = {
#include <e5data.h>
 0x1a  // Matches COM:300,N,8,1,A,L,&H1A,N,N on the PC-E500.
};
#define SUB_COUNT 1
#elif defined(AI2) && !defined(PB2) && !defined(E5)
#define FILE_LABEL "AI2.BAS"
#define TX_FLAG "--send-AI2"
static unsigned char listing[] = {
#include <ai2data.h>
 0x1a  // OM-53B LOAD ends on SUB. BRK can discard the entire uncommitted file.
};
#define SUB_COUNT 1
#elif defined(PB2) && !defined(AI2) && !defined(E5)
#define FILE_LABEL "PB2.BAS"
#define TX_FLAG "--send-PB2"
static unsigned char listing[] = {
#include <pb2data.h>
};
#define SUB_COUNT 0
#else
#error Choose PB2, AI2 or E5 at compile time.
#endif
#define BYTES (sizeof listing)
static int count;
static libusb_device_handle *claimed;
static unsigned char prev[7];
static int restore;
static void release(void) {
 if(!claimed)return;
 if(restore){
   int n=libusb_control_transfer(claimed,0x21,0x20,0,0,prev,7,1200);
   if(n!=7)fprintf(stderr,"Could not restore previous line settings (%d). Check before use.\n",n);
 }
 libusb_release_interface(claimed,0);
 libusb_close(claimed);
 claimed=NULL;
}
static void fail(const char *s,int rc){
 fprintf(stderr,"%s: %d (%s) bytes submitted=%d\n",s,rc,rc<0?libusb_error_name(rc):"unexpected result",count);
 exit(1);
}
static void exact(const char *s,int rc,int expected){if(rc!=expected)fail(s,rc);}
int main(int argc, char **argv){
 int tx=(argc==2 && !strcmp(argv[1],TX_FLAG));
 if(argc==2 && !strcmp(argv[1],"--test"))return fwrite(listing,1,BYTES,stdout)!=BYTES;
 if(!tx && (argc!=2||strcmp(argv[1],"--check"))){
   fprintf(stderr,"Use --test or --check. Only after LOAD for " FILE_LABEL ": %s\n",TX_FLAG);
   return 2;
 }
 size_t len=BYTES-SUB_COUNT;
 if(len<5 || len>12000 || listing[len-1]!='\n' || listing[len-2]!='\r')return 2;
 if(SUB_COUNT && listing[BYTES-1]!=0x1a)return 2;
 for(size_t p=0;p<len;p++)if(listing[p]==0x1a)return 2;
 libusb_context *ctx=NULL; libusb_device **list=NULL, *dev=NULL;
 exact("init",libusb_init(&ctx),0);
 ssize_t n=libusb_get_device_list(ctx,&list);
 if(n<0)fail("devices",(int)n);
 int found=0;
 for(int j=0;j<n;j++){
   struct libusb_device_descriptor desc;
   if(libusb_get_device_descriptor(list[j],&desc)==0 && desc.idVendor==0x067b && desc.idProduct==0x23a3 && desc.bcdDevice==0x0305){found++;dev=list[j];}
 }
 if(found!=1)fail("matching Prolific PL2303GC device count",found);
 struct libusb_config_descriptor *cfg=NULL;
 exact("active config",libusb_get_active_config_descriptor(dev,&cfg),0);
 if(cfg->bNumInterfaces!=1||cfg->interface[0].num_altsetting!=1)fail("unexpected interface",0);
 const struct libusb_interface_descriptor *f=cfg->interface[0].altsetting;
 if(f->bInterfaceClass!=255||f->bInterfaceNumber!=0)fail("unexpected class",0);
 unsigned char out=0;
 for(int i=0;i<f->bNumEndpoints;i++){
  const struct libusb_endpoint_descriptor *ep=&f->endpoint[i];
  if((ep->bmAttributes & LIBUSB_TRANSFER_TYPE_MASK)==LIBUSB_TRANSFER_TYPE_BULK && !(ep->bEndpointAddress&LIBUSB_ENDPOINT_IN)){if(out)fail("multiple outputs",0);out=ep->bEndpointAddress;}
 }
 if(!out)fail("no output",0);
 libusb_device_handle *h=NULL;
 exact("open",libusb_open(dev,&h),0);
 exact("claim USB interface",libusb_claim_interface(h,0),0);
 claimed=h;
 if(atexit(release)!=0){release();return 1;}
 unsigned char flow=0;
 exact("GET_LINE_CODING",libusb_control_transfer(h,0xa1,0x21,0,0,prev,7,1200),7);
 exact("read HXN flow setting",libusb_control_transfer(h,0xc0,0x81,0x0a,0,&flow,1,1200),1);
 printf("PL2303GC 067b:23a3 bulk OUT %02X, current speed %u, flow bits %02X\n",out,(unsigned)(prev[0]|prev[1]<<8|prev[2]<<16|(uint32_t)prev[3]<<24),flow&0x1c);
 fflush(stdout);
 if((flow&0x1c)!=0x1c)fail("flow control not disabled",flow);
 if(tx){
  unsigned char coding[7]={44,1,0,0,0,0,8}, test[7]={0};
  restore=memcmp(prev,coding,7)!=0 && (prev[0]||prev[1]||prev[2]||prev[3]);
  exact("300 8N1",libusb_control_transfer(h,0x21,0x20,0,0,coding,7,1500),7);
  exact("verify line coding",libusb_control_transfer(h,0xa1,0x21,0,0,test,7,1500),7);
  if(memcmp(test,coding,7))fail("wrong settings",0);
  usleep(200000); int lines=0;
  for(size_t p=0;p<BYTES;p++){
   int wrote=0;
   int rc=libusb_bulk_transfer(h,out,listing+p,1,&wrote,1500);
   count+=wrote;
   exact("USB write",rc,0); exact("byte",wrote,1);
   usleep(41000);
   if(listing[p]=='\n'){usleep(160000); lines++; if(!(lines%5)){printf("tx lines=%d bytes=%d\n",lines,count); fflush(stdout);}}
  }
  usleep(600000);
  printf(FILE_LABEL " submitted %d lines, %d bytes. %s\n",lines,count,
         SUB_COUNT ? "SUB sent. Wait for Ready, then LIST." : "Verify LIST on PB-1000.");
  if(restore){
   restore=0;
   exact("restore speed",libusb_control_transfer(h,0x21,0x20,0,0,prev,7,1200),7);
  }
 }
 release(); libusb_free_config_descriptor(cfg); libusb_free_device_list(list,1);libusb_exit(ctx);return 0;
}
