// co-op: DOOM's lockstep, its tics carried by the host. On the engine's thread only.

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "d_event.h"
#include "d_main.h"
#include "d_loop.h"
#include "d_player.h"
#include "d_ticcmd.h"
#include "doomstat.h"
#include "g_game.h"
#include "i_system.h"
#include "m_fixed.h"
#include "m_io.h"
#include "m_misc.h"
#include "m_random.h"
#include "net_defs.h"
#include "p_enemy.h"
#include "p_map.h"
#include "p_maputl.h"
#include "p_mobj.h"
#include "p_setup.h"
#include "p_spec.h"
#include "p_tick.h"
#include "r_defs.h"
#include "r_state.h"
#include "s_sound.h"
#include "sounds.h"
#include "st_stuff.h"
#include "tables.h"
#include "z_zone.h"

boolean latte_coop;

static int coop_me, coop_mask;
static boolean coop_given;
static net_gamesettings_t coop_settings;

#define CMD_BYTES 12
#define RECORD_BYTES (CMD_BYTES + LATTE_HOST_RECORD_MAX)
// past this many unanswered records none is made
#define OWED_MOST 70
#define OUT_RECS 128
typedef struct
{
    int n;
    unsigned char b[RECORD_BYTES];
} record_t;
static record_t out[OUT_RECS];
static int out_first, out_n, owed;
// the server throws away what a player sends before the sets have them in
static boolean seated;

static record_t alone[BACKUPTICS];
// a late player goes on as before for this long, then stands
#define GOES_ON 12
#define SETS_AHEAD 100
typedef struct
{
    ticcmd_t cmd;
    int late;
} held_t;
static held_t last[MAXPLAYERS];

typedef struct
{
    int n;
    int mine;
    unsigned char *b;
    held_t before[MAXPLAYERS];
} set_t;
static set_t sets[BACKUPTICS];

#define HASHES 256
static struct
{
    int tic;
    unsigned int lo, hi;
} hashes[HASHES];

static unsigned char *loading;
static int loading_n;
static unsigned char *saved;
static int saved_n, saved_cap;

void D_ReceiveTic(ticcmd_t *ticcmds, boolean *players_mask);
void latte_coop_loop(int me, const boolean *ingame);
void latte_coop_loop_at(int tic);
int latte_coop_recvtic(void);
void latte_coop_save_game(char *name);
boolean latte_coop_load_game(const char *name);
int latte_host_record(unsigned char *buf, int cap);
void latte_host_deliver(int player, const unsigned char *in, int n);
void latte_teleported(mobj_t *mo, fixed_t pre_x, fixed_t pre_y, fixed_t pre_z, angle_t da);
void latte_host_pack(void (*out)(const void *v, int n));
void latte_host_unpack(void (*in)(void *v, int n));
void latte_grid_pack(void (*out)(const void *v, int n));
void latte_grid_unpack(void (*in)(void *v, int n));
int latte_grid_sum(void);
void latte_run_pack(void (*out)(const void *v, int n));
void latte_run_unpack(void (*in)(void *v, int n));
int latte_run_sum(void);
void latte_look_made(const ticcmd_t *cmd);
void latte_look_ran(void);
int latte_thing_names(int named);
extern int latte_level_epoch, latte_level_shift;

// as the last tic left them: what a menu changed since is this engine's alone
static byte rules[GAME_OPTION_SIZE];
static gameaction_t action;
static boolean ruled;

static unsigned char *Put16(unsigned char *p, int v)
{
    p[0] = v & 255;
    p[1] = (v >> 8) & 255;
    return p + 2;
}

static unsigned char *Put32(unsigned char *p, int v)
{
    p = Put16(p, v & 0xffff);
    return Put16(p, (v >> 16) & 0xffff);
}

static int Get16(const unsigned char *p)
{
    return (short)(p[0] | p[1] << 8);
}

static int Get32(const unsigned char *p)
{
    return (int)((unsigned)p[0] | (unsigned)p[1] << 8 | (unsigned)p[2] << 16 | (unsigned)p[3] << 24);
}

