package everlimetests.ru;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import java.util.Locale;

public class IncomingCallActivity extends BaseActivity {
    public static final String EXTRA_CALL_ID = "call_id";

    private String callId;
    private String myUid;
    private DatabaseReference callRef;
    private ValueEventListener callListener;
    private boolean inboundUiReady;
    private ObjectAnimator pulseRingAnimator;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CallState.setCallUiOpen(true);
        setContentView(R.layout.activity_incoming_call);

        callId = getIntent().getStringExtra(EXTRA_CALL_ID);
        myUid = SessionManager.getCurrentUserId(this);
        if (callId == null || callId.isEmpty() || myUid == null || myUid.isEmpty()) {
            finish();
            return;
        }

        CallSounds.playIncoming(this);

        TextView title = findViewById(R.id.incoming_title);
        TextView name = findViewById(R.id.incoming_name);
        TextView type = findViewById(R.id.incoming_type);
        TextView security = findViewById(R.id.incoming_security);
        Button accept = findViewById(R.id.btn_accept);
        Button decline = findViewById(R.id.btn_decline);
        ImageView avatar = findViewById(R.id.incoming_avatar);
        View pulseRing = findViewById(R.id.incoming_pulse_ring);

        title.setText(getString(R.string.incoming_call));
        accept.setEnabled(false);
        decline.setEnabled(false);

        if (pulseRing != null) {
            pulseRingAnimator = ObjectAnimator.ofPropertyValuesHolder(
                    pulseRing,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.12f, 1f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.12f, 1f)
            );
            pulseRingAnimator.setDuration(2200);
            pulseRingAnimator.setRepeatCount(ObjectAnimator.INFINITE);
            pulseRingAnimator.setInterpolator(new LinearInterpolator());
            pulseRingAnimator.start();
        }

        callRef = FirebaseDb.getInstance().child("calls").child(callId);
        callListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    finish();
                    return;
                }
                String status = snapshot.child("status").getValue(String.class);
                if ("ended".equals(status) || "rejected".equals(status) || "cancelled".equals(status)) {
                    finish();
                    return;
                }

                String callerId = snapshot.child("callerId").getValue(String.class);
                String callType = snapshot.child("type").getValue(String.class);

                type.setText("video".equals(callType) ? getString(R.string.video_call) : getString(R.string.voice_call));
                security.setText(getString(R.string.security_code_format, securityCodeForCall(snapshot)));

                if (callerId != null) {
                    if (avatar != null) {
                        AvatarHelper.loadAvatar(avatar, FirebaseDb.users(), callerId);
                    }
                    FirebaseDb.users().child(callerId).child("nickname").addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(DataSnapshot ds) {
                            String nick = ds.getValue(String.class);
                            name.setText(nick != null && !nick.isEmpty() ? nick : callerId);
                        }

                        @Override
                        public void onCancelled(DatabaseError error) {
                        }
                    });
                }

                accept.setEnabled(true);
                decline.setEnabled(true);

                if (!inboundUiReady) {
                    inboundUiReady = true;
                    accept.setOnClickListener(v -> {
                        Task<DataSnapshot> t = callRef.get();
                        t.addOnCompleteListener(task -> {
                            if (!task.isSuccessful()) return;
                            DataSnapshot snap = task.getResult();
                            if (snap == null || !snap.exists()) return;
                            acceptCall(snap);
                        });
                    });
                    decline.setOnClickListener(v -> declineCall());
                    ObjectAnimator pulse = AnimationUtils.startPulse(accept);
                    accept.postDelayed(() -> {
                        if (pulse != null && pulse.isRunning()) {
                            pulse.cancel();
                        }
                    }, 120_000);
                    AnimationUtils.fadeIn(accept, 320, 120);
                    AnimationUtils.fadeIn(decline, 320, 220);
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
                finish();
            }
        };
        callRef.addValueEventListener(callListener);
    }

    private void acceptCall(DataSnapshot callSnapshot) {
        if (!callSnapshot.exists()) {
            finish();
            return;
        }
        String status = callSnapshot.child("status").getValue(String.class);
        if ("ended".equals(status) || "rejected".equals(status) || "cancelled".equals(status)) {
            finish();
            return;
        }
        String callerId = callSnapshot.child("callerId").getValue(String.class);
        String callType = callSnapshot.child("type").getValue(String.class);
        if (callerId == null || callerId.isEmpty()) {
            finish();
            return;
        }

        FirebaseDb.getInstance().child("call_inbox").child(myUid).child(callId).removeValue();
        callRef.child("status").setValue("active");

        Intent i = new Intent(this, CallActivity.class);
        i.putExtra(CallActivity.EXTRA_CALL_ID, callId);
        i.putExtra(CallActivity.EXTRA_OTHER_USER_ID, callerId);
        i.putExtra(CallActivity.EXTRA_CALL_TYPE, callType != null ? callType : "voice");
        i.putExtra(CallActivity.EXTRA_IS_CALLER, false);
        startActivity(i);
        finish();
    }

    private void declineCall() {
        FirebaseDb.getInstance().child("call_inbox").child(myUid).child(callId).removeValue();
        if (callRef != null) {
            callRef.child("status").setValue("rejected");
        }
        finish();
    }

    private String securityCodeForCall(DataSnapshot callSnapshot) {
        String base = callId != null ? callId : "";
        int h = base.hashCode();
        int a = Math.abs(h % 1000);
        int b = Math.abs((h / 1000) % 1000);
        return String.format(Locale.getDefault(), "%03d-%03d", a, b);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        CallSounds.stopIncoming();
        if (pulseRingAnimator != null) {
            pulseRingAnimator.cancel();
            pulseRingAnimator = null;
        }
        if (callRef != null && callListener != null) {
            callRef.removeEventListener(callListener);
        }
        CallState.setCallUiOpen(false);
    }
}
