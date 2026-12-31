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
#include "m_array.h"
#include "m_misc.h"
#include "m_random.h"
#include "p_mobj.h"
#include "p_tick.h"
#include "r_defs.h"
#include "r_state.h"
#include "st_sbardef.h"
#include "st_stuff.h"
#include "v_video.h"

extern boolean latte_host_live(void), latte_host_steve(const player_t *player), latte_host_steves(void);
extern boolean latte_raise(mobj_t *corpse);
extern boolean latte_coop;
extern int latte_text_width(const char *s);
extern void latte_text(int x, int y, byte *cr, const char *s);

#define CARDS (1 << 30)

static boolean shown, held, waiting;
static int earned[4], counted, serial, bar[4], total, pct[3], under_par;
static SDL_AtomicInt go, xp = {-1};
// each player's word to go on: 1 + a Steve's card, 0 none yet
#define LAST_ONES (60 * TICRATE)
static int went[MAXPLAYERS], pressed_down[MAXPLAYERS], ending, waited;
static char next_name[16];

static int card_next = -1, card_now, card_map, card_episode;
static boolean fast_now;
static latte_level_hook_t level_hook;

// LATTE_RULE order: DOOM as it is, the run's numbers as 0.84 has them
#define PLAIN {1000, 1000, 1000, 0, 1000, 0, 4 * TICRATE, 1, 25, 50, 4, 2, 4, 2, 1000, 0}
static const int plain[LATTE_RULES] = PLAIN;
static int rules[LATTE_RULES] = PLAIN;

#define MIF_LATTE_ECHO 0x10000000  // a corpse that will rise, at the leveltime in its movecount
#define MIF_LATTE_RISEN 0x60000000 // how often it has risen
#define RISEN_SHIFT 29

void latte_tally_start(const wbstartstruct_t *wbs, boolean par)
{
    held = (!netgame || latte_coop) && !deathmatch && latte_host_steves();
    shown = held && !netgame;
    waiting = false;
    counted = ending = waited = 0;
    memset(went, 0, sizeof(went));
    memset(pressed_down, -1, sizeof(pressed_down));
    SDL_SetAtomicInt(&go, 0);
    if (!held)
    {
        return;
    }
    int kills = 0, items = 0, secrets = 0;
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        const wbplayerstruct_t *p = &wbs->plyr[i];
        kills += playeringame[i] ? p->skills : 0;
        items += playeringame[i] ? p->sitems : 0;
        secrets += playeringame[i] ? p->ssecret : 0;
    }
    pct[0] = kills * 100 / wbs->maxkills;
    pct[1] = items * 100 / wbs->maxitems;
    pct[2] = wbs->maxsecret ? secrets * 100 / wbs->maxsecret : 100;
    under_par = par && wbs->partime > 0 && wbs->plyr[wbs->pnum].stime / TICRATE <= wbs->partime / TICRATE;
    for (int i = 0; i < 3; i++)
    {
        const int most = rules[LATTE_RULE_END_KILLS + i];
        earned[i] = CLAMP(pct[i] * most / 100, 0, most);
    }
    earned[3] = under_par ? rules[LATTE_RULE_END_PAR] : 0;
    total = (int)(((long long)(earned[0] + earned[1] + earned[2] + earned[3]) * rules[LATTE_RULE_END_SHARE] + 500) / 1000);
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
    if (!held || !latte_host_steves())
    {
        held = waiting = false;
        return pressed;
    }
    int in = 0;
    waited = 0;
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        if (!playeringame[i])
        {
            continue;
        }
        const int buttons = players[i].cmd.buttons & BT_SPECIAL ? 0 : players[i].cmd.buttons & (BT_ATTACK | BT_USE);
        const boolean press = netgame ? (buttons & ~pressed_down[i]) != 0 : pressed;
        pressed_down[i] = buttons;
        if (press && !latte_host_steve(&players[i]))
        {
            went[i] = 1;
        }
        else if (press && i == consoleplayer)
        {
            waiting = true;
        }
        in++;
        waited += !went[i];
    }
    if (waited == in || (!netgame && !waiting))
    {
        return false;
    }
    if (waited)
    {
        ending = ending ? ending - 1 : LAST_ONES;
        if (ending)
        {
            return false;
        }
    }
    // the card most Steves took; in a tie the first one's
    int most = 0;
    card_next = 0;
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        int votes = 0;
        for (int k = 0; playeringame[i] && went[i] && latte_host_steve(&players[i]) && k < MAXPLAYERS; k++)
        {
            votes += playeringame[k] && went[k] == went[i] && latte_host_steve(&players[k]);
        }
        if (votes > most)
        {
            most = votes;
            card_next = went[i] - 1;
        }
    }
    held = waiting = shown = false;
    waited = 0;
    return true;
}