static void PutCmd(unsigned char *p, const ticcmd_t *c)
{
    p[0] = (unsigned char)c->forwardmove;
    p[1] = (unsigned char)c->sidemove;
    Put16(p + 2, c->angleturn);
    Put16(p + 4, c->consistancy);
    p[6] = c->chatchar;
    p[7] = c->buttons;
    Put16(p + 8, c->pitch);
    Put16(p + 10, c->ticangleturn);
}

static void GetCmd(const unsigned char *p, ticcmd_t *c)
{
    c->forwardmove = (signed char)p[0];
    c->sidemove = (signed char)p[1];
    c->angleturn = (short)Get16(p + 2);
    c->consistancy = (short)Get16(p + 4);
    c->chatchar = p[6];
    c->buttons = p[7];
    c->pitch = (short)Get16(p + 8);
    c->ticangleturn = (short)Get16(p + 10);
}

// net_gamesettings_t's order, after a version
#define SETTINGS_VERSION 0x4c544331 // "LTC1"
#define SETTINGS_INTS 16
#define SETTINGS_BYTES (4 + SETTINGS_INTS * 4 + NET_GAME_OPTION_SIZE)

static int *SettingsInt(net_gamesettings_t *s, int i)
{
    int *const f[SETTINGS_INTS] = {&s->ticdup, &s->extratics, &s->deathmatch, &s->episode, &s->nomonsters, &s->fast_monsters,
                                   &s->respawn_monsters, &s->map, &s->skill, &s->gameversion, &s->lowres_turn, &s->new_sync,
                                   &s->timelimit, &s->loadgame, &s->random, &s->demo_version};
    return f[i];
}

void latte_coop_begin(int me, int mask, const unsigned char *settings, int n)
{
    latte_coop = me >= 0 && me < MAXPLAYERS && mask;
    coop_me = me;
    coop_mask = mask & ((1 << MAXPLAYERS) - 1);
    coop_given = false;
    out_first = out_n = owed = 0;
    memset(last, 0, sizeof(last));
    free(loading);
    loading = NULL;
    saved_n = 0;
    for (int i = 0; i < HASHES; i++)
    {
        hashes[i].tic = -1;
    }
    if (!latte_coop || !settings || n != SETTINGS_BYTES || Get32(settings) != SETTINGS_VERSION)
    {
        return;
    }
    memset(&coop_settings, 0, sizeof(coop_settings));
    for (int i = 0; i < SETTINGS_INTS; i++)
    {
        *SettingsInt(&coop_settings, i) = Get32(settings + 4 + i * 4);
    }
    memcpy(coop_settings.options, settings + 4 + SETTINGS_INTS * 4, NET_GAME_OPTION_SIZE);
    coop_given = true;
}

int latte_coop_settings(unsigned char *buf, int cap)
{
    if (!latte_coop || cap < SETTINGS_BYTES)
    {
        return 0;
    }
    Put32(buf, SETTINGS_VERSION);
    for (int i = 0; i < SETTINGS_INTS; i++)
    {
        Put32(buf + 4 + i * 4, *SettingsInt(&coop_settings, i));
    }
    memcpy(buf + 4 + SETTINGS_INTS * 4, coop_settings.options, NET_GAME_OPTION_SIZE);
    return SETTINGS_BYTES;
}

boolean latte_coop_settings_in(net_gamesettings_t *settings)
{
    if (!latte_coop)
    {
        return false;
    }
    if (coop_given)
    {
        *settings = coop_settings;
    }
    else
    {
        coop_settings = *settings;
    }
    return true;
}

static void Look(void)
{
    int who = coop_me;
    for (int i = 0; !playeringame[who] && i < MAXPLAYERS; i++)
    {
        who = i;
    }
    if (consoleplayer != who)
    {
        consoleplayer = displayplayer = who;
        if (gamestate == GS_LEVEL && players[who].mo)
        {
            ST_Start();
        }
    }
    if (!playeringame[displayplayer])
    {
        displayplayer = who;
    }
}

void latte_coop_players(void)
{
    if (!latte_coop)
    {
        return;
    }
    boolean ingame[NET_MAXPLAYERS] = {0};
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        playeringame[i] = ingame[i] = (coop_mask >> i) & 1;
    }
    autostart = true;
    latte_coop_loop(coop_me, ingame);
    Look();
}

boolean latte_coop_there(void)
{
    return playeringame[coop_me] && consoleplayer == coop_me;
}

