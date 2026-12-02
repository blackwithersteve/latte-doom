#include <SDL3/SDL.h>
#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "d_event.h"
#include "d_player.h"
#include "doomstat.h"
#include "doomtype.h"
#include "g_game.h"
#include "g_umapinfo.h"
#include "info.h"
#include "m_misc.h"
#include "m_random.h"
#include "m_swap.h"
#include "p_mobj.h"
#include "p_tick.h"
#include "r_defs.h"
#include "r_state.h"
#include "st_sbardef.h"
#include "st_stuff.h"
#include "v_video.h"

extern boolean latte_host_live(void), latte_replay_steve_playing(void), latte_replay_has(int kind);
extern void latte_replay_put(int kind, const int *v, int n);
extern int latte_replay_get(int kind, int *v, int most);
extern boolean latte_raise(mobj_t *corpse);

static boolean shown, held, waiting;
static int earned[4], counted, serial, bar[4], total, mult = 10;
static SDL_AtomicInt go, xp = {-1};
static char next_name[16];

static int pact_next = -1, pact_now, pact_map, pact_episode;
static boolean pact_fast;

static const int pact_mult[LATTE_PACTS] = {10, 15, 15, 13, 14, 16, 16};

#define MIF_LATTE_ECHO 0x10000000  // a corpse ECHOES will raise, at the leveltime in its movecount
#define MIF_LATTE_RISEN 0x20000000

void latte_tally_start(const wbstartstruct_t *wbs, boolean par)
{
    shown = held = !netgame && !deathmatch && latte_host_live();
    waiting = false;
    counted = 0;
    SDL_SetAtomicInt(&go, 0);
    if (!shown)
    {
        return;
    }
    const wbplayerstruct_t *p = &wbs->plyr[wbs->pnum];
    earned[0] = CLAMP(p->skills * 100 / wbs->maxkills / 25, 0, 4);
    earned[1] = CLAMP(p->sitems * 100 / wbs->maxitems / 50, 0, 2);
    earned[2] = CLAMP((wbs->maxsecret ? p->ssecret * 100 / wbs->maxsecret : 100) / 25, 0, 4);
    earned[3] = par && wbs->partime > 0 && p->stime / TICRATE <= wbs->partime / TICRATE ? 2 : 0;
    mult = pact_mult[CLAMP(pact_now, 0, LATTE_PACTS - 1)];
    total = ((earned[0] + earned[1] + earned[2] + earned[3]) * mult + 5) / 10;
    if (wbs->nextmapinfo && wbs->nextmapinfo->levelpic[0])
    {
        M_snprintf(next_name, sizeof(next_name), "%s", wbs->nextmapinfo->levelpic);
    }
    else if (gamemode == commercial)
    {
        M_snprintf(next_name, sizeof(next_name), "CWILV%02d", wbs->next);
    }
    else
    {
        M_snprintf(next_name, sizeof(next_name), "WILV%d%d", wbs->epsd, wbs->next);
    }
    serial++;
}

int latte_run_next(char *out, int cap)
{
    if (cap > 0)
    {
        M_snprintf(out, cap, "%s", next_name);
    }
    return (int)strlen(next_name);
}

void latte_tally_counted(int state)
{
    counted = state;
}

static int Landed(void)
{
    return (counted >= 3) | (counted >= 5) << 1 | (counted >= 7) << 2 | (counted >= 9) << 3 | (counted >= 10) << 4;
}

boolean latte_tally_step(boolean pressed)
{
    if (!held || !latte_host_live())
    {
        held = false;
        return pressed;
    }
    if (latte_replay_steve_playing())
    {
        if (!latte_replay_has(LATTE_REC_ONWARD))
        {
            return pressed;
        }
        waiting |= pressed;
        int v = 0;
        if (latte_replay_get(LATTE_REC_ONWARD, &v, 1) < 0)
        {
            return false;
        }
        pact_next = CLAMP(v, 0, LATTE_PACTS - 1);
        held = waiting = shown = false;
        return true;
    }
    waiting |= pressed;
    const int word = SDL_GetAtomicInt(&go);
    if (!waiting || !word)
    {
        return false;
    }
    pact_next = CLAMP(word - 1, 0, LATTE_PACTS - 1);
    latte_replay_put(LATTE_REC_ONWARD, &pact_next, 1);
    held = waiting = shown = false;
    return true;
}

void latte_post_run_go(int pact)
{
    SDL_SetAtomicInt(&go, 1 + CLAMP(pact, 0, LATTE_PACTS - 1));
}

void latte_post_host_xp(int level)
{
    SDL_SetAtomicInt(&xp, level);
}

