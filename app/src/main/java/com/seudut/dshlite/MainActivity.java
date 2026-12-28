package com.seudut.dshlite;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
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
import android.os.Build;
import android.os.Environment;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal WebView shell for DSH Pocket served on a private tailnet.
 *
 * The entry URL is configured in the app (first launch, the launcher "Edit address"
 * shortcut, or the error page) and persisted in app-private SharedPreferences.
 * No tailnet hostname is compiled in and no in-app chrome is drawn over the web UI.
 * dsh-pocket remains the single place that handles auth and the DSH web app does all the work.
 */
public class MainActivity extends Activity {
    private static final String PREFS_NAME = "dsh_lite";
    private static final String KEY_URL = "server_url";
    private static final String KEY_THEME_COLOR = "theme_color";
    private static final String KEY_DSH_COLOR = "dsh_theme_color";
    private static final String KEY_LAST_ACTIVE = "last_active";
    private static final long IDLE_TIMEOUT_MS = 24L * 60L * 60L * 1000L;
    private static final String ACTION_EDIT_SERVER = "com.seudut.dshlite.ACTION_EDIT_SERVER";
    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int MP = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WC = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final Pattern CSS_RGB = Pattern.compile(
            "rgba?\\(\\s*([0-9.]+)(?:\\s*,\\s*|\\s+)([0-9.]+)(?:\\s*,\\s*|\\s+)([0-9.]+)");
    private static final String THEME_PROBE_JS = """
            (function(){try{
              var isLogin=function(){
                try{return !!document.querySelector('form[action="/pocket-login"]');}catch(e){return false;}
              };
              var read=function(){
                var c='';
                var m=document.querySelector('meta[name="theme-color"]');
                if(m&&m.content){c=m.content;}
                if(!c&&document.body){c=getComputedStyle(document.body).backgroundColor;}
                if(!c||c==='rgba(0, 0, 0, 0)'||c==='transparent'){c=getComputedStyle(document.documentElement).backgroundColor;}
                if(c==='rgba(0, 0, 0, 0)'||c==='transparent'){c='';}
                if(!c){
                  try{
                    var cs=(getComputedStyle(document.documentElement).colorScheme||'').toLowerCase();
                    var darkHint=(cs.indexOf('dark')>=0&&cs.indexOf('light')<0)
                      ||(cs.indexOf('dark')>=0&&cs.indexOf('light')>=0&&window.matchMedia&&window.matchMedia('(prefers-color-scheme: dark)').matches)
                      ||!!(document.body&&document.body.hasAttribute('data-ds-dark-theme'));
                    if(darkHint){c='rgb(21, 21, 23)';}
                  }catch(e){}
                }
                return c||'';
              };
              var setAppTheme=function(c){
                window.__dshLiteThemeColor=c;
                window.__dshLiteThemeCandidate='';
                window.__dshLiteThemeCount=0;
                if(window.DshLiteTheme&&window.DshLiteTheme.setTheme){window.DshLiteTheme.setTheme(c,'app');}
              };
              var send=function(){
                if(isLogin()){
                  if(!window.__dshLiteLoginSent){
                    window.__dshLiteLoginSent=true;
                    window.__dshLiteThemeColor='';
                    window.__dshLiteThemeCandidate='';
                    window.__dshLiteThemeCount=0;
                    if(window.DshLiteTheme&&window.DshLiteTheme.setTheme){window.DshLiteTheme.setTheme('','login');}
                  }
                  return;
                }
                var c=read();
                if(!c){return;}
                var last=window.__dshLiteThemeColor;
                if(c===last){window.__dshLiteThemeCandidate='';window.__dshLiteThemeCount=0;return;}
                var isDark=false;
                var m=c.match(/rgba?\\(\\s*([0-9.]+)[,\\s]+([0-9.]+)[,\\s]+([0-9.]+)/);
                if(m){
                  var lum=(0.2126*parseFloat(m[1])+0.7152*parseFloat(m[2])+0.0722*parseFloat(m[3]))/255;
                  isDark=lum<0.5;
                }
                if(isDark){setAppTheme(c);return;}
                if(c===window.__dshLiteThemeCandidate){window.__dshLiteThemeCount=(window.__dshLiteThemeCount||0)+1;}
                else {window.__dshLiteThemeCandidate=c;window.__dshLiteThemeCount=1;}
                if(window.__dshLiteThemeCount>=4){setAppTheme(c);}
              };
              if(!window.__dshLiteThemeHook){window.__dshLiteThemeHook=true;send();setInterval(send,500);}
            }catch(e){}})();
            """;