int latte_coop_unrun(void)
{
    int n = owed;
    for (int t = gametic + 1; t < latte_coop_recvtic(); t++)
    {
        n += sets[t % BACKUPTICS].mine;
    }
    return n;
}

void latte_coop_made(const ticcmd_t *cmd, int tic)
{
    record_t *r = &alone[tic % BACKUPTICS];
    if (latte_coop)
    {
        boolean in = seated;
        if (!in || owed >= OWED_MOST || out_n == OUT_RECS || !playeringame[coop_me])
        {
            return;
        }
        r = &out[(out_first + out_n) % OUT_RECS];
        out_n++;
        owed++;
    }
    latte_look_made(cmd);
    PutCmd(r->b, cmd);
    r->n = CMD_BYTES + latte_host_record(r->b + CMD_BYTES, LATTE_HOST_RECORD_MAX);
}

int latte_coop_take(unsigned char *buf, int cap)
{
    if (out_n == 0)
    {
        return 0;
    }
    const record_t *const r = &out[out_first];
    if (cap < r->n)
    {
        return -1;
    }
    memcpy(buf, r->b, r->n);
    out_first = (out_first + 1) % OUT_RECS;
    out_n--;
    return r->n;
}

// several commands as one: no turn and no press is lost
static void Join(ticcmd_t *all, const ticcmd_t *c)
{
    all->forwardmove = c->forwardmove;
    all->sidemove = c->sidemove;
    all->angleturn = (short)(all->angleturn + c->angleturn);
    all->ticangleturn = (short)(all->ticangleturn + c->ticangleturn);
    all->pitch = (short)(all->pitch + c->pitch);
    all->chatchar = c->chatchar ? c->chatchar : all->chatchar;
    if ((all->buttons | c->buttons) & BT_SPECIAL)
    {
        all->buttons = c->buttons & BT_SPECIAL ? c->buttons : all->buttons;
    }
    else if (c->buttons & BT_CHANGE)
    {
        all->buttons = (all->buttons & (BT_ATTACK | BT_USE)) | c->buttons;
    }
    else
    {
        all->buttons |= c->buttons;
    }
}

int latte_coop_put(const unsigned char *set, int n)
{
    if (!latte_coop || n < 1)
    {
        return -1;
    }
    if (loading || latte_coop_recvtic() - gametic >= SETS_AHEAD)
    {
        return 1;
    }
    ticcmd_t cmds[NET_MAXPLAYERS];
    boolean ingame[NET_MAXPLAYERS] = {0};
    int mine = 0;
    held_t before[MAXPLAYERS];
    memcpy(before, last, sizeof(before));
    memset(cmds, 0, sizeof(cmds));
    int at = 1;
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        if (!(set[0] >> i & 1))
        {
            memset(&last[i], 0, sizeof(last[i]));
            if (i == coop_me)
            {
                seated = false;
                out_n = owed = 0;
            }
            continue;
        }
        if (at >= n)
        {
            return -1;
        }
        ingame[i] = true;
        const int count = set[at++];
        for (int k = 0; k < count; k++)
        {
            const int len = at + 2 <= n ? Get16(set + at) & 0xffff : 0;
            at += 2;
            if (len < CMD_BYTES || at + len > n)
            {
                return -1;
            }
            ticcmd_t c;
            GetCmd(set + at, &c);
            Join(&cmds[i], &c);
            at += len;
        }
        if (count)
        {
            last[i].cmd = cmds[i];
            last[i].late = 0;
        }
        else if (last[i].late < GOES_ON)
        {
            last[i].late++;
            cmds[i].forwardmove = last[i].cmd.forwardmove;
            cmds[i].sidemove = last[i].cmd.sidemove;
            cmds[i].buttons = last[i].cmd.buttons & BT_SPECIAL ? 0 : last[i].cmd.buttons & BT_ATTACK;
        }
        // one player's pause or save is not everyone's
        if (cmds[i].buttons & BT_SPECIAL && (i != coop_me || (cmds[i].buttons & BT_SPECIALMASK) != BTS_SAVEGAME))
        {
            cmds[i].buttons = 0;
        }
        if (i == coop_me)
        {
            seated = true;
            owed -= count;
            mine = count;
        }
    }
    set_t *const t = &sets[latte_coop_recvtic() % BACKUPTICS];
    free(t->b);
    t->b = malloc(n);
    memcpy(t->b, set, n);
    t->n = n;
    t->mine = mine;
    memcpy(t->before, before, sizeof(before));
    D_ReceiveTic(cmds, ingame);
    return 0;
}

