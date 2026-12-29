#pragma once
#include <stdint.h>
#include <stddef.h>
#define FB_BYTES (160*144*2)
#define AUDIO_MAX 8192
extern uint16_t core_fb[160*144];
extern int16_t core_audio[AUDIO_MAX];
int  core_load(const uint8_t *rom, size_t size, int rate);
int  core_run(int pad, int draw);          /* returns number of int16 audio values */
int  core_copy_frame(void *dst);           /* 1 if the picture changed since the last copy */
/* now = Unix time in seconds. A cartridge clock moves on by the real time since it was saved. */
int  core_save_sram(const char *path, uint32_t now);   /* 0 ok, 1 nothing to save, <0 error */
int  core_load_sram(const char *path, uint32_t now);
int  core_save_state(const char *path, uint32_t now);
int  core_load_state(const char *path, uint32_t now);
int  core_unsaved(void);                   /* battery memory or clock changed since last saved */
void core_advance_clock(uint32_t seconds); /* the game stood still for this long */
void core_reset(void);
