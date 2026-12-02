package com.blackwithersteve.lattedoom.engine;

public final class VideoMirror {
    public interface Window {
        boolean fullscreen();

        void fullscreen(boolean on);

        boolean vsync();

        void vsync(boolean on);
    }

    public interface Post {
        void post(boolean fullscreen, boolean vsync);
    }

    private int seenWish = -1;
    private int posted = -1;

    public void start(Window window, Post post) {
        post.post(window.fullscreen(), window.vsync());
    }

    public void tick(int state, Window window, Post post) {
        final int wish = state >>> 15;
        final boolean full = (state & WoofNative.VIDEO_FULLSCREEN) != 0, vsync = (state & WoofNative.VIDEO_VSYNC) != 0;
        if (seenWish >= 0 && wish != seenWish) {
            if (full != window.fullscreen()) {
                window.fullscreen(full);
            }
            if (vsync != window.vsync()) {
                window.vsync(vsync);
            }
            posted = -1;
        }
        seenWish = wish;
        final boolean wf = window.fullscreen(), wv = window.vsync();
        final int now = (wf ? 1 : 0) | (wv ? 2 : 0);
        if ((wf != full || wv != vsync) && now != posted) {
            post.post(wf, wv);
            posted = now;
        }
    }
}
