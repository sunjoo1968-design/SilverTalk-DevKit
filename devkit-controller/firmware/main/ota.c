#include <stdint.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "esp_app_desc.h"
#include "esp_ota_ops.h"
#include "esp_random.h"
#include "esp_system.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "lwip/sockets.h"
#include "mbedtls/md.h"
#include "mbedtls/pk.h"
#include "ota.h"

#define OTA_PORT 41727
#define APP_SLOT_BYTES 0x1f0000
#define LINE_BYTES 384
static const char *pairing_key;
static bool (*controller_idle)(void);
static atomic_bool boot_claimed;
extern const uint8_t ota_key_start[] asm("_binary_ota_public_key_der_start");
extern const uint8_t ota_key_end[] asm("_binary_ota_public_key_der_end");

static void hex_encode(const uint8_t *bytes, size_t size, char *out) {
    const char digits[]="0123456789abcdef";
    for (size_t i=0;i<size;i++) {
        *out++=digits[bytes[i]>>4];
        *out++=digits[bytes[i]&15];
    }
    *out=0;
}

static bool hex_string(const char *text,size_t size) {
    return strlen(text)==size && strspn(text,"0123456789abcdef")==size;
}

static bool hex_decode(const char *text,uint8_t *out,size_t size) {
    if (!hex_string(text,size*2)) return false;
    for (size_t i=0;i<size;i++) {
        char n[3]={text[2*i],text[2*i+1],0};
        out[i]=(uint8_t)strtoul(n,NULL,16);
    }
    return true;
}

static const mbedtls_md_info_t *sha256_info(void) {
    return mbedtls_md_info_from_type(MBEDTLS_MD_SHA256);
}

static bool hmac(const char *body,char signature[65]) {
    uint8_t hash[32];
    if (mbedtls_md_hmac(sha256_info(),(const uint8_t *)pairing_key,32,
                       (const uint8_t *)body,strlen(body),hash)!=0) return false;
    hex_encode(hash,sizeof(hash),signature);
    return true;
}

static bool read_signed(int peer,char line[LINE_BYTES]) {
    int64_t deadline=esp_timer_get_time()+6000000;
    size_t i=0;
    for (;i<LINE_BYTES-1 && esp_timer_get_time()<deadline;i++) {
        if (recv(peer,line+i,1,0)!=1) return false;
        if (line[i]=='\n') break;
        if (line[i]<' ' || line[i]>'~') return false;
    }
    if (i==LINE_BYTES-1 || esp_timer_get_time()>=deadline || line[i]!='\n') return false;
    line[i]=0;
    char *signature=strrchr(line,' ');
    if (!signature || !hex_string(signature+1,64)) return false;
    *signature++=0;
    char expected[65];
    if (!hmac(line,expected)) return false;
    unsigned diff=0;
    for (i=0;i<64;i++) diff|=signature[i]^expected[i];
    return diff==0;
}

static bool send_signed(int peer,const char *body) {
    char signature[65], line[LINE_BYTES];
    if (!hmac(body,signature)) return false;
    int length=snprintf(line,sizeof(line),"%s %s\n",body,signature);
    if (length<=0 || length>=sizeof(line)) return false;
    int sent=0;
    while (sent<length) {
        int n=send(peer,line+sent,length-sent,0);
        if (n<=0) return false;
        sent+=n;
    }
    return true;
}

static int release_number(const char *version) {
    unsigned major,minor,patch;
    char canonical[12],extra;
    if (sscanf(version,"%3u.%3u.%3u%c",&major,&minor,&patch,&extra)!=3) return -1;
    snprintf(canonical,sizeof(canonical),"%u.%u.%u",major,minor,patch);
    if (strcmp(canonical,version)) return -1;
    return major*1000000+minor*1000+patch;
}

static bool verify_manifest(const char *version,unsigned size,const char *digest,const char *signature) {
    uint8_t der[72],hash[32];
    size_t length=strlen(signature)/2;
    if (!length || length>sizeof(der) || !hex_decode(signature,der,length)) return false;
    char signed_manifest[110];
    int bytes=snprintf(signed_manifest,sizeof(signed_manifest),"STOTA1 %s %u %s",version,size,digest);
    if (bytes<=0 || bytes>=sizeof(signed_manifest)) return false;
    if (mbedtls_md(sha256_info(),(const uint8_t *)signed_manifest,bytes,hash)!=0) return false;
    mbedtls_pk_context key;
    mbedtls_pk_init(&key);
    bool ok=mbedtls_pk_parse_public_key(&key,ota_key_start,ota_key_end-ota_key_start)==0 &&
        mbedtls_pk_verify(&key,MBEDTLS_MD_SHA256,hash,sizeof(hash),der,length)==0;
    mbedtls_pk_free(&key);
    return ok;
}

static bool pending_boot(void) {
    esp_ota_img_states_t state;
    return esp_ota_get_state_partition(esp_ota_get_running_partition(),&state)==ESP_OK &&
        state==ESP_OTA_IMG_PENDING_VERIFY;
}

static void boot_deadline(void *arg) {
    vTaskDelay(pdMS_TO_TICKS(60000));
    if (pending_boot() && !atomic_exchange(&boot_claimed,true)) {
        esp_ota_mark_app_invalid_rollback_and_reboot();
        esp_restart();
    }
    vTaskDelete(NULL);
}