    private SharedPreferences prefs;
    private String currentUrl;
    private FrameLayout rootView;
    private WebView webView;
    private ProgressBar progressBar;
    private LinearLayout errorView;
    private TextView errorDetail;
    private LinearLayout setupView;
    private EditText setupInput;
    private ValueCallback<Uri[]> filePathCallback;
    private int lastSystemBarColor = Integer.MIN_VALUE;
    private boolean firstResume = true;
    private boolean themeProbeActive = false;

    private final Runnable themeProbePump = new Runnable() {
        @Override
        public void run() {
            if (webView != null && themeProbeActive) {
                webView.evaluateJavascript(THEME_PROBE_JS, null);
                webView.postDelayed(this, 100L);
            }
        }
    };

    private final Runnable activityHeartbeat = new Runnable() {
        @Override
        public void run() {
            if (webView != null && !isFinishing()) {
                markActive();
                webView.postDelayed(this, 60_000L);
            }
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        buildUi();
        configureWebView();
        if (!prefs.contains(KEY_DSH_COLOR)) {
            int priorColor = prefs.getInt(KEY_THEME_COLOR, Integer.MIN_VALUE);
            if (priorColor != Integer.MIN_VALUE) {
                prefs.edit().putInt(KEY_DSH_COLOR, priorColor).apply();
            }
        }
        int savedColor = prefs.getInt(KEY_THEME_COLOR, Integer.MIN_VALUE);
        if (savedColor != Integer.MIN_VALUE) {
            applySystemBars(savedColor);
        }
        currentUrl = normalizeUrl(prefs.getString(KEY_URL, ""));
        long lastActive = prefs.getLong(KEY_LAST_ACTIVE, 0L);
        boolean idleExpired = lastActive > 0L
                && System.currentTimeMillis() - lastActive > IDLE_TIMEOUT_MS;
        boolean forceStopped = wasForceStopped();
        boolean sessionExpired = idleExpired || forceStopped;
        String expiredMessage = forceStopped
                ? "检测到强制停止，请重新输入访问密码"
                : "超过 1 天未使用，请重新输入访问密码";
        boolean restored = false;
        if (!sessionExpired && savedInstanceState != null && currentUrl != null) {
            restored = webView.restoreState(savedInstanceState) != null;
        }
        if (sessionExpired && currentUrl != null) {
            clearWebViewSession(() -> {
                markActive();
                int loginColor = getColor(R.color.page_bg);
                prefs.edit().putInt(KEY_THEME_COLOR, loginColor).apply();
                applySystemBars(loginColor);
                Toast.makeText(this, expiredMessage, Toast.LENGTH_LONG).show();
                webView.clearHistory();
                loadUrl(currentUrl);
            });
        } else if (!restored && currentUrl != null) {
            markActive();
            loadUrl(currentUrl);
        } else if (!restored) {
            markActive();
            showSetup();
        } else {
            markActive();
        }
        if (ACTION_EDIT_SERVER.equals(getIntent().getAction())) {
            getIntent().setAction(null);
            if (currentUrl != null) {
                showSettingsDialog();
            }
        }
    }

    private void buildUi() {
        rootView = new FrameLayout(this);
        rootView.setBackgroundColor(getColor(R.color.splash_bg));

        FrameLayout content = new FrameLayout(this);
        rootView.addView(content, new FrameLayout.LayoutParams(MP, MP));

        webView = new WebView(this);
        webView.setBackgroundColor(getColor(R.color.splash_bg));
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

        setContentView(rootView);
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
        applySystemBars(getColor(R.color.page_bg));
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
        errorView.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        setupView.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        applySystemBars(getColor(R.color.page_bg));
        webView.clearHistory();
        loadUrl(url);
    }

    private void loadUrl(String url) {
        if (url != null) {
            webView.loadUrl(url);
        }
    }

    /** Records that the app was opened/used; resets the 1-day idle logout timer. */
    private void markActive() {
        if (prefs != null) {
            prefs.edit().putLong(KEY_LAST_ACTIVE, System.currentTimeMillis()).commit();
        }
    }

    private boolean isIdleExpired() {
        long lastActive = prefs.getLong(KEY_LAST_ACTIVE, 0L);
        return lastActive > 0L && System.currentTimeMillis() - lastActive > IDLE_TIMEOUT_MS;
    }

    /**
     * Android 11+ records why the previous process died. A user-requested exit
     * (reason USER_REQUESTED) is what Force Stop produces in Settings / adb.
     * Normal background reclamation, crashes, and package updates have other reasons.
     */
    private boolean wasForceStopped() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return false;
        }
        try {
            ActivityManager manager =
                    (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) {
                return false;
            }
            List<ApplicationExitInfo> infos =
                    manager.getHistoricalProcessExitReasons(getPackageName(), 0, 20);
            for (ApplicationExitInfo info : infos) {
                if (getPackageName().equals(info.getProcessName())) {
                    return info.getReason() == ApplicationExitInfo.REASON_USER_REQUESTED;
                }
            }
        } catch (Exception ignored) {
            // Best effort: older/OEM ROMs that restrict exit-info fall back to idle expiry only.
        }
        return false;
    }

    /** Clears the WebView cookie jar (including dsh_pocket_token) and runs onDone after removal. */
    private void clearWebViewSession(Runnable onDone) {
        CookieManager cookies = CookieManager.getInstance();
        cookies.removeAllCookies(success -> {
            cookies.flush();
            if (onDone != null) {
                onDone.run();
            }
        });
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
        webView.addJavascriptInterface(new ThemeBridge(), "DshLiteTheme");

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
                maybeApplyAfterLoginTheme(url);
                themeProbeActive = true;
                view.removeCallbacks(themeProbePump);
                view.post(themeProbePump);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                CookieManager.getInstance().flush();
                themeProbeActive = false;
                view.removeCallbacks(themeProbePump);
                view.evaluateJavascript(THEME_PROBE_JS, null);
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                maybeApplyAfterLoginTheme(url);
                view.evaluateJavascript(THEME_PROBE_JS, null);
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
            applySystemBars(getColor(R.color.page_bg));
        });
    }

    /**
     * Theme bridge: the DSH web UI writes its computed body background into
     * <meta name="theme-color">. We mirror that color onto the Android system bars
     * so the status/navigation bars blend with the page in both light and dark themes.
     */
    private final class ThemeBridge {
        @JavascriptInterface
        public void setTheme(String cssColor, String kind) {
            if ("login".equals(kind)) {
                final int loginColor = getColor(R.color.page_bg);
                prefs.edit().putInt(KEY_THEME_COLOR, loginColor).apply();
                runOnUiThread(() -> applySystemBars(loginColor));
                return;
            }
            final Integer color = parseCssColor(cssColor);
            if (color == null) {
                return;
            }
            if (prefs.getInt(KEY_THEME_COLOR, Integer.MIN_VALUE) != color
                    || prefs.getInt(KEY_DSH_COLOR, Integer.MIN_VALUE) != color) {
                prefs.edit()
                        .putInt(KEY_THEME_COLOR, color)
                        .putInt(KEY_DSH_COLOR, color)
                        .apply();
            }
            runOnUiThread(() -> applySystemBars(color));
        }
    }

    private static Integer parseCssColor(String cssColor) {
        if (cssColor == null) {
            return null;
        }
        String value = cssColor.trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            if (value.startsWith("#")) {
                String hex = value.substring(1);
                if (hex.length() == 3) {
                    hex = "" + hex.charAt(0) + hex.charAt(0)
                            + hex.charAt(1) + hex.charAt(1)
                            + hex.charAt(2) + hex.charAt(2);
                }
                if (hex.length() == 6) {
                    return Color.parseColor("#" + hex);
                }
                return null;
            }
            Matcher matcher = CSS_RGB.matcher(value);
            if (matcher.find()) {
                int r = clampColor(Math.round(Float.parseFloat(matcher.group(1))));
                int g = clampColor(Math.round(Float.parseFloat(matcher.group(2))));
                int b = clampColor(Math.round(Float.parseFloat(matcher.group(3))));
                return Color.rgb(r, g, b);
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private static int clampColor(int value) {
        return Math.max(0, Math.min(255, value));
    }

    /**
     * After the dsh-pocket login form succeeds it redirects to /?dsh-pocket-auth=1.
     * Apply the remembered DSH app theme immediately for that document so the bars
     * do not stay in the light login-page colors while the dark DSH page paints.
     */
    private void maybeApplyAfterLoginTheme(String url) {
        if (url != null && url.contains("dsh-pocket-auth=1") && prefs.contains(KEY_DSH_COLOR)) {
            applySystemBars(prefs.getInt(KEY_DSH_COLOR, getColor(R.color.page_bg)));
        }
    }

    private void applySystemBars(int color) {
        if (color == lastSystemBarColor) {
            return;
        }
        lastSystemBarColor = color;
        Window window = getWindow();
        window.setStatusBarColor(color);
        window.setNavigationBarColor(color);
        if (rootView != null) {
            rootView.setBackgroundColor(color);
        }
        // Keep the window/decor background in sync as well: while the IME animates
        // (adjustResize), any temporarily exposed strip would otherwise flash the
        // light theme windowBackground from styles.xml.
        window.getDecorView().setBackgroundColor(color);
        double luminance = (0.2126 * Color.red(color)
                + 0.7152 * Color.green(color)
                + 0.0722 * Color.blue(color)) / 255.0;
        boolean darkBackground = luminance < 0.5;
        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (darkBackground) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
        if (webView != null) {
            webView.setBackgroundColor(color);
        }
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
        markActive();
        themeProbeActive = false;
        if (webView != null) {
            webView.removeCallbacks(activityHeartbeat);
            webView.removeCallbacks(themeProbePump);
        }
        if (webView != null) {
            webView.onPause();
            CookieManager.getInstance().flush();
        }
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (ACTION_EDIT_SERVER.equals(intent.getAction())) {
            intent.setAction(null);
            if (currentUrl != null) {
                showSettingsDialog();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            webView.removeCallbacks(activityHeartbeat);
            webView.postDelayed(activityHeartbeat, 60_000L);
        }
        if (firstResume) {
            firstResume = false;
            return;
        }
        if (currentUrl != null && isIdleExpired()) {
            clearWebViewSession(() -> {
                markActive();
                int loginColor = getColor(R.color.page_bg);
                prefs.edit().putInt(KEY_THEME_COLOR, loginColor).apply();
                applySystemBars(loginColor);
                errorView.setVisibility(View.GONE);
                setupView.setVisibility(View.GONE);
                progressBar.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);
                Toast.makeText(this, "超过 1 天未使用，请重新输入访问密码", Toast.LENGTH_LONG).show();
                webView.clearHistory();
                loadUrl(currentUrl);
            });
        } else {
            markActive();
        }
    }

    @Override
    protected void onDestroy() {
        themeProbeActive = false;
        if (webView != null) {
            webView.removeCallbacks(themeProbePump);
            webView.removeCallbacks(activityHeartbeat);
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
