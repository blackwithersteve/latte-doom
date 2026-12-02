package com.blackwithersteve.lattedoom.scene;

public final class View {
    public final double x, y, z;
    public final int angle;
    public final double sin, cos;
    public final int width, height;
    public final double focal;
    public final double centerY;
    public final double pitch, stretch;
    public final boolean free;
    public final double skyFocal;
    public final float[] rowX = new float[3], rowY = new float[3], rowW = new float[3];
    public final int projectSlope;

    private View(double x, double y, double z, int angle, int width, int height, double focal,
                 double centerY, double pitch, double stretch, boolean free, double skyFocal) {
        this.free = free;
        this.skyFocal = skyFocal;
        this.x = x;
        this.y = y;
        this.z = z;
        this.angle = angle;
        final double a = (angle & 0xFFFFFFFFL) * (Math.PI / 2147483648.0);
        sin = Math.sin(a);
        cos = Math.cos(a);
        this.width = width;
        this.height = height;
        this.focal = focal;
        this.centerY = centerY;
        this.pitch = pitch;
        this.stretch = stretch;
        projectSlope = projectSlope(width / 2.0 / focal);
        final double kx = 2 * focal / width, ky = 2 * focal / height;
        final double sp = Math.sin(pitch), cp = Math.cos(pitch), vy = free ? ky : ky / stretch;
        set(rowX, kx * sin, -kx * cos, 0);
        set(rowY, -vy * sp * cos, -vy * sp * sin, vy * stretch * cp);
        set(rowW, cp * cos, cp * sin, stretch * sp);
    }

    private static void set(float[] row, double a, double b, double c) {
        row[0] = (float) a;
        row[1] = (float) b;
        row[2] = (float) c;
    }

    public static double tilt(int pitch, double stretch) {
        final double raw = pitch * (Math.PI / 2147483648.0);
        return Math.atan(stretch * Math.tan(raw));
    }

    public static View pitched(int viewx, int viewy, int viewz, int angle, int pitch, int width, int height,
                               int projection, boolean aspectCorrected) {
        final double stretch = aspectCorrected ? 1.2 : 1.0;
        return new View(viewx / 65536.0, viewy / 65536.0, viewz / 65536.0, angle, width, height, projection / 65536.0,
            height / 2.0, tilt(pitch, stretch), stretch, false,
            projection / 65536.0);
    }

    public static View free(double x, double y, double z, int angle, double pitch, int width, int height, double focal,
                            double stretch, double skyFocal) {
        return new View(x, y, z, angle, width, height, focal, height / 2.0, pitch, stretch, true, skyFocal);
    }

    public int halfFov() {
        final double tanH = width / 2.0 / focal;
        final double tanV = height / 2.0 / focal * (free ? 1 : stretch);
        final double forward = Math.cos(pitch) - tanV * Math.sin(Math.abs(pitch));
        if (forward <= 0.05) {
            return 0;
        }
        final double half = Math.atan(tanH / forward);
        return half >= Math.PI * 0.49 ? 0 : bam(half) + (1 << 24);
    }

    // r_main.c CalcMaxProjectSlope, with R_InitTextureMapping's fov
    static int projectSlope(double slope) {
        final long fov = slope == 1 ? 2048 : (long) (Math.atan(slope) * 8192 / Math.PI);
        for (int i = 1; i < 16; i++) {
            if (Math.atan(i) * 8192 / Math.PI - fov >= 1024) {
                return i;
            }
        }
        return 16;
    }

    static int bam(double radians) {
        return (int) Math.round(radians * (2147483648.0 / Math.PI));
    }

    public int angleTo(double px, double py) {
        return bam(Math.atan2(py - y, px - x));
    }
}
