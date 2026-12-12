#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "d_player.h"
#include "doomstat.h"
#include "g_game.h"
#include "i_printf.h"
#include "m_random.h"
#include "memio.h"
#include "p_mobj.h"
#include "p_tick.h"
#include "r_state.h"
#include "tables.h"

#define VERSION 1
#define DIRECT 1
#define AUTO 2
#define HEAD 12
#define ENTRY 5
#define STREAM 1 // head byte 5: a length and that many bytes of records follow the aims; written as 0, read past
#define EXACT 2  // head byte 5: entry i is the demo's tic i
#define SUMS 4   // head byte 5: a world sum per tic follows the records
#define RULES 2  // head byte 6: 0.84 takes it for its rules

extern boolean freelook, latte_direct_autoaim;
extern int playback_tic;

typedef struct
{
    int pitch;
    byte flags;
} aim_t;

static aim_t *aims;
static int count, cap;
static boolean asked, loaded, taken, made;
static int base = -1, written, early;
static int replay_auto;
static unsigned *sums;
static int sum_n, sum_cap;
static int lost = -1, checked;

static void Want(int n)
{
    if (n > cap)
    {
        cap = MAX(n, cap * 2 + 256);
        aims = realloc(aims, cap * sizeof(*aims));
    }
}

static int Flags(void)
{
    return (direct_vertical_aiming ? DIRECT : 0) | (latte_direct_autoaim ? AUTO : 0);
}

static boolean Recording(void)
{
    return demorecording && !demoplayback && (asked || taken);
}

void latte_replay_record(int on)
{
    asked = on != 0;
    P_UpdateDirectVerticalAiming();
}

static boolean Playing(void)
{
    return loaded && demoplayback;
}

// p_user.c PlayerSlope
static fixed_t Slope(int pitch)
{
    return pitch ? -finetangent[(ANG90 - pitch) >> ANGLETOFINESHIFT] : 0;
}

static int Int(const byte *p)
{
    return (int)(p[0] | p[1] << 8 | p[2] << 16 | (unsigned)p[3] << 24);
}

static void Put32(byte *p, int v)
{
    p[0] = v & 0xff;
    p[1] = v >> 8 & 0xff;
    p[2] = v >> 16 & 0xff;
    p[3] = (unsigned)v >> 24 & 0xff;
}

static void SumWant(int n)
{
    if (n > sum_cap)
    {
        sum_cap = MAX(n, sum_cap * 2 + 256);
        sums = realloc(sums, sum_cap * sizeof(*sums));
    }
}

static unsigned Mix(unsigned h, unsigned v)
{
    return (h ^ v) * 16777619u;
}

static unsigned Fold(unsigned h)
{
    return (h ^ h >> 8 ^ h >> 16 ^ h >> 24) & 0xff;
}

enum { SUM_RANDOM, SUM_PLAYER, SUM_THINGS, SUM_LEVEL };

