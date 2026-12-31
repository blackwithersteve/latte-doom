#include <SDL3/SDL.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "d_event.h"
#include "d_player.h"
#include "doomstat.h"
#include "g_game.h"
#include "info.h"
#include "m_fixed.h"
#include "p_map.h"
#include "p_maputl.h"
#include "p_inter.h"
#include "p_mobj.h"
#include "m_bbox.h"
#include "p_setup.h"
#include "p_spec.h"
#include "p_tick.h"
#include "r_defs.h"
#include "r_main.h"
#include "r_state.h"
#include "sounds.h"
#include "tables.h"
#include "w_wad.h"

static SDL_SpinLock post_lock;
// z: the feet; vz: speed down, units a tic; flags: LATTE_SPOT_*
typedef struct { int seq, x, y, z, vz, angle, pitch, flags, gen, epoch; } spot_t;
#define SPOTS 8
#define SPOT_VZ_MOST (64 * FRACUNIT)
static spot_t post_q[SPOTS];
static int post_n;
static volatile int post_pause;
static int post_buttons, post_shield, post_weapon;
static int post_guard[7], post_limits[2];
static volatile int post_drive;

#define MAX_STRIKES 4
static int post_strikes[MAX_STRIKES][5];
static int post_strike_n;
#define MAX_DAMAGES 16
static int post_damages[MAX_DAMAGES][2];
static int post_damage_n;
#define MAX_FELLS 4
static int post_fells[MAX_FELLS];
static int post_fell_n;
#define MAX_MENDS 8
static int post_mends[MAX_MENDS][3];
static int post_mend_n;

typedef struct
{
    int drive, shield;
    spot_t spots[SPOTS];
    int spot_n, guard[7], limits[2];
    int strikes[MAX_STRIKES][5], strike_n, damages[MAX_DAMAGES][2], damage_n, fells[MAX_FELLS], fell_n, mends[MAX_MENDS][3], mend_n;
} inbox_t;

typedef struct
{
    inbox_t in;
    spot_t spots[SPOTS];
    int spot_n, latched_tic, standing, took_seq;
    int ghost, ghost_cheats;
    mobj_t *ghost_mo;
    mobjflag_t ghost_flags;
    int guard[7], vitality, plating;
    // owed to the body by DOOM's momentum; z: kicks up or down
    fixed_t carry_x, carry_y, carry_z;
    int carry_level, teleport_gen, ring_lo, tele_epoch, mark_tic;
    int tele_ring[LATTE_TELE_RING * LATTE_TELE_INTS];
    int res[LATTE_HOST_RESULT_INTS], res_flags;
} steve_t;

#define STEVE_START {.latched_tic = -1, .took_seq = -1, .carry_level = -1, .ring_lo = 1, .tele_epoch = -1, .mark_tic = -1}
static steve_t steves[MAXPLAYERS] = {STEVE_START, STEVE_START, STEVE_START, STEVE_START};
static steve_t *S = &steves[0];

static steve_t *SteveOf(const player_t *player)
{
    return &steves[player - players];
}

static boolean Recording(void)
{
    return demorecording;
}

boolean latte_host_barred(void)
{
    return demoplayback || Recording();
}

