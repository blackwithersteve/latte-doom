//
//  Copyright (C) 1999 by
//  id Software, Chi Hoang, Lee Killough, Jim Flynn, Rand Phares, Ty Halderman
//  Copyright (C) 2020-2021 Fabian Greffrath
//  Copyright (C) 2026 blackwithersteve
//
//  This program is free software; you can redistribute it and/or
//  modify it under the terms of the GNU General Public License
//  as published by the Free Software Foundation; either version 2
//  of the License, or (at your option) any later version.
//
//  This program is distributed in the hope that it will be useful,
//  but WITHOUT ANY WARRANTY; without even the implied warranty of
//  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
//  GNU General Public License for more details.
//

#include <stdlib.h>
#include <string.h>

#include "doomstat.h"
#include "i_video.h"
#include "r_main.h"
#include "r_state.h"
#include "v_flextran.h"
#include "v_video.h"

#include "latte_api.h"

static int latte_view_sentinel = 0;

void latte_set_view_sentinel(int index)
{
    latte_view_sentinel = index & 0xFF;
}

static int view_cleared, view_rect[4];
static int prev_cleared, prev_rect[4];
static int bare_cleared, prev_bare;

void latte_clear_view(void)
{
    if (!I_VideoBuffer || viewheight <= 0 || viewwidth <= 0)
    {
        return;
    }
    view_cleared = 1;
    view_rect[0] = viewwindowx;
    view_rect[1] = viewwindowy;
    view_rect[2] = viewwidth;
    view_rect[3] = viewheight;
    for (int y = 0; y < viewheight; y++)
    {
        const int row = viewwindowy + y;
        if (row < 0 || row >= video.height)
        {
            continue;
        }
        memset(I_VideoBuffer + row * video.width + viewwindowx,
               latte_view_sentinel, viewwidth);
    }
}

static int screen_reads;

#define LATTE_SHADES 16
extern int latte_wiping;
extern int latte_bare_view;
static int menu_shade_row;
static int shade_rects[LATTE_SHADES * 4], shade_count;
static int shade_baked;
static int shade_drop;

int latte_menu_shade(void)
{
    return menu_shade_row;
}

void latte_shade_menu(void)
{
    menu_shade_row = 20; // v_video.c V_ShadeRect's row
    V_ShadeScreen();
}

int latte_shade_rects(int *out, int cap)
{
    if (out && cap > 0)
    {
        const int n = MIN(shade_count * 4, cap);
        memcpy(out, shade_rects, (size_t)n * sizeof(int));
    }
    return shade_count;
}

int latte_view_cleared(void)
{
    return view_cleared;
}

boolean latte_bare_hud(void)
{
    if (!(latte_bare_view & 8) || !view_cleared || !I_VideoBuffer)
    {
        return false;
    }
    const int y0 = MAX(view_rect[1] + view_rect[3], 0);
    for (int y = y0; y < video.height; y++)
    {
        memset(I_VideoBuffer + y * video.width, latte_view_sentinel, video.width);
    }
    bare_cleared = 1;
    return true;
}

int latte_shades_baked(void)
{
    return latte_wiping ? shade_baked : 0;
}

void latte_wipe_frame_begin(void)
{
    menu_shade_row = 0;
    shade_count = shade_baked = shade_drop = 0;
    prev_cleared = view_cleared;
    memcpy(prev_rect, view_rect, sizeof(prev_rect));
    prev_bare = bare_cleared;
    view_cleared = bare_cleared = 0;
    screen_reads = 0;
}

extern int latte_exit_armed;
static latte_frame_hook_t frame_hook;
static int old_view_marker;
static int wipe_kind, wipe_marked, wipe_rect[4];
static int *wipe_top;
static int wipe_top_cap;
static pixel_t *wipe_screen[2];
static int wipe_screen_cap, wipe_screens, wipe_new_rect[4];
extern int latte_wipe_fade;

void latte_set_frame_hook(latte_frame_hook_t hook)
{
    frame_hook = hook;
}

void latte_set_old_view_marker(int index)
{
    old_view_marker = index & 0xFF;
}

