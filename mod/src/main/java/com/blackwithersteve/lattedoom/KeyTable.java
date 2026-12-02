package com.blackwithersteve.lattedoom;

import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;

public final class KeyTable {
    public static final int KEY_RIGHTARROW = 0xae, KEY_LEFTARROW = 0xac, KEY_UPARROW = 0xad, KEY_DOWNARROW = 0xaf,
        KEY_ESCAPE = 27, KEY_ENTER = 13, KEY_TAB = 9, KEY_BACKSPACE = 0x7f, KEY_PAUSE = 0xff,
        KEY_F1 = 0x80, KEY_RSHIFT = 0x8c, KEY_RCTRL = 0x8d, KEY_RALT = 0x8e, KEY_CAPSLOCK = 0x8f,
        KEY_NUMLOCK = 0x90, KEY_SCRLCK = 0x91, KEY_PRTSCR = 0x92, KEY_HOME = 0x93, KEY_END = 0x94,
        KEY_PGUP = 0x95, KEY_PGDN = 0x96, KEY_INS = 0x97, KEY_DEL = 0x98, KEYP_0 = 0x99,
        KEYP_DIVIDE = 0xa3, KEYP_PLUS = 0xa4, KEYP_MINUS = 0xa5, KEYP_MULTIPLY = 0xa6, KEYP_PERIOD = 0xa7;

    private static final Map<Integer, Integer> MAP = new HashMap<>();

    static {
        for (int k = GLFW.GLFW_KEY_A; k <= GLFW.GLFW_KEY_Z; k++) {
            MAP.put(k, 'a' + (k - GLFW.GLFW_KEY_A));
        }
        for (int k = GLFW.GLFW_KEY_0; k <= GLFW.GLFW_KEY_9; k++) {
            MAP.put(k, '0' + (k - GLFW.GLFW_KEY_0));
        }
        MAP.put(GLFW.GLFW_KEY_SPACE, (int) ' ');
        MAP.put(GLFW.GLFW_KEY_MINUS, (int) '-');
        MAP.put(GLFW.GLFW_KEY_EQUAL, (int) '=');
        MAP.put(GLFW.GLFW_KEY_LEFT_BRACKET, (int) '[');
        MAP.put(GLFW.GLFW_KEY_RIGHT_BRACKET, (int) ']');
        MAP.put(GLFW.GLFW_KEY_BACKSLASH, (int) '\\');
        MAP.put(GLFW.GLFW_KEY_SEMICOLON, (int) ';');
        MAP.put(GLFW.GLFW_KEY_APOSTROPHE, (int) '\'');
        MAP.put(GLFW.GLFW_KEY_COMMA, (int) ',');
        MAP.put(GLFW.GLFW_KEY_PERIOD, (int) '.');
        MAP.put(GLFW.GLFW_KEY_SLASH, (int) '/');
        MAP.put(GLFW.GLFW_KEY_ESCAPE, KEY_ESCAPE);
        MAP.put(GLFW.GLFW_KEY_ENTER, KEY_ENTER);
        MAP.put(GLFW.GLFW_KEY_TAB, KEY_TAB);
        MAP.put(GLFW.GLFW_KEY_BACKSPACE, KEY_BACKSPACE);
        MAP.put(GLFW.GLFW_KEY_PAUSE, KEY_PAUSE);
        MAP.put(GLFW.GLFW_KEY_RIGHT, KEY_RIGHTARROW);
        MAP.put(GLFW.GLFW_KEY_LEFT, KEY_LEFTARROW);
        MAP.put(GLFW.GLFW_KEY_UP, KEY_UPARROW);
        MAP.put(GLFW.GLFW_KEY_DOWN, KEY_DOWNARROW);
        for (int i = 0; i < 12; i++) {
            MAP.put(GLFW.GLFW_KEY_F1 + i, KEY_F1 + i);
        }
        MAP.put(GLFW.GLFW_KEY_LEFT_SHIFT, KEY_RSHIFT);
        MAP.put(GLFW.GLFW_KEY_RIGHT_SHIFT, KEY_RSHIFT);
        MAP.put(GLFW.GLFW_KEY_LEFT_CONTROL, KEY_RCTRL);
        MAP.put(GLFW.GLFW_KEY_RIGHT_CONTROL, KEY_RCTRL);
        MAP.put(GLFW.GLFW_KEY_LEFT_ALT, KEY_RALT);
        MAP.put(GLFW.GLFW_KEY_RIGHT_ALT, KEY_RALT);
        MAP.put(GLFW.GLFW_KEY_CAPS_LOCK, KEY_CAPSLOCK);
        MAP.put(GLFW.GLFW_KEY_NUM_LOCK, KEY_NUMLOCK);
        MAP.put(GLFW.GLFW_KEY_SCROLL_LOCK, KEY_SCRLCK);
        MAP.put(GLFW.GLFW_KEY_PRINT_SCREEN, KEY_PRTSCR);
        MAP.put(GLFW.GLFW_KEY_HOME, KEY_HOME);
        MAP.put(GLFW.GLFW_KEY_END, KEY_END);
        MAP.put(GLFW.GLFW_KEY_PAGE_UP, KEY_PGUP);
        MAP.put(GLFW.GLFW_KEY_PAGE_DOWN, KEY_PGDN);
        MAP.put(GLFW.GLFW_KEY_INSERT, KEY_INS);
        MAP.put(GLFW.GLFW_KEY_DELETE, KEY_DEL);
        for (int i = 0; i < 10; i++) {
            MAP.put(GLFW.GLFW_KEY_KP_0 + i, KEYP_0 + i);
        }
        MAP.put(GLFW.GLFW_KEY_KP_DIVIDE, KEYP_DIVIDE);
        MAP.put(GLFW.GLFW_KEY_KP_ADD, KEYP_PLUS);
        MAP.put(GLFW.GLFW_KEY_KP_SUBTRACT, KEYP_MINUS);
        MAP.put(GLFW.GLFW_KEY_KP_MULTIPLY, KEYP_MULTIPLY);
        MAP.put(GLFW.GLFW_KEY_KP_DECIMAL, KEYP_PERIOD);
        MAP.put(GLFW.GLFW_KEY_KP_ENTER, KEY_ENTER);
        MAP.put(GLFW.GLFW_KEY_KP_EQUAL, (int) '=');
    }

    public static int map(int glfwKey) {
        return MAP.getOrDefault(glfwKey, 0);
    }

    public static int button(int glfw) {
        return switch (glfw) {
            case GLFW.GLFW_MOUSE_BUTTON_RIGHT -> 1;
            case GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> 2;
            case GLFW.GLFW_MOUSE_BUTTON_4 -> 3;
            case GLFW.GLFW_MOUSE_BUTTON_5 -> 4;
            default -> 0;
        };
    }

    public static int wheel(double scrollX, double scrollY) {
        return scrollY > 0 ? 5 : scrollY < 0 ? 6 : scrollX < 0 ? 7 : scrollX > 0 ? 8 : -1;
    }

    private KeyTable() {
    }
}
