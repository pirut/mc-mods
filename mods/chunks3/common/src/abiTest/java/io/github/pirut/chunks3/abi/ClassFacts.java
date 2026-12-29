package io.github.pirut.chunks3.abi;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a class file declares, read straight from its bytes: access flags, fields, methods (with every method they
 * call), and the inner-class table. Nothing is loaded or initialized, so it reads Minecraft-typed classes without
 * Minecraft, and it reads the remapped Fabric jar as well as the named classes, which no class loader could serve to
 * the same test. A small reader of our own, so these tests need no bytecode library on either loader's classpath.
 */
public final class ClassFacts {
    public static final int PUBLIC = 0x0001, PRIVATE = 0x0002, PROTECTED = 0x0004, STATIC = 0x0008, FINAL = 0x0010,
            VOLATILE = 0x0040, ABSTRACT = 0x0400, INTERFACE = 0x0200;

    /** A field or method as declared. */
    public record Member(String name, String desc, int access) {
        public boolean isMethod() { return desc.startsWith("("); }
    }

    /** One call instruction in a method body ({@code invokevirtual}, {@code invokespecial}, {@code invokestatic} or {@code invokeinterface}). */
    public record Call(String owner, String name, String desc) {}

    public final String name;
    public final String superName;
    public final int access;
    public final List<String> interfaces = new ArrayList<>();
    public final List<Member> fields = new ArrayList<>();
    public final List<Member> methods = new ArrayList<>();
    /** The calls in each method's body, keyed {@code name + desc}; a method with no code has none. */
    public final Map<String, List<Call>> calls = new LinkedHashMap<>();
    /** The inner-class table: class name to its declared access, so a nested class's real {@code private static}. */
    public final Map<String, Integer> innerAccess = new HashMap<>();
    /** Compile-time {@code int} constants of fields ({@code static final int X = 1}): field name to value. */
    public final Map<String, Integer> intConstants = new HashMap<>();

    private ClassFacts(String name, String superName, int access) {
        this.name = name;
        this.superName = superName;
        this.access = access;
    }

    public static ClassFacts read(byte[] bytes) {
        try {
            return new Reader(new DataInputStream(new ByteArrayInputStream(bytes))).read();
        } catch (IOException e) {
            throw new IllegalArgumentException("not a readable class file", e);
        }
    }

    public Member field(String fieldName) {
        for (Member field : fields) if (field.name.equals(fieldName)) return field;
        return null;
    }

    public List<Member> methodsNamed(String methodName) {
        List<Member> found = new ArrayList<>();
        for (Member method : methods) if (method.name.equals(methodName)) found.add(method);
        return found;
    }

    public Member method(String methodName, String desc) {
        for (Member method : methods) if (method.name.equals(methodName) && method.desc.equals(desc)) return method;
        return null;
    }

    /** This class's access as declared where it is nested (the inner-class table), else its own header's. */
    public int declaredAccess() {
        Integer inner = innerAccess.get(name);
        return inner != null ? inner : access;
    }

    private static final class Reader {
        private final DataInputStream in;
        private int[] tags;
        private Object[] values;
        private int[] refA;
        private int[] refB;

        Reader(DataInputStream in) { this.in = in; }

        ClassFacts read() throws IOException {
            if (in.readInt() != 0xCAFEBABE) throw new IOException("bad magic");
            in.readUnsignedShort();
            in.readUnsignedShort();
            readPool();
            int access = in.readUnsignedShort();
            String name = className(in.readUnsignedShort());
            int superIndex = in.readUnsignedShort();
            ClassFacts facts = new ClassFacts(name, superIndex == 0 ? null : className(superIndex), access);
            for (int n = in.readUnsignedShort(); n > 0; n--) facts.interfaces.add(className(in.readUnsignedShort()));
            for (int n = in.readUnsignedShort(); n > 0; n--) {
                int flags = in.readUnsignedShort();
                String fieldName = utf8(in.readUnsignedShort()), desc = utf8(in.readUnsignedShort());
                for (int a = in.readUnsignedShort(); a > 0; a--) {
                    String attribute = utf8(in.readUnsignedShort());
                    int length = in.readInt();
                    if (attribute.equals("ConstantValue") && desc.equals("I")) {
                        Object value = values[in.readUnsignedShort()];
                        if (value instanceof Integer constant) facts.intConstants.put(fieldName, constant);
                    } else {
                        in.skipNBytes(length);
                    }
                }
                facts.fields.add(new Member(fieldName, desc, flags));
            }
            for (int n = in.readUnsignedShort(); n > 0; n--) {
                int flags = in.readUnsignedShort();
                String methodName = utf8(in.readUnsignedShort()), desc = utf8(in.readUnsignedShort());
                facts.methods.add(new Member(methodName, desc, flags));
                List<Call> calls = new ArrayList<>();
                for (int a = in.readUnsignedShort(); a > 0; a--) {
                    String attribute = utf8(in.readUnsignedShort());
                    int length = in.readInt();
                    if (attribute.equals("Code")) readCode(length, calls);
                    else in.skipNBytes(length);
                }
                facts.calls.put(methodName + desc, calls);
            }
            for (int a = in.readUnsignedShort(); a > 0; a--) {
                String attribute = utf8(in.readUnsignedShort());
                int length = in.readInt();
                if (attribute.equals("InnerClasses")) {
                    for (int n = in.readUnsignedShort(); n > 0; n--) {
                        int inner = in.readUnsignedShort();
                        in.readUnsignedShort();
                        in.readUnsignedShort();
                        int flags = in.readUnsignedShort();
                        facts.innerAccess.put(className(inner), flags);
                    }
                } else {
                    in.skipNBytes(length);
                }
            }
            return facts;
        }

