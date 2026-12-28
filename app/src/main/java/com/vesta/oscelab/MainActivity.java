package com.vesta.oscelab;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.ValueCallback;
import android.view.View;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private static final int PICK_VIDEO = 41, REQ_AUDIO = 42;
    private WebView webView;
    private ValueCallback<Uri[]> fileCallback;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady = false, localRussianVoice = false;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        tts = new TextToSpeech(this, this);
        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setMediaPlaybackRequiresUserGesture(true);
        s.setAllowFileAccess(true); s.setAllowContentAccess(true);
        webView.addJavascriptInterface(new VestaBridge(), "VestaNative");
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("video/*");
                startActivityForResult(i, PICK_VIDEO); return true;
            }
        });
        setContentView(webView); webView.loadUrl("file:///android_asset/index.html");
    }

    @Override public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS || tts == null) return;
        int language = tts.setLanguage(new Locale("ru", "RU"));
        if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) return;
        if (Build.VERSION.SDK_INT >= 21) {
            Set<Voice> voices = tts.getVoices();
            if (voices != null) for (Voice voice : voices) {
                if (voice.getLocale() != null && "ru".equals(voice.getLocale().getLanguage()) && !voice.isNetworkConnectionRequired()) {
                    tts.setVoice(voice); localRussianVoice = true; break;
                }
            }
        }
        ttsReady = true;
        if (webView != null) webView.post(() -> webView.evaluateJavascript("window.vestaVoiceStatus && window.vestaVoiceStatus(" + (ttsReady && localRussianVoice) + ")", null));
    }

    private void startOfflineRecognition() {
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            js("window.vestaAsrResult && window.vestaAsrResult('', 'На устройстве нет доступного офлайн-распознавания. Установи офлайн-пакет русского языка.')"); return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO); return;
        }
        if (recognizer != null) recognizer.destroy();
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) { js("window.vestaListening && window.vestaListening(true)"); }
            @Override public void onBeginningOfSpeech() {} @Override public void onRmsChanged(float v) {}
            @Override public void onBufferReceived(byte[] b) {} @Override public void onEndOfSpeech() { js("window.vestaListening && window.vestaListening(false)"); }
            @Override public void onError(int e) { js("window.vestaListening && window.vestaListening(false)"); js("window.vestaAsrResult && window.vestaAsrResult('', 'Распознавание не удалось. Проверь офлайн-пакет русского языка.')"); }
            @Override public void onResults(Bundle b) {
                ArrayList<String> a = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                String value = a != null && !a.isEmpty() ? a.get(0) : "";
                js("window.vestaAsrResult && window.vestaAsrResult(" + quote(value) + ", '')");
            }
            @Override public void onPartialResults(Bundle b) {} @Override public void onEvent(int e, Bundle b) {}
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU"); i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false); i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        recognizer.startListening(i);
    }
    private String quote(String v) { if (v == null) v = ""; return "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("<", "\\u003c") + "\""; }
    private void js(String code) { if (webView != null) webView.post(() -> webView.evaluateJavascript(code, null)); }

    private class VestaBridge {
        @JavascriptInterface public void listen() { runOnUiThread(() -> startOfflineRecognition()); }
        @JavascriptInterface public void speak(String text) { runOnUiThread(() -> {
            if (ttsReady && localRussianVoice && tts != null && text != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vesta-" + System.currentTimeMillis());
            else js("window.vestaTtsUnavailable && window.vestaTtsUnavailable()");
        }); }
        @JavascriptInterface public boolean hasOfflineAsr() { return Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(MainActivity.this); }
        @JavascriptInterface public boolean hasOfflineTts() { return ttsReady && localRussianVoice; }
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == REQ_AUDIO && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) startOfflineRecognition();
        else if (request == REQ_AUDIO) js("window.vestaAsrResult && window.vestaAsrResult('', 'Доступ к микрофону не предоставлен.')");
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_VIDEO && fileCallback != null) {
            Uri[] value = result == RESULT_OK && data != null && data.getData() != null ? new Uri[]{data.getData()} : null;
            fileCallback.onReceiveValue(value); fileCallback = null;
        }
    }
    @Override public void onBackPressed() { if (webView != null && webView.canGoBack()) webView.goBack(); else super.onBackPressed(); }
    @Override protected void onDestroy() {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        if (webView != null) { webView.removeJavascriptInterface("VestaNative"); webView.destroy(); }
        super.onDestroy();
    }
}
