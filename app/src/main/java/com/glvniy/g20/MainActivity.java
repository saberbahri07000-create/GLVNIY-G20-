package com.glvniy.g20;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_BT = 101;

    @SuppressLint("MissingPermission")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView tv = new TextView(this);
        tv.setPadding(32, 32, 32, 32);
        tv.setText("GLVNIY G20 - HC-05 Ready");
        setContentView(tv);

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                        != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this,
                            new String[]{
                                    Manifest.permission.BLUETOOTH_CONNECT,
                                    Manifest.permission.BLUETOOTH_SCAN
                            }, REQ_BT);
                    return;
                }
            }
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null) {
                tv.setText("Bluetooth غير مدعوم على الجهاز");
            } else if (!adapter.isEnabled()) {
                tv.setText("فعّل Bluetooth ثم أعد فتح التطبيق");
            } else {
                tv.setText("Bluetooth جاهز للاقتران مع HC-05");
            }
        } catch (Exception e) {
            tv.setText("خطأ في تهيئة Bluetooth: " + e.getMessage());
        }
    }
}
