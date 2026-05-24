package everlimetests.ru;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

public class RecordVideoNoteActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "video_path";
    public static final String EXTRA_DURATION_SEC = "duration_sec";
    private static final int REQ_PERMS = 501;
    private static final int MAX_SEC = 60;
    private static final int MIN_MS = 1000;

    private PreviewView previewView;
    private VideoCapture<Recorder> videoCapture;
    private Recording activeRecording;
    private File outputFile;
    private long recordStartMs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable timerRunnable;
    private boolean isRecording;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_record_video_note);

        previewView = findViewById(R.id.camera_preview);
        TextView timer = findViewById(R.id.record_timer);
        ImageButton btnClose = findViewById(R.id.btn_close);
        android.view.View btnRecord = findViewById(R.id.btn_record);

        btnClose.setOnClickListener(v -> {
            cancelRecording();
            finish();
        });

        if (!hasPermissions()) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
        } else {
            startCamera();
        }

        btnRecord.setOnTouchListener((v, event) -> {
            if (!hasPermissions()) return true;
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    startRecording();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    stopRecordingAndFinish();
                    return true;
                default:
                    return false;
            }
        });
    }

    private boolean hasPermissions() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) {
            if (hasPermissions()) startCamera();
            else {
                Toast.makeText(this, R.string.record_permission_denied, Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider provider = future.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                Recorder recorder = new Recorder.Builder()
                        .setQualitySelector(QualitySelector.from(Quality.SD))
                        .build();
                videoCapture = VideoCapture.withOutput(recorder);

                provider.unbindAll();
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, videoCapture);
            } catch (ExecutionException | InterruptedException e) {
                Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                finish();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void startRecording() {
        if (videoCapture == null || isRecording) return;
        try {
            File dir = getCacheDir();
            outputFile = new File(dir, "vnote_" + System.currentTimeMillis() + ".mp4");
            FileOutputOptions options = new FileOutputOptions.Builder(outputFile).build();
            activeRecording = videoCapture.getOutput()
                    .prepareRecording(this, options)
                    .withAudioEnabled()
                    .start(ContextCompat.getMainExecutor(this), event -> {
                        if (event instanceof VideoRecordEvent.Finalize) {
                            VideoRecordEvent.Finalize fin = (VideoRecordEvent.Finalize) event;
                            if (fin.hasError()) {
                                if (outputFile != null && outputFile.exists()) outputFile.delete();
                            }
                        }
                    });
            isRecording = true;
            recordStartMs = System.currentTimeMillis();
            startTimer();
        } catch (Exception e) {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
        }
    }

    private void startTimer() {
        TextView timer = findViewById(R.id.record_timer);
        timerRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRecording) return;
                long sec = (System.currentTimeMillis() - recordStartMs) / 1000;
                timer.setText(formatSec(sec));
                if (sec >= MAX_SEC) {
                    stopRecordingAndFinish();
                    return;
                }
                handler.postDelayed(this, 200);
            }
        };
        handler.post(timerRunnable);
    }

    private String formatSec(long sec) {
        return String.format(Locale.getDefault(), "%d:%02d", sec / 60, sec % 60);
    }

    private void stopRecordingAndFinish() {
        if (!isRecording) return;
        isRecording = false;
        if (timerRunnable != null) handler.removeCallbacks(timerRunnable);
        long elapsedMs = System.currentTimeMillis() - recordStartMs;
        int durationSec = (int) Math.max(1, elapsedMs / 1000);
        if (activeRecording != null) {
            activeRecording.stop();
            activeRecording = null;
        }
        handler.postDelayed(() -> {
            if (elapsedMs < MIN_MS) {
                if (outputFile != null && outputFile.exists()) outputFile.delete();
                Toast.makeText(this, R.string.video_note_too_short, Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            if (outputFile != null && outputFile.exists() && outputFile.length() > 0) {
                Intent data = new Intent();
                data.putExtra(EXTRA_PATH, outputFile.getAbsolutePath());
                data.putExtra(EXTRA_DURATION_SEC, durationSec);
                setResult(RESULT_OK, data);
            }
            finish();
        }, 350);
    }

    private void cancelRecording() {
        isRecording = false;
        if (activeRecording != null) {
            activeRecording.stop();
            activeRecording = null;
        }
        if (outputFile != null && outputFile.exists()) outputFile.delete();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelRecording();
    }
}
