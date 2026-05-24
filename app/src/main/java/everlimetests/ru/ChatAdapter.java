package everlimetests.ru;

import android.content.Context;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.database.DatabaseReference;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.ViewHolder> {

    private final List<MainActivity.ChatItem> items;
    private final String currentUserId;
    private final DatabaseReference usersRef;
    private final OnChatClick listener;
    private final SimpleDateFormat timeFormat;

    public interface OnChatClick {
        void onClick(MainActivity.ChatItem chat);
        void onLongClick(MainActivity.ChatItem chat);
    }

    public ChatAdapter(List<MainActivity.ChatItem> items, String currentUserId, DatabaseReference usersRef, OnChatClick listener) {
        this.items = items;
        this.currentUserId = currentUserId;
        this.usersRef = usersRef;
        this.listener = listener;
        this.timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_chat, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder h, int position) {
        MainActivity.ChatItem c = items.get(position);
        Context ctx = h.itemView.getContext();
        
        boolean community = ConversationHelper.isCommunity(c.chatType);
        String displayName = community
                ? (c.displayTitle != null && !c.displayTitle.isEmpty() ? c.displayTitle : c.otherUsername)
                : (c.otherUserDeleted ? ctx.getString(R.string.deleted_account) : c.otherUsername);
        h.name.setText(displayName);
        if (!community) {
            NicknameColorUi.apply(h.name, c.otherNicknameColorHex);
        } else {
            h.name.setTextColor(ctx.getColor(R.color.chat_name_text));
        }
        h.lastMsg.setText(c.lastMessage != null ? c.lastMessage : "");
        
        // Отображаем время последнего сообщения
        if (c.lastTime > 0) {
            h.time.setText(timeFormat.format(new Date(c.lastTime)));
        } else {
            h.time.setText("");
        }
        
        // Показываем индикатор закреплённого чата
        if (h.pinIndicator != null) {
            h.pinIndicator.setVisibility(c.pinned ? View.VISIBLE : View.GONE);
        }

        if (h.unreadBadge != null) {
            if (c.unreadCount > 0) {
                h.unreadBadge.setVisibility(View.VISIBLE);
                h.unreadBadge.setText(String.valueOf(c.unreadCount));
            } else {
                h.unreadBadge.setVisibility(View.GONE);
            }
        }
        
        h.itemView.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            listener.onClick(c);
        });
        h.itemView.setOnLongClickListener(v -> { 
            AnimationUtils.animateClickPress(v);
            // Вибрация при долгом нажатии
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            }
            listener.onLongClick(c); 
            return true; 
        });
        if (community) {
            h.avatar.setPadding(0, 0, 0, 0);
            h.avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            CommunityAvatarHelper.bind(h.avatar, null, c.communityAvatarUrl, displayName, null,
                    ConversationHelper.TYPE_CHANNEL.equals(c.chatType));
        } else if (c.otherUserId != null) {
            h.avatar.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            h.avatar.setBackgroundResource(R.drawable.avatar_placeholder);
            AvatarHelper.loadAvatar(h.avatar, usersRef, c.otherUserId);
        }
    }

    @Override
    public int getItemCount() { return items.size(); }

    static class ViewHolder extends RecyclerView.ViewHolder {
        ImageView avatar, pinIndicator;
        TextView name, lastMsg, time, unreadBadge;

        ViewHolder(View v) {
            super(v);
            avatar = v.findViewById(R.id.chat_avatar);
            name = v.findViewById(R.id.chat_name);
            lastMsg = v.findViewById(R.id.chat_last_msg);
            time = v.findViewById(R.id.chat_time);
            pinIndicator = v.findViewById(R.id.pin_indicator);
            unreadBadge = v.findViewById(R.id.unread_badge);
        }
    }
}