#define ROOM_RINGS 4

static boolean Fits(mobj_t *mo, fixed_t x, fixed_t y)
{
    const mobjflag_t picks = mo->flags & MF_PICKUP;
    mo->flags &= ~MF_PICKUP;
    const boolean ok = P_CheckPosition(mo, x, y) && tmceilingz - tmfloorz >= mo->height;
    mo->flags |= picks;
    return ok;
}

static void Stand(mobj_t *mo, fixed_t x, fixed_t y)
{
    extern fixed_t tmdropoffz;
    P_UnsetThingPosition(mo);
    mo->x = x;
    mo->y = y;
    P_SetThingPosition(mo);
    Fits(mo, x, y);
    mo->z = mo->floorz = tmfloorz;
    mo->ceilingz = tmceilingz;
    mo->dropoffz = tmdropoffz;
    mo->interp = false;
}

static void Fog(const mobj_t *mo)
{
    S_StartSound(P_SpawnMobj(mo->x, mo->y, mo->z + 32 * FRACUNIT, MT_TFOG), sfx_telept);
}

void latte_coop_spawn(int player)
{
    player_t *const p = &players[player];
    if (gamestate != GS_LEVEL)
    {
        return;
    }
    if (p->mo)
    {
        p->mo->player = NULL;
        p->mo = NULL;
    }
    int first = player;
    for (int i = 0; !playerstarts[first].type && i < MAXPLAYERS; i++)
    {
        first = i;
    }
    mapthing_t at = playerstarts[first];
    at.type = player + 1;
    P_SpawnPlayer(&at);
    mobj_t *const mo = p->mo;
    P_MapStart();
    boolean ok = Fits(mo, mo->x, mo->y);
    for (int i = 0; !ok && i < MAXPLAYERS; i++)
    {
        if (playerstarts[i].type && Fits(mo, playerstarts[i].x, playerstarts[i].y))
        {
            Stand(mo, playerstarts[i].x, playerstarts[i].y);
            mo->angle = ANG45 * (playerstarts[i].angle / 45);
            ok = true;
        }
    }
    if (!ok)
    {
        const fixed_t x = mo->x, y = mo->y, z = mo->z;
        mobj_t *const eye = P_SpawnMobj(x, y, ONFLOORZ, MT_TFOG);
        for (int k = 0; !ok && k < ROOM_RINGS * 8; k++)
        {
            const fixed_t far = (40 + 24 * (k / 8)) * FRACUNIT;
            const int fine = (mo->angle + (k % 8) * ANG45) >> ANGLETOFINESHIFT;
            const fixed_t tx = x + FixedMul(far, finecosine[fine]), ty = y + FixedMul(far, finesine[fine]);
            if (Fits(mo, tx, ty) && abs(tmfloorz - z) <= 24 * FRACUNIT)
            {
                Stand(mo, tx, ty);
                ok = P_CheckSight(eye, mo);
            }
        }
        P_RemoveMobj(eye);
        if (!ok)
        {
            Stand(mo, x, y);
        }
    }
    P_MapEnd();
    if (leveltime > 1)
    {
        Fog(mo);
        latte_teleported(mo, mo->x, mo->y, mo->z, 0);
    }
}

void latte_coop_level(void)
{
    for (int i = 0; latte_coop && i < MAXPLAYERS; i++)
    {
        players[i].mo = NULL;
    }
}

void latte_coop_things(void)
{
    for (int i = 0; latte_coop && i < MAXPLAYERS; i++)
    {
        if (playeringame[i] && !players[i].mo)
        {
            const gamestate_t was = gamestate;
            gamestate = GS_LEVEL;
            latte_coop_spawn(i);
            gamestate = was;
        }
    }
}

static void Enter(int player)
{
    memset(&players[player], 0, sizeof(players[player]));
    playeringame[player] = true;
    players[player].playerstate = PST_REBORN;
    latte_coop_spawn(player);
}

