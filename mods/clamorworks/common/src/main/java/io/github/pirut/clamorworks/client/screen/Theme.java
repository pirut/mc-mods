package io.github.pirut.clamorworks.client.screen;

/** Every colour the screens use (tools/mock/SCREENS.md, section 1). Opaque ARGB unless it says otherwise. */
public final class Theme {
    /** Every surface. */
    public static final int PAPER = 0xFFF2F1ED;
    /** Type, rules, solid bars, finished things. */
    public static final int INK = 0xFF111111;
    /** Second text. */
    public static final int MID = 0xFF5F5E5A;
    /** What isn't available, and minor marks. */
    public static final int GREY = 0xFFC9C6BF;
    /** Under the pointer. */
    public static final int PALE = 0xFFDEDBD4;
    /** One thing per screen: what is happening right now. */
    public static final int SIGNAL = 0xFF2438E0;

    /** A sheet of paper laid over an item that isn't available, or only wanted. */
    public static final int VEIL = 0xB8F2F1ED;
    /** A thinner one. */
    public static final int THIN_VEIL = 0xA6F2F1ED;

    private Theme() {}
}
