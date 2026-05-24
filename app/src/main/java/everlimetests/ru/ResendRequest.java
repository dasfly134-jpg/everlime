package everlimetests.ru;

import com.google.gson.annotations.SerializedName;
import java.util.List;

/**
 * Модель запроса для Resend API
 */
public class ResendRequest {
    
    @SerializedName("from")
    private String from;
    
    @SerializedName("to")
    private List<String> to;
    
    @SerializedName("subject")
    private String subject;
    
    @SerializedName("html")
    private String html;
    
    @SerializedName("text")
    private String text;
    
    public ResendRequest(String from, String to, String subject, String html, String text) {
        this.from = from;
        this.to = java.util.Collections.singletonList(to);
        this.subject = subject;
        this.html = html;
        this.text = text;
    }
    
    // Getters
    public String getFrom() { return from; }
    public List<String> getTo() { return to; }
    public String getSubject() { return subject; }
    public String getHtml() { return html; }
    public String getText() { return text; }
}
