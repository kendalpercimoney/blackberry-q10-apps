#include <string.h>
#include <stdlib.h>
#include <stdint.h>

#include "gnuboy.h"
#include "hw.h"
#include "lcd.h"
#include "cpu.h"
#include "tables.h"

typedef struct
{
	short v, x, pat, pal, pri;
} gb_vs_t;

#define priused(attr) ({uint32_t *a = (uint32_t *)(attr); (int)((a[0]|a[1]|a[2]|a[3]|a[4]|a[5]|a[6]|a[7])&0x80808080);})

#define VBANKS GB.vbanks
#define CYCLES GB.cycles

/* Q10: 8 spare bytes in front, so a tile that starts left of the screen can be drawn whole. */
static byte LINE[8 + 0x100 + 8];
#define BUF (LINE + 8)
static int WX, WY;
static bool pal_dirty;


/**
 * Drawing routines
 */

/* Q10: spread[n] is the byte n written out as 8 pixels of 0 or 1, left to right.
 * A tile row is then two lookups instead of 8 rounds of shifting. mirror[] is flipped. */
static uint32_t spread[256][2], mirror[256][2];

static void init_tables(void)
{
	for (int n = 0; n < 256; n++)
	{
		byte *a = (byte *)spread[n], *b = (byte *)mirror[n];
		for (int k = 0; k < 8; k++)
			a[7 - k] = b[k] = (n >> k) & 1;
	}
}

/* Draws one 8-pixel tile row at dest (any alignment), with attr or'd into each pixel. */
static inline void draw_tile(byte *dest, int tile, int y, byte attr)
{
	const byte *row = VBANKS[0] + ((tile & 0x3FF) << 4) + (((tile & (1 << 11)) ? 7 - y : y) << 1);
	uint32_t (*tab)[2] = (tile & (1 << 10)) ? mirror : spread;
	const uint32_t *lo = tab[row[0]], *hi = tab[row[1]];
	uint32_t all = attr * 0x01010101u;
	uint32_t px[2] = { lo[0] | (hi[0] << 1) | all, lo[1] | (hi[1] << 1) | all };
	memcpy(dest, px, 8);
}

static inline void tilebuf(int S, int T, int WT, int *WND, int *BG)
{
	int cnt, base;
	byte *tilemap, *attrmap;
	int *tilebuf;

	/* Background tiles */

	const int8_t wraptable[64] = {
		0,0,0,0,0,0,0,0, 0,0,0,0,0,0,0,0,
		0,0,0,0,0,0,0,0, 0,0,0,0,0,0,0,-32
	};
	const int8_t *wrap = wraptable + S;

	base = ((R_LCDC&0x08)?0x1C00:0x1800) + (T<<5) + S;
	tilemap = VBANKS[0] + base;
	attrmap = VBANKS[1] + base;
	tilebuf = BG;
	cnt = ((WX + 7) >> 3) + 1;

	if (IS_CGB)
	{
		if (R_LCDC & 0x10)
			for (int i = cnt; i > 0; i--)
			{
				*(tilebuf++) = *tilemap
					| (((int)*attrmap & 0x08) << 6)
					| (((int)*attrmap & 0x60) << 5);
				*(tilebuf++) = (((int)*attrmap & 0x07) << 2);
				attrmap += *wrap + 1;
				tilemap += *(wrap++) + 1;
			}
		else
			for (int i = cnt; i > 0; i--)
			{
				*(tilebuf++) = (0x100 + ((int8_t)*tilemap))
					| (((int)*attrmap & 0x08) << 6)
					| (((int)*attrmap & 0x60) << 5);
				*(tilebuf++) = (((int)*attrmap & 0x07) << 2);
				attrmap += *wrap + 1;
				tilemap += *(wrap++) + 1;
			}
	}
	else
	{
		if (R_LCDC & 0x10)
			for (int i = cnt; i > 0; i--)
			{
				*(tilebuf++) = *(tilemap++);
				tilemap += *(wrap++);
			}
		else
			for (int i = cnt; i > 0; i--)
			{
				*(tilebuf++) = (0x100 + ((int8_t)*(tilemap++)));
				tilemap += *(wrap++);
			}
	}

	if (WX >= 160) return;

	/* Window tiles */

	base = ((R_LCDC&0x40)?0x1C00:0x1800) + (WT<<5);
	tilemap = VBANKS[0] + base;
	attrmap = VBANKS[1] + base;
	tilebuf = WND;
	cnt = ((160 - WX) >> 3) + 1;

	if (IS_CGB)
	{
		if (R_LCDC & 0x10)
			for (int i = cnt; i > 0; i--)
			{
				*(tilebuf++) = *(tilemap++)
					| (((int)*attrmap & 0x08) << 6)
					| (((int)*attrmap & 0x60) << 5);
				*(tilebuf++) = (((int)*(attrmap++)&0x7) << 2);
			}
		else
			for (int i = cnt; i > 0; i--)
			{
				*(tilebuf++) = (0x100 + ((int8_t)*(tilemap++)))
					| (((int)*attrmap & 0x08) << 6)
					| (((int)*attrmap & 0x60) << 5);
				*(tilebuf++) = (((int)*(attrmap++)&0x7) << 2);
			}
	}
	else
	{
		if (R_LCDC & 0x10)
			for (int i = cnt; i > 0; i--)
				*(tilebuf++) = *(tilemap++);
		else
			for (int i = cnt; i > 0; i--)
				*(tilebuf++) = (0x100 + ((int8_t)*(tilemap++)));
	}
}