void latte_run_went(int player, int word)
{
    went[player] = 1 + CLAMP(word - 1, 0, CARDS - 1);
}

int latte_run_word(void)
{
    return SDL_SetAtomicInt(&go, 0);
}

void latte_tally_waits(void)
{
    if (held && waited && ending)
    {
        char s[40];
        M_snprintf(s, sizeof(s), "WAITING FOR %d (%d)", waited, (ending + TICRATE - 1) / TICRATE);
        latte_text(160 - latte_text_width(s) / 2, 38, NULL, s);
    }
}

void latte_post_run_go(int card)
{
    SDL_SetAtomicInt(&go, 1 + CLAMP(card, 0, CARDS - 1));
}

void latte_post_host_xp(int level)
{
    SDL_SetAtomicInt(&xp, level);
}

void latte_set_level_hook(latte_level_hook_t hook)
{
    level_hook = hook;
}

#define CONFIG_NAME 24

static latte_configs_hook_t configs_hook;
static const char **configs; // an m_array, as the setup screens' lists are
static int config_active;

void latte_set_configs_hook(latte_configs_hook_t hook)
{
    configs_hook = hook;
}

void latte_set_configs(const char *names, int count, int active)
{
    for (int i = 0; i < array_size(configs); i++)
    {
        free((char *)configs[i]);
    }
    array_clear(configs);
    for (int i = 0; names && i < count; i++)
    {
        // the setup screens' text buffer is short
        char *name = malloc(CONFIG_NAME + 1);
        M_StringCopy(name, names, CONFIG_NAME + 1);
        array_push(configs, name);
        names += strlen(names) + 1;
    }
    config_active = array_size(configs) ? CLAMP(active, 0, array_size(configs) - 1) : 0;
}

const char **latte_configs_open(int *active)
{
    if (configs_hook)
    {
        configs_hook(-1);
    }
    if (!array_size(configs))
    {
        latte_set_configs("default", 1, 0);
    }
    *active = config_active;
    return configs;
}

void latte_configs_pick(int which)
{
    if (which >= 0 && which < array_size(configs))
    {
        config_active = which;
        if (configs_hook)
        {
            configs_hook(which);
        }
    }
}

void latte_set_level_rules(const int *v, int n)
{
    static const int least[LATTE_RULES] = {0, 0, 10, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0};
    static const int most[LATTE_RULES] = {100000, 100000, 100000, 1, 4000, 256, 600 * TICRATE, 3, 1000, 1000,
                                          1000, 1000, 1000, 1000, 1000000, 1};
    for (int i = 0; i < LATTE_RULES && i < n; i++)
    {
        rules[i] = CLAMP(v[i], least[i], most[i]);
    }
}

int latte_rule(int which)
{
    return rules[which];
}

static void Rules(int episode, int map)
{
    memcpy(rules, plain, sizeof(rules));
    if (level_hook && (!netgame || latte_coop) && !deathmatch && !demoplayback && gameaction != ga_playdemo && !demorecording)
    {
        level_hook(episode, map, gameskill + 1, card_now, gamemode == commercial);
    }
}

static void Fast(void)
{
    const boolean fast = rules[LATTE_RULE_FAST] != 0;
    if (fast != fast_now)
    {
        G_SetFastParms(fast || fastparm || gameskill == sk_nightmare);
        fast_now = fast;
    }
}

void latte_run_pack(void (*out)(const void *v, int n))
{
    const int card[3] = {card_now, card_map, card_episode};
    out(card, sizeof(card));
    out(rules, sizeof(rules));
}

void latte_run_unpack(void (*in)(void *v, int n))
{
    int card[3];
    in(card, sizeof(card));
    card_now = card[0];
    card_map = card[1];
    card_episode = card[2];
    Rules(gameepisode, gamemap);
    in(rules, sizeof(rules));
    Fast();
}

int latte_run_sum(void)
{
    unsigned sum = card_now;
    for (int i = 0; i < LATTE_RULES; i++)
    {
        sum = sum * 31 + rules[i];
    }
    return (int)sum;
}

static int Light(int light, int share)
{
    if (share < 1000)
    {
        return light - (light * (1000 - share) + 100) / 1000;
    }
    return light < 0 || light >= 255 ? light : MIN(255, light * share / 1000);
}

void latte_pact_level(int episode, int map)
{
    extern void latte_coop_level(void);
    latte_coop_level();
    if (gameaction == ga_worlddone && card_next >= 0)
    {
        card_now = card_next;
        card_map = map;
        card_episode = episode;
    }
    else if (!((gameaction == ga_loadlevel || gameaction == ga_reloadlevel) && map == card_map && episode == card_episode))
    {
        card_now = 0;
    }
    card_next = -1;
    Rules(episode, map);
    Fast();
    if (rules[LATTE_RULE_LIGHT] != 1000)
    {
        for (int i = 0; i < numsectors; i++)
        {
            sectors[i].lightlevel = Light(sectors[i].lightlevel, rules[LATTE_RULE_LIGHT]);
        }
    }
}

