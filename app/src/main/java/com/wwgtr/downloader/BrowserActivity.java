package com.wwgtr.downloader;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** A small browser that notices media and file links, and blocks common ad hosts. */
public class BrowserActivity extends Activity {
    private static final String[] ADS = {"doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "adservice.google.com", "adnxs.com", "popads.net", "popcash.net", "propellerads.com", "taboola.com",
            "outbrain.com", "adsterra.com", "exoclick.com", "onclickads.net", "mgid.com", "revcontent.com",
            "criteo.com", "amazon-adsystem.com", "scorecardresearch.com", "google-analytics.com"};
    // their terms do not allow downloading
    private static final String[] EXCLUDED = {"youtube.com", "youtu.be", "googlevideo.com"};

    private final Set<String> found = new LinkedHashSet<>();
    private WebView web;
    private EditText address;
    private Button grab;
    private volatile String page = "";

    private static boolean host(String url, String[] list) {
        String h = Uri.parse(url).getHost();
        if (h == null) return false;
        for (String s : list) if (h.equals(s) || h.endsWith("." + s)) return true;
        return false;
    }

    @Override
    @SuppressLint("SetJavaScriptEnabled")
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = Ui.column(this);
        LinearLayout bar = new LinearLayout(this);
        address = new EditText(this);
        address.setHint("ابحث أو اكتب عنواناً");
        address.setSingleLine(true);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setTextColor(Ui.TEXT);
        address.setHintTextColor(Ui.MUTED);
        address.setOnEditorActionListener((v, id, e) -> {
            String s = address.getText().toString().trim();
            if (s.isEmpty()) return true;
            if (!s.contains("://"))
                s = s.contains(".") && !s.contains(" ") ? "https://" + s : "https://duckduckgo.com/?q=" + Uri.encode(s);
            if (s.startsWith("http")) web.loadUrl(s);
            return true;
        });
        bar.addView(address, new LinearLayout.LayoutParams(0, -2, 1));
        grab = Ui.button(this, "⬇ 0", Ui.ACCENT, Ui.BG, this::choose);
        bar.addView(grab, Ui.dp(this, 72), Ui.dp(this, 44));
        root.addView(bar);

        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // links that would leave the browser for other apps are ignored
                String s = r.getUrl().getScheme();
                return !("http".equals(s) || "https".equals(s));
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
                if (!url.equals(page)) {
                    page = url;
                    synchronized (found) {
                        found.clear();
                    }
                    grab.setText("⬇ 0");
                    address.setText(url);
                }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String url = r.getUrl().toString();
                if (host(url, ADS))
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                if (url.matches("(?i)https?://[^?#]+\\.(mp4|m3u8|webm|mkv|mp3|m4a|flac|apk|zip|rar|7z|pdf)([?#].*)?")
                        && !host(url, EXCLUDED) && !host(page, EXCLUDED)) {
                    synchronized (found) {
                        if (found.add(url)) {
                            int n = found.size();
                            runOnUiThread(() -> grab.setText("⬇ " + n));
                        }
                    }
                }
                return null;
            }
        });
        web.setDownloadListener((url, agent, disposition, type, length) -> {
            if (!url.startsWith("http")) Toast.makeText(this, "هذا النوع من الروابط غير مدعوم", Toast.LENGTH_SHORT).show();
            else if (!host(url, EXCLUDED)) add(url);
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setContentView(root);
        Intent i = getIntent();
        web.loadUrl(i.getDataString() != null ? i.getDataString() : "https://duckduckgo.com");
    }

    private void add(String url) {
        String cookie = CookieManager.getInstance().getCookie(url);
        Dialogs.add(this, url, cookie == null ? "" : cookie, web.getSettings().getUserAgentString(), page);
    }

    private void choose() {
        List<String> list;
        synchronized (found) {
            list = new ArrayList<>(found);
        }
        if (list.isEmpty()) {
            Toast.makeText(this, host(page, EXCLUDED) ? "هذا الموقع لا يسمح بالتحميل"
                    : "شغّل الفيديو أو اضغط رابط التحميل أولاً", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) {
            String path = list.get(i).split("[?#]")[0];
            names[i] = path.substring(path.lastIndexOf('/') + 1) + "\n" + Uri.parse(list.get(i)).getHost();
        }
        new AlertDialog.Builder(this).setTitle("الملفات المكتشفة")
                .setItems(names, (d, w) -> add(list.get(w))).show();
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }
}
