//
//  Copyright (C) 1999 by
//  id Software, Chi Hoang, Lee Killough, Jim Flynn, Rand Phares, Ty Halderman
//  Copyright (C) 2022 Roman Fomin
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

#include <SDL3/SDL.h>
#include <stdint.h>

#include "doomdef.h"
#include "doomtype.h"
#include "i_timer.h"
#include "m_fixed.h"

#include "latte_api.h"

int time_scale = 100;

static int latte_tics;
static int latte_frac;

void latte_clock_step(void)
{
    latte_tics++;
}

void latte_clock_set_frac(int frac)
{
    latte_frac = CLAMP(frac, 0, FRACUNIT - 1);
}

int latte_wiping;
int latte_wipe_fade;

static int WipeClock(void);

int latte_wipe_time(void)
{
    static int prev, sum;
    const int first = !latte_wiping;
    const int now = WipeClock();
    if (first)
    {
        prev = now - 1;
        sum = latte_wipe_fade = 0;
    }
    else
    {
        const int tics = now - prev;
        prev = now;
        if (tics > 0)
        {
            latte_wipe_fade = 2 * sum;
            sum += tics;
        }
    }
    return now;
}

static int WipeClock(void)
{
    static int last;
    latte_wiping = 1;
    uint64_t ns = SDL_GetTicksNS();
    int now = (int)(ns * TICRATE / 1000000000ull);
    if (now == last)
    {
        SDL_Delay(1);
        ns = SDL_GetTicksNS();
        now = (int)(ns * TICRATE / 1000000000ull);
    }
    last = now;
    latte_frac = (int)(ns * TICRATE % 1000000000ull * FRACUNIT / 1000000000ull);
    return now;
}

int I_GetTimeMS(void)
{
    return latte_tics * 1000 / TICRATE + (latte_frac * 1000 / FRACUNIT) / TICRATE;
}

uint64_t I_GetTimeUS(void)
{
    return (uint64_t)I_GetTimeMS() * 1000ull;
}

int I_GetTime_RealTime(void)
{
    return latte_tics;
}

int (*I_GetTime)(void) = I_GetTime_RealTime;

static int GetFracTime_Virtual(void)
{
    return latte_frac;
}

int (*I_GetFracTime)(void) = GetFracTime_Virtual;

void I_InitTimer(void)
{
    I_GetTime = I_GetTime_RealTime;
    I_GetFracTime = GetFracTime_Virtual;
}

void I_SetTimeScale(int scale)
{
    time_scale = scale;
}

void I_SetFastdemoTimer(boolean on)
{
    (void)on;
}

void I_Sleep(int ms)
{
    SDL_Delay(ms);
}

void I_SleepUS(uint64_t us)
{
    SDL_DelayNS(us * 1000ull);
}

void I_WaitVBL(int count)
{
    I_Sleep(count * 1000 / 70);
}