/* step 2: tile, attribute pairs (Color); step 1: tiles only, all with the same attribute. */
static inline void scan_tiles(byte *dest, int count, int y, const int *tile, int step, byte attr)
{
	for (; count > 0; count -= 8, dest += 8, tile += step)
		draw_tile(dest, tile[0], y, step == 2 ? tile[1] : attr);
}

static inline void bg_scan_pri(int S, int T, int U, byte *PRI)
{
	int cnt, i;
	byte *src, *dest;

	if (WX <= 0) return;

	i = S;
	cnt = WX;
	dest = PRI;
	src = VBANKS[1] + ((R_LCDC&0x08)?0x1C00:0x1800) + (T<<5);

	if (!priused(src))
	{
		memset(dest, 0, cnt);
		return;
	}

	memset(dest, src[i++&31]&128, 8-U);
	dest += 8-U;
	cnt -= 8-U;

	if (cnt <= 0) return;

	while (cnt >= 8)
	{
		memset(dest, src[i++&31]&128, 8);
		dest += 8;
		cnt -= 8;
	}
	memset(dest, src[i&31]&128, cnt);
}

static inline void wnd_scan_pri(int WT, byte *PRI)
{
	int cnt, i;
	byte *src, *dest;

	if (WX >= 160) return;

	i = 0;
	cnt = 160 - WX;
	dest = PRI + WX;
	src = VBANKS[1] + ((R_LCDC&0x40)?0x1C00:0x1800) + (WT<<5);

	if (!priused(src))
	{
		memset(dest, 0, cnt);
		return;
	}

	while (cnt >= 8)
	{
		memset(dest, src[i++]&128, 8);
		dest += 8;
		cnt -= 8;
	}

	memset(dest, src[i]&128, cnt);
}

static inline int spr_enum(gb_vs_t *VS)
{
	if (!(R_LCDC & 0x02))
		return 0;

	int line = R_LY;
	int NS = 0;

	for (int i = 0; i < 40; ++i)
	{
		const struct {byte y, x, pat, flags;} *obj = (void *)&GB.oam[i * 4];

		if (line >= obj->y || line + 16 < obj->y)
			continue;
		if (line + 8 >= obj->y && !(R_LCDC & 0x04))
			continue;

		int x = (int)obj->x - 8;
		int v = line - (int)obj->y + 16;
		int pat, pal;

		if (IS_CGB)
		{
			pat = obj->pat | (((int)obj->flags & 0x60) << 5) | (((int)obj->flags & 0x08) << 6);
			pal = 32 + ((obj->flags & 0x07) << 2);
		}
		else
		{
			pat = obj->pat | (((int)obj->flags & 0x60) << 5);
			pal = 32 + ((obj->flags & 0x10) >> 2);
		}

		if ((R_LCDC & 0x04))
		{
			pat &= ~1;
			if (v >= 8)
			{
				v -= 8;
				pat++;
			}
			if (obj->flags & 0x40) pat ^= 1;
		}

		VS[NS].v = v;
		VS[NS].x = x;
		VS[NS].pat = pat;
		VS[NS].pal = pal;
		VS[NS].pri = (obj->flags & 0x80) >> 7;

		if (++NS == 10)
			break;
	}

	// Sort sprites
	if (!IS_CGB)
	{
		/* not quite optimal but it finally works! */
		gb_vs_t sorted[10];
		for (int i = 0; i < NS; ++i)
		{
			int l = 0;
			int x = VS[0].x;
			for (int j = 1; j < NS; ++j)
			{
				if (VS[j].x < x)
				{
					l = j;
					x = VS[j].x;
				}
			}
			sorted[i] = VS[l];
			VS[l].x = 160;
		}
		memcpy(VS, sorted, sizeof(sorted));
	}

	return NS;
}

