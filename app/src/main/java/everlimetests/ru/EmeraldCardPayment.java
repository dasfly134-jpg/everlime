package everlimetests.ru;

import android.app.Activity;
import android.net.Uri;
import android.widget.Toast;

import androidx.browser.customtabs.CustomTabsIntent;

import org.json.JSONObject;

/**
 * Оплата Emerald для РФ через ЮKassa: редирект на страницу оплаты (карта, СБП и т.д.).
 * На сервере: YUKASSA_SHOP_ID, YUKASSA_SECRET_KEY, PUBLIC_BASE_URL и вебхук на /emeralds/yookassa/webhook.
 */
public final class EmeraldCardPayment {

    private EmeraldCardPayment() {}

    public static void openYooKassaCheckout(Activity activity, String uid, String productId) {
        new Thread(() -> {
            try {
                JSONObject b = new JSONObject();
                b.put("uid", uid);
                b.put("productId", productId);
                JSONObject res = ProxyApi.postJsonEndpoint("/emeralds/yookassa/create-payment", b);
                String url = res.optString("url", null);
                if (url == null || url.isEmpty()) {
                    throw new IllegalStateException("no url");
                }
                String finalUrl = url;
                activity.runOnUiThread(() -> {
                    CustomTabsIntent tabs = new CustomTabsIntent.Builder().build();
                    tabs.launchUrl(activity, Uri.parse(finalUrl));
                });
            } catch (Exception e) {
                activity.runOnUiThread(() ->
                        Toast.makeText(activity, R.string.emerald_card_pay_error, Toast.LENGTH_LONG).show());
            }
        }).start();
    }
}
