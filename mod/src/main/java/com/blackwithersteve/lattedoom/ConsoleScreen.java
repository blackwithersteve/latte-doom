package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.console.ConsoleGlass;
import com.blackwithersteve.lattedoom.console.ConsoleView;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class ConsoleScreen extends Screen {
    ConsoleScreen() {
        super(Component.literal("Latte Doom console"));
    }

    @Override
    public void added() {
        if (!LatteDoomClient.consoleKeyDown()) {
            ConsoleInput.notHeld();
        }
    }

    @Override
    public void removed() {
        if (MarineConsole.CONSOLE.accepting()) {
            MarineConsole.hide();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean isAllowedInPortal() {
        return true;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        // no blur: Minecraft allows one per frame and the console glass uses it
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        MarineConsole.frame();
        if (!MarineConsole.shown()) {
            Minecraft.getInstance().gui.setScreen(null);
            return;
        }
        GLFW.glfwSetInputMode(Minecraft.getInstance().getWindow().handle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN);
        final boolean glass = ConsoleGlass.arm(g);
        final WoofEngine e = LatteDoomClient.engine();
        ConsoleView.draw(g, MarineConsole.CONSOLE, glass, MarineConsole.CONSOLE.ghost(MarineConsole::candidates),
            e != null && e.running() ? e.hudFont() : null);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        ConsoleInput.sawKey(event, false);
        return !MarineConsole.CONSOLE.accepting() || ConsoleInput.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        ConsoleInput.keyReleased(event);
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        final int cp = ConsoleInput.filter(event);
        if (cp >= 0 && MarineConsole.CONSOLE.accepting()) {
            ConsoleInput.typed(cp);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        ConsoleInput.scrolled(scrollY);
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            MarineConsole.close();
        }
        return true;
    }
}
