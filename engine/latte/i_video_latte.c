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

#include <SDL3/SDL_timer.h>
#include <limits.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

#include "am_map.h"
#include "doomdef.h"
#include "doomstat.h"
#include "g_game.h"
#include "hu_crosshair.h"
#include "i_exit.h"
#include "i_input.h"
#include "i_printf.h"
#include "i_system.h"
#include "i_video.h"
#include "m_argv.h"
#include "m_config.h"
#include "m_fixed.h"
#include "mn_menu.h"
#include "p_mobj.h"
#include "r_draw.h"
#include "r_main.h"
#include "r_plane.h"
#include "r_state.h"
#include "r_voxel.h"
#include "st_stuff.h"
#include "v_video.h"
#include "w_wad.h"
#include "z_zone.h"

#include "i_gamma.h"

#include "latte_api.h"

fixed_t fractionaltic;

boolean dynamic_resolution;
int current_video_height;
static int default_current_video_height;
boolean uncapped;
static boolean default_uncapped;
int custom_fov;
int fps;
boolean resetneeded;
boolean setrefreshneeded;
boolean toggle_fullscreen;
static boolean use_vsync;
boolean correct_aspect_ratio;
static int fpslimit;
static boolean fullscreen;
static boolean vga_porch_flash;
static boolean smooth_scaling;
static int video_display;
static boolean disk_icon;
boolean screenvisible = true;
int gamma2;

typedef enum
{
    RATIO_ORIG,
    RATIO_AUTO,
    RATIO_16_10,
    RATIO_16_9,
    RATIO_21_9,
    RATIO_32_9,
    NUM_RATIOS
} aspect_ratio_mode_t;

static aspect_ratio_mode_t widescreen, default_widescreen;

static int window_width, window_height;
static int default_window_width, default_window_height;
static boolean grabmouse, default_grabmouse;
static boolean mute_unfocused;
static int scalefactor;
static int actualheight;
static int unscaled_actualheight;
static int max_video_width, max_video_height;
static int max_width, max_height;
static int max_height_adjusted;

static int latte_display_w = 1920, latte_display_h = 1080;
static int latte_frame_serial_v;
static unsigned char latte_palette_v[768];
boolean latte_render_view = true;

void latte_set_display(int width, int height)
{
    if (width >= SCREENWIDTH && height >= SCREENHEIGHT)
    {
        latte_display_w = width;
        latte_display_h = height;
    }
}

void latte_set_render_view(int on)
{
    latte_render_view = on != 0;
}

void latte_set_bare_view(int what)
{
    extern int latte_bare_view;
    latte_bare_view = what & 15;
}

int latte_video_width(void)
{
    return video.width;
}

int latte_video_height(void)
{
    return video.height;
}

const unsigned char *latte_framebuffer(void)
{
    return I_VideoBuffer;
}

int latte_frame_serial(void)
{
    return latte_frame_serial_v;
}

const unsigned char *latte_palette(void)
{
    return latte_palette_v;
}

const unsigned char *latte_base_palette(void)
{
    static unsigned char base[768];
    const byte *const playpal = W_CacheLumpName("PLAYPAL", PU_CACHE);
    const byte *const gamma = gammatable[gamma2];
    for (int i = 0; i < 768; ++i)
    {
        base[i] = gamma[playpal[i]];
    }
    return base;
}

void latte_post_frame(long long host_us)
{
    static uint64_t frametime_start, last_time;
    static int frame_counter;
    if (frametime_start)
    {
        frame_counter++;
        const uint64_t time = frametime_start - last_time;
        uint64_t period = 1000000;
        if (time >= period)
        {
            uint64_t n = (uint64_t)frame_counter * 1000000;
            __atomic_store_n(&fps, (int)(n / time), __ATOMIC_RELAXED);
            frame_counter = 0;
            last_time = frametime_start;
        }
    }
    frametime_start = (uint64_t)host_us;
}

#define LATTE_FUZZ_RUNS 8192
static int latte_fuzz_runs_v[LATTE_FUZZ_RUNS * 3];
static int latte_fuzz_runs_n;

