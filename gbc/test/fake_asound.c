/* Stands in for the phone's sound library. Keeps what it was given, and fails when told to. */
#include <stdint.h>
#include <string.h>
int fake_open, fake_opens, fake_dry, fake_dead, fake_starts, fake_bytes, fake_played, fake_block = 4096, fake_fail_open;
int16_t fake_heard[1 << 20];
int snd_pcm_open_name(void **h, const char *n, int m) { static int x; if (fake_fail_open) return -16; *h = &x; fake_open++; fake_opens++; fake_bytes = 0; return 0; }
int snd_pcm_close(void *h) { fake_open--; return 0; }
int snd_pcm_plugin_set_disable(void *h, unsigned m) { return 0; }
int snd_pcm_channel_params(void *h, void *p) { uint32_t *w = p; return w[8] == 48000 && w[7] == 4 /* signed 16-bit, as in the phone's library */ && w[9] == 2 && w[1] == 1 ? 0 : -22; }
int snd_pcm_plugin_setup(void *h, void *p) { ((uint32_t *)p)[0x1c8 / 4] = fake_block; return 0; }
int snd_pcm_plugin_prepare(void *h, int c) { fake_starts++; fake_dry = 0; fake_played = 0; return fake_dead ? -5 : 0; }
int snd_pcm_channel_status(void *h, void *p) { ((uint32_t *)p)[3] = fake_played; return 0; }
int snd_pcm_plugin_write(void *h, const void *b, int n) {
    if (fake_dry || fake_dead) return 0;
    if (fake_bytes + n <= (int)sizeof fake_heard) memcpy((char *)fake_heard + fake_bytes, b, n);
    fake_bytes += n; return n;
}
