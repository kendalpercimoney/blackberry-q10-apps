/* Small host layer around gnuboy, shared by the phone build and the Mac tests. */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "../engine/hw.h"
#include "core.h"

uint16_t core_fb[160*144];
int16_t core_audio[AUDIO_MAX];
static uint8_t *rom_copy;
static uint16_t shown[160*144];
static int inited, have_shown;

static void tmpname(char *out, size_t n, const char *path) {
    size_t l = strlen(path);
    if (l + 5 > n) l = n - 5;
    memcpy(out, path, l); memcpy(out + l, ".tmp", 5);
}
static int commit(const char *tmp, const char *path, int rc) {
    if (rc != 0) { remove(tmp); return -1; }
    return rename(tmp, path) == 0 ? 0 : -1;
}
static long fsize(const char *path) {
    FILE *f = fopen(path, "rb"); if (!f) return -1;
    fseek(f, 0, SEEK_END); long n = ftell(f); fclose(f); return n;
}

int core_load(const uint8_t *rom, size_t size, int rate) {
    if (size < 0x4000 || size > (16u << 20)) return -10;
    if (!inited) {
        if (gnuboy_init(rate, GB_AUDIO_STEREO_S16, GB_PIXEL_565_LE, NULL, NULL) < 0) return -11;
        inited = 1;
    } else gnuboy_free_rom();
    free(rom_copy); rom_copy = NULL;
    /* The header may promise more banks than the file has: pad so none is missing. */
    int code = rom[0x148];
    size_t want = code < 9 ? ((size_t)0x8000 << code) : (size_t)128 * 0x4000;
    if (size > want) size = want;
    rom_copy = malloc(want);
    if (!rom_copy) return -12;
    memset(rom_copy, 0xFF, want);
    memcpy(rom_copy, rom, size);
    int rc = gnuboy_load_rom(rom_copy, want);
    if (rc < 0) return rc;
    gnuboy_set_framebuffer(core_fb);
    gnuboy_set_soundbuffer(core_audio, AUDIO_MAX);
    gnuboy_set_palette(GB_PALETTE_CGB);
    gnuboy_reset(true);
    memset(core_fb, 0xFF, sizeof core_fb);
    have_shown = 0;
    return 0;
}

int core_run(int pad, int draw) {
    cart.rtc.hold = !draw;   /* frames are only skipped while fast forwarding: keep the clock honest */
    gnuboy_set_pad(pad);
    gnuboy_run(draw != 0);
    /* gnuboy skips sound while the LCD is off; keep it flowing. */
    if (!(R_LCDC & 0x80)) gb_sound_emulate();
    size_t n = GB.audio.pos;
    return (int)(n > AUDIO_MAX ? AUDIO_MAX : n);
}

int core_copy_frame(void *dst) {
    if (have_shown && memcmp(shown, core_fb, FB_BYTES) == 0) return 0;
    memcpy(shown, core_fb, FB_BYTES);
    memcpy(dst, core_fb, FB_BYTES);
    return have_shown = 1;
}

/* ---- saving ---- */
int core_unsaved(void) { return cart.has_battery && (cart.sram_dirty || cart.rtc.dirty); }
void core_advance_clock(uint32_t seconds) { gb_rtc_sync(); gb_rtc_advance(seconds); }
static void catch_up(uint32_t now) {
    uint32_t then = cart.rtc.wall;
    if (then && now > then) gb_rtc_advance(now - then);
    cart.rtc.wall = now;
}
int core_save_sram(const char *path, uint32_t now) {
    if (!cart.has_battery) return 1;
    cart.rtc.wall = now;
    char tmp[1024]; tmpname(tmp, sizeof tmp, path);
    int rc = gnuboy_save_sram(tmp, false);      /* always a full save */
    if (rc == 0 && fsize(tmp) < (long)cart.ramsize * 8192) rc = -1;
    if (commit(tmp, path, rc) != 0) { cart.sram_dirty = 1; return -1; }
    return 0;
}
int core_load_sram(const char *path, uint32_t now) {
    if (!cart.has_battery) return 1;
    long want = (long)cart.ramsize * 8192, have = fsize(path);
    if (have <= 0) return -1;
    if (have >= want) {
        int rc = gnuboy_load_sram(path);
        if (rc == 0) catch_up(now);
        return rc;
    }
    /* Small cartridges: other emulators write only the bytes that exist. */
    FILE *f = fopen(path, "rb"); if (!f) return -1;
    size_t n = fread(cart.rambanks, 1, have, f); fclose(f);
    cart.sram_dirty = 0;
    return n == (size_t)have ? 0 : -1;
}

static long state_size(void) {
    int cgb = IS_CGB;
    return 4096L * (1 + (cgb ? 8 : 2) + (cgb ? 4 : 2) + cart.ramsize * 2);
}
int core_save_state(const char *path, uint32_t now) {
    cart.rtc.wall = now;
    char tmp[1024]; tmpname(tmp, sizeof tmp, path);
    int rc = gnuboy_save_state(tmp);
    if (rc == 0 && fsize(tmp) != state_size()) rc = -1;
    return commit(tmp, path, rc);
}
int core_load_state(const char *path, uint32_t now) {
    static const char magic[8] = { 'G','b','S','s', 7, 1, 0, 0 };  /* format 0x107 */
    char head[8] = { 0 };
    if (fsize(path) != state_size()) return -1;  /* never half-load a damaged file */
    FILE *f = fopen(path, "rb"); if (!f) return -1;
    size_t n = fread(head, 1, 8, f); fclose(f);
    if (n != 8 || memcmp(head, magic, 8) != 0) return -1;
    int rc = gnuboy_load_state(path);
    if (rc == 0) { cart.sram_dirty = 1; catch_up(now); }
    return rc;
}
void core_reset(void) {
    /* Soft reset keeps battery RAM. */
    gnuboy_reset(false);
}
