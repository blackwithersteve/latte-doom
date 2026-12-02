# Changes to Woof

`engine/woof` is Woof 16.0.0 (tag `woof_16.0.0`, see `WOOF-VERSION`), modified for Latte Doom in 2026. Each change is
marked `LATTE` in the source, and most compile only with `LATTE_LIB`. Only the files the library build reads are
included.

The files in `engine/latte` take the place of `i_video.c`, `i_input.c`, `i_timer.c` and `i_exit.c`; `i_main.c` is left
out.

| File | Change |
|---|---|
| `CMakeLists.txt` | `LATTE_LIB` option; with it no setup tool, man pages, desktop files or packaging |
| `src/CMakeLists.txt` | `latte_doom` shared library with the platform files and console from `engine/latte`; with it no setup tool or install rules |
| `src/d_iwad.c` | Base directory set by the host |
| `src/d_main.c` | Game loop run by the host; view, weapon and status bar drawing left to the host; wipe timing; the bar over a demo the picker plays |
| `src/d_net.c` | Per-tic state dump when `LATTE_DEMO_DUMP` is set |
| `src/g_game.c` | Host input and weapon keys; messages copied to the console; console pause; block state after a load; recoil strength setting; Latte replays' aim in the demo's footer; a Latte replay's Steve each tic |
| `src/g_rewind.c` | Block state after a rewind |
| `src/kf_memory.c` | The host's share of the state in each keyframe |
| `src/hu_crosshair.c` | Crosshair size |
| `src/hu_crosshair.h` | Crosshair size |
| `src/i_printf.c` | Log copied to the console |
| `src/i_sound.c` | Sound and music start counters |
| `src/m_cheat.c` | Cheat check exposed to the console |
| `src/mn_menu.c` | Menu state, quit and shade exposed to the host |
| `src/mn_setup.c` | HARDWARE tab; crosshair Size; Recoil Strength; Free Look's Direct + Auto; Demo recording (Latte or Compatible); setup state and settings exposed to the console |
| `src/p_map.c` | Move queries for the host; `P_TryMove` results reported; Minecraft blocks as walls, floors and ceilings, and as cover from shots, missiles and explosions; Steve's aim and strike along a ray; Direct + Auto, as a Latte replay had it; a blast and a bullet marked for Steve's armour |
| `src/p_mobj.h` | `latte_id` in `mobj_t`: the host's name for a thing, given by the export, so Steve's shots hit the thing they met |
| `src/p_enemy.c` | Steve's pain and death cries handed to the host; the Archvile's flame marked for Steve's armour; a corpse raised for the pact ECHOES |
| `src/p_inter.c` | Steve's shield, DOOM's weapons and ammunition as his resources, health and armour past DOOM's most by Steve's ranks, Steve's Minecraft armour's part of a hit, kills reported to the host; the pacts' heals, hurts and the killed that rise |
| `src/p_mobj.c` | Host movement and pushes; Steve's moves in short steps so walk-over lines always trigger; pitch limit; block tops as floors; direct aiming kept while a Latte replay records; the pact THICK HIDES |
| `src/p_pspr.c` | Direct + Auto, as a Latte replay had it; recoil strength |
| `src/p_pspr.h` | Recoil strength |
| `src/p_setup.c` | Level counter; Steve's pact for the level |
| `src/p_spec.c` | An animation without its last picture, or with its pictures out of order, stays still |
| `src/p_telept.c` | View interpolation kept across silent teleports; teleports reported to the host |
| `src/p_tick.c` | Console pause; the risen of Steve's pact ECHOES |
| `src/p_user.c` | Host turning; eye height under blocks; the recoil's decay stops at 0; a Latte replay's aim each tic |
| `src/r_draw.c` | Fuzz style reported to the host |
| `src/r_main.c` | Pitch limit; the frame's pitch kept for the host's view; automap walk without drawing |
| `src/r_segs.c` | Automap walk without drawing |
| `src/r_things.c` | Sprite, weapon and crosshair switches; Lock On Target left to the host's view |
| `src/r_voxel.c` | Lock On Target left to the host's view |
| `src/s_sound.c` | Sound request counter |
| `src/st_stuff.c` | Crosshair size setting |
| `src/st_widgets.c` | Secret message copied to the console |
| `src/v_video.c` | Screen shading that keeps the host's view; a patch drawn at any size |
| `src/v_patch.c` | PNG palettes under 8 bits unpacked |
| `src/v_video.h` | A patch drawn at any size |
| `src/wi_stuff.c` | Steve's levels beside the intermission's lines; its wait for the altar and pact |
