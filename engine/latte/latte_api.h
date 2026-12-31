// engine thread only, except the post functions (any thread)

#ifndef LATTE_API_H
#define LATTE_API_H

#if defined(_WIN32)
#  define LATTE_API __declspec(dllexport)
#else
#  define LATTE_API __attribute__((visibility("default")))
#endif

enum
{
    LATTE_GAMETIC = 1,
    LATTE_LEVELTIME,
    LATTE_GAMESTATE,
    LATTE_PLAYER_X,
    LATTE_PLAYER_Y,
    LATTE_PLAYER_Z,
    LATTE_PLAYER_ANGLE,
    LATTE_VIEWZ,
    LATTE_MENUACTIVE,
    LATTE_PAUSED,
    LATTE_DEMOPLAYBACK,
    LATTE_VIEW_X,
    LATTE_VIEW_Y,
    LATTE_VIEW_W,
    LATTE_VIEW_H,
    LATTE_RNDINDEX,
    LATTE_GAMEMAP,
    LATTE_GAMEEPISODE,
    LATTE_ENGINE_DEAD,
    LATTE_ASPECT_CORRECT,
    LATTE_SND_READY,
    LATTE_SOUND_REQUESTS,
    LATTE_SOUND_STARTS,
    LATTE_MUSIC_STARTS,
    LATTE_AL_ERROR,       // alGetError(), which clears it
    LATTE_SETUP_ACTIVE,
    LATTE_SETUP_SCREEN,
    LATTE_MAPPED_LINES,
    LATTE_SCREEN_WIPE,
    LATTE_SHOW_CURSOR,
    LATTE_MENU_STATE,
    LATTE_MENU_SHADE,
    LATTE_SETUP_PAGE,
    LATTE_MENU_ITEM,
    LATTE_RENDERER,
    LATTE_SPRITES_FACE_EYE,
    LATTE_VIEW_CLEARED,
    LATTE_SHADES_BAKED,
    LATTE_CONSOLE_AWAY,
    LATTE_COLORMAP_SERIAL,
    LATTE_TELEPORT_GEN,
    LATTE_FPS,
    LATTE_VIDEO,
    LATTE_EXTRAS,
    LATTE_LIGHTING,
    LATTE_AMBIENT_OCCLUSION,
    LATTE_BLOOM,
    LATTE_DYNAMIC_LIGHTS,
    LATTE_SKY_FADE,
    LATTE_SPRITE_CLIPPING,
    LATTE_LIGHT_SHADOWS,
    LATTE_LIGHT_REACH,
    LATTE_PLAYBACK_TIC,
    LATTE_DEMO_RECORDING,
    LATTE_DEFAULT_COMPLEVEL,
    LATTE_DEMO_SKIPPING,
    LATTE_REPLAY_LOST,    // 1 + the first tic out of step with the recording, 0 in step
    LATTE_REPLAY_CHECKED,
    LATTE_LEVEL_EPOCH,    // counts the levels set up
    LATTE_SAVE_NOTES,     // counts the saves and loads the host was told of
    LATTE_LOOK_ANGLE,     // the hand's turns so far, those the game has not run among them; the snapshot has the rest
    LATTE_LOOK_PITCH,
    LATTE_HOST_STEVES,    // 1: a living Steve is in the game
};
enum
{
    LATTE_DEMO_PAUSE = 1,
    LATTE_DEMO_BACK,
    LATTE_DEMO_JOIN,
    LATTE_DEMO_STOP,
    LATTE_DEMO_FORWARD,
};
enum
{
    LATTE_VIDEO_UNCAPPED = 1,
    LATTE_VIDEO_VSYNC = 2,
    LATTE_VIDEO_FULLSCREEN = 4,
    LATTE_VIDEO_SMOOTH = 8,
    LATTE_VIDEO_DYNAMIC = 16,
};
enum
{
    LATTE_MENU_ACTIVE = 1,
    LATTE_MENU_TOP = 2,
    LATTE_MENU_MESSAGE = 4,
    LATTE_MENU_TYPING = 8,
    LATTE_MENU_CHANGING = 16,
    LATTE_MENU_NUMBER = 32,
    LATTE_MENU_BINDING = 64,
    LATTE_MENU_SHADED = 128,
    LATTE_MENU_OPTIONS = 256,
};

