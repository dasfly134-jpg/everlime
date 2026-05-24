package everlimetests.ru;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Покупка Emerald через Google Play (одноразовые товары). После оплаты токен проверяется на прокси.
 * В Play Console создай товары с теми же id: {@link #PRODUCT_100} и т.д.
 */
public class EmeraldPurchaseHelper implements PurchasesUpdatedListener {

    public static final String PRODUCT_100 = "emerald_100";
    public static final String PRODUCT_500 = "emerald_500";
    public static final String PRODUCT_1000 = "emerald_1000";

    private final Activity activity;
    private final String userId;
    private final Runnable onSuccess;
    private final BillingClient billingClient;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    public EmeraldPurchaseHelper(Activity activity, String userId, Runnable onSuccess) {
        this.activity = activity;
        this.userId = userId;
        this.onSuccess = onSuccess;
        this.billingClient = BillingClient.newBuilder(activity)
                .setListener(this)
                .enablePendingPurchases()
                .build();
        billingClient.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(@NonNull BillingResult result) {
            }

            @Override
            public void onBillingServiceDisconnected() {
            }
        });
    }

    public void destroy() {
        try {
            billingClient.endConnection();
        } catch (Exception ignored) {
        }
        io.shutdown();
    }

    /** Запрос карточки товара и оплата. */
    public void purchase(@NonNull String productId) {
        List<QueryProductDetailsParams.Product> plist = new ArrayList<>();
        plist.add(QueryProductDetailsParams.Product.newBuilder()
                .setProductId(productId)
                .setProductType(BillingClient.ProductType.INAPP)
                .build());
        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(plist)
                .build();
        billingClient.queryProductDetailsAsync(params, (br, detailsList) -> {
            if (br.getResponseCode() != BillingClient.BillingResponseCode.OK || detailsList == null || detailsList.isEmpty()) {
                activity.runOnUiThread(() ->
                        android.widget.Toast.makeText(activity, R.string.emerald_purchase_verify_failed, android.widget.Toast.LENGTH_SHORT).show());
                return;
            }
            ProductDetails pd = detailsList.get(0);
            List<BillingFlowParams.ProductDetailsParams> pdp = new ArrayList<>();
            pdp.add(BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(pd)
                    .build());
            BillingFlowParams flow = BillingFlowParams.newBuilder()
                    .setProductDetailsParamsList(pdp)
                    .build();
            BillingResult launch = billingClient.launchBillingFlow(activity, flow);
            if (launch.getResponseCode() != BillingClient.BillingResponseCode.OK) {
                activity.runOnUiThread(() ->
                        android.widget.Toast.makeText(activity, R.string.emerald_purchase_verify_failed, android.widget.Toast.LENGTH_SHORT).show());
            }
        });
    }

    @Override
    public void onPurchasesUpdated(@NonNull BillingResult billingResult, @Nullable List<Purchase> purchases) {
        if (billingResult.getResponseCode() != BillingClient.BillingResponseCode.OK || purchases == null) {
            return;
        }
        for (Purchase p : purchases) {
            if (p.getPurchaseState() != Purchase.PurchaseState.PURCHASED) {
                continue;
            }
            List<String> products = p.getProducts();
            if (products == null || products.isEmpty()) {
                continue;
            }
            String productId = products.get(0);
            String token = p.getPurchaseToken();
            if (token == null || token.isEmpty()) {
                continue;
            }
            io.execute(() -> verifyOnServer(productId, token));
        }
    }

    private void verifyOnServer(String productId, String purchaseToken) {
        if (!ProxyApi.shouldUseProxy()) {
            activity.runOnUiThread(() ->
                    android.widget.Toast.makeText(activity, R.string.error_network, android.widget.Toast.LENGTH_SHORT).show());
            return;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("uid", userId);
            body.put("productId", productId);
            body.put("purchaseToken", purchaseToken);
            JSONObject res = ProxyApi.postJsonEndpoint("/emeralds/verify-play-purchase", body);
            if (res.optBoolean("ok", false)) {
                activity.runOnUiThread(() -> {
                    android.widget.Toast.makeText(activity, R.string.emerald_purchase_success, android.widget.Toast.LENGTH_SHORT).show();
                    if (onSuccess != null) {
                        onSuccess.run();
                    }
                });
            }
        } catch (Exception e) {
            activity.runOnUiThread(() ->
                    android.widget.Toast.makeText(activity, R.string.emerald_purchase_verify_failed, android.widget.Toast.LENGTH_LONG).show());
        }
    }
}
