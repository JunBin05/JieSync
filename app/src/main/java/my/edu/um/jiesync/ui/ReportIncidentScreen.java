package my.edu.um.jiesync.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.ai.AiTriageService;
import my.edu.um.jiesync.data.DataManager;

public class ReportIncidentScreen extends Fragment {

    private static final String ARG_PRESELECTED_BUILDING = "preselected_building";
    private static final String PREFS_NAME = "jiesync_offline_drafts";
    private static final String KEY_HAS_DRAFT = "has_draft";
    private static final String KEY_BUILDING = "building";
    private static final String KEY_BLOCK = "block";
    private static final String KEY_FLOOR = "floor";
    private static final String KEY_STALL = "stall";
    private static final String KEY_FAULT_INDEX = "fault_index";
    private static final String KEY_CUSTOM_ISSUE = "custom_issue";
    private static final String KEY_PHOTO_COUNT = "photo_count";
    private static final String KEY_NOTES = "notes";

    private static final int MAX_PHOTOS = 3;
    private static final int FAULT_OTHER_INDEX = 4;

    private static final String[] BUILDINGS = {"KK10", "KK12", "KK8", "KK7", "KK6", "KK4", "KK1", "FSKTM", "Faculty of Engineering", "Faculty of Science", "DTC", "Main Library"};
    private static final String[] BLOCKS = {"Block A", "Block B", "Block C", "Block D"};
    private static final String[] FLOORS = {"Ground Floor", "Level 1", "Level 2", "Level 3"};
    private static final String[] STALLS = {"Male Stall 1", "Male Stall 2", "Male Stall 3", "Female Stall 1", "Female Stall 2", "OKU Restroom"};
    private static final String[] PHOTO_SOURCES = {"Take Photo with Camera", "Choose Photo from Gallery", "Use Sample Leak Photo"};
    private static final String[] QR_PRESETS = {
            "KK10 • Block B • Ground Floor • Male Stall 2",
            "FSKTM • Block A • Level 1 • Female Stall 1",
            "Faculty of Engineering • Block E • Level 2 • Male Stall 1",
            "KK12 • Block A • Level 2 • Male Stall 4"
    };

    public static ReportIncidentScreen newInstance(@Nullable String preselectedBuilding) {
        ReportIncidentScreen fragment = new ReportIncidentScreen();
        if (preselectedBuilding != null && !preselectedBuilding.trim().isEmpty()) {
            Bundle args = new Bundle();
            args.putString(ARG_PRESELECTED_BUILDING, preselectedBuilding.trim());
            fragment.setArguments(args);
        }
        return fragment;
    }

    private String selectedBuilding = null;
    private String selectedBlock = null;
    private String selectedFloor = null;
    private String selectedStall = null;
    private int selectedFaultIndex = 0;
    private int attachedPhotoCount = 0;
    private boolean hasVoiceAttached = false;
    private final List<Uri> capturedPhotoUris = new ArrayList<>();
    private Uri pendingCameraUri = null;
    private boolean replacingPrimaryPhoto = false;