void latte_wipe_finish_update(void)
{
    if (latte_wiping && frame_hook)
    {
        // an I_Error inside the hook must not longjmp into this frame
        const int armed = latte_exit_armed;
        latte_exit_armed = 0;
        frame_hook();
        latte_exit_armed = armed;
        shade_drop = 1;
    }
}

static void MarkOldView(pixel_t *dst)
{
    wipe_kind = screen_wipe_internal == wipe_Default ? screen_wipe : screen_wipe_internal;
    wipe_marked = 0;
    if (!old_view_marker || old_view_marker == latte_view_sentinel || wipe_kind == wipe_None || !prev_cleared)
    {
        return;
    }
    const int w = video.width, h = video.height;
    if (wipe_top_cap < w)
    {
        free(wipe_top);
        wipe_top = malloc(sizeof(*wipe_top) * w);
        wipe_top_cap = wipe_top ? w : 0;
        if (!wipe_top)
        {
            return;
        }
    }
    for (int x = 0; x < w; x++)
    {
        wipe_top[x] = -1;
    }
    const int x0 = MAX(prev_rect[0], 0), y0 = MAX(prev_rect[1], 0);
    const int x1 = MIN(prev_rect[0] + prev_rect[2], w), y1 = MIN(prev_rect[1] + prev_rect[3], h);
    const int y2 = prev_bare ? h : y1;
    for (int y = y0; y < y2; y++)
    {
        pixel_t *row = dst + y * w;
        const int a = y < y1 ? x0 : 0, b = y < y1 ? x1 : w;
        for (int x = a; x < b; x++)
        {
            if (row[x] == latte_view_sentinel)
            {
                row[x] = old_view_marker;
                if (wipe_top[x] < 0)
                {
                    wipe_top[x] = y;
                }
            }
        }
    }
    memcpy(wipe_rect, prev_rect, sizeof(wipe_rect));
    if (prev_bare)
    {
        wipe_rect[0] = 0;
        wipe_rect[2] = w;
        wipe_rect[3] = h - wipe_rect[1];
    }
    wipe_marked = 1;
}

static void KeepScreen(int which, const pixel_t *src)
{
    const int n = video.width * video.height;
    if (which == 0)
    {
        wipe_screens = 0;
        memset(wipe_new_rect, 0, sizeof(wipe_new_rect));
    }
    else if (view_cleared)
    {
        memcpy(wipe_new_rect, view_rect, sizeof(wipe_new_rect));
        if (bare_cleared)
        {
            wipe_new_rect[0] = 0;
            wipe_new_rect[2] = video.width;
            wipe_new_rect[3] = video.height - wipe_new_rect[1];
        }
    }
    if (!old_view_marker || wipe_kind != wipe_Crossfade || n <= 0)
    {
        return;
    }
    if (wipe_screen_cap < n)
    {
        for (int i = 0; i < 2; i++)
        {
            free(wipe_screen[i]);
            wipe_screen[i] = malloc((size_t)n * sizeof(pixel_t));
        }
        wipe_screen_cap = wipe_screen[0] && wipe_screen[1] ? n : 0;
        if (!wipe_screen_cap)
        {
            return;
        }
    }
    memcpy(wipe_screen[which], src, (size_t)n * sizeof(pixel_t));
    if (which == 1)
    {
        static int serial;
        wipe_screens = ++serial > 0 ? serial : (serial = 1);
    }
}

void I_ReadScreen(pixel_t *dst)
{
    V_GetBlock(0, 0, video.width, video.height, dst);
    if (screen_reads++ == 0) // read only by the wipe: the old screen, then the new
    {
        MarkOldView(dst);
        KeepScreen(0, dst);
    }
    else
    {
        shade_baked = shade_count;
        KeepScreen(1, dst);
    }
}

int latte_wipe_screens(pixel_t *old_screen, pixel_t *new_screen, int cap)
{
    const int n = video.width * video.height;
    if (!latte_wiping || !wipe_screens || wipe_screen_cap < n || cap < n)
    {
        return 0;
    }
    if (old_screen)
    {
        memcpy(old_screen, wipe_screen[0], (size_t)n);
    }
    if (new_screen)
    {
        memcpy(new_screen, wipe_screen[1], (size_t)n);
    }
    return wipe_screens;
}

