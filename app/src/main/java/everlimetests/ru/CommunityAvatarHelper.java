package everlimetests.ru;

import android.content.Context;
import android.net.Uri;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Аватар группы/канала (фото или буква как в Telegram).
 */
public final class CommunityAvatarHelper {

    private CommunityAvatarHelper() {}

    public static void bind(ImageView photo, TextView letterFallback, String avatarUrl,
                            String title, String wallpaperColor, boolean isChannel) {
        if (photo == null) return;
        Context ctx = photo.getContext();
        String letter = (title != null && !title.isEmpty())
                ? title.substring(0, 1).toUpperCase()
                : "?";

        if (avatarUrl != null && !avatarUrl.isEmpty()) {
            if (letterFallback != null) letterFallback.setVisibility(View.GONE);
            photo.setVisibility(View.VISIBLE);
            String loadUrl = proxyMediaUrl(avatarUrl);
            Glide.with(ctx)
                    .load(loadUrl)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .transform(new CircleCrop())
                    .placeholder(R.drawable.bg_community_avatar)
                    .error(R.drawable.bg_community_avatar)
                    .into(photo);
            return;
        }

        photo.setImageDrawable(null);
        if (letterFallback != null) {
            letterFallback.setVisibility(View.VISIBLE);
            letterFallback.setText(letter);
            ChatWallpaperHelper.apply(letterFallback, wallpaperColor);
        } else {
            photo.setVisibility(View.VISIBLE);
            if (isChannel) {
                photo.setImageResource(R.drawable.ic_channel);
                photo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                photo.setPadding(24, 24, 24, 24);
            } else {
                photo.setImageResource(R.drawable.ic_group_bubble);
                photo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                photo.setPadding(20, 20, 20, 20);
                ChatWallpaperHelper.apply(photo, wallpaperColor);
            }
        }
    }

    public static String proxyMediaUrl(String url) {
        if (!ProxyApi.shouldUseProxy() || url == null || url.isEmpty()) return url;
        try {
            String base = ProxyApi.getBaseUrl();
            if (base == null || base.isEmpty()) return url;
            String secret = BuildConfig.PROXY_API_SECRET;
            String sec = (secret != null && !secret.isEmpty())
                    ? "&secret=" + java.net.URLEncoder.encode(secret, "UTF-8")
                    : "";
            return base + "/media?url=" + java.net.URLEncoder.encode(url, "UTF-8") + sec;
        } catch (Exception e) {
            return url;
        }
    }

    public static File copyUriToCache(Context context, Uri uri) throws Exception {
        File out = new File(context.getCacheDir(), "community_avatar_" + System.currentTimeMillis() + ".jpg");
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(out)) {
            if (in == null) throw new IllegalStateException("cannot open uri");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
        }
        return out;
    }

    public static void uploadAndSave(String chatId, File file, Runnable onSuccess, Runnable onError) {
        SupabaseStorageHelper.uploadAttachment(file, chatId, "jpg",
                url -> CommunityDbHelper.setChatField(chatId, "avatarUrl", url,
                        () -> {
                            ConversationHelper.broadcastUserChatField(chatId, null, "avatarUrl", url);
                            if (onSuccess != null) onSuccess.run();
                        },
                        onError),
                err -> {
                    if (onError != null) onError.run();
                });
    }

    public static void removeAvatar(String chatId, Runnable onSuccess, Runnable onError) {
        CommunityDbHelper.setChatField(chatId, "avatarUrl", null, () -> {
            ConversationHelper.broadcastUserChatField(chatId, null, "avatarUrl", "");
            if (onSuccess != null) onSuccess.run();
        }, onError);
    }
}
