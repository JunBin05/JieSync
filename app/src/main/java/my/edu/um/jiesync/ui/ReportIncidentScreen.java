package my.edu.um.jiesync.ui;

import my.edu.um.jiesync.util.SamplePhotos;
import my.edu.um.jiesync.util.BrandColors;
import my.edu.um.jiesync.util.CameraAccess;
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
import android.widget.ScrollView;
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
import my.edu.um.jiesync.BuildConfig;
import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.ai.AiTriageService;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.model.CampusDirectory;
import my.edu.um.jiesync.model.UserProfile;
import my.edu.um.jiesync.util.DoorQrCodec;
import my.edu.um.jiesync.util.OfflineReportQueue;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;

public class ReportIncidentScreen extends Fragment {

    private static final String ARG_PRESELECTED_BUILDING = "preselected_building";
    private static final String PREFS_LOCATION = "jiesync_report_location_prefs";
    private static final String KEY_LAST_BLOCK_PREFIX = "last_block_";
    private static final String KEY_LAST_FLOOR_PREFIX = "last_floor_";

    private static final int MAX_PHOTOS = 3;
    private static final int FAULT_OTHER_INDEX = 4;

    public static final String[] BUILDINGS = CampusDirectory.getReportableBuildingNames();
    public static final String[] BLOCKS = {"Block A", "Block B", "Block C", "Block D", "Block E", "Main Wing", "East Wing", "West Wing"};
    public static final String[] FLOORS = {"Ground Floor", "Level 1", "Level 2", "Level 3", "Level 4"};
    public static final String[] CUBICLES = {
            "Male Cubicle 1", "Male Cubicle 2", "Male Cubicle 3",
            "Female Cubicle 1", "Female Cubicle 2", "Female Cubicle 3",
            "OKU Restroom", "Washbasin / Sink Area", "Water Dispenser Unit"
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
    private boolean isAiAnalyzing = false;
    private boolean hasCompletedAiTriage = false;
    private int aiRequestToken = 0;
    private String activeSeverity = "MEDIUM";
    private int activeSeverityScore = 3;
    private boolean activeUrgentDispatch = false;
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

    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!isAdded()) return;
                if (Boolean.TRUE.equals(granted)) {
                    startCameraCapture();
                } else if (CameraAccess.isBlockedAfterRefusal(this)) {
                    GlassBanner.show(getActivity(), "Camera is off for JieSync • Allow Camera in Settings, or tap Gallery");
                    CameraAccess.openAppSettings(requireContext());
                } else {
                    GlassBanner.show(getActivity(), "Camera access is needed to take a photo • Or tap Gallery");
                }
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

    private final ActivityResultLauncher<ScanOptions> qrScanLauncher =
            registerForActivityResult(new ScanContract(), result -> {
                if (!isAdded()) return;
                if (result == null || result.getContents() == null) {
                    GlassBanner.show(getActivity(), "QR scan cancelled");
                    return;
                }
                DoorQrCodec.ParsedDoorQr parsed = DoorQrCodec.parse(result.getContents());
                if (parsed == null) {
                    GlassBanner.show(getActivity(), "Not a UM JieSync Door QR — generate one from Admin > Door QR");
                    return;
                }
                selectedBuilding = parsed.building;
                selectedBlock = parsed.block;
                selectedFloor = parsed.floor;
                // KI-05: a cubicle sticker fills the cubicle too; an entrance sticker leaves it for the student
                selectedStall = parsed.hasStall() ? parsed.stall : null;
                saveLastLocationPart(selectedBuilding, KEY_LAST_BLOCK_PREFIX, selectedBlock);
                saveLastLocationPart(selectedBuilding, KEY_LAST_FLOOR_PREFIX, selectedFloor);
                updateLocationViews(true);
                GlassBanner.show(getActivity(), parsed.hasStall()
                        ? "QR Scanned (" + parsed.getDisplaySummary() + ") • Now take a photo"
                        : "Door QR Scanned (" + parsed.getDisplaySummary() + ") • Now pick Cubicle / Sink");
            });

    private String lastAiConfidenceLabel = "";
    private String lastAiEngine = "";
    private boolean lastAiPhotoVerified = false;
    private int lastAiConfidence = 0;
    private boolean hasValidFacilityPhoto = true;

    private TextView tvLocationSource;
    private TextView tvFacilityName;
    private TextView tvFacilityDetail;
    private MaterialButton btnPickBuilding, btnPickBlock, btnPickFloor, btnPickStall;

    private View cardDuplicateGuard;
    private TextView tvDuplicateTicketInfo;
    private MaterialButton btnUpvoteDuplicate;

    private ImageView ivIncidentPhoto;
    private View containerCameraPrompt;
    private View overlayPhotoAnalyzing;
    private View cardAiLoading;
    private View cardAiRejection;
    private TextView tvAiRejectionReason;
    private MaterialButton btnRetakeRejected;
    private MaterialButton btnPickGallery;
    private MaterialButton btnSamplePhoto;
    private TextView tvAiPrediction;
    private View badgeRetakePhoto;
    private View scrollPhotoStrip;
    private LinearLayout llPhotoStrip;
    private View tvPreCaptureHint;
    private View sectionAiTriage;

    private MaterialCardView pillAiSeverityBg;
    private TextView tvAiSeverityPill;
    private TextView tvAiDetectedIssue;
    private TextView tvAiSlaText;
    private TextView tvAiRoutingNote;
    private MaterialButton btnReanalyzeAi;
    private String aiDetectedIssueTag = "";
    private boolean isProgrammaticNoteUpdate = false;
    private MaterialButton[] categoryChips;
    private View tilCustomIssue;
    private TextInputEditText etCustomIssue;
    private TextInputEditText etIncidentNotes;
    private MaterialButton btnVoiceNote;

    private View cardOfflineDraftBanner;
    private TextView tvDraftSummary;
    private Button btnSubmit;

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
        cardDuplicateGuard = view.findViewById(R.id.card_duplicate_guard);
        tvDuplicateTicketInfo = view.findViewById(R.id.tv_duplicate_ticket_info);
        btnUpvoteDuplicate = view.findViewById(R.id.btn_upvote_duplicate);

