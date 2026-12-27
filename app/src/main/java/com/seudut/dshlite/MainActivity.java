package com.seudut.dshlite;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebChromeClient.FileChooserParams;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal WebView shell for DSH Pocket served on a private tailnet.
 *
 * The entry URL is configured in the app (first launch or the top-bar settings button)
 * and persisted in app-private SharedPreferences. No tailnet hostname is compiled in.
 * dsh-pocket remains the single place that handles auth and the DSH web app does all the work.
 */
public class MainActivity extends Activity {
    private static final String PREFS_NAME = "dsh_lite";
    private static final String KEY_URL = "server_url";
    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int MP = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WC = ViewGroup.LayoutParams.WRAP_CONTENT;

    private SharedPreferences prefs;
    private String currentUrl;
    private WebView webView;
    private ProgressBar progressBar;
    private LinearLayout errorView;
    private TextView errorDetail;
    private LinearLayout setupView;
    private EditText setupInput;
    private TextView hostText;
    private ValueCallback<Uri[]> filePathCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        buildUi();
        configureWebView();
        currentUrl = normalizeUrl(prefs.getString(KEY_URL, ""));
        updateHostLabel();
        boolean restored = false;
        if (savedInstanceState != null && currentUrl != null) {
            restored = webView.restoreState(savedInstanceState) != null;
        }
        if (!restored && currentUrl != null) {
            loadUrl(currentUrl);
        } else if (!restored) {
            showSetup();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.page_bg));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(16), 0, dp(4), 0);
        topBar.setBackgroundColor(getColor(R.color.page_bg));

        hostText = new TextView(this);
        hostText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hostText.setTextColor(Color.parseColor("#374151"));
        hostText.setSingleLine(true);
        hostText.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        topBar.addView(hostText, new LinearLayout.LayoutParams(0, WC, 1f));

        ImageButton settings = new ImageButton(this);
        settings.setImageResource(R.drawable.ic_settings);
        settings.setBackgroundColor(Color.TRANSPARENT);
        settings.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        settings.setPadding(dp(10), dp(10), dp(10), dp(10));
        settings.setContentDescription("修改服务器地址");
        settings.setOnClickListener(v -> showSettingsDialog());
        topBar.addView(settings, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(topBar, new LinearLayout.LayoutParams(MP, dp(44)));

        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#E5E7EB"));
        root.addView(divider, new LinearLayout.LayoutParams(MP, 1));

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(MP, 0, 1f));

        webView = new WebView(this);
        webView.setBackgroundColor(getColor(R.color.page_bg));
        content.addView(webView, new FrameLayout.LayoutParams(MP, MP));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressTintList(ColorStateList.valueOf(getColor(R.color.accent)));
        progressBar.setVisibility(View.GONE);
        content.addView(progressBar, new FrameLayout.LayoutParams(MP, dp(3), Gravity.TOP));

        errorView = new LinearLayout(this);
        errorView.setOrientation(LinearLayout.VERTICAL);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(dp(32), dp(32), dp(32), dp(32));
        errorView.setBackgroundColor(getColor(R.color.page_bg));
        errorView.setVisibility(View.GONE);

        TextView title = new TextView(this);
        title.setText("无法连接到 DSH");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTextColor(Color.parseColor("#111827"));
        title.setGravity(Gravity.CENTER);
        errorView.addView(title);

        errorDetail = new TextView(this);
        errorDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        errorDetail.setTextColor(Color.parseColor("#6B7280"));
        errorDetail.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(WC, WC);
        detailLp.topMargin = dp(8);
        errorView.addView(errorDetail, detailLp);

        Button retry = new Button(this);
        retry.setText("重试");
        retry.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.accent)));
        retry.setTextColor(Color.WHITE);
        retry.setOnClickListener(v -> {
            errorView.setVisibility(View.GONE);
            webView.setVisibility(View.VISIBLE);
            webView.reload();
        });
        LinearLayout.LayoutParams buttonLp = new LinearLayout.LayoutParams(WC, WC);
        buttonLp.topMargin = dp(20);
        errorView.addView(retry, buttonLp);

        Button editAddress = new Button(this);
        editAddress.setText("修改地址");
        editAddress.setOnClickListener(v -> showSettingsDialog());
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(WC, WC);
        editLp.topMargin = dp(8);
        errorView.addView(editAddress, editLp);

        content.addView(errorView, new FrameLayout.LayoutParams(MP, MP));

        setupView = buildSetupView();
        setupView.setVisibility(View.GONE);
        content.addView(setupView, new FrameLayout.LayoutParams(MP, MP));

        setContentView(root);
    }

    private LinearLayout buildSetupView() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(28), dp(28), dp(28), dp(28));
        view.setBackgroundColor(getColor(R.color.page_bg));

        TextView title = new TextView(this);
        title.setText("配置 DSH 地址");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTextColor(Color.parseColor("#111827"));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        view.addView(title);

        TextView desc = new TextView(this);
        desc.setText("输入你的 DSH Web 入口地址，仅支持 https://。\n例如 https://dsh.example.ts.net/");
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        desc.setTextColor(Color.parseColor("#6B7280"));
        desc.setGravity(Gravity.CENTER);
        desc.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(WC, WC);
        descLp.topMargin = dp(10);
        view.addView(desc, descLp);

        setupInput = new EditText(this);
        setupInput.setSingleLine(true);
        setupInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        setupInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        setupInput.setHint("https://...");
        setupInput.setHintTextColor(Color.parseColor("#9CA3AF"));
        setupInput.setTextColor(Color.parseColor("#111827"));
        setupInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        setupInput.setPadding(dp(12), dp(11), dp(12), dp(11));
        setupInput.setBackground(roundedInputBackground());
        setupInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO) {
                submitSetup();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(MP, WC);
        inputLp.topMargin = dp(22);
        view.addView(setupInput, inputLp);

        Button connect = new Button(this);
        connect.setText("连接");
        connect.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.accent)));
        connect.setTextColor(Color.WHITE);
        connect.setOnClickListener(v -> submitSetup());
        LinearLayout.LayoutParams buttonLp = new LinearLayout.LayoutParams(WC, WC);
        buttonLp.topMargin = dp(16);
        view.addView(connect, buttonLp);
        return view;
    }

    private GradientDrawable roundedInputBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(8));
        bg.setStroke(Math.max(1, dp(1)), Color.parseColor("#D1D5DB"));
        return bg;
    }

    private void submitSetup() {
        String normalized = normalizeUrl(setupInput.getText().toString());
        if (normalized == null) {
            setupInput.setError("请输入合法的 https:// 地址");
            setupInput.requestFocus();
            return;
        }
        saveAndLoad(normalized);
    }

    private void showSetup() {
        webView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        setupInput.setText(currentUrl == null ? "" : currentUrl);
        setupView.setVisibility(View.VISIBLE);
        updateHostLabel();
    }

    private void showSettingsDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://...");
        input.setHintTextColor(Color.parseColor("#9CA3AF"));
        input.setTextColor(Color.parseColor("#111827"));
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setPadding(dp(12), dp(11), dp(12), dp(11));
        input.setBackground(roundedInputBackground());
        input.setText(currentUrl == null ? "" : currentUrl);
        input.selectAll();

        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(input, new LinearLayout.LayoutParams(MP, WC));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("服务器地址")
                .setView(box)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String normalized = normalizeUrl(input.getText().toString());
            if (normalized == null) {
                input.setError("请输入合法的 https:// 地址");
                return;
            }
            dialog.dismiss();
            saveAndLoad(normalized);
        });
    }

    private void saveAndLoad(String url) {
        prefs.edit().putString(KEY_URL, url).apply();
        currentUrl = url;
        updateHostLabel();
        errorView.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        setupView.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        webView.clearHistory();
        loadUrl(url);
    }

    private void loadUrl(String url) {
        if (url != null) {
            webView.loadUrl(url);
        }
    }

    private void updateHostLabel() {
        if (hostText == null) {
            return;
        }
        if (currentUrl == null) {
            hostText.setText("未配置服务器");
            return;
        }
        String host = Uri.parse(currentUrl).getHost();
        hostText.setText(host == null ? currentUrl : host);
    }

    private static String normalizeUrl(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (!value.contains("://")) {
            value = "https://" + value;
        }
        Uri uri = Uri.parse(value);
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            return null;
        }
        String host = uri.getHost();
        if (host == null || host.trim().isEmpty()) {
            return null;
        }
        if (uri.getUserInfo() != null) {
            return null;
        }
        if (uri.getPath() == null || uri.getPath().isEmpty()) {
            uri = uri.buildUpon().path("/").build();
        }
        return uri.toString();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, false);

        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request.getUrl());
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(Uri.parse(url));
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                progressBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    showError("请确认手机上的 Tailscale 已连接，然后重试。\n\n"
                            + String.valueOf(error.getDescription()));
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse errorResponse) {
                if (request.isForMainFrame() && errorResponse.getStatusCode() >= 500) {
                    showError("服务器返回 "
                            + errorResponse.getStatusCode()
                            + "，请稍后重试。");
                }
            }

            @Override
            public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler,
                                           SslError error) {
                handler.cancel();
                showError("HTTPS 证书校验失败，已停止加载。");
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setProgress(newProgress);
                if (newProgress >= 100) {
                    progressBar.setVisibility(View.GONE);
                } else {
                    progressBar.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    }
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
                Toast.makeText(this, "此链接暂不支持在 App 内下载", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                request.setMimeType(mimetype);
                request.addRequestHeader("User-Agent", userAgent);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) {
                    request.addRequestHeader("Cookie", cookie);
                }
                request.setTitle(fileName);
                request.setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager manager =
                        (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                if (manager != null) {
                    manager.enqueue(request);
                    Toast.makeText(this, "开始下载：" + fileName, Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, "下载失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private boolean handleUrl(Uri uri) {
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return false;
        }
        if ("about".equalsIgnoreCase(scheme)
                || "data".equalsIgnoreCase(scheme)
                || "blob".equalsIgnoreCase(scheme)
                || "javascript".equalsIgnoreCase(scheme)) {
            return false;
        }
        if ("https".equalsIgnoreCase(scheme) && currentUrl != null) {
            String homeHost = Uri.parse(currentUrl).getHost();
            if (homeHost != null && homeHost.equalsIgnoreCase(uri.getHost())) {
                hideError();
                return false;
            }
        }
        if ("http".equalsIgnoreCase(scheme)
                || "https".equalsIgnoreCase(scheme)
                || "mailto".equalsIgnoreCase(scheme)
                || "tel".equalsIgnoreCase(scheme)) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "没有可打开此链接的应用", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return true;
    }

    private void showError(String reason) {
        runOnUiThread(() -> {
            errorDetail.setText(reason);
            errorView.setVisibility(View.VISIBLE);
            webView.setVisibility(View.GONE);
            progressBar.setVisibility(View.GONE);
        });
    }

    private void hideError() {
        runOnUiThread(() -> {
            errorView.setVisibility(View.GONE);
            if (setupView.getVisibility() != View.VISIBLE) {
                webView.setVisibility(View.VISIBLE);
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE_CHOOSER) {
            if (filePathCallback == null) {
                return;
            }
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    List<Uri> uris = new ArrayList<>();
                    for (int i = 0; i < count; i++) {
                        uris.add(data.getClipData().getItemAt(i).getUri());
                    }
                    results = uris.toArray(new Uri[0]);
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (setupView.getVisibility() == View.VISIBLE) {
            super.onBackPressed();
            return;
        }
        if (errorView.getVisibility() == View.VISIBLE) {
            hideError();
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null && currentUrl != null) {
            webView.saveState(outState);
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
            CookieManager.getInstance().flush();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.loadUrl("about:blank");
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }
}
