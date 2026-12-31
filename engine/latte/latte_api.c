#include <locale.h>
#include <stdio.h>
#include <setjmp.h>
#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "al.h"
#include "d_loop.h"
#include "doomstat.h"
#include "g_game.h"
#include "i_exit.h"
#include "i_printf.h"
#include "i_sound.h"
#include "i_video.h"
#include "m_argv.h"
#include "m_random.h"
#include "p_mobj.h"
#include "r_state.h"
#include "s_sound.h"
#include "w_wad.h"

void D_Display(void);
// past 86 degrees a weapon's range times the slope overflows fixed_t
void latte_set_max_pitch(int degrees)
{
    extern int latte_max_pitch;
    latte_max_pitch = degrees <= 0 ? 0 : degrees < 30 ? 30 : degrees > 85 ? 85 : degrees;
    P_UpdateDirectVerticalAiming();
}

void latte_frame_begin(void);
void latte_frame_work_begin(void);
void I_StartFrame(void);
extern int latte_wiping;

extern jmp_buf latte_exit_jmp;
extern int latte_exit_armed;
extern int latte_exit_code;
extern int playback_tic;
extern int latte_demo_recording;
extern void latte_clock_step(void);
extern void latte_clock_set_frac(int frac);
extern void latte_video_take_host(void);
extern void latte_video_after(void);
extern int latte_video_state(void);
extern void latte_video_started(void);
extern int latte_view_rect(int what);
extern int latte_sound_requests, latte_sound_starts, latte_music_starts;
extern int latte_snd_ready(void);
extern int latte_setup_screen(void);
extern boolean latte_mute_unfocused(void);
extern boolean setup_active;

void D_DoomMain(void);

const char *latte_base_dir;

static int engine_started;
static int engine_dead;
static char last_error[1024];

static void CopyArgs(int argc, const char **argv)
{
    myargv = calloc(argc + 1, sizeof(char *));
    for (int i = 0; i < argc; i++)
    {
        myargv[i] = strdup(argv[i] ? argv[i] : "");
    }
    myargc = argc;
}

static int ExitedTo(const char *where)
{
    engine_dead = 1;
    if (latte_exit_code != 0)
    {
        snprintf(last_error, sizeof(last_error), "engine exited during %s with code %d",
                 where, latte_exit_code);
        return -1;
    }
    snprintf(last_error, sizeof(last_error), "engine quit during %s", where);
    return 1;
}

int latte_init(int argc, const char **argv, const char *base_dir)
{
    if (engine_started)
    {
        snprintf(last_error, sizeof(last_error), "engine already started in this library instance");
        return -3;
    }
    engine_started = 1;
    last_error[0] = 0;
    latte_base_dir = base_dir ? strdup(base_dir) : NULL;
    CopyArgs(argc, argv);
    setlocale(LC_TIME, "");

    setvbuf(stdout, NULL, _IONBF, 0);
    setvbuf(stderr, NULL, _IONBF, 0);
    latte_exit_armed = 1;
    if (setjmp(latte_exit_jmp))
    {
        return ExitedTo("init") < 0 ? -1 : -2;
    }
    I_Printf(VB_ALWAYS, "%s (latte-doom host)\n", PROJECT_STRING);
    D_DoomMain(); // patched: returns after D_StartGameLoop
    latte_video_started();
    latte_exit_armed = 0;
    return 0;
}

static volatile float want_gain = 1.0f;
static volatile int want_focus = 1;
static int applied_focus = 1;
static float applied_gain = -1.0f;
static int applied_slider = -1;
static int applied_songs = -1;

void latte_set_master_gain(float gain)
{
    want_gain = CLAMP(gain, 0.0f, 1.0f);
}

void latte_set_focus(int focused)
{
    want_focus = focused != 0;
}

