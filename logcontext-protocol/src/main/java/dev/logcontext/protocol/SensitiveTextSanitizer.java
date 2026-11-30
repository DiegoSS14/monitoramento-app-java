package dev.logcontext.protocol;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded, reusable detailed-v1 sanitizer for transient free-form text. */
public final class SensitiveTextSanitizer {
    private static final int MAX_LOGGER_CHARS = 128;
    private static final int MAX_MESSAGE_CHARS = ProtocolV1.MAX_MESSAGE_CHARS;
    private static final String REDACTED_TOKEN = "[REDACTED:TOKEN]";
    private static final Pattern ANSI = Pattern.compile("\\u001B(?:\\[[0-?]*[ -/]*[@-~]|\\][^\\u0007]*(?:\\u0007|\\u001B\\\\))");
    private static final Pattern CONTROLS = Pattern.compile("[\\p{Cc}\\p{Cf}&&[^\\n\\r\\t]]");
    private static final Pattern PEM = Pattern.compile("-----BEGIN [A-Z0-9 ]{1,48}-----[\\s\\S]{0,8192}?-----END [A-Z0-9 ]{1,48}-----");
    private static final Pattern MULTILINE_CREDENTIAL = Pattern.compile("(?im)^[ \\t]*(?:authorization|password|passwd|pwd|secret|token|api[-_ ]?key|private[-_ ]?key)[ \\t]*[:=][^\\r\\n]{0,512}(?:\\R[ \\t]+[^\\r\\n]{0,512}){1,8}");
    private static final Pattern JDBC = Pattern.compile("(?i)jdbc:[a-z0-9+.-]{1,48}:[^\\r\\n]{1,8192}");
    private static final Pattern AUTH = Pattern.compile("(?i)(\\bauthorization\\s*[:=]\\s*)(?:bearer|basic)\\s+[a-z0-9._~+/=-]{1,4096}");
    private static final Pattern BEARER = Pattern.compile("(?i)\\b(bearer|basic)\\s+[^\\s,;\\\"']{1,4096}");
    private static final Pattern JWT = Pattern.compile("(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{8,2048}\\.[A-Za-z0-9_-]{8,2048}\\.[A-Za-z0-9_-]{8,2048}(?![A-Za-z0-9_-])");
    private static final Pattern KEY_VALUE = Pattern.compile("(?i)([\\\"']?(?:access[-_ ]?token|refresh[-_ ]?token|auth[-_ ]?token|token|password|passwd|pwd|senha|secret|api[-_ ]?key|apikey|client[-_ ]?secret)[\\\"']?\\s*[:=]\\s*[\\\"']?)(?!\\[REDACTED:)([^\\\"']{1,4096}?)(?=[\\\"']?(?:\\s*[,}&;]|\\s*$))");
    private static final Pattern QUOTED_KEY_VALUE = Pattern.compile("(?i)(\\\"(?:access[-_ ]?token|refresh[-_ ]?token|auth[-_ ]?token|token|password|passwd|pwd|senha|secret|api[-_ ]?key|apikey|client[-_ ]?secret)\\\"\\s*:\\s*\\\")[^\\\"]{1,4096}(\\\")");
    private static final Pattern URL_USERINFO = Pattern.compile("(?i)(\\b[a-z][a-z0-9+.-]{0,15}://)[^/@\\s:]+(?::[^/@\\s]*)?@");
    private static final Pattern URL_QUERY_SECRET = Pattern.compile("(?i)([?&](?:access[-_ ]?token|refresh[-_ ]?token|auth[-_ ]?token|token|password|passwd|pwd|senha|secret|api[-_ ]?key|apikey|client[-_ ]?secret)=)[^&#\\s]{1,4096}");
    private static final Pattern EMAIL = Pattern.compile("(?i)(?<![A-Z0-9._%+-])[A-Z0-9._%+-]{1,64}@[A-Z0-9.-]{1,190}\\.[A-Z]{2,24}(?![A-Z0-9.-])");
    private static final Pattern CPF = Pattern.compile("(?<!\\d)(?:\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2})(?!\\d)");
    private static final Pattern SOURCE_LOCATION = Pattern.compile("(?i)\\((?:[a-z]:\\\\|/)?[^)\\r\\n]{0,240}\\.(?:java|kt|scala|class)(?::\\d+)?\\)");
    private static final Pattern HOST_PATH = Pattern.compile("(?<![A-Za-z0-9:/])(?:[A-Za-z]:\\\\(?:[^\\s:]+\\\\)*[^\\s:]+|/(?:[^\\s/]+/){1,8}[^\\s]*)");
    private static final Pattern JDBC_BARE = Pattern.compile("(?i)\\b(?:postgres(?:ql)?|mysql|mariadb|oracle|sqlserver|mongodb|redis)://[^\\s\\\"']{1,2048}");
    private static final Pattern BARE_CONNECTION = Pattern.compile("(?i)\\b(?:server|host|data source|datasource|user id|uid|password|pwd)\\s*=\\s*[^;\\r\\n]{1,512}(?:;(?:server|host|data source|datasource|user id|uid|password|pwd|database|initial catalog|integrated security|trusted_connection)\\s*=[^;\\r\\n]{1,512}){0,12}");
    private static final Pattern URL_ANY_QUERY_SECRET = Pattern.compile("(?i)([?&][^=&#\\s]*(?:token|password|passwd|pwd|senha|secret|api[-_]?key|apikey|credential|authorization)[^=&#\\s]*=)[^&#\\s]{1,4096}");
    private static final Pattern AUTHORIZATION = Pattern.compile("(?i)(authorization\\s*:\\s*)([^\\s,;]+)(?:\\s+[^\\s,;]+)?");
    private static final Pattern ASSIGNMENT_SECRET = Pattern.compile("(?i)(password|passwd|pwd|senha|secret|token|access_token|refresh_token|api[-_ ]?key)\\s*=\\s*([^\\s;,&]+)");