int latte_fuzz_style;

static void LatteFuzzRun(void)
{
    int style = latte_fuzz_style;
    const int block = MAX(video.yscale >> FRACBITS, 1);
    int yl = dc_yl, yh = dc_yh;
    if (style <= 1 && dc_x % block)
    {
        return;
    }
    if (style != 2 && yl == 0)
    {
        yl = 1;
    }
    if (yh < yl || latte_fuzz_runs_n >= LATTE_FUZZ_RUNS)
    {
        return;
    }
    int *r = latte_fuzz_runs_v + latte_fuzz_runs_n++ * 3;
    r[0] = viewwindowx + dc_x;
    r[1] = viewwindowy + yl;
    r[2] = viewwindowy + yh;
}

extern void latte_wipe_frame_begin(void);

void latte_frame_begin(void)
{
    latte_fuzz_runs_n = 0;
    latte_wipe_frame_begin();
}

static void LatteLockCrosshair(void)
{
    extern fixed_t latte_view_pitch;
    const mobj_t *t = crosshair_target;
    if (!STRICTMODE(hud_crosshair_lockon) || !t)
    {
        return;
    }
    const boolean lerp = uncapped && t->interp == true && leveltime > oldleveltime;
    const double x = ((lerp ? LerpFixed(t->oldx, t->x) : t->x) - viewx) / 65536.0;
    const double y = ((lerp ? LerpFixed(t->oldy, t->y) : t->y) - viewy) / 65536.0;
    const double z = ((lerp ? LerpFixed(t->oldz, t->z) : t->z) + t->actualheight / 2 - viewz) / 65536.0;
    double pitch = latte_view_pitch * (M_PI / 2147483648.0);
    const double stretch = correct_aspect_ratio ? 1.2 : 1.0, tilt = atan(stretch * tan(pitch));
    const double a = viewangle * (M_PI / 2147483648.0), ahead = x * cos(a) + y * sin(a), right = x * sin(a) - y * cos(a);
    const double depth = cos(tilt) * ahead + stretch * sin(tilt) * z, focal = projection / 65536.0;
    if (depth < 1)
    {
        return;
    }
    const double px = viewwidth / 2.0 + focal * right / depth;
    const double py = viewheight / 2.0 - focal * (stretch * cos(tilt) * z - sin(tilt) * ahead) / (stretch * depth);
    HU_UpdateCrosshairLock((int)floor(CLAMP(px, 0, viewwidth - 1)), (int)floor(CLAMP(py, 0, viewheight - 1)));
}

void latte_draw_weapon(void)
{
    extern void R_DrawPlayerSprites(void);
    LatteLockCrosshair();
    void (*keep)(void) = R_DrawFuzzColumn;
    R_DrawFuzzColumn = LatteFuzzRun;
    R_DrawPlayerSprites();
    R_DrawFuzzColumn = keep;
}

int latte_fuzz_runs(int *out, int cap)
{
    if (out && cap > 0)
    {
        const int n = MIN(latte_fuzz_runs_n * 3, cap);
        memcpy(out, latte_fuzz_runs_v, (size_t)n * sizeof(int));
    }
    return latte_fuzz_runs_n;
}

int latte_view_rect(int what)
{
    switch (what)
    {
        case 0: return viewwindowx;
        case 1: return viewwindowy;
        case 2: return viewwidth;
        case 3: return viewheight;
        default: return 0;
    }
}

void *I_GetSDLWindow(void)
{
    return NULL;
}

void *I_GetSDLRenderer(void)
{
    return NULL;
}

int latte_renderer = 1;
int latte_demo_recording = 1;
boolean latte_sprites_face_eye = false;
boolean latte_extras = true;
int latte_lighting = 1;
int latte_ambient_occlusion = 2;
int latte_bloom = 2;
int latte_dynamic_lights = 1;
int latte_light_level = 10;
int latte_light_reach = 3;
int latte_light_reach_custom = 30;
static boolean latte_light_reach_extreme;
static const int light_reaches[] = {7, 10, 15, 20, 30};
boolean latte_light_shadows = false;
boolean latte_sky_fade = true;
int latte_sprite_clipping = 1;

