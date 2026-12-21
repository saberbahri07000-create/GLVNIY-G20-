package com.glvniy.g20;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_BT = 101;
    private static final String TARGET_BT_NAME = "GLAVNIY G10";
    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private WebView webView;
    private BluetoothAdapter btAdapter;
    private BluetoothSocket btSocket;
    private OutputStream btOut;
    private volatile boolean connected = false;

    @SuppressLint({"SetJavaScriptEnabled", "MissingPermission"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                autoConnectToTarget();
            }
        });
        webView.addJavascriptInterface(new BtBridge(), "AndroidBT");

        BluetoothManager mgr = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        btAdapter = mgr != null ? mgr.getAdapter() : BluetoothAdapter.getDefaultAdapter();

        requestBtPermissionsIfNeeded();
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void requestBtPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                        this,
                        new String[]{
                                Manifest.permission.BLUETOOTH_CONNECT,
                                Manifest.permission.BLUETOOTH_SCAN
                        },
                        REQ_BT
                );
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void autoConnectToTarget() {
        if (btAdapter == null || !btAdapter.isEnabled()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                        != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Set<BluetoothDevice> bonded = btAdapter.getBondedDevices();
        if (bonded == null) return;
        for (BluetoothDevice d : bonded) {
            if (d.getName() != null && d.getName().equalsIgnoreCase(TARGET_BT_NAME)) {
                connectToAddress(d.getAddress(), d.getName());
                break;
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void connectToAddress(final String address, final String name) {
        new Thread(() -> {
            try {
                closeSocket();
                BluetoothDevice dev = btAdapter.getRemoteDevice(address);
                btSocket = dev.createRfcommSocketToServiceRecord(SPP_UUID);
                btAdapter.cancelDiscovery();
                btSocket.connect();
                btOut = btSocket.getOutputStream();
                connected = true;

                final String safeName = name.replace("'", "\\'");
                runOnUiThread(() -> webView.evaluateJavascript(
                        "document.getElementById('btStatus').textContent='Connected: " + safeName + "';", null));

                BufferedReader reader = new BufferedReader(new InputStreamReader(btSocket.getInputStream()));
                String line;
                while (connected && (line = reader.readLine()) != null) {
                    final String clean = line.replace("'", "\\'");
                    runOnUiThread(() -> webView.evaluateJavascript(
                            "if(window.onSerialData)window.onSerialData('" + clean + "');", null));
                }
            } catch (Exception ignored) {
                connected = false;
                runOnUiThread(() -> webView.evaluateJavascript(
                        "document.getElementById('btStatus').textContent='BT: Disconnected (GLAVNIY G10)';", null));
            }
        }).start();
    }

    public class BtBridge {
        @SuppressLint("MissingPermission")
        @JavascriptInterface
        public String getPairedDevices() {
            JSONArray arr = new JSONArray();
            if (btAdapter == null) return arr.toString();
            Set<BluetoothDevice> bonded = btAdapter.getBondedDevices();
            if (bonded == null) return arr.toString();
            for (BluetoothDevice d : bonded) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("name", d.getName() != null ? d.getName() : "BT Device");
                    obj.put("address", d.getAddress());
                    arr.put(obj);
                } catch (Exception ignored) {
                }
            }
            return arr.toString();
        }

        @JavascriptInterface
        public void connect(final String address) {
            connectToAddress(address, TARGET_BT_NAME);
        }

        @JavascriptInterface
        public void send(String msg) {
            try {
                if (connected && btOut != null) {
                    btOut.write(msg.getBytes());
                    btOut.flush();
                }
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public boolean isConnected() {
            return connected;
        }
    }

    private void closeSocket() {
        connected = false;
        try {
            if (btSocket != null) btSocket.close();
        } catch (Exception ignored) {
        }
        btSocket = null;
        btOut = null;
    }

    @Override
    protected void onDestroy() {
        closeSocket();
        super.onDestroy();
    }
}
