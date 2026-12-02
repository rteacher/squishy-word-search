package com.classgames.squishywordsearch;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.webkit.WebViewClient;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import android.content.Intent;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;
import java.util.Locale;
import android.content.SharedPreferences;
import android.util.DisplayMetrics;
import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.RequestConfiguration;
import com.google.android.gms.ads.appopen.AppOpenAd;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

public class MainActivity extends Activity {
    private WebView web;
    private TextToSpeech tts;
    private volatile boolean ready;
    private boolean pageReady;
    private String pendingRoom;
    private AlertDialog exitDialog;

    /* Reklam birimi kimlikleri build.gradle'dan gelir: debug = Google test reklamları, release = gerçek reklamlar */
    private String audience;              // "child" (<13), "teen" (13-17), "adult" (18+)
    private boolean adsRequested, mobileAdsReady;
    private ConsentInformation consent;
    private volatile InterstitialAd interstitial;
    private volatile RewardedAd rewarded;
    private boolean interstitialLoading, rewardedLoading;
    private AdView banner;
    private FrameLayout bannerBox;
    private long started;
    private int launches;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFFFFF6D8);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(),
                        i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
                return i.consumeSystemWindowInsets();
            }
        });
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.getSettings().setAllowFileAccess(false);
        web.addJavascriptInterface(new Speech(), "AndroidTTS");
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(web, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        bannerBox = new FrameLayout(this);
        column.addView(bannerBox, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(column);
        final View splash = makeSplash();
        root.addView(splash);
        setContentView(root);
        started = System.currentTimeMillis();
        SharedPreferences prefs = getSharedPreferences("squishy", MODE_PRIVATE);
        launches = prefs.getInt("launches", 0) + 1;
        prefs.edit().putInt("launches", launches).apply();
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                joinPending();
                long wait = Math.max(0, 1600 - (System.currentTimeMillis() - started));
                splash.postDelayed(new Runnable() {
                    public void run() {
                        splash.animate().alpha(0f).setDuration(300).withEndAction(new Runnable() {
                            public void run() { splash.setVisibility(View.GONE); }
                        });
                    }
                }, wait);
            }
        });
        if (state == null) readLink(getIntent());
        registerBack();
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS) {
                    tts.setLanguage(Locale.UK);
                    tts.setSpeechRate(0.8f);
                    ready = true;
                }
            }
        });
        web.loadUrl("file:///android_asset/index.html");
    }

    /* ---------- Reklamlar ---------- */

    /* Oyun yaş ekranından sonra (veya kayıtlı yıldan) çağırır. Yaş bilinmeden hiçbir reklam isteği yapılmaz. */
    private void startAds(String who) {
        if (adsRequested) return;
        adsRequested = true;
        audience = who;
        RequestConfiguration.Builder rc = MobileAds.getRequestConfiguration().toBuilder();
        if ("child".equals(who)) {
            rc.setTagForChildDirectedTreatment(RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_TRUE)
              .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_G);
        } else if ("teen".equals(who)) {
            rc.setTagForChildDirectedTreatment(RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE)
              .setTagForUnderAgeOfConsent(RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE)
              .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_PG);
        } else {
            rc.setTagForChildDirectedTreatment(RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE)
              .setTagForUnderAgeOfConsent(RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE)
              .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_T);
        }
        MobileAds.setRequestConfiguration(rc.build());
        if ("child".equals(who)) { initMobileAds(); return; }
        /* AB/İngiltere vb. için rıza formu (AdMob > Gizlilik ve mesajlaşma'daki mesaj) */
        consent = UserMessagingPlatform.getConsentInformation(this);
        ConsentRequestParameters params = new ConsentRequestParameters.Builder()
                .setTagForUnderAgeOfConsent("teen".equals(who)).build();
        consent.requestConsentInfoUpdate(this, params,
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(this, formError -> {
                    if (consent.canRequestAds()) initMobileAds();
                }),
                requestError -> { if (consent.canRequestAds()) initMobileAds(); });
        if (consent.canRequestAds()) initMobileAds();
    }

    private void initMobileAds() {
        if (mobileAdsReady) return;
        mobileAdsReady = true;
        new Thread(() -> MobileAds.initialize(this, status -> runOnUiThread(() -> {
            loadInterstitial();
            loadRewarded();
            if ("adult".equals(audience)) { showBanner(); loadAppOpen(); }
        }))).start();
    }

    private void loadInterstitial() {
        if (interstitialLoading || interstitial != null || isFinishing()) return;
        interstitialLoading = true;
        InterstitialAd.load(this, BuildConfig.AD_INTERSTITIAL, new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
            @Override
            public void onAdLoaded(InterstitialAd ad) {
                interstitialLoading = false;
                ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                    @Override
                    public void onAdDismissedFullScreenContent() { done("adClosed()"); loadInterstitial(); }

                    @Override
                    public void onAdFailedToShowFullScreenContent(AdError e) { done("adClosed()"); loadInterstitial(); }
                });
                interstitial = ad;
            }

            @Override
            public void onAdFailedToLoad(LoadAdError e) {
                interstitialLoading = false;
                web.postDelayed(MainActivity.this::loadInterstitial, 60000);
            }
        });
    }

    private void loadRewarded() {
        if (rewardedLoading || rewarded != null || isFinishing()) return;
        rewardedLoading = true;
        RewardedAd.load(this, BuildConfig.AD_REWARDED, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
            @Override
            public void onAdLoaded(RewardedAd ad) {
                rewardedLoading = false;
                ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                    @Override
                    public void onAdDismissedFullScreenContent() { done("rewardClosed()"); loadRewarded(); }

                    @Override
                    public void onAdFailedToShowFullScreenContent(AdError e) { done("rewardClosed()"); loadRewarded(); }
                });
                rewarded = ad;
            }

            @Override
            public void onAdFailedToLoad(LoadAdError e) {
                rewardedLoading = false;
                web.postDelayed(MainActivity.this::loadRewarded, 60000);
            }
        });
    }

    /* Yalnızca yetişkinler: ekranın en altında uyarlanabilir banner */
    private void showBanner() {
        if (banner != null) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int widthDp = (int) (dm.widthPixels / dm.density);
        banner = new AdView(this);
        banner.setAdUnitId(BuildConfig.AD_BANNER);
        banner.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this, widthDp));
        bannerBox.addView(banner);
        banner.loadAd(new AdRequest.Builder().build());
    }

    /* Yalnızca yetişkinler, ikinci açılıştan itibaren, sadece açılış ekranı sırasında (oyunu bölmez) */
    private void loadAppOpen() {
        if (launches < 2) return;
        AppOpenAd.load(this, BuildConfig.AD_APP_OPEN, new AdRequest.Builder().build(), new AppOpenAd.AppOpenAdLoadCallback() {
            @Override
            public void onAdLoaded(AppOpenAd ad) {
                if (isFinishing() || System.currentTimeMillis() - started > 4500) return;
                ad.show(MainActivity.this);
            }

            @Override
            public void onAdFailedToLoad(LoadAdError e) { }
        });
    }

    private void done(String js) { web.evaluateJavascript(js, null); }

    private View makeSplash() {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(0xFFFFF6D8);
        box.setClickable(true);
        ImageView icon = new ImageView(this);
        icon.setImageResource(getApplicationInfo().icon);
        box.addView(icon, new LinearLayout.LayoutParams((int) (140 * dp), (int) (140 * dp)));
        TextView title = new TextView(this);
        title.setText("Squishy Word Search");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(0xFF5A3B12);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, (int) (20 * dp), 0, 0);
        box.addView(title);
        return box;
    }

    /* squishyws://join/123456 */
    private void readLink(Intent intent) {
        Uri uri = intent == null ? null : intent.getData();
        if (uri == null || !"squishyws".equals(uri.getScheme()) || !"join".equals(uri.getHost())) return;
        String code = uri.getLastPathSegment();
        if (code != null && code.matches("[0-9]{6}")) pendingRoom = code;
    }

    private void joinPending() {
        if (!pageReady || pendingRoom == null) return;
        web.evaluateJavascript("joinRoom('" + pendingRoom + "')", null);
        pendingRoom = null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        readLink(intent);
        joinPending();
    }

    private void confirmExit() {
        if (isFinishing() || (exitDialog != null && exitDialog.isShowing())) return;
        exitDialog = new AlertDialog.Builder(this)
                .setTitle("Are you sure?")
                .setMessage("Do you want to quit? Let's play a little more!")
                .setPositiveButton("Keep playing 🧈", null)
                .setNegativeButton("Quit", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { finish(); }
                })
                .show();
    }

    @Override
    public void onBackPressed() { confirmExit(); }

    /* Android 13+ geri hareketi; derleme SDK'sı eski olduğu için yansıma ile */
    private void registerBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            Class<?> type = Class.forName("android.window.OnBackInvokedCallback");
            Object callback = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, new InvocationHandler() {
                public Object invoke(Object proxy, Method method, Object[] args) {
                    if ("onBackInvoked".equals(method.getName())) confirmExit();
                    else if ("equals".equals(method.getName())) return proxy == args[0];
                    else if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                    else if ("toString".equals(method.getName())) return "BackCallback";
                    return null;
                }
            });
            Object dispatcher = Activity.class.getMethod("getOnBackInvokedDispatcher").invoke(this);
            Class.forName("android.window.OnBackInvokedDispatcher")
                    .getMethod("registerOnBackInvokedCallback", int.class, type)
                    .invoke(dispatcher, 0, callback);
        } catch (Exception e) {
            android.util.Log.w("Squishy", "Back callback unavailable", e);
        }
    }

    private class Speech {
        @JavascriptInterface
        public void share(String text) {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(send, null));
        }

        @JavascriptInterface
        public void setAudience(String who) {
            if (!"child".equals(who) && !"teen".equals(who) && !"adult".equals(who)) return;
            runOnUiThread(() -> startAds(who));
        }

        /* Oyun yalnızca iki bölüm arasında çağırır. Reklam hazır değilse false döner, oyun devam eder. */
        @JavascriptInterface
        public boolean showAd() {
            final InterstitialAd ad = interstitial;
            if (ad == null) return false;
            interstitial = null;
            runOnUiThread(() -> { if (ready) tts.stop(); ad.show(MainActivity.this); });
            return true;
        }

        /* Kullanıcı "Watch ad" / "Bonus squishy" düğmesine kendisi bastığında (isteğe bağlı ödüllü reklam) */
        @JavascriptInterface
        public boolean showRewarded() {
            final RewardedAd ad = rewarded;
            if (ad == null) return false;
            rewarded = null;
            runOnUiThread(() -> {
                if (ready) tts.stop();
                ad.show(MainActivity.this, reward -> done("rewardEarned()"));
            });
            return true;
        }

        @JavascriptInterface
        public boolean privacyRequired() {
            return consent != null && consent.getPrivacyOptionsRequirementStatus()
                    == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
        }

        @JavascriptInterface
        public void privacyOptions() {
            runOnUiThread(() -> UserMessagingPlatform.showPrivacyOptionsForm(MainActivity.this, e -> { }));
        }

        @JavascriptInterface
        public void say(String word) {
            if (ready) tts.speak(word, TextToSpeech.QUEUE_FLUSH, null, "word");
        }
    }

    @Override
    protected void onPause() { super.onPause(); web.onPause(); if (banner != null) banner.pause(); if (ready) tts.stop(); }

    @Override
    protected void onResume() { super.onResume(); web.onResume(); if (banner != null) banner.resume(); }

    @Override
    protected void onDestroy() { if (banner != null) banner.destroy(); if (tts != null) tts.shutdown(); web.destroy(); super.onDestroy(); }
}
