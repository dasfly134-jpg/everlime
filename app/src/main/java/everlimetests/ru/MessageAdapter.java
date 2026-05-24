package everlimetests.ru;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;
import com.bumptech.glide.request.RequestOptions;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Calendar;
import java.net.URLEncoder;
import java.io.File;
import java.io.FileOutputStream;
import android.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.List;
import java.util.Locale;

public class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.ViewHolder> {

    private static final int TYPE_SENT = 1;
    private static final int TYPE_RECEIVED = 2;

    private final List<ChatActivity.MessageItem> items;
    private final String currentUserId;
    private final String chatId;
    private final OnMessageLongClickListener longClickListener;
    private final OnMentionClickListener mentionClickListener;
    private final Context context;
    private MediaPlayer mediaPlayer;

    public interface OnMessageLongClickListener {
        void onLongClick(String messageId, String messageText);
    }

    public interface OnAttachmentLongClickListener {
        void onLongClick(String messageId, String attachmentUrl, String attachmentType, String attachmentName, boolean isOwn);
    }

    public interface OnMentionClickListener {
        void onMentionClick(String nickname);
    }

    private final OnAttachmentLongClickListener attachmentLongClickListener;

    private boolean showSenderLabels;
    private String myNicknameLabel;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String playingMessageId;
    private String playingUrl;
    private ViewHolder playingHolder;
    private String playingVideoNoteId;
    private ViewHolder playingVideoHolder;
    private boolean userSeeking;
    private Runnable progressRunnable;
    private ObjectAnimator pulseAnimator;

    public MessageAdapter(List<ChatActivity.MessageItem> items,
                          String currentUserId,
                          String chatId,
                          OnMessageLongClickListener longClickListener,
                          OnAttachmentLongClickListener attachmentLongClickListener,
                          OnMentionClickListener mentionClickListener,
                          Context context,
                          boolean showSenderLabels,
                          String myNicknameLabel) {
        this.items = items;
        this.currentUserId = currentUserId;
        this.chatId = chatId;
        this.longClickListener = longClickListener;
        this.attachmentLongClickListener = attachmentLongClickListener;
        this.mentionClickListener = mentionClickListener;
        this.context = context;
        this.showSenderLabels = showSenderLabels;
        this.myNicknameLabel = myNicknameLabel != null ? myNicknameLabel : "";
    }

    public void setMyNicknameLabel(String nick) {
        this.myNicknameLabel = nick != null ? nick : "";
        notifyDataSetChanged();
    }

