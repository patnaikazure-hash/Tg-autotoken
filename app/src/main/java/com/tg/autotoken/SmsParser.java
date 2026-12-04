package com.tg.autotoken;

/**
 * Ports all SMS/token format parsers from bot-server.js:
 *   1. BYPASS SMS     (📱 BYPASS SMS🌚 …)
 *   2. Intercepted SMS
 *   3. SkillX Token
 *   4. Airtel Token
 *   5. Standard       (fallback)
 */
public class SmsParser {

    public static class ParseResult {
        public final String to;
        public final String message;
        public final String type;

        public ParseResult(String to, String message, String type) {
            this.to      = to;
            this.message = message;
            this.type    = type;
        }
    }

    /** Returns null if the text does not match any known format. */
    public static ParseResult parse(String text) {
        if (text == null || text.isEmpty()) return null;

        ParseResult r;

        r = parseBypassSms(text);      if (r != null) return r;
        r = parseInterceptedSms(text); if (r != null) return r;
        r = parseSkillX(text);         if (r != null) return r;
        r = parseAirtel(text);         if (r != null) return r;
        r = parseStandard(text);       if (r != null) return r;
        r = parseRawPhoneToken(text);  if (r != null) return r;

        return null;
    }

    // ── 1. BYPASS SMS ────────────────────────────────────────────────────────
    // Format (from the Fanta auto-token bot):
    //   📱 BYPASS SMS🌚 @ROOT_BYPASS_999
    //
    //   To (Tap to copy):
    //   07022400184
    //
    //   Body (Tap to copy):
    //   PHONEPE-MULTI-SMS-VERIFY ZMD9ZRK84ZDP9...
    private static ParseResult parseBypassSms(String text) {
        if (!text.contains("BYPASS SMS") && !text.contains("bypass sms")) return null;

        String to   = extractAfterLabel(text, new String[]{"To (Tap to copy):", "To:"});
        String body = extractAfterLabel(text, new String[]{"Body (Tap to copy):", "Body:"});

        if (to == null || body == null) return null;
        return new ParseResult(to.trim(), body.trim(), "BYPASS SMS");
    }

    // ── 2. Intercepted SMS ────────────────────────────────────────────────────
    // Format:
    //   🔔 Intercepted SMS
    //   📱 To: 09123456789
    //   💬 Body: Your OTP is 123456
    private static ParseResult parseInterceptedSms(String text) {
        if (!text.contains("Intercepted SMS")) return null;

        String to   = extractInlineValue(text, new String[]{"📱 To:", "To:"});
        String body = extractInlineValue(text, new String[]{"💬 Body:", "Body:"});

        if (to == null || body == null) return null;
        return new ParseResult(to.trim(), body.trim(), "Intercepted SMS");
    }

    // ── 3. SkillX Token ───────────────────────────────────────────────────────
    // Format:
    //   🎯 SkillX Token
    //   Number: 09123456789
    //   Token: ABC123XYZ
    private static ParseResult parseSkillX(String text) {
        if (!text.contains("SkillX")) return null;

        String to    = extractInlineValue(text, new String[]{"Number:", "number:"});
        String token = extractInlineValue(text, new String[]{"Token:", "token:"});

        if (to == null || token == null) return null;
        return new ParseResult(to.trim(), token.trim(), "SkillX Token");
    }

    // ── 4. Airtel Token ───────────────────────────────────────────────────────
    // Format:
    //   📶 Airtel Token
    //   Phone: 09123456789
    //   Code: 123456
    private static ParseResult parseAirtel(String text) {
        if (!text.contains("Airtel")) return null;

        String to   = extractInlineValue(text, new String[]{"Phone:", "phone:", "Number:", "number:"});
        String code = extractInlineValue(text, new String[]{"Code:", "code:", "Token:", "token:"});

        if (to == null || code == null) return null;
        return new ParseResult(to.trim(), code.trim(), "Airtel Token");
    }

    // ── 5. Standard (fallback) ────────────────────────────────────────────────
    // Format:
    //   To: 09123456789
    //   Message: Your verification code is 123456
    private static ParseResult parseStandard(String text) {
        String to  = extractInlineValue(text, new String[]{"To:", "to:", "Number:", "number:"});
        String msg = extractInlineValue(text, new String[]{"Message:", "message:", "Body:", "body:", "SMS:", "sms:"});

        if (to == null || msg == null) return null;
        // Basic phone sanity: must start with digit or '+'
        if (!to.trim().matches("[+\\d].*")) return null;
        return new ParseResult(to.trim(), msg.trim(), "Standard");
    }

    // ── 6. Raw phone + token (single line or two-token line) ─────────────────
    // Formats:
    //   +917428192234 YESPRODUPI ppuI7lvLXivKYTTvtevgwX80aCJOKOS5qhzfY
    //   09123456789 ABC123TOKEN
    //   +91xxxxxxxxxx
    //   YESBANK token (phone on same line, space-separated)
    private static ParseResult parseRawPhoneToken(String text) {
        // Work with first non-empty line only
        String firstLine = "";
        for (String l : text.split("\n")) {
            if (!l.trim().isEmpty()) { firstLine = l.trim(); break; }
        }
        if (firstLine.isEmpty()) return null;

        // Split on whitespace — first token must be a phone number
        String[] parts = firstLine.split("\\s+", 2);
        if (parts.length < 2) return null;

        String phone = parts[0].replaceAll("[^+\\d]", "");
        // Phone: 7-15 digits, optionally starting with +
        if (!phone.matches("\\+?\\d{7,15}")) return null;

        String token = parts[1].trim();
        if (token.isEmpty()) return null;

        return new ParseResult(phone, token, "Token");
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Finds a label on its own line, then returns the NEXT non-empty line as
     * the value. Used for the BYPASS SMS "To (Tap to copy):\n07022400184" format.
     */
    private static String extractAfterLabel(String text, String[] labels) {
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            for (String label : labels) {
                if (line.equalsIgnoreCase(label) || line.equalsIgnoreCase(label.trim())) {
                    // next non-empty line
                    for (int j = i + 1; j < lines.length; j++) {
                        String next = lines[j].trim();
                        if (!next.isEmpty()) return next;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Finds "Label: value" on a single line and returns the value portion.
     */
    private static String extractInlineValue(String text, String[] labels) {
        String[] lines = text.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            for (String label : labels) {
                if (trimmed.toLowerCase().startsWith(label.toLowerCase())) {
                    String value = trimmed.substring(label.length()).trim();
                    if (!value.isEmpty()) return value;
                }
            }
        }
        return null;
    }
}
