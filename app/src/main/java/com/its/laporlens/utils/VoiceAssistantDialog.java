package com.its.laporlens.utils;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.its.laporlens.R;
import com.its.laporlens.db.DbHelper;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Dialog asisten suara: tombol mic -> speech-to-text (teks muncul langsung) -> dijawab AiVoiceAssistant.
 */
public class VoiceAssistantDialog {

    public interface LocationProvider {
        Location getCurrentLocation();
    }

    public interface PermissionRequester {
        /** Minta izin RECORD_AUDIO; saat diberikan, panggil {@link VoiceAssistantDialog#startListening()}. */
        void requestRecordAudio();
    }

    private final Activity activity;
    private final LocationProvider locationProvider;
    private final PermissionRequester permissionRequester;

    private AlertDialog dialog;
    private SpeechRecognizer recognizer;
    private boolean listening = false;

    private TextView txtStatus, txtTranscript, txtAnswer;
    private MaterialButton btnMic;
    private EditText editText;
    private CheckBox chkSpeak;

    private TextToSpeech tts;
    private boolean ttsReady = false;

    public VoiceAssistantDialog(Activity activity, LocationProvider locationProvider, PermissionRequester requester) {
        this.activity = activity;
        this.locationProvider = locationProvider;
        this.permissionRequester = requester;
    }

    public void show() {
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_voice_assistant, null);
        txtStatus = view.findViewById(R.id.txtVoiceStatus);
        txtTranscript = view.findViewById(R.id.txtVoiceTranscript);
        txtAnswer = view.findViewById(R.id.txtVoiceAnswer);
        btnMic = view.findViewById(R.id.btnVoiceMic);
        editText = view.findViewById(R.id.editVoiceText);
        chkSpeak = view.findViewById(R.id.chkVoiceSpeak);
        chkSpeak.setOnCheckedChangeListener((b, checked) -> {
            if (!checked) stopSpeaking();
        });
        initTts();
        Button btnSend = view.findViewById(R.id.btnVoiceSend);

        btnMic.setOnClickListener(v -> {
            if (listening) stopListening(); else startListening();
        });
        btnSend.setOnClickListener(v -> submitTyped());
        editText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitTyped();
                return true;
            }
            return false;
        });

        dialog = new AlertDialog.Builder(activity).setView(view).create();
        dialog.setOnDismissListener(d -> {
            destroyRecognizer();
            shutdownTts();
        });
        dialog.show();
    }

    private void submitTyped() {
        String text = editText.getText().toString().trim();
        if (text.isEmpty()) return;
        editText.setText("");
        txtTranscript.setText(text);
        processQuestion(text);
    }

    public void startListening() {
        if (dialog == null || !dialog.isShowing()) return;
        stopSpeaking();
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            permissionRequester.requestRecordAudio();
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            txtStatus.setText("Pengenalan suara tidak tersedia di perangkat ini. Silakan ketik pertanyaan.");
            return;
        }

        destroyRecognizer();
        recognizer = SpeechRecognizer.createSpeechRecognizer(activity);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                txtStatus.setText("Mendengarkan... silakan bicara");
            }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {
                setListening(false);
                txtStatus.setText("Memproses...");
            }

            @Override
            public void onError(int error) {
                setListening(false);
                txtStatus.setText(errorMessage(error));
            }

            @Override
            public void onResults(Bundle results) {
                setListening(false);
                ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list == null || list.isEmpty()) {
                    txtStatus.setText("Suara tidak terdeteksi. Coba lagi.");
                    return;
                }
                String text = list.get(0);
                txtTranscript.setText(text);
                processQuestion(text);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                ArrayList<String> list = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list != null && !list.isEmpty()) {
                    txtTranscript.setText(list.get(0));
                }
            }

            @Override public void onEvent(int eventType, Bundle params) {}
        });

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);

        txtTranscript.setText("...");
        txtAnswer.setText("");
        setListening(true);
        recognizer.startListening(intent);
    }

    private void stopListening() {
        if (recognizer != null) recognizer.stopListening();
        setListening(false);
    }

    private void setListening(boolean value) {
        listening = value;
        if (btnMic != null) {
            btnMic.setText(value ? "Berhenti" : "Tekan & Bicara");
            if (value) {
                UiAnimHelper.startPulse(btnMic);
            } else {
                UiAnimHelper.stopPulse(btnMic);
            }
        }
    }

    private void processQuestion(String question) {
        txtStatus.setText("Mencari jawaban...");
        txtAnswer.setText("");
        java.util.List<com.its.laporlens.models.Report> reports = new DbHelper(activity).getAllReports();
        Location loc = locationProvider != null ? locationProvider.getCurrentLocation() : null;
        AiVoiceAssistant.ask(question, reports, loc, (answer, fromGemini) -> {
            if (dialog == null || !dialog.isShowing()) return;
            txtStatus.setText(fromGemini ? "Dijawab oleh Gemini AI" : "Jawaban dari data laporan (mode lokal)");
            txtAnswer.setText(answer);
            speak(answer);
        });
    }

    // ---------- Text-to-Speech ----------

    private void initTts() {
        ttsReady = false;
        tts = new TextToSpeech(activity.getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS && tts != null) {
                int r = tts.setLanguage(new Locale("id", "ID"));
                ttsReady = (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED);
                if (!ttsReady && chkSpeak != null) {
                    chkSpeak.setText("Suara Bahasa Indonesia belum terpasang di perangkat");
                }
            }
        });
    }

    private void speak(String answer) {
        if (!ttsReady || tts == null || chkSpeak == null || !chkSpeak.isChecked()) return;
        String spoken = answer
                .replace("•", ",")
                .replaceAll("\\n\\s*\\n", ". ")
                .replace("\n", ", ");
        tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "laporlens_answer");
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

    private void destroyRecognizer() {
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        listening = false;
    }

    private static String errorMessage(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "Suara tidak terdeteksi. Tekan mic dan coba lagi.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "Jaringan bermasalah untuk pengenalan suara. Coba lagi atau ketik pertanyaan.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "Izin mikrofon belum diberikan.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "Pengenal suara sedang sibuk. Coba lagi sebentar.";
            default:
                return String.format(Locale.US, "Gagal mengenali suara (kode %d). Silakan ketik pertanyaan.", error);
        }
    }
}
