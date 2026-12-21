package com.glvniy.g20;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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
    private boolean receiverRegistered = false;

    private final BroadcastReceiver discoveryReceiver = new BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (dev == null || dev.getAddress() == null) return;
                String name = dev.getName() != null ? dev.getName() : "Unknown BT";
                String addr = dev.getAddress();
                boolean bonded = dev.getBondState() == BluetoothDevice.BOND_BONDED;
                String js = String.format(
                        "if(window.onBtDeviceFound)window.onBtDeviceFound('%s','%s',%s);",
                        escapeJs(name), escapeJs(addr), bonded ? "true" : "false"
                );
                runOnUiThread(() -> webView.evaluateJavascript(js, null));
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
                runOnUiThread(() -> webView.evaluateJavascript(
                        "if(window.onBtScanFinished)window.onBtScanFinished();", null));
            }
        }
    };

    private String escapeJs(String s) {
        return s.replace("\\", "\\\\").replace("'", "\\'");
    }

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

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(discoveryReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(discoveryReceiver, filter);
        }
        receiverRegistered = true;

        requestBtPermissionsIfNeeded();
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void requestBtPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                    || ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                        this,
                        new String[]{
                                Manifest.permission.BLUETOOTH_CONNECT,
                                Manifest.permission.BLUETOOTH_SCAN
                        },
                        REQ_BT
                );
            }
        } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    REQ_BT
            );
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
            String n = d.getName();
            if (n != null && (n.equalsIgnoreCase(TARGET_BT_NAME) || n.toUpperCase().contains("G10"))) {
                connectToAddress(d.getAddress(), n);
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

                final String safeName = escapeJs(name);
                runOnUiThread(() -> webView.evaluateJavascript(
                        "if(window.onBtConnected)window.onBtConnected('" + safeName + "','" + escapeJs(address) + "');",
                        null));

                BufferedReader reader = new BufferedReader(new InputStreamReader(btSocket.getInputStream()));
                String line;
                while (connected && (line = reader.readLine()) != null) {
                    final String clean = escapeJs(line);
                    runOnUiThread(() -> webView.evaluateJavascript(
                            "if(window.onSerialData)window.onSerialData('" + clean + "');", null));
                }
            } catch (Exception e) {
                connected = false;
                runOnUiThread(() -> webView.evaluateJavascript(
                        "if(window.onBtDisconnected)window.onBtDisconnected('" + escapeJs(name) + "');",
                        null));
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
                    obj.put("bonded", true);
                    arr.put(obj);
                } catch (Exception ignored) {
                }
            }
            return arr.toString();
        }

        @SuppressLint("MissingPermission")
        @JavascriptInterface
        public boolean startScan() {
            requestBtPermissionsIfNeeded();
            if (btAdapter == null || !btAdapter.isEnabled()) return false;
            try {
                if (btAdapter.isDiscovering()) btAdapter.cancelDiscovery();
                return btAdapter.startDiscovery();
            } catch (Exception e) {
                return false;
            }
        }

        @SuppressLint("MissingPermission")
        @JavascriptInterface
        public void stopScan() {
            try {
                if (btAdapter != null && btAdapter.isDiscovering()) btAdapter.cancelDiscovery();
            } catch (Exception ignored) {
            }
        }

        @SuppressLint("MissingPermission")
        @JavascriptInterface
        public void connect(final String address, final String name) {
            try {
                BluetoothDevice dev = btAdapter.getRemoteDevice(address);
                if (dev.getBondState() == BluetoothDevice.BOND_NONE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                    dev.createBond();
                }
            } catch (Exception ignored) {
            }
            connectToAddress(address, name != null && !name.isEmpty() ? name : TARGET_BT_NAME);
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
        if (receiverRegistered) {
            try {
                unregisterReceiver(discoveryReceiver);
            } catch (Exception ignored) {
            }
            receiverRegistered = false;
        }
        super.onDestroy();
    }
}
