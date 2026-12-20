package app.kindesk;

/** Reads one string value out of a small JSON answer from the Kindesk server (no library needed). */
final class KindeskJson {

    /** The unescaped string value of "name", or null if it is missing or not a string. */
    static String str(String json, String name) {
        if (json == null) return null;
        int k = json.indexOf("\"" + name + "\"");
        if (k < 0) return null;
        int colon = json.indexOf(':', k + name.length() + 2);
        if (colon < 0) return null;
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        if (i >= json.length() || json.charAt(i) != '"') return null;
        StringBuilder b = new StringBuilder();
        for (i++; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (ch == '"') return b.toString();
            if (ch == '\\' && i + 1 < json.length()) {
                char e = json.charAt(++i);
                if (e == 'n') b.append('\n');
                else if (e == 't') b.append('\t');
                else if (e == 'r') continue;
                else if (e == 'u' && i + 4 < json.length()) {
                    b.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                    i += 4;
                } else b.append(e);
            } else {
                b.append(ch);
            }
        }
        return null;
    }

    private KindeskJson() {
    }
}