static inline void spr_scan(gb_vs_t *VS, int ns, byte *PRI)
{
	byte tile[8], *src, *dest, *bg, *pri;
	int i, b, x, pal;
	byte bgdup[160];

	if (!ns)
		return;
	memcpy(bgdup, BUF, sizeof(bgdup));

	gb_vs_t *vs = &VS[ns-1];
	bool on_top = IS_CGB && !(R_LCDC & 1); // Q10: master priority

	for (; ns; ns--, vs--)
	{
		pal = vs->pal;
		x = vs->x;

		if (x >= 160 || x <= -8)
			continue;

		draw_tile(tile, vs->pat, vs->v, 0);
		src = tile;
		dest = BUF;

		if (x < 0)
		{
			src -= x;
			i = 8 + x;
		}
		else
		{
			dest += x;
			if (x > 152) i = 160 - x;
			else i = 8;
		}

		if (on_top)
		{
			while (i--) if (src[i]) dest[i] = pal|src[i];
		}
		else if (vs->pri)
		{
			bg = bgdup + (dest - BUF);
			while (i--)
			{
				b = src[i];
				if (b && !(bg[i]&3)) dest[i] = pal|b;
			}
		}
		else if (IS_CGB)
		{
			bg = bgdup + (dest - BUF);
			pri = PRI + (dest - BUF);
			while (i--)
			{
				b = src[i];
				if (b && (!pri[i] || !(bg[i]&3)))
					dest[i] = pal|b;
			}
		}
		else
		{
			while (i--) if (src[i]) dest[i] = pal|src[i];
		}
	}
}


void gb_lcd_init(void)
{
	init_tables();
}


void gb_lcd_pal_dirty(void)
{
	pal_dirty = true;
}


void gb_lcd_reset(bool hard)
{
	if (hard)
	{
		memset(VBANKS, 0, 2 * 8192);
		memset(&GB.oam, 0, 256);
		memset(&GB.pal, 0, 128);
	}

	memset(LINE, 0, sizeof(LINE));

	WX = 0;
	WY = R_WY;

	gb_lcd_pal_dirty();

	/* set lcdc ahead of cpu by 19us; see A
			Set lcdc ahead of cpu by 19us (matches minimal hblank duration according
			to some docs). Value from CYCLES (when positive) is used to drive CPU,
			setting some ahead-time at startup is necessary to begin emulation.
	FIXME: leave value at 0, use gb_lcd_emulate() to actually send lcdc ahead
	*/
	CYCLES = 40;
}


/**
 * LCD Controller routines
 */

/*
 * stat_change is called when a transition results in a change to the
 * LCD STAT condition (the low 2 bits of R_STAT).  It raises or lowers
 * the VBLANK interrupt line appropriately and calls gb_lcd_stat_trigger to
 * update the STAT interrupt line.
 * FIXME: function now will only lower vblank interrupt, description does not match anymore
 */
static void inline stat_change(int stat)
{
	R_STAT = (R_STAT & 0x7C) | (stat & 3);
	if (stat != 1)
		gb_hw_interrupt(IF_VBLANK, 0);
	gb_lcd_stat_trigger();
}


/*
 * gb_lcd_stat_trigger updates the STAT interrupt line to reflect whether any
 * of the conditions set to be tested (by bits 3-6 of R_STAT) are met.
 * This function should be called whenever any of the following occur:
 * 1) LY or LYC changes.
 * 2) A state transition affects the low 2 bits of R_STAT (see below).
 * 3) The program writes to the upper bits of R_STAT.
 * gb_lcd_stat_trigger also updates bit 2 of R_STAT to reflect whether LY=LYC.
 */
void gb_lcd_stat_trigger()
{
	int condbits[4] = { 0x08, 0x10, 0x20, 0x00 };
	int mask = condbits[R_STAT & 3];

	if (R_LY == R_LYC)
		R_STAT |= 0x04;
	else
		R_STAT &= ~0x04;

	gb_hw_interrupt(IF_STAT, (R_LCDC & 0x80) && ((R_STAT & 0x44) == 0x44 || (R_STAT & mask)));
}