void latte_set_host_drive(int on)
{
    post_drive = on != 0;
    if (!post_drive)
    {
        post_pause = 0;
    }
    steve_t *const me = &steves[consoleplayer];
    me->carry_x = me->carry_y = me->carry_z = 0;
    SDL_LockSpinlock(&post_lock);
    post_n = 0;
    post_strike_n = 0;
    post_damage_n = 0;
    post_fell_n = 0;
    post_mend_n = 0;
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_strike(int damage, int range, int angle, int pitch, int eye)
{
    SDL_LockSpinlock(&post_lock);
    if (post_drive && post_strike_n < MAX_STRIKES && damage > 0)
    {
        int *s = post_strikes[post_strike_n++];
        s[0] = damage;
        s[1] = range;
        s[2] = angle;
        s[3] = pitch;
        s[4] = eye;
    }
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_damage(int id, int damage)
{
    SDL_LockSpinlock(&post_lock);
    if (post_drive && post_damage_n < MAX_DAMAGES && id > 0 && damage >= 0)
    {
        post_damages[post_damage_n][0] = id;
        post_damages[post_damage_n][1] = damage;
        post_damage_n++;
    }
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_fell(int id)
{
    SDL_LockSpinlock(&post_lock);
    if (post_drive && post_fell_n < MAX_FELLS && id > 0)
    {
        post_fells[post_fell_n++] = id;
    }
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_mend(int epoch, int kind, int amount)
{
    SDL_LockSpinlock(&post_lock);
    if (post_drive && amount > 0 && kind >= LATTE_MEND_HEAL && kind <= LATTE_MEND_HARM)
    {
        int at = 0;
        while (at < post_mend_n && (post_mends[at][0] != epoch || post_mends[at][1] != kind))
        {
            at++;
        }
        if (at < post_mend_n)
        {
            post_mends[at][2] = kind == LATTE_MEND_OVER ? MAX(post_mends[at][2], amount) : MIN(post_mends[at][2] + amount, 100000);
        }
        else if (post_mend_n < MAX_MENDS)
        {
            post_mends[at][0] = epoch;
            post_mends[at][1] = kind;
            post_mends[at][2] = amount;
            post_mend_n++;
        }
    }
    SDL_UnlockSpinlock(&post_lock);
}

int latte_steve_target(int angle, int pitch, int eye, int range, int *out)
{
    extern mobj_t *latte_ray_target(mobj_t *mo, angle_t angle, int pitch, fixed_t eye, fixed_t range);
    const player_t *pl = &players[consoleplayer];
    if (gamestate != GS_LEVEL || !pl->mo || pl->playerstate != PST_LIVE)
    {
        return 0;
    }
    const mobj_t *t = latte_ray_target(pl->mo, (angle_t)angle, pitch, eye, range);
    if (!t)
    {
        return 0;
    }
    out[0] = t->type;
    out[1] = t->x;
    out[2] = t->y;
    out[3] = t->z;
    out[4] = t->radius;
    out[5] = t->height;
    out[6] = t->health;
    return 1;
}

void latte_post_host_spot(int seq, int x, int y, int z, int vz, int angle, int pitch, int buttons, int gen, int epoch, int flags)
{
    const spot_t s = {seq, x, y, z, CLAMP(vz, -SPOT_VZ_MOST, SPOT_VZ_MOST), angle, pitch, flags & LATTE_SPOT_POSTED, gen, epoch};
    SDL_LockSpinlock(&post_lock);
    if (post_n == SPOTS)
    {
        // the oldest goes: the walk to the next one passes by it
        memmove(post_q, post_q + 1, sizeof(spot_t) * (SPOTS - 1));
        post_n--;
    }
    post_q[post_n++] = s;
    post_buttons = buttons;
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_pause(int paused)
{
    post_pause = paused != 0;
}

void latte_post_host_buttons(int buttons)
{
    SDL_LockSpinlock(&post_lock);
    post_buttons = buttons;
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_shield(int up)
{
    SDL_LockSpinlock(&post_lock);
    post_shield = up;
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_guard(int armor, int toughness, int any, int projectile, int blast, int fire, int resistance)
{
    SDL_LockSpinlock(&post_lock);
    post_guard[0] = MAX(armor, 0);
    post_guard[1] = MAX(toughness, 0);
    post_guard[2] = MAX(any, 0);
    post_guard[3] = MAX(projectile, 0);
    post_guard[4] = MAX(blast, 0);
    post_guard[5] = MAX(fire, 0);
    post_guard[6] = MAX(resistance, 0);
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_limits(int vitality, int plating)
{
    SDL_LockSpinlock(&post_lock);
    post_limits[0] = CLAMP(vitality, 0, 255);
    post_limits[1] = CLAMP(plating, 0, 255);
    SDL_UnlockSpinlock(&post_lock);
}

static boolean Posting(void);
extern int latte_level_epoch;

static unsigned char *PutInts(unsigned char *p, const int *v, int n)
{
    for (int i = 0; i < n; i++, p += 4)
    {
        p[0] = v[i] & 255;
        p[1] = v[i] >> 8 & 255;
        p[2] = v[i] >> 16 & 255;
        p[3] = v[i] >> 24 & 255;
    }
    return p;
}

static unsigned char *PutList(unsigned char *p, const int *v, int count, int each)
{
    *p++ = (unsigned char)count;
    return PutInts(p, v, count * each);
}

// levels are counted per engine; a record names the game's
int latte_level_shift;

#define SPOT_INTS ((int)(sizeof(spot_t) / sizeof(int)))
enum { REC_DRIVE = 1, REC_SHIELD = 2, REC_GUARD = 4, REC_WENT = 8 };
int latte_run_word(void);
void latte_run_went(int player, int word);

int latte_host_record(unsigned char *out, int cap)
{
    static int told[9];
    static boolean telling;
    const boolean on = Posting() && cap >= LATTE_HOST_RECORD_MAX;
    unsigned char *p = out;
    SDL_LockSpinlock(&post_lock);
    if (on)
    {
        int now[9];
        memcpy(now, post_guard, sizeof(post_guard));
        memcpy(now + 7, post_limits, sizeof(post_limits));
        const boolean guard = !telling || memcmp(now, told, sizeof(now));
        const int word = latte_run_word();
        *p++ = REC_DRIVE | (post_shield ? REC_SHIELD : 0) | (guard ? REC_GUARD : 0) | (word ? REC_WENT : 0);
        if (guard)
        {
            p = PutInts(p, now, 9);
            memcpy(told, now, sizeof(now));
        }
        if (word)
        {
            p = PutInts(p, &word, 1);
        }
        for (int i = 0; i < post_n; i++)
        {
            post_q[i].epoch += latte_level_shift;
        }
        for (int i = 0; i < post_mend_n; i++)
        {
            post_mends[i][0] += latte_level_shift;
        }
        p = PutList(p, (const int *)post_q, post_n, SPOT_INTS);
        p = PutList(p, post_strikes[0], post_strike_n, 5);
        p = PutList(p, post_damages[0], post_damage_n, 2);
        p = PutList(p, post_fells, post_fell_n, 1);
        p = PutList(p, post_mends[0], post_mend_n, 3);
        post_n = post_strike_n = post_damage_n = post_fell_n = post_mend_n = 0;
    }
    SDL_UnlockSpinlock(&post_lock);
    telling = on;
    return (int)(p - out);
}

static boolean GetInts(const unsigned char **p, const unsigned char *end, int *v, int n)
{
    if (end - *p < n * 4)
    {
        return false;
    }
    for (int i = 0; i < n; i++, *p += 4)
    {
        const unsigned char *b = *p;
        v[i] = (int)((unsigned)b[0] | (unsigned)b[1] << 8 | (unsigned)b[2] << 16 | (unsigned)b[3] << 24);
    }
    return true;
}

// full: the newest are dropped, but for a spot the oldest goes
static boolean GetList(const unsigned char **p, const unsigned char *end, int *to, int *n, int each, int most, boolean newest)
{
    int v[SPOT_INTS];
    int count = *p < end ? *(*p)++ : 0;
    for (; count > 0; count--)
    {
        if (!GetInts(p, end, v, each))
        {
            return false;
        }
        if (*n == most && newest)
        {
            memmove(to, to + each, sizeof(int) * each * (most - 1));
            (*n)--;
        }
        if (*n < most)
        {
            memcpy(to + *n * each, v, sizeof(int) * each);
            (*n)++;
        }
    }
    return true;
}

// empty: this player does not drive
void latte_host_deliver(int player, const unsigned char *in, int n)
{
    steve_t *const t = &steves[player];
    inbox_t *const b = &t->in;
    const unsigned char *p = in, *const end = in + n;
    const int flags = n > 0 ? *p++ : 0;
    if (!(flags & REC_DRIVE))
    {
        if (b->drive)
        {
            memset(b, 0, sizeof(*b));
            t->carry_x = t->carry_y = t->carry_z = 0;
        }
        return;
    }
    b->drive = 1;
    b->shield = (flags & REC_SHIELD) != 0;
    int guard[9];
    if (flags & REC_GUARD && GetInts(&p, end, guard, 9))
    {
        memcpy(b->guard, guard, sizeof(b->guard));
        memcpy(b->limits, guard + 7, sizeof(b->limits));
    }
    int word;
    if (flags & REC_WENT && GetInts(&p, end, &word, 1))
    {
        latte_run_went(player, word);
    }
    if (GetList(&p, end, (int *)b->spots, &b->spot_n, SPOT_INTS, SPOTS, true)
        && GetList(&p, end, b->strikes[0], &b->strike_n, 5, MAX_STRIKES, false)
        && GetList(&p, end, b->damages[0], &b->damage_n, 2, MAX_DAMAGES, false)
        && GetList(&p, end, b->fells, &b->fell_n, 1, MAX_FELLS, false))
    {
        GetList(&p, end, b->mends[0], &b->mend_n, 3, MAX_MENDS, false);
    }
}

#define MAX_EVENTS 64
static int host_events[MAX_EVENTS * LATTE_HOST_EVENT_INTS];
static int eventcount;
static SDL_SpinLock event_lock;

static void Event(const player_t *player, int kind, int a, int b, const mobj_t *at)
{
    if (player != &players[consoleplayer])
    {
        return;
    }
    SDL_LockSpinlock(&event_lock);
    if (eventcount < MAX_EVENTS)
    {
        int *e = &host_events[eventcount++ * LATTE_HOST_EVENT_INTS];
        e[0] = kind;
        e[1] = a;
        e[2] = b;
        e[3] = at->x;
        e[4] = at->y;
        e[5] = at->z;
    }
    SDL_UnlockSpinlock(&event_lock);
}

int latte_host_events(int *out, int cap)
{
    SDL_LockSpinlock(&event_lock);
    const int n = MIN(eventcount, cap / LATTE_HOST_EVENT_INTS);
    const int ints = n * LATTE_HOST_EVENT_INTS;
    memcpy(out, host_events, sizeof(int) * ints);
    memmove(host_events, host_events + ints, sizeof(int) * (eventcount * LATTE_HOST_EVENT_INTS - ints));
    eventcount -= n;
    SDL_UnlockSpinlock(&event_lock);
    return n;
}

mobj_t *latte_host_mo;
extern int latte_level_epoch;
#define GHOST_CHEATS (CF_NOTARGET | CF_GODMODE)
#define GHOST_FLAGS (MF_SOLID | MF_SHOOTABLE)

static boolean Live(const player_t *player)
{
    return SteveOf(player)->in.drive && !latte_host_barred();
}

static boolean Posting(void)
{
    return post_drive && !latte_host_barred();
}

static boolean Allowed(const player_t *player)
{
    return Live(player);
}

boolean latte_host_live(void)
{
    return Live(&players[consoleplayer]);
}

boolean latte_host_steve(const player_t *player)
{
    return Live(player);
}

boolean latte_host_steves(void)
{
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        if (playeringame[i] && Live(&players[i]))
        {
            return true;
        }
    }
    return false;
}

static boolean SteveBody(const mobj_t *mo)
{
    return mo && mo->player && mo == mo->player->mo && Live(mo->player);
}

boolean latte_host_beyond_reach(const mobj_t *actor, const mobj_t *target)
{
    return SteveBody(target) && ((long long)target->z >= (long long)actor->z + actor->height
                                 || (long long)target->z + target->height <= actor->z);
}

// map units; 0 for anything but Steve's body
int latte_host_blast_gap(const mobj_t *spot, const mobj_t *thing)
{
    if (!SteveBody(thing))
    {
        return 0;
    }
    const long long z = (long long)spot->z + (spot->height >> 1), feet = thing->z, head = (long long)thing->z + thing->height;
    return (int)((z < feet ? feet - z : z > head ? z - head : 0) >> FRACBITS);
}

static const struct
{
    spritenum_t sprite;
    mobjtype_t type;
} salvage[] = {
    {SPR_CLIP, MT_CLIP},     {SPR_AMMO, MT_MISC17},  {SPR_SHEL, MT_MISC22}, {SPR_SBOX, MT_MISC23},
    {SPR_ROCK, MT_MISC18},   {SPR_BROK, MT_MISC19},  {SPR_CELL, MT_MISC20}, {SPR_CELP, MT_MISC21},
    {SPR_BPAK, MT_MISC24},   {SPR_CSAW, MT_MISC26},  {SPR_SHOT, MT_SHOTGUN}, {SPR_SGN2, MT_SUPERSHOTGUN},
    {SPR_MGUN, MT_CHAINGUN}, {SPR_LAUN, MT_MISC27},  {SPR_PLAS, MT_MISC28}, {SPR_BFUG, MT_MISC25},
};

static int Salvage(const mobj_t *special, boolean *custom)
{
    for (int i = 0; i < (int)arrlen(salvage); i++)
    {
        if (special->sprite != salvage[i].sprite)
        {
            continue;
        }
        const spritedef_t *def = &sprites[special->sprite];
        const boolean iwad = def->numframes > 0 && W_IsIWADLump(def->spriteframes[0].lump[0] + firstspritelump);
        *custom = special->type != salvage[i].type || !iwad;
        return i;
    }
    return -1;
}

boolean latte_host_salvages(mobj_t *special, const player_t *player)
{
    boolean custom = false;
    const int kind = Live(player) ? Salvage(special, &custom) : -1;
    if (kind < 0)
    {
        return false;
    }
    Event(player, LATTE_HOST_EVENT_PICKUP, kind, (special->flags & MF_DROPPED ? 1 : 0) | (custom ? 2 : 0), special);
    P_RemoveMobj(special);
    return true;
}

extern int latte_rule(int which);

int latte_host_health_cap(const player_t *player, int doom)
{
    return Live(player) ? doom + latte_rule(LATTE_RULE_VITALITY) * SteveOf(player)->vitality : doom;
}

int latte_host_armor_cap(const player_t *player, int doom)
{
    return Live(player) ? doom + latte_rule(LATTE_RULE_PLATING) * SteveOf(player)->plating : doom;
}

boolean latte_host_armor(player_t *player, int armortype)
{
    extern int deh_max_armor;
    const int most = latte_host_armor_cap(player, deh_max_armor);
    if (player->armorpoints >= most)
    {
        return false;
    }
    player->armorpoints = MIN(player->armorpoints + armortype * 100, most);
    player->armortype = MAX(player->armortype, armortype);
    return true;
}

boolean latte_host_blocks(const mobj_t *target, const mobj_t *inflictor, const mobj_t *source, int damage)
{
    const mobj_t *from = inflictor ? inflictor : source;
    if (!target->player || !Live(target->player) || !from || from == target || damage >= 10000)
    {
        return false;
    }
    const int up = SteveOf(target->player)->in.shield;
    const angle_t a = R_PointToAngle2(target->x, target->y, from->x, from->y) - target->angle;
    if (!up || (a > ANG90 && a < ANG270))
    {
        return false;
    }
    Event(target->player, LATTE_HOST_EVENT_BLOCKED, damage, from->type, from);
    return true;
}

boolean latte_host_voice(mobj_t *mo, boolean died)
{
    if (!mo->player || mo->player->mo != mo || !Live(mo->player))
    {
        return false;
    }
    Event(mo->player, died ? LATTE_HOST_EVENT_DIED : LATTE_HOST_EVENT_HURT, mo->health, 0, mo);
    return true;
}

int latte_thing_info(int type, int *out)
{
    if (type < 0 || type >= num_mobj_types)
    {
        return 0;
    }
    const mobjinfo_t *info = &mobjinfo[type];
    const int state = info->spawnstate, sprite = state >= 0 && state < num_states ? states[state].sprite : -1;
    const char *name = sprite >= 0 && sprite < num_sprites && sprnames[sprite] ? sprnames[sprite] : "";
    out[0] = info->doomednum;
    out[1] = info->spawnhealth;
    out[2] = 0;
    for (int i = 0; i < 4 && name[i]; i++)
    {
        out[2] |= (name[i] & 0xff) << (8 * i);
    }
    return 1;
}

void latte_host_killed(const mobj_t *source, const mobj_t *target)
{
    if (source && source->player && Live(source->player) && (target->flags & MF_COUNTKILL))
    {
        Event(source->player, LATTE_HOST_EVENT_KILL, target->type, target->info->spawnhealth, target);
    }
}

static boolean Tree(const mobj_t *mo)
{
    return mo->sprite == SPR_TRE1 || mo->sprite == SPR_TRE2;
}

int latte_blast_now, latte_fire_now, latte_shot_now; // set while p_map.c's blast or hitscan, or the Archvile's flame, runs
int latte_host_raw; // set while a lethal Minecraft hurt, its armour applied, runs

static int Kind(const mobj_t *inflictor, const mobj_t *source, method_t mod)
{
    if (latte_blast_now)
    {
        return LATTE_GUARD_BLAST;
    }
    if (latte_fire_now || mod == MOD_Lava || mod == MOD_Slime || (!inflictor && !source && mod == MOD_None))
    {
        return LATTE_GUARD_FIRE;
    }
    if (inflictor && (inflictor->flags & MF_MISSILE))
    {
        return LATTE_GUARD_PROJECTILE | (mobjinfo[inflictor->type].seesound == sfx_firsht ? LATTE_GUARD_FIRE : 0);
    }
    return latte_shot_now ? LATTE_GUARD_PROJECTILE : LATTE_GUARD_ANY;
}

int latte_host_guard(player_t *player, const mobj_t *inflictor, const mobj_t *source, int damage, method_t mod)
{
    if (damage <= 0 || !Live(player) || damage >= 1000 || mod == MOD_Telefrag || latte_host_raw)
    {
        return damage;
    }
    const steve_t *const st = SteveOf(player);
    const int kind = Kind(inflictor, source, mod);
    Event(player, LATTE_HOST_EVENT_STRUCK, damage, kind, player->mo);
    double mc = damage / 5.0;
    const double armor = st->guard[0], tough = st->guard[1];
    if (armor > 0)
    {
        const double g = CLAMP(armor - mc / (2.0 + tough / 4.0), armor * 0.2, 20.0);
        mc *= 1.0 - g / 25.0;
    }
    if (st->guard[6] > 0)
    {
        mc *= MAX(0, 25 - st->guard[6] * 5) / 25.0;
    }
    const int epf = st->guard[2] + (kind & LATTE_GUARD_PROJECTILE ? st->guard[3] : 0) + (kind & LATTE_GUARD_BLAST ? st->guard[4] : 0)
        + (kind & LATTE_GUARD_FIRE ? st->guard[5] : 0);
    mc *= 1.0 - CLAMP(epf, 0, 20) / 25.0;
    return (int)(mc * 5.0 + 0.5);
}

#define FULL_HEARTS 100

static void Mend(player_t *player, int kind, int amount)
{
    extern int deh_max_health, deh_max_soulsphere;
    mobj_t *mo = player->mo;
    if (amount <= 0 || player->health <= 0)
    {
        return;
    }
    if (kind == LATTE_MEND_HEAL || kind == LATTE_MEND_OVER)
    {
        // absorption: over full health, never stacked
        const boolean over = kind == LATTE_MEND_OVER;
        const int most = latte_host_health_cap(player, over ? deh_max_soulsphere : deh_max_health);
        const int to = MIN((over ? MIN(player->health, FULL_HEARTS) : player->health) + amount, most);
        if (to > player->health)
        {
            player->health = mo->health = to;
        }
        return;
    }
    if ((player->cheats & CF_GODMODE) || player->powers[pw_invulnerability])
    {
        return;
    }
    if (amount < player->health)
    {
        player->health -= amount;
        mo->health = player->health;
        player->damagecount = MIN(player->damagecount + amount, 100);
        return;
    }
    // the last point goes through DOOM's death; DOOM's armour ignores Minecraft's hurt
    const int type = player->armortype;
    player->armortype = 0;
    latte_host_raw = 1;
    P_DamageMobj(mo, NULL, NULL, gameskill == sk_baby || halfplayerdamage ? 2 * player->health : player->health);
    latte_host_raw = 0;
    player->armortype = type;
}

static mobj_t *ThingNamed(int id)
{
    for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 != (actionf_p1)P_MobjThinker)
        {
            continue;
        }
        mobj_t *mo = (mobj_t *)th;
        if (mo->latte_id == id)
        {
            return mo;
        }
    }
    return NULL;
}

static boolean pause_now;

// once a tic, in G_Ticker before its basetic: P_Ticker must read the same word
boolean latte_host_pause_latch(void)
{
    pause_now = post_pause && post_drive && !netgame;
    // G_Ticker reads no command of a paused tic; a save from Woof's menu rides in one
    if (pause_now && netcmds[consoleplayer].buttons & BT_SPECIAL
        && (netcmds[consoleplayer].buttons & BT_SPECIALMASK) == BTS_SAVEGAME)
    {
        gameaction = ga_savegame;
    }
    return pause_now;
}

boolean latte_host_paused(void)
{
    return pause_now;
}

static void Ghost(player_t *player, boolean on)
{
    S = SteveOf(player);
    mobj_t *mo = player->mo;
    if (on)
    {
        if (!S->ghost)
        {
            S->ghost = 1;
            S->ghost_cheats = ~player->cheats & GHOST_CHEATS;
            player->cheats |= S->ghost_cheats;
        }
        if (S->ghost_mo != mo && mo->health > 0)
        {
            S->ghost_mo = mo;
            S->ghost_flags = mo->flags & GHOST_FLAGS;
            mo->flags &= ~(mobjflag_t)GHOST_FLAGS;
        }
    }
    else if (S->ghost)
    {
        S->ghost = 0;
        player->cheats &= ~S->ghost_cheats;
        if (S->ghost_mo == mo && mo->health > 0)
        {
            mo->flags |= S->ghost_flags;
        }
        S->ghost_mo = NULL;
        S->ghost_cheats = 0;
        S->ghost_flags = 0;
    }
}

boolean latte_host_latch(player_t *player)
{
    if (!Allowed(player))
    {
        return false;
    }
    S = SteveOf(player);
    S->latched_tic = gametic;
    S->spot_n = 0;
    S->res_flags = LATTE_HOST_LATCHED;
    inbox_t *const in = &S->in;
    S->spot_n = in->spot_n;
    memcpy(S->spots, in->spots, sizeof(spot_t) * in->spot_n);
    in->spot_n = 0;
    memcpy(S->guard, in->guard, sizeof(S->guard));
    S->vitality = in->limits[0];
    S->plating = in->limits[1];
    int kept = 0;
    for (int i = 0; i < S->spot_n; i++)
    {
        const spot_t s = S->spots[i];
        boolean gen = s.gen == S->teleport_gen, level = s.epoch == latte_level_epoch + latte_level_shift;
        if (!gen || !level)
        {
            S->res_flags |= LATTE_HOST_STALE;
            continue;
        }
        S->spots[kept++] = s;
    }
    S->spot_n = kept;
    if (S->spot_n > 0)
    {
        const spot_t *s = &S->spots[S->spot_n - 1];
        player->mo->angle = (angle_t)s->angle;
        player->pitch = s->pitch;
        S->standing = (s->flags & LATTE_SPOT_STANDING) != 0;
        Ghost(player, (s->flags & LATTE_SPOT_GHOST) != 0);
    }
    int strikes[MAX_STRIKES][5], damages[MAX_DAMAGES][2], fells[MAX_FELLS], mends[MAX_MENDS][3];
    const int n = in->strike_n, nd = in->damage_n, nf = in->fell_n, nm = in->mend_n;
    memcpy(strikes, in->strikes, sizeof(strikes));
    memcpy(damages, in->damages, sizeof(damages));
    memcpy(fells, in->fells, sizeof(fells));
    memcpy(mends, in->mends, sizeof(mends));
    in->strike_n = in->damage_n = in->fell_n = in->mend_n = 0;
    mobj_t *hit[MAX_DAMAGES], *felled[MAX_FELLS];
    for (int i = 0; i < nd; i++)
    {
        hit[i] = ThingNamed(damages[i][0]);
    }
    // all found before any is removed
    for (int i = 0; i < nf; i++)
    {
        felled[i] = ThingNamed(fells[i]);
    }
    for (int i = 0; i < nf; i++)
    {
        if (felled[i] && Tree(felled[i]))
        {
            Event(player, LATTE_HOST_EVENT_FELLED, felled[i]->sprite == SPR_TRE1 ? 1 : 2, 0, felled[i]);
            P_RemoveMobj(felled[i]);
        }
    }
    if (player->playerstate == PST_LIVE)
    {
        for (int i = 0; i < nm; i++)
        {
            if (mends[i][0] == latte_level_epoch + latte_level_shift)
            {
                Mend(player, mends[i][1], mends[i][2]);
            }
        }
    }
    if (player->playerstate == PST_LIVE)
    {
        extern void latte_ray_strike(mobj_t *mo, angle_t angle, int pitch, fixed_t eye, fixed_t range, int damage);
        for (int i = 0; i < n; i++)
        {
            latte_ray_strike(player->mo, (angle_t)strikes[i][2], strikes[i][3], strikes[i][4], strikes[i][1], strikes[i][0]);
        }
        for (int i = 0; i < nd; i++)
        {
            mobj_t *mo = hit[i];
            if (mo && (mo->flags & MF_SHOOTABLE) && mo->health > 0)
            {
                P_DamageMobj(mo, player->mo, player->mo, damages[i][1]);
            }
        }
    }
    return true;
}

void latte_host_ticcmd(ticcmd_t *cmd)
{
    if (!Posting())
    {
        return;
    }
    SDL_LockSpinlock(&post_lock);
    const int buttons = post_buttons;
    SDL_UnlockSpinlock(&post_lock);
    cmd->forwardmove = cmd->sidemove = 0;
    cmd->angleturn = 0;
    cmd->pitch = 0;
    cmd->buttons = (cmd->buttons & ~(BT_ATTACK | BT_USE)) | (buttons & (BT_ATTACK | BT_USE));
}

int latte_host_weapon_key(void)
{
    if (!Posting())
    {
        return 0;
    }
    SDL_LockSpinlock(&post_lock);
    const int key = post_weapon;
    post_weapon = 0;
    SDL_UnlockSpinlock(&post_lock);
    return key;
}

#define MC_RADIUS 629146 // 9.6 * FRACUNIT, rounded
#define MC_HEIGHT (48 * FRACUNIT)
#define BOX_STEP (24 * FRACUNIT)
#define STEVE_STEP (8 * FRACUNIT)

// farther along an axis: put there, not walked
#define FAR_STEP (256 * FRACUNIT)
#define CARRY_MOST (1024 * FRACUNIT)

static fixed_t box_v[LATTE_BOX_MAX * LATTE_BOX_INTS];
static int box_n, box_epoch = -1;
static boolean box_refresh, box_stood;
static boolean clip_asking;
mobj_t *latte_box_mo;

extern boolean latte_query_move(mobj_t *thing, fixed_t x, fixed_t y);
extern void latte_query_heights(fixed_t *floorz, fixed_t *ceilingz);
extern fixed_t latte_grid_cover(fixed_t x0, fixed_t y0, fixed_t z0, fixed_t x1, fixed_t y1, fixed_t z1);
extern boolean latte_grid_hit(const mobj_t *mo, fixed_t x, fixed_t y);
extern void latte_grid_refresh(mobj_t *mo);

int latte_set_block_boxes(int epoch, const int *boxes, int n)
{
    n = CLAMP(n, 0, LATTE_BOX_MAX);
    if (n > 0 || box_n > 0)
    {
        box_refresh = true;
    }
    memcpy(box_v, boxes, sizeof(int) * LATTE_BOX_INTS * n);
    box_n = n;
    box_epoch = epoch;
    return n;
}

void latte_host_boxes_reloaded(void)
{
    box_refresh = true;
}

static boolean BoxesStand(void)
{
    return box_n > 0 && box_epoch == latte_level_epoch && gamestate == GS_LEVEL && !steves[consoleplayer].in.drive && !netgame && !latte_host_barred();
}

void latte_host_boxes_latch(void)
{
    const boolean stand = BoxesStand();
    if (stand != box_stood)
    {
        box_refresh = true;
    }
    box_stood = stand;
    latte_box_mo = stand ? players[consoleplayer].mo : NULL;
}

int latte_grid_about(fixed_t x, fixed_t y, fixed_t z, fixed_t *out, int most);
boolean latte_grid_touched(const mobj_t *mo, fixed_t r);

// the epoch too: a new level may reuse the old one's address
static boolean BoxesFor(const mobj_t *thing)
{
    extern boolean latte_coop;
    if (clip_asking)
    {
        return false;
    }
    if (!latte_coop)
    {
        return thing == latte_box_mo && box_epoch == latte_level_epoch && thing == players[consoleplayer].mo;
    }
    if (!thing->player || thing->player->mo != thing || Live(thing->player))
    {
        return false;
    }
    box_n = latte_grid_about(thing->x, thing->y, thing->z, box_v, LATTE_BOX_MAX);
    return box_n > 0;
}

static fixed_t BoxRadius(const mobj_t *thing)
{
    return MC_RADIUS;
}

static fixed_t BoxHeight(const mobj_t *thing)
{
    return MC_HEIGHT;
}

static long long Overlap(const fixed_t *b, fixed_t x, fixed_t y, fixed_t r)
{
    const long long x1 = (long long)x - r, x2 = (long long)x + r, y1 = (long long)y - r, y2 = (long long)y + r;
    const long long w = MIN(b[2], x2) - MAX(b[0], x1);
    const long long h = MIN(b[3], y2) - MAX(b[1], y1);
    return w > 0 && h > 0 ? w * h : 0;
}

static boolean Crosses(const fixed_t *b, fixed_t x0, fixed_t y0, fixed_t x1, fixed_t y1, fixed_t r)
{
    const double p[2] = {x0, y0}, d[2] = {(double)x1 - x0, (double)y1 - y0};
    const double mn[2] = {(double)b[0] - r, (double)b[1] - r}, mx[2] = {(double)b[2] + r, (double)b[3] + r};
    double lo = 0, hi = 1;
    for (int k = 0; k < 2; k++)
    {
        if (d[k] == 0)
        {
            if (p[k] <= mn[k] || p[k] >= mx[k])
            {
                return false;
            }
            continue;
        }
        double t1 = (mn[k] - p[k]) / d[k], t2 = (mx[k] - p[k]) / d[k];
        if (t1 > t2)
        {
            const double t = t1;
            t1 = t2;
            t2 = t;
        }
        lo = MAX(t1, lo);
        hi = MIN(t2, hi);
    }
    return lo < hi;
}

boolean latte_box_blocks(mobj_t *thing, fixed_t x, fixed_t y)
{
    if (!BoxesFor(thing))
    {
        return false;
    }
    const fixed_t r = BoxRadius(thing), top = thing->z + BoxHeight(thing), step = thing->z + BOX_STEP;
    long long at = 0, now = 0;
    for (int i = 0; i < box_n; i++)
    {
        const fixed_t *b = &box_v[i * LATTE_BOX_INTS];
        if (b[4] >= top || b[5] <= step)
        {
            continue;
        }
        const long long in = Overlap(b, thing->x, thing->y, r);
        if (!in && Crosses(b, thing->x, thing->y, x, y, r))
        {
            return true;
        }
        at += Overlap(b, x, y, r);
        now += in;
    }
    if (at > now)
    {
        return true;
    }
    return false;
}

// fraction of the segment at the first block; INT_MAX: none
fixed_t latte_box_cover(fixed_t x0, fixed_t y0, fixed_t z0, fixed_t x1, fixed_t y1, fixed_t z1)
{
    return latte_grid_cover(x0, y0, z0, x1, y1, z1);
}

boolean latte_box_hit(const mobj_t *mo, fixed_t x, fixed_t y)
{
    return latte_grid_hit(mo, x, y);
}

int latte_box_exposed(const mobj_t *spot, const mobj_t *thing, int damage)
{
    extern void latte_grid_body(const mobj_t *mo, fixed_t *radius, fixed_t *height);
    fixed_t r = thing->radius, h = thing->height;
    if (BoxesFor(thing))
    {
        r = BoxRadius(thing);
        h = BoxHeight(thing);
    }
    else
    {
        latte_grid_body(thing, &r, &h);
    }
    const fixed_t z0 = spot->z + spot->height / 2;
    int open = 0;
    for (int i = 0; i < 27; i++)
    {
        const fixed_t x = thing->x + (i % 3 - 1) * r, y = thing->y + (i / 3 % 3 - 1) * r;
        const fixed_t z = thing->z + (fixed_t)((long long)h * (i / 9) / 2);
        open += latte_box_cover(spot->x, spot->y, z0, x, y, z) == INT_MAX;
    }
    return open == 27 ? damage : damage * open / 27;
}

boolean latte_box_heights(mobj_t *thing, fixed_t x, fixed_t y, fixed_t *floorz, fixed_t *ceilingz)
{
    if (!BoxesFor(thing))
    {
        return false;
    }
    const fixed_t r = BoxRadius(thing), top = thing->z + BoxHeight(thing), step = thing->z + BOX_STEP;
    const fixed_t lift = thing->height - BoxHeight(thing);
    fixed_t f = *floorz, c = *ceilingz;
    for (int i = 0; i < box_n; i++)
    {
        const fixed_t *b = &box_v[i * LATTE_BOX_INTS];
        if (!Overlap(b, x, y, r))
        {
            continue;
        }
        if (b[4] >= top)
        {
            c = MIN(b[4] + lift, c);
        }
        else if (b[5] <= step)
        {
            f = MAX(b[5], f);
        }
    }
    const boolean moved = f != *floorz || c != *ceilingz;
    *floorz = f;
    *ceilingz = c;
    if (!moved)
    {
        return false;
    }
    return c - f < thing->height && thing->ceilingz - thing->floorz >= thing->height;
}

boolean latte_box_floor(const mobj_t *mo)
{
    extern boolean latte_grid_floor(const mobj_t *mo);
    if (latte_grid_floor(mo))
    {
        return true;
    }
    if (!BoxesFor(mo))
    {
        return false;
    }
    const fixed_t r = BoxRadius(mo);
    for (int i = 0; i < box_n; i++)
    {
        const fixed_t *b = &box_v[i * LATTE_BOX_INTS];
        if (b[5] == mo->floorz && Overlap(b, mo->x, mo->y, r))
        {
            return true;
        }
    }
    return false;
}

fixed_t latte_box_eye_cap(const mobj_t *mo)
{
    if (!BoxesFor(mo))
    {
        return INT_MAX;
    }
    const fixed_t r = BoxRadius(mo), top = mo->z + BoxHeight(mo);
    long long cap = INT_MAX;
    for (int i = 0; i < box_n; i++)
    {
        const fixed_t *b = &box_v[i * LATTE_BOX_INTS];
        if (b[4] >= top && b[4] < cap && (Overlap(b, mo->x, mo->y, r) || Overlap(b, mo->x + mo->momx, mo->y + mo->momy, r)))
        {
            cap = b[4];
        }
    }
    return cap == INT_MAX ? INT_MAX : (fixed_t)(cap - 4 * FRACUNIT);
}

static void BoxRefresh(mobj_t *mobj)
{
    extern boolean latte_coop;
    if (latte_coop && mobj->player && mobj->player->mo == mobj && !Live(mobj->player) && latte_grid_touched(mobj, MC_RADIUS)
        && latte_query_move(mobj, mobj->x, mobj->y))
    {
        latte_query_heights(&mobj->floorz, &mobj->ceilingz);
    }
    if (!box_refresh || mobj != players[consoleplayer].mo || netgame || latte_host_barred())
    {
        return;
    }
    if (latte_query_move(mobj, mobj->x, mobj->y))
    {
        latte_query_heights(&mobj->floorz, &mobj->ceilingz);
        box_refresh = false;
    }
}

static void Body(mobj_t *mo)
{
    player_t *const player = mo->player;
    if (!player || player->mo != mo || player->playerstate != PST_LIVE)
    {
        return;
    }
    boolean steve = Live(player);
    if (steve == (mo->radius == MC_RADIUS && mo->height == MC_HEIGHT))
    {
        return;
    }
    const fixed_t radius = mo->radius, height = mo->height;
    mo->radius = steve ? MC_RADIUS : mo->info->radius;
    mo->height = steve ? MC_HEIGHT : mo->info->height;
    if (latte_query_move(mo, mo->x, mo->y))
    {
        latte_query_heights(&mo->floorz, &mo->ceilingz);
    }
    else if (!steve)
    {
        mo->radius = radius;
        mo->height = height;
        return;
    }
    P_UnsetThingPosition(mo);
    P_SetThingPosition(mo);
}

static fixed_t Owe(fixed_t owed, fixed_t more)
{
    const long long sum = (long long)owed + more;
    return (fixed_t)(sum > CARRY_MOST ? CARRY_MOST : sum < -CARRY_MOST ? -CARRY_MOST : sum);
}

// no line crossed, nothing picked up
static void Put(mobj_t *mo, fixed_t x, fixed_t y)
{
    P_UnsetThingPosition(mo);
    mo->x = x;
    mo->y = y;
    P_SetThingPosition(mo);
    latte_query_move(mo, x, y);
    latte_query_heights(&mo->floorz, &mo->ceilingz);
    mo->dropoffz = mo->floorz;
    S->res_flags |= LATTE_HOST_PLACED;
}

static fixed_t Feet(const mobj_t *mo, const spot_t *s)
{
    if (S->ghost)
    {
        // never exactly on a floor: a sector's special is not a spectator's
        return s->z == mo->subsector->sector->floorheight ? s->z + 1 : s->z;
    }
    if (s->flags & LATTE_SPOT_FLOOR)
    {
        return mo->floorz;
    }
    const long long top = (long long)mo->ceilingz - mo->height;
    const long long z = s->z > top ? top : s->z;
    return (fixed_t)(z < mo->floorz ? mo->floorz : z);
}

// false: a teleporter took the marine, so the body's later spots do not apply
static boolean Follow(mobj_t *mo, const spot_t *s, boolean last)
{
    const long long dx = (long long)s->x - mo->x, dy = (long long)s->y - mo->y;
    const long long most = MAX(llabs(dx), llabs(dy));
    const int gen = S->teleport_gen;
    if (most && (S->ghost || most > FAR_STEP))
    {
        Put(mo, s->x, s->y);
    }
    else if (most)
    {
        int parts = (int)((most + STEVE_STEP - 1) / STEVE_STEP);
        long long px = 0, py = 0;
        boolean ok = true, climbs = false;
        fixed_t z0 = mo->z;
        for (int k = 1; k <= parts && ok; k++)
        {
            const long long nx = dx * k / parts, ny = dy * k / parts;
            const fixed_t tx = (fixed_t)(mo->x + nx - px), ty = (fixed_t)(mo->y + ny - py);
            // stock's walk first, at the marine's own height: what it touches is stock's
            ok = P_TryMove(mo, tx, ty, true);
            if (!ok && S->teleport_gen == gen && !climbs)
            {
                // refused: from here at the body's height along its way, the marine's floor at the least
                climbs = true;
                mo->z = MAX(mo->floorz, (fixed_t)(z0 + ((long long)s->z - z0) * (k - 1) / parts));
                ok = P_TryMove(mo, tx, ty, true);
            }
            px = nx;
            py = ny;
            if (S->teleport_gen != gen)
            {
                return false;
            }
            if (climbs)
            {
                mo->z = MAX(mo->floorz, (fixed_t)(z0 + ((long long)s->z - z0) * k / parts));
            }
        }
        mo->z = z0; // the landing and the step up start from the height before the walk
        if (!ok)
        {
            S->res_flags |= LATTE_HOST_REFUSED;
            mo->z = s->z;
            if (!P_TryMove(mo, s->x, s->y, true))
            {
                mo->z = z0;
                Put(mo, s->x, s->y);
            }
            if (S->teleport_gen != gen)
            {
                return false;
            }
        }
    }
    const fixed_t feet = Feet(mo, s);
    if (!last || S->ghost)
    {
        mo->z = feet;
    }
    else if (feet <= mo->floorz && mo->z > mo->floorz)
    {
        // P_ZMovement lands the marine at the body's speed
        const fixed_t v = MIN(s->vz, -GRAVITY);
        mo->z = mo->floorz - v;
        mo->momz = v;
    }
    else
    {
        mo->momz = feet - mo->z; // P_ZMovement takes the marine there
    }
    return true;
}

void latte_host_begin(mobj_t *mobj)
{
    Body(mobj);
    BoxRefresh(mobj);
    latte_grid_refresh(mobj);
    if (!mobj->player || mobj != mobj->player->mo)
    {
        return;
    }
    S = SteveOf(mobj->player);
    if (S->ghost && (!Live(mobj->player) || mobj->player->playerstate != PST_LIVE))
    {
        Ghost(mobj->player, false);
    }
    if (S->latched_tic != gametic)
    {
        return;
    }
    latte_host_mo = mobj;
    S->took_seq = -1;
    if (S->carry_level != latte_level_epoch)
    {
        S->carry_level = latte_level_epoch;
        S->carry_x = S->carry_y = S->carry_z = 0;
    }
    S->res[LATTE_HOST_PUSHX] = S->res[LATTE_HOST_PUSHY] = 0;
    S->res[LATTE_HOST_PUSHZ] = mobj->momz;
    boolean owed = mobj->momz != 0;
    if (owed)
    {
        S->carry_z = Owe(S->carry_z, mobj->momz); // a kick (the Archvile's blast) is the body's
    }
    mobj->momz = 0;
    for (int i = 0; i < S->spot_n; i++)
    {
        if (!Follow(mobj, &S->spots[i], i == S->spot_n - 1))
        {
            break;
        }
        S->took_seq = S->spots[i].seq;
        if (i == S->spot_n - 1 && mobj->x == S->spots[i].x && mobj->y == S->spots[i].y)
        {
            S->res_flags |= LATTE_HOST_MOVED;
        }
    }
}

static void RingSync(void)
{
    if (S->tele_epoch != latte_level_epoch)
    {
        S->tele_epoch = latte_level_epoch;
        S->ring_lo = S->teleport_gen + 1;
    }
}

typedef struct
{
    int r;
    fixed_t s, c, sx, sy, ex, ey;
} seam_t;

static void Turn(const seam_t *t, long long x, long long y, fixed_t *ox, fixed_t *oy)
{
    long long rx, ry;
    switch (t->r)
    {
        case LATTE_TELE_R_NONE: rx = x; ry = y; break;
        case LATTE_TELE_R_HALF: rx = -x; ry = -y; break;
        case LATTE_TELE_R_LEFT: rx = -y; ry = x; break;
        case LATTE_TELE_R_RIGHT: rx = y; ry = -x; break;
        default:
            rx = (x * t->c >> FRACBITS) - (y * t->s >> FRACBITS);
            ry = (y * t->c >> FRACBITS) + (x * t->s >> FRACBITS);
    }
    *ox = (fixed_t)rx;
    *oy = (fixed_t)ry;
}

static void Map(const seam_t *t, fixed_t x, fixed_t y, fixed_t *ox, fixed_t *oy)
{
    fixed_t rx, ry;
    Turn(t, (long long)x - t->sx, (long long)y - t->sy, &rx, &ry);
    *ox = (fixed_t)((long long)t->ex + rx);
    *oy = (fixed_t)((long long)t->ey + ry);
}

// exact turns first: the table's cosine of 0 is 65535
static int TurnOf(fixed_t ax, fixed_t ay, fixed_t bx, fixed_t by)
{
    return bx == ax && by == ay ? LATTE_TELE_R_NONE
         : bx == -ax && by == -ay ? LATTE_TELE_R_HALF
         : bx == -ay && by == ax ? LATTE_TELE_R_LEFT
         : bx == ay && by == -ax ? LATTE_TELE_R_RIGHT : LATTE_TELE_R_TABLE;
}

// R_PointToAngle2 is a unit short of a quarter turn on some axes
static int TurnOfAngle(angle_t a)
{
    static const int r[4] = {LATTE_TELE_R_NONE, LATTE_TELE_R_LEFT, LATTE_TELE_R_HALF, LATTE_TELE_R_RIGHT};
    for (int k = 0; k < 4; k++)
    {
        if ((angle_t)(a - (angle_t)k * ANG90 + 1) <= 2)
        {
            return r[k];
        }
    }
    return LATTE_TELE_R_TABLE;
}

static void Record(mobj_t *mo, int kind, fixed_t pre_x, fixed_t pre_y, fixed_t pre_z, angle_t da, const seam_t *t)
{
    if (!mo->player || mo != mo->player->mo)
    {
        return; // never a voodoo doll
    }
    S = SteveOf(mo->player);
    RingSync();
    S->teleport_gen++;
    S->mark_tic = gametic;
    int *r = &S->tele_ring[(S->teleport_gen % LATTE_TELE_RING) * LATTE_TELE_INTS];
    r[LATTE_TELE_GEN] = S->teleport_gen;
    r[LATTE_TELE_KIND] = kind;
    r[LATTE_TELE_GAMETIC] = gametic;
    r[LATTE_TELE_DA] = (int)da;
    r[LATTE_TELE_R] = t ? t->r : LATTE_TELE_R_TABLE;
    r[LATTE_TELE_S] = t ? t->s : 0;
    r[LATTE_TELE_C] = t ? t->c : 0;
    r[LATTE_TELE_SX] = t ? t->sx : pre_x;
    r[LATTE_TELE_SY] = t ? t->sy : pre_y;
    r[LATTE_TELE_EX] = t ? t->ex : mo->x;
    r[LATTE_TELE_EY] = t ? t->ey : mo->y;
    r[LATTE_TELE_DZ] = mo->z - pre_z;
    r[LATTE_TELE_PREX] = pre_x;
    r[LATTE_TELE_PREY] = pre_y;
    r[LATTE_TELE_X] = mo->x;
    r[LATTE_TELE_Y] = mo->y;
    if (!t)
    {
        S->carry_x = S->carry_y = S->carry_z = 0;
        return;
    }
    Turn(t, S->carry_x, S->carry_y, &S->carry_x, &S->carry_y);
}

void latte_teleported(mobj_t *mo, fixed_t pre_x, fixed_t pre_y, fixed_t pre_z, angle_t da)
{
    Record(mo, LATTE_TELE_FOG, pre_x, pre_y, pre_z, da, NULL);
}

void latte_silent_moved(mobj_t *thing, player_t *player, fixed_t pre_x, fixed_t pre_y, fixed_t pre_z, int pre_interp,
                        angle_t angle, fixed_t s, fixed_t c, const line_t *line, const line_t *exit, boolean reverse,
                        const mobj_t *m)
{
    seam_t t = {LATTE_TELE_R_TABLE, s, c, pre_x, pre_y, thing->x, thing->y};
    if (exit)
    {
        t.sx = line->v1->x;
        t.sy = line->v1->y;
        t.ex = reverse ? exit->v1->x : exit->v2->x;
        t.ey = reverse ? exit->v1->y : exit->v2->y;
        t.r = reverse ? TurnOf(line->dx, line->dy, exit->dx, exit->dy) : TurnOf(line->dx, line->dy, -exit->dx, -exit->dy);
    }
    else
    {
        t.ex = m->x;
        t.ey = m->y;
        t.r = TurnOfAngle(angle);
    }
    const fixed_t dz = thing->z - pre_z;
    if (pre_interp == true)
    {
        seam_t u = t;
        Map(&u, thing->oldx, thing->oldy, &thing->oldx, &thing->oldy);
        thing->oldz += dz;
        thing->oldangle += angle;
        if (player && player->mo == thing)
        {
            player->oldviewz += dz;
        }
        thing->interp = true;
    }
    Record(thing, exit ? LATTE_TELE_LINE : LATTE_TELE_THING, pre_x, pre_y, pre_z, angle, &t);
}

int latte_host_teleports(int after_gen, int *out, int cap)
{
    S = &steves[consoleplayer];
    RingSync();
    const int held = MAX(S->teleport_gen - LATTE_TELE_RING + 1, S->ring_lo);
    int first = after_gen + 1;
    if (after_gen < 0)
    {
        first = held;
    }
    else if (first < held && first <= S->teleport_gen)
    {
        return -1;
    }
    int n = 0;
    for (int g = first; g <= S->teleport_gen && (n + 1) * LATTE_TELE_INTS <= cap; g++, n++)
    {
        memcpy(out + n * LATTE_TELE_INTS, &S->tele_ring[(g % LATTE_TELE_RING) * LATTE_TELE_INTS], sizeof(int) * LATTE_TELE_INTS);
    }
    return n;
}

int latte_host_teleport_gen(void)
{
    return steves[consoleplayer].teleport_gen;
}

int latte_host_take_carry(int *out)
{
    steve_t *const me = &steves[consoleplayer];
    out[0] = me->carry_x;
    out[1] = me->carry_y;
    out[2] = me->carry_z;
    me->carry_x = me->carry_y = me->carry_z = 0;
    return 3;
}

void latte_host_pack(void (*out)(const void *v, int n))
{
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        steve_t t = steves[i];
        t.ghost_mo = NULL;
        const int ghost = steves[i].ghost_mo != NULL;
        out(&t, sizeof(t));
        out(&ghost, sizeof(ghost));
    }
}

void latte_host_unpack(void (*in)(void *v, int n))
{
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        int ghost;
        in(&steves[i], sizeof(steves[i]));
        in(&ghost, sizeof(ghost));
        steves[i].ghost_mo = ghost ? players[i].mo : NULL;
        steves[i].carry_level = steves[i].tele_epoch = latte_level_epoch;
        steves[i].ring_lo = steves[i].teleport_gen + 1;
    }
}

// in Woof's keyframes (kf_memory.c), for rewinds
size_t latte_host_keep_size(void)
{
    return sizeof(steves);
}

void latte_host_keep(void *out)
{
    memcpy(out, steves, sizeof(steves));
}

void latte_host_restore(const void *in)
{
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        const steve_t now = steves[i];
        memcpy(&steves[i], (const steve_t *)in + i, sizeof(steve_t));
        steves[i].in = now.in;
        memcpy(steves[i].res, now.res, sizeof(now.res));
        steves[i].carry_x = steves[i].carry_y = steves[i].carry_z = 0;
    }
}

// p_mobj.c P_XYMovement's stop and friction, on a block
static void BlockFriction(mobj_t *mo)
{
    player_t *player = mo->player;
    if (mo->momx > -STOPSPEED && mo->momx < STOPSPEED && mo->momy > -STOPSPEED && mo->momy < STOPSPEED
        && (!player || !(player->cmd.forwardmove | player->cmd.sidemove)))
    {
        if (player && (unsigned)(player->mo->state - states - S_PLAY_RUN1) < 4 && player->mo == mo)
        {
            P_SetMobjState(player->mo, S_PLAY);
        }
        mo->momx = mo->momy = 0;
        if (player && player->mo == mo)
        {
            player->momx = player->momy = 0;
        }
        return;
    }
    mo->momx = FixedMul(mo->momx, ORIG_FRICTION);
    mo->momy = FixedMul(mo->momy, ORIG_FRICTION);
    if (player && player->mo == mo)
    {
        player->momx = FixedMul(player->momx, ORIG_FRICTION);
        player->momy = FixedMul(player->momy, ORIG_FRICTION);
    }
}

// DOOM's momentum is the body's; on a block's top DOOM sees air, so it is slowed here
boolean latte_host_owes(mobj_t *mo, fixed_t xmove, fixed_t ymove)
{
    if (mo != latte_host_mo)
    {
        return false;
    }
    S->res[LATTE_HOST_PUSHX] = xmove;
    S->res[LATTE_HOST_PUSHY] = ymove;
    boolean owed = true;
    if (owed)
    {
        S->carry_x = Owe(S->carry_x, xmove);
        S->carry_y = Owe(S->carry_y, ymove);
    }
    if (S->standing && mo->z > mo->floorz)
    {
        BlockFriction(mo);
    }
    return true;
}

// a solid thing the body already overlaps lets a step go that brings them no closer
boolean latte_host_parts(const mobj_t *mover, const mobj_t *thing, fixed_t x, fixed_t y)
{
    if (!SteveBody(mover))
    {
        return false;
    }
    const fixed_t reach = thing->radius + mover->radius;
    const fixed_t ox = abs(thing->x - mover->x), oy = abs(thing->y - mover->y);
    if (ox >= reach || oy >= reach)
    {
        return false;
    }
    return MAX(abs(thing->x - x), abs(thing->y - y)) >= MAX(ox, oy);
}

// DOOM gives most decorations 16 units: unshootable and not hanging, one is as tall as its sprite
static fixed_t Top(const mobj_t *thing)
{
    fixed_t tall = thing->height;
    if (!(thing->flags & (MF_SHOOTABLE | MF_SPAWNCEILING)) && (unsigned)thing->sprite < (unsigned)num_sprites)
    {
        const spritedef_t *def = &sprites[thing->sprite];
        const int frame = thing->frame & FF_FRAMEMASK;
        const int lump = frame < def->numframes ? def->spriteframes[frame].lump[0] : -1;
        if (lump >= 0 && lump < numspritelumps)
        {
            tall = MAX(tall, spritetopoffset[lump]);
        }
    }
    return thing->z + tall;
}

// the body and a solid thing hold each other only where their heights meet; a missile keeps DOOM's
boolean latte_host_passes(const mobj_t *mover, const mobj_t *thing)
{
    if (!(thing->flags & MF_SOLID) || mover->flags & MF_MISSILE)
    {
        return false;
    }
    const mobj_t *body = SteveBody(mover) ? mover : SteveBody(thing) ? thing : NULL;
    if (!body)
    {
        return false;
    }
    const mobj_t *other = body == mover ? thing : mover;
    return (long long)other->z >= (long long)body->z + body->height || Top(other) <= body->z;
}

static void Tell(const mobj_t *mobj, int flags)
{
    S->res[LATTE_HOST_SEQ] = flags & LATTE_HOST_LATCHED ? S->took_seq : -1;
    S->res[LATTE_HOST_GAMETIC] = gametic;
    S->res[LATTE_HOST_FLAGS] = flags;
    S->res[LATTE_HOST_X] = mobj->x;
    S->res[LATTE_HOST_Y] = mobj->y;
    S->res[LATTE_HOST_Z] = mobj->z;
    S->res[LATTE_HOST_FLOORZ] = mobj->floorz;
    S->res[LATTE_HOST_CEILINGZ] = mobj->ceilingz;
    S->res[LATTE_HOST_ANGLE] = (int)mobj->angle;
    S->res[LATTE_HOST_LEVEL] = latte_level_epoch;
    S->res[LATTE_HOST_REACTION] = mobj->reactiontime;
    S->res[LATTE_HOST_TELEPORT_GEN] = S->teleport_gen;
}

void latte_host_end(mobj_t *mobj)
{
    if (mobj != latte_host_mo)
    {
        // DOOM's own tic (a teleporter's freeze, a death): nothing owed
        if (mobj->player && mobj == mobj->player->mo && Live(mobj->player) && SteveOf(mobj->player)->latched_tic != gametic)
        {
            S = SteveOf(mobj->player);
            S->carry_x = S->carry_y = S->carry_z = 0;
            S->res[LATTE_HOST_PUSHX] = S->res[LATTE_HOST_PUSHY] = S->res[LATTE_HOST_PUSHZ] = 0;
            Tell(mobj, 0);
        }
        return;
    }
    latte_host_mo = NULL;
    mobj->momz = 0; // no gravity: the marine's height is the body's
    mobj->player->momx = mobj->player->momy = 0;
    if (S->mark_tic == gametic)
    {
        S->res_flags |= LATTE_HOST_TELEPORTED;
    }
    Tell(mobj, S->res_flags);
}

int latte_host_result(int *out, int cap)
{
    const int n = MIN(cap, LATTE_HOST_RESULT_INTS);
    memcpy(out, steves[consoleplayer].res, sizeof(int) * n);
    return n;
}

boolean latte_query;

// equal steps as Follow's; returns the steps that went
static int Walk(mobj_t *mo, fixed_t dx, fixed_t dy, int *parts)
{
    const fixed_t sx = mo->x, sy = mo->y;
    const long long most = MAX(llabs((long long)dx), llabs((long long)dy));
    const int n = (int)((most + STEVE_STEP - 1) / STEVE_STEP);
    *parts = n;
    for (int k = 1; k <= n; k++)
    {
        const fixed_t px = (fixed_t)(sx + (long long)dx * k / n), py = (fixed_t)(sy + (long long)dy * k / n);
        boolean ok = latte_query_move(mo, px, py);
        if (!ok)
        {
            return k - 1;
        }
        mo->x = px;
        mo->y = py;
    }
    return n;
}

static boolean WalkFrom(mobj_t *mo, fixed_t sx, fixed_t sy, fixed_t dx, fixed_t dy)
{
    int parts;
    mo->x = sx;
    mo->y = sy;
    return Walk(mo, dx, dy, &parts) == parts;
}

static int sec_n, sec_room;
static int *sec_out;
static fixed_t sec_box[4];

static void AddSector(const sector_t *s)
{
    const int i = (int)(s - sectors);
    for (int k = 0; k < sec_n; k++)
    {
        if (sec_out[k] == i)
        {
            return;
        }
    }
    if (sec_n >= 0 && sec_n < sec_room)
    {
        sec_out[sec_n++] = i;
    }
    else
    {
        sec_n = -1;
    }
}

static boolean PIT_ClipSector(line_t *ld)
{
    if (sec_n < 0)
    {
        return false;
    }
    if (sec_box[BOXRIGHT] <= ld->bbox[BOXLEFT] || sec_box[BOXLEFT] >= ld->bbox[BOXRIGHT] || sec_box[BOXTOP] <= ld->bbox[BOXBOTTOM]
        || sec_box[BOXBOTTOM] >= ld->bbox[BOXTOP] || P_BoxOnLineSide(sec_box, ld) != -1)
    {
        return true;
    }
    AddSector(ld->frontsector);
    if (ld->backsector)
    {
        AddSector(ld->backsector);
    }
    return true;
}

static int ClipSectors(fixed_t x, fixed_t y, fixed_t radius, int *out, int room)
{
    sec_out = out;
    sec_room = room;
    sec_n = 0;
    sec_box[BOXTOP] = y + radius;
    sec_box[BOXBOTTOM] = y - radius;
    sec_box[BOXRIGHT] = x + radius;
    sec_box[BOXLEFT] = x - radius;
    AddSector(R_PointInSubsector(x, y)->sector);
    const int xl = (sec_box[BOXLEFT] - bmaporgx) >> MAPBLOCKSHIFT, xh = (sec_box[BOXRIGHT] - bmaporgx) >> MAPBLOCKSHIFT;
    const int yl = (sec_box[BOXBOTTOM] - bmaporgy) >> MAPBLOCKSHIFT, yh = (sec_box[BOXTOP] - bmaporgy) >> MAPBLOCKSHIFT;
    validcount++;
    for (int bx = xl; bx <= xh; bx++)
    {
        for (int by = yl; by <= yh; by++)
        {
            P_BlockLinesIterator(bx, by, PIT_ClipSector);
        }
    }
    return sec_n;
}

static fixed_t Part(fixed_t d, int k)
{
    return (fixed_t)((long long)d * k / 256);
}

int latte_host_clip(int x, int y, int z, int dx, int dy, int *out)
{
    mobj_t *mo = players[consoleplayer].mo;
    if (gamestate != GS_LEVEL || !mo)
    {
        return 0;
    }
    clip_asking = true;
    const fixed_t keepx = mo->x, keepy = mo->y, keepz = mo->z;
    mo->z = z;
    int flags = 0;
    const line_t *along = NULL;
    int parts;
    mo->x = x;
    mo->y = y;
    const int went = Walk(mo, dx, dy, &parts);
    boolean done = went == parts;
    if (!done)
    {
        flags |= LATTE_CLIP_BLOCKED;
        const line_t *ld = blockline;
        // the contact, in 256ths of the step that failed
        const fixed_t bx = mo->x - x, by = mo->y - y;
        const fixed_t ex = (fixed_t)((long long)dx * (went + 1) / parts) - bx, ey = (fixed_t)((long long)dy * (went + 1) / parts) - by;
        int lo = 0, hi = 256;
        while (hi - lo > 1)
        {
            const int mid = (lo + hi) / 2;
            if (latte_query_move(mo, x + bx + Part(ex, mid), y + by + Part(ey, mid)))
            {
                lo = mid;
            }
            else
            {
                hi = mid;
                ld = blockline;
            }
        }
        // a 256th short, so a unit's rounding never refuses the slide
        lo = lo > 0 ? lo - 1 : 0;
        fixed_t cx = bx + Part(ex, lo), cy = by + Part(ey, lo);
        if (ld && (ld->dx | ld->dy))
        {
            const double lx = ld->dx, ly = ld->dy;
            const double t = ((double)(dx - cx) * lx + (double)(dy - cy) * ly) / (lx * lx + ly * ly);
            fixed_t sdx = (fixed_t)(t * lx), sdy = (fixed_t)(t * ly);
            for (int k = 0; k < 5 && (sdx | sdy) && !done; k++, sdx /= 2, sdy /= 2)
            {
                done = WalkFrom(mo, x, y, cx + sdx, cy + sdy);
            }
            along = done ? ld : NULL;
        }
        if (!done && dy != cy)
        {
            done = WalkFrom(mo, x, y, cx, dy);
        }
        if (!done && dx != cx)
        {
            done = WalkFrom(mo, x, y, dx, cy);
        }
        if (!done && (cx | cy))
        {
            done = WalkFrom(mo, x, y, cx, cy);
        }
        if (done)
        {
            flags |= LATTE_CLIP_SLID;
        }
    }
    const fixed_t rx = done ? mo->x : x, ry = done ? mo->y : y;
    mo->x = rx;
    mo->y = ry;
    fixed_t floorz, ceilingz;
    latte_query_move(mo, rx, ry);
    latte_query_heights(&floorz, &ceilingz);
    mo->x = keepx;
    mo->y = keepy;
    mo->z = keepz;
    out[0] = rx;
    out[1] = ry;
    out[2] = floorz;
    out[3] = ceilingz;
    out[4] = flags;
    out[5] = mo->radius;
    out[6] = mo->height;
    out[8] = along ? along->dx : 0;
    out[9] = along ? along->dy : 0;
    const int n = ClipSectors(rx, ry, mo->radius, out + 10, LATTE_CLIP_SECTOR_ROOM);
    out[7] = n;
    clip_asking = false;
    return 10 + MAX(n, 0);
}

#define NOTES 8
static struct
{
    int kind, epoch;
    char path[2048];
} notes[NOTES];
static int note_seq;
static SDL_SpinLock note_lock;

static void Note(int kind, const char *path)
{
    SDL_LockSpinlock(&note_lock);
    const int seq = ++note_seq;
    notes[seq % NOTES].kind = kind;
    notes[seq % NOTES].epoch = latte_level_epoch;
    const size_t len = strlen(path);
    if (len < sizeof(notes[0].path))
    {
        memcpy(notes[seq % NOTES].path, path, len + 1);
    }
    else
    {
        notes[seq % NOTES].path[0] = 0; // too long: a path the host does not use
    }
    SDL_UnlockSpinlock(&note_lock);
}

void latte_host_saved(const char *path)
{
    Note(LATTE_NOTE_SAVED, path);
}

void latte_host_loaded(const char *path)
{
    Note(LATTE_NOTE_LOADED, path);
}

int latte_host_save_notes(void)
{
    SDL_LockSpinlock(&note_lock);
    const int n = note_seq;
    SDL_UnlockSpinlock(&note_lock);
    return n;
}

int latte_host_save_note(int after, int *out3, char *path, int cap)
{
    int len = -1;
    SDL_LockSpinlock(&note_lock);
    const int seq = MAX(after + 1, note_seq - NOTES + 1);
    if (seq <= note_seq && cap > 0)
    {
        const char *p = notes[seq % NOTES].path;
        len = (int) strlen(p);
        if (len >= cap)
        {
            len = 0;
        }
        memcpy(path, p, len);
        path[len] = 0;
        out3[0] = seq;
        out3[1] = notes[seq % NOTES].kind;
        out3[2] = notes[seq % NOTES].epoch;
    }
    SDL_UnlockSpinlock(&note_lock);
    return len;
}