int latte_hardware_get(int what)
{
    return what == LATTE_RENDERER ? latte_renderer : what == LATTE_SPRITES_FACE_EYE ? latte_sprites_face_eye
        : what == LATTE_EXTRAS ? latte_extras : what == LATTE_LIGHTING ? latte_lighting
        : what == LATTE_AMBIENT_OCCLUSION ? latte_ambient_occlusion : what == LATTE_BLOOM ? latte_bloom
        : what == LATTE_DYNAMIC_LIGHTS ? latte_light_level : what == LATTE_SKY_FADE ? latte_sky_fade
        : what == LATTE_LIGHT_REACH ? (latte_light_reach == 5 ? latte_light_reach_custom : light_reaches[latte_light_reach])
        : what == LATTE_SPRITE_CLIPPING ? latte_sprite_clipping : what == LATTE_LIGHT_SHADOWS ? latte_light_shadows : 0;
}

void latte_set_renderer(int hardware)
{
    latte_renderer = hardware != 0;
}

int latte_tab_gap(int width)
{
    int gap = width > SCREENWIDTH ? 6 : 8;
    return gap;
}

int latte_cursor_wish;

void I_ShowMouseCursor(boolean toggle)
{
    latte_cursor_wish = toggle;
}

extern void latte_reset_mouse(void);

void I_ResetRelativeMouseState(void)
{
    latte_reset_mouse();
}

boolean latte_mute_unfocused(void)
{
    return mute_unfocused;
}

void I_UpdatePriority(boolean active)
{
    (void)active;
}

static int host_video_post;
static int video_wish;

void latte_set_host_video(int full, int vsync)
{
    __atomic_store_n(&host_video_post, 1 | (full != 0) << 1 | (vsync != 0) << 2, __ATOMIC_RELEASE);
}

void latte_video_take_host(void)
{
    const int p = __atomic_exchange_n(&host_video_post, 0, __ATOMIC_ACQ_REL);
    if (p)
    {
        fullscreen = (p >> 1) & 1;
        use_vsync = (p >> 2) & 1;
    }
}

void latte_video_after(void)
{
    if (toggle_fullscreen)
    {
        toggle_fullscreen = false;
        video_wish++;
    }
}

int latte_video_state(void)
{
    return (uncapped ? 1 : 0) | (use_vsync ? 2 : 0) | (fullscreen ? 4 : 0) | (smooth_scaling ? 8 : 0)
           | (dynamic_resolution ? 16 : 0) | (fpslimit & 0x3FF) << 5 | (video_wish & 0xFFFF) << 15;
}

void I_ToggleVsync(void)
{
    video_wish++;
}

void I_InitWindowIcon(void) {}

#define DRS_FRAME_HISTORY 60

typedef struct
{
    double history[DRS_FRAME_HISTORY];
    int history_index;
    int history_frames;
    int cooldown_counter;
    int cooldown_frames;
} drs_t;

static drs_t drs;
static float targetrefresh = 60.0f;
static boolean drs_skip_frame;
static uint64_t frame_work_start, frametime_withoutpresent;
static uint64_t host_work;
static int host_work_serial, host_work_seen;
static int host_refresh, host_refresh_wish;

void latte_post_frame_time(long long work_us, int rows)
{
    if (work_us <= 0 || rows <= 0)
    {
        return;
    }
    __atomic_store_n(&host_work, (uint64_t)rows << 40 | ((uint64_t)work_us & ((1ull << 40) - 1)), __ATOMIC_RELAXED);
    __atomic_add_fetch(&host_work_serial, 1, __ATOMIC_RELEASE);
}

void latte_set_refresh(int hz)
{
    __atomic_store_n(&host_refresh_wish, MAX(hz, 0), __ATOMIC_RELAXED);
}

void latte_frame_work_begin(void)
{
    frame_work_start = SDL_GetTicksNS() / 1000;
}

