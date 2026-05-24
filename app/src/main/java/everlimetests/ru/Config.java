package everlimetests.ru;

/**
 * Конфигурация приложения.
 * Все URL и константы хранятся здесь для удобного управления.
 */
public class Config {
    
    public static final String FIREBASE_DB_URL = BuildConfig.FIREBASE_DB_URL;
    
    // Supabase (если используется)
    public static final String SUPABASE_URL = BuildConfig.SUPABASE_URL;
    public static final String SUPABASE_ANON_KEY = BuildConfig.SUPABASE_ANON_KEY;
    
    // Настройки приложения
    public static final int MESSAGE_LOAD_LIMIT = 100;
    public static final int VOICE_MESSAGE_MAX_DURATION_SEC = 300; // 5 минут
    
    // Префиксы для Firebase paths
    public static final String PATH_USERS = "users";
    public static final String PATH_MESSAGES = "messages";
    public static final String PATH_USER_CHATS = "userChats";
    
    // Настройки UI
    public static final int AVATAR_SIZE_DP = 48;
    public static final int MESSAGE_CORNER_RADIUS_DP = 18;
    public static final int CHAT_CORNER_RADIUS_DP = 12;
    
    private Config() {
        // Приватный конструктор для предотвращения создания экземпляров
    }
}
