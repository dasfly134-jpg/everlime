package everlimetests.ru;

import com.google.gson.annotations.SerializedName;

/**
 * Модель ответа от Resend API
 */
public class ResendResponse {
    
    @SerializedName("id")
    private String id;
    
    @SerializedName("from")
    private String from;
    
    @SerializedName("to")
    private String to;
    
    @SerializedName("created_at")
    private String createdAt;
    
    // Getters
    public String getId() { return id; }
    public String getFrom() { return from; }
    public String getTo() { return to; }
    public String getCreatedAt() { return createdAt; }
}