static void Forget(const mobj_t *mo)
{
    for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 == (actionf_p1)P_MobjThinker)
        {
            mobj_t *const other = (mobj_t *)th;
            mobj_t **const at[] = {&other->target, &other->tracer, &other->lastenemy};
            for (int i = 0; i < 3; i++)
            {
                if (*at[i] == mo)
                {
                    P_SetTarget(at[i], NULL);
                }
            }
        }
    }
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        if (players[i].attacker == mo)
        {
            players[i].attacker = NULL; // not counted, as Woof sets it
        }
    }
    for (int i = 0; i < numsectors; i++)
    {
        if (sectors[i].soundtarget == mo)
        {
            P_SetTarget(&sectors[i].soundtarget, NULL);
        }
    }
}

static void Leave(int player)
{
    player_t *const p = &players[player];
    playeringame[player] = false;
    if (p->mo && gamestate == GS_LEVEL)
    {
        Fog(p->mo);
        p->mo->player = NULL;
        Forget(p->mo);
        P_RemoveMobj(p->mo);
    }
    p->mo = NULL;
    latte_host_deliver(player, NULL, 0);
}

static void Out(const void *v, int n)
{
    if (saved_n + n > saved_cap)
    {
        saved_cap = (saved_n + n) * 2;
        saved = realloc(saved, saved_cap);
    }
    memcpy(saved + saved_n, v, n);
    saved_n += n;
}

enum { AT_TIC, AT_BASETIC, AT_SEED, AT_LEVEL, AT_NAMES, AT_BRAIN_TARGET, AT_BRAIN_EASY, AT_THINGS, AT_PLAYERS, AT_INTS };

static boolean handing;

void latte_coop_hand_over(void)
{
    handing = true;
}

static char *SaveName(void)
{
    return M_StringJoin(basesavegame, DIR_SEPARATOR_S, "latte-joiner.dsg");
}

static void Save(void)
{
    saved_n = 0;
    if (gamestate != GS_LEVEL || gameaction != ga_nothing)
    {
        saved_n = -1; // between levels: to be asked again
        return;
    }
    char *const name = SaveName();
    latte_coop_save_game(name);
    byte *file = NULL;
    const int n = M_ReadFile(name, &file);
    M_remove(name);
    free(name);
    if (n <= 0)
    {
        saved_n = -1;
        return;
    }
    int at[AT_INTS] = {gametic, true_basetic, (int)rngseed, latte_level_epoch + latte_level_shift, latte_thing_names(-1),
                       brain.targeton, brain.easy, 0, 0};
    for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
    {
        at[AT_THINGS] += th->function.p1 == (actionf_p1)P_MobjThinker;
    }
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        at[AT_PLAYERS] |= playeringame[i] ? 1 << i : 0;
    }
    Out(at, sizeof(at));
    Out(&n, sizeof(n));
    Out(file, n);
    Z_Free(file);
    for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 == (actionf_p1)P_MobjThinker)
        {
            Out(&((mobj_t *)th)->latte_id, sizeof(int));
        }
    }
    // a load turns the blocks' thing lists about, and their order decides who is met first
    for (int i = 0; i < bmapwidth * bmapheight; i++)
    {
        int things = 0;
        for (const mobj_t *mo = blocklinks[i]; mo; mo = mo->bnext)
        {
            things++;
        }
        if (things > 1)
        {
            Out(&i, sizeof(i));
            Out(&things, sizeof(things));
            for (const mobj_t *mo = blocklinks[i]; mo; mo = mo->bnext)
            {
                Out(&mo->latte_id, sizeof(int));
            }
        }
    }
    const int end = -1;
    Out(&end, sizeof(end));
    const held_t *held = gametic < latte_coop_recvtic() ? sets[gametic % BACKUPTICS].before : last;
    Out(held, sizeof(last));
    latte_host_pack(Out);
    latte_run_pack(Out);
    if (handing)
    {
        const int none = 0;
        Out(&none, sizeof(none));
        return;
    }
    latte_grid_pack(Out);
}

void latte_coop_farewell(void)
{
    if (handing || (latte_coop && latte_coop_there()))
    {
        Save();
    }
}

static const unsigned char *in_at, *in_end;

static void In(void *v, int n)
{
    if (in_end - in_at < n)
    {
        I_Error("The game to join came short.");
    }
    memcpy(v, in_at, n);
    in_at += n;
}