    public void setShowSenderLabels(boolean show) {
        this.showSenderLabels = show;
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position).senderId.equals(currentUserId) ? TYPE_SENT : TYPE_RECEIVED;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = viewType == TYPE_SENT ? R.layout.item_message_sent : R.layout.item_message_received;
        View v = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder h, int position) {
        ChatActivity.MessageItem item = items.get(position);

        boolean isVoice = item.isVoice && item.voiceUrl != null;
        boolean isVideoNote = "video_note".equals(item.attachmentType) && item.attachmentUrl != null;
        boolean isAttachment = item.attachmentType != null && item.attachmentUrl != null && !isVideoNote;
        boolean isImageAttachment = "image".equals(item.attachmentType);
        boolean isFileOrVideoAttachment = "video".equals(item.attachmentType) || "file".equals(item.attachmentType);

        if (h.replyPreview != null) {
            if (item.replyToText != null && !item.replyToText.isEmpty()) {
                h.replyPreview.setVisibility(View.VISIBLE);
                String author = item.replyToSenderName != null ? item.replyToSenderName : "";
                h.replyPreview.setText(author.isEmpty() ? item.replyToText : (author + "\n" + item.replyToText));
            } else {
                h.replyPreview.setVisibility(View.GONE);
            }
        }

        if (h.videoNoteContainer != null) {
            if (isVideoNote) {
                h.videoNoteContainer.setVisibility(View.VISIBLE);
                if (h.videoNoteDuration != null) {
                    h.videoNoteDuration.setText(formatVoiceTime(Math.max(1, item.duration) * 1000));
                }
                if (h.videoNotePlayer != null) {
                    h.videoNotePlayer.setVisibility(View.GONE);
                }
                if (h.videoNoteThumb != null) {
                    boolean playing = item.id != null && item.id.equals(playingVideoNoteId);
                    h.videoNoteThumb.setVisibility(playing ? View.GONE : View.VISIBLE);
                    Glide.with(context).load(item.attachmentUrl)
                            .centerCrop()
                            .into(h.videoNoteThumb);
                }
                if (h.btnPlayVideoNote != null) {
                    boolean playing = item.id != null && item.id.equals(playingVideoNoteId);
                    h.btnPlayVideoNote.setVisibility(playing ? View.GONE : View.VISIBLE);
                    h.btnPlayVideoNote.setOnClickListener(v -> toggleVideoNote(item, h));
                }
                if (playingVideoNoteId != null && playingVideoNoteId.equals(item.id) && h.videoNotePlayer != null) {
                    h.videoNotePlayer.setVisibility(View.VISIBLE);
                }
            } else {
                h.videoNoteContainer.setVisibility(View.GONE);
                if (h.videoNotePlayer != null && h == playingVideoHolder) {
                    h.videoNotePlayer.stopPlayback();
                }
            }
        }

        if (h.senderLabel != null) {
            if (showSenderLabels) {
                h.senderLabel.setVisibility(View.VISIBLE);
                if (item.senderId != null && item.senderId.equals(currentUserId)) {
                    String me = myNicknameLabel != null && !myNicknameLabel.isEmpty()
                            ? myNicknameLabel
                            : context.getString(R.string.you_label);
                    h.senderLabel.setText(me);
                } else {
                    String nick = item.senderNickname != null && !item.senderNickname.isEmpty()
                            ? item.senderNickname
                            : (item.senderId != null ? item.senderId : "");
                    h.senderLabel.setText(nick);
                }
            } else {
                h.senderLabel.setVisibility(View.GONE);
            }
        }

        if (h.text != null) {
            boolean showText = !isVoice && !isAttachment && !isVideoNote;
            h.text.setVisibility(showText ? View.VISIBLE : View.GONE);
            if (showText) {
                bindTextWithMentions(h.text, item.text);
            }
        }
        if (h.attachmentImage != null) {
            if (isImageAttachment) {
                h.attachmentImage.setVisibility(View.VISIBLE);
                Glide.with(context).load(item.attachmentUrl)
                        .apply(RequestOptions.bitmapTransform(new RoundedCorners((int) (8 * context.getResources().getDisplayMetrics().density))))
                        .into(h.attachmentImage);
                final boolean isOwn = item.senderId.equals(currentUserId);
                h.attachmentImage.setOnClickListener(v -> {
                    Intent intent = new Intent(context, MediaViewerActivity.class);
                    intent.putExtra(MediaViewerActivity.EXTRA_MEDIA_URL, item.attachmentUrl);
                    intent.putExtra(MediaViewerActivity.EXTRA_MEDIA_TYPE, "image");
                    intent.putExtra(MediaViewerActivity.EXTRA_FILE_NAME, item.attachmentName);
                    intent.putExtra(MediaViewerActivity.EXTRA_IS_OWN, isOwn);
                    intent.putExtra(MediaViewerActivity.EXTRA_CHAT_ID, chatId);
                    intent.putExtra(MediaViewerActivity.EXTRA_MESSAGE_ID, item.id);
                    context.startActivity(intent);
                });
                h.attachmentImage.setOnLongClickListener(v -> {
                    if (attachmentLongClickListener != null) {
                        attachmentLongClickListener.onLongClick(item.id, item.attachmentUrl, item.attachmentType, item.attachmentName, isOwn);
                        return true;
                    }
                    return false;
                });
            } else {
                h.attachmentImage.setVisibility(View.GONE);
                h.attachmentImage.setOnClickListener(null);
                h.attachmentImage.setOnLongClickListener(null);
            }
        }
        if (h.attachmentFile != null) {
            if (isFileOrVideoAttachment) {
                h.attachmentFile.setVisibility(View.VISIBLE);
                if (h.attachmentFileName != null) {
                    String name = item.attachmentName != null && !item.attachmentName.isEmpty() ? item.attachmentName : item.text;
                    h.attachmentFileName.setText(name != null ? name : "");
                }
                final String url = item.attachmentUrl;
                final boolean isOwn = item.senderId.equals(currentUserId);
                h.attachmentFile.setOnClickListener(v -> {
                    if (url == null) return;
                    Intent intent = new Intent(context, MediaViewerActivity.class);
                    intent.putExtra(MediaViewerActivity.EXTRA_MEDIA_URL, url);
                    intent.putExtra(MediaViewerActivity.EXTRA_MEDIA_TYPE, item.attachmentType);
                    intent.putExtra(MediaViewerActivity.EXTRA_FILE_NAME, item.attachmentName != null ? item.attachmentName : item.text);
                    intent.putExtra(MediaViewerActivity.EXTRA_IS_OWN, isOwn);
                    intent.putExtra(MediaViewerActivity.EXTRA_CHAT_ID, chatId);
                    intent.putExtra(MediaViewerActivity.EXTRA_MESSAGE_ID, item.id);
                    context.startActivity(intent);
                });
                h.attachmentFile.setOnLongClickListener(v -> {
                    if (attachmentLongClickListener != null) {
                        attachmentLongClickListener.onLongClick(item.id, item.attachmentUrl, item.attachmentType, item.attachmentName, isOwn);
                        return true;
                    }
                    return false;
                });
            } else {
                h.attachmentFile.setVisibility(View.GONE);
                h.attachmentFile.setOnClickListener(null);
                h.attachmentFile.setOnLongClickListener(null);
            }
        }
        if (h.voiceContainer != null) {
            h.voiceContainer.setVisibility(isVoice ? View.VISIBLE : View.GONE);
            if (isVoice && h.btnPlayVoice != null && h.voiceSeek != null && h.voiceDuration != null) {
                int totalMs = Math.max(1, item.duration * 1000);
                boolean isThisPlaying = item.id != null && item.id.equals(playingMessageId) && mediaPlayer != null;

                // начальное время 0/total
                h.voiceSeek.setMax(totalMs);
                h.voiceSeek.setProgress(0);
                h.voiceDuration.setText(formatVoiceTime(0) + " / " + formatVoiceTime(totalMs));

                if (isThisPlaying) {
                    playingHolder = h;
                    int dur = mediaPlayer.getDuration() > 0 ? mediaPlayer.getDuration() : totalMs;
                    int pos = mediaPlayer.getCurrentPosition();
                    h.voiceSeek.setMax(dur);
                    h.voiceSeek.setProgress(pos);
                    h.voiceDuration.setText(formatVoiceTime(pos) + " / " + formatVoiceTime(dur));
                    h.btnPlayVoice.setImageResource(mediaPlayer.isPlaying()
                            ? R.drawable.ic_pause_voice_round
                            : R.drawable.ic_play_voice_round);
                    if (mediaPlayer.isPlaying()) startVoiceProgressUpdates();
                    else stopVoiceProgressUpdates();
                    startPulseAnimation(h.btnPlayVoice);
                } else {
                    h.btnPlayVoice.setImageResource(R.drawable.ic_play_voice_round);
                    stopPulseAnimation(h.btnPlayVoice);
                }

                final int fallbackTotal = totalMs;
                h.btnPlayVoice.setOnClickListener(v -> toggleVoice(item.id, item.voiceUrl, h, fallbackTotal));

                h.voiceSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onStartTrackingTouch(SeekBar seekBar) {
                        userSeeking = true;
                    }

                    @Override
                    public void onStopTrackingTouch(SeekBar seekBar) {
                        userSeeking = false;
                        if (mediaPlayer != null && item.id != null && item.id.equals(playingMessageId)) {
                            mediaPlayer.seekTo(seekBar.getProgress());
                            // Сразу обновляем время после перемотки
                            h.voiceDuration.setText(formatVoiceTime(seekBar.getProgress()) + " / " + formatVoiceTime(mediaPlayer.getDuration()));
                        }
                    }

                    @Override
                    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                        // Обновляем время в реальном времени при перетаскивании
                        if (fromUser && mediaPlayer != null && item.id != null && item.id.equals(playingMessageId)) {
                            h.voiceDuration.setText(formatVoiceTime(progress) + " / " + formatVoiceTime(mediaPlayer.getDuration()));
                        }
                    }
                });
            }
        }

        if (h.time != null) {
            h.time.setText(formatTime(item.timestamp));
        }

        if (h.editedIcon != null) {
            h.editedIcon.setVisibility((item.isEdited && !isVoice) ? View.VISIBLE : View.GONE);
        }

        // Статус доставки/прочтения только для личных чатов
        if (h.statusContainer != null && h.statusTick1 != null && h.statusTick2 != null) {
            if (item.senderId.equals(currentUserId) && !showSenderLabels) {
                h.statusContainer.setVisibility(View.VISIBLE);
                h.statusTick1.setVisibility(View.VISIBLE);
                
                if (item.readByOther) {
                    // Две зелёные галочки — прочитано
                    h.statusTick2.setVisibility(View.VISIBLE);
                    h.statusTick1.setColorFilter(context.getResources().getColor(R.color.lime_primary));
                    h.statusTick2.setColorFilter(context.getResources().getColor(R.color.lime_primary));
                } else {
                    // Одна серая галочка — доставлено, но не прочитано
                    h.statusTick2.setVisibility(View.GONE);
                    h.statusTick1.setColorFilter(context.getResources().getColor(R.color.message_text_secondary));
                }
            } else {
                h.statusContainer.setVisibility(View.GONE);
            }
        }

        if (item.senderId.equals(currentUserId)) {
            h.itemView.setOnLongClickListener(v -> {
                if (isImageAttachment || isFileOrVideoAttachment) {
                    if (attachmentLongClickListener != null) {
                        attachmentLongClickListener.onLongClick(item.id, item.attachmentUrl, item.attachmentType, item.attachmentName, true);
                    }
                    return true;
                }
                if (!isVoice && longClickListener != null) {
                    longClickListener.onLongClick(item.id, item.text);
                }
                return true;
            });
        } else {
            h.itemView.setOnLongClickListener(v -> {
                if ((isImageAttachment || isFileOrVideoAttachment) && attachmentLongClickListener != null) {
                    attachmentLongClickListener.onLongClick(item.id, item.attachmentUrl, item.attachmentType, item.attachmentName, false);
                    return true;
                }
                return false;
            });
        }
        
        // Анимация появления нового сообщения
        if (item.isNew) {
            h.itemView.setAlpha(0f);
            h.itemView.setTranslationY(20f);
            h.itemView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(300)
                    .setInterpolator(new AccelerateDecelerateInterpolator())
                    .start();
            item.isNew = false; // Сбрасываем флаг после анимации
        }
    }

    private void bindTextWithMentions(TextView textView, String text) {
        if (text == null || text.isEmpty()) {
            textView.setText("");
            textView.setMovementMethod(null);
            return;
        }

        SpannableString spannable = new SpannableString(text);
        
        // Сначала добавляем поддержку ссылок (web, email)
        Linkify.addLinks(spannable, Linkify.WEB_URLS | Linkify.EMAIL_ADDRESSES);
        
        // Затем добавляем упоминания
        Pattern pattern = Pattern.compile("@[a-zA-Z0-9_]{4,}");
        Matcher matcher = pattern.matcher(text);

        int color = context.getResources().getColor(R.color.lime_primary);
        boolean hasClickable = false;

        while (matcher.find()) {
            hasClickable = true;
            int start = matcher.start();
            int end = matcher.end();
            final String nickname = text.substring(start + 1, end).toLowerCase();

            spannable.setSpan(new ForegroundColorSpan(color), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            spannable.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    if (mentionClickListener != null) {
                        mentionClickListener.onMentionClick(nickname);
                    }
                }

                @Override
                public void updateDrawState(@NonNull TextPaint ds) {
                    super.updateDrawState(ds);
                    ds.setUnderlineText(false);
                    ds.setColor(color);
                }
            }, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        // Проверяем, есть ли URL spans
        URLSpan[] urlSpans = spannable.getSpans(0, spannable.length(), URLSpan.class);
        if (urlSpans.length > 0) hasClickable = true;

        textView.setText(spannable);
        if (hasClickable) {
            textView.setMovementMethod(LinkMovementMethod.getInstance());
            textView.setHighlightColor(Color.TRANSPARENT);
            textView.setLinksClickable(true);
        } else {
            textView.setMovementMethod(null);
        }
    }

    private void toggleVoice(String messageId, String url, ViewHolder holder, int fallbackTotalMs) {
        if (url == null || messageId == null) return;
        String playableUrl = buildPlayableMediaUrl(url);
        String localFilePath = null;
        if (url.startsWith("base64:")) {
            localFilePath = materializeBase64Voice(url.substring("base64:".length()), messageId);
            if (localFilePath == null) return;
        }

        if (messageId.equals(playingMessageId) && mediaPlayer != null) {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
                holder.btnPlayVoice.setImageResource(R.drawable.ic_play_voice_round);
                stopVoiceProgressUpdates();
                stopPulseAnimation(holder.btnPlayVoice);
            } else {
                mediaPlayer.start();
                holder.btnPlayVoice.setImageResource(R.drawable.ic_pause_voice_round);
                startVoiceProgressUpdates();
                startPulseAnimation(holder.btnPlayVoice);
            }
            return;
        }

        stopVoicePlayback();

        playingMessageId = messageId;
        playingUrl = url;
        playingHolder = holder;

        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(localFilePath != null ? localFilePath : playableUrl);
            mediaPlayer.prepareAsync();
            holder.btnPlayVoice.setImageResource(R.drawable.ic_pause_voice_round);
            startPulseAnimation(holder.btnPlayVoice);

            mediaPlayer.setOnPreparedListener(mp -> {
                int dur = mp.getDuration() > 0 ? mp.getDuration() : fallbackTotalMs;
                holder.voiceSeek.setMax(dur);
                mp.start();
                startVoiceProgressUpdates();
            });

            mediaPlayer.setOnCompletionListener(mp -> {
                stopVoicePlayback();
                notifyDataSetChanged();
            });
        } catch (Exception e) {
            stopVoicePlayback();
        }
    }

    private String materializeBase64Voice(String base64, String messageId) {
        try {
            byte[] data = Base64.decode(base64, Base64.DEFAULT);
            File out = new File(context.getCacheDir(), "voice_inline_" + messageId + ".m4a");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(data);
            }
            return out.getAbsolutePath();
        } catch (Exception ignored) {
            return null;
        }
    }

    private String buildPlayableMediaUrl(String url) {
        if (!ProxyApi.shouldUseProxy() || url == null || url.isEmpty()) return url;
        try {
            String base = ProxyApi.getBaseUrl();
            if (base == null || base.isEmpty()) return url;
            String secret = BuildConfig.PROXY_API_SECRET;
            String secPart = (secret != null && !secret.isEmpty())
                    ? "&secret=" + URLEncoder.encode(secret, "UTF-8")
                    : "";
            return base + "/media?url=" + URLEncoder.encode(url, "UTF-8") + secPart;
        } catch (Exception ignored) {
            return url;
        }
    }

    private void stopVoicePlayback() {
        stopVoiceProgressUpdates();
        stopPulseAnimation(playingHolder != null ? playingHolder.btnPlayVoice : null);
        playingMessageId = null;
        playingUrl = null;
        playingHolder = null;
        if (mediaPlayer != null) {
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    private void startVoiceProgressUpdates() {
        stopVoiceProgressUpdates();
        progressRunnable = () -> {
            if (mediaPlayer == null || playingHolder == null) return;
            if (!userSeeking) {
                int pos = mediaPlayer.getCurrentPosition();
                int dur = mediaPlayer.getDuration() > 0 ? mediaPlayer.getDuration() : 1;
                playingHolder.voiceSeek.setMax(dur);
                playingHolder.voiceSeek.setProgress(pos, true); // Анимированное обновление
                playingHolder.voiceDuration.setText(formatVoiceTime(pos) + " / " + formatVoiceTime(dur));
            }
            handler.postDelayed(progressRunnable, 100); // Более частое обновление для плавности
        };
        handler.post(progressRunnable);
    }

    private void stopVoiceProgressUpdates() {
        if (progressRunnable != null) handler.removeCallbacks(progressRunnable);
        progressRunnable = null;
    }

    private void startPulseAnimation(View view) {
        if (view == null) return;
        stopPulseAnimation(view);
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(view,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.06f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.06f));
        pulseAnimator.setDuration(800);
        pulseAnimator.setRepeatCount(ObjectAnimator.INFINITE);
        pulseAnimator.setRepeatMode(ObjectAnimator.REVERSE);
        pulseAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        pulseAnimator.start();
    }

    private void stopPulseAnimation(View view) {
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            pulseAnimator = null;
        }
        if (view != null) {
            view.setScaleX(1f);
            view.setScaleY(1f);
        }
    }

    private String formatVoiceTime(int ms) {
        int totalSec = Math.max(0, ms / 1000);
        int m = totalSec / 60;
        int s = totalSec % 60;
        return String.format(Locale.getDefault(), "%d:%02d", m, s);
    }

    private void toggleVideoNote(ChatActivity.MessageItem item, ViewHolder h) {
        if (item.id != null && item.id.equals(playingVideoNoteId)) {
            stopVideoNotePlayback();
            return;
        }
        stopVideoNotePlayback();
        stopVoicePlayback();
        playingVideoNoteId = item.id;
        playingVideoHolder = h;
        if (h.videoNotePlayer == null || item.attachmentUrl == null) return;
        h.btnPlayVideoNote.setVisibility(View.GONE);
        if (h.videoNoteThumb != null) h.videoNoteThumb.setVisibility(View.GONE);
        h.videoNotePlayer.setVisibility(View.VISIBLE);
        Uri uri = item.attachmentUrl.startsWith("/")
                ? Uri.fromFile(new java.io.File(item.attachmentUrl))
                : Uri.parse(item.attachmentUrl);
        h.videoNotePlayer.setVideoURI(uri);
        h.videoNotePlayer.setOnPreparedListener(mp -> {
            mp.setLooping(false);
            h.videoNotePlayer.start();
        });
        h.videoNotePlayer.setOnCompletionListener(mp -> stopVideoNotePlayback());
    }

    private void stopVideoNotePlayback() {
        if (playingVideoHolder != null && playingVideoHolder.videoNotePlayer != null) {
            playingVideoHolder.videoNotePlayer.stopPlayback();
            playingVideoHolder.videoNotePlayer.setVisibility(View.GONE);
            if (playingVideoHolder.videoNoteThumb != null) {
                playingVideoHolder.videoNoteThumb.setVisibility(View.VISIBLE);
            }
            if (playingVideoHolder.btnPlayVideoNote != null) {
                playingVideoHolder.btnPlayVideoNote.setVisibility(View.VISIBLE);
            }
        }
        playingVideoNoteId = null;
        playingVideoHolder = null;
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        super.onViewRecycled(holder);
        if (holder == playingHolder) stopVoicePlayback();
        if (holder == playingVideoHolder) stopVideoNotePlayback();
    }

    @Override
    public int getItemCount() { return items.size(); }

    private String formatTime(long timestamp) {
        if (timestamp <= 0) return "";
        Calendar cal = Calendar.getInstance(Locale.getDefault());
        cal.setTimeInMillis(timestamp);
        return DateFormat.format("HH:mm", cal).toString();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView text;
        TextView senderLabel;
        TextView replyPreview;
        View videoNoteContainer;
        ImageView videoNoteThumb;
        VideoView videoNotePlayer;
        ImageButton btnPlayVideoNote;
        TextView videoNoteDuration;
        ImageView attachmentImage;
        LinearLayout attachmentFile;
        TextView attachmentFileName;
        LinearLayout voiceContainer;
        ImageButton btnPlayVoice;
        SeekBar voiceSeek;
        TextView voiceDuration;
        ImageView editedIcon;
        TextView time;
        View statusContainer;
        ImageView statusTick1;
        ImageView statusTick2;

        ViewHolder(View v) {
            super(v);
            senderLabel = v.findViewById(R.id.msg_sender);
            replyPreview = v.findViewById(R.id.msg_reply_preview);
            text = v.findViewById(R.id.msg_text);
            videoNoteContainer = v.findViewById(R.id.video_note_container);
            videoNoteThumb = v.findViewById(R.id.video_note_thumb);
            videoNotePlayer = v.findViewById(R.id.video_note_player);
            btnPlayVideoNote = v.findViewById(R.id.btn_play_video_note);
            videoNoteDuration = v.findViewById(R.id.video_note_duration);
            attachmentImage = v.findViewById(R.id.msg_attachment_image);
            attachmentFile = v.findViewById(R.id.msg_attachment_file);
            attachmentFileName = v.findViewById(R.id.msg_attachment_file_name);
            voiceContainer = v.findViewById(R.id.voice_container);
            btnPlayVoice = v.findViewById(R.id.btn_play_voice);
            voiceSeek = v.findViewById(R.id.voice_seek);
            voiceDuration = v.findViewById(R.id.voice_duration);
            editedIcon = v.findViewById(R.id.edited_icon);
            time = v.findViewById(R.id.msg_time);
            statusContainer = v.findViewById(R.id.status_container);
            statusTick1 = v.findViewById(R.id.status_tick_1);
            statusTick2 = v.findViewById(R.id.status_tick_2);
        }
    }
}