int latte_pact_health(const mobj_t *mo, int health)
{
    const int share = rules[LATTE_RULE_MONSTER_HEALTH];
    return share != 1000 && (mo->flags & MF_COUNTKILL) ? MAX(1, (int)((long long)health * share / 1000)) : health;
}

int latte_pact_heal(const player_t *player, int amount)
{
    const int share = rules[LATTE_RULE_HEALING];
    return share != 1000 && latte_host_steve(player)
               ? (int)(((long long)amount * share + 500) / 1000)
               : amount;
}

int latte_pact_hurt(const player_t *player, int damage)
{
    extern int latte_host_raw;
    const int share = rules[LATTE_RULE_DAMAGE_TAKEN];
    if (share == 1000 || damage <= 0 || damage >= 1000 || latte_host_raw || !latte_host_steve(player))
    {
        return damage;
    }
    return share ? MAX(1, (int)((long long)damage * share / 1000)) : 0;
}

void latte_pact_killed(mobj_t *target)
{
    if (rules[LATTE_RULE_RISE_CHANCE] <= 0 || !(target->flags & MF_COUNTKILL) || target->info->raisestate == S_NULL
        || (target->intflags & MIF_LATTE_ECHO)
        || (target->intflags & MIF_LATTE_RISEN) >> RISEN_SHIFT >= rules[LATTE_RULE_RISE_TIMES] || !latte_host_steves())
    {
        return;
    }
    if (P_Random(pr_all_in_one) < rules[LATTE_RULE_RISE_CHANCE])
    {
        target->intflags |= MIF_LATTE_ECHO;
        target->movecount = leveltime + rules[LATTE_RULE_RISE_AFTER];
    }
}

void latte_pact_tic(void)
{
    if (rules[LATTE_RULE_RISE_CHANCE] <= 0 || gamestate != GS_LEVEL)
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
            const int risen = MIN(((mo->intflags & MIF_LATTE_RISEN) >> RISEN_SHIFT) + 1, 3);
            mo->intflags = (mo->intflags & ~(MIF_LATTE_ECHO | MIF_LATTE_RISEN)) | risen << RISEN_SHIFT;
            mo->movecount = 0;
        }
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
            latte_text(right + 6, top + i * lh + 3, cr_green, s);
            sum += earned[i];
        }
    }
    const int row = rules[LATTE_RULE_END_ROW] ? 3 : 0, share = rules[LATTE_RULE_END_SHARE];
    V_ShadeRect(60 + video.deltaw, row ? 116 : 124, 200, row ? 42 : 32);
    if ((landed & 8) && earned[3])
    {
        M_snprintf(s, sizeof(s), "PAR +%d", earned[3]);
        latte_text(69, 136 + row, cr_green, s);
    }
    M_snprintf(s, sizeof(s), "+%d", landed & 8 ? total : sum);
    latte_text(251 - latte_text_width(s), 136 + row, cr_green, s);
    if ((landed & 8) && share != 1000)
    {
        char m[24];
        M_snprintf(m, sizeof(m), "X%d.%03d", share / 1000, share % 1000);
        for (size_t n = strlen(m); m[n - 1] == '0' && m[n - 2] != '.'; n--)
        {
            m[n - 1] = 0;
        }
        latte_text(251 - latte_text_width(s) - 6 - latte_text_width(m), 136 + row, cr_green, m);
    }
    const int level = SDL_GetAtomicInt(&xp);
    if (level >= 0)
    {
        M_snprintf(s, sizeof(s), "%d", level);
        latte_text(160 - latte_text_width(s) / 2, 136 + row, cr_green, s);
    }
    vrect_t r = {.x = 69 + video.deltaw, .y = 145 + row, .w = 182, .h = 5};
    V_ScaleRect(&r);
    bar[0] = r.sx;
    bar[1] = r.sy;
    bar[2] = r.sw;
    bar[3] = r.sh;
}

int latte_run_state(int *out, int cap)
{
    const int v[LATTE_RUN_INTS] = {serial, shown && gamestate == GS_INTERMISSION, Landed(), earned[0], earned[1], earned[2], earned[3],
                                   waiting, bar[0], bar[1], bar[2], bar[3], card_now, total, rules[LATTE_RULE_END_SHARE],
                                   pct[0], pct[1], pct[2], under_par, held && gamestate == GS_INTERMISSION};
    const int n = MIN(cap, LATTE_RUN_INTS);
    memcpy(out, v, sizeof(int) * n);
    return n;
}
