package com.its.laporlens.activities;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.google.android.material.button.MaterialButton;
import com.its.laporlens.R;
import com.its.laporlens.db.DbHelper;
import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.GpsHelper;
import com.its.laporlens.utils.AiVoiceAssistant;
import com.its.laporlens.utils.UiAnimHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Chatbot AI LaporLens dengan input Sensor Mikrofon (Speech-to-Text) + Text-to-Speech.
 * Dapat ditanya secara kontekstual: "di sekitarku ada laporan apa?", "berikan aku laporan hari ini",
 * "berikan aku laporan mengenai kursi rusak", dll.
 */
public class AiChatbotActivity extends AppCompatActivity {

    private static final String[] QUICK_PROMPTS = {
            "Di sekitarku ada laporan apa?",
            "Berikan aku laporan hari ini",
            "Buatkan laporan kursi rusak di kelas",
            "Laporan mengenai jendela rusak",
            "Laporan darurat"
    };

    private DbHelper db;
    private GpsHelper gpsHelper;
    private Location currentLocation;

    private ScrollView scrollChat;
    private LinearLayout layoutChatMessages;
    private LinearLayout layoutQuickPrompts;
    private View layoutListeningBanner;
    private View imgListeningMic;
    private TextView txtLiveTranscript;
    private TextView btnToggleTts;
    private EditText editChatInput;
    private MaterialButton btnChatMic;

    private SpeechRecognizer recognizer;
    private boolean isListening = false;
    private boolean userRequestedStop = false;
    private boolean isAutoFinalizeScheduled = false;
    private final StringBuilder accumulatedSpeech = new StringBuilder();
    private String latestPartialText = "";
    private final Handler speechHandler = new Handler(Looper.getMainLooper());
    private static final long SILENCE_SEND_DELAY_MS = 2800L;
    private final Runnable autoFinalizeSpeechRunnable = this::finalizeAndSendSpeech;

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean ttsEnabled = true;

