//
//  Copyright (C) 2005-2014 Simon Howard
//  Copyright (C) 2023 Roman Fomin
//  Copyright (C) 2026 blackwithersteve
//
//  This program is free software; you can redistribute it and/or
//  modify it under the terms of the GNU General Public License
//  as published by the Free Software Foundation; either version 2
//  of the License, or (at your option) any later version.
//
//  This program is distributed in the hope that it will be useful,
//  but WITHOUT ANY WARRANTY; without even the implied warranty of
//  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
//  GNU General Public License for more details.
//

#include <SDL3/SDL.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

#include "d_event.h"
#include "d_main.h"
#include "doomkeys.h"
#include "doomtype.h"
#include "i_gamepad.h"
#include "i_input.h"
#include "v_video.h"
#include "m_array.h"
#include "m_config.h"
#include "mn_menu.h"

#include "latte_api.h"

boolean vanilla_keyboard_mapping;
static boolean text_input_enabled;

enum
{
    LATTE_EV_KEY = 1,
    LATTE_EV_BUTTON,
    LATTE_EV_TEXT,
};

typedef struct
{
    int type;
    int a, b;
} latte_event_t;

#define RING_SIZE 512
static latte_event_t ring[RING_SIZE];
static atomic_uint ring_head;
static atomic_uint ring_tail; // single consumer: the engine thread, no lock
static SDL_SpinLock ring_lock;

static void RingPush(int type, int a, int b)
{
    SDL_LockSpinlock(&ring_lock);
    unsigned int head = atomic_load(&ring_head);
    if (head - atomic_load(&ring_tail) < RING_SIZE)
    {
        ring[head % RING_SIZE] = (latte_event_t){type, a, b};
        atomic_store(&ring_head, head + 1);
    }
    SDL_UnlockSpinlock(&ring_lock);
}

static SDL_SpinLock mouse_lock;
static float mouse_dx, mouse_dy;
void latte_look_posted(float dx, float dy);
void latte_look_read(float left_x, float left_y);

void latte_post_key(int key, int down, int localized)
{
    RingPush(LATTE_EV_KEY, key | (down ? 0x10000 : 0), localized);
}

void latte_post_mouse_move(float dx, float dy)
{
    SDL_LockSpinlock(&mouse_lock);
    mouse_dx += dx;
    mouse_dy += dy;
    latte_look_posted(dx, dy);
    SDL_UnlockSpinlock(&mouse_lock);
}

static float state_u, state_v;
static int state_fresh, state_resized;

void latte_post_mouse_state(float u, float v, int resized)
{
    SDL_LockSpinlock(&mouse_lock);
    state_u = u;
    state_v = v;
    state_fresh = 1;
    state_resized |= resized;
    SDL_UnlockSpinlock(&mouse_lock);
}

void latte_update_mouse_menu(void)
{
    static event_t ev = {.type = ev_mouse_state};
    static float oldx = -1, oldy = -1;
    SDL_LockSpinlock(&mouse_lock);
    const int fresh = state_fresh, resized = state_resized;
    const float u = state_u, v = state_v;
    state_fresh = 0;
    state_resized = 0;
    SDL_UnlockSpinlock(&mouse_lock);
    if (!fresh)
    {
        return;
    }
    ev.data1.i = resized ? EV_RESIZE_VIEWPORT : 0;
    const float x = clampf(u, 0.0f, 1.0f) * video.unscaledw, y = clampf(v, 0.0f, 1.0f) * SCREENHEIGHT;
    if (x == oldx && y == oldy)
    {
        return;
    }
    oldx = x;
    oldy = y;
    ev.data2.f = x;
    ev.data3.f = y;
    D_PostEvent(&ev);
}

void latte_drop_mouse_state(void)
{
    SDL_LockSpinlock(&mouse_lock);
    state_fresh = 0;
    SDL_UnlockSpinlock(&mouse_lock);
}

void latte_reset_mouse(void)
{
    SDL_LockSpinlock(&mouse_lock);
    mouse_dx = mouse_dy = 0.0f;
    latte_look_read(0, 0);
    SDL_UnlockSpinlock(&mouse_lock);
}

void latte_post_mouse_button(int button, int down)
{
    RingPush(LATTE_EV_BUTTON, button, down);
}

void latte_post_text(int ch)
{
    RingPush(LATTE_EV_TEXT, ch, 0);
}

