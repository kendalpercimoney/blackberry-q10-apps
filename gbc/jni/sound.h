/* Sound straight to the phone's own driver, skipping Android's mixer and its long queue. */
#pragma once
#include <stdint.h>
int  sound_open(void);                            /* 0, or negative: use Android's sound instead */
int  sound_write(const int16_t *s, int values);   /* 0, or negative: the driver stopped for good */
int  sound_queued(void);                          /* frames written but not played yet */
int  sound_breaks(void);                          /* times the sound ran dry since it was opened */
void sound_close(void);
