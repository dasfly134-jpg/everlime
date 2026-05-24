package everlimetests.ru;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.Header;
import retrofit2.http.POST;
import java.util.Map;

/**
 * API интерфейс для Resend Email Service
 */
public interface ResendApi {
    
    /**
     * Отправка email через Resend
     * @param authorization Bearer токен (API ключ)
     * @param body Тело запроса с параметрами email
     * @return Call с результатом
     */
    @POST("emails")
    Call<ResendResponse> sendEmail(
        @Header("Authorization") String authorization,
        @Body ResendRequest body
    );
}
