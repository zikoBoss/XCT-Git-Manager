package com.xct.gitmanager;

import java.util.ArrayList;
import java.util.regex.Pattern;


final class IgnoreRules {
    private static final class Rule { Pattern re; boolean neg, dirOnly; }

    private final ArrayList<Rule> rules = new ArrayList<>();
    private final String base; 

    IgnoreRules(String base, String text) {
        this.base = base;
        for (String raw : text.split("\r?\n")) {
            String line = raw;
            int end = line.length();
            while (end > 0 && line.charAt(end - 1) == ' ') end--;
            line = line.substring(0, end);
            if (line.isEmpty() || line.startsWith("#")) continue;
            Rule r = new Rule();
            if (line.startsWith("!")) { r.neg = true; line = line.substring(1); }
            if (line.length() > 1 && line.charAt(0) == '\\' && (line.charAt(1) == '#' || line.charAt(1) == '!')) line = line.substring(1);
            if (line.endsWith("/")) { r.dirOnly = true; line = line.substring(0, line.length() - 1); }
            if (line.isEmpty()) continue;
            boolean anchored = line.indexOf('/') >= 0;
            if (line.startsWith("/")) line = line.substring(1);
            try {
                r.re = Pattern.compile("^" + (anchored ? "" : "(?:.*/)?") + glob(line) + "$");
                rules.add(r);
            } catch (Exception ignored) { }
        }
    }

    
    int match(String relPath, boolean isDir) {
        if (!relPath.startsWith(base)) return 0;
        String sub = relPath.substring(base.length());
        int result = 0;
        for (Rule r : rules) {
            if (r.dirOnly && !isDir) continue;
            if (r.re.matcher(sub).matches()) result = r.neg ? -1 : 1;
        }
        return result;
    }

    private static String glob(String g) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < g.length(); i++) {
            char c = g.charAt(i);
            if (c == '*') {
                if (i + 1 < g.length() && g.charAt(i + 1) == '*') {
                    i++;
                    if (i + 1 < g.length() && g.charAt(i + 1) == '/') { i++; b.append("(?:.*/)?"); }
                    else b.append(".*");
                } else b.append("[^/]*");
            } else if (c == '?') {
                b.append("[^/]");
            } else if (c == '[') {
                int j = g.indexOf(']', i + 2);
                if (j > i) {
                    String cls = g.substring(i, j + 1);
                    if (cls.startsWith("[!")) cls = "[^" + cls.substring(2);
                    b.append(cls);
                    i = j;
                } else b.append("\\[");
            } else if ("\\.+()^${}|".indexOf(c) >= 0) {
                b.append('\\').append(c);
            } else b.append(c);
        }
        return b.toString();
    }
}
