package everlimetests.ru;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * View для отображения вейвформы (аудиоволны) голосового сообщения
 * в стиле Telegram
 */
public class WaveformView extends View {

    private Paint wavePaint;
    private Paint activeWavePaint;
    private float[] amplitudes;
    private int progress; // 0-100
    private int waveColor;
    private int activeWaveColor;
    private int barWidth;
    private int barGap;

    public WaveformView(Context context) {
        super(context);
        init();
    }

    public WaveformView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public WaveformView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        waveColor = getResources().getColor(R.color.voice_waveform);
        activeWaveColor = getResources().getColor(R.color.voice_waveform_active);

        wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        wavePaint.setColor(waveColor);
        wavePaint.setStrokeCap(Paint.Cap.ROUND);

        activeWavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        activeWavePaint.setColor(activeWaveColor);
        activeWavePaint.setStrokeCap(Paint.Cap.ROUND);

        barWidth = 4;
        barGap = 4;

        // Генерируем случайные амплитуды для вейвформы
        generateAmplitudes();
    }

    private void generateAmplitudes() {
        amplitudes = new float[50];
        for (int i = 0; i < amplitudes.length; i++) {
            // Генерируем амплитуды, похожие на реальную аудиоволну
            amplitudes[i] = (float) (0.3 + Math.random() * 0.7);
        }
    }

    public void setAmplitudes(float[] amplitudes) {
        this.amplitudes = amplitudes;
        invalidate();
    }

    public void setProgress(int progress) {
        this.progress = progress;
        invalidate();
    }

    public void setWaveColors(int waveColor, int activeWaveColor) {
        this.waveColor = waveColor;
        this.activeWaveColor = activeWaveColor;
        wavePaint.setColor(waveColor);
        activeWavePaint.setColor(activeWaveColor);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        if (amplitudes == null || amplitudes.length == 0) return;

        int height = getHeight();
        int width = getWidth();
        float centerY = height / 2f;
        float maxAmplitude = height / 2f - 4;

        int totalBars = amplitudes.length;
        float barSpacing = (float) width / totalBars;

        // Вычисляем сколько баров активно (на основе прогресса)
        int activeBars = (int) (totalBars * progress / 100f);

        for (int i = 0; i < totalBars; i++) {
            float x = i * barSpacing + barSpacing / 4;
            float amplitude = amplitudes[i] * maxAmplitude;

            Paint paint = (i < activeBars) ? activeWavePaint : wavePaint;
            canvas.drawLine(x, centerY - amplitude, x, centerY + amplitude, paint);
        }
    }
}