// in latte_tick, where Woof's errors are caught
void latte_coop_take_up(void)
{
    if (!loading)
    {
        return;
    }
    unsigned char *const all = loading;
    loading = NULL;
    in_at = all;
    in_end = all + loading_n;
    int at[AT_INTS], n;
    In(at, sizeof(at));
    In(&n, sizeof(n));
    if (n <= 0 || n > in_end - in_at)
    {
        I_Error("The game to join came short.");
    }
    char *const name = SaveName();
    M_MakeDirectory(basesavegame);
    M_WriteFile(name, in_at, n);
    in_at += n;
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        playeringame[i] = at[AT_PLAYERS] >> i & 1;
    }
    Look();
    gametic = at[AT_TIC];
    latte_coop_loop_at(gametic);
    const boolean ok = latte_coop_load_game(name);
    M_remove(name);
    free(name);
    if (!ok)
    {
        I_Error("The game to join could not be loaded.");
    }
    true_basetic = at[AT_BASETIC];
    rngseed = (unsigned)at[AT_SEED];
    latte_level_shift = at[AT_LEVEL] - latte_level_epoch;
    if (gamemode == commercial)
    {
        P_SpawnBrainTargets();
    }
    brain.targeton = at[AT_BRAIN_TARGET];
    brain.easy = at[AT_BRAIN_EASY];
    latte_thing_names(at[AT_NAMES]);
    mobj_t **const named = calloc(at[AT_NAMES] + 1, sizeof(*named));
    for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 == (actionf_p1)P_MobjThinker)
        {
            mobj_t *const mo = (mobj_t *)th;
            In(&mo->latte_id, sizeof(int));
            if (mo->latte_id > 0 && mo->latte_id <= at[AT_NAMES])
            {
                named[mo->latte_id] = mo;
            }
        }
    }
    for (int block, things; In(&block, sizeof(block)), block >= 0;)
    {
        In(&things, sizeof(things));
        mobj_t **link = &blocklinks[block];
        for (int id; things > 0; things--)
        {
            In(&id, sizeof(id));
            mobj_t *const mo = named[id];
            *link = mo;
            mo->bprev = link;
            link = &mo->bnext;
        }
        *link = NULL;
    }
    free(named);
    In(last, sizeof(last));
    latte_host_unpack(In);
    latte_run_unpack(In);
    latte_grid_unpack(In);
    free(all);
    ruled = false;
    Look();
    ST_Ticker();
    wipegamestate = gamestate; // no melt: it would hold this player up while the others play on
}

int latte_coop_load(const unsigned char *in, int n)
{
    if (!latte_coop || loading || n < 4)
    {
        return -1;
    }
    loading = malloc(n);
    memcpy(loading, in, n);
    loading_n = n;
    return 0;
}

int latte_coop_saved(unsigned char *buf, int cap)
{
    const int n = saved_n;
    if (n > cap)
    {
        return n;
    }
    if (n > 0)
    {
        memcpy(buf, saved, n);
    }
    saved_n = 0;
    return n;
}

int latte_coop_state(int *out4)
{
    out4[0] = gametic;
    out4[1] = latte_coop && latte_coop_there();
    out4[2] = latte_coop_recvtic();
    out4[3] = latte_level_epoch + latte_level_shift;
    return 4;
}

