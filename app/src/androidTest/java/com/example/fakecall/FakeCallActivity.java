package com.example.fakecall;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

public class FakeCallActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this); t.setText("Fake internet call"); t.setTextSize(30); setContentView(t);
        startForegroundService(new Intent(this, FakeCallService.class));
    }
}
