package com.blackwithersteve.lattedoom.picker;

abstract class ListPage {
    public static final int LIST = 0;

    private final int x0, x1;
    // by column, the list's null
    private final int[][] buttons;
    protected int column = LIST, row, top;

    protected ListPage(int x0, int x1, int[][] buttons) {
        this.x0 = x0;
        this.x1 = x1;
        this.buttons = buttons;
    }

    abstract int size();

    abstract void activate();

    public int column() {
        return column;
    }

    public int row() {
        return row;
    }

    public int top() {
        return top;
    }

    void key(Picker.Key k) {
        switch (k) {
            case UP -> {
                if (column != LIST) {
                    toList(size() - 1);
                } else if (row == 0) {
                    column = buttons.length - 1;
                } else {
                    row--;
                    show();
                }
            }
            case DOWN -> {
                if (column != LIST) {
                    toList(0);
                } else if (row + 1 >= size()) {
                    column = buttons.length - 1;
                } else {
                    row++;
                    show();
                }
            }
            case LEFT -> {
                if (column > LIST + 1) {
                    column--;
                }
            }
            case RIGHT -> {
                if (column != LIST && column < buttons.length - 1) {
                    column++;
                }
            }
            case ENTER -> activate();
        }
    }

    private void toList(int r) {
        if (size() > 0) {
            column = LIST;
            row = Math.max(0, Math.min(r, size() - 1));
            show();
        }
    }

    private int[] itemAt(double fx, double fy) {
        if (fx >= x0 && fx < x1 && fy >= 86 && fy < 86 + 10 * Picker.ROWS) {
            final int r = top + (int) ((fy - 86) / 10);
            return r < size() ? new int[]{LIST, r} : null;
        }
        for (int b = LIST + 1; b < buttons.length; b++) {
            if (fx >= buttons[b][0] && fx < buttons[b][1] && fy >= Picker.PLAY_Y0 && fy < Picker.PLAY_Y1) {
                return new int[]{b, 0};
            }
        }
        return null;
    }

    boolean hover(double fx, double fy) {
        final int[] at = itemAt(fx, fy);
        if (at == null) {
            return false;
        }
        column = at[0];
        if (at[0] == LIST) {
            row = at[1];
        }
        return true;
    }

    boolean click(double fx, double fy, boolean twice) {
        final int[] at = itemAt(fx, fy);
        if (at == null) {
            return false;
        }
        final boolean again = at[0] == LIST && column == LIST && row == at[1] && twice;
        hover(fx, fy);
        if (at[0] != LIST || again) {
            activate();
        }
        return true;
    }

    boolean scroll(double fx, double fy, double amount) {
        if (fx >= x0 && fx < x1 && fy >= PickerFrame.TOP && fy < PickerFrame.BOTTOM) {
            final int most = Math.max(0, size() - Picker.ROWS);
            top = Math.max(0, Math.min(most, top - (int) Math.signum(amount)));
            row = Math.max(top, Math.min(top + Picker.ROWS - 1, row));
            return true;
        }
        return false;
    }

    protected void show() {
        if (row < top) {
            top = row;
        } else if (row >= top + Picker.ROWS) {
            top = row - Picker.ROWS + 1;
        }
    }
}