    /** Sanitizes and bounds a logger identifier without retaining unrestricted input. */
    public String sanitizeLogger(String logger) {
        if (logger == null) return "[REDACTED:LOGGER]";
        if (logger.length() > MAX_LOGGER_CHARS) return "[REDACTED:LOGGER]";
        String safe = clean(logger, MAX_LOGGER_CHARS);
        return safe.isBlank() ? "[REDACTED:LOGGER]" : safe;
    }

    /** Sanitizes and bounds a message to the protocol's 8 Ki-character limit. */
    public String sanitizeMessage(String message) {
        if (message == null) return "[REDACTED:MESSAGE]";
        if (message.length() > MAX_MESSAGE_CHARS) return "[REDACTED:MESSAGE]";
        String safe = clean(message, MAX_MESSAGE_CHARS);
        return safe;
    }

    /** Shared bounded sanitizer for transient fields whose origin has a larger explicit ceiling. */
    public String sanitizeBoundedText(String value, int maximumCharacters) {
        if (value == null) return null;
        if (maximumCharacters < 0 || maximumCharacters > 256 * 1024 || value.length() > maximumCharacters)
            throw new IllegalArgumentException("Text exceeds sanitization bounds");
        return clean(value, maximumCharacters);
    }

    private String clean(String input, int maxChars) {
        String bounded = prefix(input, maxChars);
        String safe = ANSI.matcher(bounded).replaceAll("");
        safe = CONTROLS.matcher(safe).replaceAll("");
        safe = PEM.matcher(safe).replaceAll("[REDACTED:CREDENTIAL]");
        safe = MULTILINE_CREDENTIAL.matcher(safe).replaceAll("[REDACTED:CREDENTIAL]");
        safe = JDBC.matcher(safe).replaceAll("[REDACTED:CONNECTION]");
        safe = JDBC_BARE.matcher(safe).replaceAll("[REDACTED:CONNECTION]");
        safe = BARE_CONNECTION.matcher(safe).replaceAll("[REDACTED:CONNECTION]");
        safe = SOURCE_LOCATION.matcher(safe).replaceAll("(source omitted)");
        safe = HOST_PATH.matcher(safe).replaceAll("[REDACTED:PATH]");
        safe = replaceGroup(AUTH, safe, "[REDACTED:TOKEN]");
        safe = replaceGroup(AUTHORIZATION, safe, "[REDACTED:TOKEN]");
        safe = BEARER.matcher(safe).replaceAll("[REDACTED:TOKEN]");
        safe = JWT.matcher(safe).replaceAll("[REDACTED:TOKEN]");
        safe = replaceGroup(KEY_VALUE, safe, REDACTED_TOKEN);
        safe = replaceGroup(ASSIGNMENT_SECRET, safe, REDACTED_TOKEN);
        safe = replaceTwoGroups(QUOTED_KEY_VALUE, safe, REDACTED_TOKEN);
        safe = replaceGroup(URL_USERINFO, safe, "");
        safe = replaceGroup(URL_QUERY_SECRET, safe, REDACTED_TOKEN);
        safe = replaceGroup(URL_ANY_QUERY_SECRET, safe, REDACTED_TOKEN);
        safe = EMAIL.matcher(safe).replaceAll("[REDACTED:EMAIL]");
        safe = CPF.matcher(safe).replaceAll("[REDACTED:CPF]");
        return prefix(safe, maxChars);
    }

    private String replaceGroup(Pattern pattern, String input, String replacement) {
        Matcher matcher = pattern.matcher(input);
        StringBuffer output = new StringBuffer(input.length());
        while (matcher.find()) {
            String safe = matcher.group(1) + replacement;
            matcher.appendReplacement(output, Matcher.quoteReplacement(safe));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    private String replaceTwoGroups(Pattern pattern, String input, String replacement) {
        Matcher matcher = pattern.matcher(input);
        StringBuffer output = new StringBuffer(input.length());
        while (matcher.find()) matcher.appendReplacement(output, Matcher.quoteReplacement(matcher.group(1) + replacement + matcher.group(2)));
        matcher.appendTail(output);
        return output.toString();
    }

    private String prefix(String value, int maxChars) {
        if (value.length() <= maxChars) return value;
        int end = maxChars;
        if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end);
    }
}
