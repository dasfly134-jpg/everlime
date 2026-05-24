package everlimetests.ru;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;
import java.util.Map;

/**
 * API интерфейс для SMS.ru
 * Документация: https://sms.ru/api/
 */
public interface SmsRuApi {
    
    /**
     * Отправка SMS
     * @param apiId API ключ
     * @param to Номер телефона (в формате 79991234567)
     * @param msg Текст сообщения
     * @param from Имя отправителя (если есть)
     * @param test 1 - тестовый режим, 0 - обычная отправка
     * @return Call с результатом
     */
    @GET("sms/send")
    Call<SmsRuResponse> sendSms(
        @Query("api_id") String apiId,
        @Query("to") String to,
        @Query("msg") String msg,
        @Query("from") String from,
        @Query("test") int test
    );
    
    /**
     * Отправка SMS (альтернативный метод с auth_token)
     */
    @GET("sms/send")
    Call<SmsRuResponse> sendSmsWithToken(
        @Query("auth_token") String token,
        @Query("to") String to,
        @Query("msg") String msg,
        @Query("from") String from,
        @Query("test") int test
    );
    
    /**
     * Проверка статуса SMS
     */
    @GET("sms/status")
    Call<SmsRuResponse> getSmsStatus(
        @Query("api_id") String apiId,
        @Query("id") String smsId
    );
}
