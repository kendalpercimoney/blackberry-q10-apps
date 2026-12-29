/* Checks of the parts around the engine: saves, states, clock, cartridge memory, odd files.
 * usage: host_test some-game.gbc */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include "../jni/core.h"
#include "../engine/hw.h"
static int bad, done;
#define CHECK(x) do { done++; if (!(x)) { bad++; printf("FAIL line %d: %s\n", __LINE__, #x); } } while (0)
static char ST[64], SV[64];
static uint8_t rom[8 << 20];
static long size_of(const char *p) { FILE *f = fopen(p, "rb"); if (!f) return -1; fseek(f, 0, 2); long n = ftell(f); fclose(f); return n; }
static void write_file(const char *p, const void *d, size_t n) { FILE *f = fopen(p, "wb"); fwrite(d, 1, n, f); fclose(f); }

/* A do-nothing cartridge of the given type. */
static void blank(int type, int romcode, int ramcode, int color) {
    size_t n = 0x8000u << romcode; memset(rom, 0, n);
    for (size_t b = 0; b < n / 0x4000; b++) rom[b * 0x4000 + 0x10] = b;
    rom[0x100] = 0x18; rom[0x101] = 0xFE;       /* jr -2 */
    memcpy(rom + 0x134, "TEST", 4);
    rom[0x143] = color ? 0x80 : 0; rom[0x147] = type; rom[0x148] = romcode; rom[0x149] = ramcode;
    CHECK(core_load(rom, n, 44100) == 0);
    memset(rom, 0xEE, n);                       /* the core must keep its own copy */
}
static void clock_is(int d, int h, int m, int s, int flags) {
    writeb(0x0000, 0x0A); writeb(0x6000, 0); writeb(0x6000, 1);
    int v[5]; for (int i = 0; i < 5; i++) { writeb(0x4000, 8 + i); v[i] = readb(0xA000); }
    int ok = v[0] == s && v[1] == m && v[2] == h && v[3] == (d & 255) && v[4] == (flags | d >> 8);
    done++; if (!ok) { bad++; printf("FAIL clock: want %d %02d:%02d:%02d %02x, got %d %02d:%02d:%02d %02x\n", d, h, m, s, flags, v[3] | (v[4] & 1) << 8, v[2], v[1], v[0], v[4] & 0xC0); }
    writeb(0x4000, 0);
}
static void set_clock(int d, int h, int m, int s, int flags) {
    int v[5] = { s, m, h, d & 255, flags | d >> 8 };
    writeb(0x0000, 0x0A); for (int i = 0; i < 5; i++) { writeb(0x4000, 8 + i); writeb(0xA000, v[i]); } writeb(0x4000, 0);
}
static void clock_tests(void) {
    const uint32_t T = 1798761600u;             /* 1 Jan 2027 */
    blank(0x10, 1, 3, 1);
    CHECK(!core_unsaved()); set_clock(300, 23, 59, 58, 0); CHECK(core_unsaved());
    clock_is(300, 23, 59, 58, 0);
    for (int i = 0; i < 60 * 3; i++) core_run(0, 1);
    clock_is(301, 0, 0, 1, 0);                  /* three seconds of play */
    for (int i = 0; i < 600; i++) core_run(0, i % 4 == 0);
    clock_is(301, 0, 0, 3, 0);                  /* fast forward: only drawn frames count */
    CHECK(core_save_sram(SV, T - 60) == 0); CHECK(!core_unsaved()); CHECK(size_of(SV) == 4 * 8192 + 48);
    blank(0x10, 1, 3, 1); CHECK(core_load_sram(SV, T + 86400 * 2 + 57) == 0);
    clock_is(303, 0, 2, 0, 0);                  /* over New Year, no jump back */
    CHECK(core_save_sram(SV, T) == 0); blank(0x10, 1, 3, 1); CHECK(core_load_sram(SV, T - 999) == 0);
    clock_is(303, 0, 2, 0, 0);                  /* phone's date went backwards: stand still */
    set_clock(511, 23, 59, 59, 0); core_advance_clock(1); clock_is(0, 0, 0, 0, 0x80);
    set_clock(510, 0, 0, 0, 0); core_advance_clock(86400u * 600); clock_is((510 + 600) & 511, 0, 0, 0, 0x80);
    set_clock(5, 1, 2, 3, 0x40); core_advance_clock(5000); for (int i = 0; i < 90; i++) core_run(0, 1);
    clock_is(5, 1, 2, 3, 0x40);                 /* stopped clock stays stopped */
    set_clock(7, 8, 9, 10, 0); CHECK(core_save_state(ST, T) == 0); set_clock(0, 0, 0, 0, 0);
    CHECK(core_load_state(ST, T + 3600) == 0); clock_is(7, 9, 9, 10, 0);
    /* a save from another emulator: 44-byte clock block */
    static uint8_t f[4 * 8192 + 44]; uint32_t b[11] = { 5, 6, 7, 20, 1, 0, 0, 0, 0, 0, T };
    memcpy(f + 4 * 8192, b, 44); write_file(SV, f, sizeof f);
    blank(0x10, 1, 3, 1); CHECK(core_load_sram(SV, T + 60) == 0); clock_is(276, 7, 7, 5, 0);
    /* a save with no clock block */
    write_file(SV, f, 4 * 8192); blank(0x10, 1, 3, 1); CHECK(core_load_sram(SV, T) == 0); clock_is(0, 0, 0, 0, 0);
    writeb(0x0000, 0x0A); writeb(0x4000, 0x0F); CHECK(readb(0xA000) == 0xFF);
}
static void memory_tests(void) {
    blank(3, 5, 2, 0);                          /* MBC1, 8 KB: bank 3 must not leave the memory */
    writeb(0x0000, 0x0A); writeb(0x6000, 1); writeb(0x4000, 3); writeb(0xA123, 0x5A);
    CHECK(((byte *)cart.rambanks)[0x123] == 0x5A); CHECK(readb(0x0010) == 0x20);
    writeb(0x2000, 0); CHECK(readb(0x4010) == 0x21); writeb(0x6000, 0); CHECK(readb(0x0010) == 0);
    blank(6, 3, 0, 0);                          /* MBC2: 512 half-bytes */
    writeb(0x0000, 0x0A); writeb(0xA001, 0x37); CHECK(readb(0xA201) == 0xF7); writeb(0x2100, 0); CHECK(readb(0x4010) == 1);
    CHECK(core_save_sram(SV, 1) == 0);
    uint8_t small[512]; memset(small, 0xF9, 512); write_file(SV, small, 512);
    CHECK(core_load_sram(SV, 1) == 0); CHECK(readb(0xA1FF) == 0xF9);
    blank(27, 1, 3, 1);                         /* MBC5 with 32 KB */
    for (int i = 0; i < 4 * 8192; i++) ((byte *)cart.rambanks)[i] = i * 7 + i / 8192;
    CHECK(core_save_sram(SV, 1) == 0); memset(cart.rambanks, 0, 4 * 8192); CHECK(core_load_sram(SV, 1) == 0);
    int same = 1; for (int i = 0; i < 4 * 8192; i++) same &= ((byte *)cart.rambanks)[i] == (byte)(i * 7 + i / 8192); CHECK(same);
    CHECK(core_save_sram("/no/such/folder/x.sav", 1) < 0); CHECK(core_unsaved());
    blank(0, 0, 0, 0); CHECK(core_save_sram(SV, 1) == 1); CHECK(!core_unsaved());
}
static void odd_files(void) {
    CHECK(core_load(rom, 100, 44100) < 0); CHECK(core_load(rom, 0, 44100) < 0);
    memset(rom, 0xFF, 0x8000); core_load(rom, 0x8000, 44100);    /* junk: refused or harmless */
    blank(1, 0, 0, 0); memset(rom, 0, 0x8000); rom[0x147] = 1; rom[0x148] = 4; rom[0x100] = 0x18; rom[0x101] = 0xFE;
    CHECK(core_load(rom, 0x8000, 44100) == 0);                   /* header promises more than there is */
    writeb(0x2000, 0x1F); CHECK(readb(0x4000) == 0xFF); core_run(0, 1);
    /* a game that switches the screen off and stops must not freeze the app */
    memset(rom, 0, 0x8000); memcpy(rom + 0x100, "\x18\x4E", 2); memcpy(rom + 0x150, "\xF0\x44\xFE\x64\x20\xFA\xAF\xE0\x40\x18\xFE", 11);
    CHECK(core_load(rom, 0x8000, 44100) == 0);
    for (int i = 0; i < 20; i++) { int n = core_run(0, 1); CHECK(n > 1000 && n < AUDIO_MAX); }
}
static void game_tests(const char *path) {
    FILE *f = fopen(path, "rb"); if (!f) { CHECK(!"game file"); return; }
    size_t n = fread(rom, 1, sizeof rom, f); fclose(f); CHECK(core_load(rom, n, 44100) == 0);
    static uint16_t pic[160 * 144], out[160 * 144]; static int16_t snd[AUDIO_MAX]; int a = 0, peak = 0;
    for (int i = 0; i < 900; i++) { a = core_run(i % 40 < 5 ? GB_PAD_START : 0, 1); for (int k = 0; k < a; k++) if (abs(core_audio[k]) > peak) peak = abs(core_audio[k]); }
    CHECK(a > 1400 && a < 1550); CHECK(peak > 100 && peak < 32767);
    CHECK(core_copy_frame(out) == 1); CHECK(!memcmp(out, core_fb, FB_BYTES)); CHECK(core_copy_frame(out) == 0);
    CHECK(core_save_state(ST, 1) == 0); for (int i = 0; i < 200; i++) a = core_run(i & 16 ? GB_PAD_A : 0, 1);
    memcpy(pic, core_fb, FB_BYTES); int pc = GB.cpu->pc.w;
    CHECK(core_load_state(ST, 1) == 0); for (int i = 0; i < 200; i++) core_run(i & 16 ? GB_PAD_A : 0, 1);
    CHECK(!memcmp(pic, core_fb, FB_BYTES)); CHECK(pc == GB.cpu->pc.w);
    long len = size_of(ST); f = fopen(ST, "rb"); uint8_t *d = malloc(len); fread(d, 1, len, f); fclose(f);
    write_file(ST, d, len - 1); CHECK(core_load_state(ST, 1) < 0);
    d[0] ^= 1; write_file(ST, d, len); CHECK(core_load_state(ST, 1) < 0);
    write_file(ST, "bad", 3); CHECK(core_load_state(ST, 1) < 0); CHECK(core_load_state("/no/such", 1) < 0);
    core_run(0, 1); CHECK(core_load(rom, n, 48000) == 0); core_reset(); core_run(0, 1); free(d);
}
int main(int c, char **v) {
    snprintf(ST, sizeof ST, "/tmp/q%d.st", getpid()); snprintf(SV, sizeof SV, "/tmp/q%d.sav", getpid());
    memory_tests(); clock_tests(); odd_files(); for (int i = 1; i < c; i++) game_tests(v[i]);
    remove(ST); remove(SV); printf("%d checks, %d failed\n", done, bad); return bad != 0;
}