void I_ResetDRS(void)
{
    memset(drs.history, 0, sizeof(drs.history));
    drs.history_index = 0;
    drs.history_frames = MIN(DRS_FRAME_HISTORY, (int)(targetrefresh / 2.0f));
    drs.cooldown_counter = 0;
    drs.cooldown_frames = drs.history_frames;
    drs_skip_frame = true;
}

static void ResetResolution(int height);

void I_DynamicResolution(void)
{
    uint64_t frametime = frametime_withoutpresent;
    boolean host_frame = !latte_render_view;
    if (host_frame)
    {
        frametime = 0;
        const int serial = __atomic_load_n(&host_work_serial, __ATOMIC_ACQUIRE);
        if (serial != host_work_seen)
        {
            host_work_seen = serial;
            const uint64_t w = __atomic_load_n(&host_work, __ATOMIC_RELAXED);
            if ((int)(w >> 40) == video.height)
            {
                frametime = w & ((1ull << 40) - 1);
            }
        }
    }

    if (!dynamic_resolution || current_video_height <= DRS_MIN_HEIGHT
        || frametime == 0 || menuactive || drs.history_frames <= 0)
    {
        return;
    }

    if (drs_skip_frame)
    {
        frame_work_start = frametime_withoutpresent = 0;
        drs_skip_frame = false;
        return;
    }

    if (drs.cooldown_counter > 0)
    {
        --drs.cooldown_counter;
        return;
    }

    double target = (1.0 / targetrefresh) - 0.00125;
    double actual = frametime / 1000000.0;

    drs.history[drs.history_index] = actual;
    drs.history_index = (drs.history_index + 1) % drs.history_frames;
    double total = 0;
    for (int i = 0; i < drs.history_frames; ++i)
    {
        total += drs.history[i];
    }
    const double avg_frame_time = total / drs.history_frames;
    const double performance_ratio = avg_frame_time / target;

    static boolean needs_upscale;

    #define DRS_STEP         (SCREENHEIGHT / 2)
    #define DRS_DOWNSCALE_T1 1.08
    #define DRS_DOWNSCALE_T2 1.2
    #define DRS_DOWNSCALE_T3 1.5
    #define DRS_UPSCALE_T1   0.6
    #define DRS_UPSCALE_T2   0.4

    int oldheight = video.height;
    int newheight = 0;
    int step_multipler = 1;

    if (performance_ratio > DRS_DOWNSCALE_T1)
    {
        if (performance_ratio > DRS_DOWNSCALE_T3)
        {
            step_multipler = 3;
        }
        else if (performance_ratio > DRS_DOWNSCALE_T2)
        {
            step_multipler = 2;
        }

        newheight = MAX(DRS_MIN_HEIGHT, oldheight - DRS_STEP * step_multipler);
    }
    else if (performance_ratio < DRS_UPSCALE_T1 && needs_upscale)
    {
        if (performance_ratio < DRS_UPSCALE_T2)
        {
            step_multipler = 2;
        }

        newheight =
            MIN(current_video_height, oldheight + DRS_STEP * step_multipler);
    }
    else
    {
        return;
    }

    if (newheight < current_video_height)
    {
        int mul = (newheight + (DRS_STEP - 1)) / DRS_STEP;
        newheight = mul * DRS_STEP;
    }

    if (newheight == oldheight)
    {
        return;
    }

    needs_upscale = newheight < current_video_height;

    drs.cooldown_counter = drs.cooldown_frames;

    if (newheight < oldheight)
    {
        VX_DecreaseMaxDist(step_multipler);
    }
    else
    {
        VX_IncreaseMaxDist(step_multipler);
    }

    ResetResolution(newheight);
}

extern void latte_drain_events(void);
extern void latte_update_mouse_menu(void);
extern void latte_drop_mouse_state(void);

void I_StartTic(void)
{
    I_DelayEvent();
    if (menuactive)
    {
        latte_update_mouse_menu();
    }
    else
    {
        latte_drop_mouse_state();
    }
    latte_drain_events();
    if (!menuactive)
    {
        I_ReadMouse();
    }
}