void gb_lcd_lcdc_change(byte b)
{
	byte old = R_LCDC;
	R_LCDC = b;
	if ((R_LCDC ^ old) & 0x80) /* lcd on/off change */
	{
		R_LY = 0;
		stat_change(2);
		CYCLES = 40;  // Correct value seems to be 38
		WY = R_WY;
	}
}


static inline void sync_palette(void)
{
	MESSAGE_DEBUG("Syncing palette...\n");

	uint16_t *colors = (uint16_t *)GB.pal;

	if (!IS_CGB)
	{
		int pal_num = host.video.colorize % GB_PALETTE_COUNT;
		int flags = 0b110;
		const uint16_t *bgp, *obp0, *obp1;

		if (pal_num == GB_PALETTE_CGB && GB.cart && GB.cart->colorize)
		{
			pal_num = GB.cart->colorize & 0x1F;
			flags = (GB.cart->colorize & 0xE0) >> 5;
		}

		bgp = colorization_palettes[pal_num][2];
		obp0 = colorization_palettes[pal_num][(flags & 1) ? 0 : 1];
		obp1 = colorization_palettes[pal_num][(flags & 2) ? 0 : 1];

		// Some special cases
		if (!(flags & 4)) {
			obp1 = colorization_palettes[pal_num][2];
		}

		for (int j = 0; j < 8; j += 2)
		{
			colors[(0+j) >> 1] = bgp[(R_BGP >> j) & 3];
			colors[(8+j) >> 1] = bgp[(R_BGP >> j) & 3];
			colors[(64+j) >> 1] = obp0[(R_OBP0 >> j) & 3];
			colors[(72+j) >> 1] = obp1[(R_OBP1 >> j) & 3];
		}
	}

	for (int i = 0; i < 64; ++i)
	{
		int c = colors[i];        // Int is fine, we won't run in sign issues
		int r = c & 0x1f;         // bit 0-4 red
		int g = (c >> 5) & 0x1f;  // bit 5-9 green
		int b = (c >> 10) & 0x1f; // bit 10-14 blue

		int out = (r << 11) | (g << 6) | (b);

		if (host.video.format == GB_PIXEL_565_BE)
			host.video.palette[i] = (out << 8) | (out >> 8);
		else
			host.video.palette[i] = out;
	}

	pal_dirty = false;
}


/*
	LCD controller operates with 154 lines per frame, of which lines
	#0..#143 are visible and lines #144..#153 are processed in vblank
	state.

	gb_lcd_emulate() performs cyclic switching between lcdc states (OAM
	search/data transfer/hblank/vblank), updates system state and time
	counters accordingly. Control is returned to the caller immediately
	after a step that sets LCDC ahead of CPU, so that LCDC is always
	ahead of CPU by one state change. Once CPU reaches same point in
	time, LCDC is advanced through the next step.

	For each visible line LCDC goes through states 2 (search), 3
	(transfer) and then 0 (hblank). At the first line of vblank LCDC
	is switched to state 1 (vblank) and remains there till line #0 is
	reached (execution is still interrupted after each line so that
	function could return if it ran out of time).

	Irregardless of state switches per line, time spent in each line
	adds up to exactly 228 double-speed cycles (109us).

	LCDC emulation begins with R_LCDC set to "operation enabled", R_LY
	set to line #0 and R_STAT set to state-hblank. CYCLES is also
	set to zero, to begin emulation we call gb_lcd_emulate() once to
	force-advance LCD through the first iteration.

	Docs aren't entirely accurate about time intervals within single
	line; besides that, intervals will vary depending on number of
	sprites on the line and probably other factors. States 1, 2 and 3
	do not require precise sub-line CPU-LCDC sync, but state 0 might do.
*/
static int win_line;       /* Q10: the window's own line counter, as on hardware */
static bool win_triggered; /* Q10: LY has matched WY during this frame */