static const char *receive_image(int peer,const char *server_nonce,const char *version,
                                 unsigned size,const char *digest) {
    const esp_partition_t *slot=esp_ota_get_next_update_partition(NULL);
    if (!slot || slot==esp_ota_get_running_partition() || size>slot->size) return "SLOT";
    esp_ota_handle_t handle;
    if (esp_ota_begin(slot,size,&handle)!=ESP_OK) return "BEGIN";
    mbedtls_md_context_t sha;
    mbedtls_md_init(&sha);
    const char *error="TRANSFER";
    char ready[48];
    snprintf(ready,sizeof(ready),"READY %s",server_nonce);
    if (mbedtls_md_setup(&sha,sha256_info(),0)!=0 || mbedtls_md_starts(&sha)!=0 ||
        !send_signed(peer,ready)) goto cleanup;
    uint8_t data[2048],hash[32];
    char actual[65];
    int64_t deadline=esp_timer_get_time()+90000000;
    for (unsigned read=0;read<size;) {
        size_t remaining=size-read;
        int count=recv(peer,data,remaining<sizeof(data)?remaining:sizeof(data),0);
        if (count<=0 || esp_timer_get_time()>=deadline ||
            mbedtls_md_update(&sha,data,count)!=0 || esp_ota_write(handle,data,count)!=ESP_OK) goto cleanup;
        read+=count;
    }
    error="DIGEST";
    if (mbedtls_md_finish(&sha,hash)!=0) goto cleanup;
    hex_encode(hash,sizeof(hash),actual);
    if (strcmp(actual,digest)) goto cleanup;
    mbedtls_md_free(&sha);
    if (esp_ota_end(handle)!=ESP_OK) return "IMAGE";
    esp_app_desc_t app;
    if (esp_ota_get_partition_description(slot,&app)!=ESP_OK ||
        strnlen(app.version,sizeof(app.version))==sizeof(app.version) ||
        strnlen(app.project_name,sizeof(app.project_name))==sizeof(app.project_name) ||
        strcmp(app.version,version) || strcmp(app.project_name,"silvertalk_controller")) return "IMAGE";
    return esp_ota_set_boot_partition(slot)==ESP_OK?NULL:"BOOT";

cleanup:
    mbedtls_md_free(&sha);
    esp_ota_abort(handle);
    return error;
}

static bool handle_peer(int peer) {
    char line[LINE_BYTES];
    if (!read_signed(peer,line) || strncmp(line,"HELLO ",6) || !hex_string(line+6,24)) return false;
    char client_nonce[25],server_nonce[25],reply[110];
    memcpy(client_nonce,line+6,sizeof(client_nonce));
    uint8_t random[12];
    esp_fill_random(random,sizeof(random));
    hex_encode(random,sizeof(random),server_nonce);
    const esp_app_desc_t *app=esp_app_get_description();
    const esp_partition_t *running=esp_ota_get_running_partition();
    // The paired Galaxy has reached this booted firmware over Wi-Fi.
    if (pending_boot()) {
        if (atomic_exchange(&boot_claimed,true)) return false;
        if (esp_ota_mark_app_valid_cancel_rollback()!=ESP_OK) esp_restart();
    }
    snprintf(reply,sizeof(reply),"BOX %s %s %s %s",client_nonce,server_nonce,app->version,running->label);
    if (!send_signed(peer,reply) || !read_signed(peer,line)) return false;
    char nonce[25],version[12],digest[65],signature[145],extra;
    unsigned size=0;
    if (sscanf(line,"OTA %24s %11s %u %64s %144s %c",nonce,version,&size,digest,signature,&extra)!=5 ||
        strcmp(nonce,server_nonce)) return false;
    const char *error=NULL;
    if (release_number(version)<=release_number(app->version)) error="VERSION";
    else if (!size || size>APP_SLOT_BYTES || !hex_string(digest,64) ||
             !verify_manifest(version,size,digest,signature)) error="SIGNATURE";
    else if (!controller_idle()) error="BUSY";
    else error=receive_image(peer,server_nonce,version,size,digest);
    if (error) snprintf(reply,sizeof(reply),"ERR %s %s",server_nonce,error);
    else snprintf(reply,sizeof(reply),"DONE %s %s",server_nonce,version);
    send_signed(peer,reply);
    return !error;
}

static void server_task(void *arg) {
    int server=socket(AF_INET,SOCK_STREAM,IPPROTO_TCP);
    struct sockaddr_in addr={.sin_family=AF_INET,.sin_port=htons(OTA_PORT),.sin_addr.s_addr=htonl(INADDR_ANY)};
    const int reuse=1;
    if (server>=0) setsockopt(server,SOL_SOCKET,SO_REUSEADDR,&reuse,sizeof(reuse));
    if (server<0 || bind(server,(struct sockaddr *)&addr,sizeof(addr))<0 || listen(server,2)<0) {
        if (server>=0) close(server);
        puts("OTA listen failed");
        vTaskDelete(NULL);
        return;
    }
    puts("OTA listener ready");
    for (;;) {
        int peer=accept(server,NULL,NULL);
        if (peer<0) {vTaskDelay(pdMS_TO_TICKS(100));continue;}
        struct timeval timeout={.tv_sec=5};
        setsockopt(peer,SOL_SOCKET,SO_RCVTIMEO,&timeout,sizeof(timeout));
        setsockopt(peer,SOL_SOCKET,SO_SNDTIMEO,&timeout,sizeof(timeout));
        bool reboot=handle_peer(peer);
        shutdown(peer,SHUT_RDWR);
        close(peer);
        if (reboot) {vTaskDelay(pdMS_TO_TICKS(250));esp_restart();}
    }
}

void silvertalk_ota_start(const char *key,bool (*can_update)(void)) {
    pairing_key=key;
    controller_idle=can_update;
    if (pending_boot() && xTaskCreate(boot_deadline,"ota_trial",3072,NULL,4,NULL)!=pdPASS)
        esp_ota_mark_app_invalid_rollback_and_reboot();
    if (hex_string(key,32)) xTaskCreate(server_task,"ota_wifi",10240,NULL,4,NULL);
}