void I_StartDisplay(void)
{
    I_ReadMouse();
}

void I_StartFrame(void) {}

extern void latte_wipe_finish_update(void);
static void ResetTargetRefresh(void);

void I_FinishUpdate(void)
{
    if (noblit)
    {
        return;
    }
    latte_frame_serial_v++;
    if (frame_work_start)
    {
        frametime_withoutpresent = SDL_GetTicksNS() / 1000 - frame_work_start;
        frame_work_start = 0;
    }
    const int hz = __atomic_load_n(&host_refresh_wish, __ATOMIC_RELAXED);
    if (hz != host_refresh)
    {
        host_refresh = hz;
        setrefreshneeded = true;
    }
    latte_wipe_finish_update();
    if (setrefreshneeded)
    {
        setrefreshneeded = false;
        ResetTargetRefresh();
    }
}

void I_BeginRead(unsigned int bytes)
{
    (void)bytes;
}

void I_EndRead(void) {}

void I_SetPalette(byte *playpal)
{
    const byte *const gamma = gammatable[gamma2];

    if (noblit)
    {
        return;
    }
    for (int i = 0; i < 768; ++i)
    {
        latte_palette_v[i] = gamma[playpal[i]];
    }
}

// Taken from Chocolate Doom chocolate-doom/src/i_video.c:L841-867
byte I_GetNearestColor(byte *palette, int r, int g, int b)
{
    byte best;
    int best_diff, diff;
    int i, dr, dg, db;

    best = 0;
    best_diff = INT_MAX;

    for (i = 0; i < 256; ++i)
    {
        dr = r - *palette++;
        dg = g - *palette++;
        db = b - *palette++;

        diff = dr * dr + dg * dg + db * db;

        if (diff < best_diff)
        {
            if (!diff)
            {
                return i;
            }
            best = i;
            best_diff = diff;
        }
    }
    return best;
}

boolean I_WritePNGfile(char *filename)
{
    (void)filename;
    return false;
}

typedef struct
{
    int w, h;
} aspect_ratio_t;

static aspect_ratio_t CurrentAspectRatio(void)
{
    int w, h;

    switch (widescreen)
    {
        case RATIO_ORIG:
            w = SCREENWIDTH;
            h = unscaled_actualheight;
            break;
        case RATIO_AUTO:
            w = max_width;
            h = max_height;
            break;
        case RATIO_16_10:
            w = 16;
            h = 10;
            break;
        case RATIO_16_9:
            w = 16;
            h = 9;
            break;
        case RATIO_21_9:
            w = 21;
            h = 9;
            break;
        case RATIO_32_9:
            w = 32;
            h = 9;
            break;
        default:
            w = 16;
            h = 9;
            break;
    }

    if (w > ASPECT_RATIO_MAX * h)
    {
        return (aspect_ratio_t){.w = 36, .h = 10};
    }
    else if (w < ASPECT_RATIO_MIN * h)
    {
        return (aspect_ratio_t){.w = 4, .h = 3};
    }
    return (aspect_ratio_t){.w = w, .h = h};
}

static void ResetResolution(int height)
{
    const aspect_ratio_t aspect_ratio = CurrentAspectRatio();

    actualheight = correct_aspect_ratio ? (6 * height / 5) : height;
    video.height = height;

    video.unscaledw = unscaled_actualheight * aspect_ratio.w / aspect_ratio.h;
    video.width = actualheight * aspect_ratio.w / aspect_ratio.h;
    video.width &= (int)~1;

    video.deltaw = (video.unscaledw - NONWIDEWIDTH) / 2;

    Z_FreeTag(PU_VALLOC);

    V_Init();
    R_InitVisplanesRes();
    R_SetFuzzColumnMode();
    setsizeneeded = true;

    AM_ResetScreenSize();

    I_Printf(VB_DEBUG, "ResetResolution: %dx%d (%s)", video.width, video.height,
             widescreen_strings[widescreen]);

    drs_skip_frame = true;
}

