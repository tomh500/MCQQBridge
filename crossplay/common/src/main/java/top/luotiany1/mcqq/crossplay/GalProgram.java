package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** A bounded display program. Each instruction tests one integer and draws at most one line. */
public final class GalProgram {
    public static final String OFFER = "mastergal:program_offer_v1";
    public static final String FETCH = "mastergal:program_fetch_v1";
    public static final String STATE = "mastergal:program_state_v1";
    public static final String STOP = "mastergal:program_stop_v1";
    public final String id, digest;
    private final String code;
    private final String[][] instructions;

    public interface Canvas {
        void line(String label, int rgb, int value, int maximum);
    }

    /** First matching rule wins. Format: MAX n, then LE threshold RRGGBB label. */
    public GalProgram(String id, String source) {
        if (!id.matches("[a-z0-9_]{1,32}:[a-z0-9_]{1,32}") || source.length() > 768)
            throw new IllegalArgumentException("Invalid display program");
        String[] lines = source.split("\n", -1);
        if (lines.length < 2 || lines.length > 9 || !lines[0].matches("MAX [1-9][0-9]{0,4}"))
            throw new IllegalArgumentException("Invalid header");
        maximum = Integer.parseInt(lines[0].substring(4));
        instructions = new String[lines.length - 1][];
        int previous = -1;
        for (int i = 1; i < lines.length; ++i) {
            if (!lines[i].matches("LE (0|[1-9][0-9]{0,4}) [A-F0-9]{6} [a-zA-Z0-9 _\\-\\u4e00-\\u9fff]{1,24}"))
                throw new IllegalArgumentException("Invalid instruction");
            String[] fields = lines[i].split(" ", 4);
            int end = Integer.parseInt(fields[1]);
            if (end <= previous || end > maximum) throw new IllegalArgumentException("Invalid range");
            instructions[i-1] = fields;
            previous = end;
        }
        if (previous != maximum) throw new IllegalArgumentException("Incomplete range");
        this.id = id;
        this.code = source;
        this.digest = hash("display-v1\n" + id + "\n" + source);
    }

    public final int maximum;
    public static String hash(String s) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)))
                hex.append(Integer.toHexString(256 + (b & 255)).substring(1));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    public byte[] bytes() { return code.getBytes(StandardCharsets.UTF_8); }
    public String manifest() { return id + "|" + digest; }
    public void run(int value, Canvas canvas) {
        if (value < 0 || value > maximum) return;
        for (String[] rule : instructions) {
            if (value <= Integer.parseInt(rule[1])) {
                canvas.line(rule[3], Integer.parseInt(rule[2], 16), value, maximum);
                return;
            }
        }
    }
}
