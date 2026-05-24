package everlimetests.ru;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Converter;
import retrofit2.Retrofit;

/**
 * Конвертер для SMS.ru API
 * SMS.ru возвращает простой текст вида "100_OK" или JSON
 */
public class SmsRuConverterFactory extends Converter.Factory {
    
    public static SmsRuConverterFactory create() {
        return new SmsRuConverterFactory();
    }
    
    @Override
    public Converter<ResponseBody, ?> responseBodyConverter(
            Type type,
            Annotation[] annotations,
            Retrofit retrofit) {
        
        if (type == SmsRuResponse.class) {
            return new Converter<ResponseBody, SmsRuResponse>() {
                @Override
                public SmsRuResponse convert(ResponseBody value) throws IOException {
                    String response = value.string();
                    SmsRuResponse smsResponse = new SmsRuResponse();
                    smsResponse.setRawResponse(response);
                    return smsResponse;
                }
            };
        }
        return null;
    }
    
    @Override
    public Converter<?, RequestBody> requestBodyConverter(
            Type type,
            Annotation[] parameterAnnotations,
            Annotation[] methodAnnotations,
            Retrofit retrofit) {
        return null;
    }
}
