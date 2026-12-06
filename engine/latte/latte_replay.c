#include <SDL3/SDL.h>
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
#define STEVE_SECTION 1 // head byte 5: Steve's records follow the aims
#define EXACT 2         // head byte 5: entry i is the demo's tic i
#define SUMS 4          // head byte 5: a world sum per tic follows Steve's records
#define REC_HEAD 8      // tic (4 bytes), kind, 0, int count (2 bytes)
#define RULES 1         // head byte 6; 0: no block map

extern boolean freelook, latte_direct_autoaim;
extern int playback_tic;
extern void latte_host_restate(void), latte_host_guard_reset(void);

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
static int rules_loaded, rules_made = RULES;

static byte *steve;
static size_t steve_len, steve_cap;
static boolean steve_loaded;
static int *tic_at, *drive_at, *boxes_at;
static int steve_tics;
static int now_tic = -1;
static size_t cursor[LATTE_REC_KINDS];
static int last_drive = -1, boxes_made = -1, boxes_put = -1, boxes_applied = -2;
static int blocks_tic = -1;
static boolean carry_taken;
static SDL_SpinLock mc_lock;
static byte *mc_pending;
static size_t mc_len, mc_cap;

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

int latte_replay_recording(void)
{
    return Recording();
}

int latte_rules(void)
{
    if (loaded && (demoplayback || demorecording))
    {
        return rules_loaded;
    }
    return made && demorecording ? rules_made : RULES;
}

static boolean Playing(void)
{
    return loaded && demoplayback;
}

boolean latte_replay_steve_playing(void)
{
    return steve_loaded && Playing();
}