        View cardPhoto = view.findViewById(R.id.card_photo_viewport);
        ivIncidentPhoto = view.findViewById(R.id.iv_incident_photo);
        containerCameraPrompt = view.findViewById(R.id.container_camera_prompt);
        overlayPhotoAnalyzing = view.findViewById(R.id.overlay_photo_analyzing);
        cardAiLoading = view.findViewById(R.id.card_ai_loading);
        cardAiRejection = view.findViewById(R.id.card_ai_rejection);
        tvAiRejectionReason = view.findViewById(R.id.tv_ai_rejection_reason);
        btnRetakeRejected = view.findViewById(R.id.btn_retake_rejected);
        btnPickGallery = view.findViewById(R.id.btn_pick_gallery);
        btnSamplePhoto = view.findViewById(R.id.btn_sample_photo);
        tvAiPrediction = view.findViewById(R.id.tv_ai_prediction);
        badgeRetakePhoto = view.findViewById(R.id.badge_retake_photo);
        scrollPhotoStrip = view.findViewById(R.id.scroll_photo_strip);
        llPhotoStrip = view.findViewById(R.id.ll_photo_strip);
        tvPreCaptureHint = view.findViewById(R.id.tv_pre_capture_hint);
        sectionAiTriage = view.findViewById(R.id.section_ai_triage);

        pillAiSeverityBg = view.findViewById(R.id.pill_ai_severity_bg);
        tvAiSeverityPill = view.findViewById(R.id.tv_ai_severity_pill);
        tvAiDetectedIssue = view.findViewById(R.id.tv_ai_detected_issue);
        tvAiSlaText = view.findViewById(R.id.tv_ai_sla_text);
        tvAiRoutingNote = view.findViewById(R.id.tv_ai_routing_note);
        btnReanalyzeAi = view.findViewById(R.id.btn_reanalyze_ai);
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

        // Location pickers (FR2.1 — backed by CampusDirectory)
        if (btnPickBuilding != null) {
            btnPickBuilding.setOnClickListener(v -> showLocationPicker("Select Building / KK", BUILDINGS, selectedBuilding, val -> {
                selectedBuilding = val;
                applyBuildingDefaults(val, true);
                updateLocationViews(false);
            }));
        }
        if (btnPickBlock != null) {
            btnPickBlock.setOnClickListener(v -> showLocationPicker("Select Block", CampusDirectory.getBlocksFor(selectedBuilding), selectedBlock, val -> {
                selectedBlock = val;
                saveLastLocationPart(selectedBuilding, KEY_LAST_BLOCK_PREFIX, val);
                updateLocationViews(false);
            }));
        }
        if (btnPickFloor != null) {
            btnPickFloor.setOnClickListener(v -> showLocationPicker("Select Floor", CampusDirectory.getFloorsFor(selectedBuilding), selectedFloor, val -> {
                selectedFloor = val;
                saveLastLocationPart(selectedBuilding, KEY_LAST_FLOOR_PREFIX, val);
                updateLocationViews(false);
            }));
        }
        if (btnPickStall != null) {
            btnPickStall.setOnClickListener(v -> showLocationPicker("Select Cubicle / Fixture", CUBICLES, selectedStall, val -> {
                selectedStall = val;
                updateLocationViews(false);
            }));
        }

        // Real Camera Door QR Scanner (FR2.1)
        if (btnScanQr != null) {
            UiMotion.attachSpringPress(btnScanQr);
            btnScanQr.setOnClickListener(v -> launchDoorQrScanner());
        }

        // Step 2: 1-Tap Camera Capture -> Auto-Run AI Triage (FR2.2 + FR3.1-3.3)
        if (cardPhoto != null) {
            UiMotion.attachSpringPress(cardPhoto);
            cardPhoto.setOnClickListener(v -> {
                replacingPrimaryPhoto = attachedPhotoCount > 0;
                launchCameraCapture();
            });
        }
        if (btnPickGallery != null) {
            UiMotion.attachSpringPress(btnPickGallery);
            btnPickGallery.setOnClickListener(v -> {
                replacingPrimaryPhoto = false;
                pickGalleryLauncher.launch("image/*");
            });
        }
        if (btnSamplePhoto != null) {
            btnSamplePhoto.setVisibility(BuildConfig.DEBUG ? View.VISIBLE : View.GONE);
            if (BuildConfig.DEBUG) {
                UiMotion.attachSpringPress(btnSamplePhoto);
                btnSamplePhoto.setOnClickListener(v -> {
                    replacingPrimaryPhoto = false;
                    // KI-09: a real bundled restroom photo, triaged by Gemini like a camera photo
                    Uri sample = SamplePhotos.next(requireContext());
                    if (sample == null) {
                        GlassBanner.show(getActivity(), "No sample photos bundled in this build");
                        return;
                    }
                    onPhotoAcquired(sample);
                });
            }
        }
        if (btnRetakeRejected != null) {
            UiMotion.attachSpringPress(btnRetakeRejected);
            btnRetakeRejected.setOnClickListener(v -> {
                replacingPrimaryPhoto = true;
                launchCameraCapture();
            });
        }

