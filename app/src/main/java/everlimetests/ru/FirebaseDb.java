package everlimetests.ru;

import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

/**
 * Утилита для работы с Firebase Database.
 * Предоставляет централизованный доступ к базе данных.
 */
public class FirebaseDb {
    
    private static DatabaseReference mDatabase;
    
    /**
     * Получает экземпляр Firebase Database.
     * Инициализируется при первом вызове.
     */
    public static DatabaseReference getInstance() {
        if (mDatabase == null) {
            mDatabase = FirebaseDatabase.getInstance(Config.FIREBASE_DB_URL).getReference();
        }
        return mDatabase;
    }
    
    /**
     * Получает ссылку на узел пользователей.
     */
    public static DatabaseReference users() {
        return getInstance().child(Config.PATH_USERS);
    }
    
    /**
     * Получает ссылку на сообщения чата.
     */
    public static DatabaseReference messages(String chatId) {
        return getInstance().child(Config.PATH_MESSAGES).child(chatId);
    }
    
    /**
     * Получает ссылку на чаты пользователя.
     */
    public static DatabaseReference userChats(String userId) {
        return getInstance().child(Config.PATH_USER_CHATS).child(userId);
    }
    
    /**
     * Очищает ссылку на базу данных (для тестов или переподключения).
     */
    public static void reset() {
        mDatabase = null;
    }
    
    private FirebaseDb() {
        // Приватный конструктор для предотвращения создания экземпляров
    }
}
