package com.example.fakecall;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.IBinder;
import android.util.Log;

/** Does what WhatsApp does for a call: communication mode, speaker on, and holds the microphone. */
public class FakeCallService extends Service {
    private volatile boolean running = true;

    @Override public int onStartCommand(Intent i, int f, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("c", "Call", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "c").setSmallIcon(android.R.drawable.ic_menu_call).setContentTitle("Fake call").build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        AudioManager am = getSystemService(AudioManager.class);
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) am.setCommunicationDevice(d);
        new Thread(() -> {
            int n = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, n * 4);
            r.startRecording(); short[] buf = new short[16000];
            while (running) {
                r.read(buf, 0, buf.length);
                AudioRecordingConfiguration c = r.getActiveRecordingConfiguration();
                Log.i("CallHelperTest", "FAKECALL mode=" + am.getMode() + " itsMicSilenced=" + (c == null ? "?" : c.isClientSilenced()));
            }
            r.release(); am.setMode(AudioManager.MODE_NORMAL);
        }).start();
        return START_NOT_STICKY;
    }
    @Override public void onDestroy() { running = false; super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}