        // Real Android Speech-to-Text Voice Note (FR2.2)
        if (btnVoiceNote != null) {
            UiMotion.attachSpringPress(btnVoiceNote);
            btnVoiceNote.setOnClickListener(v -> launchVoiceRecognition());
        }
        if (etIncidentNotes != null) {
            etIncidentNotes.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(android.text.Editable s) {
                    if (isProgrammaticNoteUpdate) return;
                    if (attachedPhotoCount > 0 && hasCompletedAiTriage && !isAiAnalyzing) {
                        hasCompletedAiTriage = false;
                        if (btnReanalyzeAi != null) {
                            btnReanalyzeAi.setVisibility(View.VISIBLE);
                            btnReanalyzeAi.setText("Re-analyze with Updated Notes");
                        }
                        // KI-05: Submit stays available and re-runs the analysis with the new notes
                        showAnalyzeAndSubmitReady();
                    }
                }
            });
        }
        if (btnReanalyzeAi != null) {
            UiMotion.attachSpringPress(btnReanalyzeAi);
            btnReanalyzeAi.setOnClickListener(v -> {
                if (attachedPhotoCount <= 0) {
                    GlassBanner.show(getActivity(), "Capture or pick a photo first");
                    return;
                }
                runAiPhotoCaptureAndTriage(false);
            });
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
                selectedBuilding = CampusDirectory.tagToBuildingName(pre);
            }
        }
        if (selectedBuilding == null) {
            UserProfile currentUser = DataManager.getInstance().getCurrentUser();
            if (currentUser != null && currentUser.getDefaultZone() != null
                    && !currentUser.getDefaultZone().trim().isEmpty()) {
                String mapped = CampusDirectory.tagToBuildingName(currentUser.getDefaultZone());
                if (!mapped.isEmpty()) {
                    selectedBuilding = mapped;
                }
            }
        }
        if (selectedBuilding != null) {
            applyBuildingDefaults(selectedBuilding, false);
        }

        updateLocationViews(false);
        refreshOfflineDraftBanner();
        UiMotion.playSubtleEntrance(view.findViewById(R.id.report_content_root));

        return view;
    }

    /** KI-15: keep the Duplicate Guard card (upvote count, button state) in step with live ticket data. */
    private final DataManager.OnDataChangeListener duplicateGuardRefresher = () -> {
        if (isAdded() && getView() != null) {
            getView().post(() -> {
                if (isAdded()) refreshDuplicateCubicleGuard();
            });
        }
    };

    @Override
    public void onStart() {
        super.onStart();
        OfflineReportQueue.registerGlobalAutoSync(requireContext());
        refreshOfflineDraftBanner();
        DataManager.getInstance().addListener(duplicateGuardRefresher);
    }

    @Override
    public void onStop() {
        DataManager.getInstance().removeListener(duplicateGuardRefresher);
        super.onStop();
    }

    private void handleSubmitClick() {
        if (!isLocationComplete()) {
            GlassBanner.show(getActivity(), "Select Building, Block, Floor & Cubicle (or Scan Door QR) first");
            return;
        }
        if (isAiAnalyzing) {
            GlassBanner.show(getActivity(), "Please wait — Gemini AI is analyzing your report");
            return;
        }
        if (attachedPhotoCount <= 0) {
            GlassBanner.show(getActivity(), "Capture or pick a facility photo first");
            return;
        }
        if (!hasCompletedAiTriage) {
            // KI-05: one tap analyses the photo + notes and, if the photo is valid, submits straight away
            runAiPhotoCaptureAndTriage(true);
            return;
        }
        if (!hasValidFacilityPhoto) {
            GlassBanner.show(getActivity(), "Please retake a clear photo of the restroom or water dispenser");
            return;
        }

        proceedWithSubmission();
    }

    private void proceedWithSubmission() {
        String issueTag = resolveSelectedIssueTag();
        String notes = (etIncidentNotes != null && etIncidentNotes.getText() != null)
                ? etIncidentNotes.getText().toString().trim()
                : "";
        String severity = activeSeverity;
        int severityScore = activeSeverityScore;
        boolean urgent = activeUrgentDispatch;
        List<Uri> realPhotoUris = collectRealPhotoUris();

        if (!isOnline()) {
            // FR2.3: Seamless automatic multi-draft offline queueing when no internet connectivity
            OfflineReportQueue.enqueue(
                    requireContext(),
                    selectedBuilding != null ? selectedBuilding : "UM Campus",
                    selectedBlock != null ? selectedBlock : "",
                    selectedFloor != null ? selectedFloor : "",
                    selectedStall != null ? selectedStall : "",
                    selectedFaultIndex,
                    issueTag,
                    notes,
                    severity,
                    severityScore,
                    urgent,
                    realPhotoUris
            );
            refreshOfflineDraftBanner();
            int pending = OfflineReportQueue.getPendingCount(requireContext());
            clearFormAfterQueue();
            GlassBanner.show(getActivity(), "No internet • Queued offline (" + pending + " pending) & will auto-sync");
            return;
        }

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
                realPhotoUris,
                buildAiTicketFields(),
                new DataManager.OnSubmitCallback() {
                    @Override
                    public void onSuccess(String ticketId, int xpAwarded, double waterSavedLiters) {
                        if (!isAdded()) return;
                        if (btnSubmit != null) {
                            btnSubmit.setEnabled(true);
                            btnSubmit.setAlpha(1f);
                        }
                        GlassBanner.show(getActivity(), "Report Dispatched (" + attachedPhotoCount + " photo"
                                + (attachedPhotoCount > 1 ? "s" : "") + ") • +" + xpAwarded + " XP");
                        if (getActivity() instanceof MainActivity) {
                            ((MainActivity) getActivity()).loadFragment(new HeatmapScreen(), false);
                        }
                    }

                    @Override
                    public void onFailure(String errorMessage) {
                        if (!isAdded()) return;
                        if (btnSubmit != null) {
                            btnSubmit.setEnabled(true);
                            btnSubmit.setAlpha(1f);
                        }
                        OfflineReportQueue.enqueue(
                                requireContext(),
                                selectedBuilding != null ? selectedBuilding : "UM Campus",
                                selectedBlock != null ? selectedBlock : "",
                                selectedFloor != null ? selectedFloor : "",
                                selectedStall != null ? selectedStall : "",
                                selectedFaultIndex,
                                issueTag,
                                notes,
                                severity,
                                severityScore,
                                urgent,
                                realPhotoUris
                        );
                        refreshOfflineDraftBanner();
                        int pending = OfflineReportQueue.getPendingCount(requireContext());
                        clearFormAfterQueue();
                        GlassBanner.show(getActivity(), "Queued offline (" + pending + " pending) • " + errorMessage);
                    }
                }
        );
    }

    /** KI-02: tells staff which engine triaged the report and whether Gemini actually checked the photo. */
    private java.util.Map<String, Object> buildAiTicketFields() {
        java.util.Map<String, Object> fields = new java.util.HashMap<>();
        if (lastAiEngine != null && !lastAiEngine.isEmpty()) {
            fields.put("aiEngine", lastAiEngine);
            fields.put("aiPhotoVerified", lastAiPhotoVerified);
            fields.put("aiConfidence", lastAiConfidence);
        }
        return fields;
    }

    private String resolveSelectedIssueTag() {
        if (aiDetectedIssueTag != null && !aiDetectedIssueTag.trim().isEmpty()) {
            return aiDetectedIssueTag.trim();
        }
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

    @NonNull
    private List<Uri> collectRealPhotoUris() {
        List<Uri> uris = new ArrayList<>();
        for (Uri uri : capturedPhotoUris) {
            if (uri != null && uris.size() < MAX_PHOTOS) {
                uris.add(uri);
            }
        }
        return uris;
    }

    @Nullable
    private Uri findFirstRealPhotoUri() {
        for (Uri uri : capturedPhotoUris) {
            if (uri != null) return uri;
        }
        return null;
    }

    private void launchDoorQrScanner() {
        if (!isAdded()) return;
        ScanOptions options = new ScanOptions();
        options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
        options.setPrompt("Point camera at a UM JieSync Door QR sticker");
        options.setBeepEnabled(true);
        options.setOrientationLocked(true);
        options.setCaptureActivity(PortraitCaptureActivity.class);
        qrScanLauncher.launch(options);
    }

    private void launchCameraCapture() {
        if (!isAdded()) return;
        if (!CameraAccess.isGranted(requireContext())) {
            // startCameraCapture() runs from the permission callback once the user allows it.
            cameraPermissionLauncher.launch(CameraAccess.PERMISSION);
            return;
        }
        startCameraCapture();
    }

    private void startCameraCapture() {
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
            // Never attach a placeholder here: a report must carry a real photo for the AI check.
            pendingCameraUri = null;
            GlassBanner.show(getActivity(), "Can't open the camera • Tap Gallery to add a photo");
        }
    }

    private void onPhotoAcquired(@Nullable Uri uri) {
        if (replacingPrimaryPhoto && !capturedPhotoUris.isEmpty()) {
            capturedPhotoUris.set(0, uri);
        } else if (capturedPhotoUris.size() < MAX_PHOTOS) {
            capturedPhotoUris.add(uri);
        }
        attachedPhotoCount = capturedPhotoUris.size();
        // Collect photo + user notes first; do NOT auto-run AI until user taps Analyze or Submit
        aiRequestToken++;
        isAiAnalyzing = false;
        hasCompletedAiTriage = false;
        hasValidFacilityPhoto = true;
        showCapturedPhotoUi();
        if (cardAiLoading != null) cardAiLoading.setVisibility(View.GONE);
        if (cardAiRejection != null) cardAiRejection.setVisibility(View.GONE);
        if (sectionAiTriage != null) sectionAiTriage.setVisibility(View.GONE);
        if (tvPreCaptureHint != null) tvPreCaptureHint.setVisibility(View.GONE);
        if (tvAiPrediction != null) {
            tvAiPrediction.setText("Photo Attached (" + attachedPhotoCount + "/" + MAX_PHOTOS + ") • Add notes or analyze");
        }
        if (btnReanalyzeAi != null) {
            btnReanalyzeAi.setVisibility(View.VISIBLE);
            btnReanalyzeAi.setText("Preview AI Triage (optional)");
        }
        showAnalyzeAndSubmitReady();
        GlassBanner.show(getActivity(), "Photo added — add a note if you like, then tap Analyze & Submit");
    }

    /**
     * KI-05: once a photo is attached, Submit is available straight away. Tapping it runs the Gemini
     * triage and submits automatically when the photo is accepted, so a resident no longer needs a
     * separate "Analyze" tap before "Submit".
     */
    private void showAnalyzeAndSubmitReady() {
        if (btnSubmit == null) return;
        boolean ready = attachedPhotoCount > 0 && !isAiAnalyzing;
        btnSubmit.setEnabled(ready);
        btnSubmit.setAlpha(ready ? 1f : 0.5f);
        btnSubmit.setText("Analyze & Submit (+10 XP)");
    }

    /**
     * KI-16: after a report is queued offline, clear the photo, notes and AI result (as an online
     * submit does) so the same report is not submitted twice. The location stays, because residents
     * often report a second fault in the same restroom.
     */
    private void clearFormAfterQueue() {
        capturedPhotoUris.clear();
        attachedPhotoCount = 0;
        replacingPrimaryPhoto = false;
        aiDetectedIssueTag = "";
        lastAiConfidenceLabel = "";
        lastAiEngine = "";
        lastAiPhotoVerified = false;
        lastAiConfidence = 0;
        hasVoiceAttached = false;
        if (btnVoiceNote != null) btnVoiceNote.setText("Voice Note");
        if (etIncidentNotes != null) {
            isProgrammaticNoteUpdate = true;
            etIncidentNotes.setText("");
            isProgrammaticNoteUpdate = false;
        }
        // Same as after an online submit: building, block and floor stay, the cubicle must be picked again
        selectedStall = null;
        updateLocationViews(false);
        showCapturedPhotoUi();
        if (btnReanalyzeAi != null) btnReanalyzeAi.setVisibility(View.GONE);
        if (btnSubmit != null) {
            btnSubmit.setEnabled(false);
            btnSubmit.setAlpha(0.5f);
            btnSubmit.setText("Submit Incident (+10 XP)");
        }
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

    private void runAiPhotoCaptureAndTriage(boolean autoSubmitOnValid) {
        if (capturedPhotoUris.isEmpty()) {
            capturedPhotoUris.add(null);
        }
        attachedPhotoCount = capturedPhotoUris.size();
        isAiAnalyzing = true;
        hasCompletedAiTriage = false;
        final int token = ++aiRequestToken;

        // Show captured photo + loading animation; keep triage results hidden until AI actually finishes
        showCapturedPhotoUi();
        setAiLoadingState(true);

        String loc = isLocationComplete()
                ? selectedBuilding + " " + selectedBlock + " (" + selectedFloor + ", " + selectedStall + ")"
                : (selectedBuilding != null
                        ? selectedBuilding + (selectedBlock != null ? " " + selectedBlock : "") + (selectedFloor != null ? " (" + selectedFloor + ")" : "")
                        : "the selected UM restroom");

        String currentNotes = (etIncidentNotes != null && etIncidentNotes.getText() != null)
                ? etIncidentNotes.getText().toString().trim()
                : "";

        AiTriageService.analyzeRestroomPhoto(
                requireContext(),
                findFirstRealPhotoUri(),
                loc,
                currentNotes,
                result -> {
                    if (!isAdded() || token != aiRequestToken) return;
                    isAiAnalyzing = false;
                    hasCompletedAiTriage = true;
                    setAiLoadingState(false);
                    applyAiTriageResult(result);
                    if (autoSubmitOnValid && result.isValidFacilityPhoto) {
                        proceedWithSubmission();
                    }
                }
        );
    }

    private void setAiLoadingState(boolean loading) {
        if (overlayPhotoAnalyzing != null) {
            overlayPhotoAnalyzing.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        if (cardAiLoading != null) {
            if (loading) {
                cardAiLoading.setVisibility(View.VISIBLE);
                cardAiLoading.setAlpha(0f);
                cardAiLoading.animate().alpha(1f).setDuration(200).start();
            } else {
                cardAiLoading.setVisibility(View.GONE);
            }
        }
        if (loading && sectionAiTriage != null) {
            sectionAiTriage.setVisibility(View.GONE);
        }
        if (loading && cardAiRejection != null) {
            cardAiRejection.setVisibility(View.GONE);
        }
        if (tvPreCaptureHint != null) {
            tvPreCaptureHint.setVisibility(View.GONE);
        }
        if (tvAiPrediction != null && loading) {
            tvAiPrediction.setText("Analyzing with Gemini AI...");
        }
        if (btnSubmit != null) {
            if (loading) {
                btnSubmit.setEnabled(false);
                btnSubmit.setAlpha(0.5f);
                btnSubmit.setText("Analyzing with AI...");
            }
        }
    }

    private void applyAiTriageResult(@NonNull AiTriageService.AiTriageResult result) {
        hasValidFacilityPhoto = result.isValidFacilityPhoto;
        if (!result.isValidFacilityPhoto) {
            if (sectionAiTriage != null) sectionAiTriage.setVisibility(View.GONE);
            if (cardAiRejection != null) cardAiRejection.setVisibility(View.VISIBLE);
            if (tvAiRejectionReason != null) {
                String reason = (result.rejectionReason != null && !result.rejectionReason.trim().isEmpty())
                        ? result.rejectionReason.trim()
                        : "Please retake a clear photo of the restroom or water dispenser issue.";
                tvAiRejectionReason.setText(reason);
            }
            if (tvAiPrediction != null) {
                tvAiPrediction.setText("Invalid Photo • Retake Required");
            }
            if (btnSubmit != null) {
                btnSubmit.setEnabled(false);
                btnSubmit.setAlpha(0.55f);
                btnSubmit.setText("Retake Facility Photo to Submit");
            }
            GlassBanner.show(getActivity(), "Photo not recognized as a restroom or water facility");
            return;
        }

        if (cardAiRejection != null) cardAiRejection.setVisibility(View.GONE);
        if (btnReanalyzeAi != null) {
            btnReanalyzeAi.setVisibility(View.VISIBLE);
            btnReanalyzeAi.setText("Re-analyze Photo + Notes with AI");
        }
        if (btnSubmit != null) {
            btnSubmit.setEnabled(true);
            btnSubmit.setAlpha(1f);
            btnSubmit.setText("Submit Incident (+10 XP)");
        }

        lastAiConfidenceLabel = result.engineLabel + " • " + result.confidencePercent + "% confidence";
        lastAiEngine = result.engineLabel;
        lastAiPhotoVerified = result.photoVerified;
        lastAiConfidence = result.confidencePercent;
        selectedFaultIndex = Math.max(0, Math.min(FAULT_OTHER_INDEX, result.faultIndex));
        aiDetectedIssueTag = (result.issueTag != null && !result.issueTag.trim().isEmpty())
                ? result.issueTag.trim()
                : AiTriageService.issueTagForIndex(selectedFaultIndex);
        activeSeverity = result.severity;
        activeSeverityScore = result.severityScore;
        activeUrgentDispatch = result.urgentDispatch;

        if (tvAiDetectedIssue != null) {
            tvAiDetectedIssue.setText(aiDetectedIssueTag);
        }
        // KI-02: only a Gemini result has looked at the photo; the offline estimate must not claim to be verified
        View root = getView();
        TextView tvSeverityHeading = root != null ? root.findViewById(R.id.tv_ai_severity_heading) : null;
        if (tvSeverityHeading != null) {
            tvSeverityHeading.setText(result.photoVerified ? "AI-Verified Severity" : "Estimated Severity (staff will confirm)");
        }

        bindSeverityCard(result.severity, result.severityScore, result.slaText, result.routingNote);

        // NEVER overwrite user-typed or voice-transcribed notes
        String existingNotes = (etIncidentNotes != null && etIncidentNotes.getText() != null)
                ? etIncidentNotes.getText().toString().trim()
                : "";
        if (etIncidentNotes != null && existingNotes.isEmpty()
                && result.suggestedNote != null && !result.suggestedNote.isEmpty()) {
            isProgrammaticNoteUpdate = true;
            etIncidentNotes.setText(result.suggestedNote);
            isProgrammaticNoteUpdate = false;
        }
        if (tvAiPrediction != null) {
            tvAiPrediction.setText(lastAiConfidenceLabel);
        }
        revealAiTriageSection();
        GlassBanner.show(getActivity(), result.engineLabel + " • " + result.issueTag
                + " (" + result.severity + ", " + result.confidencePercent + "%)");
    }

    private void revealAiTriageSection() {
        if (sectionAiTriage == null) return;
        sectionAiTriage.setVisibility(View.VISIBLE);
        sectionAiTriage.setAlpha(0f);
        sectionAiTriage.setTranslationY(22f);
        sectionAiTriage.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(280)
                .setInterpolator(new DecelerateInterpolator(2.0f))
                .start();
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
        if (!hasPhotos) {
            isAiAnalyzing = false;
            hasCompletedAiTriage = false;
            hasValidFacilityPhoto = true;
            aiRequestToken++;
            setAiLoadingState(false);
            if (sectionAiTriage != null) sectionAiTriage.setVisibility(View.GONE);
            if (cardAiRejection != null) cardAiRejection.setVisibility(View.GONE);
            if (tvAiPrediction != null) tvAiPrediction.setText("AI Ready • Tap Camera");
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
            addCard.setOnClickListener(v -> {
                replacingPrimaryPhoto = false;
                launchCameraCapture();
            });
            llPhotoStrip.addView(addCard);
        }
    }

    private void styleCategoryChips(int selectedIndex) {
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int onPrimary = ContextCompat.getColor(requireContext(), R.color.pure_white);
        int glassFill = ContextCompat.getColor(requireContext(), R.color.glass_card_fill);
        int glassStroke = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);

        for (int i = 0; i < categoryChips.length; i++) {
            MaterialButton chip = categoryChips[i];
            if (chip == null) continue;
            boolean selected = (i == selectedIndex);
            chip.setBackgroundTintList(ColorStateList.valueOf(selected ? BrandColors.primaryFill(requireContext()) : glassFill));
            chip.setTextColor(selected ? onPrimary : textPrimary);
            chip.setStrokeColor(ColorStateList.valueOf(selected ? primary : glassStroke));
            chip.setStrokeWidth(selected ? 0 : 2);
            chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void bindSeverityCard(String severity, int score, String slaLabel, String routingNote) {
        int redBg = ContextCompat.getColor(requireContext(), R.color.pill_red_bg);
        int redText = ContextCompat.getColor(requireContext(), R.color.pill_red_text);
        int amberBg = ContextCompat.getColor(requireContext(), R.color.pill_amber_bg);
        int amberText = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
        int emeraldBg = ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg);
        int emeraldText = ContextCompat.getColor(requireContext(), R.color.emerald_green);

        int pillBg = amberBg;
        int pillText = amberText;
        String prettySev = "Medium";
        if ("CRITICAL".equalsIgnoreCase(severity)) {
            pillBg = redBg;
            pillText = redText;
            prettySev = "Critical";
        } else if ("HIGH".equalsIgnoreCase(severity)) {
            pillBg = amberBg;
            pillText = amberText;
            prettySev = "High";
        } else if ("LOW".equalsIgnoreCase(severity)) {
            pillBg = emeraldBg;
            pillText = emeraldText;
            prettySev = "Low";
        }

        if (pillAiSeverityBg != null) pillAiSeverityBg.setCardBackgroundColor(pillBg);
        if (tvAiSeverityPill != null) {
            tvAiSeverityPill.setText(prettySev + " • " + score + "/5");
            tvAiSeverityPill.setTextColor(pillText);
        }
        if (tvAiSlaText != null) tvAiSlaText.setText(slaLabel);
        if (tvAiRoutingNote != null) tvAiRoutingNote.setText(routingNote);
    }

    private void applyFaultSelection(int index, boolean manualOverride) {
        selectedFaultIndex = index;
        styleCategoryChips(index);

        if (tilCustomIssue != null) {
            tilCustomIssue.setVisibility(index == FAULT_OTHER_INDEX ? View.VISIBLE : View.GONE);
        }

        // Only override AI severity/note when the user manually taps a different fault chip
        if (manualOverride) {
            activeSeverity = resolveSeverityForFault(index);
            activeSeverityScore = resolveSeverityScoreForFault(index);
            activeUrgentDispatch = activeSeverityScore >= 5 || index == 1;
            String slaLabel = AiTriageService.slaLabelForSeverity(activeSeverity, activeUrgentDispatch);
            String routingNote = AiTriageService.defaultRoutingForSeverity(activeSeverity, activeUrgentDispatch);
            bindSeverityCard(activeSeverity, activeSeverityScore, slaLabel, routingNote);
        }
    }

    private void applyBuildingDefaults(@Nullable String building, boolean resetPrevious) {
        if (resetPrevious) {
            selectedBlock = null;
            selectedFloor = null;
            selectedStall = null;
        }
        if (building == null || building.trim().isEmpty()) return;

        if (CampusDirectory.isWaterDispenser(building)) {
            String[] blocks = CampusDirectory.getBlocksFor(building);
            selectedBlock = blocks.length > 0 ? blocks[0] : "Main Wing";
            selectedFloor = "Ground Floor";
            selectedStall = "Water Dispenser Unit";
            return;
        }

        if (!isAdded()) return;
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_LOCATION, Context.MODE_PRIVATE);
        String key = CampusDirectory.normalizeZoneKey(building);
        if (selectedBlock == null) {
            String savedBlock = prefs.getString(KEY_LAST_BLOCK_PREFIX + key, null);
            if (savedBlock != null && containsOption(CampusDirectory.getBlocksFor(building), savedBlock)) {
                selectedBlock = savedBlock;
            }
        }
        if (selectedFloor == null) {
            String savedFloor = prefs.getString(KEY_LAST_FLOOR_PREFIX + key, null);
            if (savedFloor != null && containsOption(CampusDirectory.getFloorsFor(building), savedFloor)) {
                selectedFloor = savedFloor;
            }
        }
    }

    private void saveLastLocationPart(@Nullable String building, @NonNull String prefix, @Nullable String value) {
        if (!isAdded() || building == null || building.trim().isEmpty() || value == null || value.trim().isEmpty()) {
            return;
        }
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_LOCATION, Context.MODE_PRIVATE);
        String key = CampusDirectory.normalizeZoneKey(building);
        prefs.edit().putString(prefix + key, value.trim()).apply();
    }

    private boolean containsOption(@NonNull String[] options, @NonNull String target) {
        for (String opt : options) {
            if (target.equalsIgnoreCase(opt)) return true;
        }
        return false;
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
                tvLocationSource.setText("Step 1 • Entrance QR Scanned (Pick Cubicle / Sink)");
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
                tvFacilityDetail.setText("Scan entrance QR or pick Building, Block, Floor & Cubicle");
            } else {
                String flr = selectedFloor != null ? selectedFloor : "Select Floor";
                String stl = selectedStall != null ? selectedStall : "Tap Cubicle / Sink below";
                tvFacilityDetail.setText(flr + " • " + stl);
            }
        }

        stylePickerChip(btnPickBuilding, selectedBuilding, "Building", primary, textSecondary);
        stylePickerChip(btnPickBlock, selectedBlock, "Block", primary, textSecondary);
        stylePickerChip(btnPickFloor, selectedFloor, "Floor", primary, textSecondary);
        stylePickerChip(btnPickStall, selectedStall, "Cubicle", primary, textSecondary);
        refreshDuplicateCubicleGuard();
        // Never overwrite user/AI-drafted notes when location pickers change
    }

    private void refreshDuplicateCubicleGuard() {
        if (cardDuplicateGuard == null) return;
        if (!isLocationComplete()) {
            cardDuplicateGuard.setVisibility(View.GONE);
            return;
        }
        Ticket openTicket = DataManager.getInstance().findOpenTicketForStall(
                selectedBuilding, selectedBlock, selectedFloor, selectedStall);
        if (openTicket == null) {
            cardDuplicateGuard.setVisibility(View.GONE);
            return;
        }

        cardDuplicateGuard.setVisibility(View.VISIBLE);
        String myUid = LoginScreen.getCurrentUserId(requireContext());
        boolean isMyReport = myUid != null && !myUid.isEmpty() && myUid.equals(openTicket.getReporterUid());
        boolean alreadyUpvoted = myUid != null && !myUid.isEmpty() && openTicket.getUpvoterUids().contains(myUid);

        if (tvDuplicateTicketInfo != null) {
            int upvotes = openTicket.getUpvoteCount();
            String extra = isMyReport
                    ? "You reported this ticket • Track progress on Heatmap"
                    : (upvotes + " upvote" + (upvotes == 1 ? "" : "s") + " • ≥3 upvotes escalates to Urgent");
            tvDuplicateTicketInfo.setText(openTicket.getDisplayCode() + " • " + openTicket.getIssueLabel() + "\n" + extra);
        }
        if (btnUpvoteDuplicate != null) {
            if (isMyReport) {
                btnUpvoteDuplicate.setEnabled(false);
                btnUpvoteDuplicate.setAlpha(0.65f);
                btnUpvoteDuplicate.setText("Your Active Report (Cannot Self-Upvote)");
                btnUpvoteDuplicate.setOnClickListener(null);
            } else if (alreadyUpvoted) {
                btnUpvoteDuplicate.setEnabled(false);
                btnUpvoteDuplicate.setAlpha(0.75f);
                btnUpvoteDuplicate.setText("Already Upvoted ✓");
                btnUpvoteDuplicate.setOnClickListener(null);
            } else {
                btnUpvoteDuplicate.setEnabled(true);
                btnUpvoteDuplicate.setAlpha(1f);
                btnUpvoteDuplicate.setText("Upvote & Add Note/Photo (+3 XP)");
                btnUpvoteDuplicate.setOnClickListener(v -> showDuplicateUpvoteSheet(openTicket));
            }
        }
    }

    private void showDuplicateUpvoteSheet(@NonNull Ticket openTicket) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_upvote_sheet";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(tag);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(dp(34));

        View scrim = new View(requireContext());
        scrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.setBackgroundColor(Color.parseColor("#8A06090F"));
        scrim.setAlpha(0f);
        overlay.addView(scrim);

        LinearLayout sheet = new LinearLayout(requireContext());
        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sheetParams.setMargins(dp(12), dp(48), dp(12), dp(22));
        sheet.setLayoutParams(sheetParams);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.bg_bottom_sheet);
        sheet.setPadding(dp(20), dp(14), dp(20), dp(18));
        sheet.setClickable(true);
        sheet.setTranslationY(dp(280));
        sheet.setAlpha(0f);

        Runnable dismiss = () -> {
            scrim.animate().alpha(0f).setDuration(160).start();
            sheet.animate().translationY(dp(240)).alpha(0f).setDuration(180)
                    .withEndAction(() -> contentRoot.removeView(overlay)).start();
        };

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int amberText = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
        Uri attachedPhoto = findFirstRealPhotoUri();

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText("Upvote Active Ticket • " + openTicket.getDisplayCode());
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        String photoHint = attachedPhoto != null ? "\nYour attached photo will also be added to this ticket." : "";
        TextView tvSub = new TextView(requireContext());
        tvSub.setText(openTicket.getIssueLabel() + " • " + openTicket.getFullLocation()
                + "\nAdd an optional update note for JPPHB (≥3 upvotes escalates to Urgent)." + photoHint);
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, dp(4), 0, dp(12));
        sheet.addView(tvSub);

        android.widget.EditText etAddOn = new android.widget.EditText(requireContext());
        etAddOn.setHint("Optional extra note (e.g. water now flooding outside cubicle)...");
        String prefill = (etIncidentNotes != null && etIncidentNotes.getText() != null)
                ? etIncidentNotes.getText().toString().trim()
                : "";
        if (!prefill.isEmpty()) {
            etAddOn.setText(prefill);
            etAddOn.setSelection(prefill.length());
        }
        etAddOn.setTextColor(textPrimary);
        etAddOn.setHintTextColor(textSecondary);
        etAddOn.setTextSize(13.5f);
        etAddOn.setMinLines(2);
        etAddOn.setGravity(Gravity.TOP | Gravity.START);
        etAddOn.setBackgroundResource(R.drawable.bg_liquid_glass_pill);
        etAddOn.setPadding(dp(12), dp(10), dp(12), dp(10));
        sheet.addView(etAddOn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        MaterialButton btnConfirm = new MaterialButton(requireContext());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        cLp.topMargin = dp(12);
        btnConfirm.setLayoutParams(cLp);
        btnConfirm.setText("Confirm Upvote (+3 XP)");
        btnConfirm.setAllCaps(false);
        btnConfirm.setTextColor(Color.WHITE);
        btnConfirm.setTextSize(14f);
        btnConfirm.setTypeface(null, Typeface.BOLD);
        btnConfirm.setBackgroundTintList(ColorStateList.valueOf(BrandColors.warningFill(requireContext())));
        btnConfirm.setCornerRadius(dp(14));
        btnConfirm.setOnClickListener(v -> {
            btnConfirm.setEnabled(false);
            String addOnNote = etAddOn.getText() != null ? etAddOn.getText().toString().trim() : "";
            DataManager.getInstance().upvoteTicket(
                    requireContext(),
                    openTicket.getId(),
                    attachedPhoto,
                    addOnNote,
                    new DataManager.OnSubmitCallback() {
                        @Override
                        public void onSuccess(String ticketId, int xpAwarded, double waterSavedLiters) {
                            if (!isAdded()) return;
                            dismiss.run();
                            if (btnUpvoteDuplicate != null) {
                                btnUpvoteDuplicate.setEnabled(false);
                                btnUpvoteDuplicate.setText("Upvoted ✓ (+" + xpAwarded + " XP)");
                                btnUpvoteDuplicate.setAlpha(0.85f);
                            }
                            // KI-15: show the new count straight away; the live listener confirms it
                            if (tvDuplicateTicketInfo != null) {
                                int upvotes = openTicket.getUpvoteCount() + 1;
                                tvDuplicateTicketInfo.setText(openTicket.getDisplayCode() + " • " + openTicket.getIssueLabel()
                                        + "\n" + upvotes + " upvote" + (upvotes == 1 ? "" : "s")
                                        + (upvotes >= 3 ? " • Escalated to Urgent" : " • ≥3 upvotes escalates to Urgent"));
                            }
                            GlassBanner.show(getActivity(), "Upvoted " + openTicket.getDisplayCode() + " • +" + xpAwarded + " XP");
                        }

                        @Override
                        public void onFailure(String errorMessage) {
                            if (!isAdded()) return;
                            btnConfirm.setEnabled(true);
                            GlassBanner.show(getActivity(), errorMessage);
                        }
                    }
            );
        });
        sheet.addView(btnConfirm);

        MaterialButton btnCancel = new MaterialButton(requireContext());
        LinearLayout.LayoutParams xLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        xLp.topMargin = dp(6);
        btnCancel.setLayoutParams(xLp);
        btnCancel.setText("Cancel");
        btnCancel.setAllCaps(false);
        btnCancel.setTextColor(textPrimary);
        btnCancel.setBackgroundTintList(ColorStateList.valueOf(
                resolveThemeColor(com.google.android.material.R.attr.colorSurfaceVariant)));
        btnCancel.setCornerRadius(dp(14));
        btnCancel.setOnClickListener(v -> dismiss.run());
        sheet.addView(btnCancel);

        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        scrim.animate().alpha(1f).setDuration(180).start();
        sheet.animate().translationY(0f).alpha(1f).setDuration(240)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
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

    private void restoreOfflineDraft() {
        OfflineReportQueue.QueuedDraft draft = OfflineReportQueue.getLatestDraft(requireContext());
        if (draft == null) return;

        selectedBuilding = emptyToNull(draft.building);
        selectedBlock = emptyToNull(draft.block);
        selectedFloor = emptyToNull(draft.floor);
        selectedStall = emptyToNull(draft.stall);
        selectedFaultIndex = draft.faultIndex;
        capturedPhotoUris.clear();
        List<Uri> storedUris = draft.getPhotoUris();
        if (storedUris.isEmpty()) {
            capturedPhotoUris.add(null);
        } else {
            capturedPhotoUris.addAll(storedUris);
        }
        attachedPhotoCount = capturedPhotoUris.size();

        hasCompletedAiTriage = true;
        hasValidFacilityPhoto = true;
        aiDetectedIssueTag = draft.issueTag;
        showCapturedPhotoUi();
        updateLocationViews(false);
        activeSeverity = draft.severity;
        activeSeverityScore = draft.severityScore;
        activeUrgentDispatch = draft.urgentDispatch;
        if (tvAiDetectedIssue != null && !draft.issueTag.isEmpty()) {
            tvAiDetectedIssue.setText(draft.issueTag);
        }
        bindSeverityCard(activeSeverity, activeSeverityScore,
                AiTriageService.slaLabelForSeverity(activeSeverity, activeUrgentDispatch),
                AiTriageService.defaultRoutingForSeverity(activeSeverity, activeUrgentDispatch));
        revealAiTriageSection();
        if (!draft.notes.isEmpty() && etIncidentNotes != null) {
            isProgrammaticNoteUpdate = true;
            etIncidentNotes.setText(draft.notes);
            isProgrammaticNoteUpdate = false;
        }
        if (btnReanalyzeAi != null) {
            btnReanalyzeAi.setVisibility(View.VISIBLE);
            btnReanalyzeAi.setText("Re-analyze Photo + Notes with AI");
        }
        if (btnSubmit != null) {
            btnSubmit.setEnabled(true);
            btnSubmit.setAlpha(1f);
            btnSubmit.setText("Submit Incident (+10 XP)");
        }
        OfflineReportQueue.removeDraft(requireContext(), draft.draftId);
        refreshOfflineDraftBanner();
        GlassBanner.show(getActivity(), "Offline draft restored");
    }

    @Nullable
    private String emptyToNull(String value) {
        return (value == null || value.trim().isEmpty()) ? null : value;
    }

    private void refreshOfflineDraftBanner() {
        if (cardOfflineDraftBanner == null || !isAdded()) return;
        int pendingCount = OfflineReportQueue.getPendingCount(requireContext());
        OfflineReportQueue.QueuedDraft latest = OfflineReportQueue.getLatestDraft(requireContext());
        boolean hasDraft = pendingCount > 0 && latest != null;
        cardOfflineDraftBanner.setVisibility(hasDraft ? View.VISIBLE : View.GONE);
        if (hasDraft && tvDraftSummary != null) {
            String b = latest.building;
            String blk = latest.block;
            String st = latest.stall;
            String loc = (b.isEmpty() ? "Location pending" : b + (blk.isEmpty() ? "" : " " + blk))
                    + (st.isEmpty() ? "" : " • " + st);
            String summary = pendingCount > 1
                    ? "(" + pendingCount + " queued) " + loc
                    : loc;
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

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout listBox = new LinearLayout(requireContext());
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);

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
            listBox.addView(item);
        }

        int maxListH = (int) (getResources().getDisplayMetrics().heightPixels * 0.50f);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                options.length > 6 ? maxListH : ViewGroup.LayoutParams.WRAP_CONTENT);
        content.addView(scroll, scrollLp);

        card.addView(content);
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        cardParams.setMargins(dp(12), dp(36), dp(12), dp(24));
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
