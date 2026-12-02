package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.console.Console;
import com.blackwithersteve.lattedoom.console.ConsoleKeyChars;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;

final class ConsoleInput {
    private static final ConsoleKeyChars CHARS = new ConsoleKeyChars();
    private static int scrollSpeed = 35;
    private static boolean heldSinceOpen;

    private ConsoleInput() {
    }

    static void opened() {
        heldSinceOpen = true;
    }

    static void openedFromWorld(String keyName) {
        heldSinceOpen = true;
        CHARS.consoleKeyGone(keyName);
    }

    static void sawKey(KeyEvent e, boolean asText) {
        if (!asText && LatteDoomClient.isConsoleKey(e)) {
            CHARS.consoleKey(GLFW.glfwGetKeyName(e.key(), e.scancode()));
        } else {
            CHARS.otherKey(e.key() == GLFW.GLFW_KEY_SPACE);
        }
    }

    static int filter(CharacterEvent e) {
        return CHARS.filter(e.codepoint());
    }

    static void notHeld() {
        heldSinceOpen = false;
    }

    static boolean keyPressed(KeyEvent e) {
        final Console c = MarineConsole.CONSOLE;
        final boolean shift = (e.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0, ctrl = e.hasControlDownWithQuirk();
        if (LatteDoomClient.isConsoleKey(e)) {
            if (!heldSinceOpen) {
                MarineConsole.close();
            }
            return true;
        }
        if (e.isEscape()) {
            MarineConsole.close();
            return true;
        }
        if (e.isSelectAll()) {
            c.selectAll();
            return true;
        }
        if (e.isCopy()) {
            Minecraft.getInstance().keyboardHandler.setClipboard(c.selected());
            return true;
        }
        if (e.isCut()) {
            Minecraft.getInstance().keyboardHandler.setClipboard(c.selected());
            c.cut();
            return true;
        }
        if (e.isPaste()) {
            c.type(Minecraft.getInstance().keyboardHandler.getClipboard());
            return true;
        }
        final boolean scrolling = e.key() == GLFW.GLFW_KEY_PAGE_UP || e.key() == GLFW.GLFW_KEY_PAGE_DOWN
            || (ctrl && (e.key() == GLFW.GLFW_KEY_UP || e.key() == GLFW.GLFW_KEY_DOWN));
        if (scrolling) {
            final int lines = scrollSpeed / 35;
            scrollSpeed = Math.min(280, scrollSpeed + 4);
            c.scrollBy(e.key() == GLFW.GLFW_KEY_PAGE_UP || e.key() == GLFW.GLFW_KEY_UP ? lines : -lines);
            return true;
        }
        if (ctrl && e.key() == GLFW.GLFW_KEY_Z) {
            c.undo();
            return true;
        }
        if (ctrl && e.key() == GLFW.GLFW_KEY_Y) {
            c.redo();
            return true;
        }
        switch (e.key()) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> MarineConsole.enter();
            case GLFW.GLFW_KEY_BACKSPACE -> c.backspace();
            case GLFW.GLFW_KEY_DELETE -> c.delete();
            case GLFW.GLFW_KEY_LEFT -> c.left(shift);
            case GLFW.GLFW_KEY_RIGHT -> c.right(shift);
            case GLFW.GLFW_KEY_HOME -> c.home(shift);
            case GLFW.GLFW_KEY_END -> c.end(shift);
            case GLFW.GLFW_KEY_UP -> c.history(-1);
            case GLFW.GLFW_KEY_DOWN -> c.history(1);
            case GLFW.GLFW_KEY_TAB -> c.tab(shift, MarineConsole::candidates, c.input().startsWith("/"));
            default -> {
            }
        }
        return true;
    }

    static void keyReleased(KeyEvent e) {
        scrollSpeed = 35;
        if (LatteDoomClient.isConsoleKey(e)) {
            heldSinceOpen = false;
            CHARS.consoleKeyUp();
        }
    }

    static void typed(int cp) {
        MarineConsole.CONSOLE.type(Character.toString(cp));
    }

    static void scrolled(double dy) {
        if (dy != 0) {
            MarineConsole.CONSOLE.scrollBy(dy > 0 ? 1 : -1);
        }
    }
}