void latte_pact_level(int episode, int map)
{
    if (gameaction == ga_worlddone && pact_next >= 0)
    {
        pact_now = pact_next;
        pact_map = map;
        pact_episode = episode;
    }
    else if (!((gameaction == ga_loadlevel || gameaction == ga_reloadlevel) && map == pact_map && episode == pact_episode))
    {
        pact_now = LATTE_PACT_NONE;
    }
    pact_next = -1;
    const boolean fast = pact_now == LATTE_PACT_SWIFT;
    if (fast != pact_fast)
    {
        G_SetFastParms(fast || fastparm || gameskill == sk_nightmare);
        pact_fast = fast;
    }
    if (pact_now == LATTE_PACT_NIGHT)
    {
        for (int i = 0; i < numsectors; i++)
        {
            sectors[i].lightlevel -= sectors[i].lightlevel / 3;
        }
    }
}

int latte_pact_health(const mobj_t *mo, int health)
{
    return pact_now == LATTE_PACT_THICK && (mo->flags & MF_COUNTKILL) ? health + health / 2 : health;
}

int latte_pact_heal(const player_t *player, int amount)
{
    return pact_now == LATTE_PACT_LEAN && player == &players[consoleplayer] ? (amount + 1) / 2 : amount;
}

int latte_pact_hurt(const player_t *player, int damage)
{
    return pact_now == LATTE_PACT_GLASS && player == &players[consoleplayer] && damage > 0 && damage < 1000 ? damage + damage / 2
                                                                                                            : damage;
}

void latte_pact_killed(mobj_t *target)
{
    if (pact_now != LATTE_PACT_ECHOES || !(target->flags & MF_COUNTKILL) || target->info->raisestate == S_NULL
        || (target->intflags & (MIF_LATTE_ECHO | MIF_LATTE_RISEN)))
    {
        return;
    }
    if (P_Random(pr_misc) < 96)
    {
        target->intflags |= MIF_LATTE_ECHO;
        target->movecount = leveltime + 4 * TICRATE;
    }
}

void latte_pact_tic(void)
{
    if (pact_now != LATTE_PACT_ECHOES || gamestate != GS_LEVEL)
    {
        return;
    }
    for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 != (actionf_p1)P_MobjThinker)
        {
            continue;
        }
        mobj_t *mo = (mobj_t *)th;
        if (!(mo->intflags & MIF_LATTE_ECHO))
        {
            continue;
        }
        if (!(mo->flags & MF_CORPSE) || (leveltime >= mo->movecount && latte_raise(mo)))
        {
            mo->intflags = (mo->intflags & ~MIF_LATTE_ECHO) | MIF_LATTE_RISEN;
            mo->movecount = 0;
        }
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

static void Text(int x, int y, const char *s)
{
    for (; *s; s++)
    {
        const int c = M_ToUpper(*s) - HU_FONTSTART;
        if (c < 0 || c >= HU_FONTSIZE || !hu_font[c])
        {
            x += 4;
            continue;
        }
        V_DrawPatchTranslated(x, y, hu_font[c], cr_green);
        x += SHORT(hu_font[c]->width);
    }
}

void latte_tally_draw(int top, int lh, int right)
{
    if (!shown || !hu_font)
    {
        return;
    }
    const int landed = Landed();
    char s[16];
    int sum = 0;
    for (int i = 0; i < 3; i++)
    {
        if (landed & 1 << i)
        {
            M_snprintf(s, sizeof(s), "+%d", earned[i]);
            Text(right + 6, top + i * lh + 3, s);
            sum += earned[i];
        }
    }
    V_ShadeRect(60 + video.deltaw, 124, 200, 32);
    if ((landed & 8) && earned[3])
    {
        M_snprintf(s, sizeof(s), "PAR +%d", earned[3]);
        Text(69, 136, s);
    }
    M_snprintf(s, sizeof(s), "+%d", landed & 8 ? total : sum);
    Text(251 - Width(s), 136, s);
    if ((landed & 8) && mult != 10)
    {
        char m[16];
        M_snprintf(m, sizeof(m), "X%d.%d", mult / 10, mult % 10);
        Text(251 - Width(s) - 6 - Width(m), 136, m);
    }
    const int level = SDL_GetAtomicInt(&xp);
    if (level >= 0)
    {
        M_snprintf(s, sizeof(s), "%d", level);
        Text(160 - Width(s) / 2, 136, s);
    }
    vrect_t r = {.x = 69 + video.deltaw, .y = 145, .w = 182, .h = 5};
    V_ScaleRect(&r);
    bar[0] = r.sx;
    bar[1] = r.sy;
    bar[2] = r.sw;
    bar[3] = r.sh;
}

int latte_run_state(int *out, int cap)
{
    const int v[LATTE_RUN_INTS] = {serial, shown && gamestate == GS_INTERMISSION, Landed(), earned[0], earned[1], earned[2], earned[3],
                                   waiting, bar[0], bar[1], bar[2], bar[3], pact_now, total, mult};
    const int n = MIN(cap, LATTE_RUN_INTS);
    memcpy(out, v, sizeof(int) * n);
    return n;
}
