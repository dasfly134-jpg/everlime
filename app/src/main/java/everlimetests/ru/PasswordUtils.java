package everlimetests.ru;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Утилита для безопасного хранения паролей.
 * Для простоты используется SHA‑256 + глобальная "соль".
 * В реальном проде лучше использовать PBKDF2/bcrypt/scrypt/Argon2 на бэкенде.
 */
public class PasswordUtils {

    // Глобальная "соль" для хеша пароля
    private static final String SALT = "everlime_static_salt_v1";

    /**
     * Возвращает SHA‑256 хеш от (SALT + password) в hex‑виде.
     */
    public static String hashPassword(String password) {
        if (password == null) return null;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((SALT + password).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            // Должно быть доступно на всех устройствах; если нет — пробрасываем как RuntimeException.
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    /**
     * Проверяет, соответствует ли введённый пароль сохранённому хешу.
     */
    public static boolean verifyPassword(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null || storedHash.isEmpty()) {
            return false;
        }
        String calculated = hashPassword(rawPassword);
        return storedHash.equals(calculated);
    }
}