    private final ActivityResultLauncher<Uri> takePictureLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (!isAdded()) return;
                if (Boolean.TRUE.equals(success) && pendingCameraUri != null) {
                    onPhotoAcquired(pendingCameraUri);
                } else {
                    GlassBanner.show(getActivity(), "Camera capture cancelled");
                }
                pendingCameraUri = null;
            });

    private final ActivityResultLauncher<String> pickGalleryLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (!isAdded()) return;
                if (uri != null) {
                    onPhotoAcquired(uri);
                }
            });

    private final ActivityResultLauncher<Intent> voiceInputLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::handleVoiceResult);

    private String lastAiConfidenceLabel = "";

    private TextView tvLocationSource;
    private TextView tvFacilityName;
    private TextView tvFacilityDetail;
    private MaterialButton btnPickBuilding, btnPickBlock, btnPickFloor, btnPickStall;

    private ImageView ivIncidentPhoto;
    private View containerCameraPrompt;
    private TextView tvAiPrediction;
    private View badgeRetakePhoto;
    private View scrollPhotoStrip;
    private LinearLayout llPhotoStrip;
    private View tvPreCaptureHint;
    private View sectionAiTriage;

    private MaterialCardView pillAiSeverityBg;
    private TextView tvAiSeverityPill;
    private TextView tvAiSlaText;
    private TextView tvAiRoutingNote;
    private MaterialButton[] categoryChips;
    private View tilCustomIssue;
    private TextInputEditText etCustomIssue;
    private TextInputEditText etIncidentNotes;
    private MaterialButton btnVoiceNote;

    private View cardOfflineDraftBanner;
    private TextView tvDraftSummary;
    private Button btnSubmit;

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_report_incident, container, false);

        tvLocationSource = view.findViewById(R.id.tv_location_source);
        tvFacilityName = view.findViewById(R.id.tv_facility_name);
        tvFacilityDetail = view.findViewById(R.id.tv_facility_detail);
        btnPickBuilding = view.findViewById(R.id.btn_pick_building);
        btnPickBlock = view.findViewById(R.id.btn_pick_block);
        btnPickFloor = view.findViewById(R.id.btn_pick_floor);
        btnPickStall = view.findViewById(R.id.btn_pick_stall);
        View btnScanQr = view.findViewById(R.id.btn_scan_qr);

        View cardPhoto = view.findViewById(R.id.card_photo_viewport);
        ivIncidentPhoto = view.findViewById(R.id.iv_incident_photo);
        containerCameraPrompt = view.findViewById(R.id.container_camera_prompt);
        tvAiPrediction = view.findViewById(R.id.tv_ai_prediction);
        badgeRetakePhoto = view.findViewById(R.id.badge_retake_photo);
        scrollPhotoStrip = view.findViewById(R.id.scroll_photo_strip);
        llPhotoStrip = view.findViewById(R.id.ll_photo_strip);
        tvPreCaptureHint = view.findViewById(R.id.tv_pre_capture_hint);
        sectionAiTriage = view.findViewById(R.id.section_ai_triage);

        pillAiSeverityBg = view.findViewById(R.id.pill_ai_severity_bg);
        tvAiSeverityPill = view.findViewById(R.id.tv_ai_severity_pill);
        tvAiSlaText = view.findViewById(R.id.tv_ai_sla_text);
        tvAiRoutingNote = view.findViewById(R.id.tv_ai_routing_note);
        tilCustomIssue = view.findViewById(R.id.til_custom_issue);
        etCustomIssue = view.findViewById(R.id.et_custom_issue);
        etIncidentNotes = view.findViewById(R.id.et_incident_notes);
        btnVoiceNote = view.findViewById(R.id.btn_voice_note);

        cardOfflineDraftBanner = view.findViewById(R.id.card_offline_draft_banner);
        tvDraftSummary = view.findViewById(R.id.tv_draft_summary);
        View btnRestoreDraft = view.findViewById(R.id.btn_restore_draft);

        btnSubmit = view.findViewById(R.id.btn_submit_report);

        MaterialButton chipToilet = view.findViewById(R.id.chip_clogged_toilet);
        MaterialButton chipLeak = view.findViewById(R.id.chip_water_leak);
        MaterialButton chipPipe = view.findViewById(R.id.chip_pipe_burst);
        MaterialButton chipNoWater = view.findViewById(R.id.chip_no_water);
        MaterialButton chipOther = view.findViewById(R.id.chip_other_issue);
        categoryChips = new MaterialButton[]{chipToilet, chipLeak, chipPipe, chipNoWater, chipOther};

        for (int i = 0; i < categoryChips.length; i++) {
            final int index = i;
            MaterialButton chip = categoryChips[i];
            if (chip != null) {
                UiMotion.attachSpringPress(chip);
                chip.setOnClickListener(v -> applyFaultSelection(index, true));
            }
        }

        // Location pickers (FR2.1)
        if (btnPickBuilding != null) {
            btnPickBuilding.setOnClickListener(v -> showLocationPicker("Select Building / KK", BUILDINGS, selectedBuilding, val -> {
                selectedBuilding = val;
                updateLocationViews(false);
            }));
        }
        if (btnPickBlock != null) {
            btnPickBlock.setOnClickListener(v -> showLocationPicker("Select Block", BLOCKS, selectedBlock, val -> {
                selectedBlock = val;
                updateLocationViews(false);
            }));
        }
        if (btnPickFloor != null) {
            btnPickFloor.setOnClickListener(v -> showLocationPicker("Select Floor", FLOORS, selectedFloor, val -> {
                selectedFloor = val;
                updateLocationViews(false);
            }));
        }
        if (btnPickStall != null) {
            btnPickStall.setOnClickListener(v -> showLocationPicker("Select Restroom / Stall", STALLS, selectedStall, val -> {
                selectedStall = val;
                updateLocationViews(false);
            }));
        }

        // 1-Tap Door QR Scan Sheet (FR2.1)
        if (btnScanQr != null) {
            UiMotion.attachSpringPress(btnScanQr);
            btnScanQr.setOnClickListener(v -> showLocationPicker(
                    "Scan Door QR Sticker",
                    QR_PRESETS,
                    null,
                    choice -> {
                        String[] parts = choice.split(" • ");
                        if (parts.length == 4) {
                            selectedBuilding = parts[0];
                            selectedBlock = parts[1];
                            selectedFloor = parts[2];
                            selectedStall = parts[3];
                            updateLocationViews(true);
                            GlassBanner.show(getActivity(), "Door QR Scanned • " + choice);
                        }
                    }
            ));
        }

        // Step 2: Capture / Pick Photo -> Auto-Run AI Triage (FR2.2 + FR3.1-3.3)
        if (cardPhoto != null) {
            UiMotion.attachSpringPress(cardPhoto);
            cardPhoto.setOnClickListener(v -> openPhotoSourcePicker(attachedPhotoCount > 0));
        }

        // Real Android Speech-to-Text Voice Note (FR2.2)
        if (btnVoiceNote != null) {
            UiMotion.attachSpringPress(btnVoiceNote);
            btnVoiceNote.setOnClickListener(v -> launchVoiceRecognition());
        }

        if (btnRestoreDraft != null) {
            btnRestoreDraft.setOnClickListener(v -> restoreOfflineDraft());
        }

        // Step 3: Submit Report (Online -> Immediate Dispatch; Offline -> Auto-Queue Draft for Auto-Sync [FR2.3])
        if (btnSubmit != null) {
            UiMotion.attachSpringPress(btnSubmit);
            btnSubmit.setOnClickListener(v -> handleSubmitClick());
        }

        if (getArguments() != null && selectedBuilding == null) {
            String pre = getArguments().getString(ARG_PRESELECTED_BUILDING, null);
            if (pre != null && !pre.isEmpty()) {
                selectedBuilding = pre;
            }
        }

        updateLocationViews(false);
        refreshOfflineDraftBanner();
        UiMotion.playSubtleEntrance(view.findViewById(R.id.report_content_root));

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        registerAutoSyncNetworkCallback();
    }

    @Override
    public void onStop() {
        super.onStop();
        unregisterAutoSyncNetworkCallback();
    }

    private void handleSubmitClick() {
        if (!isLocationComplete()) {
            GlassBanner.show(getActivity(), "Select Building, Block, Floor & Stall (or Scan QR) first");
            return;
        }
        if (attachedPhotoCount <= 0) {
            GlassBanner.show(getActivity(), "Tap the camera above so AI can classify severity");
            return;
        }
        if (selectedFaultIndex == FAULT_OTHER_INDEX) {
            String custom = (etCustomIssue != null && etCustomIssue.getText() != null)
                    ? etCustomIssue.getText().toString().trim()
                    : "";
            if (custom.isEmpty()) {
                GlassBanner.show(getActivity(), "Please specify the custom issue tag");
                return;
            }
        }

        if (!isOnline()) {
            // FR2.3: Seamless automatic offline draft queueing when no internet connectivity
            saveOfflineDraft();
            GlassBanner.show(getActivity(), "No internet • Saved offline & will auto-sync");
            return;
        }

        String issueTag = resolveSelectedIssueTag();
        String notes = (etIncidentNotes != null && etIncidentNotes.getText() != null)
                ? etIncidentNotes.getText().toString().trim()
                : "";
        String severity = resolveSeverityForFault(selectedFaultIndex);
        int severityScore = resolveSeverityScoreForFault(selectedFaultIndex);
        boolean urgent = (severityScore >= 5);

        if (btnSubmit != null) {
            btnSubmit.setEnabled(false);
            btnSubmit.setAlpha(0.72f);
        }

        DataManager.getInstance().submitIncidentReport(
                requireContext(),
                selectedBuilding != null ? selectedBuilding : "UM Campus",
                selectedBlock != null ? selectedBlock : "",
                selectedFloor != null ? selectedFloor : "",
                selectedStall != null ? selectedStall : "",
                issueTag,
                notes,
                severity,
                severityScore,
                urgent,
                findFirstRealPhotoUri(),
                new DataManager.OnSubmitCallback() {
                    @Override
                    public void onSuccess(String ticketId, int xpAwarded, double waterSavedLiters) {
                        if (!isAdded()) return;
                        if (btnSubmit != null) {
                            btnSubmit.setEnabled(true);
                            btnSubmit.setAlpha(1f);
                        }
                        clearOfflineDraft();
                        GlassBanner.show(getActivity(), "Report Dispatched (" + attachedPhotoCount + " photo"
                                + (attachedPhotoCount > 1 ? "s" : "") + ") • +" + xpAwarded + " XP");
                        if (getActivity() instanceof MainActivity) {
                            ((MainActivity) getActivity()).loadFragment(new HeatmapScreen());
                        }
                    }

                    @Override
                    public void onFailure(String errorMessage) {
                        if (!isAdded()) return;
                        if (btnSubmit != null) {
                            btnSubmit.setEnabled(true);
                            btnSubmit.setAlpha(1f);
                        }
                        saveOfflineDraft();
                        GlassBanner.show(getActivity(), "Queued offline • " + errorMessage);
                    }
                }
        );
    }

    private String resolveSelectedIssueTag() {
        if (selectedFaultIndex == FAULT_OTHER_INDEX) {
            String custom = (etCustomIssue != null && etCustomIssue.getText() != null)
                    ? etCustomIssue.getText().toString().trim()
                    : "";
            return custom.isEmpty() ? "Other Restroom Issue" : custom;
        }
        String[] labels = {"Toilet Overflow", "Broken Bidet Leak", "Clogged Sink", "Dry Shower / No Water"};
        if (selectedFaultIndex >= 0 && selectedFaultIndex < labels.length) {
            return labels[selectedFaultIndex];
        }
        return "Restroom Issue";
    }

    private String resolveSeverityForFault(int index) {
        if (index == 0) return "CRITICAL";
        if (index == 1 || index == 3) return "HIGH";
        return "MEDIUM";
    }

    private int resolveSeverityScoreForFault(int index) {
        if (index == 0) return 5;
        if (index == 1 || index == 3) return 4;
        return 3;
    }

    @Nullable
    private Uri findFirstRealPhotoUri() {
        for (Uri uri : capturedPhotoUris) {
            if (uri != null) return uri;
        }
        return null;
    }

    private void openPhotoSourcePicker(boolean replacePrimary) {
        replacingPrimaryPhoto = replacePrimary;
        showLocationPicker("Attach Incident Photo", PHOTO_SOURCES, null, choice -> {
            if ("Take Photo with Camera".equals(choice)) {
                launchCameraCapture();
            } else if ("Choose Photo from Gallery".equals(choice)) {
                pickGalleryLauncher.launch("image/*");
            } else {
                onPhotoAcquired(null); // Demo sample art
            }
        });
    }

    private void launchCameraCapture() {
        if (!isAdded()) return;
        try {
            File dir = new File(requireContext().getCacheDir(), "incident_photos");
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File photoFile = new File(dir, "incident_" + System.currentTimeMillis() + ".jpg");
            pendingCameraUri = FileProvider.getUriForFile(
                    requireContext(),
                    requireContext().getPackageName() + ".fileprovider",
                    photoFile);
            takePictureLauncher.launch(pendingCameraUri);
        } catch (Exception e) {
            GlassBanner.show(getActivity(), "Camera unavailable • Using sample photo");
            onPhotoAcquired(null);
        }
    }

    private void onPhotoAcquired(@Nullable Uri uri) {
        if (replacingPrimaryPhoto && !capturedPhotoUris.isEmpty()) {
            capturedPhotoUris.set(0, uri);
        } else if (capturedPhotoUris.size() < MAX_PHOTOS) {
            capturedPhotoUris.add(uri);
        }
        attachedPhotoCount = capturedPhotoUris.size();
        runAiPhotoCaptureAndTriage();
    }

    private void handleVoiceResult(ActivityResult result) {
        if (!isAdded()) return;
        if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
            ArrayList<String> matches = result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (matches != null && !matches.isEmpty()) {
                String spoken = matches.get(0).trim();
                if (!spoken.isEmpty() && etIncidentNotes != null) {
                    String existing = etIncidentNotes.getText() != null ? etIncidentNotes.getText().toString().trim() : "";
                    String merged = existing.isEmpty() ? spoken : (existing + " " + spoken);
                    etIncidentNotes.setText(merged);
                    etIncidentNotes.setSelection(merged.length());
                    hasVoiceAttached = true;
                    if (btnVoiceNote != null) btnVoiceNote.setText("Voice Added ✓");
                    GlassBanner.show(getActivity(), "Voice transcribed into notes");
                    return;
                }
            }
        }
        GlassBanner.show(getActivity(), "No speech captured");
    }

    private void launchVoiceRecognition() {
        if (!isAdded()) return;
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault());
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Describe the restroom issue...");
        try {
            voiceInputLauncher.launch(intent);
        } catch (ActivityNotFoundException e) {
            GlassBanner.show(getActivity(), "Speech-to-text not available on this device — type notes directly");
        }
    }

    private void runAiPhotoCaptureAndTriage() {
        if (tvAiPrediction != null) {
            tvAiPrediction.setText("Analyzing photo with AI Vision...");
        }
        if (capturedPhotoUris.isEmpty()) {
            capturedPhotoUris.add(null);
        }
        attachedPhotoCount = capturedPhotoUris.size();
        showCapturedPhotoUi();

        String loc = isLocationComplete()
                ? selectedBuilding + " " + selectedBlock + " (" + selectedFloor + ", " + selectedStall + ")"
                : (selectedBuilding != null ? selectedBuilding : "the selected UM restroom");

        AiTriageService.analyzeRestroomPhoto(
                requireContext(),
                findFirstRealPhotoUri(),
                loc,
                result -> {
                    if (!isAdded()) return;
                    lastAiConfidenceLabel = result.engineLabel + " • " + result.confidencePercent + "% confidence";
                    applyFaultSelection(result.faultIndex, false);
                    if (etIncidentNotes != null && result.suggestedNote != null && !result.suggestedNote.isEmpty()) {
                        etIncidentNotes.setText(result.suggestedNote);
                    }
                    if (tvAiPrediction != null) {
                        tvAiPrediction.setText(lastAiConfidenceLabel);
                    }
                    GlassBanner.show(getActivity(), result.engineLabel + " • " + result.issueTag + " (" + result.confidencePercent + "%)");
                }
        );
    }

    private void showCapturedPhotoUi() {
        boolean hasPhotos = !capturedPhotoUris.isEmpty();
        attachedPhotoCount = capturedPhotoUris.size();
        if (ivIncidentPhoto != null) {
            if (hasPhotos) {
                Uri primary = capturedPhotoUris.get(0);
                if (primary != null) {
                    ivIncidentPhoto.setImageURI(primary);
                } else {
                    ivIncidentPhoto.setImageResource(R.drawable.bg_before_leak_art);
                }
            } else {
                ivIncidentPhoto.setImageDrawable(null);
            }
        }
        if (containerCameraPrompt != null) {
            containerCameraPrompt.setVisibility(hasPhotos ? View.GONE : View.VISIBLE);
        }
        if (badgeRetakePhoto != null) {
            badgeRetakePhoto.setVisibility(hasPhotos ? View.VISIBLE : View.GONE);
        }
        if (tvPreCaptureHint != null) {
            tvPreCaptureHint.setVisibility(hasPhotos ? View.GONE : View.VISIBLE);
        }
        if (scrollPhotoStrip != null) {
            scrollPhotoStrip.setVisibility(hasPhotos ? View.VISIBLE : View.GONE);
        }
        if (sectionAiTriage != null) {
            if (hasPhotos && sectionAiTriage.getVisibility() != View.VISIBLE) {
                sectionAiTriage.setVisibility(View.VISIBLE);
                sectionAiTriage.setAlpha(0f);
                sectionAiTriage.setTranslationY(18f);
                sectionAiTriage.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(260)
                        .setInterpolator(new DecelerateInterpolator(2.0f))
                        .start();
            } else if (!hasPhotos) {
                sectionAiTriage.setVisibility(View.GONE);
                if (tvAiPrediction != null) tvAiPrediction.setText("AI Ready • Tap Camera");
            }
        }
        renderPhotoStrip();
    }

    private void renderPhotoStrip() {
        if (llPhotoStrip == null || !isAdded()) return;
        llPhotoStrip.removeAllViews();
        if (attachedPhotoCount <= 0) return;

        int surfaceColor = resolveThemeColor(com.google.android.material.R.attr.colorSurface);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int strokeColor = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);
        int pillBlueBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);

        for (int i = 0; i < capturedPhotoUris.size(); i++) {
            final int idx = i;
            final int photoIndex = i + 1;
            final Uri photoUri = capturedPhotoUris.get(i);
            MaterialCardView thumbCard = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(74), dp(64));
            lp.setMarginEnd(dp(8));
            thumbCard.setLayoutParams(lp);
            thumbCard.setRadius(dp(14));
            thumbCard.setCardElevation(dp(2));
            thumbCard.setStrokeColor(strokeColor);
            thumbCard.setStrokeWidth(dp(1));

            FrameLayout frame = new FrameLayout(requireContext());
            ImageView iv = new ImageView(requireContext());
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (photoUri != null) {
                iv.setImageURI(photoUri);
            } else {
                iv.setImageResource(R.drawable.bg_before_leak_art);
            }
            frame.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Photo number badge bottom-left
            TextView tvNum = new TextView(requireContext());
            tvNum.setText("#" + photoIndex);
            tvNum.setTextColor(Color.WHITE);
            tvNum.setTextSize(10f);
            tvNum.setTypeface(null, Typeface.BOLD);
            tvNum.setBackgroundColor(Color.parseColor("#990F172A"));
            tvNum.setPadding(dp(5), dp(1), dp(5), dp(1));
            FrameLayout.LayoutParams numLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            numLp.setMargins(dp(4), 0, 0, dp(4));
            frame.addView(tvNum, numLp);

            // Remove "×" badge top-right
            TextView btnRemove = new TextView(requireContext());
            btnRemove.setText("×");
            btnRemove.setGravity(Gravity.CENTER);
            btnRemove.setTextColor(Color.WHITE);
            btnRemove.setTextSize(12f);
            btnRemove.setTypeface(null, Typeface.BOLD);
            btnRemove.setBackgroundColor(Color.parseColor("#CCFF3B30"));
            FrameLayout.LayoutParams rmLp = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP | Gravity.END);
            frame.addView(btnRemove, rmLp);
            btnRemove.setOnClickListener(v -> {
                if (idx >= 0 && idx < capturedPhotoUris.size()) {
                    capturedPhotoUris.remove(idx);
                }
                attachedPhotoCount = capturedPhotoUris.size();
                showCapturedPhotoUi();
                if (attachedPhotoCount > 0) {
                    applyFaultSelection(selectedFaultIndex, false);
                }
            });

            thumbCard.addView(frame);
            llPhotoStrip.addView(thumbCard);
        }

        // "+ Add Photo" tile when below MAX_PHOTOS
        if (capturedPhotoUris.size() < MAX_PHOTOS) {
            MaterialCardView addCard = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(dp(116), dp(64));
            addCard.setLayoutParams(addLp);
            addCard.setRadius(dp(14));
            addCard.setCardElevation(0f);
            addCard.setCardBackgroundColor(pillBlueBg);
            addCard.setStrokeColor(primary);
            addCard.setStrokeWidth(dp(1));

            TextView tvAdd = new TextView(requireContext());
            tvAdd.setText("+ Add Photo (" + capturedPhotoUris.size() + "/" + MAX_PHOTOS + ")");
            tvAdd.setGravity(Gravity.CENTER);
            tvAdd.setTextColor(primary);
            tvAdd.setTextSize(11f);
            tvAdd.setTypeface(null, Typeface.BOLD);
            tvAdd.setPadding(dp(8), dp(4), dp(8), dp(4));
            addCard.addView(tvAdd);

            UiMotion.attachSpringPress(addCard);
            addCard.setOnClickListener(v -> openPhotoSourcePicker(false));
            llPhotoStrip.addView(addCard);
        }
    }

    private void applyFaultSelection(int index, boolean updateDraftedNote) {
        selectedFaultIndex = index;

        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int onPrimary = ContextCompat.getColor(requireContext(), R.color.pure_white);
        int glassFill = ContextCompat.getColor(requireContext(), R.color.glass_card_fill);
        int glassStroke = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);

        for (int i = 0; i < categoryChips.length; i++) {
            MaterialButton chip = categoryChips[i];
            if (chip == null) continue;
            boolean selected = (i == index);
            chip.setBackgroundTintList(ColorStateList.valueOf(selected ? primary : glassFill));
            chip.setTextColor(selected ? onPrimary : textPrimary);
            chip.setStrokeColor(ColorStateList.valueOf(selected ? primary : glassStroke));
            chip.setStrokeWidth(selected ? 0 : 2);
            chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }

        // Toggle custom issue field when "+ Other" is selected
        if (tilCustomIssue != null) {
            tilCustomIssue.setVisibility(index == FAULT_OTHER_INDEX ? View.VISIBLE : View.GONE);
        }

        int redBg = ContextCompat.getColor(requireContext(), R.color.pill_red_bg);
        int redText = ContextCompat.getColor(requireContext(), R.color.pill_red_text);
        int amberBg = ContextCompat.getColor(requireContext(), R.color.pill_amber_bg);
        int amberText = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);

        String severityLabel;
        String slaLabel;
        String routingNote;
        String aiNote;
        boolean isUrgent;

        String loc = isLocationComplete()
                ? selectedBuilding + " " + selectedBlock + " (" + selectedFloor + ", " + selectedStall + ")"
                : (selectedBuilding != null ? selectedBuilding : "the selected UM restroom");

        switch (index) {
            case 1:
                severityLabel = "High • 4/5";
                slaLabel = "SLA Target: 2h Priority Dispatch";
                routingNote = "Continuous bidet leak detected — prioritized to prevent water waste.";
                aiNote = "Broken bidet hose leaking continuously at " + loc + ". Valve replacement required.";
                isUrgent = true;
                break;
            case 2:
                severityLabel = "Medium • 3/5";
                slaLabel = "SLA Target: 6h Standard Maintenance";
                routingNote = "Drain blockage detected — queued for campus maintenance team.";
                aiNote = "Clogged washbasin with standing water at " + loc + ". Drain clearing needed.";
                isUrgent = false;
                break;
            case 3:
                severityLabel = "High • 4/5";
                slaLabel = "SLA Target: 2h Priority Dispatch";
                routingNote = "Water supply disruption flagged for residential college plumbing check.";
                aiNote = "No water supply from shower/tap at " + loc + ". Pipe pressure check required.";
                isUrgent = false;
                break;
            case FAULT_OTHER_INDEX:
                severityLabel = "Medium • 3/5";
                slaLabel = "SLA Target: 6h Standard Inspection";
                routingNote = "Custom issue tagged — AI attached photo evidence for contractor review.";
                aiNote = "Restroom maintenance issue reported at " + loc + ". Please inspect attached photos.";
                isUrgent = false;
                break;
            default:
                severityLabel = "Critical • 5/5";
                slaLabel = "SLA Target: 1h Urgent Dispatch";
                routingNote = "Active water waste detected — auto-routed to urgent JPPHB queue.";
                aiNote = "Active toilet bowl overflow detected at " + loc + ". Immediate shutoff recommended.";
                isUrgent = true;
                break;
        }

        if (pillAiSeverityBg != null) {
            pillAiSeverityBg.setCardBackgroundColor(isUrgent ? redBg : amberBg);
        }
        if (tvAiSeverityPill != null) {
            tvAiSeverityPill.setText(severityLabel);
            tvAiSeverityPill.setTextColor(isUrgent ? redText : amberText);
        }
        if (tvAiSlaText != null) tvAiSlaText.setText(slaLabel);
        if (tvAiRoutingNote != null) tvAiRoutingNote.setText(routingNote);
        if (tvAiPrediction != null) {
            if (!lastAiConfidenceLabel.isEmpty()) {
                tvAiPrediction.setText(lastAiConfidenceLabel);
            } else {
                tvAiPrediction.setText("AI Triage • " + severityLabel
                        + (attachedPhotoCount > 1 ? " (" + attachedPhotoCount + " photos)" : ""));
            }
        }
        if (updateDraftedNote && etIncidentNotes != null) {
            etIncidentNotes.setText(aiNote);
        }
    }

    private boolean isLocationComplete() {
        return selectedBuilding != null
                && selectedBlock != null
                && selectedFloor != null
                && selectedStall != null;
    }

    private void updateLocationViews(boolean fromQr) {
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);

        if (tvLocationSource != null) {
            if (fromQr) {
                tvLocationSource.setText("Step 1 • Door QR Verified");
            } else if (isLocationComplete()) {
                tvLocationSource.setText("Step 1 • Location Selected");
            } else {
                tvLocationSource.setText("Step 1 • Restroom Location (Required)");
            }
        }

        if (tvFacilityName != null) {
            if (selectedBuilding == null && selectedBlock == null) {
                tvFacilityName.setText("Select a restroom location");
                tvFacilityName.setTextColor(textSecondary);
            } else {
                String bldg = selectedBuilding != null ? selectedBuilding : "Select Building";
                String blk = selectedBlock != null ? " • " + selectedBlock : "";
                tvFacilityName.setText(bldg + blk);
                tvFacilityName.setTextColor(textPrimary);
            }
        }

        if (tvFacilityDetail != null) {
            if (selectedFloor == null && selectedStall == null) {
                tvFacilityDetail.setText("Scan a door QR code or pick Building, Block, Floor & Stall");
            } else {
                String flr = selectedFloor != null ? selectedFloor : "Select Floor";
                String stl = selectedStall != null ? selectedStall : "Select Stall";
                tvFacilityDetail.setText(flr + " • " + stl);
            }
        }

        stylePickerChip(btnPickBuilding, selectedBuilding, "Building", primary, textSecondary);
        stylePickerChip(btnPickBlock, selectedBlock, "Block", primary, textSecondary);
        stylePickerChip(btnPickFloor, selectedFloor, "Floor", primary, textSecondary);
        stylePickerChip(btnPickStall, selectedStall, "Stall", primary, textSecondary);

        if (attachedPhotoCount > 0) {
            applyFaultSelection(selectedFaultIndex, true);
        }
    }

    private void stylePickerChip(MaterialButton btn, @Nullable String value, String placeholder, int primary, int textSecondary) {
        if (btn == null) return;
        boolean selected = (value != null && !value.isEmpty());
        int selectedBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);
        int defaultBg = ContextCompat.getColor(requireContext(), R.color.glass_track_fill);

        btn.setText((selected ? value : placeholder) + " ▾");
        btn.setBackgroundTintList(ColorStateList.valueOf(selected ? selectedBg : defaultBg));
        btn.setTextColor(selected ? primary : textSecondary);
        btn.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
    }

    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) requireContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return true;
        Network active = cm.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private void registerAutoSyncNetworkCallback() {
        if (!isAdded()) return;
        connectivityManager = (ConnectivityManager) requireContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager == null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (!isAdded()) return;
                    SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                    if (prefs.getBoolean(KEY_HAS_DRAFT, false)) {
                        String bldg = prefs.getString(KEY_BUILDING, "UM Campus");
                        String blk = prefs.getString(KEY_BLOCK, "");
                        String flr = prefs.getString(KEY_FLOOR, "");
                        String stl = prefs.getString(KEY_STALL, "");
                        int fIdx = prefs.getInt(KEY_FAULT_INDEX, 0);
                        String custom = prefs.getString(KEY_CUSTOM_ISSUE, "");
                        String notes = prefs.getString(KEY_NOTES, "");
                        String[] labels = {"Toilet Overflow", "No Water Supply", "Broken Bidet", "Clogged Sink"};
                        String issueTag = (fIdx == FAULT_OTHER_INDEX && !custom.isEmpty())
                                ? custom
                                : (fIdx >= 0 && fIdx < labels.length ? labels[fIdx] : "Restroom Issue");
                        String severity = resolveSeverityForFault(fIdx);
                        int score = resolveSeverityScoreForFault(fIdx);
                        DataManager.getInstance().submitIncidentReport(
                                requireContext(), bldg, blk, flr, stl, issueTag, notes,
                                severity, score, score >= 5,
                                new DataManager.OnSubmitCallback() {
                                    @Override
                                    public void onSuccess(String ticketId, int xpAwarded, double waterSavedLiters) {
                                        if (!isAdded()) return;
                                        clearOfflineDraft();
                                        GlassBanner.show(getActivity(), "Back online • Offline report auto-synced (+" + xpAwarded + " XP)");
                                    }

                                    @Override
                                    public void onFailure(String errorMessage) {
                                        // Keep draft until next connectivity event
                                    }
                                }
                        );
                    }
                });
            }
        };
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
        } catch (Exception ignored) {
        }
    }

    private void unregisterAutoSyncNetworkCallback() {
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
            }
            networkCallback = null;
        }
    }

    private void saveOfflineDraft() {
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String notes = (etIncidentNotes != null && etIncidentNotes.getText() != null)
                ? etIncidentNotes.getText().toString()
                : "";
        String custom = (etCustomIssue != null && etCustomIssue.getText() != null)
                ? etCustomIssue.getText().toString()
                : "";
        prefs.edit()
                .putBoolean(KEY_HAS_DRAFT, true)
                .putString(KEY_BUILDING, selectedBuilding != null ? selectedBuilding : "")
                .putString(KEY_BLOCK, selectedBlock != null ? selectedBlock : "")
                .putString(KEY_FLOOR, selectedFloor != null ? selectedFloor : "")
                .putString(KEY_STALL, selectedStall != null ? selectedStall : "")
                .putInt(KEY_FAULT_INDEX, selectedFaultIndex)
                .putString(KEY_CUSTOM_ISSUE, custom)
                .putInt(KEY_PHOTO_COUNT, attachedPhotoCount)
                .putString(KEY_NOTES, notes)
                .apply();
        refreshOfflineDraftBanner();
    }

    private void restoreOfflineDraft() {
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_HAS_DRAFT, false)) return;

        selectedBuilding = emptyToNull(prefs.getString(KEY_BUILDING, ""));
        selectedBlock = emptyToNull(prefs.getString(KEY_BLOCK, ""));
        selectedFloor = emptyToNull(prefs.getString(KEY_FLOOR, ""));
        selectedStall = emptyToNull(prefs.getString(KEY_STALL, ""));
        selectedFaultIndex = prefs.getInt(KEY_FAULT_INDEX, 0);
        attachedPhotoCount = Math.max(1, prefs.getInt(KEY_PHOTO_COUNT, 1));
        capturedPhotoUris.clear();
        for (int i = 0; i < Math.min(attachedPhotoCount, MAX_PHOTOS); i++) {
            capturedPhotoUris.add(null);
        }
        String savedCustom = prefs.getString(KEY_CUSTOM_ISSUE, "");
        String savedNotes = prefs.getString(KEY_NOTES, "");

        showCapturedPhotoUi();
        updateLocationViews(false);
        applyFaultSelection(selectedFaultIndex, savedNotes.isEmpty());
        if (!savedCustom.isEmpty() && etCustomIssue != null) {
            etCustomIssue.setText(savedCustom);
        }
        if (!savedNotes.isEmpty() && etIncidentNotes != null) {
            etIncidentNotes.setText(savedNotes);
        }
        GlassBanner.show(getActivity(), "Offline draft restored");
    }

    @Nullable
    private String emptyToNull(String value) {
        return (value == null || value.trim().isEmpty()) ? null : value;
    }

    private void clearOfflineDraft() {
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().clear().apply();
        refreshOfflineDraftBanner();
    }

    private void refreshOfflineDraftBanner() {
        if (cardOfflineDraftBanner == null) return;
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean hasDraft = prefs.getBoolean(KEY_HAS_DRAFT, false);
        cardOfflineDraftBanner.setVisibility(hasDraft ? View.VISIBLE : View.GONE);
        if (hasDraft && tvDraftSummary != null) {
            String b = prefs.getString(KEY_BUILDING, "");
            String blk = prefs.getString(KEY_BLOCK, "");
            String st = prefs.getString(KEY_STALL, "");
            String summary = (b.isEmpty() ? "Location pending" : b + (blk.isEmpty() ? "" : " " + blk))
                    + (st.isEmpty() ? "" : " • " + st);
            tvDraftSummary.setText(summary);
        }
    }

    private interface OnPickListener {
        void onPicked(String value);
    }

    private void showLocationPicker(String title, String[] options, String current, OnPickListener listener) {
        if (getActivity() == null) return;
        ViewGroup root = getActivity().findViewById(android.R.id.content);
        if (root == null) return;

        final String tag = "jiesync_location_picker";
        View existing = root.findViewWithTag(tag);
        if (existing != null) root.removeView(existing);

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(tag);
        overlay.setBackgroundColor(Color.parseColor("#73000000"));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(40f);

        MaterialCardView card = new MaterialCardView(requireContext());
        card.setCardBackgroundColor(resolveThemeColor(com.google.android.material.R.attr.colorSurface));
        card.setRadius(dp(26));
        card.setCardElevation(dp(14));
        card.setClickable(true);

        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(16), dp(20), dp(20));

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(title);
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
        tvTitle.setPadding(dp(4), 0, dp(4), dp(12));
        content.addView(tvTitle);

        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int highlightBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);

        Runnable dismiss = () -> {
            overlay.animate().alpha(0f).setDuration(160).start();
            card.animate().translationY(700f).setDuration(180)
                    .setInterpolator(new AccelerateInterpolator(1.5f))
                    .withEndAction(() -> root.removeView(overlay))
                    .start();
        };

        for (String opt : options) {
            boolean isCurrent = opt.equals(current);
            MaterialButton item = new MaterialButton(requireContext(), null,
                    androidx.appcompat.R.attr.borderlessButtonStyle);
            item.setText(isCurrent ? opt + "  ✓" : opt);
            item.setAllCaps(false);
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setTextSize(14f);
            item.setTypeface(null, isCurrent ? Typeface.BOLD : Typeface.NORMAL);
            item.setTextColor(isCurrent ? primary : textPrimary);
            item.setBackgroundTintList(ColorStateList.valueOf(isCurrent ? highlightBg : Color.TRANSPARENT));
            item.setCornerRadius(dp(12));
            item.setInsetTop(0);
            item.setInsetBottom(0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
            lp.bottomMargin = dp(4);
            item.setLayoutParams(lp);
            item.setOnClickListener(v -> {
                listener.onPicked(opt);
                dismiss.run();
            });
            content.addView(item);
        }

        card.addView(content);
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        cardParams.setMargins(dp(12), 0, dp(12), dp(16));
        overlay.addView(card, cardParams);

        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(200).start();
        card.setTranslationY(700f);
        card.animate().translationY(0f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();

        overlay.setOnClickListener(v -> dismiss.run());
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private int resolveThemeColor(int attr) {
        TypedValue tv = new TypedValue();
        requireContext().getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
