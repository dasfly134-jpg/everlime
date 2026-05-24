package everlimetests.ru;

import retrofit2.Retrofit;

/**
 * Клиент для SMS.ru API
 */
public class SmsRuClient {
    
    private static final String BASE_URL = "https://sms.ru/";
    private static Retrofit retrofit;
    
    /**
     * Получение API интерфейса
     */
    public static SmsRuApi getApi() {
        if (retrofit == null) {
            retrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .addConverterFactory(SmsRuConverterFactory.create())
                .build();
        }
        return retrofit.create(SmsRuApi.class);
    }
}