void latte_coop_deliver(void)
{
    if (!latte_coop)
    {
        const record_t *const r = &alone[gametic % BACKUPTICS];
        latte_host_deliver(consoleplayer, r->b + CMD_BYTES, r->n - CMD_BYTES);
        return;
    }
    boolean mine = false, moved = false;
    if (ruled && !mine)
    {
        mbf21 ? G_ReadOptionsMBF21(rules) : G_ReadOptions(rules);
    }
    if (ruled && !moved && gameaction != ga_savegame && gameaction != ga_screenshot)
    {
        gameaction = action;
    }
    const set_t *const t = &sets[gametic % BACKUPTICS];
    const unsigned char *const b = t->b;
    int tail = 1;
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        for (int k = b[0] >> i & 1 ? b[tail++] : 0; k > 0; k--)
        {
            tail += 2 + (Get16(b + tail) & 0xffff);
        }
    }
    for (int at = tail; at + 3 <= t->n; at += 3 + (Get16(b + at + 1) & 0xffff))
    {
        const int len = Get16(b + at + 1) & 0xffff;
        const unsigned char *const v = b + at + 3;
        if (at + 3 + len > t->n)
        {
            break;
        }
        if (b[at] == LATTE_SET_SAVE && len == 1 && v[0] == coop_me)
        {
            Save();
        }
        else if (b[at] == LATTE_SET_BLOCK && len >= 16 && (len - 16) % (LATTE_BOX_INTS * 4) == 0)
        {
            int ints[4 + LATTE_BLOCK_BOXES * LATTE_BOX_INTS];
            const int n = MIN((len - 16) / (LATTE_BOX_INTS * 4), LATTE_BLOCK_BOXES);
            for (int k = 0; k < 4 + n * LATTE_BOX_INTS; k++)
            {
                ints[k] = Get32(v + k * 4);
            }
            latte_set_block(latte_level_epoch, ints[0], ints[1], ints[2], ints[3], ints + 4, n);
        }
    }
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        const boolean in = b[0] >> i & 1;
        if (in != playeringame[i])
        {
            if (in)
            {
                Enter(i);
            }
            else
            {
                Leave(i);
            }
        }
    }
    Look();
    int at = 1;
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        for (int k = b[0] >> i & 1 ? b[at++] : 0; k > 0; k--)
        {
            const int len = Get16(b + at) & 0xffff;
            latte_host_deliver(i, b + at + 2 + CMD_BYTES, len - CMD_BYTES);
            at += 2 + len;
        }
    }
}

static unsigned long long Mix(unsigned long long h, int v)
{
    for (int i = 0; i < 4; i++)
    {
        h ^= (unsigned)v >> (i * 8) & 255;
        h *= 0x100000001b3ull;
    }
    return h;
}

// what every engine of the game must agree on after the tic
void latte_coop_ran(void)
{
    latte_look_ran();
    if (!latte_coop)
    {
        return;
    }
    latte_thing_names(-1);
    G_WriteOptions(rules);
    action = gameaction;
    ruled = true;
    unsigned long long h = 0xcbf29ce484222325ull;
    h = Mix(h, gametic);
    h = Mix(h, leveltime);
    h = Mix(h, gamestate);
    // pr_misc is each engine's own (sound pitch, the status face, wipes): no part of the game
    h = Mix(h, rng.rndindex);
    for (int i = 0; i < NUMPRCLASS; i++)
    {
        h = Mix(h, i == pr_misc ? 0 : (int)rng.seed[i]);
    }
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        const player_t *p = &players[i];
        h = Mix(h, playeringame[i]);
        if (!playeringame[i])
        {
            continue;
        }
        h = Mix(h, p->health);
        h = Mix(h, p->armorpoints);
        h = Mix(h, p->readyweapon);
        h = Mix(h, p->playerstate);
        for (int a = 0; a < NUMAMMO; a++)
        {
            h = Mix(h, p->ammo[a]);
        }
    }
    if (gamestate == GS_LEVEL)
    {
        for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
        {
            if (th->function.p1 != (actionf_p1)P_MobjThinker)
            {
                continue;
            }
            const mobj_t *mo = (const mobj_t *)th;
            h = Mix(h, mo->type);
            h = Mix(h, mo->x);
            h = Mix(h, mo->y);
            h = Mix(h, mo->z);
            h = Mix(h, (int)mo->angle);
            h = Mix(h, mo->health);
            h = Mix(h, mo->tics);
            h = Mix(h, mo->latte_id);
        }
        for (int i = 0; i < numsectors; i++)
        {
            h = Mix(h, sectors[i].floorheight);
            h = Mix(h, sectors[i].ceilingheight);
        }
    }
    h = Mix(h, latte_grid_sum());
    h = Mix(h, latte_run_sum());
    hashes[gametic % HASHES].tic = gametic;
    hashes[gametic % HASHES].lo = (unsigned)h;
    hashes[gametic % HASHES].hi = (unsigned)(h >> 32);
}

int latte_coop_hash(int tic, int *out2)
{
    if (tic < 0 || hashes[tic % HASHES].tic != tic)
    {
        return 0;
    }
    out2[0] = (int)hashes[tic % HASHES].lo;
    out2[1] = (int)hashes[tic % HASHES].hi;
    return 1;
}
