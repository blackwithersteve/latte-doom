package com.blackwithersteve.lattedoom.engine;

import com.blackwithersteve.lattedoom.scene.WipeMix;

import java.io.ByteArrayOutputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// one instance per engine: Woof's globals cannot be reset
public final class WoofNative implements AutoCloseable {
    public static final int GAMETIC = 1;
    public static final int PLAYER_X = 4, PLAYER_Y = 5, PLAYER_Z = 6, PLAYER_ANGLE = 7;
    public static final int GAMEMAP = 17;
    public static final int GAMEEPISODE = 18;
    public static final int ASPECT_CORRECT = 20;
    public static final int SCREEN_WIPE = 29, SHOW_CURSOR = 30, MENU_STATE = 31;
    public static final int RENDERER = 35, SPRITES_FACE_EYE = 36, VIEW_CLEARED = 37, SHADES_BAKED = 38, CONSOLE_AWAY = 39,
        COLORMAP_SERIAL = 40, TELEPORT_GEN = 41, FPS = 42, VIDEO = 43, EXTRAS = 44, LIGHTING = 45, AMBIENT_OCCLUSION = 46, BLOOM = 47,
        DYNAMIC_LIGHTS = 48, SKY_FADE = 49, SPRITE_CLIPPING = 50, LIGHT_SHADOWS = 51, LIGHT_REACH = 52;
    public static final int DEMO_RECORDING = 54, DEFAULT_COMPLEVEL = 55, DEMO_SKIPPING = 56, REPLAY_LOST = 57;
    public static final int LOOK_ANGLE = 61, LOOK_PITCH = 62, HOST_STEVES = 63;
    public static final int SAVE_NOTES = 60, NOTE_SAVED = 1, NOTE_LOADED = 2;
    public static final int DEMO_PAUSE = 1, DEMO_BACK = 2, DEMO_JOIN = 3, DEMO_STOP = 4, DEMO_FORWARD = 5;
    public static final int VIDEO_UNCAPPED = 1, VIDEO_VSYNC = 2, VIDEO_FULLSCREEN = 4, VIDEO_SMOOTH = 8;
    public static final int MENU_ACTIVE = 1, MENU_TOP = 2;

    private final Arena arena = Arena.ofShared();
    private final MethodHandle display, setMasterGain, setFocus, setBareView, postFrame, setHostVideo, postFrameTime, setRefresh;
    private final MethodHandle demoName, demoBar, demoAction, replayLoad, replayRecord, basePalette;
    private final MethodHandle init, tick, shutdown, lastError;
    private final MethodHandle coopBegin, coopSettings, coopTake, coopPut, coopHash, coopSaved, coopLoad, coopState, coopHandOver;
    private final MethodHandle setDisplay, setRenderView, setViewSentinel, postKey, postMouseMove, postMouseState, postMouseButton,
        postText, videoWidth, videoHeight, framebuffer, frameSerial, palette, get, lumpNum, lumpSize, lumpRead;

