package com.blackwithersteve.lattedoom.scene;

public final class MarineLens {
    public record Rect(int x, int y, int w, int h) {
    }

    public static Rect fit(int guiW, int guiH, int texW, int texH, boolean aspectCorrect) {
        final double frameAspect = (double) texW / (aspectCorrect ? texH * 1.2 : texH);
        int w = guiW, h = (int) Math.round(w / frameAspect);
        if (h > guiH) {
            h = guiH;
            w = (int) Math.round(h * frameAspect);
        }
        return new Rect((guiW - w) / 2, (guiH - h) / 2, w, h);
    }

    public static double[] projection(int winW, int winH, Rect frame, int videoW, int videoH, int vx, int vy, int vw, int vh, double focal,
                                      double stretch) {
        final double sx = (double) frame.w() / videoW, sy = (double) frame.h() / videoH;
        final double fx = focal * sx, fy = focal * sy / stretch;
        final double px = frame.x() + (vx + vw / 2.0) * sx, py = frame.y() + (vy + vh / 2.0) * sy;
        final double tanV = vh * sy / 2 / fy, tanH = vw * sx / 2 / fx;
        return new double[]{2 * fx / winW, 2 * fy / winH, -(2 * px / winW - 1), -(1 - 2 * py / winH),
            Math.max(tanV, tanH * winH / winW)};
    }

    public static double[] eye(FreeCamera.Anchor a, int[] v) {
        return new double[]{a.worldX(v[0] / 65536.0), a.worldY(v[2] / 65536.0), a.worldZ(v[1] / 65536.0),
            -(v[3] & 0xFFFFFFFFL) * (360.0 / 4294967296.0) - 90.0, FreeCamera.xRot(v[4])};
    }

    private MarineLens() {
    }
}
