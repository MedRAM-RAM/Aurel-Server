package com.jellyarr.app.services;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A regex written with named groups, rewritten to numbered groups at load time. Android before 8.0 has no
 * {@code Matcher.group(String)}, and the app supports Android 5.
 */
final class NamedRegex {

    final Pattern pattern;
    private final Map<String, Integer> names;

    private NamedRegex(Pattern pattern, Map<String, Integer> names) {
        this.pattern = pattern;
        this.names = names;
    }

    /** Compiles the regex case-insensitively; returns null when this regex engine cannot take it. */
    static NamedRegex compile(String re) {
        if (re == null || re.isEmpty()) return null;
        Map<String, Integer> names = new HashMap<>();
        StringBuilder out = new StringBuilder(re.length());
        boolean inClass = false;
        int groups = 0;
        for (int i = 0; i < re.length(); i++) {
            char c = re.charAt(i);
            if (c == '\\') {
                if (!inClass && i + 1 < re.length() && re.charAt(i + 1) == 'k' && i + 2 < re.length() && re.charAt(i + 2) == '<') {
                    int end = re.indexOf('>', i);
                    Integer idx = end > 0 ? names.get(re.substring(i + 3, end)) : null;
                    if (idx == null) return null;
                    out.append("(?:\\").append(idx).append(')');
                    i = end;
                    continue;
                }
                out.append(c);
                if (i + 1 < re.length()) out.append(re.charAt(++i));
                continue;
            }
            if (inClass) {
                if (c == ']') inClass = false;
                out.append(c);
                continue;
            }
            if (c == '[') {
                inClass = true;
                out.append(c);
                if (i + 1 < re.length() && re.charAt(i + 1) == '^') out.append(re.charAt(++i));
                if (i + 1 < re.length() && re.charAt(i + 1) == ']') out.append(re.charAt(++i)); // a leading ] is literal
                continue;
            }
            if (c == '(') {
                if (i + 1 < re.length() && re.charAt(i + 1) == '?') {
                    boolean named = i + 3 < re.length() && re.charAt(i + 2) == '<' && re.charAt(i + 3) != '=' && re.charAt(i + 3) != '!';
                    if (named) {
                        int end = re.indexOf('>', i);
                        if (end < 0) return null;
                        names.put(re.substring(i + 3, end), ++groups);
                        out.append('(');
                        i = end;
                        continue;
                    }
                    out.append(c);
                    continue;
                }
                groups++;
            }
            out.append(c);
        }
        try {
            return new NamedRegex(Pattern.compile(out.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE), names);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    Matcher matcher(CharSequence s) {
        return pattern.matcher(s);
    }

    /** The text a named group matched, or null when it did not take part or matched nothing. */
    String get(Matcher m, String name) {
        Integer i = names.get(name);
        if (i == null) return null;
        String v = m.group(i);
        return v == null || v.isEmpty() ? null : v;
    }
}
