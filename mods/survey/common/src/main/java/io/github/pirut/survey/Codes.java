package io.github.pirut.survey;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Locale;

/**
 * The code a player is given for a find. With a key loaded (from a datapack's {@code data/<ns>/survey/code_key.json},
 * {@code {"key": "..."}}), each player gets their own code: {@code <id>-XXXX-XXXX}, where the eight characters are the
 * first 40 bits of HMAC-SHA256(key, {@code "survey/v1/<id>/<player name in lower case>"}) in Crockford base32.
 * Without a key, the entry's own {@code code} is used. A website holding the same key can check codes.
 */
public final class Codes {
    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    public static final int MIN_KEY_LENGTH = 16;

    private static volatile String key;

    private Codes() {
    }

    public static void setKey(String newKey) {
        key = newKey;
    }

    public static boolean hasKey() {
        return key != null;
    }

    /** The code for this player and point, or null if there is neither a key nor a fixed code. */
    public static String forPlayer(Discrepancy d, String playerName) {
        String k = key;
        if (k != null) return code(k, d.id(), playerName);
        return d.code();
    }

    /** {@code <id>-XXXX-XXXX} for this key, id and player name. */
    public static String code(String key, String id, String playerName) {
        byte[] mac;
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac = hmac.doFinal(("survey/v1/" + id + "/" + playerName.toLowerCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
        long bits = 0;
        for (int i = 0; i < 5; i++) bits = (bits << 8) | (mac[i] & 0xFF);
        StringBuilder out = new StringBuilder(id).append('-');
        for (int i = 0; i < 8; i++) {
            if (i == 4) out.append('-');
            out.append(ALPHABET.charAt((int) ((bits >>> (35 - 5 * i)) & 31)));
        }
        return out.toString();
    }
}
