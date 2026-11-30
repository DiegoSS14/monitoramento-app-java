package dev.logcontext.monitor.core.model;

import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;

/** Regras puras de formato compartilhadas pelo domínio e pelos adaptadores. */
public final class ApplicationValidation {
    private static final Pattern JAVA_PACKAGE = Pattern.compile(
            "[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*"
                    + "(?:\\.[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*)+");

    private ApplicationValidation() {
    }

    public static boolean isValidName(String name) {
        return name != null && !name.isBlank() && name.length() <= MonitoredApplication.MAX_NAME_LENGTH
                && name.codePoints().noneMatch(Character::isISOControl);
    }

    public static boolean isValidBasePackage(String basePackage) {
        if (basePackage == null || basePackage.length() > 255 || !JAVA_PACKAGE.matcher(basePackage).matches()) {
            return false;
        }
        for (String segment : basePackage.split("\\.")) {
            if (!SourceVersion.isIdentifier(segment) || SourceVersion.isKeyword(segment)) return false;
        }
        return true;
    }
}
