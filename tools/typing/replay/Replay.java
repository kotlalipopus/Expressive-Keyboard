package test.replay;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

// Standalone emulator test package. Only the test field and bundled public traces are used.
public final class Replay extends Instrumentation {
    public static final class Field extends Activity {
        EditText text;
        @Override public void onCreate(Bundle state) {
            super.onCreate(state);
            text = new EditText(this);
            text.setTextSize(24);
            setContentView(text);
            text.requestFocus();
        }
    }

    private UiAutomation ui;
    private volatile long lastEdit;

    private String panel;

    @Override public void onCreate(Bundle args) {
        panel = args == null ? "traces" : args.getString("panel", "traces");
        if (!panel.matches("traces|english|russian|entap|rutap")) throw new IllegalArgumentException(panel);
        start();
    }

    private void send(long start, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            if (!ui.injectInputEvent(event, false)) throw new IllegalStateException("Event rejected");
        } finally {
            event.recycle();
        }
    }

    private void checkKeyboard(Field field) {
        runOnMainSync(() -> {
            WindowInsets insets = field.text.getRootWindowInsets();
            if (insets == null || !insets.isVisible(WindowInsets.Type.ime()) ||
                field.getWindow().getDecorView().getWidth() != 1080) {
                throw new IllegalStateException("Expected 1080x2424 test emulator, IME visible");
            }
        });
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        ui = getUiAutomation();
        Field field = (Field) startActivitySync(new Intent(getTargetContext(), Field.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runOnMainSync(() -> field.text.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { lastEdit = SystemClock.uptimeMillis(); }
        }));
        SystemClock.sleep(3000);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                field.getAssets().open(panel + ".txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null;) {
                String[] row = line.split(" ");
                runOnMainSync(() -> {
                    field.text.setText("");
                    field.text.requestFocus();
                    field.getSystemService(InputMethodManager.class).restartInput(field.text);
                });
                SystemClock.sleep(210);
                checkKeyboard(field);
                lastEdit = 0;
                long start = SystemClock.uptimeMillis();
                float x = 0, y = 0;
                boolean tap = row[2].equals("tap");
                boolean pixels = tap || row[2].equals("glide");
                long down = start;
                for (int i = 3; i < row.length; i += 3) {
                    x = Float.parseFloat(row[i]);
                    y = Float.parseFloat(row[i+1]);
                    if (!pixels) {
                        x = Math.max(14f, Math.min(1066f, 10f + 1060f * x));
                        y = Math.max(1670f, Math.min(2125f, 1660f + 480f * y));
                    }
                    long wait = start + Math.round(Double.parseDouble(row[i + 2])) - SystemClock.uptimeMillis();
                    if (wait > 0) SystemClock.sleep(wait);
                    if (tap) {
                        down = SystemClock.uptimeMillis();
                        send(down, MotionEvent.ACTION_DOWN, x, y);
                        SystemClock.sleep(24);
                        if (i + 3 < row.length) send(down, MotionEvent.ACTION_UP, x, y);
                    } else {
                        send(start, i == 3 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_MOVE, x, y);
                    }
                }
                long up = SystemClock.uptimeMillis();
                send(down, MotionEvent.ACTION_UP, x, y);
                SystemClock.sleep(480);
                Bundle status = new Bundle();
                runOnMainSync(() -> status.putString("trial", row[0] + "|" + row[1] + "|" +
                    field.text.getText().toString().trim() + "|" + (lastEdit == 0 ? -1 : lastEdit - up)));
                sendStatus(0, status);
            }
            finish(Activity.RESULT_OK, result);
        } catch (Exception e) {
            result.putString("error", e.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