enum
{
    LATTE_MB_LEFT = 0, LATTE_MB_RIGHT, LATTE_MB_MIDDLE, LATTE_MB_X1, LATTE_MB_X2,
    LATTE_MB_WHEELUP, LATTE_MB_WHEELDOWN, LATTE_MB_WHEELLEFT, LATTE_MB_WHEELRIGHT,
};

LATTE_API int latte_init(int argc, const char **argv, const char *base_dir);
LATTE_API int latte_tick(void);
LATTE_API int latte_display(int frac);
LATTE_API void latte_shutdown(void);
LATTE_API const char *latte_last_error(void);

LATTE_API void latte_set_display(int width, int height);
LATTE_API void latte_set_render_view(int on);
LATTE_API void latte_set_view_sentinel(int index);
LATTE_API void latte_set_bare_view(int what);
LATTE_API void latte_set_max_pitch(int degrees);
LATTE_API void latte_set_renderer(int hardware);
LATTE_API int latte_shade_rects(int *out, int cap);

typedef void (*latte_frame_hook_t)(void);
LATTE_API void latte_set_frame_hook(latte_frame_hook_t hook);
LATTE_API void latte_set_old_view_marker(int index);
LATTE_API int latte_wipe_info(int *out, int cap);
LATTE_API int latte_wipe_screens(unsigned char *old_screen, unsigned char *new_screen, int cap);
LATTE_API int latte_wipe_tables(unsigned char *rgb32k, unsigned char *base);

LATTE_API void latte_set_master_gain(float gain);
LATTE_API void latte_set_focus(int focused);

LATTE_API void latte_demo_name(const char *text, int join);
LATTE_API void latte_demo_bar(int speed);
LATTE_API void latte_demo_action(int action);
LATTE_API void latte_replay_load(const unsigned char *lump, int size);
LATTE_API void latte_replay_record(int on);

LATTE_API void latte_post_key(int key, int down, int localized);
LATTE_API void latte_post_mouse_move(float dx, float dy);
LATTE_API void latte_post_mouse_button(int button, int down);
LATTE_API void latte_post_text(int ch);
LATTE_API void latte_post_mouse_state(float u, float v, int resized);

LATTE_API void latte_post_frame(long long host_us);
LATTE_API void latte_set_host_video(int fullscreen, int vsync);
LATTE_API void latte_post_frame_time(long long work_us, int rows);
LATTE_API void latte_set_refresh(int hz);

LATTE_API int latte_video_width(void);
LATTE_API int latte_video_height(void);
LATTE_API const unsigned char *latte_framebuffer(void);
LATTE_API int latte_frame_serial(void);
LATTE_API const unsigned char *latte_palette(void);
LATTE_API const unsigned char *latte_base_palette(void);

LATTE_API int latte_get(int what);

LATTE_API int latte_export_static(int *buf, int cap);
LATTE_API int latte_export_names(char *buf, int cap);
LATTE_API int latte_export_dynamic(int *buf, int cap);
LATTE_API int latte_view_camera(int *out14);
LATTE_API int latte_colormap_count(void);
LATTE_API int latte_colormap_read(int index, unsigned char *dst, int cap);
LATTE_API int latte_fuzz_runs(int *out, int cap);

LATTE_API int latte_texture_size(int tex, int *wh);
LATTE_API int latte_texture_read(int tex, unsigned char *pixels, unsigned char *mask, int cap);
LATTE_API int latte_flat_read(int flat, unsigned char *pixels, int cap);
#define LATTE_PIC_SWIRL 0x40000000
LATTE_API int latte_swirl_read(unsigned char *dst, int cap);
LATTE_API int latte_brightmap_masks(unsigned char *dst, int cap);
LATTE_API int latte_brightmap_ids(int *buf, int cap);
LATTE_API int latte_tranmap_read(int id, unsigned char *dst, int cap);
LATTE_API int latte_translation_read(int id, unsigned char *dst, int cap);

LATTE_API int latte_export_sprites(int *buf, int cap);
LATTE_API int latte_patch_size(int lump, int *wh_offsets4);
LATTE_API int latte_patch_read(int lump, unsigned char *pixels, unsigned char *mask, int cap);

