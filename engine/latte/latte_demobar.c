#include <SDL3/SDL.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "doomstat.h"
#include "g_game.h"
#include "i_video.h"
#include "m_misc.h"
#include "m_swap.h"
#include "r_defs.h"
#include "s_sound.h"
#include "st_sbardef.h"
#include "st_stuff.h"
#include "st_widgets.h"
#include "v_video.h"
#include "w_wad.h"
#include "z_zone.h"

extern boolean sendjoin;

static char name[64];
static boolean can_join;
static SDL_AtomicInt bar, pending;
static int last_speed = 100;

void latte_demo_name(const char *text, int join)
{
    M_StringCopy(name, text ? text : "", sizeof(name));
    M_StringToUpper(name);
    can_join = join != 0;
}

void latte_demo_bar(int speed)
{
    SDL_SetAtomicInt(&bar, speed);
}

void latte_demo_action(int action)
{
    int old;
    do
    {
        old = SDL_GetAtomicInt(&pending);
    } while (!SDL_CompareAndSwapAtomicInt(&pending, old, old | 1 << action));
}

// on the engine thread before the tic, as Woof's own keys act
void latte_demo_apply(void)
{
    const int got = SDL_SetAtomicInt(&pending, 0);
    if (!got || !demoplayback || !singledemo)
    {
        return;
    }
    if (got & 1 << LATTE_DEMO_STOP)
    {
        G_CheckDemoStatus();
        return;
    }
    if (got & 1 << LATTE_DEMO_PAUSE)
    {
        if (paused ^= 2)
        {
            S_PauseSound();
            S_PauseMusic();
        }
        else
        {
            S_ResumeSound();
            S_ResumeMusic();
        }
    }
    if (got & 1 << LATTE_DEMO_BACK)
    {
        {
            if (playback_skiptics && playback_warp < 0)
            {
                playback_skiptics = 0;
                G_EnableWarp(false);
                S_RestartMusic();
            }
            G_Rewind();
        }
    }
    if (got & 1 << LATTE_DEMO_FORWARD && playback_warp < 0 && !playback_nextlevel && playback_totaltics > 0)
    {
        const int to = MIN((playback_skiptics ? playback_skiptics : playback_tic) + TICRATE, playback_totaltics - 1);
        if (to > playback_tic)
        {
            if (!playback_skiptics)
            {
                G_EnableWarp(true);
            }
            playback_skiptics = to;
        }
    }
    if (got & 1 << LATTE_DEMO_JOIN && can_join && !PLAYBACK_SKIP && !fastdemo)
    {
        sendjoin = true;
    }
}

static int Width(const char *s)
{
    int w = 0;
    for (; *s; s++)
    {
        const int c = M_ToUpper(*s) - HU_FONTSTART;
        w += c < 0 || c >= HU_FONTSIZE || !hu_font[c] ? 4 : SHORT(hu_font[c]->width);
    }
    return w;
}

// x across the whole screen, as V_FillRect takes it; Woof's menu strings stop at 320
static int Text(int x, int y, byte *cr, const char *s)
{
    for (; *s; s++)
    {
        const int c = M_ToUpper(*s) - HU_FONTSTART;
        if (c < 0 || c >= HU_FONTSIZE || !hu_font[c])
        {
            x += 4;
            continue;
        }
        V_DrawPatchTranslated(x - video.deltaw, y, hu_font[c], cr);
        x += SHORT(hu_font[c]->width);
    }
    return x;
}

static void Clock(char *out, size_t size, int tics)
{
    const int s = tics / TICRATE;
    if (s >= 3600)
    {
        M_snprintf(out, size, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }
    else
    {
        M_snprintf(out, size, "%d:%02d", s / 60, s % 60);
    }
}

void latte_demo_bar_draw(void)
{
    const int speed = SDL_GetAtomicInt(&bar);
    if (speed > 0)
    {
        last_speed = speed;
    }
    if (!demoplayback || !singledemo || (speed <= 0 && !(paused & 2)) || !hu_font)
    {
        return;
    }
    extern int latte_bare_view;
    const int w = video.unscaledw, y0 = (st_height && !(latte_bare_view & 8) ? ST_Y : SCREENHEIGHT) - 20;
    byte *const pal = W_CacheLumpName("PLAYPAL", PU_CACHE);
    V_ShadeRect(0, y0, w, 18);

    char now[16], total[16], speed_text[16], right[64];
    Clock(now, sizeof(now), playback_tic);
    Clock(total, sizeof(total), playback_totaltics);
    if (last_speed % 100 == 0)
    {
        M_snprintf(speed_text, sizeof(speed_text), "%dX", last_speed / 100);
    }
    else if (last_speed % 10 == 0)
    {
        M_snprintf(speed_text, sizeof(speed_text), "%d.%dX", last_speed / 100, last_speed % 100 / 10);
    }
    else
    {
        M_snprintf(speed_text, sizeof(speed_text), "%d.%02dX", last_speed / 100, last_speed % 100);
    }
    M_snprintf(right, sizeof(right), "%s  %s / %s  %s", MapName(gameepisode, gamemap), now, total, speed_text);
    Text(6, y0 + 3, cr_gold, name);
    Text(w - 6 - Width(right), y0 + 3, cr_white, right);

    V_FillRect(6, y0 + 13, w - 12, 2, I_GetNearestColor(pal, 60, 60, 60));
    if (playback_totaltics > 0)
    {
        V_FillRect(6, y0 + 13, (w - 12) * MIN(playback_tic, playback_totaltics) / playback_totaltics, 2,
                   I_GetNearestColor(pal, 230, 30, 30));
    }

    V_ShadeRect(w - 42, 4, 38, 12);
    Text(w - 42 + (38 - Width("DEMO")) / 2, 7, cr_white, "DEMO");
}