resolution_scaling_t I_GetResolutionScaling(void)
{
    return (resolution_scaling_t){.max = max_height_adjusted, .step = 50};
}

static int GetCurrentVideoHeight(void)
{
    if (scalefactor > 0)
    {
        current_video_height = scalefactor * SCREENHEIGHT;
    }

    current_video_height =
        CLAMP(current_video_height, SCREENHEIGHT, max_height_adjusted);

    return current_video_height;
}

static void CreateVideoBuffer(void)
{
    free(I_VideoBuffer);

    I_VideoBuffer = calloc(video.width * video.height, sizeof(pixel_t));

    V_RestoreBuffer();

    Z_FreeTag(PU_RENDERER);
    R_InitAnyRes();
    ST_InitRes();
}

void I_UpdateHudAnchoring(void)
{
    int w, h;

    switch (hud_anchoring)
    {
        case HUD_ANCHORING_4_3:
            w = 4;
            h = 3;
            break;
        case HUD_ANCHORING_16_9:
            w = 16;
            h = 9;
            break;
        case HUD_ANCHORING_21_9:
            w = 21;
            h = 9;
            break;
        default:
            w = video.unscaledw;
            h = unscaled_actualheight;
            break;
    }

    st_wide_shift = (unscaled_actualheight * w / h - NONWIDEWIDTH) / 2;
    st_wide_shift = CLAMP(st_wide_shift, 0, video.deltaw);

    if (st_wide_shift > 0.9f * video.deltaw)
    {
        st_wide_shift = video.deltaw;
    }

    MN_UpdateHudAnchoringItem();
}

void I_ResetScreen(void)
{
    resetneeded = false;
    widescreen = default_widescreen;

    ResetResolution(GetCurrentVideoHeight());
    I_UpdateHudAnchoring();
    CreateVideoBuffer();
}

static int video_started;

static void UpdateUncapped(void)
{
    uncapped = default_uncapped;

    if (M_CheckParm("-uncapped"))
    {
        uncapped = true;
    }
    else if (M_CheckParm("-nouncapped"))
    {
        uncapped = false;
    }
    if (!video_started)
    {
        // capped, TryRunTics would wait on a clock that has not started
        uncapped = true;
    }
}

void latte_video_started(void)
{
    video_started = 1;
    ResetTargetRefresh();
}

static void ResetTargetRefresh(void)
{
    UpdateUncapped();

    if (fpslimit < TICRATE)
    {
        fpslimit = 0;
    }

    if (uncapped)
    {
        if (fpslimit >= TICRATE)
        {
            targetrefresh = fpslimit;
        }
        else if (host_refresh)
        {
            targetrefresh = host_refresh;
        }
        else
        {
            targetrefresh = 60.0f;
        }
    }
    else
    {
        targetrefresh = (float)TICRATE * realtic_clock_rate / 100.0f;
    }

    MN_UpdateFpsLimitItem();
    I_ResetDRS();
}