LATTE_API int latte_hud_text(int *out, int cap);
LATTE_API int latte_color_range_read(int cr, unsigned char *dst, int cap);
LATTE_API void latte_chat_sound(void);

LATTE_API int latte_console_submit(const char *line);
LATTE_API int latte_console_lines(int after, int *meta, char *text, int max);
LATTE_API int latte_console_names(char *buf, int cap);
LATTE_API void latte_console_set_down(int down);
LATTE_API void latte_toggle_message(const char *text);
LATTE_API void latte_menu_sound(int open);

LATTE_API int latte_lump_num(const char *name);
LATTE_API int latte_lump_size(int num);
LATTE_API int latte_lump_read(int num, void *dst, int cap);

enum
{
    LATTE_HOST_SEQ, LATTE_HOST_GAMETIC, LATTE_HOST_FLAGS, LATTE_HOST_X, LATTE_HOST_Y, LATTE_HOST_Z, LATTE_HOST_FLOORZ,
    LATTE_HOST_CEILINGZ, LATTE_HOST_ANGLE, LATTE_HOST_PUSHX, LATTE_HOST_PUSHY, LATTE_HOST_PUSHZ, LATTE_HOST_LEVEL,
    LATTE_HOST_REACTION, LATTE_HOST_TELEPORT_GEN, LATTE_HOST_RESULT_INTS
};
// no LATCHED: the tic is DOOM's own (a teleporter's freeze, a death)
enum
{
    LATTE_HOST_LATCHED = 1,
    LATTE_HOST_MOVED = 2,    // the marine stands on the last spot
    LATTE_HOST_REFUSED = 4,  // a step of the walk refused: the marine went on in one piece or is put there
    LATTE_HOST_PLACED = 8,   // put on a spot without a walk (too far, or no walk led there)
    LATTE_HOST_TELEPORTED = 16,
    LATTE_HOST_STALE = 32,   // left out: a spot from before a teleport or from another level
};
enum
{
    LATTE_SPOT_FLOOR = 1,    // the feet on DOOM's floor: the marine's z is that floor's, whatever moved it
    LATTE_SPOT_STANDING = 2, // on any ground, a block's top too
    LATTE_SPOT_GHOST = 4,    // a spectator: put there, touching nothing, seen and hurt by nothing
    LATTE_SPOT_POSTED = 7,
};
LATTE_API void latte_set_host_drive(int on);
// z: the feet; vz: speed down, units a tic; gen: the body's last teleport; epoch: LATTE_LEVEL_EPOCH
LATTE_API void latte_post_host_spot(int seq, int x, int y, int z, int vz, int angle, int pitch, int buttons, int gen, int epoch,
                                    int flags);
