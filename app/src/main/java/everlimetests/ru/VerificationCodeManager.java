package everlimetests.ru;

import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;

/**
 * Менеджер для управления кодами подтверждения
 * Хранит коды в памяти с временем жизни 5 минут
 */
public class VerificationCodeManager {
    
    private static final long CODE_EXPIRY_MS = 5 * 60 * 1000; // 5 минут
    
    private static VerificationCodeManager instance;
    private final Map<String, VerificationData> codes = new HashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    
    private VerificationCodeManager() {}
    
    public static synchronized VerificationCodeManager getInstance() {
        if (instance == null) {
            instance = new VerificationCodeManager();
        }
        return instance;
    }
    
    /**
     * Сохранить код для пользователя
     */
    public void saveCode(String userId, String code) {
        codes.put(userId, new VerificationData(code, System.currentTimeMillis() + CODE_EXPIRY_MS));
        
        // Автоматическая очистка через 5 минут
        handler.postDelayed(() -> codes.remove(userId), CODE_EXPIRY_MS);
    }
    
    /**
     * Проверить код
     * @return true если код верный
     */
    public boolean verifyCode(String userId, String code) {
        VerificationData data = codes.get(userId);
        
        if (data == null) {
            return false; // Код не найден
        }
        
        if (System.currentTimeMillis() > data.expiresAt) {
            codes.remove(userId);
            return false; // Код истёк
        }
        
        if (!data.code.equals(code)) {
            return false; // Неверный код
        }
        
        // Код верный, удаляем его
        codes.remove(userId);
        return true;
    }
    
    /**
     * Удалить код (например, после успешной проверки)
     */
    public void removeCode(String userId) {
        codes.remove(userId);
    }
    
    private static class VerificationData {
        String code;
        long expiresAt;
        
        VerificationData(String code, long expiresAt) {
            this.code = code;
            this.expiresAt = expiresAt;
        }
    }
}