static event_t delay_event;

void I_DelayEvent(void)
{
    if (delay_event.data1.i)
    {
        D_PostEvent(&delay_event);
        delay_event.data1.i = 0;
    }
}

static void PostButton(int button, boolean on)
{
    static event_t event;

    if (button < 0 || button >= NUM_MOUSE_BUTTONS)
    {
        return;
    }
    const boolean wheel = button >= MOUSE_BUTTON_WHEELUP;
    if (wheel && !on)
    {
        return;
    }
    event.type = on ? ev_mouseb_down : ev_mouseb_up;
    event.data1.i = button;
    event.data2.i = 0;
    D_PostEvent(&event);
    if (wheel)
    {
        // held one tic so G_BuildTiccmd sees it; I_DelayEvent releases it
        delay_event.type = ev_mouseb_up;
        delay_event.data1.i = button;
    }
}

void latte_drain_events(void)
{
    static event_t event;
    unsigned int tail = atomic_load(&ring_tail);

    while (tail != atomic_load(&ring_head))
    {
        const latte_event_t ev = ring[tail % RING_SIZE];
        tail++;
        atomic_store(&ring_tail, tail);

        switch (ev.type)
        {
            case LATTE_EV_KEY:
            {
                const int key = ev.a & 0xFFFF;
                const boolean down = (ev.a & 0x10000) != 0;
                if (key == 0)
                {
                    break;
                }
                event.type = down ? ev_keydown : ev_keyup;
                event.data1.i = key;
                event.data2.i = down ? ev.b : 0;
                D_PostEvent(&event);
                break;
            }
            case LATTE_EV_BUTTON:
                PostButton(ev.a, ev.b != 0);
                break;
            case LATTE_EV_TEXT:
                if (text_input_enabled && ev.a > 0 && ev.a < 128)
                {
                    event.type = ev_text;
                    event.data1.i = ev.a;
                    D_PostEvent(&event);
                }
                break;
            default:
                break;
        }
    }
}

void I_ReadMouse(void)
{
    static event_t ev = {.type = ev_mouse};

    SDL_LockSpinlock(&mouse_lock);
    ev.data1.f = mouse_dx;
    ev.data2.f = mouse_dy;
    mouse_dx = mouse_dy = 0.0f;
    SDL_UnlockSpinlock(&mouse_lock);

    if (ev.data1.f || ev.data2.f)
    {
        D_PostEvent(&ev);
        SDL_LockSpinlock(&mouse_lock);
        latte_look_read(mouse_dx, mouse_dy);
        SDL_UnlockSpinlock(&mouse_lock);
    }
}

void I_StartTextInput(void)
{
    text_input_enabled = true;
}

void I_StopTextInput(void)
{
    text_input_enabled = false;
}

void I_InitKeyboard(void)
{
    text_input_enabled = false;
}

void I_BindKeyboardVariables(void)
{
    BIND_BOOL(vanilla_keyboard_mapping, false, "Vanilla keyboard mapping");
}

static const char **gamepad_strings;

int I_GetAxisState(SDL_GamepadAxis axis)
{
    (void)axis;
    return 0;
}

boolean I_UseGamepad(void)
{
    return false;
}

boolean I_GyroSupported(void)
{
    return false;
}

void I_FlushGamepadSensorEvents(void) {}
void I_FlushGamepadEvents(void) {}
void I_SetSensorEventState(boolean condition) { (void)condition; }
void I_SetSensorsEnabled(boolean condition) { (void)condition; }
void I_InitGamepad(void)
{
    if (joy_device > 0)
    {
        joy_device = 1;
    }
    MN_UpdateAllGamepadItems();
    last_joy_device = joy_device;
}

void I_UpdateGamepadDevice(boolean gamepad_input)
{
    if (gamepad_input && joy_device == 0)
    {
        joy_device = last_joy_device;
        return;
    }
    last_joy_device = joy_device;
    MN_UpdateAllGamepadItems();
}

// the menu reads strings[joy_device]
const char **I_GamepadDeviceList(void)
{
    joy_device = CLAMP(joy_device, 0, 255);
    array_free(gamepad_strings);
    array_push(gamepad_strings, "None");
    for (int i = 0; i < joy_device; i++)
    {
        array_push(gamepad_strings, "None");
    }
    return gamepad_strings;
}

boolean I_GamepadDevices(void)
{
    return false;
}