LATTE_API void latte_post_host_pause(int paused);
LATTE_API int latte_host_result(int *out, int cap);
enum { LATTE_CLIP_BLOCKED = 1, LATTE_CLIP_SLID = 2, LATTE_CLIP_SECTOR_ROOM = 16 };
LATTE_API int latte_host_clip(int x, int y, int z, int dx, int dy, int *out);
LATTE_API void latte_post_host_buttons(int buttons);
LATTE_API void latte_post_host_shield(int up);
enum { LATTE_GUARD_ANY = 0, LATTE_GUARD_PROJECTILE = 1, LATTE_GUARD_BLAST = 2, LATTE_GUARD_FIRE = 4 };
LATTE_API void latte_post_host_guard(int armor, int toughness, int any, int projectile, int blast, int fire, int resistance);
LATTE_API void latte_post_host_limits(int vitality, int plating);
LATTE_API void latte_post_host_fell(int id);
// amounts in DOOM's points; epoch: LATTE_LEVEL_EPOCH at the measure
enum { LATTE_MEND_HEAL = 1, LATTE_MEND_OVER, LATTE_MEND_HARM };
LATTE_API void latte_post_host_mend(int epoch, int kind, int amount);
// latte_run_state's fields; the share in thousandths, the three scores in percent
enum
{
    LATTE_RUN_SERIAL, LATTE_RUN_SHOWN, LATTE_RUN_LANDED, LATTE_RUN_KILLS, LATTE_RUN_ITEMS, LATTE_RUN_SECRETS, LATTE_RUN_PAR,
    LATTE_RUN_WAITING, LATTE_RUN_BAR_X, LATTE_RUN_BAR_Y, LATTE_RUN_BAR_W, LATTE_RUN_BAR_H, LATTE_RUN_CARD, LATTE_RUN_TOTAL,
    LATTE_RUN_SHARE, LATTE_RUN_PCT_KILLS, LATTE_RUN_PCT_ITEMS, LATTE_RUN_PCT_SECRETS, LATTE_RUN_UNDER_PAR, LATTE_RUN_HELD, LATTE_RUN_INTS
};
// thousandths: TAKEN to MONSTER_HEALTH, LIGHT, END_SHARE; RISE_CHANCE of 256; RISE_AFTER in tics
enum
{
    LATTE_RULE_DAMAGE_TAKEN, LATTE_RULE_HEALING, LATTE_RULE_MONSTER_HEALTH, LATTE_RULE_FAST, LATTE_RULE_LIGHT,
    LATTE_RULE_RISE_CHANCE, LATTE_RULE_RISE_AFTER, LATTE_RULE_RISE_TIMES, LATTE_RULE_VITALITY, LATTE_RULE_PLATING,
    LATTE_RULE_END_KILLS, LATTE_RULE_END_ITEMS, LATTE_RULE_END_SECRETS, LATTE_RULE_END_PAR, LATTE_RULE_END_SHARE,
    LATTE_RULE_END_ROW, LATTE_RULES
};
// inside latte_init or latte_tick at a level's setup, never for a demo; unanswered: DOOM as it is
typedef void (*latte_level_hook_t)(int episode, int map, int skill, int card, int commercial);
LATTE_API void latte_set_level_hook(latte_level_hook_t hook);
LATTE_API void latte_set_level_rules(const int *rules, int n);
// picked -1: the STEVE screen opens, to be answered with latte_set_configs; else a name's number
typedef void (*latte_configs_hook_t)(int picked);
LATTE_API void latte_set_configs_hook(latte_configs_hook_t hook);
// names: count of them, each ended by a 0; active: the one that holds
LATTE_API void latte_set_configs(const char *names, int count, int active);
LATTE_API int latte_run_state(int *out, int cap);
LATTE_API int latte_run_next(char *out, int cap);
// card: the host's own number for the card taken, 1 on, 0 none
LATTE_API void latte_post_run_go(int card);
LATTE_API void latte_post_host_xp(int level);
// since the last call; each: kind, two values, x, y, z
LATTE_API int latte_host_events(int *out, int cap);
enum
{
    LATTE_HOST_EVENT_PICKUP = 1, // LATTE_SALVAGE_* item; 1 from a monster, 2 the WAD's
    LATTE_HOST_EVENT_KILL,       // monster type, spawn health
    LATTE_HOST_EVENT_BLOCKED,    // damage the shield took, attacker type
    LATTE_HOST_EVENT_HURT,
    LATTE_HOST_EVENT_DIED,
    LATTE_HOST_EVENT_STRUCK, // damage past DOOM's armour, LATTE_GUARD_* kinds
    LATTE_HOST_EVENT_FELLED, // 1 TRE1, 2 TRE2
    LATTE_HOST_EVENT_INTS = 6,
};
// SteveSpoils.SALVAGE follows this order
enum
{
    LATTE_SALVAGE_CLIP, LATTE_SALVAGE_BULLETS, LATTE_SALVAGE_SHELLS, LATTE_SALVAGE_SHELLBOX, LATTE_SALVAGE_ROCKET,
    LATTE_SALVAGE_ROCKETBOX, LATTE_SALVAGE_CELL, LATTE_SALVAGE_CELLPACK, LATTE_SALVAGE_BACKPACK, LATTE_SALVAGE_CHAINSAW,
    LATTE_SALVAGE_SHOTGUN, LATTE_SALVAGE_SUPERSHOTGUN, LATTE_SALVAGE_CHAINGUN, LATTE_SALVAGE_LAUNCHER,
    LATTE_SALVAGE_PLASMA, LATTE_SALVAGE_BFG,
};
// out3: a thing type's editor number, spawn health and its sprite's four letters, the first lowest
LATTE_API int latte_thing_info(int type, int *out3);
// out7: type, x, y, z, radius, height, health of the aimed thing; eye: above the feet
LATTE_API int latte_steve_target(int angle, int pitch, int eye, int range, int *out7);
LATTE_API void latte_post_host_strike(int damage, int range, int angle, int pitch, int eye);
// id: each thing's last field in the snapshot
LATTE_API void latte_post_host_damage(int id, int damage);
// out3: x, y and a kick up owed by DOOM's momentum since the last call
LATTE_API int latte_host_take_carry(int *out);

