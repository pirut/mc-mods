package io.github.pirut.chunks3.abi;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The members of Chunks3 that Axis Mundi's mixins actually bind to, read from the mixin sources in this repository, so
 * {@link Abi#AXIS} cannot drift behind a mixin someone adds. Reads annotations only: which Chunks3 class a mixin
 * targets, the methods its injectors name, the calls they inject at, and the fields it shadows or accesses.
 */
public final class AxisMixinTargets {
    private AxisMixinTargets() {}

    /** A method an injector (or shadow) names; {@code desc} is null when the annotation names it without one. */
    public record MethodTarget(String owner, String name, String desc, String file) {}

    public record FieldTarget(String owner, String name, String file) {}

    /** A call an injector wraps or redirects inside {@code method}. */
    public record CallTarget(String owner, String method, String methodDesc, String targetOwner, String targetName, String targetDesc, String file) {}

    public record Found(List<MethodTarget> methods, List<FieldTarget> fields, List<CallTarget> calls) {}

    private static final String CHUNKS3 = "io.github.pirut.chunks3.";
    private static final Pattern IMPORT = Pattern.compile("(?m)^import\\s+([\\w.]+)\\.(\\w+)\\s*;");
    private static final Pattern STRING = Pattern.compile("\"([^\"]*)\"");
    private static final Pattern CLASS_REF = Pattern.compile("([\\w.]+)\\.class");
    private static final Pattern METHOD_ATTR = Pattern.compile("method\\s*=\\s*(\\{[^}]*\\}|\"[^\"]*\")");
    private static final Pattern TARGET_ATTR = Pattern.compile("target\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern INVOKE = Pattern.compile("\"INVOKE\"");
    private static final Pattern CALL = Pattern.compile("L([^;]+);([^(]+)(\\(.*)");
    private static final Pattern INJECTOR = Pattern.compile(
            "@(Inject|WrapOperation|Redirect|ModifyArg|ModifyArgs|ModifyVariable|ModifyConstant|ModifyExpressionValue|ModifyReturnValue|WrapWithCondition|WrapMethod)\\s*\\(");
    private static final Pattern ACCESSOR = Pattern.compile("@Accessor\\s*\\(");
    private static final Pattern SHADOW = Pattern.compile("@Shadow\\b");
    private static final Pattern DECLARATION = Pattern.compile(
            "\\s*(?:@\\w+(?:\\([^)]*\\))?\\s*)*(?:(?:public|private|protected|static|final|abstract|synchronized|native)\\s+)*"
                    + "[\\w$.]+(?:<[^>;=(]*>)?(?:\\[\\])*\\s+(\\w+)\\s*([;=(])");

    /** Scans every Java file under the roots whose path has a {@code mixin} directory. */
    public static Found scan(List<Path> roots) {
        Found found = new Found(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(p -> p.toString().endsWith(".java") && p.toString().replace('\\', '/').contains("/mixin/")).sorted()
                        .forEach(file -> scanFile(file, found));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return found;
    }

    private static void scanFile(Path file, Found found) {
        String text = AbiChecks.read(file).replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
        Map<String, String> imports = new HashMap<>();
        Matcher imported = IMPORT.matcher(text);
        while (imported.find()) imports.put(imported.group(2), imported.group(1) + "." + imported.group(2));
        List<String> owners = owners(text, imports);
        if (owners.isEmpty()) return;
        String name = file.getFileName().toString();
        for (String owner : owners) {
            Matcher injector = INJECTOR.matcher(text);
            while (injector.find()) {
                String block = block(text, injector.end() - 1);
                List<String> methods = new ArrayList<>();
                Matcher method = METHOD_ATTR.matcher(block);
                while (method.find()) {
                    Matcher each = STRING.matcher(method.group(1));
                    while (each.find()) methods.add(each.group(1));
                }
                boolean invokes = INVOKE.matcher(block).find();
                for (String spec : methods) {
                    String[] parsed = nameAndDesc(spec);
                    found.methods().add(new MethodTarget(owner, parsed[0], parsed[1], name));
                    if (!invokes) continue;
                    Matcher target = TARGET_ATTR.matcher(block);
                    while (target.find()) {
                        Matcher call = CALL.matcher(target.group(1));
                        if (call.matches()) found.calls().add(new CallTarget(owner, parsed[0], parsed[1], call.group(1), call.group(2), call.group(3), name));
                    }
                }
            }
            Matcher accessor = ACCESSOR.matcher(text);
            while (accessor.find()) {
                Matcher value = STRING.matcher(block(text, accessor.end() - 1));
                if (value.find()) found.fields().add(new FieldTarget(owner, value.group(1), name));
            }
            Matcher shadow = SHADOW.matcher(text);
            while (shadow.find()) {
                int at = shadow.end();
                if (at < text.length() && text.charAt(skipSpace(text, at)) == '(') at = skipSpace(text, at) + block(text, skipSpace(text, at)).length() + 2;
                Matcher declaration = DECLARATION.matcher(text);
                declaration.region(at, text.length());
                if (declaration.lookingAt()) {
                    if (declaration.group(2).equals("(")) found.methods().add(new MethodTarget(owner, declaration.group(1), null, name));
                    else found.fields().add(new FieldTarget(owner, declaration.group(1), name));
                }
            }
        }
    }

    private static int skipSpace(String text, int at) {
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
        return at;
    }

    /** Internal names of the Chunks3 classes the file's {@code @Mixin} targets; empty for a mixin on anything else. */
    private static List<String> owners(String text, Map<String, String> imports) {
        List<String> owners = new ArrayList<>();
        Matcher mixin = Pattern.compile("@Mixin\\s*\\(").matcher(text);
        while (mixin.find()) {
            String block = block(text, mixin.end() - 1);
            Matcher strings = STRING.matcher(block);
            while (strings.find()) if (strings.group(1).startsWith(CHUNKS3)) owners.add(strings.group(1).replace('.', '/'));
            Matcher refs = CLASS_REF.matcher(block);
            while (refs.find()) {
                String name = refs.group(1);
                String full = name.contains(".") ? name : imports.getOrDefault(name, name);
                if (full.startsWith(CHUNKS3)) owners.add(full.replace('.', '/'));
            }
        }
        return owners;
    }

    /** The text between the parenthesis at {@code open} and its match. */
    private static String block(String text, int open) {
        int depth = 0;
        boolean quoted = false;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' && text.charAt(i - 1) != '\\') quoted = !quoted;
            if (quoted) continue;
            if (c == '(') depth++;
            else if (c == ')' && --depth == 0) return text.substring(open + 1, i);
        }
        throw new IllegalStateException("unbalanced annotation near " + text.substring(open, Math.min(text.length(), open + 80)));
    }

    /** {@code name}, {@code name(desc)ret} or {@code Lowner;name(desc)ret} as {@code {name, desc-or-null}}. */
    private static String[] nameAndDesc(String spec) {
        int paren = spec.indexOf('(');
        if (paren < 0) return new String[] {spec, null};
        String name = spec.substring(0, paren);
        int semicolon = name.indexOf(';');
        return new String[] {semicolon >= 0 ? name.substring(semicolon + 1) : name, spec.substring(paren)};
    }
}
