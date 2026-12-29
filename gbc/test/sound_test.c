/* Checks jni/sound.c against the stand-in driver. */
#include <stdio.h>
#include "../jni/sound.h"
extern int fake_open, fake_opens, fake_dry, fake_dead, fake_starts, fake_bytes, fake_played, fake_block, fake_fail_open; extern int16_t fake_heard[];
static int checks, failed;
#define CHECK(c) do { checks++; if (!(c)) { failed++; printf("FAILED line %d: %s\n", __LINE__, #c); } } while (0)
static int16_t next = 1, buf[1608];
static int frame(void) { for (int i = 0; i < 1608; i++) { buf[i] = next; next = next == 30000 ? 1 : next + 1; } return sound_write(buf, 1608); }
int main(void) {
    const int silent = 5 * 2048; /* values of silence at the start */
    CHECK(sound_write(buf, 10) < 0); CHECK(sound_queued() == 0); sound_close();
    fake_fail_open = 1; CHECK(sound_open() < 0); CHECK(fake_open == 0); fake_fail_open = 0;
    fake_block = 2048; CHECK(sound_open() < 0); CHECK(fake_open == 0); fake_block = 4096;
    CHECK(sound_open() == 0); CHECK(sound_open() == 0); CHECK(fake_open == 1); CHECK(fake_bytes == silent * 2);
    for (int i = 0; i < 100; i++) CHECK(frame() == 0);
    int ok = 1; int16_t want = 1; /* every value arrives once, in order, after the silence */
    for (int i = 0; i < silent; i++) ok &= fake_heard[i] == 0;
    for (int i = silent; i < fake_bytes / 2; i++) { ok &= fake_heard[i] == want; want = want == 30000 ? 1 : want + 1; }
    CHECK(ok); CHECK(fake_bytes % 4096 == 0);
    CHECK(sound_queued() == 5 * 1024 + 100 * 804); fake_played = 4 * 80000; CHECK(sound_queued() == 5 * 1024 + 400);
    CHECK(sound_breaks() == 0); fake_dry = 1; frame(); frame(); CHECK(sound_breaks() == 1); CHECK(fake_starts == 2); CHECK(sound_queued() > 5 * 1024);
    CHECK(sound_queued() < 8 * 1024);
    fake_dead = 1; int r = 0; for (int i = 0; i < 3; i++) r |= frame(); CHECK(r < 0); fake_dead = 0;
    sound_close(); sound_close(); CHECK(fake_open == 0); CHECK(sound_open() == 0); CHECK(sound_breaks() == 0); sound_close(); CHECK(fake_open == 0);
    printf("%d sound checks, %d failed\n", checks, failed); return failed != 0;
}
