package everlimetests.ru;

import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.database.DatabaseReference;

import java.util.List;

public class UserAdapter extends RecyclerView.Adapter<UserAdapter.ViewHolder> {

    private final List<SearchUsersActivity.UserItem> items;
    private final String currentUserId;
    private final DatabaseReference usersRef;
    private final OnUserClick listener;

    public interface OnUserClick {
        void onClick(SearchUsersActivity.UserItem user);
        void onProfileClick(SearchUsersActivity.UserItem user);
    }

    public UserAdapter(List<SearchUsersActivity.UserItem> items, String currentUserId, DatabaseReference usersRef, OnUserClick listener) {
        this.items = items;
        this.currentUserId = currentUserId;
        this.usersRef = usersRef;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_user, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder h, int position) {
        SearchUsersActivity.UserItem u = items.get(position);
        h.username.setText(u.username);
        NicknameColorUi.apply(h.username, null);
        if (u.nickname != null && !u.nickname.isEmpty()) {
            h.nickname.setVisibility(View.VISIBLE);
            h.nickname.setText(u.nickname);
            NicknameColorUi.apply(h.nickname, u.nicknameColorHex);
            NicknameColorUi.apply(h.username, null);
        } else {
            h.nickname.setVisibility(View.GONE);
            NicknameColorUi.apply(h.username, u.nicknameColorHex);
        }
        AvatarHelper.loadAvatar(h.avatar, usersRef, u.uid);
        h.btnMessage.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
            }
            listener.onClick(u);
        });
        h.avatar.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            listener.onProfileClick(u);
        });
        h.username.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            listener.onProfileClick(u);
        });
        h.itemView.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            listener.onClick(u);
        });
    }

    @Override
    public int getItemCount() { return items.size(); }

    static class ViewHolder extends RecyclerView.ViewHolder {
        ImageView avatar;
        TextView username, nickname;
        Button btnMessage;

        ViewHolder(View v) {
            super(v);
            avatar = v.findViewById(R.id.user_avatar);
            username = v.findViewById(R.id.user_username);
            nickname = v.findViewById(R.id.user_nickname);
            btnMessage = v.findViewById(R.id.btn_message);
        }
    }
}