static inline void lcd_renderline()
{
	int SL = R_LY;
	if (SL == 0)
		win_line = 0, win_triggered = false;
	if (R_WY == SL)
		win_triggered = true;
	bool win_on = win_triggered && (R_LCDC & 0x20) && R_WX <= 166 && (IS_CGB || (R_LCDC & 1));
	int WL = win_line;
	if (win_on)
		win_line++;

	if (!host.video.enabled || !host.video.buffer)
		return;

	byte pri_line[8 + 0x100], *PRI = pri_line + 8;
	int WND[64];
	int BG[64];
	gb_vs_t VS[10];

	int SX = R_SCX;
	int SY = (R_SCY + SL) & 0xff;
	int S = SX >> 3;
	int T = SY >> 3;
	int U = SX & 7;
	int V = SY & 7;

	WX = R_WX - 7;
	if (!win_on)
		WX = 160;
	int WV = WL & 7;
	int WT = WL >> 3;

	int NS = spr_enum(VS);
	tilebuf(S, T, WT, WND, BG);

	if (IS_CGB)
	{
		if (WX > 0)
			scan_tiles(BUF - U, WX + U, V, BG, 2, 0);
		if (WX < 160)
			scan_tiles(BUF + WX, 160 - WX, WV, WND, 2, 0);
		if (NS)
		{
			bg_scan_pri(S, T, U, PRI);
			wnd_scan_pri(WT, PRI);
		}
	}
	else
	{
		if (WX > 0)
			scan_tiles(BUF - U, WX + U, V, BG, 1, 0);
		if (WX < 160)
			scan_tiles(BUF + WX, 160 - WX, WV, WND, 1, 0x04);
		if (!(R_LCDC & 1)) // Q10: background and window switched off
			memset(LINE, 0, sizeof(LINE));
	}

	spr_scan(VS, NS, PRI);

	// Real hardware allows palette change to occur between each scanline but very few games take
	// advantage of this. So we can switch to once per frame if performance becomes a problem...
	if (pal_dirty) // && SL == 0)
	{
		sync_palette();
	}

	if (host.video.format == GB_PIXEL_PALETTED)
	{
		memcpy(host.video.buffer8 + SL * 160 , BUF, 160);
	}
	else
	{
		uint16_t *dst = host.video.buffer16 + SL * 160;
		uint16_t *pal = host.video.palette;

		for (int i = 0; i < 160; ++i)
			dst[i] = pal[BUF[i]];
	}
}

/* Q10: called by gb_lcd_advance() only when the current step is over. */
void gb_lcd_step(void)
{
	/* LCD disabled */
	if (!(R_LCDC & 0x80))
	{
		/* LCDC operation disabled (short route) */
		while (CYCLES <= 0)
		{
			switch (R_STAT & 3)
			{
			case 0: /* hblank */
			case 1: /* vblank */
				// lcd_renderline();
				stat_change(2);
				CYCLES += 40;
				break;
			case 2: /* search */
				stat_change(3);
				CYCLES += 86;
				break;
			case 3: /* transfer */
				stat_change(0);
				/* FIXME: check docs; HDMA might require operating LCDC */
				if (GB.hdma & 0x80)
					gb_hw_hdma_cont();
				else
					CYCLES += 102;
				break;
			}
			return;
		}
	}

	while (CYCLES <= 0)
	{
		switch (R_STAT & 3)
		{
		case 0:
			/* hblank -> */
			if (++R_LY >= 144)
			{
				/* FIXME: pick _one_ place to trigger vblank interrupt
				this better be done here or within stat_change(),
				otherwise CPU will have a chance to run	for some time
				before interrupt is triggered */
				if (GB.cpu->halted)
				{
					gb_hw_interrupt(IF_VBLANK, 1);
					CYCLES += 228;
				}
				else
				{
					CYCLES += 10;
				}
				stat_change(1); /* -> vblank */
				break;
			}

			// Hack for Worms Armageddon
			if (R_STAT == 0x48)
				gb_hw_interrupt(IF_STAT, 0);

			stat_change(2); /* -> search */
			CYCLES += 40;
			break;
		case 1:
			/* vblank -> */
			if (!(GB.ilines & IF_VBLANK))
			{
				gb_hw_interrupt(IF_VBLANK, 1);
				CYCLES += 218;
				break;
			}
			if (R_LY == 0)
			{
				WY = R_WY;
				stat_change(2); /* -> search */
				CYCLES += 40;
				break;
			}
			else if (R_LY < 152)
			{
				CYCLES += 228;
			}
			else if (R_LY == 152)
			{
				CYCLES += 28;
			}
			else // R_LY == 153
			{
				R_LY = -1;
				CYCLES += 200;
			}
			R_LY++;
			gb_lcd_stat_trigger();
			break;
		case 2:
			/* search -> */
			lcd_renderline();
			stat_change(3); /* -> transfer */
			CYCLES += 86;
			break;
		case 3:
			/* transfer -> */
			stat_change(0); /* -> hblank */
			if (GB.hdma & 0x80)
				gb_hw_hdma_cont();
			/* FIXME -- how much of the hblank does hdma use?? */
			/* else */
			CYCLES += 102;
			break;
		}
	}
}
