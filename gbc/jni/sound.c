/* BlackBerry 10's sound library (QNX "asound"), 48000 Hz stereo 16-bit.
 * There is no header for it here, so the few fields used are written at their offsets. They match
 * what the phone's own Android sound driver (audio.primary.default.so) passes to the same calls. */
#include <string.h>
#include "sound.h"
extern void *dlopen(const char *name, int flags);
extern void *dlsym(void *lib, const char *name);

#ifndef ASOUND
#define ASOUND "libasound.so.2"
#endif
enum { SIGNED16 = 4,                    /* the library's number for signed 16-bit little endian. 2 is unsigned: pure noise */
       BLOCK = 1024, QUEUE = 3,         /* the driver's block in frames (it accepts no other), and blocks queued */
       PRIME = 5 };                     /* blocks of silence that get it going: it plays only once full */

static int (*p_open)(void **, const char *, int), (*p_close)(void *), (*p_disable)(void *, unsigned),
           (*p_params)(void *, void *), (*p_setup)(void *, void *), (*p_prepare)(void *, int),
           (*p_status)(void *, void *), (*p_write)(void *, const void *, int);
static void *pcm;
static int16_t block[BLOCK * 2];
static int have, breaks;                /* values waiting in block */
static uint32_t written;                /* bytes given to the driver since it last started */
static union { uint32_t w[1024]; uint8_t b[4096]; } args;
static uint32_t mixer_id[64];

static int load(void) {
    static int state;                   /* 0 not tried, 1 loaded, -1 missing */
    if (state) return state;
    state = -1;
    void *lib = dlopen(ASOUND, 2);
    if (!lib) return state;
#define GET(var, name) if (!(*(void **)&var = dlsym(lib, "snd_pcm_" name))) return state
    GET(p_open, "open_name"); GET(p_close, "close"); GET(p_disable, "plugin_set_disable"); GET(p_params, "channel_params");
    GET(p_setup, "plugin_setup"); GET(p_prepare, "plugin_prepare"); GET(p_status, "channel_status"); GET(p_write, "plugin_write");
    return state = 1;
}
static int put(const int16_t *s) {
    if (p_write(pcm, s, BLOCK * 4) != BLOCK * 4) return -1;
    written += BLOCK * 4;
    return 0;
}
static int start(void) {
    static const int16_t silence[BLOCK * 2];
    written = 0; have = 0;
    if (p_prepare(pcm, 0)) return -1;
    for (int i = 0; i < PRIME; i++) if (put(silence)) return -1;
    return 0;
}
int sound_open(void) {
    if (pcm) return 0;
    if (load() < 0) return -1;
    if (p_open(&pcm, "default", 1)) { pcm = 0; return -2; }
    p_disable(pcm, 2);                  /* no memory-mapped transfer */
    uint32_t *w = args.w;
    memset(&args, 0, sizeof args);
    w[1] = 1; w[6] = 1;                 /* block mode; interleaved */
    w[7] = SIGNED16; w[8] = 48000; w[9] = 2; /* format, rate, channels */
    w[0x1d8 / 4] = 2; w[0x1dc / 4] = 1; /* start when full, stop when empty */
    w[0x1e8 / 4] = BLOCK * 4; w[0x1ec / 4] = 1; w[0x1f0 / 4] = QUEUE;
    memcpy(args.b + 0x270, "GBC Player", 11);
    int r = -3;
    if (!p_params(pcm, &args)) {
        memset(&args, 0, sizeof args);
        w[0x264 / 4] = (uint32_t)(uintptr_t)mixer_id; /* the driver writes here */
        r = p_setup(pcm, &args) || w[0x1c8 / 4] != BLOCK * 4 ? -4 : start() ? -5 : 0;
    }
    if (r) sound_close();
    breaks = 0;
    return r;
}
int sound_write(const int16_t *s, int n) {
    if (!pcm) return -1;
    while (n > 0) {
        int take = BLOCK * 2 - have; if (take > n) take = n;
        memcpy(block + have, s, take * 2);
        have += take; s += take; n -= take;
        if (have < BLOCK * 2) break;
        have = 0;
        if (put(block)) { breaks++; if (start() || put(block)) return -1; } /* ran dry: begin again */
    }
    return 0;
}
int sound_queued(void) {
    if (!pcm) return 0;
    memset(&args, 0, sizeof args);
    if (p_status(pcm, &args)) return 0;
    return (int32_t)(written - args.w[3]) / 4 + have / 2;
}
int sound_breaks(void) { return breaks; }
void sound_close(void) { if (pcm) p_close(pcm); pcm = 0; have = 0; }
