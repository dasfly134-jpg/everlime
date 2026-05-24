package everlimetests.ru;

import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Клиент для Resend API
 */
public class ResendClient {
    
    private static final String BASE_URL = "https://api.resend.com/";
    private static Retrofit retrofit;
    
    /**
     * Получение API интерфейса
     */
    public static ResendApi getApi() {
        if (retrofit == null) {
            retrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .addConverterFactory(GsonConverterFactory.create())
                .build();
        }
        return retrofit.create(ResendApi.class);
    }
}