        private void readPool() throws IOException {
            int count = in.readUnsignedShort();
            tags = new int[count];
            values = new Object[count];
            refA = new int[count];
            refB = new int[count];
            for (int i = 1; i < count; i++) {
                int tag = in.readUnsignedByte();
                tags[i] = tag;
                switch (tag) {
                    case 1 -> values[i] = in.readUTF();
                    case 3 -> values[i] = in.readInt();
                    case 4 -> in.readInt();
                    case 5, 6 -> { in.readLong(); i++; }
                    case 7, 8, 16, 19, 20 -> refA[i] = in.readUnsignedShort();
                    case 9, 10, 11, 12, 17, 18 -> { refA[i] = in.readUnsignedShort(); refB[i] = in.readUnsignedShort(); }
                    case 15 -> { in.readUnsignedByte(); refB[i] = in.readUnsignedShort(); }
                    default -> throw new IOException("unknown constant tag " + tag);
                }
            }
        }

        private String utf8(int index) { return (String) values[index]; }

        private String className(int index) { return utf8(refA[index]); }

        private void readCode(int length, List<Call> calls) throws IOException {
            in.readUnsignedShort();
            in.readUnsignedShort();
            int codeLength = in.readInt();
            byte[] code = new byte[codeLength];
            in.readFully(code);
            scan(code, calls);
            // The attribute's remainder: the exception table and the code's own attributes.
            in.skipNBytes(length - 8 - codeLength);
        }

        private void scan(byte[] code, List<Call> calls) {
            int pc = 0;
            while (pc < code.length) {
                int op = code[pc] & 0xFF;
                switch (op) {
                    case 0xB6, 0xB7, 0xB8, 0xB9 -> {
                        int ref = ((code[pc + 1] & 0xFF) << 8) | (code[pc + 2] & 0xFF);
                        int nameAndType = refB[ref];
                        calls.add(new Call(className(refA[ref]), utf8(refA[nameAndType]), utf8(refB[nameAndType])));
                        pc += op == 0xB9 ? 5 : 3;
                    }
                    case 0xAA -> {
                        int at = (pc + 4) & ~3;
                        int low = int32(code, at + 4), high = int32(code, at + 8);
                        pc = at + 12 + (high - low + 1) * 4;
                    }
                    case 0xAB -> {
                        int at = (pc + 4) & ~3;
                        pc = at + 8 + int32(code, at + 4) * 8;
                    }
                    case 0xC4 -> pc += (code[pc + 1] & 0xFF) == 0x84 ? 6 : 4;
                    default -> pc += width(op);
                }
            }
        }

        private static int int32(byte[] code, int at) {
            return ((code[at] & 0xFF) << 24) | ((code[at + 1] & 0xFF) << 16) | ((code[at + 2] & 0xFF) << 8) | (code[at + 3] & 0xFF);
        }

        /** Bytes an instruction takes, for every opcode that has a fixed width. */
        private static int width(int op) {
            if (op == 0x10 || op == 0x12 || (op >= 0x15 && op <= 0x19) || (op >= 0x36 && op <= 0x3A) || op == 0xA9 || op == 0xBC) return 2;
            if (op == 0x11 || op == 0x13 || op == 0x14 || op == 0x84 || (op >= 0x99 && op <= 0xA8) || (op >= 0xB2 && op <= 0xB5)
                    || op == 0xBB || op == 0xBD || op == 0xC0 || op == 0xC1 || op == 0xC6 || op == 0xC7) return 3;
            if (op == 0xC5) return 4;
            if (op == 0xBA || op == 0xC8 || op == 0xC9) return 5;
            return 1;
        }
    }
}
