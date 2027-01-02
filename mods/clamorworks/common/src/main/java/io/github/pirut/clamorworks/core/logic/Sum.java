package io.github.pirut.clamorworks.core.logic;

/** What a calculator does with two numbers. Results are cut off at {@link Signals#MOST}; dividing by nothing gives nothing. */
public enum Sum {
    ADD("+"), TAKE("-"), TIMES("x"), OVER(":"), REST("rest"), LOW("min"), HIGH("max"), AND("and"), OR("or"), XOR("xor");

    public final String sign;

    Sum(String sign) {
        this.sign = sign;
    }

    public int of(int a, int b) {
        return Signals.clamp(switch (this) {
            case ADD -> (long) a + b;
            case TAKE -> (long) a - b;
            case TIMES -> (long) a * b;
            case OVER -> b == 0 ? 0 : a / b;
            // Counts round upwards from 0 also for what lies below it, so a clock hand never points backwards
            case REST -> b == 0 ? 0 : Math.floorMod(a, b);
            case LOW -> Math.min(a, b);
            case HIGH -> Math.max(a, b);
            case AND -> a & b;
            case OR -> a | b;
            case XOR -> a ^ b;
        });
    }

    public static Sum parse(String s) {
        for (Sum o : values()) if (o.name().equals(s)) return o;
        return null;
    }
}