static void ApplyAudio(void)
{
    if (!latte_snd_ready())
    {
        return;
    }
    const int focus = want_focus;
    if (focus != applied_focus)
    {
        applied_focus = focus;
        if (latte_mute_unfocused())
        {
            if (focus)
            {
                S_UnmuteSound();
                S_ResumeMusic();
            }
            else
            {
                S_MuteSound();
                S_PauseMusic();
            }
        }
        applied_gain = -1.0f;
    }
    if (!applied_focus && latte_mute_unfocused())
    {
        return; // muted: writing the listener gain would unmute it
    }
    const float gain = want_gain;
    const boolean moved = gain != applied_gain;
    if (moved)
    {
        applied_gain = gain;
        alListenerf(AL_GAIN, gain);
    }
    // native MIDI bypasses OpenAL and I_RegisterSong resets its volume
    if (I_MidiPlayerType() == midiplayer_native)
    {
        if (moved || snd_MusicVolume != applied_slider || latte_music_starts != applied_songs)
        {
            applied_slider = snd_MusicVolume;
            applied_songs = latte_music_starts;
            I_SetMusicVolume((int)(snd_MusicVolume * gain + 0.5f));
        }
    }
    else
    {
        applied_slider = -1;
    }
}

static void DrawFrame(int frac)
{
    latte_clock_set_frac(frac);
    if (screenvisible)
    {
        latte_frame_begin();
        D_Display();
        latte_wiping = 0;
        latte_clock_set_frac(frac);
    }
    latte_video_after();
}

void latte_console_drain(void);
void latte_coop_take_up(void);
void latte_demo_apply(void);

int latte_tick(void)
{
    if (engine_dead)
    {
        return -2;
    }
    if (!engine_started)
    {
        return -3;
    }
    latte_exit_armed = 1;
    if (setjmp(latte_exit_jmp))
    {
        return ExitedTo("tick");
    }
    latte_frame_work_begin();
    ApplyAudio();
    latte_video_take_host();
    latte_clock_step();
    I_StartFrame();
    latte_console_drain();
    latte_host_boxes_latch();
    latte_coop_take_up();
    latte_demo_apply();
    TryRunTics();
    DrawFrame(0);
    latte_exit_armed = 0;
    return 0;
}

int latte_display(int frac)
{
    if (engine_dead)
    {
        return -2;
    }
    if (!engine_started)
    {
        return -3;
    }
    latte_exit_armed = 1;
    if (setjmp(latte_exit_jmp))
    {
        return ExitedTo("display");
    }
    latte_frame_work_begin();
    DrawFrame(frac);
    latte_exit_armed = 0;
    return 0;
}

void latte_shutdown(void)
{
    if (!engine_started || engine_dead)
    {
        return;
    }
    latte_exit_armed = 1;
    if (setjmp(latte_exit_jmp))
    {
        engine_dead = 1;
        return;
    }
    I_SafeExit(0);
}

const char *latte_last_error(void)
{
    return last_error;
}

