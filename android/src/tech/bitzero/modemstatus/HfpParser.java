package tech.bitzero.modemstatus;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses Hands-Free Profile AT responses (pure Java; see android/test/HfpParserTest.java). */
final class HfpParser {
    private static final Pattern NAME = Pattern.compile("\\(\\s*\"([^\"]+)\"");
    private static final Pattern VALUES = Pattern.compile("\\+CIND:\\s*([0-9][0-9, ]*)");
    private static final Pattern OPERATOR = Pattern.compile("\\+COPS:[^\"\\r\\n]*\"([^\"]*)\"");

    private HfpParser() { }

    /** Pairs the phone's own indicator order (AT+CIND=?) with the current values (AT+CIND?). */
    static Map<String, Integer> indicators(String names, String values) {
        Map<String, Integer> out = new HashMap<>();
        Matcher v = VALUES.matcher(values);
        if (!v.find()) return out;
        String[] nums = v.group(1).split(",");
        Matcher n = NAME.matcher(names);
        for (int i = 0; i < nums.length && n.find(); i++) {
            String num = nums[i].trim();
            if (!num.isEmpty()) out.put(n.group(1), Integer.parseInt(num));
        }
        return out;
    }

    static String operator(String cops) {
        Matcher m = OPERATOR.matcher(cops);
        return m.find() && !m.group(1).isEmpty() ? m.group(1) : null;
    }

    static boolean isFinal(String response) {
        return response.contains("\r\nOK\r\n") || response.contains("ERROR");
    }
}
