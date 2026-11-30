package dev.logcontext.starter;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class IntegrationAuthentication {
    private IntegrationAuthentication() { }

    static boolean validToken(String token) {
        return token != null && token.length() >= 32 && token.length() <= 512
                && token.chars().allMatch(character -> character >= 33 && character <= 126);
    }

    static boolean authorized(String token, String authorization) {
        return validToken(token) && authorization != null && authorization.length() <= 519
                && authorization.startsWith("Bearer ")
                && MessageDigest.isEqual(digest(token), digest(authorization.substring(7)));
    }

    private static byte[] digest(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }
}