static void I_InitVideoParms(void)
{
    int p, tmp_scalefactor = 0;

    if (max_video_width && max_video_height)
    {
        if (correct_aspect_ratio && max_video_height < ACTUALHEIGHT)
        {
            I_Error("The vertical resolution is too low, turn off the aspect "
                    "ratio correction.");
        }
        if (max_video_width < ASPECT_RATIO_MIN * max_video_height)
        {
            I_Printf(VB_ERROR, "Aspect ratio not supported, set other resolution");
            max_video_width = latte_display_w;
            max_video_height = latte_display_h;
        }
        max_width = max_video_width;
        max_height = max_video_height;
    }
    else
    {
        max_width = latte_display_w;
        max_height = latte_display_h;
    }

    if (correct_aspect_ratio)
    {
        max_height_adjusted = 5 * max_height / 6;
        unscaled_actualheight = ACTUALHEIGHT;
    }
    else
    {
        max_height_adjusted = max_height;
        unscaled_actualheight = SCREENHEIGHT;
    }

    // V_Init's lookups and patch drawing need SCREENHEIGHT rows
    if (max_height_adjusted < SCREENHEIGHT)
    {
        max_height_adjusted = SCREENHEIGHT;
    }

    current_video_height = default_current_video_height;
    window_width = default_window_width;
    window_height = default_window_height;
    widescreen = default_widescreen;
    grabmouse = default_grabmouse;

    UpdateUncapped();
    MN_UpdateFpsLimitItem();

    if ((p = M_CheckParm("-1")))
    {
        tmp_scalefactor = 1;
    }
    else if ((p = M_CheckParm("-2")))
    {
        tmp_scalefactor = 2;
    }
    else if ((p = M_CheckParm("-3")))
    {
        tmp_scalefactor = 3;
    }

    // -skipsec can take a negative number as a parameter
    if (p && strcasecmp("-skipsec", myargv[p - 1]))
    {
        scalefactor = tmp_scalefactor;
        GetCurrentVideoHeight();
        MN_DisableResolutionScaleItem();
    }

    latte_video_take_host();

    MN_UpdateFpsLimitItem();
    MN_UpdateDynamicResolutionItem();
}

void I_ShutdownGraphics(void)
{
    if (scalefactor == 0)
    {
        default_window_width = window_width;
        default_window_height = window_height;
        default_current_video_height = current_video_height;
    }
}

static void ReadOldLights(void)
{
    if (latte_dynamic_lights != 1 && latte_light_level == 10 && latte_light_reach == 3)
    {
        latte_light_level = latte_dynamic_lights ? 20 : 0;
        latte_light_reach = latte_dynamic_lights ? 2 : 3;
    }
    latte_dynamic_lights = 1;
    if (!latte_light_reach_extreme && latte_light_reach == 4)
    {
        latte_light_reach = 5;
    }
    latte_light_reach_extreme = true;
}

void I_InitGraphics(void)
{
    I_AtExit(I_ShutdownGraphics, true);
    ReadOldLights();

    I_InitVideoParms();
    ResetResolution(GetCurrentVideoHeight());
    I_UpdateHudAnchoring();
    CreateVideoBuffer();

    I_SetPalette(W_CacheLumpName("PLAYPAL", PU_CACHE));
}

void I_QuitVideo(void) {}