boolean latte_replay_steve(void)
{
    return Recording() || latte_replay_steve_playing();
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

static void SteveWant(size_t n)
{
    if (steve_len + n > steve_cap)
    {
        steve_cap = MAX(steve_len + n, steve_cap * 2 + 65536);
        steve = realloc(steve, steve_cap);
    }
}

static unsigned kinds_seen;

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

static void ForgetSteve(void)
{
    kinds_seen = 0;
    steve_len = 0;
    steve_loaded = false;
    steve_tics = 0;
    free(tic_at);
    free(drive_at);
    free(boxes_at);
    tic_at = drive_at = boxes_at = NULL;
    last_drive = boxes_made = boxes_put = -1;
    boxes_applied = -2;
    blocks_tic = -1;
    carry_taken = false;
}

static boolean IndexSteve(void)
{
    int last = -1;
    for (size_t at = 0; at < steve_len;)
    {
        if (steve_len - at < REC_HEAD)
        {
            return false;
        }
        const int tic = Int(steve + at), n = steve[at + 6] | steve[at + 7] << 8;
        const size_t size = REC_HEAD + (size_t)n * (steve[at + 4] == LATTE_REC_MC ? 1 : 4);
        if (tic < last || tic < 0 || tic > 35 * 60 * 60 * 24 || size > steve_len - at)
        {
            return false;
        }
        last = tic;
        kinds_seen |= 1u << (steve[at + 4] & 31);
        at += size;
    }
    steve_tics = last + 1;
    tic_at = malloc(sizeof(int) * (steve_tics + 1));
    drive_at = malloc(sizeof(int) * (steve_tics + 1));
    boxes_at = malloc(sizeof(int) * (steve_tics + 1));
    int tic = 0, drive = 0, boxes = -1;
    for (size_t at = 0; at <= steve_len;)
    {
        const int t = at < steve_len ? Int(steve + at) : steve_tics;
        for (; tic <= t && tic <= steve_tics; tic++)
        {
            tic_at[tic] = (int)at;
            drive_at[tic] = drive;
            boxes_at[tic] = boxes;
        }
        if (at == steve_len)
        {
            break;
        }
        const int kind = steve[at + 4], n = steve[at + 6] | steve[at + 7] << 8;
        if (kind == LATTE_REC_DRIVE && n == 1)
        {
            drive = Int(steve + at + REC_HEAD) != 0;
            drive_at[t] = drive;
        }
        else if (kind == LATTE_REC_BOXES)
        {
            boxes = (int)at;
            boxes_at[t] = boxes;
        }
        at += REC_HEAD + (size_t)n * (kind == LATTE_REC_MC ? 1 : 4);
    }
    return true;
}

void latte_replay_load(const unsigned char *lump, int size)
{
    loaded = taken = false;
    count = sum_n = checked = 0;
    lost = -1;
    ForgetSteve();
    latte_host_guard_reset();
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
    rules_loaded = lump[6];
    const long long at = HEAD + (long long)n * ENTRY;
    if ((lump[5] & STEVE_SECTION) && at + 4 <= size)
    {
        const int len = Int(lump + at);
        if (len >= 0 && at + 4 + len <= size)
        {
            SteveWant(len);
            memcpy(steve, lump + at + 4, len);
            steve_len = len;
            steve_loaded = IndexSteve();
            if (!steve_loaded)
            {
                ForgetSteve();
            }
            const long long sums_at = at + 4 + len;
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
    }
}

// from g_game.c G_BeginRecording
void latte_replay_begun(void)
{
    loaded = taken = made = false;
    base = -1;
    written = early = count = sum_n = 0;
    now_tic = -1;
    ForgetSteve();
    latte_host_restate();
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

void latte_replay_put(int kind, const int *v, int n)
{
    if (!Recording() || now_tic < 0 || n < 0 || n > 0xffff)
    {
        return;
    }
    SteveWant(REC_HEAD + (size_t)n * 4);
    byte *p = steve + steve_len;
    Put32(p, now_tic);
    p[4] = (byte)kind;
    p[5] = 0;
    p[6] = n & 0xff;
    p[7] = n >> 8 & 0xff;
    for (int i = 0; i < n; i++)
    {
        Put32(p + REC_HEAD + i * 4, v[i]);
    }
    steve_len += REC_HEAD + (size_t)n * 4;
}

boolean latte_replay_has(int kind)
{
    return latte_replay_steve_playing() && kind > 0 && kind < 32 && (kinds_seen >> kind & 1);
}

// the tic's next record of kind: its int count, -1 when none
int latte_replay_get(int kind, int *v, int most)
{
    if (!latte_replay_steve_playing() || now_tic < 0 || now_tic >= steve_tics || kind <= 0 || kind >= LATTE_REC_KINDS)
    {
        return -1;
    }
    size_t at = cursor[kind];
    const size_t end = tic_at[now_tic + 1];
    while (at < end)
    {
        const int k = steve[at + 4], n = steve[at + 6] | steve[at + 7] << 8;
        const size_t size = REC_HEAD + (size_t)n * (k == LATTE_REC_MC ? 1 : 4);
        if (k == kind)
        {
            for (int i = 0; i < n && i < most; i++)
            {
                v[i] = Int(steve + at + REC_HEAD + i * 4);
            }
            cursor[kind] = at + size;
            return n;
        }
        at += size;
    }
    cursor[kind] = end;
    return -1;
}

int latte_replay_drive(void)
{
    return now_tic >= 0 && now_tic < steve_tics && drive_at[now_tic];
}

// any thread; stored with the next tic
void latte_replay_mc(const unsigned char *data, int len)
{
    if (!data || len <= 0)
    {
        return;
    }
    SDL_LockSpinlock(&mc_lock);
    if (mc_len + len > mc_cap)
    {
        mc_cap = MAX(mc_len + len, mc_cap * 2 + 4096);
        mc_pending = realloc(mc_pending, mc_cap);
    }
    memcpy(mc_pending + mc_len, data, len);
    mc_len += len;
    SDL_UnlockSpinlock(&mc_lock);
}

static void PutBytes(const byte *data, size_t len)
{
    SteveWant(REC_HEAD + len);
    byte *p = steve + steve_len;
    Put32(p, now_tic);
    p[4] = LATTE_REC_MC;
    p[5] = 0;
    p[6] = len & 0xff;
    p[7] = len >> 8 & 0xff;
    memcpy(p + REC_HEAD, data, len);
    steve_len += REC_HEAD + len;
}

void latte_replay_carry_taken(void)
{
    if (Recording())
    {
        carry_taken = true;
    }
}

extern int latte_host_drive_now(void);
extern int latte_host_box_version(void);
extern int latte_host_box_list(int *out);
extern void latte_host_box_replay(const int *boxes, int n);
extern void latte_host_carry_reset(void);
extern void latte_host_boxes_latch(void);
extern void latte_blocks_written(boolean first);
extern void latte_blocks_replay(const int *rec, int ints);
extern void latte_blocks_restart(void);
extern void latte_blocks_quiet(void);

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
    const boolean first = base < 0;
    if (first)
    {
        rules_made = taken ? rules_loaded : RULES;
        base = playback_tic + early;
        count = taken ? MIN(count, base) : 0;
        sum_n = taken ? MIN(sum_n, base) : 0;
        steve_len = taken && steve_loaded && base <= steve_tics ? (size_t)tic_at[base] : 0;
        boxes_put = steve_len ? 0 : -1;
        latte_host_restate();
        steve_loaded = false;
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
    now_tic = i;
    SumWant(i + 1);
    for (; sum_n < i; sum_n++)
    {
        sums[sum_n] = 0;
    }
    sums[i] = WorldSum();
    sum_n = i + 1;
    const int drive = latte_host_drive_now();
    if (drive != last_drive)
    {
        latte_replay_put(LATTE_REC_DRIVE, &drive, 1);
        last_drive = drive;
    }
    const int version = latte_host_box_version();
    if (version != boxes_made)
    {
        static int list[LATTE_BOX_MAX * LATTE_BOX_INTS + 1];
        const int n = latte_host_box_list(list + 1);
        list[0] = n;
        if (n > 0 || boxes_put >= 0)
        {
            latte_replay_put(LATTE_REC_BOXES, list, 1 + n * LATTE_BOX_INTS);
            boxes_put = version;
        }
        boxes_made = version;
    }
    if (carry_taken)
    {
        latte_replay_put(LATTE_REC_CARRY, NULL, 0);
        carry_taken = false;
    }
    latte_blocks_written(first);
    SDL_LockSpinlock(&mc_lock);
    for (size_t at = 0; at < mc_len; at += 65535)
    {
        PutBytes(mc_pending + at, MIN(mc_len - at, (size_t)65535));
    }
    mc_len = 0;
    SDL_UnlockSpinlock(&mc_lock);
}

static void Check(void)
{
    const int i = playback_tic - 1;
    if (i < 0 || i >= sum_n || !sums[i])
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

static void Blocks(void)
{
    static int rec[5 + LATTE_BLOCK_BOXES * LATTE_BOX_INTS];
    const int most = (int)arrlen(rec);
    if (now_tic != blocks_tic + 1
    )
    {
        latte_blocks_restart();
        for (size_t at = 0; at < (size_t)tic_at[now_tic];)
        {
            const int kind = steve[at + 4], n = steve[at + 6] | steve[at + 7] << 8;
            if (kind == LATTE_REC_BLOCK)
            {
                for (int i = 0; i < n && i < most; i++)
                {
                    rec[i] = Int(steve + at + REC_HEAD + i * 4);
                }
                latte_blocks_replay(rec, MIN(n, most));
            }
            at += REC_HEAD + (size_t)n * (kind == LATTE_REC_MC ? 1 : 4);
        }
        latte_blocks_quiet();
    }
    int n;
    while ((n = latte_replay_get(LATTE_REC_BLOCK, rec, most)) >= 0)
    {
        latte_blocks_replay(rec, MIN(n, most));
    }
    blocks_tic = now_tic;
}

void latte_replay_read(void)
{
    if (Playing())
    {
        Check();
    }
    if (!latte_replay_steve_playing())
    {
        return;
    }
    now_tic = playback_tic - 1;
    if (now_tic < 0 || now_tic >= steve_tics)
    {
        now_tic = -1;
        return;
    }
    for (int k = 0; k < LATTE_REC_KINDS; k++)
    {
        cursor[k] = tic_at[now_tic];
    }
    extern int latte_level_epoch;
    static int applied_epoch = -1;
    const int boxes = boxes_at[now_tic];
    if (boxes != boxes_applied || applied_epoch != latte_level_epoch)
    {
        const int n = boxes < 0 ? 0 : Int(steve + boxes + REC_HEAD);
        static int list[LATTE_BOX_MAX * LATTE_BOX_INTS];
        for (int i = 0; i < n * LATTE_BOX_INTS && i < LATTE_BOX_MAX * LATTE_BOX_INTS; i++)
        {
            list[i] = Int(steve + boxes + REC_HEAD + 4 + i * 4);
        }
        latte_host_box_replay(list, MIN(n, LATTE_BOX_MAX));
        boxes_applied = boxes;
        applied_epoch = latte_level_epoch;
    }
    int none;
    if (latte_replay_get(LATTE_REC_CARRY, &none, 0) >= 0)
    {
        latte_host_carry_reset();
    }
    Blocks();
    latte_host_boxes_latch();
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
    byte head[HEAD] = {'L', 'T', 'R', 'P', VERSION, STEVE_SECTION | EXACT | SUMS, (byte)rules_made, 0};
    Put32(head + 8, count);
    mem_fwrite(head, 1, HEAD, stream);
    for (int i = 0; i < count; i++)
    {
        byte entry[ENTRY];
        Put32(entry, aims[i].pitch);
        entry[4] = aims[i].flags;
        mem_fwrite(entry, 1, ENTRY, stream);
    }
    byte len[4];
    Put32(len, (int)steve_len);
    mem_fwrite(len, 1, 4, stream);
    if (steve_len)
    {
        mem_fwrite(steve, 1, steve_len, stream);
    }
    size_t size = HEAD + (size_t)count * ENTRY + 4 + steve_len;
    if (head[5] & SUMS)
    {
        Put32(len, sum_n);
        mem_fwrite(len, 1, 4, stream);
        for (int i = 0; i < sum_n; i++)
        {
            Put32(len, (int)sums[i]);
            mem_fwrite(len, 1, 4, stream);
        }
        size += 4 + (size_t)sum_n * 4;
    }
    return size;
}