int latte_wipe_tables(byte *rgb32k, byte *base)
{
    if (rgb32k)
    {
        memcpy(rgb32k, RGB32k, sizeof(RGB32k));
    }
    if (base)
    {
        for (int i = 0; i < 256; i++)
        {
            const unsigned int c = Col2RGB8[64][i];
            base[i * 3] = (byte)(c >> 22 & 0xFF);
            base[i * 3 + 1] = (byte)(c >> 2 & 0xFF);
            base[i * 3 + 2] = (byte)(c >> 12 & 0xFF);
        }
    }
    return (int)sizeof(RGB32k);
}

int latte_wipe_info(int *out, int cap)
{
    if (!latte_wiping)
    {
        return 0;
    }
    int n = 0;
#define LATTE_PUT(v) do { const int v_ = (v); if (out && n < cap) out[n] = v_; n++; } while (0)
    LATTE_PUT(wipe_kind);
    LATTE_PUT(video.height);
    for (int i = 0; i < 4; i++)
    {
        LATTE_PUT(wipe_marked ? wipe_rect[i] : 0);
    }
    LATTE_PUT(latte_wipe_fade);
    for (int i = 0; i < 4; i++)
    {
        LATTE_PUT(wipe_new_rect[i]);
    }
    LATTE_PUT(wipe_screens);
    if (!wipe_marked || wipe_kind != wipe_Melt)
    {
        LATTE_PUT(0);
        return n;
    }
    const int w = video.width, h = video.height;
    const int columns = video.unscaledw / 2;
    const int block = columns > 0 ? w * 100 / columns : 0;
    LATTE_PUT(columns);
    for (int c = 0; c < columns; c++)
    {
        const int x0 = c * block / 100, x1 = (c + 1) * block / 100;
        int drop = -1;
        for (int x = x0; x < x1 && x < w; x++)
        {
            if (wipe_top[x] < 0)
            {
                continue;
            }
            for (int y = wipe_top[x]; y < h; y++)
            {
                if (I_VideoBuffer[y * w + x] == old_view_marker)
                {
                    if (drop < 0 || y - wipe_top[x] < drop)
                    {
                        drop = y - wipe_top[x];
                    }
                    break;
                }
            }
        }
        LATTE_PUT(x0);
        LATTE_PUT(x1);
        LATTE_PUT(drop);
    }
#undef LATTE_PUT
    return n;
}

void latte_shade_rect(int sx, int sy, int sw, int sh, const byte *dark, pixel_t *first, int pitch)
{
    if (shade_drop)
    {
        shade_count = shade_baked;
        shade_drop = 0;
    }
    int keep_view = view_cleared;
    int keep_old = latte_wiping && wipe_marked && old_view_marker;
    const int keep_any = keep_view && (latte_bare_view & 8);
    const int vx0 = view_rect[0], vy0 = view_rect[1], vx1 = view_rect[0] + view_rect[2], vy1 = view_rect[1] + view_rect[3];
    const int ox0 = wipe_rect[0], ox1 = wipe_rect[0] + wipe_rect[2], oy0 = wipe_rect[1];
    for (int y = 0; y < sh; y++)
    {
        pixel_t *row = first + y * pitch;
        const int fy = sy + y;
        const int view_row = keep_view && fy >= vy0 && fy < vy1, old_row = keep_old && fy >= oy0;
        for (int x = 0; x < sw; x++)
        {
            const pixel_t p = row[x];
            const int fx = sx + x;
            if ((p == latte_view_sentinel && (keep_any || (view_row && fx >= vx0 && fx < vx1)))
                || (old_row && p == old_view_marker && fx >= ox0 && fx < ox1))
            {
                continue;
            }
            row[x] = dark[p];
        }
    }
    if (shade_count < LATTE_SHADES)
    {
        int *r = shade_rects + shade_count * 4;
        r[0] = sx;
        r[1] = sy;
        r[2] = sw;
        r[3] = sh;
        shade_count++;
    }
}
