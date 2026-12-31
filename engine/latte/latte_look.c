// the local player's look ahead of the tics: turns the game has not run yet
#include <SDL3/SDL.h>

#include "latte_api.h"

#include "d_player.h"
#include "d_ticcmd.h"
#include "doomstat.h"
#include "g_game.h"
#include "g_input.h"
#include "i_video.h"
#include "m_fixed.h"
#include "m_input.h"
#include "p_mobj.h"
#include "r_main.h"
#include "r_state.h"

extern boolean latte_coop;
extern int maketic;
int latte_coop_unrun(void);
boolean latte_coop_there(void);

#define TURNS 256

typedef struct
{
    unsigned angle, pitch;
} turn_t;

static turn_t turns[TURNS];
static unsigned built;
static turn_t made, ran, ran_before;

static SDL_SpinLock lock;
static turn_t shown;
static float ahead_x, ahead_y;
static boolean turning, pitching;

static boolean Raw(void)
{
    return uncapped && raw_input && !lowres_turn;
}

void latte_look_posted(float dx, float dy)
{
    SDL_LockSpinlock(&lock);
    ahead_x += dx;
    ahead_y += dy;
    SDL_UnlockSpinlock(&lock);
}

static void Show(const float *left)
{
    SDL_LockSpinlock(&lock);
    shown.angle = made.angle + (unsigned)(int)(localview.rawangle * FRACUNIT);
    shown.pitch = made.pitch + (unsigned)(int)(localview.rawpitch * FRACUNIT);
    if (left)
    {
        ahead_x = left[0];
        ahead_y = left[1];
    }
    turning = !M_InputGameActive(input_strafe);
    pitching = STRICTMODE(freelook) != 0;
    SDL_UnlockSpinlock(&lock);
}

void latte_look_read(float left_x, float left_y)
{
    Show((float[]){left_x, left_y});
}

void latte_look_made(const ticcmd_t *cmd)
{
    const turn_t t = {(unsigned)(cmd->angleturn - cmd->ticangleturn) << FRACBITS, (unsigned)cmd->pitch << FRACBITS};
    turns[built++ % TURNS] = t;
    made.angle += t.angle;
    made.pitch += t.pitch;
    Show(NULL);
}

void latte_look_ran(void)
{
    const int waiting = CLAMP(latte_coop ? latte_coop_unrun() : maketic - gametic - 1, 0, TURNS);
    ran_before = ran;
    ran = made;
    for (int i = 1; i <= waiting; i++)
    {
        ran.angle -= turns[(built - i) % TURNS].angle;
        ran.pitch -= turns[(built - i) % TURNS].pitch;
    }
}

// whether the view follows the hand in angle (1) and pitch (2), and what the player has of it before and after the tic
void latte_look_state(int *out6)
{
    const player_t *const p = &players[consoleplayer];
    out6[0] = Raw() && displayplayer == consoleplayer && (!latte_coop || latte_coop_there()) && p->mo && p->playerstate == PST_LIVE && !p->mo->reactiontime
              && !demoplayback && !paused && !menuactive
                  ? p->centering ? 1 : 3
                  : 0;
    out6[1] = (int)ran_before.angle;
    out6[2] = (int)ran.angle;
    out6[3] = (int)ran_before.pitch;
    out6[4] = (int)ran.pitch;
    out6[5] = max_pitch_angle;
}

// from any thread
int latte_look_now(int pitch)
{
    SDL_LockSpinlock(&lock);
    const int v = pitch ? (int)shown.pitch + (pitching && ahead_y ? (int)(G_CalcMousePitch(ahead_y) * FRACUNIT) : 0)
                        : (int)shown.angle - (turning && ahead_x ? (int)(G_CalcMouseAngle(ahead_x) * FRACUNIT) : 0);
    SDL_UnlockSpinlock(&lock);
    return v;
}

void latte_look_view(const player_t *player, boolean lerp, angle_t *angle, fixed_t *pitch)
{
    int s[6];
    latte_look_state(s);
    if (!latte_coop || !s[0] || player != &players[consoleplayer])
    {
        return;
    }
    const mobj_t *const mo = player->mo;
    const angle_t to = mo->angle - (angle_t)s[2];
    *angle = (lerp ? LerpAngle(mo->oldangle - (angle_t)s[1], to) : to) + (angle_t)latte_look_now(0);
    if (s[0] & 2)
    {
        const fixed_t recoil = lerp ? LerpFixed(player->oldrecoilpitch, player->recoilpitch) : player->recoilpitch;
        const fixed_t p = player->pitch - s[4], was = player->oldpitch - s[3];
        *pitch = CLAMP((lerp ? LerpFixed(was, p) : p) + latte_look_now(1), -max_pitch_angle, max_pitch_angle) + recoil;
    }
}