// a byte each: random numbers, player, things, level; never 0 (no sum)
static unsigned WorldSum(void)
{
    unsigned part[4] = {2166136261u, 2166136261u, 2166136261u, 2166136261u};
    part[SUM_RANDOM] = Mix(part[SUM_RANDOM], rng.rndindex);
    for (int i = 0; i < NUMPRCLASS; i++)
    {
        if (i != pr_misc)
        {
            part[SUM_RANDOM] = Mix(part[SUM_RANDOM], (unsigned)rng.seed[i]);
        }
    }
    part[SUM_LEVEL] = Mix(Mix(Mix(part[SUM_LEVEL], gamestate), gameepisode), gamemap);
    if (gamestate == GS_LEVEL)
    {
        const player_t *p = &players[consoleplayer];
        const int own[] = {p->health, p->armorpoints, p->armortype, p->readyweapon, p->pendingweapon, p->playerstate,
                           p->killcount, p->itemcount, p->secretcount};
        for (int i = 0; i < (int)arrlen(own); i++)
        {
            part[SUM_PLAYER] = Mix(part[SUM_PLAYER], own[i]);
        }
        for (int i = 0; i < NUMAMMO; i++)
        {
            part[SUM_PLAYER] = Mix(part[SUM_PLAYER], p->ammo[i]);
        }
        for (int i = 0; i < NUMWEAPONS; i++)
        {
            part[SUM_PLAYER] = Mix(part[SUM_PLAYER], p->weaponowned[i]);
        }
        for (const thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
        {
            if (th->function.p1 == (actionf_p1)P_MobjThinker)
            {
                const mobj_t *mo = (const mobj_t *)th;
                const int v[] = {mo->type, mo->x, mo->y, mo->z, mo->momx, mo->momy, mo->momz, (int)mo->angle, mo->health, mo->tics};
                for (int i = 0; i < (int)arrlen(v); i++)
                {
                    part[SUM_THINGS] = Mix(part[SUM_THINGS], v[i]);
                }
            }
        }
        part[SUM_LEVEL] = Mix(part[SUM_LEVEL], leveltime);
        for (int i = 0; i < numsectors; i++)
        {
            part[SUM_LEVEL] = Mix(Mix(part[SUM_LEVEL], sectors[i].floorheight), sectors[i].ceilingheight);
        }
    }
    const unsigned sum = Fold(part[0]) | Fold(part[1]) << 8 | Fold(part[2]) << 16 | Fold(part[3]) << 24;
    return sum ? sum : 1;
}

void latte_replay_load(const unsigned char *lump, int size)
{
    loaded = taken = false;
    count = sum_n = checked = 0;
    lost = -1;
    if (!lump || size < HEAD || memcmp(lump, "LTRP", 4) || lump[4] != VERSION)
    {
        return;
    }
    const int n = Int(lump + 8);
    if (n < 0 || HEAD + (long long)n * ENTRY > size)
    {
        return;
    }
    Want(n);
    for (int i = 0; i < n; i++)
    {
        const unsigned char *p = lump + HEAD + i * ENTRY;
        aims[i].pitch = Int(p);
        aims[i].flags = p[4];
    }
    count = n;
    loaded = true;
    const long long at = HEAD + (long long)n * ENTRY;
    if (!(lump[5] & STREAM) || at + 4 > size)
    {
        return;
    }
    int len = Int(lump + at);
    const long long sums_at = at + 4 + len;
    if (len < 0 || sums_at > size)
    {
        return;
    }
    const int tics = (lump[5] & SUMS) && sums_at + 4 <= size ? Int(lump + sums_at) : 0;
    if (tics > 0 && sums_at + 4 + (long long)tics * 4 <= size)
    {
        SumWant(tics);
        for (int i = 0; i < tics; i++)
        {
            sums[i] = (unsigned)Int(lump + sums_at + 4 + i * 4);
        }
        sum_n = tics;
    }
}

// from g_game.c G_BeginRecording
void latte_replay_begun(void)
{
    loaded = taken = made = false;
    base = -1;
    written = early = count = sum_n = 0;
}

int latte_replay_lost(void)
{
    return lost + 1;
}

int latte_replay_checked(void)
{
    return checked;
}

// from p_mobj.c P_UpdateDirectVerticalAiming
void latte_replay_aiming(void)
{
    if (Recording() || (loaded && demorecording))
    {
        direct_vertical_aiming = default_direct_vertical_aiming && freelook;
    }
}

void latte_replay_written(void)
{
    if (base < 0 && loaded && demorecording && !demoplayback)
    {
        taken = true;
    }
    if (!Recording())
    {
        early += base < 0 && demorecording && !demoplayback;
        return;
    }
    if (base < 0)
    {
        base = playback_tic + early;
        count = taken ? MIN(count, base) : 0;
        sum_n = taken ? MIN(sum_n, base) : 0;
        loaded = false;
        P_UpdateDirectVerticalAiming();
        Want(base);
        for (; count < base; count++)
        {
            aims[count].pitch = 0;
            aims[count].flags = 0;
        }
    }
    const int i = base + written++;
    Want(i + 1);
    aims[i].pitch = players[consoleplayer].pitch;
    aims[i].flags = Flags();
    count = i + 1;
    made = true;
    SumWant(i + 1);
    for (; sum_n < i; sum_n++)
    {
        sums[sum_n] = 0;
    }
    sums[i] = WorldSum();
    sum_n = i + 1;
}

// from g_game.c G_Ticker, as a demo's tic is read: the world's sum held against the recording's
void latte_replay_read(void)
{
    const int i = playback_tic - 1;
    if (!Playing() || i < 0 || i >= sum_n || !sums[i])
    {
        return;
    }
    checked++;
    const unsigned now = WorldSum(), differ = now ^ sums[i];
    if (differ && lost < 0)
    {
        lost = i;
        I_Printf(VB_WARNING, "latte replay: out of step at tic %d (%d:%02d):%s%s%s%s", i, i / TICRATE / 60, i / TICRATE % 60,
                 differ & 0xff ? " random numbers" : "", differ & 0xff00 ? " player" : "", differ & 0xff0000 ? " things" : "",
                 differ & 0xff000000 ? " level" : "");
    }
}

void latte_replay_pitch(player_t *player)
{
    if (player != &players[consoleplayer])
    {
        return;
    }
    if (Recording() && written > 0)
    {
        aims[base + written - 1].pitch = player->pitch;
        aims[base + written - 1].flags = Flags();
    }
    else if (Playing())
    {
        const int i = playback_tic - 1;
        if (i >= 0 && i < count)
        {
            player->pitch = aims[i].pitch;
            player->slope = Slope(aims[i].pitch);
            direct_vertical_aiming = (aims[i].flags & DIRECT) != 0;
            replay_auto = (aims[i].flags & AUTO) != 0;
        }
    }
}

boolean latte_aim_auto(void)
{
    return Playing() ? replay_auto : latte_direct_autoaim;
}

size_t latte_replay_footer(MEMFILE *stream)
{
    if (!made)
    {
        return 0;
    }
    byte head[HEAD] = {'L', 'T', 'R', 'P', VERSION, STREAM | EXACT | SUMS, RULES, 0};
    Put32(head + 8, count);
    mem_fwrite(head, 1, HEAD, stream);
    for (int i = 0; i < count; i++)
    {
        byte entry[ENTRY];
        Put32(entry, aims[i].pitch);
        entry[4] = aims[i].flags;
        mem_fwrite(entry, 1, ENTRY, stream);
    }
    byte four[4] = {0};
    mem_fwrite(four, 1, 4, stream);
    size_t size = HEAD + (size_t)count * ENTRY + 4;
    if (head[5] & SUMS)
    {
        Put32(four, sum_n);
        mem_fwrite(four, 1, 4, stream);
        for (int i = 0; i < sum_n; i++)
        {
            Put32(four, (int)sums[i]);
            mem_fwrite(four, 1, 4, stream);
        }
        size += 4 + (size_t)sum_n * 4;
    }
    return size;
}