int latte_get(int what)
{
    const player_t *p = &players[displayplayer];
    switch (what)
    {
        case LATTE_GAMETIC: return gametic;
        case LATTE_LEVELTIME: return leveltime;
        case LATTE_GAMESTATE: return gamestate;
        case LATTE_PLAYER_X: return p->mo ? p->mo->x : 0;
        case LATTE_PLAYER_Y: return p->mo ? p->mo->y : 0;
        case LATTE_PLAYER_Z: return p->mo ? p->mo->z : 0;
        case LATTE_PLAYER_ANGLE: return p->mo ? (int)p->mo->angle : 0;
        case LATTE_VIEWZ: return p->viewz;
        case LATTE_MENUACTIVE: return menuactive;
        case LATTE_PAUSED: return paused;
        case LATTE_DEMOPLAYBACK: return demoplayback;
        case LATTE_VIEW_X: return latte_view_rect(0);
        case LATTE_VIEW_Y: return latte_view_rect(1);
        case LATTE_VIEW_W: return latte_view_rect(2);
        case LATTE_VIEW_H: return latte_view_rect(3);
        case LATTE_RNDINDEX: return rng.rndindex;
        case LATTE_GAMEMAP: return gamemap;
        case LATTE_GAMEEPISODE: return gameepisode;
        case LATTE_PLAYBACK_TIC: return playback_tic;
        case LATTE_DEMO_RECORDING: return latte_demo_recording;
        case LATTE_DEFAULT_COMPLEVEL: return default_complevel;
        case LATTE_DEMO_SKIPPING: return demoplayback && PLAYBACK_SKIP && !paused;
        case LATTE_REPLAY_LOST: { extern int latte_replay_lost(void); return latte_replay_lost(); }
        case LATTE_REPLAY_CHECKED: { extern int latte_replay_checked(void); return latte_replay_checked(); }
        case LATTE_LEVEL_EPOCH: { extern int latte_level_epoch; return latte_level_epoch; }
        case LATTE_SAVE_NOTES: { extern int latte_host_save_notes(void); return latte_host_save_notes(); }
        case LATTE_ENGINE_DEAD: return engine_dead;
        case LATTE_ASPECT_CORRECT: return correct_aspect_ratio;
        case LATTE_SHOW_CURSOR: { extern int latte_cursor_wish; return latte_cursor_wish; }
        case LATTE_MENU_STATE: { extern int latte_menu_state(void); return latte_menu_state(); }
        case LATTE_MENU_SHADE: { extern int latte_menu_shade(void); return latte_menu_shade(); }
        case LATTE_SETUP_PAGE: { extern int latte_setup_page(void); return latte_setup_page(); }
        case LATTE_MENU_ITEM: { extern int latte_menu_item(void); return latte_menu_item(); }
        case LATTE_RENDERER:
        case LATTE_SPRITES_FACE_EYE:
        case LATTE_EXTRAS:
        case LATTE_LIGHTING:
        case LATTE_AMBIENT_OCCLUSION:
        case LATTE_BLOOM:
        case LATTE_DYNAMIC_LIGHTS:
        case LATTE_SKY_FADE:
        case LATTE_SPRITE_CLIPPING:
        case LATTE_LIGHT_SHADOWS:
        case LATTE_LIGHT_REACH: { extern int latte_hardware_get(int what); return latte_hardware_get(what); }
        case LATTE_LOOK_ANGLE: { extern int latte_look_now(int pitch); return latte_look_now(0); }
        case LATTE_LOOK_PITCH: { extern int latte_look_now(int pitch); return latte_look_now(1); }
        case LATTE_HOST_STEVES: { extern boolean latte_host_steves(void); return latte_host_steves(); }
        case LATTE_VIEW_CLEARED: { extern int latte_view_cleared(void); return latte_view_cleared(); }
        case LATTE_SHADES_BAKED: { extern int latte_shades_baked(void); return latte_shades_baked(); }
        case LATTE_CONSOLE_AWAY: { extern int latte_console_away(void); return latte_console_away(); }
        case LATTE_COLORMAP_SERIAL: { extern int latte_colormap_serial(void); return latte_colormap_serial(); }
        case LATTE_TELEPORT_GEN: { extern int latte_host_teleport_gen(void); return latte_host_teleport_gen(); }
        case LATTE_FPS: return __atomic_load_n(&fps, __ATOMIC_RELAXED);
        case LATTE_VIDEO: return latte_video_state();
        case LATTE_SND_READY: return latte_snd_ready();
        case LATTE_SOUND_REQUESTS: return latte_sound_requests;
        case LATTE_SOUND_STARTS: return latte_sound_starts;
        case LATTE_MUSIC_STARTS: return latte_music_starts;
        case LATTE_AL_ERROR: return latte_snd_ready() ? (int)alGetError() : 0;
        case LATTE_SETUP_ACTIVE: return setup_active;
        case LATTE_SETUP_SCREEN: return setup_active ? latte_setup_screen() : -1;
        case LATTE_MAPPED_LINES:
        {
            int mapped = 0;
            for (int i = 0; i < numlines; i++)
            {
                mapped += (lines[i].flags & ML_MAPPED) != 0;
            }
            return mapped;
        }
        case LATTE_SCREEN_WIPE: return screen_wipe;
        default: return 0;
    }
}

int latte_lump_num(const char *name)
{
    return W_CheckNumForName(name);
}

int latte_lump_size(int num)
{
    if (num < 0 || num >= numlumps)
    {
        return -1;
    }
    return W_LumpLength(num);
}

int latte_lump_read(int num, void *dst, int cap)
{
    if (num < 0 || num >= numlumps || !dst)
    {
        return -1;
    }
    const int len = W_LumpLength(num);
    if (len > cap)
    {
        return -2;
    }
    // not W_CacheLumpNum: it retags PU_STATIC lumps as PU_CACHE
    W_ReadLump(num, dst);
    return len;
}
