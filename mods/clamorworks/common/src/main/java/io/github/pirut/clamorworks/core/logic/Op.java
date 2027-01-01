package io.github.pirut.clamorworks.core.logic;

/** How two numbers are compared. */
public enum Op {
    LESS("<"), AT_MOST("\u2264"), SAME("="), OTHER("\u2260"), AT_LEAST("\u2265"), MORE(">");

    public final String sign;

    Op(String sign) {
        this.sign = sign;
    }

    public boolean test(int a, int b) {
        return switch (this) {
            case LESS -> a < b;
            case AT_MOST -> a <= b;
            case SAME -> a == b;
            case OTHER -> a != b;
            case AT_LEAST -> a >= b;
            case MORE -> a > b;
        };
    }

    public static Op parse(String s) {
        for (Op o : values()) if (o.name().equals(s)) return o;
        return null;
    }
}
