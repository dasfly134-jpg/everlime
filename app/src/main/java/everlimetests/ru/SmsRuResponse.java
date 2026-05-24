package everlimetests.ru;

/**
 * Модель ответа от SMS.ru API
 * SMS.ru возвращает простой текст или JSON
 */
public class SmsRuResponse {
    
    // Для текстового ответа
    private String rawResponse;
    
    // Для JSON ответа
    private int status_code;
    private String status;
    private String status_human;
    private String id;
    private double price;
    private double balance;
    
    // Getters
    public int getStatusCode() { 
        // Если есть rawResponse, парсим его
        if (rawResponse != null && !rawResponse.isEmpty()) {
            try {
                return Integer.parseInt(rawResponse.split("_")[0].trim());
            } catch (Exception e) {
                return -1;
            }
        }
        return status_code; 
    }
    
    public String getStatus() { return status; }
    
    public String getStatusHuman() { 
        if (rawResponse != null && rawResponse.contains("_")) {
            return rawResponse.split("_")[1].trim();
        }
        return status_human; 
    }
    
    public String getId() { return id; }
    public double getPrice() { return price; }
    public double getBalance() { return balance; }
    
    /**
     * Проверка успешности отправки
     * status_code 100 = успешно
     */
    public boolean isSuccess() {
        return getStatusCode() == 100;
    }
    
    /**
     * Установить сырой ответ (для текстового формата)
     */
    public void setRawResponse(String raw) {
        this.rawResponse = raw;
    }
}