    public WoofNative(Path library) {
        final Linker linker = Linker.nativeLinker();
        final SymbolLookup lookup = SymbolLookup.libraryLookup(library, arena);
        init = bind(linker, lookup, "latte_init", FunctionDescriptor.of(ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        tick = bind(linker, lookup, "latte_tick", FunctionDescriptor.of(ValueLayout.JAVA_INT));
        display = bind(linker, lookup, "latte_display", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        setMasterGain = bind(linker, lookup, "latte_set_master_gain", FunctionDescriptor.ofVoid(ValueLayout.JAVA_FLOAT));
        setFocus = bind(linker, lookup, "latte_set_focus", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        demoName = bind(linker, lookup, "latte_demo_name", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        demoBar = bind(linker, lookup, "latte_demo_bar", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        demoAction = bind(linker, lookup, "latte_demo_action", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        replayLoad = bind(linker, lookup, "latte_replay_load", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        replayRecord = bind(linker, lookup, "latte_replay_record", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        setBareView = bind(linker, lookup, "latte_set_bare_view", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        postFrame = bind(linker, lookup, "latte_post_frame", FunctionDescriptor.ofVoid(ValueLayout.JAVA_LONG));
        setHostVideo = bind(linker, lookup, "latte_set_host_video", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        postFrameTime = bind(linker, lookup, "latte_post_frame_time", FunctionDescriptor.ofVoid(ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT));
        setRefresh = bind(linker, lookup, "latte_set_refresh", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        shutdown = bind(linker, lookup, "latte_shutdown", FunctionDescriptor.ofVoid());
        lastError = bind(linker, lookup, "latte_last_error", FunctionDescriptor.of(ValueLayout.ADDRESS));
        setDisplay = bind(linker, lookup, "latte_set_display",
            FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        setRenderView = bind(linker, lookup, "latte_set_render_view", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        setViewSentinel = bind(linker, lookup, "latte_set_view_sentinel", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        postKey = bind(linker, lookup, "latte_post_key",
            FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        postMouseMove = bind(linker, lookup, "latte_post_mouse_move",
            FunctionDescriptor.ofVoid(ValueLayout.JAVA_FLOAT, ValueLayout.JAVA_FLOAT));
        postMouseButton = bind(linker, lookup, "latte_post_mouse_button",
            FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        postMouseState = bind(linker, lookup, "latte_post_mouse_state",
            FunctionDescriptor.ofVoid(ValueLayout.JAVA_FLOAT, ValueLayout.JAVA_FLOAT, ValueLayout.JAVA_INT));
        postText = bind(linker, lookup, "latte_post_text", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        videoWidth = bind(linker, lookup, "latte_video_width", FunctionDescriptor.of(ValueLayout.JAVA_INT));
        videoHeight = bind(linker, lookup, "latte_video_height", FunctionDescriptor.of(ValueLayout.JAVA_INT));
        framebuffer = bind(linker, lookup, "latte_framebuffer", FunctionDescriptor.of(ValueLayout.ADDRESS));
        frameSerial = bind(linker, lookup, "latte_frame_serial", FunctionDescriptor.of(ValueLayout.JAVA_INT));
        palette = bind(linker, lookup, "latte_palette", FunctionDescriptor.of(ValueLayout.ADDRESS));
        basePalette = bind(linker, lookup, "latte_base_palette", FunctionDescriptor.of(ValueLayout.ADDRESS));
        get = bind(linker, lookup, "latte_get", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        lumpNum = bind(linker, lookup, "latte_lump_num", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        lumpSize = bind(linker, lookup, "latte_lump_size", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        lumpRead = bind(linker, lookup, "latte_lump_read",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        exportStatic = bind(linker, lookup, "latte_export_static",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        exportNames = bind(linker, lookup, "latte_export_names",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        exportDynamic = bind(linker, lookup, "latte_export_dynamic",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        hostTakeCarry = bind(linker, lookup, "latte_host_take_carry", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        postHostButtons = bind(linker, lookup, "latte_post_host_buttons", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        postHostPause = bind(linker, lookup, "latte_post_host_pause", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        postHostShield = bind(linker, lookup, "latte_post_host_shield", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        postHostGuard = bind(linker, lookup, "latte_post_host_guard", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        postHostLimits = bind(linker, lookup, "latte_post_host_limits", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        postHostFell = bind(linker, lookup, "latte_post_host_fell", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        postHostMend = bind(linker, lookup, "latte_post_host_mend",
            FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        runState = bind(linker, lookup, "latte_run_state", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        runNext = bind(linker, lookup, "latte_run_next", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        postRunGo = bind(linker, lookup, "latte_post_run_go", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        postHostXp = bind(linker, lookup, "latte_post_host_xp", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        setLevelHook = bind(linker, lookup, "latte_set_level_hook", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
        setLevelRules = bind(linker, lookup, "latte_set_level_rules", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        thingInfo = bind(linker, lookup, "latte_thing_info", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS));
        setConfigsHook = bind(linker, lookup, "latte_set_configs_hook", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
        setConfigs = bind(linker, lookup, "latte_set_configs", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT));
        hostEvents = bind(linker, lookup, "latte_host_events", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT));
        coopBegin = bind(linker, lookup, "latte_coop_begin", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        coopSettings = bind(linker, lookup, "latte_coop_settings", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT));
        coopTake = bind(linker, lookup, "latte_coop_take", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT));
        coopPut = bind(linker, lookup, "latte_coop_put", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT));
        coopSaved = bind(linker, lookup, "latte_coop_saved", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT));
        coopHandOver = bind(linker, lookup, "latte_coop_hand_over", FunctionDescriptor.ofVoid());
        coopLoad = bind(linker, lookup, "latte_coop_load", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT));
        coopState = bind(linker, lookup, "latte_coop_state", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        coopHash = bind(linker, lookup, "latte_coop_hash", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS));
        saveNote = bind(linker, lookup, "latte_host_save_note", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        fuzzRuns = bind(linker, lookup, "latte_fuzz_runs",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        shadeRects = bind(linker, lookup, "latte_shade_rects",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        colormapCount = bind(linker, lookup, "latte_colormap_count", FunctionDescriptor.of(ValueLayout.JAVA_INT));
        setMaxPitch = bind(linker, lookup, "latte_set_max_pitch", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        setRenderer = bind(linker, lookup, "latte_set_renderer", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        setHostDrive = bind(linker, lookup, "latte_set_host_drive", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        postHostSpot = bind(linker, lookup, "latte_post_host_spot", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        hostTeleports = bind(linker, lookup, "latte_host_teleports", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        hostResult = bind(linker, lookup, "latte_host_result", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            ValueLayout.JAVA_INT));
        setBlockBoxes = bind(linker, lookup, "latte_set_block_boxes", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        setBlock = bind(linker, lookup, "latte_set_block", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        clearBlocks = bind(linker, lookup, "latte_clear_blocks", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        hostClip = bind(linker, lookup, "latte_host_clip", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        steveTarget = bind(linker, lookup, "latte_steve_target", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        postHostStrike = bind(linker, lookup, "latte_post_host_strike", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        postHostDamage = bind(linker, lookup, "latte_post_host_damage", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        colormapRead = bind(linker, lookup, "latte_colormap_read",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        textureSize = bind(linker, lookup, "latte_texture_size",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        textureRead = bind(linker, lookup, "latte_texture_read", FunctionDescriptor.of(ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        translationRead = bind(linker, lookup, "latte_translation_read",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        exportSprites = bind(linker, lookup, "latte_export_sprites",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        patchSize = bind(linker, lookup, "latte_patch_size",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        patchRead = bind(linker, lookup, "latte_patch_read", FunctionDescriptor.of(ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        tranmapRead = bind(linker, lookup, "latte_tranmap_read",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        flatRead = bind(linker, lookup, "latte_flat_read",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        swirlRead = bind(linker, lookup, "latte_swirl_read", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        brightMasks = bind(linker, lookup, "latte_brightmap_masks", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        brightIds = bind(linker, lookup, "latte_brightmap_ids", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        hudText = bind(linker, lookup, "latte_hud_text",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        colorRangeRead = bind(linker, lookup, "latte_color_range_read",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        chatSound = bind(linker, lookup, "latte_chat_sound", FunctionDescriptor.ofVoid());
        setFrameHook = bind(linker, lookup, "latte_set_frame_hook", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
        setOldViewMarker = bind(linker, lookup, "latte_set_old_view_marker", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        wipeInfo = bind(linker, lookup, "latte_wipe_info",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        wipeScreens = bind(linker, lookup, "latte_wipe_screens",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        wipeTables = bind(linker, lookup, "latte_wipe_tables",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        consoleSubmit = bind(linker, lookup, "latte_console_submit", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        consoleLines = bind(linker, lookup, "latte_console_lines", FunctionDescriptor.of(ValueLayout.JAVA_INT,
            ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        consoleNames = bind(linker, lookup, "latte_console_names",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        consoleSetDown = bind(linker, lookup, "latte_console_set_down", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
        toggleMessage = bind(linker, lookup, "latte_toggle_message", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
        menuSound = bind(linker, lookup, "latte_menu_sound", FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT));
    }

    public static final int LINE_MESSAGE = 0, LINE_SECRET = 1;
    public static final int LINE_ANSWER = 3, LINE_LEVEL = 4;
    public static final int ANSWER_REFUSED = 1, ANSWER_BADVALUE = 2, ANSWER_ROW = 5, ANSWER_HEADER = 6;

    public record ConsoleLine(int serial, int kind, int sub, int replaces, String text) {
    }

    public void toggleMessage(String text) {
        try (Arena tmp = Arena.ofConfined()) {
            toggleMessage.invokeExact(tmp.allocateFrom(text, StandardCharsets.ISO_8859_1));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public boolean consoleSubmit(String line) {
        try (Arena tmp = Arena.ofConfined()) {
            return (int) consoleSubmit.invokeExact(tmp.allocateFrom(line, StandardCharsets.ISO_8859_1)) == 0;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public List<ConsoleLine> consoleLines(int after, int max) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment meta = tmp.allocate(ValueLayout.JAVA_INT, 4L * max), text = tmp.allocate(256L * max);
            final int n = (int) consoleLines.invokeExact(after, meta, text, max);
            final List<ConsoleLine> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                out.add(new ConsoleLine(meta.getAtIndex(ValueLayout.JAVA_INT, 4L * i), meta.getAtIndex(ValueLayout.JAVA_INT, 4L * i + 1),
                    meta.getAtIndex(ValueLayout.JAVA_INT, 4L * i + 2), meta.getAtIndex(ValueLayout.JAVA_INT, 4L * i + 3),
                    text.getString(256L * i, StandardCharsets.ISO_8859_1)));
            }
            return out;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public List<String> consoleNames() {
        try (Arena tmp = Arena.ofConfined()) {
            int cap = 16384;
            for (int attempt = 0; attempt < 3; attempt++) {
                final MemorySegment buf = tmp.allocate(cap);
                final int need = (int) consoleNames.invokeExact(buf, cap);
                if (need <= cap) {
                    final List<String> out = new ArrayList<>();
                    for (long at = 0; at < need; ) {
                        final String s = buf.getString(at, StandardCharsets.ISO_8859_1);
                        out.add(s);
                        at += s.length() + 1;
                    }
                    return out;
                }
                cap = need;
            }
            return List.of();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void consoleSetDown(boolean down) {
        call(consoleSetDown, down ? 1 : 0);
    }

    public void menuSound(boolean open) {
        call(menuSound, open ? 1 : 0);
    }

    private final MethodHandle setFrameHook, setOldViewMarker, wipeInfo, wipeScreens, wipeTables;
    private static final int WIPE_INTS = 4096;
    private MemorySegment wipeNative = MemorySegment.NULL;

    public static final int HUD_MESSAGE_ROWS = 0, HUD_UNSCALEDW = 3, HUD_DELTAW = 4, HUD_WIDE_SHIFT = 5, HUD_LINE_HEIGHT = 6,
        HUD_INTS = 8;

    public int[] hudText() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, HUD_INTS);
            final int rc = (int) hudText.invokeExact(out, HUD_INTS);
            return rc == HUD_INTS ? out.toArray(ValueLayout.JAVA_INT) : null;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public byte[] colorRangeRead(int cr) {
        return readBytes(colorRangeRead, cr, 256);
    }

    public void chatSound() {
        call(chatSound);
    }

    // the hook runs inside tick() and must not throw: it is an upcall
    public void setFrameHook(Runnable hook) {
        try {
            MemorySegment stub = MemorySegment.NULL;
            if (hook != null) {
                final MethodHandle run = MethodHandles.lookup()
                    .findVirtual(Runnable.class, "run", MethodType.methodType(void.class)).bindTo(hook);
                stub = Linker.nativeLinker().upcallStub(run, FunctionDescriptor.ofVoid(), arena);
            }
            setFrameHook.invokeExact(stub);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void setOldViewMarker(int index) {
        call(setOldViewMarker, index);
    }

    public int[] wipeInfo() {
        try {
            if (wipeNative.byteSize() == 0) {
                wipeNative = arena.allocate(ValueLayout.JAVA_INT, WIPE_INTS);
            }
            final int got = (int) wipeInfo.invokeExact(wipeNative, WIPE_INTS);
            return got <= 0 ? null : wipeNative.asSlice(0, (long) Math.min(got, WIPE_INTS) * 4).toArray(ValueLayout.JAVA_INT);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int wipeScreens(byte[] oldScreen, byte[] newScreen) {
        final int n = Math.min(oldScreen.length, newScreen.length);
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment a = tmp.allocate(Math.max(1, n)), b = tmp.allocate(Math.max(1, n));
            final int serial = (int) wipeScreens.invokeExact(a, b, n);
            if (serial != 0) {
                MemorySegment.copy(a, ValueLayout.JAVA_BYTE, 0, oldScreen, 0, n);
                MemorySegment.copy(b, ValueLayout.JAVA_BYTE, 0, newScreen, 0, n);
            }
            return serial;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public WipeMix.Tables wipeTables() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment rgb = tmp.allocate(32768), base = tmp.allocate(768);
            final int n = (int) wipeTables.invokeExact(rgb, base);
            return n == 32768 ? new WipeMix.Tables(rgb.toArray(ValueLayout.JAVA_BYTE), base.toArray(ValueLayout.JAVA_BYTE)) : null;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private final MethodHandle exportStatic, exportNames, exportDynamic;
    private final MethodHandle textureSize, textureRead, flatRead, swirlRead, brightMasks, brightIds,
        tranmapRead, translationRead, exportSprites, patchSize, patchRead, fuzzRuns, shadeRects, colormapCount, colormapRead, setMaxPitch, setRenderer, setHostDrive, postHostSpot, hostResult, hostClip, hostTakeCarry, steveTarget, postHostStrike, postHostDamage;
    private final MethodHandle postHostGuard, postHostLimits, postHostFell, postHostMend, runState, runNext, postRunGo, postHostXp;
    private final MethodHandle setLevelHook, setLevelRules, thingInfo, setConfigsHook, setConfigs;
    private final MethodHandle postHostButtons, postHostPause, postHostShield, hostEvents, saveNote, hudText, colorRangeRead,
        chatSound, consoleSubmit, consoleLines, consoleNames, consoleSetDown, toggleMessage, menuSound, setBlockBoxes, setBlock, clearBlocks;
    private final MethodHandle hostTeleports;
    private MemorySegment dynNative = MemorySegment.NULL;

    public int[] exportStatic() {
        return exportInts(exportStatic);
    }

    public byte[] exportNames() {
        try (Arena tmp = Arena.ofConfined()) {
            final int need = (int) exportNames.invokeExact(MemorySegment.NULL, 0);
            final MemorySegment seg = tmp.allocate(Math.max(1, need));
            final int got = (int) exportNames.invokeExact(seg, need);
            return seg.asSlice(0, got).toArray(ValueLayout.JAVA_BYTE);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int exportDynamic(int[] dst) {
        try {
            final int need = (int) exportDynamic.invokeExact(MemorySegment.NULL, 0);
            if (need > dst.length) {
                return need;
            }
            if (dynNative.byteSize() < (long) need * 4) {
                dynNative = arena.allocate(ValueLayout.JAVA_INT, need + need / 4);
            }
            final int got = (int) exportDynamic.invokeExact(dynNative, (int) (dynNative.byteSize() / 4));
            MemorySegment.copy(dynNative, ValueLayout.JAVA_INT, 0, dst, 0, got);
            return got;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int[] textureSize(int tex) {
        return readSize(textureSize, tex, 2);
    }

    public boolean textureRead(int tex, byte[] pixels, byte[] mask) {
        return readMasked(textureRead, tex, pixels, mask);
    }

    public byte[] tranmapRead(int id) {
        return readBytes(tranmapRead, id, 65536);
    }

    public byte[] flatRead(int flat) {
        return readBytes(flatRead, flat, 4096);
    }

    public byte[] swirlTerms() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment p = tmp.allocate(65536);
            final int rc = (int) swirlRead.invokeExact(p, 65536);
            return rc == 65536 ? p.toArray(ValueLayout.JAVA_BYTE) : null;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public Brightmaps brightmaps() {
        try (Arena tmp = Arena.ofConfined()) {
            final int count = (int) brightMasks.invokeExact(MemorySegment.NULL, 0);
            final MemorySegment m = tmp.allocate(Math.max(1, count) * 256L);
            final int copied = (int) brightMasks.invokeExact(m, count * 256);
            final byte[][] masks = new byte[Math.min(count, copied) + 1][];
            masks[0] = new byte[256];
            for (int k = 0; k + 1 < masks.length; k++) {
                masks[k + 1] = m.asSlice(k * 256L, 256).toArray(ValueLayout.JAVA_BYTE);
            }
            final int need = (int) brightIds.invokeExact(MemorySegment.NULL, 0);
            final MemorySegment ids = tmp.allocate(ValueLayout.JAVA_INT, Math.max(3, need));
            final int filled = (int) brightIds.invokeExact(ids, need);
            final int[] all = ids.toArray(ValueLayout.JAVA_INT);
            if (filled < 3 || all[1] + all[2] + 3 > all.length) {
                return new Brightmaps(masks, new int[0], new int[0]);
            }
            return new Brightmaps(masks, Arrays.copyOfRange(all, 3, 3 + all[1]), Arrays.copyOfRange(all, 3 + all[1], 3 + all[1] + all[2]));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public static final int HOST_GAMETIC = 1, HOST_FLAGS = 2, HOST_X = 3, HOST_Y = 4, HOST_Z = 5;
    public static final int HOST_LEVEL = 12, HOST_REACTION = 13, HOST_TELEPORT_GEN = 14, HOST_RESULT_INTS = 15;
    public static final int HOST_EVENT_PICKUP = 1, HOST_EVENT_KILL = 2, HOST_EVENT_BLOCKED = 3, HOST_EVENT_HURT = 4, HOST_EVENT_DIED = 5,
        HOST_EVENT_STRUCK = 6, HOST_EVENT_FELLED = 7, HOST_EVENT_INTS = 6;
    public static final int MEND_HEAL = 1, MEND_OVER = 2, MEND_HARM = 3;
    public static final int HOST_LATCHED = 1;
    public static final int RUN_SERIAL = 0, RUN_SHOWN = 1, RUN_LANDED = 2, RUN_KILLS = 3, RUN_PAR = 6, RUN_WAITING = 7, RUN_BAR_X = 8,
        RUN_BAR_Y = 9, RUN_BAR_W = 10, RUN_BAR_H = 11, RUN_CARD = 12, RUN_TOTAL = 13, RUN_SHARE = 14, RUN_PCT_KILLS = 15,
        RUN_UNDER_PAR = 18, RUN_HELD = 19, RUN_INTS = 20;
    public static final int SPOT_FLOOR = 1, SPOT_STANDING = 2, SPOT_GHOST = 4;

    public void setHostDrive(boolean on) {
        call(setHostDrive, on ? 1 : 0);
    }

    // x, y, z: fixed point map units; vz: map units an engine tic
    public void postHostSpot(int seq, int x, int y, int z, int vz, int angle, int pitch, int buttons, int gen, int epoch, int flags) {
        try {
            postHostSpot.invokeExact(seq, x, y, z, vz, angle, pitch, buttons, gen, epoch, flags);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public static final int TELE_GEN = 0, TELE_KIND = 1, TELE_GAMETIC = 2, TELE_DA = 3, TELE_R = 4, TELE_S = 5, TELE_C = 6, TELE_SX = 7,
        TELE_SY = 8, TELE_EX = 9, TELE_EY = 10, TELE_DZ = 11;
    public static final int TELE_INTS = 16;
    public static final int TELE_FOG = 1;
    public static final int TELE_RING = 8;
    public static final int TELE_R_NONE = 1, TELE_R_HALF = 2, TELE_R_LEFT = 3, TELE_R_RIGHT = 4;

    public int[] hostTeleports(int afterGen) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, (long) TELE_RING * TELE_INTS);
            final int n = (int) hostTeleports.invokeExact(afterGen, out, TELE_RING * TELE_INTS);
            return n < 0 ? null : Arrays.copyOf(out.toArray(ValueLayout.JAVA_INT), n * TELE_INTS);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int[] hostResult() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, HOST_RESULT_INTS);
            final int n = (int) hostResult.invokeExact(out, HOST_RESULT_INTS);
            final int[] r = out.toArray(ValueLayout.JAVA_INT);
            return n == HOST_RESULT_INTS ? r : Arrays.copyOf(r, n);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public static final int CLIP_X = 0, CLIP_Y = 1, CLIP_FLOORZ = 2, CLIP_CEILINGZ = 3, CLIP_FLAGS = 4, CLIP_HEIGHT = 6;
    public static final int CLIP_SECTORS = 7, CLIP_LINEDX = 8, CLIP_LINEDY = 9, CLIP_SECTOR0 = 10, CLIP_SECTOR_ROOM = 16;
    public static final int CLIP_BLOCKED = 1;

    public static final int BOX_INTS = 6, BOX_MAX = 1024;

    public int setBlockBoxes(int epoch, int[] boxes) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment in = boxes.length == 0 ? tmp.allocate(ValueLayout.JAVA_INT, 1) : tmp.allocateFrom(ValueLayout.JAVA_INT, boxes);
            return (int) setBlockBoxes.invokeExact(epoch, in, boxes.length / BOX_INTS);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public static final int BLOCK_HIDES = 1, BLOCK_BOXES = 16;
    private MemorySegment blockNative = MemorySegment.NULL;

    // under the engine's lock: the buffer is shared
    public int setBlock(int epoch, int x, int y, int z, int flags, int[] boxes) {
        try {
            if (blockNative.byteSize() == 0) {
                blockNative = arena.allocate(ValueLayout.JAVA_INT, (long) BLOCK_BOXES * BOX_INTS);
            }
            final int n = Math.min(boxes.length / BOX_INTS, BLOCK_BOXES);
            MemorySegment.copy(boxes, 0, blockNative, ValueLayout.JAVA_INT, 0, n * BOX_INTS);
            return (int) setBlock.invokeExact(epoch, x, y, z, flags, blockNative, n);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int clearBlocks(int epoch) {
        return callInt(clearBlocks, epoch);
    }

    public static final int TARGET_TYPE = 0, TARGET_X = 1, TARGET_Y = 2, TARGET_Z = 3, TARGET_RADIUS = 4, TARGET_HEIGHT = 5,
        TARGET_HEALTH = 6, TARGET_INTS = 7;

    public int[] steveTarget(int angle, int pitch, int eye, int range) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, TARGET_INTS);
            return (int) steveTarget.invokeExact(angle, pitch, eye, range, out) == 0 ? null : out.toArray(ValueLayout.JAVA_INT);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postHostStrike(int damage, int range, int angle, int pitch, int eye) {
        try {
            postHostStrike.invokeExact(damage, range, angle, pitch, eye);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postHostDamage(int id, int damage) {
        call(postHostDamage, id, damage);
    }

    public int[] hostClip(int x, int y, int z, int dx, int dy) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, CLIP_SECTOR0 + CLIP_SECTOR_ROOM);
            final int n = (int) hostClip.invokeExact(x, y, z, dx, dy, out);
            return n <= 0 ? null : Arrays.copyOf(out.toArray(ValueLayout.JAVA_INT), n);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // 0 for Woof's own setting, else 30 to 85; after init, before the first tic
    public void setMaxPitch(int degrees) {
        call(setMaxPitch, degrees);
    }

    public void setRenderer(boolean hardware) {
        call(setRenderer, hardware ? 1 : 0);
    }

    public static final int COLORMAP_ROWS = 34;

    public byte[][] colormaps() {
        try (Arena tmp = Arena.ofConfined()) {
            final int n = Math.max(1, (int) colormapCount.invokeExact());
            final byte[][] out = new byte[n][COLORMAP_ROWS * 256];
            final MemorySegment seg = tmp.allocate(COLORMAP_ROWS * 256);
            for (int i = 0; i < n; i++) {
                final int len = (int) colormapRead.invokeExact(i, seg, COLORMAP_ROWS * 256);
                final int rows = Math.max(1, Math.min(COLORMAP_ROWS, len / 256));
                MemorySegment.copy(seg, ValueLayout.JAVA_BYTE, 0, out[i], 0, rows * 256);
                for (int r = rows; r < COLORMAP_ROWS; r++) {
                    System.arraycopy(out[i], (rows - 1) * 256, out[i], r * 256, 256);
                }
            }
            return out;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int[] fuzzRuns() {
        try (Arena tmp = Arena.ofConfined()) {
            final int n = (int) fuzzRuns.invokeExact(MemorySegment.NULL, 0);
            if (n <= 0) {
                return null;
            }
            final MemorySegment seg = tmp.allocate(ValueLayout.JAVA_INT, (long) n * 3);
            final int got = (int) fuzzRuns.invokeExact(seg, n * 3);
            return seg.asSlice(0, (long) Math.min(got, n) * 3 * 4).toArray(ValueLayout.JAVA_INT);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int[] shadeRects() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment seg = tmp.allocate(ValueLayout.JAVA_INT, 64);
            final int n = (int) shadeRects.invokeExact(seg, 64);
            return seg.asSlice(0, (long) Math.min(n, 16) * 16).toArray(ValueLayout.JAVA_INT);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postHostPause(boolean paused) {
        call(postHostPause, paused ? 1 : 0);
    }

    public void postHostButtons(int buttons) {
        call(postHostButtons, buttons);
    }

    public void postHostShield(boolean up) {
        call(postHostShield, up ? 1 : 0);
    }

    public void postHostGuard(int armor, int toughness, int any, int projectile, int blast, int fire, int resistance) {
        try {
            postHostGuard.invokeExact(armor, toughness, any, projectile, blast, fire, resistance);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int[] runState() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, RUN_INTS);
            final int n = (int) runState.invokeExact(out, RUN_INTS);
            return Arrays.copyOf(out.toArray(ValueLayout.JAVA_INT), RUN_INTS);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public String runNext() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(16);
            final int n = (int) runNext.invokeExact(out, 16);
            return n <= 0 ? null : out.getString(0);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postRunGo(int card) {
        call(postRunGo, card);
    }

    public interface LevelHook {
        void level(int episode, int map, int skill, int card, int commercial);
    }

    // the hook runs inside init() and tick() and must not throw: it is an upcall
    public void setLevelHook(LevelHook hook) {
        try {
            final MethodHandle run = MethodHandles.lookup().findVirtual(LevelHook.class, "level", MethodType.methodType(void.class,
                int.class, int.class, int.class, int.class, int.class)).bindTo(hook);
            setLevelHook.invokeExact(Linker.nativeLinker().upcallStub(run, FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT,
                ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT), arena));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // LATTE_RULE_*
    public void setLevelRules(int[] rules) {
        try (Arena tmp = Arena.ofConfined()) {
            setLevelRules.invokeExact(tmp.allocateFrom(ValueLayout.JAVA_INT, rules), rules.length);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public interface ConfigsHook {
        // -1: the STEVE screen opens, to be answered with setConfigs; else the name picked, by its number
        void configs(int picked);
    }

    // the hook runs inside tick() and must not throw: it is an upcall
    public void setConfigsHook(ConfigsHook hook) {
        try {
            final MethodHandle run = MethodHandles.lookup().findVirtual(ConfigsHook.class, "configs",
                MethodType.methodType(void.class, int.class)).bindTo(hook);
            setConfigsHook.invokeExact(Linker.nativeLinker().upcallStub(run, FunctionDescriptor.ofVoid(ValueLayout.JAVA_INT), arena));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void setConfigs(List<String> names, int active) {
        final ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (String name : names) {
            all.writeBytes(name.replace('\0', ' ').getBytes(StandardCharsets.UTF_8));
            all.write(0);
        }
        try (Arena tmp = Arena.ofConfined()) {
            setConfigs.invokeExact(tmp.allocateFrom(ValueLayout.JAVA_BYTE, all.toByteArray()), names.size(), active);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // editor number, spawn health, the sprite's four letters; null: no such type
    public int[] thingInfo(int type) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, 3);
            final int got = (int) thingInfo.invokeExact(type, out);
            return got == 0 ? null : out.toArray(ValueLayout.JAVA_INT);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postHostXp(int level) {
        call(postHostXp, level);
    }

    public void postHostFell(int id) {
        call(postHostFell, id);
    }

    public void postHostLimits(int vitality, int plating) {
        call(postHostLimits, vitality, plating);
    }

    public void postHostMend(int epoch, int kind, int amount) {
        try {
            postHostMend.invokeExact(epoch, kind, amount);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // latte_host_events: kind, two values, x, y, z each
    public int[] hostEvents() {
        try (Arena tmp = Arena.ofConfined()) {
            final int cap = 64 * HOST_EVENT_INTS;
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, cap);
            final int n = (int) hostEvents.invokeExact(out, cap);
            return Arrays.copyOf(out.toArray(ValueLayout.JAVA_INT), n * HOST_EVENT_INTS);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public record SaveNote(int seq, int kind, int epoch, String path) {
    }

    // the first save or load after seq, null when none
    // co-op, on the engine's thread
    public static final int COOP_RECORD_MAX = 1024, COOP_SETTINGS_MAX = 256;

    public void coopBegin(int me, int mask, byte[] settings) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment s = settings == null ? MemorySegment.NULL : tmp.allocateFrom(ValueLayout.JAVA_BYTE, settings);
            coopBegin.invokeExact(me, mask, s, settings == null ? 0 : settings.length);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public byte[] coopSettings() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(COOP_SETTINGS_MAX);
            final int n = (int) coopSettings.invokeExact(out, COOP_SETTINGS_MAX);
            return n <= 0 ? null : out.asSlice(0, n).toArray(ValueLayout.JAVA_BYTE);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // this engine's next record, null when none waits
    public byte[] coopTake() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(COOP_RECORD_MAX);
            final int n = (int) coopTake.invokeExact(out, COOP_RECORD_MAX);
            return n <= 0 ? null : out.asSlice(0, n).toArray(ValueLayout.JAVA_BYTE);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int coopPut(byte[] set) {
        try (Arena tmp = Arena.ofConfined()) {
            return (int) coopPut.invokeExact(tmp.allocateFrom(ValueLayout.JAVA_BYTE, set), set.length);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // null none, empty between levels: ask again
    public void coopHandOver() {
        try {
            coopHandOver.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public byte[] coopSaved() {
        try (Arena tmp = Arena.ofConfined()) {
            final int n = (int) coopSaved.invokeExact(MemorySegment.NULL, 0);
            if (n <= 0) {
                return n == 0 ? null : new byte[0];
            }
            final MemorySegment out = tmp.allocate(n);
            final int got = (int) coopSaved.invokeExact(out, n);
            return out.asSlice(0, got).toArray(ValueLayout.JAVA_BYTE);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int coopLoad(byte[] game) {
        try (Arena tmp = Arena.ofConfined()) {
            return (int) coopLoad.invokeExact(tmp.allocateFrom(ValueLayout.JAVA_BYTE, game), game.length);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // the tic to run next, 1 when this player is in, the sets received, the levels so far
    public int[] coopState() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, 4);
            final int n = (int) coopState.invokeExact(out);
            return out.asSlice(0, n * 4L).toArray(ValueLayout.JAVA_INT);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // -1 when it is not kept
    public long coopHash(int tic) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, 2);
            if ((int) coopHash.invokeExact(tic, out) == 0) {
                return -1;
            }
            return (out.getAtIndex(ValueLayout.JAVA_INT, 1) & 0xffffffffL) << 32 | out.getAtIndex(ValueLayout.JAVA_INT, 0) & 0xffffffffL;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public SaveNote saveNote(int after) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, 3);
            final MemorySegment path = tmp.allocate(2048);
            final int n = (int) saveNote.invokeExact(after, out, path, 2048);
            return n < 0 ? null : new SaveNote(out.getAtIndex(ValueLayout.JAVA_INT, 0), out.getAtIndex(ValueLayout.JAVA_INT, 1),
                out.getAtIndex(ValueLayout.JAVA_INT, 2), path.getString(0));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // x, y and a kick up that DOOM's momentum owes since the last call
    public int[] hostTakeCarry() {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, 3);
            final int n = (int) hostTakeCarry.invokeExact(out);
            return n == 3 ? out.toArray(ValueLayout.JAVA_INT) : new int[3];
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static MethodHandle bind(Linker linker, SymbolLookup lookup, String name, FunctionDescriptor fd) {
        return linker.downcallHandle(
            lookup.find(name).orElseThrow(() -> new IllegalStateException("latte_doom: no export " + name)), fd);
    }

    public int init(List<String> args, Path baseDir) {
        try {
            final MemorySegment argv = arena.allocate(ValueLayout.ADDRESS, args.size() + 1);
            for (int i = 0; i < args.size(); i++) {
                argv.setAtIndex(ValueLayout.ADDRESS, i, arena.allocateFrom(args.get(i)));
            }
            argv.setAtIndex(ValueLayout.ADDRESS, args.size(), MemorySegment.NULL);
            return (int) init.invokeExact(args.size(), argv, arena.allocateFrom(baseDir.toString()));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int tick() {
        return callInt(tick);
    }

    public int display(int frac) {
        return callInt(display, frac);
    }

    public void shutdown() {
        call(shutdown);
    }

    public String lastError() {
        try {
            final MemorySegment p = (MemorySegment) lastError.invokeExact();
            return p.reinterpret(1024).getString(0);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void setDisplay(int w, int h) {
        call(setDisplay, w, h);
    }

    public void setRenderView(boolean on) {
        call(setRenderView, on ? 1 : 0);
    }

    public void setBareView(int what) {
        call(setBareView, what);
    }

    public int[] exportSprites() {
        return exportInts(exportSprites);
    }

    public int[] patchSize(int lump) {
        return readSize(patchSize, lump, 4);
    }

    public boolean patchRead(int lump, byte[] pixels, byte[] mask) {
        return readMasked(patchRead, lump, pixels, mask);
    }

    public byte[] translationRead(int id) {
        return readBytes(translationRead, id, 256);
    }

    public void setViewSentinel(int index) {
        call(setViewSentinel, index);
    }

    public void postKey(int key, boolean down, int localized) {
        try {
            postKey.invokeExact(key, down ? 1 : 0, localized);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void setMasterGain(float gain) {
        try {
            setMasterGain.invokeExact(gain);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void setFocus(boolean focused) {
        call(setFocus, focused ? 1 : 0);
    }

    // before the engine runs
    public void demoName(String name, boolean join) {
        try (Arena tmp = Arena.ofConfined()) {
            demoName.invokeExact(tmp.allocateFrom(name, StandardCharsets.ISO_8859_1), join ? 1 : 0);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // speed in hundredths, 0 hides the bar; any thread
    public void demoBar(int speed) {
        call(demoBar, speed);
    }

    // applied before the next tic; any thread
    public void demoAction(int action) {
        call(demoAction, action);
    }

    // before the engine runs
    public void replayRecord(boolean on) {
        call(replayRecord, on ? 1 : 0);
    }

    // before the engine runs
    public void replayLoad(byte[] lump) {
        try (Arena tmp = Arena.ofConfined()) {
            replayLoad.invokeExact(tmp.allocateFrom(ValueLayout.JAVA_BYTE, lump), lump.length);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postMouseMove(float dx, float dy) {
        try {
            postMouseMove.invokeExact(dx, dy);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postMouseState(float u, float v, boolean resized) {
        try {
            postMouseState.invokeExact(u, v, resized ? 1 : 0);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postMouseButton(int button, boolean down) {
        call(postMouseButton, button, down ? 1 : 0);
    }

    public void postText(int ch) {
        call(postText, ch);
    }

    public int videoWidth() {
        return callInt(videoWidth);
    }

    public int videoHeight() {
        return callInt(videoHeight);
    }

    public int frameSerial() {
        return callInt(frameSerial);
    }

    public void postFrame(long hostMicros) {
        try {
            postFrame.invokeExact(hostMicros);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void postFrameTime(long workMicros, int rows) {
        try {
            postFrameTime.invokeExact(workMicros, rows);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void setRefresh(int hz) {
        call(setRefresh, hz);
    }

    public void setHostVideo(boolean fullscreen, boolean vsync) {
        call(setHostVideo, fullscreen ? 1 : 0, vsync ? 1 : 0);
    }

    public void framebuffer(byte[] dst) {
        try {
            final int n = videoWidth() * videoHeight();
            final MemorySegment p = (MemorySegment) framebuffer.invokeExact();
            MemorySegment.copy(p.reinterpret(n), ValueLayout.JAVA_BYTE, 0, dst, 0, Math.min(n, dst.length));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void palette(byte[] dst) {
        try {
            final MemorySegment p = (MemorySegment) palette.invokeExact();
            MemorySegment.copy(p.reinterpret(768), ValueLayout.JAVA_BYTE, 0, dst, 0, 768);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // under the engine's lock: it reads the WAD
    public void basePalette(byte[] dst) {
        try {
            final MemorySegment p = (MemorySegment) basePalette.invokeExact();
            MemorySegment.copy(p.reinterpret(768), ValueLayout.JAVA_BYTE, 0, dst, 0, 768);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public int get(int what) {
        return callInt(get, what);
    }

    public int lumpNum(String name) {
        try (Arena tmp = Arena.ofConfined()) {
            return (int) lumpNum.invokeExact(tmp.allocateFrom(name));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public byte[] lump(int num) {
        final int size = callInt(lumpSize, num);
        if (size < 0) {
            return null;
        }
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment buf = tmp.allocate(Math.max(1, size));
            final int got = (int) lumpRead.invokeExact(num, buf, size);
            return got < 0 ? null : buf.asSlice(0, got).toArray(ValueLayout.JAVA_BYTE);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static void call(MethodHandle h) {
        try {
            h.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static void call(MethodHandle h, int a) {
        try {
            h.invokeExact(a);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static void call(MethodHandle h, int a, int b) {
        try {
            h.invokeExact(a, b);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static int callInt(MethodHandle h) {
        try {
            return (int) h.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static int callInt(MethodHandle h, int a) {
        try {
            return (int) h.invokeExact(a);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static int[] exportInts(MethodHandle h) {
        try (Arena tmp = Arena.ofConfined()) {
            final int need = (int) h.invokeExact(MemorySegment.NULL, 0);
            final MemorySegment seg = tmp.allocate(ValueLayout.JAVA_INT, Math.max(1, need));
            final int got = (int) h.invokeExact(seg, need);
            return seg.asSlice(0, (long) got * 4).toArray(ValueLayout.JAVA_INT);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static int[] readSize(MethodHandle h, int id, int ints) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment out = tmp.allocate(ValueLayout.JAVA_INT, ints);
            final int rc = (int) h.invokeExact(id, out);
            return rc == 1 ? out.toArray(ValueLayout.JAVA_INT) : null;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static byte[] readBytes(MethodHandle h, int id, int size) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment p = tmp.allocate(size);
            final int rc = (int) h.invokeExact(id, p, size);
            return rc == size ? p.toArray(ValueLayout.JAVA_BYTE) : null;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static boolean readMasked(MethodHandle h, int id, byte[] pixels, byte[] mask) {
        try (Arena tmp = Arena.ofConfined()) {
            final MemorySegment p = tmp.allocate(pixels.length), m = tmp.allocate(mask.length);
            final int rc = (int) h.invokeExact(id, p, m, pixels.length);
            if (rc != pixels.length) {
                return false;
            }
            MemorySegment.copy(p, ValueLayout.JAVA_BYTE, 0, pixels, 0, pixels.length);
            MemorySegment.copy(m, ValueLayout.JAVA_BYTE, 0, mask, 0, mask.length);
            return true;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    // call shutdown() first
    @Override
    public void close() {
        arena.close();
    }
}
