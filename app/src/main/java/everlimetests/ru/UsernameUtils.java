package everlimetests.ru;

/**
 * Утилиты для работы с именами пользователей.
 * 
 * Логика отображения имён (как в Telegram):
 * 1. Если есть nickname (имя для отображения) — показываем его
 * 2. Иначе если есть username (уникальное имя) и он не похож на телефон — показываем username
 * 3. Иначе показываем заглушку
 */
public class UsernameUtils {

    /**
     * Проверяет, выглядит ли username как техническое имя (phone_... или номер телефона)
     */
    public static boolean usernameLooksLikePhone(String username) {
        if (username == null || username.isEmpty()) return false;
        String u = username.toLowerCase();
        return u.startsWith("phone_")
                || u.matches("^\\+?\\d[\\d\\s\\-]{5,}$")
                || u.matches("^\\d{10,15}$");
    }

    /**
     * Определяет отображаемое имя пользователя.
     * Приоритет: nickname > username (если не телефон) > заглушка
     */
    public static String getDisplayName(String nickname, String username, String fallback) {
        if (nickname != null && !nickname.isEmpty()) {
            return nickname;
        }
        if (username != null && !username.isEmpty() && !usernameLooksLikePhone(username)) {
            return username;
        }
        return fallback != null ? fallback : "Пользователь";
    }

    /**
     * Форматирует username для отображения с @
     */
    public static String formatUsername(String username) {
        if (username == null || username.isEmpty()) return "";
        return "@" + username;
    }

    /**
     * Проверяет, является ли nickname валидным (минимум 4 символа, только английские буквы и цифры)
     */
    public static boolean isValidNickname(String nickname) {
        if (nickname == null || nickname.length() < 4) return false;
        return nickname.matches("[a-zA-Z0-9_]+");
    }
}
