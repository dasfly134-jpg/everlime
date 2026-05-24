package everlimetests.ru;

import android.content.Context;
import android.content.Intent;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

public abstract class BaseActivity extends AppCompatActivity {

    private static ChildEventListener callInboxListener;
    private static String callInboxUid;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.apply(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        ThemeAccentHelper.applyThemeBeforeCreate(this);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        setPresence(true);
        attachCallInboxListener();
    }

    @Override
    protected void onPause() {
        super.onPause();
        setPresence(false);
        detachCallInboxListener();
    }

    @Override
    public void startActivity(Intent intent) {
        super.startActivity(intent);
        AnimationUtils.applyOpenTransition(this);
    }

    @Override
    public void finish() {
        super.finish();
        AnimationUtils.applyCloseTransition(this);
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        AnimationUtils.applyCloseTransition(this);
    }

    /**
     * Обновляет флаг online у текущего пользователя.
     * Больше не зависит от FirebaseAuth — берём userId из SessionManager.
     */
    private void setPresence(boolean online) {
        String uid = SessionManager.getCurrentUserId(this);
        if (uid == null || uid.isEmpty()) return;

        DatabaseReference userRef = FirebaseDatabase.getInstance(Config.FIREBASE_DB_URL)
                .getReference()
                .child("users")
                .child(uid)
                .child("online");

        userRef.setValue(online);
        if (online) {
            userRef.onDisconnect().setValue(false);
        }
    }

    private void attachCallInboxListener() {
        String uid = SessionManager.getCurrentUserId(this);
        if (uid == null || uid.isEmpty()) return;
        if (callInboxListener != null && uid.equals(callInboxUid)) return;

        detachCallInboxListener();
        callInboxUid = uid;

        DatabaseReference inboxRef = FirebaseDb.getInstance().child("call_inbox").child(uid);
        callInboxListener = new ChildEventListener() {
            @Override
            public void onChildAdded(DataSnapshot snapshot, String previousChildName) {
                String callId = snapshot.getKey();
                if (callId == null || callId.isEmpty()) return;
                if (CallState.isCallUiOpen()) return;

                Intent i = new Intent(BaseActivity.this, IncomingCallActivity.class);
                i.putExtra(IncomingCallActivity.EXTRA_CALL_ID, callId);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            }

            @Override public void onChildChanged(DataSnapshot snapshot, String previousChildName) {}
            @Override public void onChildRemoved(DataSnapshot snapshot) {}
            @Override public void onChildMoved(DataSnapshot snapshot, String previousChildName) {}
            @Override public void onCancelled(DatabaseError error) {}
        };
        inboxRef.addChildEventListener(callInboxListener);
    }

    private void detachCallInboxListener() {
        if (callInboxListener == null || callInboxUid == null) return;
        try {
            FirebaseDb.getInstance().child("call_inbox").child(callInboxUid).removeEventListener(callInboxListener);
        } catch (Exception ignored) {}
        callInboxListener = null;
        callInboxUid = null;
    }
}