void I_BindVideoVariables(void)
{
    M_BindNum("current_video_height", &default_current_video_height,
              &current_video_height, 600, 200, UL, ss_none, wad_no,
              "Vertical resolution");
    BIND_BOOL_GENERAL(dynamic_resolution, true, "Dynamic resolution");
    BIND_BOOL(correct_aspect_ratio, true, "Aspect ratio correction");
    BIND_BOOL(fullscreen, true, "Fullscreen");
    BIND_BOOL_GENERAL(use_vsync, true,
        "Vertical sync to prevent display tearing");
    M_BindBool("uncapped", &default_uncapped, &uncapped, true, ss_gen, wad_no,
        "Uncapped rendering frame rate");
    BIND_NUM_GENERAL(fpslimit, 0, 0, 500,
        "Framerate limit in frames per second (< 35 = Disable)");
    M_BindNum("widescreen", &default_widescreen, &widescreen, RATIO_AUTO, 0,
              NUM_RATIOS - 1, ss_gen, wad_no,
              "Widescreen (0 = Off; 1 = Auto; 2 = 16:10; 3 = 16:9; 4 = 21:9; 5 = 32:9)");
    M_BindNum("fov", &custom_fov, NULL, FOV_DEFAULT, FOV_MIN, FOV_MAX, ss_gen,
              wad_no, "Field of view in degrees");
    BIND_NUM_GENERAL(gamma2, 9, 0, 17, "Custom gamma level (0 = -4; 9 = 0; 17 = 4)");
    BIND_BOOL_GENERAL(smooth_scaling, true, "Smooth pixel scaling");
    M_BindNum("renderer", &latte_renderer, NULL, 1, 0, 1, ss_gen, wad_no,
              "Renderer (0 = Software, Woof's own; 1 = Hardware, the level in 3D)");
    M_BindNum("demo_recording", &latte_demo_recording, NULL, 1, 0, 1, ss_gen, wad_no,
              "RECORD's mode at first (0 = Compatible, DOOM's demo; 1 = Latte, his aim kept)");
    M_BindBool("sprites_face_eye", &latte_sprites_face_eye, NULL, false, ss_gen, wad_no,
               "Things lean back to face the eye as the view looks up or down");
    M_BindBool("hardware_extras", &latte_extras, NULL, true, ss_gen, wad_no,
               "The hardware renderer's extras (off: Woof's own picture)");
    M_BindNum("lighting", &latte_lighting, NULL, 1, 0, 2, ss_gen, wad_no,
              "Lighting (0 = Banded, Woof's; 1 = Smooth; 2 = Dithered)");
    M_BindNum("ambient_occlusion", &latte_ambient_occlusion, NULL, 2, 0, 2, ss_gen, wad_no,
              "Ambient occlusion (0 = Off; 1 = Low; 2 = High)");
    M_BindNum("dynamic_lights", &latte_dynamic_lights, NULL, 1, 0, 2, ss_none, wad_no,
              "Dynamic lights as they were (0 = Off; 1 = On; 2 = Strong), read once into the two below");
    M_BindNum("dynamic_light_level", &latte_light_level, NULL, 10, 0, 40, ss_gen, wad_no,
              "Dynamic lights' strength in tenths (0 = Off; 10 = 1.0)");
    M_BindNum("light_reach", &latte_light_reach, NULL, 3, 0, 5, ss_gen, wad_no,
              "How far lights reach (0 = Low; 1 = Medium; 2 = High; 3 = Extra; 4 = Extreme; 5 = Custom)");
    M_BindBool("light_reach_extreme", &latte_light_reach_extreme, NULL, false, ss_none, wad_no,
               "light_reach has the numbers above (0 = older: its 4 was Custom, read once)");
    M_BindNum("light_reach_custom", &latte_light_reach_custom, NULL, 30, 5, 80, ss_gen, wad_no,
              "Custom light reach in tenths (5 = 0.5 to 80 = 8.0)");
    M_BindNum("bloom", &latte_bloom, NULL, 2, 0, 2, ss_gen, wad_no,
              "Bloom (0 = Off; 1 = Low; 2 = High)");
    M_BindBool("light_shadows", &latte_light_shadows, NULL, false, ss_gen, wad_no,
               "Experimental: walls, closed doors and Minecraft's blocks cast the dynamic lights' shadows");
    M_BindBool("sky_fade", &latte_sky_fade, NULL, true, ss_gen, wad_no,
               "Looking up or down, the sky fades into its colours past its texture");
    M_BindNum("sprite_clipping", &latte_sprite_clipping, NULL, 1, 0, 1, ss_gen, wad_no,
              "Sprite clipping (0 = Woof's, by the walls' silhouettes; 1 = Smart, by depth, monsters and pickups stand on the floor)");
    BIND_BOOL(vga_porch_flash, false, "Emulate VGA \"porch\" behaviour");
    BIND_BOOL(disk_icon, false, "Flashing icon during disk I/O");
    BIND_NUM(video_display, 0, 0, UL, "Current video display index");
    BIND_NUM(max_video_width, 0, SCREENWIDTH, UL,
        "Maximum horizontal resolution (0 = Native)");
    BIND_NUM(max_video_height, 0, SCREENHEIGHT, UL,
        "Maximum vertical resolution (0 = Native)");
    M_BindNum("window_width", &default_window_width, &window_width, 1065, 0, UL,
        ss_none, wad_no, "Window width");
    M_BindNum("window_height", &default_window_height, &window_height, 600, 0, UL,
        ss_none, wad_no, "Window height");
    M_BindBool("grabmouse", &default_grabmouse, &grabmouse, true, ss_none,
               wad_no, "Grab mouse during play");
    BIND_BOOL_GENERAL(mute_unfocused, true,
                      "Mute audio when the window is not focused");
}
