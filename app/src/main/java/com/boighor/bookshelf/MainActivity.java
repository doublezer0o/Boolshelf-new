package com.boighor.bookshelf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JsResult;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private WebView webView;
    private ValueCallback<Uri[]> fileCallback;

    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final int BACKUP_CREATE_REQUEST = 1002;

    private String pendingBackupJson;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);

        // JavaScript interface used by index.html to save a JSON backup.
        webView.addJavascriptInterface(new BackupBridge(), "AndroidBackup");

        webView.setWebViewClient(new WebViewClient());

        webView.setWebChromeClient(new WebChromeClient() {

            @Override
            public boolean onShowFileChooser(
                    WebView view,
                    ValueCallback<Uri[]> callback,
                    FileChooserParams params) {

                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }
                fileCallback = callback;

                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);

                    String[] acceptedTypes = params.getAcceptTypes();
                    List<String> mimeTypes = new ArrayList<>();

                    if (acceptedTypes != null) {
                        for (String type : acceptedTypes) {
                            if (type != null && !type.trim().isEmpty()) {
                                // Android file picker expects MIME types, not extensions.
                                if (type.startsWith(".")) {
                                    if (type.equalsIgnoreCase(".json")) {
                                        mimeTypes.add("application/json");
                                    }
                                } else {
                                    mimeTypes.add(type);
                                }
                            }
                        }
                    }

                    if (mimeTypes.isEmpty()) {
                        // The restore input in index.html has no accept attribute.
                        // */* allows selecting the JSON backup; image inputs still
                        // provide image/* and are filtered by Android.
                        intent.setType("*/*");
                    } else if (mimeTypes.size() == 1) {
                        intent.setType(mimeTypes.get(0));
                    } else {
                        intent.setType("*/*");
                        intent.putExtra(
                                Intent.EXTRA_MIME_TYPES,
                                mimeTypes.toArray(new String[0])
                        );
                    }

                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                } catch (Exception e) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(
                            MainActivity.this,
                            "ফাইল নির্বাচন করা যাচ্ছে না",
                            Toast.LENGTH_SHORT
                    ).show();
                }

                return true;
            }

            @Override
            public boolean onJsAlert(
                    WebView view,
                    String url,
                    String message,
                    JsResult result) {

                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("ঠিক আছে",
                                (dialog, which) -> result.confirm())
                        .setOnCancelListener(dialog -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(
                    WebView view,
                    String url,
                    String message,
                    JsResult result) {

                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("হ্যাঁ",
                                (dialog, which) -> result.confirm())
                        .setNegativeButton("না",
                                (dialog, which) -> result.cancel())
                        .setOnCancelListener(dialog -> result.cancel())
                        .show();
                return true;
            }
        });

        if (savedInstanceState == null) {
            webView.loadUrl("file:///android_asset/index.html");
        } else {
            webView.restoreState(savedInstanceState);
        }
    }

    /**
     * Called from index.html:
     * AndroidBackup.saveBackup(jsonString, "Bookshelf_Backup.json")
     */
    public class BackupBridge {

        @JavascriptInterface
        public void saveBackup(String json, String filename) {
            if (json == null || json.trim().isEmpty()) {
                runOnUiThread(() -> Toast.makeText(
                        MainActivity.this,
                        "ব্যাকআপ ডেটা পাওয়া যায়নি",
                        Toast.LENGTH_SHORT
                ).show());
                return;
            }

            runOnUiThread(() -> {
                pendingBackupJson = json;

                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/json");
                intent.putExtra(
                        Intent.EXTRA_TITLE,
                        (filename == null || filename.trim().isEmpty())
                                ? "Bookshelf_Backup.json"
                                : filename
                );

                try {
                    startActivityForResult(intent, BACKUP_CREATE_REQUEST);
                } catch (Exception e) {
                    pendingBackupJson = null;
                    Toast.makeText(
                            MainActivity.this,
                            "ফাইল সেভ করার অপশন খোলা যাচ্ছে না",
                            Toast.LENGTH_LONG
                    ).show();
                }
            });
        }
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data) {

        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == FILE_CHOOSER_REQUEST) {
            if (fileCallback != null) {
                Uri[] results = null;

                if (resultCode == Activity.RESULT_OK
                        && data != null
                        && data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }

                fileCallback.onReceiveValue(results);
                fileCallback = null;
            }
            return;
        }

        if (requestCode == BACKUP_CREATE_REQUEST) {
            if (resultCode == Activity.RESULT_OK
                    && data != null
                    && data.getData() != null
                    && pendingBackupJson != null) {

                try {
                    Uri uri = data.getData();

                    try (OutputStream outputStream =
                                 getContentResolver().openOutputStream(uri)) {

                        if (outputStream == null) {
                            throw new Exception("Could not open output stream");
                        }

                        outputStream.write(
                                pendingBackupJson.getBytes(StandardCharsets.UTF_8)
                        );
                        outputStream.flush();
                    }

                    Toast.makeText(
                            this,
                            "ব্যাকআপ সফলভাবে সেভ হয়েছে",
                            Toast.LENGTH_LONG
                    ).show();

                } catch (Exception e) {
                    Toast.makeText(
                            this,
                            "ব্যাকআপ সেভ করা যায়নি",
                            Toast.LENGTH_LONG
                    ).show();
                }
            }

            pendingBackupJson = null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);

        if (webView != null) {
            webView.saveState(outState);
        }
    }

    // Android Back button always asks before exiting the app.
    @Override
    public void onBackPressed() {
        new AlertDialog.Builder(this)
                .setTitle("Exit Bookshelf?")
                .setMessage("Are you sure you want to exit Bookshelf?")
                .setPositiveButton("Yes, Exit", (dialog, which) -> {
                    if (fileCallback != null) {
                        fileCallback.onReceiveValue(null);
                        fileCallback = null;
                    }

                    if (webView != null) {
                        webView.stopLoading();
                        webView.destroy();
                        webView = null;
                    }

                    finish();
                })
                .setNegativeButton("No", (dialog, which) -> dialog.dismiss())
                .setCancelable(true)
                .show();
    }
}