enum
{
    LATTE_TELE_GEN, LATTE_TELE_KIND, LATTE_TELE_GAMETIC, LATTE_TELE_DA, LATTE_TELE_R, LATTE_TELE_S, LATTE_TELE_C,
    LATTE_TELE_SX, LATTE_TELE_SY, LATTE_TELE_EX, LATTE_TELE_EY, LATTE_TELE_DZ, LATTE_TELE_PREX, LATTE_TELE_PREY,
    LATTE_TELE_X, LATTE_TELE_Y, LATTE_TELE_INTS
};
enum { LATTE_TELE_FOG = 1, LATTE_TELE_THING = 2, LATTE_TELE_LINE = 3, LATTE_TELE_RING = 8 };
enum { LATTE_TELE_R_TABLE, LATTE_TELE_R_NONE, LATTE_TELE_R_HALF, LATTE_TELE_R_LEFT, LATTE_TELE_R_RIGHT };
LATTE_API int latte_host_teleports(int after_gen, int *out, int cap);

enum { LATTE_BOX_INTS = 6, LATTE_BOX_MAX = 1024 };
LATTE_API int latte_set_block_boxes(int epoch, const int *boxes, int n);
void latte_host_boxes_latch(void);
void latte_host_boxes_reloaded(void);
// a save written or a game loaded, by its file. out3: number, kind, level epoch. Returns the path's length, 0 too long, -1 none
enum { LATTE_NOTE_SAVED = 1, LATTE_NOTE_LOADED };
LATTE_API int latte_host_save_note(int after, int *out3, char *path, int cap);
void latte_host_saved(const char *path);
void latte_host_loaded(const char *path);
// boxes as latte_set_block_boxes takes them; n 0 removes the block
enum { LATTE_BLOCK_HIDES = 1, LATTE_BLOCK_BOXES = 16 };
LATTE_API int latte_set_block(int epoch, int x, int y, int z, int flags, const int *boxes, int n);
LATTE_API int latte_clear_blocks(int epoch);

// co-op, on the engine's thread, before latte_init. settings: another engine's latte_coop_settings, none to start the game
enum { LATTE_HOST_RECORD_MAX = 704, LATTE_COOP_RECORD_MAX = 1024, LATTE_COOP_SETTINGS_MAX = 256 };
LATTE_API void latte_coop_begin(int me, int mask, const unsigned char *settings, int n);
LATTE_API int latte_coop_settings(unsigned char *out, int cap);
// this engine's next record, for the host to carry; its length, 0 when none waits, -1 when cap is short
LATTE_API int latte_coop_take(unsigned char *out, int cap);
// a tic's set: a mask byte of the players, then for each a count byte and that many records, a u16 length and bytes each
// after them the server's: a kind byte, a u16 length and bytes. SAVE: a player byte. BLOCK: latte_set_block's arguments as ints
// 1: not now, too many sets wait
enum { LATTE_SET_SAVE = 1, LATTE_SET_BLOCK };
LATTE_API int latte_coop_put(const unsigned char *set, int n);
// a save a set asked of this engine: its length (cap short: nothing taken), 0 none, -1 asked between levels, to ask again
// before the shutdown of a game played alone: latte_coop_saved then has it
LATTE_API void latte_coop_hand_over(void);
LATTE_API int latte_coop_saved(unsigned char *out, int cap);
// another engine's save, taken up at the next tick; the sets go on from its tic
LATTE_API int latte_coop_load(const unsigned char *in, int n);
// out4: the tic to run next, whether this player is in, the sets received, the levels so far
LATTE_API int latte_coop_state(int *out4);
// out2: the game's hash after the tic, kept for the last 256
LATTE_API int latte_coop_hash(int tic, int *out2);

#endif
