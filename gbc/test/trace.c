/* Runs one game and prints a fingerprint of every picture and every sound sample.
 * Two engine builds that print the same line behaved identically.
 * usage: trace game frames [keys | press:da | none] [picture.ppm]
 *   "press:da" presses Down then A, one second apart.   (set BENCH=1 to print the time per frame) */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <signal.h>
#include <unistd.h>
#include "../jni/core.h"
#include "../engine/hw.h"
static uint64_t mix(uint64_t h, const void *p, size_t n) { const uint8_t *b = p; while (n--) h = (h ^ *b++) * 1099511628211ull; return h; }
static const char *name;
static void stuck(int x) { (void)x; printf("%s: HANG\n", name); fflush(stdout); _exit(3); }
int main(int c, char **v) {
    name = v[1]; signal(SIGALRM, stuck); alarm(getenv("BENCH") ? 100 : 6);
    FILE *f = fopen(v[1], "rb"); if (!f) { printf("%s: missing\n", v[1]); return 2; }
    static uint8_t rom[16 << 20]; size_t n = fread(rom, 1, sizeof rom, f); fclose(f);
    int frames = atoi(v[2]), keys = c > 3 && !strcmp(v[3], "keys"), rc = core_load(rom, n, 44100);
    const char *press = c > 3 && !strncmp(v[3], "press:", 6) ? v[3] + 6 : NULL;
    if (rc) { printf("%s: load %d\n", v[1], rc); return 0; }
    int bench = getenv("BENCH") != NULL; uint64_t pic = 1469598103934665603ull, snd = pic; clock_t t = clock();
    for (int i = 0; i < frames; i++) {
        int pad = 0; if (keys && i % 60 < 6) { static const int k[] = { 0x80, 0x10, 1, 0x10, 8, 0x20, 4, 2 }; pad = k[i / 60 % 8]; }
        if (press && i >= 60 && i % 60 < 6 && i / 60 <= (int)strlen(press)) { char k = press[i / 60 - 1]; pad = k == 'd' ? 8 : k == 'a' ? 0x10 : 0; }
        int a = core_run(pad, 1);
        if (!bench) { pic = mix(pic, core_fb, FB_BYTES); snd = mix(snd, core_audio, a * 2); }
    }
    if (bench) { printf("%.1f us/frame\n", (double)(clock() - t) / CLOCKS_PER_SEC * 1e6 / frames); return 0; }
    gb_cpu_t *q = GB.cpu; uint64_t mem = mix(mix(pic, GB.rambanks, 8 * 4096), GB.vbanks, 16384);
    int pass = q->bc.w == 0x0305 && q->de.w == 0x080D && q->hl.w == 0x1522;
    printf("%s: %016llx %016llx %016llx %s\n", v[1], (unsigned long long)pic, (unsigned long long)snd, (unsigned long long)mem, pass ? "PASS" : "-");
    if (c > 4) { f = fopen(v[4], "wb"); fprintf(f, "P6 160 144 255\n");
        for (int i = 0; i < 160 * 144; i++) { unsigned p = core_fb[i]; int r = p >> 11, g = p >> 5 & 63, b = p & 31; fputc(r << 3 | r >> 2, f); fputc(g << 2 | g >> 4, f); fputc(b << 3 | b >> 2, f); } fclose(f); }
    return 0;
}