    private final ActivityResultLauncher<String> micPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            granted -> {
                if (granted) {
                    startListening();
                } else {
                    Toast.makeText(this, "Izin mikrofon diperlukan untuk bicara (atau ketik pertanyaan)", Toast.LENGTH_LONG).show();
                }
            }
    );

    private final ActivityResultLauncher<String[]> locationPermLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            results -> {
                Boolean fine = results.get(Manifest.permission.ACCESS_FINE_LOCATION);
                Boolean coarse = results.get(Manifest.permission.ACCESS_COARSE_LOCATION);
                if (Boolean.TRUE.equals(fine) || Boolean.TRUE.equals(coarse)) {
                    gpsHelper.start();
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_chatbot);

        db = new DbHelper(this);

        scrollChat = findViewById(R.id.scrollChat);
        layoutChatMessages = findViewById(R.id.layoutChatMessages);
        layoutQuickPrompts = findViewById(R.id.layoutQuickPrompts);
        layoutListeningBanner = findViewById(R.id.layoutListeningBanner);
        imgListeningMic = findViewById(R.id.imgListeningMic);
        txtLiveTranscript = findViewById(R.id.txtLiveTranscript);
        btnToggleTts = findViewById(R.id.btnToggleTts);
        editChatInput = findViewById(R.id.editChatInput);
        btnChatMic = findViewById(R.id.btnChatMic);

        findViewById(R.id.btnBackChat).setOnClickListener(v -> finish());
        findViewById(R.id.btnChatSend).setOnClickListener(v -> submitTypedMessage());
        btnChatMic.setOnClickListener(v -> {
            if (isListening) {
                finalizeAndSendSpeech();
            } else {
                startListening();
            }
        });

        btnToggleTts.setOnClickListener(v -> {
            ttsEnabled = !ttsEnabled;
            btnToggleTts.setText(ttsEnabled ? "Suara: ON" : "Suara: OFF");
            if (!ttsEnabled) stopSpeaking();
        });

        editChatInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitTypedMessage();
                return true;
            }
            return false;
        });

        setupQuickPromptChips();
        setupGps();
        initTts();

        addWelcomeBubbleWithShortcuts();
    }

    private void addWelcomeBubbleWithShortcuts() {
        float d = getResources().getDisplayMetrics().density;

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.START);
        LinearLayout.LayoutParams wrapParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wrapParams.bottomMargin = Math.round(12 * d);
        wrapParams.rightMargin = Math.round(24 * d);
        wrapper.setLayoutParams(wrapParams);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_bubble_ai);
        card.setPadding(Math.round(14 * d), Math.round(12 * d), Math.round(14 * d), Math.round(12 * d));

        TextView label = new TextView(this);
        label.setText("LaporLens AI");
        label.setTextSize(11f);
        label.setTypeface(ResourcesCompat.getFont(this, R.font.poppins_bold));
        label.setTextColor(ContextCompat.getColor(this, R.color.primary));
        card.addView(label);

        TextView body = new TextView(this);
        body.setText("Halo! Saya LaporLens AI. Tekan tombol mikrofon di bawah untuk bicara, ketik pertanyaanmu, atau pilih shortcut cepat:");
        body.setTextSize(13.5f);
        body.setTextColor(ContextCompat.getColor(this, R.color.textPrimary));
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyParams.topMargin = Math.round(4 * d);
        bodyParams.bottomMargin = Math.round(10 * d);
        body.setLayoutParams(bodyParams);
        card.addView(body);

        String[] shortcuts = {
                "Di sekitarku ada laporan apa?",
                "Berikan aku laporan hari ini",
                "Laporan mengenai kursi rusak",
                "Tolong buatkan laporan, AC di ruang IF-105 bocor"
        };

        for (String prompt : shortcuts) {
            MaterialButton btn = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            btn.setText(prompt);
            btn.setAllCaps(false);
            btn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            btn.setTextSize(12.5f);
            btn.setTextColor(ContextCompat.getColor(this, R.color.primary));
            btn.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.border)));
            btn.setStrokeWidth(Math.round(1 * d));
            btn.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.primary_soft)));
            btn.setCornerRadius(Math.round(12 * d));
            btn.setInsetTop(0);
            btn.setInsetBottom(0);
            btn.setPadding(Math.round(12 * d), Math.round(8 * d), Math.round(12 * d), Math.round(8 * d));

            LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            btnParams.bottomMargin = Math.round(6 * d);
            btn.setLayoutParams(btnParams);

            UiAnimHelper.attachHoverEffect(btn);
            btn.setOnClickListener(v -> sendUserQuestion(prompt));
            card.addView(btn);
        }

        wrapper.addView(card);
        layoutChatMessages.addView(wrapper);
        UiAnimHelper.animateEntrance(wrapper);
        scrollToBottom();
    }

    private void setupQuickPromptChips() {
        layoutQuickPrompts.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int padH = Math.round(12 * d);
        int padV = Math.round(7 * d);
        int marginEnd = Math.round(8 * d);

        for (String prompt : QUICK_PROMPTS) {
            TextView chip = new TextView(this);
            chip.setText(prompt);
            chip.setTextSize(12f);
            chip.setTextColor(ContextCompat.getColor(this, R.color.primary));
            chip.setBackgroundResource(R.drawable.bg_pill_soft);
            chip.setPadding(padH, padV, padH, padV);

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            params.setMarginEnd(marginEnd);
            chip.setLayoutParams(params);

            chip.setOnClickListener(v -> sendUserQuestion(prompt));
            UiAnimHelper.attachHoverEffect(chip);
            layoutQuickPrompts.addView(chip);
        }
    }

    private void setupGps() {
        gpsHelper = new GpsHelper(this);
        gpsHelper.setListener(new GpsHelper.LocationUpdateListener() {
            @Override
            public void onLocationUpdated(Location location, boolean isMock) {
                if (location != null) currentLocation = location;
            }

            @Override
            public void onProviderStatusChanged(String statusMessage) {}
        });

        if (!gpsHelper.hasLocationPermission()) {
            locationPermLauncher.launch(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (gpsHelper != null && gpsHelper.hasLocationPermission()) {
            gpsHelper.start();
            Location last = gpsHelper.getLastLocation();
            if (last != null) currentLocation = last;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (gpsHelper != null) gpsHelper.stop();
        stopListening();
        stopSpeaking();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        speechHandler.removeCallbacksAndMessages(null);
        destroyRecognizer();
        shutdownTts();
    }

    private void submitTypedMessage() {
        String text = editChatInput.getText() != null ? editChatInput.getText().toString().trim() : "";
        if (text.isEmpty()) return;
        editChatInput.setText("");
        sendUserQuestion(text);
    }

    private void sendUserQuestion(String question) {
        stopSpeaking();
        addUserBubble(question);

        if (AiVoiceAssistant.isCreateReportIntent(question)) {
            View typingView = addAiBubble("Sedang menyusun draf laporan dari ucapanmu...", "LaporLens AI", null);
            AiVoiceAssistant.generateReportDraft(question, (draft, message, fromGemini) -> {
                if (isFinishing() || isDestroyed()) return;
                layoutChatMessages.removeView(typingView);
                addAiBubble(message, fromGemini ? "Gemini AI" : "LaporLens AI", draft);
                speak("Draf laporan sudah siap. Judulnya " + draft.title + ", kategori " + draft.category
                        + ", urgensi " + draft.urgency + ". Tekan tombol isi ke form laporan untuk melanjutkan.");
            });
            return;
        }

        View typingView = addAiBubble("Sedang mencari informasi laporan...", "LaporLens AI", null);

        List<Report> reports = db.getAllReports();
        Location loc = currentLocation != null ? currentLocation
                : (gpsHelper != null ? gpsHelper.getLastLocation() : null);

        AiVoiceAssistant.ask(question, reports, loc, (answer, fromGemini) -> {
            if (isFinishing() || isDestroyed()) return;
            layoutChatMessages.removeView(typingView);
            addAiBubble(answer, fromGemini ? "Gemini AI" : "LaporLens AI", null);
            speak(answer);
        });
    }

    private void addUserBubble(String text) {
        float d = getResources().getDisplayMetrics().density;

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.END);
        LinearLayout.LayoutParams wrapParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wrapParams.bottomMargin = Math.round(10 * d);
        wrapParams.leftMargin = Math.round(48 * d);
        wrapper.setLayoutParams(wrapParams);

        TextView bubble = new TextView(this);
        bubble.setText(text);
        bubble.setTextSize(13.5f);
        bubble.setTextColor(ContextCompat.getColor(this, R.color.textOnPrimary));
        bubble.setBackgroundResource(R.drawable.bg_bubble_user);
        bubble.setPadding(Math.round(14 * d), Math.round(10 * d), Math.round(14 * d), Math.round(10 * d));
        wrapper.addView(bubble);

        layoutChatMessages.addView(wrapper);
        UiAnimHelper.animateEntrance(wrapper);
        scrollToBottom();
    }

    private View addAiBubble(String text, String senderLabel, AiVoiceAssistant.ReportDraft draft) {
        float d = getResources().getDisplayMetrics().density;

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.START);
        LinearLayout.LayoutParams wrapParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wrapParams.bottomMargin = Math.round(12 * d);
        wrapParams.rightMargin = Math.round(36 * d);
        wrapper.setLayoutParams(wrapParams);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_bubble_ai);
        card.setPadding(Math.round(14 * d), Math.round(10 * d), Math.round(14 * d), Math.round(10 * d));

        TextView label = new TextView(this);
        label.setText(senderLabel);
        label.setTextSize(11f);
        label.setTypeface(ResourcesCompat.getFont(this, R.font.poppins_bold));
        label.setTextColor(ContextCompat.getColor(this, R.color.primary));
        card.addView(label);

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextSize(13.5f);
        body.setTextColor(ContextCompat.getColor(this, R.color.textPrimary));
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyParams.topMargin = Math.round(4 * d);
        body.setLayoutParams(bodyParams);
        card.addView(body);

        if (draft != null) {
            MaterialButton btnFillForm = new MaterialButton(this);
            btnFillForm.setText("Isi ke Form Laporan");
            btnFillForm.setAllCaps(false);
            btnFillForm.setTextSize(13f);
            btnFillForm.setCornerRadius(Math.round(12 * d));
            btnFillForm.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.success)));
            LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            btnParams.topMargin = Math.round(10 * d);
            btnFillForm.setLayoutParams(btnParams);
            UiAnimHelper.attachHoverEffect(btnFillForm);
            btnFillForm.setOnClickListener(v -> {
                stopSpeaking();
                Intent i = new Intent(AiChatbotActivity.this, CreateReportActivity.class);
                i.putExtra(CreateReportActivity.EXTRA_DRAFT_TITLE, draft.title);
                i.putExtra(CreateReportActivity.EXTRA_DRAFT_CATEGORY, draft.category);
                i.putExtra(CreateReportActivity.EXTRA_DRAFT_URGENCY, draft.urgency);
                i.putExtra(CreateReportActivity.EXTRA_DRAFT_DESC, draft.description);
                startActivity(i);
            });
            card.addView(btnFillForm);
        }

        wrapper.addView(card);
        layoutChatMessages.addView(wrapper);
        UiAnimHelper.animateEntrance(wrapper);
        scrollToBottom();
        return wrapper;
    }

    private void scrollToBottom() {
        scrollChat.post(() -> scrollChat.fullScroll(View.FOCUS_DOWN));
    }

    // ---------- Sensor Mikrofon (Speech-to-Text) ----------

    private void startListening() {
        stopSpeaking();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Pengenalan suara tidak tersedia di perangkat ini. Silakan ketik pertanyaan.", Toast.LENGTH_LONG).show();
            return;
        }

        speechHandler.removeCallbacksAndMessages(null);
        isAutoFinalizeScheduled = false;
        accumulatedSpeech.setLength(0);
        latestPartialText = "";
        userRequestedStop = false;

        txtLiveTranscript.setText("Menyiapkan mikrofon...");
        setListeningUi(true);
        beginSpeechSession();
    }

    private void beginSpeechSession() {
        if (userRequestedStop || isFinishing() || isDestroyed()) return;

        destroyRecognizer();
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                if (accumulatedSpeech.length() == 0) {
                    txtLiveTranscript.setText("Mendengarkan... silakan bicara (ketuk mic lagi untuk kirim)");
                }
            }

            @Override
            public void onBeginningOfSpeech() {
                // Pengguna mulai/melanjutkan bicara -> batalkan timer kirim otomatis!
                speechHandler.removeCallbacks(autoFinalizeSpeechRunnable);
                isAutoFinalizeScheduled = false;
            }

            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}

            @Override
            public void onError(int error) {
                if (userRequestedStop) return;
                // Jika sudah ada kalimat tersimpan dan error karena jeda diam, tetap buka mic sambil menunggu timer kirim selesai
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    if (accumulatedSpeech.length() > 0 || !latestPartialText.isEmpty()) {
                        if (!isAutoFinalizeScheduled) {
                            scheduleAutoFinalize();
                        }
                        speechHandler.postDelayed(() -> {
                            if (!userRequestedStop && isListening) beginSpeechSession();
                        }, 200L);
                    } else {
                        setListeningUi(false);
                        destroyRecognizer();
                        Toast.makeText(AiChatbotActivity.this, "Suara tidak terdeteksi, coba tekan mic lagi.", Toast.LENGTH_SHORT).show();
                    }
                } else if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                    speechHandler.postDelayed(() -> {
                        if (!userRequestedStop && isListening) beginSpeechSession();
                    }, 300L);
                } else {
                    if (accumulatedSpeech.length() > 0 || !latestPartialText.isEmpty()) {
                        finalizeAndSendSpeech();
                    } else {
                        setListeningUi(false);
                        destroyRecognizer();
                        Toast.makeText(AiChatbotActivity.this, "Gagal mengenali suara (kode " + error + "). Silakan ketik pertanyaan.", Toast.LENGTH_SHORT).show();
                    }
                }
            }

            @Override
            public void onResults(Bundle results) {
                if (userRequestedStop) return;
                ArrayList<String> list = results != null
                        ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                if (list != null && !list.isEmpty()) {
                    String chunk = list.get(0).trim();
                    if (!chunk.isEmpty()) {
                        if (accumulatedSpeech.length() > 0) accumulatedSpeech.append(" ");
                        accumulatedSpeech.append(chunk);
                    }
                }
                latestPartialText = "";
                updateLiveTranscriptDisplay();

                // Jangan langsung kirim saat jeda napas! Mulai hitung mundur 2.8 detik & lanjut dengar
                scheduleAutoFinalize();
                speechHandler.postDelayed(() -> {
                    if (!userRequestedStop && isListening) {
                        beginSpeechSession();
                    }
                }, 150L);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                if (userRequestedStop) return;
                ArrayList<String> list = partialResults != null
                        ? partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                if (list != null && !list.isEmpty()) {
                    String partial = list.get(0).trim();
                    if (!partial.isEmpty()) {
                        // Masih berbicara -> tunda kirim otomatis
                        speechHandler.removeCallbacks(autoFinalizeSpeechRunnable);
                        isAutoFinalizeScheduled = false;
                        latestPartialText = partial;
                        updateLiveTranscriptDisplay();
                    }
                }
            }

            @Override public void onEvent(int eventType, Bundle params) {}
        });

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 4000L);

        recognizer.startListening(intent);
    }

    private void updateLiveTranscriptDisplay() {
        StringBuilder preview = new StringBuilder();
        if (accumulatedSpeech.length() > 0) {
            preview.append(accumulatedSpeech);
        }
        if (!latestPartialText.isEmpty()) {
            if (preview.length() > 0) preview.append(" ");
            preview.append(latestPartialText);
        }
        if (preview.length() > 0) {
            txtLiveTranscript.setText("\"" + preview + "\"  (ketuk mic untuk kirim)");
        }
    }

    private void scheduleAutoFinalize() {
        speechHandler.removeCallbacks(autoFinalizeSpeechRunnable);
        isAutoFinalizeScheduled = true;
        speechHandler.postDelayed(autoFinalizeSpeechRunnable, SILENCE_SEND_DELAY_MS);
    }

    private void finalizeAndSendSpeech() {
        speechHandler.removeCallbacksAndMessages(null);
        isAutoFinalizeScheduled = false;
        userRequestedStop = true;
        setListeningUi(false);
        destroyRecognizer();

        StringBuilder full = new StringBuilder(accumulatedSpeech.toString().trim());
        if (!latestPartialText.isEmpty()) {
            if (full.length() > 0) full.append(" ");
            full.append(latestPartialText.trim());
        }
        accumulatedSpeech.setLength(0);
        latestPartialText = "";

        String finalQuestion = full.toString().trim();
        if (!finalQuestion.isEmpty()) {
            sendUserQuestion(finalQuestion);
        }
    }

    private void stopListening() {
        speechHandler.removeCallbacksAndMessages(null);
        isAutoFinalizeScheduled = false;
        userRequestedStop = true;
        accumulatedSpeech.setLength(0);
        latestPartialText = "";
        destroyRecognizer();
        setListeningUi(false);
    }

    private void setListeningUi(boolean active) {
        isListening = active;
        layoutListeningBanner.setVisibility(active ? View.VISIBLE : View.GONE);
        if (active) {
            btnChatMic.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.danger)));
            UiAnimHelper.startPulse(btnChatMic);
            UiAnimHelper.startPulse(imgListeningMic);
        } else {
            btnChatMic.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.primary)));
            UiAnimHelper.stopPulse(btnChatMic);
            UiAnimHelper.stopPulse(imgListeningMic);
        }
    }

    private void destroyRecognizer() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
                recognizer.destroy();
            } catch (Exception ignored) {}
            recognizer = null;
        }
    }

    // ---------- Text-to-Speech ----------

    private void initTts() {
        ttsReady = false;
        tts = new TextToSpeech(getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS && tts != null) {
                int r = tts.setLanguage(new Locale("id", "ID"));
                ttsReady = (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED);
            }
        });
    }

    private void speak(String answer) {
        if (!ttsEnabled || !ttsReady || tts == null || answer == null) return;
        String spoken = answer
                .replace("•", ",")
                .replaceAll("\\n\\s*\\n", ". ")
                .replace("\n", ", ");
        tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "laporlens_chat");
    }

    private void stopSpeaking() {
        if (tts != null) tts.stop();
    }

    private void shutdownTts() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        ttsReady = false;
    }
}
