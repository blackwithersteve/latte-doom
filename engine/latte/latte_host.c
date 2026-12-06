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
static struct { int seq, x, y, above, angle, pitch, fresh, gen, standing; } post = {.seq = -1, .gen = -1}, spot;
static int post_buttons, post_shield, post_weapon;
static int post_guard[7], post_limits[2];
static volatile int drive;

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

extern boolean latte_replay_steve(void), latte_replay_steve_playing(void);
extern int latte_replay_drive(void), latte_rules(void);
extern void latte_replay_put(int kind, const int *v, int n);
extern int latte_replay_get(int kind, int *v, int most);
extern void latte_replay_carry_taken(void);

static boolean Driving(void)
{
    return latte_replay_steve_playing() ? latte_replay_drive() : drive;
}

static boolean Barred(void)
{
    return (demoplayback || demorecording) && !latte_replay_steve();
}

boolean latte_host_barred(void)
{
    return Barred();
}

int latte_host_drive_now(void)
{
    return drive;
}

void latte_set_host_drive(int on)
{
    drive = on != 0;
    SDL_LockSpinlock(&post_lock);
    post_strike_n = 0;
    post_damage_n = 0;
    post_fell_n = 0;
    post_mend_n = 0;
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_strike(int damage, int range, int angle, int pitch, int eye)
{
    SDL_LockSpinlock(&post_lock);
    if (drive && post_strike_n < MAX_STRIKES && damage > 0)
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
    if (drive && post_damage_n < MAX_DAMAGES && id > 0 && damage >= 0)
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
    if (drive && post_fell_n < MAX_FELLS && id > 0)
    {
        post_fells[post_fell_n++] = id;
    }
    SDL_UnlockSpinlock(&post_lock);
}

void latte_post_host_mend(int epoch, int kind, int amount)
{
    SDL_LockSpinlock(&post_lock);
    if (drive && amount > 0 && kind >= LATTE_MEND_HEAL && kind <= LATTE_MEND_HARM)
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

void latte_post_host_spot(int seq, int x, int y, int above, int angle, int pitch, int buttons, int gen)
{
    SDL_LockSpinlock(&post_lock);
    post.seq = seq;
    post.gen = gen;
    post.x = x;
    post.y = y;
    post.above = MAX(above, 0);
    post.angle = angle;
    post.pitch = pitch;
    post_buttons = buttons;
    post.fresh = 1;
    SDL_UnlockSpinlock(&post_lock);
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
    post_limits[0] = CLAMP(vitality, 0, 6);
    post_limits[1] = CLAMP(plating, 0, 6);
    SDL_UnlockSpinlock(&post_lock);
}

#define MAX_EVENTS 64
static int host_events[MAX_EVENTS * LATTE_HOST_EVENT_INTS];
static int eventcount;
static SDL_SpinLock event_lock;

static void Event(int kind, int a, int b, const mobj_t *at)
{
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

void latte_post_host_standing(int standing)
{
    SDL_LockSpinlock(&post_lock);
    post.standing = standing;
    SDL_UnlockSpinlock(&post_lock);
}

mobj_t *latte_host_mo;
static player_t *latched;
static int latched_tic = -1;
static int teleport_seq = -1;
static int fog_seq = -1;
static int teleport_gen, ring_lo = 1, tele_epoch = -1;
static int tele_ring[LATTE_TELE_RING * LATTE_TELE_INTS];
static int mark_tic = -1, mark_kinds;
static const mobj_t *latched_body;
static int latched_epoch = -1;
extern int latte_level_epoch;
static fixed_t push_x, push_y, push_ox, push_oy, push_left_x, push_left_y;
static mobj_t *push_mo;
static fixed_t carry_x, carry_y;
static mobj_t *flight_mo;
static fixed_t entry_momz;
static boolean push_from_floor;
static int land_seq = -1;
static int res[LATTE_HOST_RESULT_INTS];
static int res_flags;

static boolean Allowed(const player_t *player)
{
    if (player != &players[consoleplayer] || netgame || (demorecording && !latte_replay_steve()))
    {
        return false;
    }
    return Driving() && !Barred();
}

static boolean Live(const player_t *player)
{
    return Driving() && player == &players[consoleplayer] && !netgame && !Barred();
}

boolean latte_host_live(void)
{
    return Live(&players[consoleplayer]);
}

static boolean SteveBody(const mobj_t *mo)
{
    return mo && mo == players[consoleplayer].mo && Live(&players[consoleplayer]) && latte_rules() >= 1;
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
    Event(LATTE_HOST_EVENT_PICKUP, kind, (special->flags & MF_DROPPED ? 1 : 0) | (custom ? 2 : 0), special);
    P_RemoveMobj(special);
    return true;
}

static int vitality, plating;
static int guard[7];

int latte_host_health_cap(const player_t *player, int doom)
{
    return Live(player) ? doom + 25 * vitality : doom;
}

int latte_host_armor_cap(const player_t *player, int doom)
{
    return Live(player) ? doom + 50 * plating : doom;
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

static int PostShield(void)
{
    int up;
    if (latte_replay_steve_playing())
    {
        return latte_replay_get(LATTE_REC_SHIELD, &up, 1) == 1 ? up : 0;
    }
    SDL_LockSpinlock(&post_lock);
    up = post_shield;
    SDL_UnlockSpinlock(&post_lock);
    latte_replay_put(LATTE_REC_SHIELD, &up, 1);
    return up;
}

static int PostSeq(int fallback)
{
    int seq;
    if (latte_replay_steve_playing())
    {
        return latte_replay_get(LATTE_REC_SEQ, &seq, 1) == 1 ? seq : fallback;
    }
    SDL_LockSpinlock(&post_lock);
    seq = post.seq;
    SDL_UnlockSpinlock(&post_lock);
    latte_replay_put(LATTE_REC_SEQ, &seq, 1);
    return seq;
}

boolean latte_host_blocks(const mobj_t *target, const mobj_t *inflictor, const mobj_t *source, int damage)
{
    const mobj_t *from = inflictor ? inflictor : source;
    if (!target->player || !Live(target->player) || !from || from == target || damage >= 10000)
    {
        return false;
    }
    const int up = PostShield();
    const angle_t a = R_PointToAngle2(target->x, target->y, from->x, from->y) - target->angle;
    if (!up || (a > ANG90 && a < ANG270))
    {
        return false;
    }
    Event(LATTE_HOST_EVENT_BLOCKED, damage, from->type, from);
    return true;
}

boolean latte_host_voice(mobj_t *mo, boolean died)
{
    if (!mo->player || mo->player->mo != mo || !Live(mo->player))
    {
        return false;
    }
    Event(died ? LATTE_HOST_EVENT_DIED : LATTE_HOST_EVENT_HURT, mo->health, 0, mo);
    return true;
}

void latte_host_killed(const mobj_t *source, const mobj_t *target)
{
    if (source && source->player && Live(source->player) && (target->flags & MF_COUNTKILL))
    {
        Event(LATTE_HOST_EVENT_KILL, target->type, target->info->spawnhealth, target);
    }
}

// the same on every replay
static int PlaceOf(const mobj_t *mo)
{
    int i = 0;
    for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 == (actionf_p1)P_MobjThinker)
        {
            if ((const mobj_t *)th == mo)
            {
                return i;
            }
            i++;
        }
    }
    return -1;
}

static boolean Tree(const mobj_t *mo)
{
    return mo->sprite == SPR_TRE1 || mo->sprite == SPR_TRE2;
}

static mobj_t *ThingAt(int place)
{
    int i = 0;
    for (thinker_t *th = thinkercap.next; th != &thinkercap && place >= 0; th = th->next)
    {
        if (th->function.p1 == (actionf_p1)P_MobjThinker && i++ == place)
        {
            return (mobj_t *)th;
        }
    }
    return NULL;
}

int latte_blast_now, latte_fire_now, latte_shot_now; // set while p_map.c's blast or hitscan, or the Archvile's flame, runs
int latte_host_raw; // set while a lethal Minecraft hurt, its armour applied, runs
static boolean restate = true;

void latte_host_restate(void)
{
    restate = true;
}

void latte_host_guard_reset(void)
{
    memset(guard, 0, sizeof(guard));
    vitality = plating = 0;
}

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
    if (damage <= 0 || !player || player != &players[consoleplayer] || !Live(player) || damage >= 1000 || mod == MOD_Telefrag
        || latte_host_raw)
    {
        return damage;
    }
    const int kind = Kind(inflictor, source, mod);
    Event(LATTE_HOST_EVENT_STRUCK, damage, kind, player->mo);
    double mc = damage / 5.0;
    const double armor = guard[0], tough = guard[1];
    if (armor > 0)
    {
        const double g = CLAMP(armor - mc / (2.0 + tough / 4.0), armor * 0.2, 20.0);
        mc *= 1.0 - g / 25.0;
    }
    if (guard[6] > 0)
    {
        mc *= MAX(0, 25 - guard[6] * 5) / 25.0;
    }
    const int epf = guard[2] + (kind & LATTE_GUARD_PROJECTILE ? guard[3] : 0) + (kind & LATTE_GUARD_BLAST ? guard[4] : 0)
        + (kind & LATTE_GUARD_FIRE ? guard[5] : 0);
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

boolean latte_host_latch(player_t *player)
{
    if (!Allowed(player))
    {
        return false;
    }
    latched = player;
    latched_tic = gametic;
    const boolean replayed = latte_replay_steve_playing();
    if (replayed)
    {
        int v[9];
        if (latte_replay_get(LATTE_REC_SPOT, v, 9) == 9)
        {
            spot.seq = v[0];
            spot.x = v[1];
            spot.y = v[2];
            spot.above = v[3];
            spot.angle = v[4];
            spot.pitch = v[5];
            spot.fresh = v[6];
            spot.gen = v[7];
            spot.standing = v[8];
        }
        else
        {
            spot.fresh = 0;
        }
    }
    else
    {
        SDL_LockSpinlock(&post_lock);
        spot = post;
        post.fresh = 0;
        SDL_UnlockSpinlock(&post_lock);
        const int v[9] = {spot.seq, spot.x, spot.y, spot.above, spot.angle, spot.pitch, spot.fresh, spot.gen, spot.standing};
        latte_replay_put(LATTE_REC_SPOT, v, 9);
    }
    if (replayed)
    {
        int v[7];
        if (latte_replay_get(LATTE_REC_GUARD, v, 7) == 7)
        {
            memcpy(guard, v, sizeof(guard));
        }
        if (latte_replay_get(LATTE_REC_LIMITS, v, 2) == 2)
        {
            vitality = v[0];
            plating = v[1];
        }
    }
    else
    {
        int g[7], l[2];
        SDL_LockSpinlock(&post_lock);
        memcpy(g, post_guard, sizeof(g));
        memcpy(l, post_limits, sizeof(l));
        SDL_UnlockSpinlock(&post_lock);
        if (restate || memcmp(g, guard, sizeof(g)))
        {
            memcpy(guard, g, sizeof(guard));
            latte_replay_put(LATTE_REC_GUARD, guard, 7);
        }
        if (restate || l[0] != vitality || l[1] != plating)
        {
            vitality = l[0];
            plating = l[1];
            latte_replay_put(LATTE_REC_LIMITS, l, 2);
        }
        restate = false;
    }
    res_flags = LATTE_HOST_LATCHED;
    if (player->mo != latched_body || latte_level_epoch != latched_epoch)
    {
        latched_epoch = latte_level_epoch;
        latched_body = player->mo;
        teleport_seq = MAX(spot.seq, teleport_seq);
        fog_seq = MAX(spot.seq, fog_seq);
    }
    boolean by_gen = spot.gen >= 0;
    if (spot.fresh && (by_gen ? spot.seq <= fog_seq || spot.gen < teleport_gen : spot.seq <= teleport_seq))
    {
        spot.fresh = 0;
        res_flags |= LATTE_HOST_STALE;
    }
    if (spot.fresh)
    {
        player->mo->angle = (angle_t)spot.angle;
        player->pitch = spot.pitch;
    }
    int strikes[MAX_STRIKES][5], damages[MAX_DAMAGES][2];
    int n = 0, nd = 0;
    mobj_t *hit[MAX_DAMAGES];
    if (replayed)
    {
        while (n < MAX_STRIKES && latte_replay_get(LATTE_REC_STRIKE, strikes[n], 5) == 5)
        {
            n++;
        }
        while (nd < MAX_DAMAGES && latte_replay_get(LATTE_REC_DAMAGE, damages[nd], 2) == 2)
        {
            hit[nd] = ThingAt(damages[nd][0]);
            nd++;
        }
    }
    else
    {
        SDL_LockSpinlock(&post_lock);
        n = post_strike_n;
        nd = post_damage_n;
        memcpy(strikes, post_strikes, sizeof(strikes));
        memcpy(damages, post_damages, sizeof(damages));
        post_strike_n = 0;
        post_damage_n = 0;
        SDL_UnlockSpinlock(&post_lock);
        for (int i = 0; i < n; i++)
        {
            latte_replay_put(LATTE_REC_STRIKE, strikes[i], 5);
        }
        for (int i = 0; i < nd; i++)
        {
            hit[i] = ThingNamed(damages[i][0]);
            const int v[2] = {hit[i] ? PlaceOf(hit[i]) : -1, damages[i][1]};
            latte_replay_put(LATTE_REC_DAMAGE, v, 2);
        }
    }
    // all found before any is removed
    mobj_t *felled[MAX_FELLS];
    int nf = 0;
    if (replayed)
    {
        int place;
        while (nf < MAX_FELLS && latte_replay_get(LATTE_REC_FELL, &place, 1) == 1)
        {
            felled[nf++] = ThingAt(place);
        }
    }
    else
    {
        int ids[MAX_FELLS];
        SDL_LockSpinlock(&post_lock);
        const int n_ids = post_fell_n;
        memcpy(ids, post_fells, sizeof(ids));
        post_fell_n = 0;
        SDL_UnlockSpinlock(&post_lock);
        for (int i = 0; i < n_ids; i++)
        {
            mobj_t *mo = ThingNamed(ids[i]);
            if (mo && Tree(mo))
            {
                const int place = PlaceOf(mo);
                latte_replay_put(LATTE_REC_FELL, &place, 1);
                felled[nf++] = mo;
            }
        }
    }
    for (int i = 0; i < nf; i++)
    {
        if (felled[i] && Tree(felled[i]))
        {
            Event(LATTE_HOST_EVENT_FELLED, felled[i]->sprite == SPR_TRE1 ? 1 : 2, 0, felled[i]);
            P_RemoveMobj(felled[i]);
        }
    }
    int mends[MAX_MENDS][2];
    int nm = 0;
    if (replayed)
    {
        while (nm < MAX_MENDS && latte_replay_get(LATTE_REC_MEND, mends[nm], 2) == 2)
        {
            nm++;
        }
    }
    else
    {
        int posted[MAX_MENDS][3];
        SDL_LockSpinlock(&post_lock);
        const int n_posted = post_mend_n;
        memcpy(posted, post_mends, sizeof(posted));
        post_mend_n = 0;
        SDL_UnlockSpinlock(&post_lock);
        for (int i = 0; i < n_posted; i++)
        {
            if (posted[i][0] == latte_level_epoch)
            {
                mends[nm][0] = posted[i][1];
                mends[nm][1] = posted[i][2];
                latte_replay_put(LATTE_REC_MEND, mends[nm], 2);
                nm++;
            }
        }
    }
    if (player->playerstate == PST_LIVE)
    {
        for (int i = 0; i < nm; i++)
        {
            Mend(player, mends[i][0], mends[i][1]);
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
    if (!drive || netgame || demoplayback || (demorecording && !latte_replay_steve()))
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
    if (!drive || netgame || demoplayback || (demorecording && !latte_replay_steve()))
    {
        return 0;
    }
    SDL_LockSpinlock(&post_lock);
    const int key = post_weapon;
    post_weapon = 0;
    SDL_UnlockSpinlock(&post_lock);
    return key;
}

static fixed_t ClampMove(long long d)
{
    return d > MAXMOVE ? MAXMOVE : d < -MAXMOVE ? -MAXMOVE : (fixed_t)d;
}

#define MC_RADIUS 629146 // 9.6 * FRACUNIT, rounded
#define MC_HEIGHT (48 * FRACUNIT)
#define BOX_STEP (24 * FRACUNIT)
#define STEVE_STEP (8 * FRACUNIT)

// P_XYMovement's step count for Steve, short enough to touch every walk-over line; 0: stock
int latte_host_steps(const mobj_t *mo, fixed_t xmove, fixed_t ymove)
{
    if (mo->radius != MC_RADIUS || mo != players[consoleplayer].mo)
    {
        return 0;
    }
    const fixed_t most = MAX(abs(xmove), abs(ymove));
    return most > STEVE_STEP ? (most + STEVE_STEP - 1) / STEVE_STEP : 0;
}

// the rest of the walk would go the unturned way, back over the line
boolean latte_host_teleport_ends(const mobj_t *mo)
{
    return mo == latte_host_mo;
}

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

static int box_version;

int latte_set_block_boxes(int epoch, const int *boxes, int n)
{
    if (latte_replay_steve_playing())
    {
        return n;
    }
    box_version++;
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

int latte_host_box_version(void)
{
    return box_epoch == latte_level_epoch ? box_version : -1 - box_version;
}

int latte_host_box_list(int *out)
{
    if (box_epoch != latte_level_epoch)
    {
        return 0;
    }
    memcpy(out, box_v, sizeof(int) * LATTE_BOX_INTS * box_n);
    return box_n;
}

void latte_host_box_replay(const int *boxes, int n)
{
    if (n > 0 || box_n > 0)
    {
        box_refresh = true;
    }
    memcpy(box_v, boxes, sizeof(int) * LATTE_BOX_INTS * n);
    box_n = n;
    box_epoch = latte_level_epoch;
}

static boolean BoxesStand(void)
{
    return box_n > 0 && box_epoch == latte_level_epoch && gamestate == GS_LEVEL && !Driving() && !netgame && !Barred();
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

// epoch too: a new level's marine may reuse the old one's address
static boolean BoxesFor(const mobj_t *thing)
{
    return !clip_asking && box_epoch == latte_level_epoch && thing == players[consoleplayer].mo;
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
    if (latte_rules() >= 1)
    {
        return latte_grid_cover(x0, y0, z0, x1, y1, z1);
    }
    if (box_epoch != latte_level_epoch || !Live(&players[consoleplayer]))
    {
        return INT_MAX;
    }
    const double p[3] = {x0, y0, z0}, d[3] = {(double)x1 - x0, (double)y1 - y0, (double)z1 - z0};
    double first = 2;
    for (int i = 0; i < box_n; i++)
    {
        const fixed_t *b = &box_v[i * LATTE_BOX_INTS];
        const double mn[3] = {b[0], b[1], b[4]}, mx[3] = {b[2], b[3], b[5]};
        double lo = 0, hi = 1;
        for (int k = 0; k < 3 && lo < hi; k++)
        {
            if (d[k] == 0)
            {
                hi = p[k] <= mn[k] || p[k] >= mx[k] ? 0 : hi;
                continue;
            }
            const double t1 = (mn[k] - p[k]) / d[k], t2 = (mx[k] - p[k]) / d[k];
            lo = MAX(MIN(t1, t2), lo);
            hi = MIN(MAX(t1, t2), hi);
        }
        first = lo < hi && lo < first ? lo : first;
    }
    return first > 1 ? INT_MAX : (fixed_t)(first * FRACUNIT);
}

boolean latte_box_hit(const mobj_t *mo, fixed_t x, fixed_t y)
{
    if (latte_rules() >= 1)
    {
        return latte_grid_hit(mo, x, y);
    }
    for (int i = 0; box_epoch == latte_level_epoch && Live(&players[consoleplayer]) && i < box_n; i++)
    {
        const fixed_t *b = &box_v[i * LATTE_BOX_INTS];
        if (b[4] < mo->z + mo->height && b[5] > mo->z && Overlap(b, x, y, mo->radius))
        {
            return true;
        }
    }
    return false;
}

int latte_box_exposed(const mobj_t *spot, const mobj_t *thing, int damage)
{
    extern void latte_grid_body(const mobj_t *mo, fixed_t *radius, fixed_t *height);
    fixed_t r = thing->radius, h = thing->height;
    if (latte_rules() >= 1)
    {
        if (BoxesFor(thing))
        {
            r = BoxRadius(thing);
            h = BoxHeight(thing);
        }
        else
        {
            latte_grid_body(thing, &r, &h);
        }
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
    if (mo != latte_box_mo || !BoxesFor(mo))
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
    if (mo != latte_box_mo || !BoxesFor(mo))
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
    if (!box_refresh || mobj != players[consoleplayer].mo || netgame || Barred())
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
    if (!player || player->mo != mo || player != &players[consoleplayer] || player->playerstate != PST_LIVE)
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

void latte_host_begin(mobj_t *mobj)
{
    Body(mobj);
    BoxRefresh(mobj);
    latte_grid_refresh(mobj);
    if (!latched || mobj != latched->mo || latched_tic != gametic)
    {
        return;
    }
    latte_host_mo = mobj;
    res[LATTE_HOST_PUSHX] = mobj->momx;
    res[LATTE_HOST_PUSHY] = mobj->momy;
    res[LATTE_HOST_PUSHZ] = mobj->momz;
    push_x = mobj->momx;
    push_y = mobj->momy;
    push_left_x = push_left_y = 0;
    entry_momz = mobj->momz;
    if (flight_mo != mobj)
    {
        flight_mo = NULL;
    }
    boolean stale = spot.fresh && mark_tic == gametic;
    if (stale)
    {
        spot.fresh = 0;
        res_flags |= LATTE_HOST_STALE;
    }
    boolean carry = spot.fresh;
    if (carry)
    {
        spot.x += carry_x;
        spot.y += carry_y;
    }
    if (spot.fresh)
    {
        const long long dx = (long long)spot.x - mobj->x, dy = (long long)spot.y - mobj->y;
        mobj->momx = ClampMove(dx);
        mobj->momy = ClampMove(dy);
        if (mobj->momx != dx || mobj->momy != dy)
        {
            res_flags |= LATTE_HOST_CLAMPED;
        }
    }
    else
    {
        mobj->momx = mobj->momy = 0;
    }
    mobj->momz = 0;
}

static boolean FogThisTic(void)
{
    return mark_tic == gametic && (mark_kinds & (1 << LATTE_TELE_FOG)) != 0;
}

static void RingSync(void)
{
    if (tele_epoch != latte_level_epoch)
    {
        tele_epoch = latte_level_epoch;
        ring_lo = teleport_gen + 1;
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
    if (!mo->player || mo != players[consoleplayer].mo)
    {
        return; // never a voodoo doll
    }
    RingSync();
    teleport_gen++;
    if (mark_tic != gametic)
    {
        mark_tic = gametic;
        mark_kinds = 0;
    }
    mark_kinds |= 1 << kind;
    int *r = &tele_ring[(teleport_gen % LATTE_TELE_RING) * LATTE_TELE_INTS];
    r[LATTE_TELE_GEN] = teleport_gen;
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
        return;
    }
    Turn(t, carry_x, carry_y, &carry_x, &carry_y);
    if (mo == push_mo)
    {
        Map(t, push_ox, push_oy, &push_ox, &push_oy);
    }
    else if (mo == latte_host_mo)
    {
        const fixed_t x = push_x, y = push_y;
        push_x = FixedMul(x, t->c) - FixedMul(y, t->s);
        push_y = FixedMul(y, t->c) + FixedMul(x, t->s);
    }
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
    RingSync();
    const int held = MAX(teleport_gen - LATTE_TELE_RING + 1, ring_lo);
    int first = after_gen + 1;
    if (after_gen < 0)
    {
        first = held;
    }
    else if (first < held && first <= teleport_gen)
    {
        return -1;
    }
    int n = 0;
    for (int g = first; g <= teleport_gen && (n + 1) * LATTE_TELE_INTS <= cap; g++, n++)
    {
        memcpy(out + n * LATTE_TELE_INTS, &tele_ring[(g % LATTE_TELE_RING) * LATTE_TELE_INTS], sizeof(int) * LATTE_TELE_INTS);
    }
    return n;
}

int latte_host_teleport_gen(void)
{
    return teleport_gen;
}

boolean latte_host_push(mobj_t *mobj)
{
    if (mobj != latte_host_mo || !(push_x | push_y) || FogThisTic())
    {
        return false;
    }
    push_mo = mobj;
    latte_host_mo = NULL;
    push_ox = mobj->x;
    push_oy = mobj->y;
    push_from_floor = mobj->z <= mobj->floorz;
    mobj->momx = push_x;
    mobj->momy = push_y;
    return true;
}

int latte_host_take_carry(int *out)
{
    out[0] = carry_x;
    out[1] = carry_y;
    carry_x = carry_y = 0;
    latte_replay_carry_taken();
    return 2;
}

void latte_host_carry_reset(void)
{
    carry_x = carry_y = 0;
}

// in Woof's keyframes (kf_memory.c), for rewinds
typedef struct
{
    int teleport_seq, fog_seq, teleport_gen, ring_lo, tele_epoch, latched_epoch, land_seq;
    fixed_t carry_x, carry_y;
    const mobj_t *latched_body;
    mobj_t *flight_mo;
    int tele_ring[LATTE_TELE_RING * LATTE_TELE_INTS];
    int guard[7], vitality, plating;
} keep_t;

size_t latte_host_keep_size(void)
{
    return sizeof(keep_t);
}

void latte_host_keep(void *out)
{
    keep_t k = {teleport_seq, fog_seq, teleport_gen, ring_lo, tele_epoch, latched_epoch, land_seq, carry_x, carry_y,
                latched_body, flight_mo};
    memcpy(k.tele_ring, tele_ring, sizeof(tele_ring));
    memcpy(k.guard, guard, sizeof(guard));
    k.vitality = vitality;
    k.plating = plating;
    memcpy(out, &k, sizeof(k));
}

void latte_host_restore(const void *in)
{
    keep_t k;
    memcpy(&k, in, sizeof(k));
    teleport_seq = k.teleport_seq;
    fog_seq = k.fog_seq;
    teleport_gen = k.teleport_gen;
    ring_lo = k.ring_lo;
    tele_epoch = k.tele_epoch;
    latched_epoch = k.latched_epoch;
    land_seq = k.land_seq;
    carry_x = k.carry_x;
    carry_y = k.carry_y;
    latched_body = k.latched_body;
    flight_mo = k.flight_mo;
    memcpy(tele_ring, k.tele_ring, sizeof(tele_ring));
    memcpy(guard, k.guard, sizeof(guard));
    vitality = k.vitality;
    plating = k.plating;
}

void latte_host_refused(mobj_t *mo)
{
    (void)mo;
    res_flags |= LATTE_HOST_REFUSED;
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

void latte_host_z(mobj_t *mobj)
{
    boolean pushed_off = false;
    if (mobj == push_mo)
    {
        latte_host_mo = mobj;
        push_mo = NULL;
        if (spot.standing && mobj->z > mobj->floorz)
        {
            BlockFriction(mobj);
        }
        push_left_x = mobj->momx;
        push_left_y = mobj->momy;
        carry_x += mobj->x - push_ox;
        carry_y += mobj->y - push_oy;
        pushed_off = push_from_floor && mobj->z > mobj->floorz;
        push_from_floor = false;
    }
    boolean flight = mobj == latte_host_mo && (flight_mo == mobj || entry_momz != 0 || pushed_off);
    if (flight)
    {
        flight_mo = mobj;
        mobj->momz = entry_momz;
        return;
    }
    if (mobj != latte_host_mo)
    {
        return;
    }
    if (spot.fresh)
    {
        const long long want = (long long)mobj->floorz + (spot.seq <= land_seq ? 0 : spot.above);
        const long long top = (long long)mobj->ceilingz - mobj->height;
        const long long z = want > top ? MAX(top, mobj->floorz) : want;
        mobj->momz = (fixed_t)(z - mobj->z);
    }
    else
    {
        mobj->momz = 0;
    }
}

void latte_host_end(mobj_t *mobj)
{
    if (mobj != latte_host_mo)
    {
        return;
    }
    latte_host_mo = NULL;
    mobj->momx = push_left_x;
    mobj->momy = push_left_y;
    push_left_x = push_left_y = 0;
    if (flight_mo == mobj && (mobj->z > mobj->floorz || mobj->momz > 0))
    {
        res_flags |= LATTE_HOST_FLYING;
    }
    else
    {
        if (flight_mo == mobj)
        {
            land_seq = MAX(spot.seq, land_seq);
            land_seq = MAX(PostSeq(spot.seq), land_seq);
        }
        flight_mo = NULL;
        mobj->momz = 0;
    }
    if (latched && latched->mo == mobj)
    {
        latched->momx = latched->momy = 0;
    }
    const boolean fog = FogThisTic();
    if (mark_tic == gametic)
    {
        res_flags |= LATTE_HOST_TELEPORTED;
        const int seq = MAX(PostSeq(spot.seq), spot.seq);
        teleport_seq = MAX(seq, teleport_seq);
        if (fog)
        {
            fog_seq = MAX(seq, fog_seq);
        }
    }
    else if (spot.fresh && !(res_flags & LATTE_HOST_REFUSED) && mobj->x == spot.x && mobj->y == spot.y)
    {
        res_flags |= LATTE_HOST_MOVED;
    }
    if (fog || (res_flags & LATTE_HOST_REFUSED))
    {
        carry_x = carry_y = 0;
    }
    if (fog)
    {
        flight_mo = NULL;
        mobj->momz = 0;
        res_flags &= ~LATTE_HOST_FLYING;
    }
    res[LATTE_HOST_SEQ] = spot.fresh ? spot.seq : -1;
    res[LATTE_HOST_GAMETIC] = gametic;
    res[LATTE_HOST_FLAGS] = res_flags;
    res[LATTE_HOST_X] = mobj->x;
    res[LATTE_HOST_Y] = mobj->y;
    res[LATTE_HOST_Z] = mobj->z;
    res[LATTE_HOST_FLOORZ] = mobj->floorz;
    res[LATTE_HOST_CEILINGZ] = mobj->ceilingz;
    res[LATTE_HOST_ANGLE] = (int)mobj->angle;
    res[LATTE_HOST_TELEPORT_SEQ] = teleport_seq;
    res[LATTE_HOST_REACTION] = mobj->reactiontime;
    res[LATTE_HOST_TELEPORT_GEN] = teleport_gen;
    latched = NULL;
}

int latte_host_result(int *out, int cap)
{
    const int n = MIN(cap, LATTE_HOST_RESULT_INTS);
    memcpy(out, res, sizeof(int) * n);
    return n;
}

boolean latte_query;

static boolean Walk(mobj_t *mo, fixed_t dx, fixed_t dy)
{
    fixed_t xmove = ClampMove(dx), ymove = ClampMove(dy);
    if (!(xmove | ymove))
    {
        return true;
    }
    do
    {
        fixed_t px, py;
        const int parts = latte_host_steps(mo, xmove, ymove);
        if (parts)
        {
            px = mo->x + xmove / parts;
            py = mo->y + ymove / parts;
            xmove -= xmove / parts;
            ymove -= ymove / parts;
        }
        else if (xmove > MAXMOVE / 2 || ymove > MAXMOVE / 2 || ((xmove < -MAXMOVE / 2 || ymove < -MAXMOVE / 2) && demo_version >= DV_MBF))
        {
            px = mo->x + xmove / 2;
            py = mo->y + ymove / 2;
            xmove >>= 1;
            ymove >>= 1;
        }
        else
        {
            px = mo->x + xmove;
            py = mo->y + ymove;
            xmove = ymove = 0;
        }
        boolean ok = latte_query_move(mo, px, py);
        if (!ok)
        {
            return false;
        }
        mo->x = px;
        mo->y = py;
    } while (xmove | ymove);
    return true;
}

static boolean WalkFrom(mobj_t *mo, fixed_t sx, fixed_t sy, fixed_t dx, fixed_t dy)
{
    mo->x = sx;
    mo->y = sy;
    return Walk(mo, dx, dy);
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
    boolean done = WalkFrom(mo, x, y, dx, dy);
    if (!done)
    {
        flags |= LATTE_CLIP_BLOCKED;
        const line_t *ld = blockline;
        int lo = 0, hi = 256;
        while (hi - lo > 1)
        {
            const int mid = (lo + hi) / 2;
            if (WalkFrom(mo, x, y, Part(dx, mid), Part(dy, mid)))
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
        const fixed_t cx = Part(dx, lo), cy = Part(dy, lo);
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
