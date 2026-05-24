package everlimetests.ru;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera1Enumerator;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpReceiver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceViewRenderer;
import org.webrtc.VideoCapturer;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CallActivity extends BaseActivity {
    public static final String EXTRA_CALL_ID = "call_id";
    public static final String EXTRA_OTHER_USER_ID = "other_user_id";
    public static final String EXTRA_CALL_TYPE = "call_type"; // "voice" | "video"
    public static final String EXTRA_IS_CALLER = "is_caller";

    private static final int REQ_PERMS = 3301;

    private String callId;
    private String otherUserId;
    private String callType;
    private boolean isCaller;
    private String myUid;

    private DatabaseReference callRef;
    private ValueEventListener statusListener;
    private ValueEventListener offerListener;
    private ValueEventListener answerListener;
    private ChildEventListener remoteCandidatesListener;

    private EglBase eglBase;
    private PeerConnectionFactory factory;
    private PeerConnection peerConnection;

    private AudioTrack localAudioTrack;
    private VideoTrack localVideoTrack;
    private VideoCapturer videoCapturer;

    private SurfaceViewRenderer remoteRenderer;
    private SurfaceViewRenderer localRenderer;
    private View localPreviewContainer;
    private ImageButton btnMute;
    private ImageButton btnCameraFlip;
    private TextView nameView;
    private TextView statusView;
    private TextView securityView;
    private View progressView;

    private boolean isMuted;
    private String localSdp;
    private String remoteSdp;
    private final CallSounds callSounds = new CallSounds();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CallState.setCallUiOpen(true);

        try {
            callId = getIntent().getStringExtra(EXTRA_CALL_ID);
            otherUserId = getIntent().getStringExtra(EXTRA_OTHER_USER_ID);
            callType = getIntent().getStringExtra(EXTRA_CALL_TYPE);
            if (callType == null) callType = "voice";
            isCaller = getIntent().getBooleanExtra(EXTRA_IS_CALLER, false);
            myUid = SessionManager.getCurrentUserId(this);

            // Голос — layout без WebRTC-вью (избегаем вылетов)
            setContentView(isVideo() ? R.layout.activity_call : R.layout.activity_call_voice);

            if (callId == null || callId.isEmpty() || otherUserId == null || otherUserId.isEmpty() || myUid == null) {
                Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                finish();
                return;
            }

            if (isVideo()) {
                remoteRenderer = findViewById(R.id.remote_renderer);
                localRenderer = findViewById(R.id.local_renderer);
                localPreviewContainer = findViewById(R.id.local_preview_container);
                btnCameraFlip = findViewById(R.id.btn_camera_flip);
            }
            btnMute = findViewById(R.id.btn_mute);
            nameView = findViewById(R.id.call_name);
            statusView = findViewById(R.id.call_status);
            securityView = findViewById(R.id.call_security);
            progressView = findViewById(R.id.call_progress);

            findViewById(R.id.btn_hangup).setOnClickListener(v -> {
                AnimationUtils.animateClickPress(v);
                endCall("ended");
            });

            if (btnMute != null) {
                btnMute.setOnClickListener(v -> {
                    AnimationUtils.animateClickPress(v);
                    toggleMute();
                });
            }
            if (btnCameraFlip != null) {
                btnCameraFlip.setOnClickListener(v -> {
                    AnimationUtils.animateClickPress(v);
                    flipCamera();
                });
            }

            if (statusView != null) statusView.setText(isCaller ? getString(R.string.call_calling) : getString(R.string.call_connecting));
            if (securityView != null) securityView.setText(getString(R.string.security_code_format, "…"));

            FirebaseDb.users().child(otherUserId).child("nickname").addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(DataSnapshot snapshot) {
                    String nick = snapshot.getValue(String.class);
                    nameView.setText(nick != null && !nick.isEmpty() ? nick : otherUserId);
                }
                @Override public void onCancelled(DatabaseError error) {}
            });

            if (!hasRequiredPermissions()) {
                requestPermissionsForCall();
            } else {
                startCall();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка звонка: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private boolean isVideo() {
        return "video".equals(callType);
    }

    private boolean hasRequiredPermissions() {
        boolean mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (!isVideo()) return mic;
        boolean cam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        return mic && cam;
    }

    private void requestPermissionsForCall() {
        List<String> perms = new ArrayList<>();
        perms.add(Manifest.permission.RECORD_AUDIO);
        if (isVideo()) perms.add(Manifest.permission.CAMERA);
        ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERMS) return;
        if (hasRequiredPermissions()) {
            startCall();
        } else {
            Toast.makeText(this, R.string.record_permission_denied, Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void startCall() {
        try {
            callRef = FirebaseDb.getInstance().child("calls").child(callId);
            setupWebRtc();
            attachSignaling();

            if (isCaller) {
                createAndSendOffer();
            } else {
                if (statusView != null) statusView.setText(getString(R.string.call_ringing));
            }
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка инициализации звонка: " + e.getMessage(), Toast.LENGTH_LONG).show();
            endCall("ended");
        }
    }

    private void setupWebRtc() {
        if (!App.isWebRtcReady()) {
            try {
                PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions()
                );
            } catch (Throwable t) {
                Toast.makeText(this, "WebRTC недоступен: " + t.getMessage(), Toast.LENGTH_LONG).show();
                endCall("ended");
                return;
            }
        }

        try {
            eglBase = EglBase.create();
        } catch (Throwable t) {
            Toast.makeText(this, "Ошибка инициализации: " + t.getMessage(), Toast.LENGTH_LONG).show();
            endCall("ended");
            return;
        }

        PeerConnectionFactory.Options options = new PeerConnectionFactory.Options();
        try {
            DefaultVideoEncoderFactory encoderFactory = new DefaultVideoEncoderFactory(
                    eglBase.getEglBaseContext(), true, true
            );
            DefaultVideoDecoderFactory decoderFactory = new DefaultVideoDecoderFactory(eglBase.getEglBaseContext());
            factory = PeerConnectionFactory.builder()
                    .setOptions(options)
                    .setVideoEncoderFactory(encoderFactory)
                    .setVideoDecoderFactory(decoderFactory)
                    .createPeerConnectionFactory();
        } catch (Throwable t) {
            Toast.makeText(this, "Ошибка WebRTC: " + t.getMessage(), Toast.LENGTH_LONG).show();
            endCall("ended");
            return;
        }

        // Audio
        try {
            AudioSource audioSource = factory.createAudioSource(new MediaConstraints());
            localAudioTrack = factory.createAudioTrack("audio0", audioSource);
        } catch (Throwable t) {
            Toast.makeText(this, "Ошибка микрофона: " + t.getMessage(), Toast.LENGTH_LONG).show();
            endCall("ended");
            return;
        }

        // Video (только для видеозвонков, renderers есть только в activity_call)
        if (isVideo() && remoteRenderer != null && localRenderer != null) {
            remoteRenderer.setVisibility(View.VISIBLE);
            if (localPreviewContainer != null) localPreviewContainer.setVisibility(View.VISIBLE);
            localRenderer.setVisibility(View.VISIBLE);
            remoteRenderer.init(eglBase.getEglBaseContext(), null);
            localRenderer.init(eglBase.getEglBaseContext(), null);
            localRenderer.setZOrderMediaOverlay(true);

            VideoSource videoSource = factory.createVideoSource(false);
            videoCapturer = createVideoCapturer();
            if (videoCapturer instanceof CameraVideoCapturer) {
                ((CameraVideoCapturer) videoCapturer).initialize(
                        SurfaceTextureHelperSingleton.get(this, eglBase.getEglBaseContext()),
                        this,
                        videoSource.getCapturerObserver()
                );
            }
            if (videoCapturer != null) {
                try {
                    videoCapturer.startCapture(1280, 720, 30);
                } catch (Exception e) {
                    try {
                        videoCapturer.startCapture(640, 480, 30);
                    } catch (Exception ignored) {}
                }
            }
            localVideoTrack = factory.createVideoTrack("video0", videoSource);
            localVideoTrack.addSink(localRenderer);
        }

        // PeerConnection: STUN + Metered.ca TURN (учётные данные из gradle.properties)
        List<PeerConnection.IceServer> iceServers = new ArrayList<>();
        iceServers.add(PeerConnection.IceServer.builder("stun:stun.relay.metered.ca:80").createIceServer());
        iceServers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());

        String meteredUser = BuildConfig.METERED_TURN_USER;
        String meteredCred = BuildConfig.METERED_TURN_CREDENTIAL;
        if (meteredUser != null && !meteredUser.isEmpty() && meteredCred != null && !meteredCred.isEmpty()) {
            iceServers.add(PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80")
                    .setUsername(meteredUser).setPassword(meteredCred).createIceServer());
            iceServers.add(PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80?transport=tcp")
                    .setUsername(meteredUser).setPassword(meteredCred).createIceServer());
            iceServers.add(PeerConnection.IceServer.builder("turn:global.relay.metered.ca:443")
                    .setUsername(meteredUser).setPassword(meteredCred).createIceServer());
            iceServers.add(PeerConnection.IceServer.builder("turns:global.relay.metered.ca:443?transport=tcp")
                    .setUsername(meteredUser).setPassword(meteredCred).createIceServer());
        }

        PeerConnection.RTCConfiguration rtcConfig = new PeerConnection.RTCConfiguration(iceServers);
        peerConnection = factory.createPeerConnection(rtcConfig, new PeerConnection.Observer() {
            @Override public void onSignalingChange(PeerConnection.SignalingState signalingState) {}
            @Override public void onIceConnectionChange(PeerConnection.IceConnectionState iceConnectionState) {
                if (iceConnectionState == PeerConnection.IceConnectionState.CONNECTED) {
                    runOnUiThread(() -> {
                        callSounds.stopRingback();
                        if (!isFinishing() && statusView != null) {
                            statusView.setText(getString(R.string.call_connected));
                            if (progressView != null) progressView.setVisibility(View.GONE);
                        }
                    });
                }
            }
            @Override public void onIceConnectionReceivingChange(boolean b) {}
            @Override public void onIceGatheringChange(PeerConnection.IceGatheringState iceGatheringState) {}
            @Override public void onIceCandidate(IceCandidate iceCandidate) {
                publishIceCandidate(iceCandidate);
            }
            @Override public void onIceCandidatesRemoved(IceCandidate[] iceCandidates) {}
            @Override public void onAddStream(org.webrtc.MediaStream mediaStream) {}
            @Override public void onRemoveStream(org.webrtc.MediaStream mediaStream) {}
            @Override public void onDataChannel(org.webrtc.DataChannel dataChannel) {}
            @Override public void onRenegotiationNeeded() {}
            @Override public void onAddTrack(RtpReceiver rtpReceiver, org.webrtc.MediaStream[] mediaStreams) {
                if (rtpReceiver.track() instanceof VideoTrack && remoteRenderer != null) {
                    VideoTrack remoteVideo = (VideoTrack) rtpReceiver.track();
                    runOnUiThread(() -> {
                        if (remoteRenderer != null) {
                            if (remoteRenderer.getVisibility() != View.VISIBLE) {
                                remoteRenderer.setVisibility(View.VISIBLE);
                            }
                            remoteVideo.addSink(remoteRenderer);
                        }
                    });
                }
            }
        });

        if (peerConnection != null) {
            peerConnection.addTrack(localAudioTrack);
            if (localVideoTrack != null) peerConnection.addTrack(localVideoTrack);
        }
    }

    private void toggleMute() {
        if (localAudioTrack == null) return;
        isMuted = !isMuted;
        localAudioTrack.setEnabled(!isMuted);
        if (btnMute != null) {
            btnMute.setImageResource(isMuted ? R.drawable.ic_mic_off : R.drawable.ic_mic_on);
            btnMute.setContentDescription(getString(isMuted ? R.string.mic_unmute : R.string.mic_mute));
        }
    }

    private void flipCamera() {
        if (videoCapturer instanceof CameraVideoCapturer) {
            ((CameraVideoCapturer) videoCapturer).switchCamera(null);
        }
    }

    private VideoCapturer createVideoCapturer() {
        org.webrtc.CameraEnumerator enumerator =
                Camera2Enumerator.isSupported(this) ? new Camera2Enumerator(this) : new Camera1Enumerator(true);

        for (String deviceName : enumerator.getDeviceNames()) {
            if (enumerator.isFrontFacing(deviceName)) {
                CameraVideoCapturer capturer = enumerator.createCapturer(deviceName, null);
                if (capturer != null) return capturer;
            }
        }
        for (String deviceName : enumerator.getDeviceNames()) {
            CameraVideoCapturer capturer = enumerator.createCapturer(deviceName, null);
            if (capturer != null) return capturer;
        }
        return null;
    }

    private void attachSignaling() {
        // Status
        statusListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                String status = snapshot.getValue(String.class);
                if ("rejected".equals(status) || "ended".equals(status) || "cancelled".equals(status)) {
                    callSounds.stopRingback();
                    finish();
                }
            }
            @Override public void onCancelled(DatabaseError error) {}
        };
        callRef.child("status").addValueEventListener(statusListener);

        // Offer (callee side)
        offerListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (isCaller) return;
                String sdp = snapshot.child("sdp").getValue(String.class);
                String type = snapshot.child("type").getValue(String.class);
                if (sdp == null || type == null) return;
                if (remoteSdp != null) return;
                remoteSdp = sdp;
                setRemoteDescription(new SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp), () -> {
                    createAndSendAnswer();
                    updateSecurityCodeIfPossible();
                });
            }
            @Override public void onCancelled(DatabaseError error) {}
        };
        callRef.child("offer").addValueEventListener(offerListener);

        // Answer (caller side)
        answerListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (!isCaller) return;
                String sdp = snapshot.child("sdp").getValue(String.class);
                String type = snapshot.child("type").getValue(String.class);
                if (sdp == null || type == null) return;
                if (remoteSdp != null) return;
                remoteSdp = sdp;
                callSounds.stopRingback();
                setRemoteDescription(new SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp), CallActivity.this::updateSecurityCodeIfPossible);
            }
            @Override public void onCancelled(DatabaseError error) {}
        };
        callRef.child("answer").addValueEventListener(answerListener);

        // Remote ICE candidates
        remoteCandidatesListener = new ChildEventListener() {
            @Override
            public void onChildAdded(DataSnapshot snapshot, String previousChildName) {
                String sdpMid = snapshot.child("sdpMid").getValue(String.class);
                Long sdpMLineIndex = snapshot.child("sdpMLineIndex").getValue(Long.class);
                String candidate = snapshot.child("candidate").getValue(String.class);
                if (sdpMid == null || sdpMLineIndex == null || candidate == null) return;
                if (peerConnection != null) {
                    peerConnection.addIceCandidate(new IceCandidate(sdpMid, sdpMLineIndex.intValue(), candidate));
                }
            }
            @Override public void onChildChanged(DataSnapshot snapshot, String previousChildName) {}
            @Override public void onChildRemoved(DataSnapshot snapshot) {}
            @Override public void onChildMoved(DataSnapshot snapshot, String previousChildName) {}
            @Override public void onCancelled(DatabaseError error) {}
        };
        if (otherUserId != null) {
            callRef.child("candidates").child(otherUserId).addChildEventListener(remoteCandidatesListener);
        }
    }

    private void createAndSendOffer() {
        if (peerConnection == null) return;
        if (statusView != null) statusView.setText(getString(R.string.call_connecting));

        MediaConstraints constraints = new MediaConstraints();
        constraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"));
        constraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveVideo", isVideo() ? "true" : "false"));

        peerConnection.createOffer(new SimpleSdpObserver() {
            @Override
            public void onCreateSuccess(SessionDescription sessionDescription) {
                setLocalDescription(sessionDescription, () -> {
                    if (isFinishing()) return;
                    Map<String, Object> offer = new HashMap<>();
                    offer.put("type", sessionDescription.type.canonicalForm());
                    offer.put("sdp", sessionDescription.description);
                    callRef.child("offer").setValue(offer);
                    callRef.child("status").setValue("ringing");
                    if (statusView != null) statusView.setText(getString(R.string.call_ringing));
                    callSounds.startRingback();
                    updateSecurityCodeIfPossible();
                });
            }
        }, constraints);
    }

    private void createAndSendAnswer() {
        if (peerConnection == null) return;
        if (statusView != null) statusView.setText(getString(R.string.call_connecting));

        MediaConstraints constraints = new MediaConstraints();
        constraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"));
        constraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveVideo", isVideo() ? "true" : "false"));

        peerConnection.createAnswer(new SimpleSdpObserver() {
            @Override
            public void onCreateSuccess(SessionDescription sessionDescription) {
                setLocalDescription(sessionDescription, () -> {
                    Map<String, Object> answer = new HashMap<>();
                    answer.put("type", sessionDescription.type.canonicalForm());
                    answer.put("sdp", sessionDescription.description);
                    callRef.child("answer").setValue(answer);
                    callRef.child("status").setValue("active");
                    updateSecurityCodeIfPossible();
                });
            }
        }, constraints);
    }

    private void setLocalDescription(SessionDescription sdp, Runnable onDone) {
        if (peerConnection == null) return;
        peerConnection.setLocalDescription(new SimpleSdpObserver() {
            @Override
            public void onSetSuccess() {
                localSdp = sdp.description;
                runOnUiThread(onDone);
            }
        }, sdp);
    }

    private void setRemoteDescription(SessionDescription sdp, Runnable onDone) {
        if (peerConnection == null) return;
        peerConnection.setRemoteDescription(new SimpleSdpObserver() {
            @Override
            public void onSetSuccess() {
                runOnUiThread(onDone);
            }
        }, sdp);
    }

    private void publishIceCandidate(IceCandidate c) {
        if (callRef == null || c == null) return;
        Map<String, Object> map = new HashMap<>();
        map.put("sdpMid", c.sdpMid);
        map.put("sdpMLineIndex", c.sdpMLineIndex);
        map.put("candidate", c.sdp);
        callRef.child("candidates").child(myUid).push().setValue(map);
    }

    private void updateSecurityCodeIfPossible() {
        if (localSdp == null || remoteSdp == null || securityView == null || isFinishing()) return;
        String code = computeSecurityCodeFromSdps(localSdp, remoteSdp);
        securityView.setText(getString(R.string.security_code_format, code));
    }

    private String computeSecurityCodeFromSdps(String local, String remote) {
        String a = extractFingerprint(local);
        String b = extractFingerprint(remote);
        if (a == null || b == null) {
            return "—";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest((a + "|" + b).getBytes(StandardCharsets.UTF_8));
            int n1 = ((hash[0] & 0xFF) << 8) | (hash[1] & 0xFF);
            int n2 = ((hash[2] & 0xFF) << 8) | (hash[3] & 0xFF);
            int n3 = ((hash[4] & 0xFF) << 8) | (hash[5] & 0xFF);
            return String.format(Locale.getDefault(), "%04d-%04d-%04d", n1, n2, n3);
        } catch (Exception e) {
            return "—";
        }
    }

    private String extractFingerprint(String sdp) {
        Pattern p = Pattern.compile("a=fingerprint:sha-256 ([0-9A-F:]+)");
        Matcher m = p.matcher(sdp);
        if (m.find()) return m.group(1);
        return null;
    }

    private void endCall(String status) {
        callSounds.stopRingback();
        try {
            if (callRef != null) {
                callRef.child("status").setValue(status);
                // Чистим inbox у обоих (на всякий случай)
                FirebaseDb.getInstance().child("call_inbox").child(myUid).child(callId).removeValue();
                FirebaseDb.getInstance().child("call_inbox").child(otherUserId).child(callId).removeValue();
            }
        } catch (Exception ignored) {}
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cleanup();
        CallState.setCallUiOpen(false);
    }

    private void cleanup() {
        callSounds.stopRingback();
        if (callRef != null) {
            if (statusListener != null) callRef.child("status").removeEventListener(statusListener);
            if (offerListener != null) callRef.child("offer").removeEventListener(offerListener);
            if (answerListener != null) callRef.child("answer").removeEventListener(answerListener);
            if (remoteCandidatesListener != null && otherUserId != null) {
                callRef.child("candidates").child(otherUserId).removeEventListener(remoteCandidatesListener);
            }
        }
        try {
            if (peerConnection != null) peerConnection.close();
        } catch (Exception ignored) {}
        peerConnection = null;

        try {
            if (videoCapturer != null) videoCapturer.stopCapture();
        } catch (Exception ignored) {}
        try {
            if (videoCapturer != null) videoCapturer.dispose();
        } catch (Exception ignored) {}
        videoCapturer = null;

        try {
            if (localRenderer != null) localRenderer.release();
        } catch (Exception ignored) {}
        try {
            if (remoteRenderer != null) remoteRenderer.release();
        } catch (Exception ignored) {}

        try {
            if (factory != null) factory.dispose();
        } catch (Exception ignored) {}
        factory = null;

        try {
            if (eglBase != null) eglBase.release();
        } catch (Exception ignored) {}
        eglBase = null;
    }
}

