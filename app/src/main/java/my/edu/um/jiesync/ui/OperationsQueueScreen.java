package my.edu.um.jiesync.ui;

import my.edu.um.jiesync.data.PhotoStore;
import my.edu.um.jiesync.util.BrandColors;
import my.edu.um.jiesync.util.CameraAccess;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Severity;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.SampleTickets;
import my.edu.um.jiesync.data.TicketRepository;
import my.edu.um.jiesync.data.TicketRepositoryProvider;
import my.edu.um.jiesync.data.TicketSorter;
import my.edu.um.jiesync.data.TicketStatus;
import my.edu.um.jiesync.model.CampusDirectory;
import my.edu.um.jiesync.model.RestroomFacility;
import my.edu.um.jiesync.model.WaterSavingsCalculator;
import my.edu.um.jiesync.util.DoorQrCodec;
import my.edu.um.jiesync.util.ImageCompressor;
import my.edu.um.jiesync.util.RemoteImageLoader;

/**
 * Screen 05: Production Operations Dispatch & Admin Dashboard (Module 4).
 *
 * Self-contained 4-tab Operations Shell:
 *   1. Queue    - Live Firestore ticket queue with status filter chips, KPI cards, sort & workflow actions
 *   2. Map      - Embedded interactive UM Campus Dispatch Map (stays inside Operations shell, 1-tap dispatch)
 *   3. Door QR  - Entrance-only Restroom Door QR Sticker Generator & PNG exporter
 *   4. Shift    - Staff/Admin profile, live shift metrics & Sign Out
 */
public class OperationsQueueScreen extends Fragment
        implements TicketAdapter.Listener, DataManager.OnDataChangeListener {

    private static final String STATE_SORT_MODE = "ops_sort_mode";
    private static final String STATE_STATUS_FILTER = "ops_status_filter";
    private static final String STATE_ACTIVE_TAB = "ops_active_tab";
    private static final String STATE_PROOF_TICKET_ID = "ops_proof_ticket_id";
    private static final String STATE_CONTRACTOR_NOTE = "ops_contractor_note";
    private static final String STATE_CAMERA_URI = "ops_camera_uri";
    private static final long TIME_REFRESH_INTERVAL_MS = 60_000L;

    private static final String FILTER_ALL = "ALL";
    private static final String FILTER_MINE = "MINE";
    private static final String FILTER_REPORTED = "REPORTED";
    private static final String FILTER_IN_PROGRESS = "IN_PROGRESS";
    private static final String FILTER_PENDING_VERIFY = "PENDING_VERIFICATION";

    private TicketRepository repository;
    private TicketAdapter adapter;
    @Nullable private TicketRepository.Subscription queueSubscription;
    @Nullable private TicketRepository.Subscription resolvedSubscription;
    private List<Ticket> latestTickets = new ArrayList<>();
    private TicketSorter.SortMode sortMode = TicketSorter.SortMode.URGENCY;
    private String statusFilter = FILTER_ALL;
    private boolean showingMapTab = false;
    private int resolvedTodayCount = 0;

    // Staff / Admin identity
    private String staffUid = "";
    private String staffName = "Maintenance Staff";
    private String staffEmail = "";
    private String staffRole = LoginScreen.ROLE_STAFF;

    // Proof-of-repair photo flow (saved across camera activity recreation)
    @Nullable private String proofTicketId;
    @Nullable private String pendingContractorNote;
    @Nullable private Uri cameraPhotoUri;
    private ActivityResultLauncher<Uri> takePhotoLauncher;
    private ActivityResultLauncher<String> cameraPermissionLauncher;
    private ActivityResultLauncher<PickVisualMediaRequest> pickPhotoLauncher;
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable timeRefresher = new Runnable() {
        @Override
        public void run() {
            if (adapter != null) adapter.refreshTimes();
            mainHandler.postDelayed(this, TIME_REFRESH_INTERVAL_MS);
        }
    };

    // Views — Queue
    private View opsContent;
    private AppBarLayout appBar;
    private RecyclerView rvTickets;
    private TextView tvOpsRoleBadge;
    private TextView tvSortLabel;
    private TextView tvSectionTitle;
    private TextView tvActiveCount;
    private TextView tvCountCritical;
    private TextView tvCountInProgress;
    private TextView tvCountResolved;
    private TextView tvEmptyMessage;
    private View progressLoading;
    private View layoutEmptyState;
    private Button btnAddSamples;
    private MaterialButton[] statusFilterChips;

    // Views — Embedded Operations Map
    private View opsMapContainer;
    private View opsAdminContainer;
    private LinearLayout llOpsAdminRoot;
    private boolean showingAdminTab = false;
    private WebView webviewOpsMap;
    private MaterialButton[] mapFilterChips;
    private String opsMapCategory = "ALL";
    private static final String[] OPS_MAP_CATEGORIES = {"ALL", "ISSUES", "ACADEMIC", "HOSTEL", "WATER"};
    private boolean opsMapInitialized = false;
    private boolean opsMapReady = false;

    // Views — Persistent 4-Tab Operations Dock
    private MaterialCardView pillQueue, pillMap, pillQr, pillShift;
    private ImageView ivQueue, ivMap, ivQr, ivShift;
    private TextView tvQueue, tvMap, tvQr, tvShift;

    private class OpsMapBridge {
        @JavascriptInterface
        public void onZoneClicked(String tag) {
            mainHandler.post(() -> {
                if (!isAdded()) return;
                RestroomFacility target = findFacilityByTag(tag);
                if (target != null) {
                    showStaffZoneDispatchSheet(target);
                }
            });
        }

        @JavascriptInterface
        public void onMapError(String reason) {
            mainHandler.post(() -> {
                if (isAdded()) toast("Campus map unavailable offline");
            });
        }
    }

    // ---- Lifecycle -------------------------------------------------------------------------

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            sortMode = TicketSorter.SortMode.valueOf(
                    savedInstanceState.getString(STATE_SORT_MODE, TicketSorter.SortMode.URGENCY.name()));
            statusFilter = savedInstanceState.getString(STATE_STATUS_FILTER, FILTER_ALL);
            showingMapTab = savedInstanceState.getBoolean(STATE_ACTIVE_TAB, false);
            proofTicketId = savedInstanceState.getString(STATE_PROOF_TICKET_ID);
            pendingContractorNote = savedInstanceState.getString(STATE_CONTRACTOR_NOTE);
            String savedUri = savedInstanceState.getString(STATE_CAMERA_URI);
            cameraPhotoUri = savedUri != null ? Uri.parse(savedUri) : null;
        }

        repository = TicketRepositoryProvider.get();

        takePhotoLauncher = registerForActivityResult(new ActivityResultContracts.TakePicture(), saved -> {
            if (Boolean.TRUE.equals(saved) && cameraPhotoUri != null) {
                showProofReviewSheet(cameraPhotoUri);
            } else {
                clearPendingProof();
            }
        });
        cameraPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (!isAdded()) return;
            String ticketId = proofTicketId;
            if (Boolean.TRUE.equals(granted) && ticketId != null) {
                startProofCamera(ticketId);
                return;
            }
            clearPendingProof();
            if (Boolean.TRUE.equals(granted)) return;
            if (CameraAccess.isBlockedAfterRefusal(this)) {
                toast("Camera is off for JieSync. Allow Camera in Settings, or choose a photo from the gallery.");
                CameraAccess.openAppSettings(requireContext());
            } else {
                toast("Camera access is needed to take a proof photo. You can also choose one from the gallery.");
            }
        });
        pickPhotoLauncher = registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
            if (uri != null) {
                showProofReviewSheet(uri);
            } else {
                clearPendingProof();
            }
        });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_operations_queue, container, false);

        loadStaffIdentity();

        opsContent = view.findViewById(R.id.ops_content);
        appBar = view.findViewById(R.id.ops_app_bar);
        rvTickets = view.findViewById(R.id.rv_tickets);
        tvOpsRoleBadge = view.findViewById(R.id.tv_ops_role_badge);
        tvSortLabel = view.findViewById(R.id.tv_sort_label);
        tvSectionTitle = view.findViewById(R.id.tv_section_title);
        tvActiveCount = view.findViewById(R.id.tv_active_count);
        tvCountCritical = view.findViewById(R.id.tv_count_critical);
        tvCountInProgress = view.findViewById(R.id.tv_count_in_progress);
        tvCountResolved = view.findViewById(R.id.tv_count_resolved);
        tvEmptyMessage = view.findViewById(R.id.tv_empty_message);
        progressLoading = view.findViewById(R.id.progress_ops);
        layoutEmptyState = view.findViewById(R.id.layout_empty_state);
        btnAddSamples = view.findViewById(R.id.btn_add_sample_tickets);

        opsMapContainer = view.findViewById(R.id.ops_map_container);
        opsAdminContainer = view.findViewById(R.id.ops_admin_container);
        llOpsAdminRoot = view.findViewById(R.id.ll_ops_admin_root);
        webviewOpsMap = view.findViewById(R.id.webview_ops_map);

        pillQueue = view.findViewById(R.id.pill_ops_queue);
        pillMap = view.findViewById(R.id.pill_ops_map);
        pillQr = view.findViewById(R.id.pill_ops_qr);
        pillShift = view.findViewById(R.id.pill_ops_shift);
        ivQueue = view.findViewById(R.id.iv_ops_queue);
        ivMap = view.findViewById(R.id.iv_ops_map);
        ivQr = view.findViewById(R.id.iv_ops_qr);
        ivShift = view.findViewById(R.id.iv_ops_shift);
        tvQueue = view.findViewById(R.id.tv_ops_queue);
        tvMap = view.findViewById(R.id.tv_ops_map);
        tvQr = view.findViewById(R.id.tv_ops_qr);
        tvShift = view.findViewById(R.id.tv_ops_shift);

        updateRoleHeader();

        adapter = new TicketAdapter(this);
        adapter.setCurrentStaff(staffUid, isAdmin());
        rvTickets.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvTickets.setAdapter(adapter);

        // Sort Pill
        View btnSort = view.findViewById(R.id.btn_sort_urgent);
        UiMotion.attachSpringPress(btnSort);
        btnSort.setOnClickListener(v -> showSortSheet());
        updateSortLabels();

        // Tappable KPI cards for quick filtering & Resolved Today sheet
        View cardKpiCritical = view.findViewById(R.id.card_kpi_critical);
        View cardKpiProgress = view.findViewById(R.id.card_kpi_in_progress);
        View cardKpiResolved = view.findViewById(R.id.card_kpi_resolved);
        if (cardKpiCritical != null) {
            UiMotion.attachSpringPress(cardKpiCritical);
            cardKpiCritical.setOnClickListener(v -> {
                sortMode = TicketSorter.SortMode.URGENCY;
                updateSortLabels();
                selectStatusFilter(FILTER_ALL);
                toast("Sorted by Critical SLA urgency");
            });
        }
        if (cardKpiProgress != null) {
            UiMotion.attachSpringPress(cardKpiProgress);
            cardKpiProgress.setOnClickListener(v -> selectStatusFilter(FILTER_IN_PROGRESS));
        }
        if (cardKpiResolved != null) {
            UiMotion.attachSpringPress(cardKpiResolved);
            cardKpiResolved.setOnClickListener(v -> showResolvedTodaySheet());
        }

        // Queue Status Filter Chips
        MaterialButton chipAll = view.findViewById(R.id.chip_ops_all);
        MaterialButton chipMine = view.findViewById(R.id.chip_ops_mine);
        MaterialButton chipReported = view.findViewById(R.id.chip_ops_reported);
        MaterialButton chipInProgress = view.findViewById(R.id.chip_ops_in_progress);
        MaterialButton chipPending = view.findViewById(R.id.chip_ops_pending_verify);
        statusFilterChips = new MaterialButton[]{chipAll, chipMine, chipReported, chipInProgress, chipPending};
        String[] filterKeys = {FILTER_ALL, FILTER_MINE, FILTER_REPORTED, FILTER_IN_PROGRESS, FILTER_PENDING_VERIFY};
        for (int i = 0; i < statusFilterChips.length; i++) {
            final String key = filterKeys[i];
            MaterialButton b = statusFilterChips[i];
            if (b != null) {
                UiMotion.attachSpringPress(b);
                b.setOnClickListener(v -> selectStatusFilter(key));
            }
        }
        styleStatusFilterChips();
        applyRoleToFilterChips();

        // Embedded Operations Map Controls
        View btnRecenter = view.findViewById(R.id.btn_ops_map_recenter);
        if (btnRecenter != null) {
            UiMotion.attachSpringPress(btnRecenter);
            btnRecenter.setOnClickListener(v -> {
                if (webviewOpsMap != null && opsMapReady) {
                    webviewOpsMap.evaluateJavascript("if (window.recenterUm) window.recenterUm();", null);
                }
            });
        }
        MaterialButton mapAll = view.findViewById(R.id.chip_map_all);
        MaterialButton mapIssues = view.findViewById(R.id.chip_map_issues);
        MaterialButton mapAcademic = view.findViewById(R.id.chip_map_academic);
        MaterialButton mapHostels = view.findViewById(R.id.chip_map_hostels);
        MaterialButton mapWater = view.findViewById(R.id.chip_map_water);
        // Same filters, in the same order, as the student Heatmap: All, Issues, Academic, Hostels, Water
        mapFilterChips = new MaterialButton[]{mapAll, mapIssues, mapAcademic, mapHostels, mapWater};
        String[] mapCats = OPS_MAP_CATEGORIES;
        for (int i = 0; i < mapFilterChips.length; i++) {
            final String cat = mapCats[i];
            MaterialButton b = mapFilterChips[i];
            if (b != null) {
                UiMotion.attachSpringPress(b);
                b.setOnClickListener(v -> {
                    opsMapCategory = cat;
                    styleMapFilterChips();
                    pushZonesToOpsMap();
                });
            }
        }
        styleMapFilterChips();

        // Persistent 4-Tab Operations Dock
        View tabQueue = view.findViewById(R.id.tab_ops_queue);
        View tabMap = view.findViewById(R.id.tab_ops_map);
        View tabQr = view.findViewById(R.id.tab_ops_qr);
        View tabShift = view.findViewById(R.id.tab_ops_shift);
        UiMotion.attachSpringPress(tabQueue, tabMap, tabQr, tabShift);

        tabQueue.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (showingMapTab || showingAdminTab) {
                switchMainView(false);
            } else {
                appBar.setExpanded(true);
                rvTickets.smoothScrollToPosition(0);
            }
        });
        tabMap.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            switchMainView(true);
        });
        tabQr.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            showDoorQrGeneratorSheet();
        });
        tabShift.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (isAdmin()) {
                switchToAdminTab();
            } else {
                showShiftProfileSheet();
            }
        });

        // Respect bottom system navigation bar inset cleanly without squashing tab icons
        View opsBottomBar = view.findViewById(R.id.ops_bottom_bar);
        if (opsBottomBar != null) {
            final int baseBottomPad = dp(8);
            ViewCompat.setOnApplyWindowInsetsListener(opsBottomBar, (v, insets) -> {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), baseBottomPad + bars.bottom);
                return insets;
            });
            ViewCompat.requestApplyInsets(opsBottomBar);
        }

        btnAddSamples.setOnClickListener(v -> addSampleTickets());

        switchMainView(showingMapTab);
        DataManager.getInstance().ensureListening(requireContext());

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        DataManager.getInstance().addListener(this);
        DataManager.getInstance().ensureListening(requireContext());

        queueSubscription = repository.listenToActiveTickets(new TicketRepository.QueueListener() {
            @Override
            public void onTicketsChanged(@NonNull List<Ticket> activeTickets) {
                latestTickets = activeTickets;
                renderQueue(false);
            }

            @Override
            public void onError(@NonNull Exception error) {
                showLoadError(error);
            }
        });
        resolvedSubscription = repository.listenToResolvedTodayCount(count -> {
            resolvedTodayCount = count;
            if (tvCountResolved != null) tvCountResolved.setText(String.valueOf(count));
        });
        mainHandler.postDelayed(timeRefresher, TIME_REFRESH_INTERVAL_MS);
    }

    @Override
    public void onStop() {
        super.onStop();
        DataManager.getInstance().removeListener(this);
        if (queueSubscription != null) queueSubscription.cancel();
        if (resolvedSubscription != null) resolvedSubscription.cancel();
        queueSubscription = null;
        resolvedSubscription = null;
        mainHandler.removeCallbacks(timeRefresher);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SORT_MODE, sortMode.name());
        outState.putString(STATE_STATUS_FILTER, statusFilter);
        outState.putBoolean(STATE_ACTIVE_TAB, showingMapTab);
        outState.putString(STATE_PROOF_TICKET_ID, proofTicketId);
        outState.putString(STATE_CONTRACTOR_NOTE, pendingContractorNote);
        outState.putString(STATE_CAMERA_URI, cameraPhotoUri != null ? cameraPhotoUri.toString() : null);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (rvTickets != null) rvTickets.setAdapter(null);
        if (webviewOpsMap != null) {
            webviewOpsMap.destroy();
            webviewOpsMap = null;
        }
        opsMapInitialized = false;
        opsMapReady = false;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        imageExecutor.shutdown();
    }

    @Override
    public void onDataChanged() {
        if (!isAdded()) return;
        mainHandler.post(() -> {
            if (!isAdded()) return;
            if (showingMapTab && opsMapReady) {
                pushZonesToOpsMap();
            }
            if (showingAdminTab && isAdmin()) {
                renderAdminConsole();
            }
        });
    }

    // ---- Tab Switching (Queue <-> Embedded UM Operations Map <-> Admin Console) --------------

    private void switchMainView(boolean showMap) {
        showingMapTab = showMap;
        showingAdminTab = false;
        if (opsContent != null) opsContent.setVisibility(showMap ? View.GONE : View.VISIBLE);
        if (opsMapContainer != null) opsMapContainer.setVisibility(showMap ? View.VISIBLE : View.GONE);
        if (opsAdminContainer != null) opsAdminContainer.setVisibility(View.GONE);

        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int secondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int activePillBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);

        styleDockTab(pillQueue, ivQueue, tvQueue, !showMap, activePillBg, primary, secondary);
        styleDockTab(pillMap, ivMap, tvMap, showMap, activePillBg, primary, secondary);
        styleDockTab(pillQr, ivQr, tvQr, false, activePillBg, primary, secondary);
        styleDockTab(pillShift, ivShift, tvShift, false, activePillBg, primary, secondary);

        if (showMap) {
            if (!opsMapInitialized) {
                initOpsMapWebView();
            } else if (opsMapReady) {
                pushZonesToOpsMap();
            }
        }
    }

    private void switchToAdminTab() {
        showingMapTab = false;
        showingAdminTab = true;
        if (opsContent != null) opsContent.setVisibility(View.GONE);
        if (opsMapContainer != null) opsMapContainer.setVisibility(View.GONE);
        if (opsAdminContainer != null) opsAdminContainer.setVisibility(View.VISIBLE);

        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int secondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int activePillBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);

        styleDockTab(pillQueue, ivQueue, tvQueue, false, activePillBg, primary, secondary);
        styleDockTab(pillMap, ivMap, tvMap, false, activePillBg, primary, secondary);
        styleDockTab(pillQr, ivQr, tvQr, false, activePillBg, primary, secondary);
        styleDockTab(pillShift, ivShift, tvShift, true, activePillBg, primary, secondary);

        renderAdminConsole();
    }

    private void renderAdminConsole() {
        if (llOpsAdminRoot == null || !isAdded()) return;
        llOpsAdminRoot.removeAllViews();

        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int amber = ContextCompat.getColor(requireContext(), R.color.ops_amber);
        int red = ContextCompat.getColor(requireContext(), R.color.emergency_red);
        int redBg = ContextCompat.getColor(requireContext(), R.color.pill_red_bg);
        int redText = ContextCompat.getColor(requireContext(), R.color.pill_red_text);
        int blueBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int cardFill = ContextCompat.getColor(requireContext(), R.color.glass_card_fill);
        int cardStroke = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);

        // 1. Compact Header Row with Title + Sign Out pill
        LinearLayout header = new LinearLayout(requireContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(requireContext());
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.setMarginEnd(dp(8));
        titleCol.setLayoutParams(tcLp);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvHdr = new TextView(requireContext());
        tvHdr.setText("Admin Console");
        tvHdr.setTextColor(textPrimary);
        tvHdr.setTextSize(19f);
        tvHdr.setTypeface(null, Typeface.BOLD);
        tvHdr.setMaxLines(1);
        tvHdr.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(tvHdr);

        TextView tvSub = new TextView(requireContext());
        tvSub.setText(staffName + " • System Admin");
        tvSub.setTextColor(emerald);
        tvSub.setTextSize(11.5f);
        tvSub.setTypeface(null, Typeface.BOLD);
        tvSub.setMaxLines(1);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(tvSub);
        header.addView(titleCol);

        MaterialButton btnTopSignOut = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        btnTopSignOut.setText("Sign Out");
        btnTopSignOut.setAllCaps(false);
        btnTopSignOut.setTextColor(redText);
        btnTopSignOut.setTextSize(11.5f);
        btnTopSignOut.setTypeface(null, Typeface.BOLD);
        btnTopSignOut.setBackgroundTintList(ColorStateList.valueOf(redBg));
        btnTopSignOut.setCornerRadius(dp(14));
        btnTopSignOut.setInsetTop(0);
        btnTopSignOut.setInsetBottom(0);
        btnTopSignOut.setMinWidth(0);
        btnTopSignOut.setMinimumWidth(0);
        btnTopSignOut.setMinHeight(dp(34));
        btnTopSignOut.setMinimumHeight(dp(34));
        btnTopSignOut.setPadding(dp(12), dp(4), dp(12), dp(4));
        btnTopSignOut.setOnClickListener(v -> {
            toast("Signed out • Admin session ended");
            if (getActivity() instanceof MainActivity) {
                LoginScreen.logout((MainActivity) getActivity());
            }
        });
        header.addView(btnTopSignOut);
        llOpsAdminRoot.addView(header);

        // Compute live metrics
        int critical = 0, slaTotal = 0, slaWithin = 0;
        long now = System.currentTimeMillis();
        for (Ticket t : latestTickets) {
            if (t.getSeverity() == Severity.CRITICAL && t.getStatus().canStaffAdvance()) critical++;
            if (t.getCreatedAt() != null) {
                slaTotal++;
                if (t.getCreatedAt().getTime() + t.getSeverity().getSlaMillis() >= now) {
                    slaWithin++;
                }
            }
        }
        int slaPct = slaTotal == 0 ? 100 : (int) Math.round((slaWithin * 100.0) / slaTotal);
        double totalWaterSaved = DataManager.getInstance().getTotalCampusWaterSavedLiters();

        // 2. Section 1: SDG 6 Impact 2x2 Compact KPI Grid
        TextView secKpi = new TextView(requireContext());
        secKpi.setText("SDG 6 Campus Analytics");
        secKpi.setTextColor(textPrimary);
        secKpi.setTextSize(13.5f);
        secKpi.setTypeface(null, Typeface.BOLD);
        secKpi.setPadding(0, dp(12), 0, dp(6));
        llOpsAdminRoot.addView(secKpi);

        LinearLayout row1 = new LinearLayout(requireContext());
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(createAdminKpiCard(WaterSavingsCalculator.formatWaterSaved(totalWaterSaved), "Water Saved", emerald, cardFill, cardStroke, dp(4), 0, null));
        row1.addView(createAdminKpiCard(slaPct + "%", "SLA On Time", primary, cardFill, cardStroke, 0, dp(4), null));
        llOpsAdminRoot.addView(row1);

        LinearLayout row2 = new LinearLayout(requireContext());
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(8);
        row2.setLayoutParams(r2Lp);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.addView(createAdminKpiCard(String.valueOf(latestTickets.size()), critical > 0 ? ("Active (" + critical + " Crit)") : "Active Queue", critical > 0 ? red : amber, cardFill, cardStroke, dp(4), 0, v -> switchMainView(false)));
        row2.addView(createAdminKpiCard(String.valueOf(resolvedTodayCount), "Resolved ▸", emerald, cardFill, cardStroke, 0, dp(4), v -> showResolvedTodaySheet()));
        llOpsAdminRoot.addView(row2);

        // 3. Section 2: Facility Health Watchlist (Single-line clean rows)
        List<RestroomFacility> facilities = new ArrayList<>(DataManager.getInstance().getFacilities("ALL", ""));
        Collections.sort(facilities, (a, b) -> {
            int cmp = Integer.compare(a.getHealthPercentage(), b.getHealthPercentage());
            if (cmp != 0) return cmp;
            return Integer.compare(b.getReportCount(), a.getReportCount());
        });
        if (!facilities.isEmpty()) {
            MaterialCardView watchCard = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wLp.topMargin = dp(10);
            watchCard.setLayoutParams(wLp);
            watchCard.setCardBackgroundColor(cardFill);
            watchCard.setRadius(dp(16));
            watchCard.setCardElevation(dp(1));
            watchCard.setStrokeColor(cardStroke);
            watchCard.setStrokeWidth(dp(1));

            LinearLayout wInner = new LinearLayout(requireContext());
            wInner.setOrientation(LinearLayout.VERTICAL);
            wInner.setPadding(dp(14), dp(11), dp(14), dp(11));

            TextView tvWatchHdr = new TextView(requireContext());
            tvWatchHdr.setText("Facility Health Watchlist");
            tvWatchHdr.setTextColor(textPrimary);
            tvWatchHdr.setTextSize(13f);
            tvWatchHdr.setTypeface(null, Typeface.BOLD);
            tvWatchHdr.setPadding(0, 0, 0, dp(6));
            wInner.addView(tvWatchHdr);

            int showCount = Math.min(3, facilities.size());
            for (int i = 0; i < showCount; i++) {
                RestroomFacility f = facilities.get(i);
                int pct = f.getHealthPercentage();
                int pctColor = pct < 75 ? red : (pct < 95 ? amber : emerald);

                LinearLayout wRow = new LinearLayout(requireContext());
                wRow.setOrientation(LinearLayout.HORIZONTAL);
                wRow.setGravity(Gravity.CENTER_VERTICAL);
                wRow.setPadding(0, dp(4), 0, dp(4));

                TextView tvName = new TextView(requireContext());
                LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                nLp.setMarginEnd(dp(8));
                tvName.setLayoutParams(nLp);
                tvName.setText(f.getName());
                tvName.setTextColor(textPrimary);
                tvName.setTextSize(12f);
                tvName.setMaxLines(1);
                tvName.setEllipsize(TextUtils.TruncateAt.END);
                wRow.addView(tvName);

                TextView tvPct = new TextView(requireContext());
                tvPct.setText(pct + "% · " + f.getReportCount() + " open");
                tvPct.setTextColor(pctColor);
                tvPct.setTextSize(11.5f);
                tvPct.setTypeface(null, Typeface.BOLD);
                tvPct.setMaxLines(1);
                wRow.addView(tvPct);
                wInner.addView(wRow);
            }
            watchCard.addView(wInner);
            llOpsAdminRoot.addView(watchCard);
        }

        // 4. Section 3: Staff Access & Role Management (FR1.2)
        TextView secStaff = new TextView(requireContext());
        secStaff.setText("Staff Access & Roles");
        secStaff.setTextColor(textPrimary);
        secStaff.setTextSize(13.5f);
        secStaff.setTypeface(null, Typeface.BOLD);
        secStaff.setPadding(0, dp(14), 0, dp(6));
        llOpsAdminRoot.addView(secStaff);

        MaterialCardView roleCard = new MaterialCardView(requireContext());
        roleCard.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        roleCard.setCardBackgroundColor(cardFill);
        roleCard.setRadius(dp(16));
        roleCard.setCardElevation(dp(1));
        roleCard.setStrokeColor(cardStroke);
        roleCard.setStrokeWidth(dp(1));

        LinearLayout roleInner = new LinearLayout(requireContext());
        roleInner.setOrientation(LinearLayout.VERTICAL);
        roleInner.setPadding(dp(14), dp(12), dp(14), dp(12));

        TextView tvRoleSub = new TextView(requireContext());
        tvRoleSub.setText("Assign or revoke Maintenance Staff access (@um.edu.my).");
        tvRoleSub.setTextColor(textSecondary);
        tvRoleSub.setTextSize(11.5f);
        tvRoleSub.setPadding(0, 0, 0, dp(8));
        roleInner.addView(tvRoleSub);

        TextInputLayout tilEmail = new TextInputLayout(requireContext(), null, com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox);
        tilEmail.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        tilEmail.setBoxCornerRadii(dp(12), dp(12), dp(12), dp(12));
        tilEmail.setHint("Staff email (@um.edu.my)");
        TextInputEditText etEmail = new TextInputEditText(tilEmail.getContext());
        etEmail.setSingleLine(true);
        etEmail.setTextSize(13f);
        etEmail.setTextColor(textPrimary);
        tilEmail.addView(etEmail);
        roleInner.addView(tilEmail);

        LinearLayout roleBtns = new LinearLayout(requireContext());
        roleBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = dp(8);
        roleBtns.setLayoutParams(rbLp);

        MaterialButton btnAssignStaff = new MaterialButton(requireContext());
        LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        asLp.setMarginEnd(dp(6));
        btnAssignStaff.setLayoutParams(asLp);
        btnAssignStaff.setMinHeight(dp(40));
        btnAssignStaff.setMinimumHeight(dp(40));
        btnAssignStaff.setText("Set Staff");
        btnAssignStaff.setMaxLines(1);
        btnAssignStaff.setEllipsize(TextUtils.TruncateAt.END);
        btnAssignStaff.setAllCaps(false);
        btnAssignStaff.setTextColor(Color.WHITE);
        btnAssignStaff.setTextSize(12f);
        btnAssignStaff.setTypeface(null, Typeface.BOLD);
        btnAssignStaff.setBackgroundTintList(ColorStateList.valueOf(BrandColors.successFill(requireContext())));
        btnAssignStaff.setCornerRadius(dp(12));
        btnAssignStaff.setInsetTop(0);
        btnAssignStaff.setInsetBottom(0);

        MaterialButton btnSetStudent = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        btnSetStudent.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnSetStudent.setMinHeight(dp(40));
        btnSetStudent.setMinimumHeight(dp(40));
        btnSetStudent.setText("Set Student");
        btnSetStudent.setMaxLines(1);
        btnSetStudent.setEllipsize(TextUtils.TruncateAt.END);
        btnSetStudent.setAllCaps(false);
        btnSetStudent.setTextColor(textPrimary);
        btnSetStudent.setTextSize(12f);
        btnSetStudent.setTypeface(null, Typeface.BOLD);
        btnSetStudent.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.glass_track_fill)));
        btnSetStudent.setCornerRadius(dp(12));
        btnSetStudent.setInsetTop(0);
        btnSetStudent.setInsetBottom(0);

        LinearLayout directoryList = new LinearLayout(requireContext());
        directoryList.setOrientation(LinearLayout.VERTICAL);

        Runnable refreshDirectory = () -> loadStaffDirectory(directoryList, textPrimary, textSecondary, primary, emerald, blueBg, redBg, redText);

        btnAssignStaff.setOnClickListener(v -> {
            String raw = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";
            provisionUserRole(raw, LoginScreen.ROLE_STAFF, btnAssignStaff, btnSetStudent, refreshDirectory);
        });
        btnSetStudent.setOnClickListener(v -> {
            String raw = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";
            provisionUserRole(raw, LoginScreen.ROLE_STUDENT, btnAssignStaff, btnSetStudent, refreshDirectory);
        });

        roleBtns.addView(btnAssignStaff);
        roleBtns.addView(btnSetStudent);
        roleInner.addView(roleBtns);
        roleCard.addView(roleInner);
        llOpsAdminRoot.addView(roleCard);

        // Live Staff & Admin Directory Card
        MaterialCardView dirCard = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams dirLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dirLp.topMargin = dp(10);
        dirCard.setLayoutParams(dirLp);
        dirCard.setCardBackgroundColor(cardFill);
        dirCard.setRadius(dp(16));
        dirCard.setCardElevation(dp(1));
        dirCard.setStrokeColor(cardStroke);
        dirCard.setStrokeWidth(dp(1));

        LinearLayout dirInner = new LinearLayout(requireContext());
        dirInner.setOrientation(LinearLayout.VERTICAL);
        dirInner.setPadding(dp(14), dp(12), dp(14), dp(12));

        TextView tvDirHdr = new TextView(requireContext());
        tvDirHdr.setText("Active Staff & Admin Accounts");
        tvDirHdr.setTextColor(textPrimary);
        tvDirHdr.setTextSize(13f);
        tvDirHdr.setTypeface(null, Typeface.BOLD);
        tvDirHdr.setPadding(0, 0, 0, dp(6));
        dirInner.addView(tvDirHdr);
        dirInner.addView(directoryList);
        dirCard.addView(dirInner);
        llOpsAdminRoot.addView(dirCard);

        refreshDirectory.run();

        // 5. Quick Admin Tools (Single-line compact buttons)
        LinearLayout quickRow = new LinearLayout(requireContext());
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qLp.topMargin = dp(10);
        quickRow.setLayoutParams(qLp);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);

        MaterialButton btnQrQuick = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        qrLp.setMarginEnd(dp(6));
        btnQrQuick.setLayoutParams(qrLp);
        btnQrQuick.setMinHeight(dp(40));
        btnQrQuick.setMinimumHeight(dp(40));
        btnQrQuick.setText("Door QR");
        btnQrQuick.setMaxLines(1);
        btnQrQuick.setEllipsize(TextUtils.TruncateAt.END);
        btnQrQuick.setAllCaps(false);
        btnQrQuick.setTextColor(primary);
        btnQrQuick.setTextSize(12f);
        btnQrQuick.setTypeface(null, Typeface.BOLD);
        btnQrQuick.setBackgroundTintList(ColorStateList.valueOf(blueBg));
        btnQrQuick.setCornerRadius(dp(12));
        btnQrQuick.setInsetTop(0);
        btnQrQuick.setInsetBottom(0);
        btnQrQuick.setOnClickListener(v -> showDoorQrGeneratorSheet());
        quickRow.addView(btnQrQuick);

        MaterialButton btnResolvedQuick = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        btnResolvedQuick.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnResolvedQuick.setMinHeight(dp(40));
        btnResolvedQuick.setMinimumHeight(dp(40));
        btnResolvedQuick.setText("Resolved Log");
        btnResolvedQuick.setMaxLines(1);
        btnResolvedQuick.setEllipsize(TextUtils.TruncateAt.END);
        btnResolvedQuick.setAllCaps(false);
        btnResolvedQuick.setTextColor(emerald);
        btnResolvedQuick.setTextSize(12f);
        btnResolvedQuick.setTypeface(null, Typeface.BOLD);
        btnResolvedQuick.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg)));
        btnResolvedQuick.setCornerRadius(dp(12));
        btnResolvedQuick.setInsetTop(0);
        btnResolvedQuick.setInsetBottom(0);
        btnResolvedQuick.setOnClickListener(v -> showResolvedTodaySheet());
        quickRow.addView(btnResolvedQuick);
        llOpsAdminRoot.addView(quickRow);
    }

    private MaterialCardView createAdminKpiCard(String value, String label, int accentColor,
                                                int fill, int stroke, int marginEnd, int marginStart,
                                                @Nullable View.OnClickListener onClick) {
        MaterialCardView card = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(marginEnd);
        lp.setMarginStart(marginStart);
        card.setLayoutParams(lp);
        card.setCardBackgroundColor(fill);
        card.setRadius(dp(14));
        card.setCardElevation(dp(1));
        card.setStrokeColor(stroke);
        card.setStrokeWidth(dp(1));
        if (onClick != null) {
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(onClick);
        }

        LinearLayout inner = new LinearLayout(requireContext());
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(12), dp(10), dp(12), dp(10));

        TextView tvVal = new TextView(requireContext());
        tvVal.setText(value);
        tvVal.setTextColor(accentColor);
        tvVal.setTextSize(19f);
        tvVal.setTypeface(null, Typeface.BOLD);
        tvVal.setMaxLines(1);
        inner.addView(tvVal);

        TextView tvLbl = new TextView(requireContext());
        tvLbl.setText(label);
        tvLbl.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
        tvLbl.setTextSize(11f);
        tvLbl.setMaxLines(1);
        tvLbl.setEllipsize(TextUtils.TruncateAt.END);
        inner.addView(tvLbl);

        card.addView(inner);
        return card;
    }

    private void loadStaffDirectory(LinearLayout container, int textPrimary, int textSecondary,
                                    int primary, int emerald, int blueBg, int redBg, int redText) {
        container.removeAllViews();
        TextView loading = new TextView(requireContext());
        loading.setText("Loading staff directory...");
        loading.setTextColor(textSecondary);
        loading.setTextSize(12f);
        container.addView(loading);

        FirebaseFirestore.getInstance().collection("users")
                .whereIn("role", Arrays.asList(LoginScreen.ROLE_STAFF, LoginScreen.ROLE_ADMIN))
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (!isAdded()) return;
                    container.removeAllViews();
                    if (snapshot == null || snapshot.isEmpty()) {
                        TextView empty = new TextView(requireContext());
                        empty.setText("No staff accounts provisioned yet.");
                        empty.setTextColor(textSecondary);
                        empty.setTextSize(12f);
                        container.addView(empty);
                        return;
                    }
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        String uid = doc.getId();
                        String name = doc.getString("fullName");
                        if (name == null || name.trim().isEmpty()) name = "UM Staff";
                        String email = doc.getString("email");
                        if (email == null) email = "";
                        String role = doc.getString("role");
                        if (role == null) role = LoginScreen.ROLE_STAFF;
                        boolean isRowAdmin = LoginScreen.ROLE_ADMIN.equalsIgnoreCase(role);

                        LinearLayout row = new LinearLayout(requireContext());
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(0, dp(6), 0, dp(6));

                        LinearLayout info = new LinearLayout(requireContext());
                        info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        info.setOrientation(LinearLayout.VERTICAL);

                        TextView tvN = new TextView(requireContext());
                        tvN.setText(name + (uid.equals(staffUid) ? " (You)" : ""));
                        tvN.setTextColor(textPrimary);
                        tvN.setTextSize(13f);
                        tvN.setTypeface(null, Typeface.BOLD);
                        tvN.setMaxLines(1);
                        tvN.setEllipsize(TextUtils.TruncateAt.END);
                        info.addView(tvN);

                        TextView tvE = new TextView(requireContext());
                        tvE.setText(email);
                        tvE.setTextColor(textSecondary);
                        tvE.setTextSize(11.5f);
                        tvE.setMaxLines(1);
                        tvE.setEllipsize(TextUtils.TruncateAt.END);
                        info.addView(tvE);
                        row.addView(info);

                        MaterialCardView pillCard = new MaterialCardView(requireContext());
                        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        pLp.setMarginStart(dp(6));
                        pillCard.setLayoutParams(pLp);
                        pillCard.setCardBackgroundColor(isRowAdmin ? blueBg : ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg));
                        pillCard.setRadius(dp(8));
                        pillCard.setCardElevation(0f);
                        pillCard.setStrokeWidth(0);

                        TextView pill = new TextView(requireContext());
                        pill.setText(isRowAdmin ? "ADMIN" : "STAFF");
                        pill.setTextColor(isRowAdmin ? primary : emerald);
                        pill.setTextSize(10f);
                        pill.setTypeface(null, Typeface.BOLD);
                        pill.setPadding(dp(7), dp(3), dp(7), dp(3));
                        pillCard.addView(pill);
                        row.addView(pillCard);

                        if (!isRowAdmin && !uid.equals(staffUid)) {
                            final String targetEmail = email;
                            MaterialButton btnRevoke = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
                            LinearLayout.LayoutParams rvLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
                            rvLp.setMarginStart(dp(6));
                            btnRevoke.setLayoutParams(rvLp);
                            btnRevoke.setText("Revoke");
                            btnRevoke.setAllCaps(false);
                            btnRevoke.setTextColor(redText);
                            btnRevoke.setTextSize(11f);
                            btnRevoke.setTypeface(null, Typeface.BOLD);
                            btnRevoke.setBackgroundTintList(ColorStateList.valueOf(redBg));
                            btnRevoke.setCornerRadius(dp(10));
                            btnRevoke.setMinWidth(0);
                            btnRevoke.setMinimumWidth(0);
                            btnRevoke.setPadding(dp(8), 0, dp(8), 0);
                            btnRevoke.setInsetTop(0);
                            btnRevoke.setInsetBottom(0);
                            btnRevoke.setOnClickListener(v -> provisionUserRole(
                                    targetEmail, LoginScreen.ROLE_STUDENT, btnRevoke, btnRevoke,
                                    () -> loadStaffDirectory(container, textPrimary, textSecondary, primary, emerald, blueBg, redBg, redText)));
                            row.addView(btnRevoke);
                        }

                        container.addView(row);
                    }
                })
                .addOnFailureListener(err -> {
                    if (!isAdded()) return;
                    container.removeAllViews();
                    TextView errTv = new TextView(requireContext());
                    errTv.setText("Could not load staff directory: " + messageOf(err));
                    errTv.setTextColor(redText);
                    errTv.setTextSize(12f);
                    container.addView(errTv);
                });
    }

    private void styleDockTab(MaterialCardView pill, ImageView icon, TextView label,
                              boolean active, int activeBg, int primary, int secondary) {
        if (pill != null) pill.setCardBackgroundColor(active ? activeBg : Color.TRANSPARENT);
        if (icon != null) icon.setImageTintList(ColorStateList.valueOf(active ? primary : secondary));
        if (label != null) {
            label.setTextColor(active ? primary : secondary);
            label.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void initOpsMapWebView() {
        if (webviewOpsMap == null || !isAdded()) return;
        opsMapInitialized = true;
        opsMapReady = false;
        WebSettings settings = webviewOpsMap.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUserAgentString(settings.getUserAgentString() + " UM-JieSync/1.0");
        webviewOpsMap.setBackgroundColor(Color.TRANSPARENT);
        webviewOpsMap.addJavascriptInterface(new OpsMapBridge(), "JieSyncMap");
        webviewOpsMap.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (!isAdded()) return;
                opsMapReady = true;
                pushZonesToOpsMap();
            }
        });
        String html = readMapAssetHtml();
        if (html != null) {
            webviewOpsMap.loadDataWithBaseURL("https://" + my.edu.um.jiesync.BuildConfig.DOOR_LINK_HOST + "/", html, "text/html", "UTF-8", null);
        } else {
            webviewOpsMap.loadUrl("file:///android_asset/um_map.html");
        }
    }

    @Nullable
    private String readMapAssetHtml() {
        try (InputStream is = requireContext().getAssets().open("um_map.html");
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private void pushZonesToOpsMap() {
        if (webviewOpsMap == null || !opsMapReady || !isAdded()) return;
        List<RestroomFacility> list = DataManager.getInstance().getFacilities(opsMapCategory, "");
        JSONArray arr = new JSONArray();
        for (RestroomFacility f : list) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("tag", f.getLocationTag());
                obj.put("lat", f.getLatitude());
                obj.put("lng", f.getLongitude());
                obj.put("status", f.getStatus());
                obj.put("activeCount", f.getReportCount());
                arr.put(obj);
            } catch (Exception ignored) {
            }
        }
        String jsonLiteral = JSONObject.quote(arr.toString());
        boolean isDark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        String js = "if (window.updateZones) window.updateZones(" + jsonLiteral + ", true, " + isDark + ");";
        webviewOpsMap.evaluateJavascript(js, null);
    }

    @Nullable
    private RestroomFacility findFacilityByTag(String tag) {
        if (tag == null) return null;
        for (RestroomFacility f : DataManager.getInstance().getFacilities("ALL", "")) {
            if (tag.equalsIgnoreCase(f.getLocationTag())) return f;
        }
        return null;
    }

    // ---- Staff-Specific Zone Dispatch Sheet (Opens When Tapping a Pin on Operations Map) ------

    private void showStaffZoneDispatchSheet(@NonNull RestroomFacility facility) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_ops_zone_sheet";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = createBaseOverlay(tag, 26);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(facility.getName());
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(18.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvMeta = new TextView(requireContext());
        tvMeta.setText(facility.getLocationTag() + " • " + facility.getHealthPercentage() + "% operational");
        tvMeta.setTextColor(textSecondary);
        tvMeta.setTextSize(12.5f);
        tvMeta.setPadding(0, dp(3), 0, dp(14));
        sheet.addView(tvMeta);

        List<Ticket> zoneTickets = findLiveTicketsForZone(facility.getLocationTag());

        if (zoneTickets.isEmpty()) {
            MaterialCardView okCard = new MaterialCardView(requireContext());
            okCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg));
            okCard.setRadius(dp(16));
            okCard.setCardElevation(0f);
            okCard.setStrokeWidth(0);
            TextView tvOk = new TextView(requireContext());
            tvOk.setText("No open tickets in " + facility.getLocationTag() + ". All fixtures operational.");
            tvOk.setTextColor(emerald);
            tvOk.setTextSize(13f);
            tvOk.setTypeface(null, Typeface.BOLD);
            tvOk.setPadding(dp(14), dp(14), dp(14), dp(14));
            okCard.addView(tvOk);
            sheet.addView(okCard);
        } else {
            ScrollView scroll = new ScrollView(requireContext());
            LinearLayout box = new LinearLayout(requireContext());
            box.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(box);

            for (Ticket t : zoneTickets) {
                MaterialCardView card = new MaterialCardView(requireContext());
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cLp.bottomMargin = dp(10);
                card.setLayoutParams(cLp);
                card.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
                card.setRadius(dp(16));
                card.setCardElevation(0f);
                card.setStrokeWidth(0);

                LinearLayout inner = new LinearLayout(requireContext());
                inner.setOrientation(LinearLayout.VERTICAL);
                inner.setPadding(dp(14), dp(12), dp(14), dp(12));

                TextView tvCode = new TextView(requireContext());
                tvCode.setText("Ticket #" + t.getDisplayCode() + " • " + t.getStatus().getLabel());
                tvCode.setTextColor(primary);
                tvCode.setTextSize(11.5f);
                tvCode.setTypeface(null, Typeface.BOLD);
                inner.addView(tvCode);

                TextView tvLoc = new TextView(requireContext());
                tvLoc.setText(t.getFullLocation());
                tvLoc.setTextColor(textPrimary);
                tvLoc.setTextSize(14f);
                tvLoc.setTypeface(null, Typeface.BOLD);
                tvLoc.setPadding(0, dp(3), 0, 0);
                inner.addView(tvLoc);

                TextView tvIssue = new TextView(requireContext());
                tvIssue.setText(t.getIssueLabel() + " • " + t.getSeverity().getLabel());
                tvIssue.setTextColor(textSecondary);
                tvIssue.setTextSize(12f);
                tvIssue.setPadding(0, dp(2), 0, dp(10));
                inner.addView(tvIssue);

                LinearLayout actions = new LinearLayout(requireContext());
                actions.setOrientation(LinearLayout.HORIZONTAL);

                OpsAction mapAction = OpsAction.forTicket(t, staffUid, isAdmin());
                if (mapAction != null && mapAction.isEnabled()) {
                    MaterialButton btnAct = new MaterialButton(requireContext());
                    LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, dp(40), 1.3f);
                    aLp.setMarginEnd(dp(6));
                    btnAct.setLayoutParams(aLp);
                    btnAct.setText(mapAction.label);
                    btnAct.setAllCaps(false);
                    btnAct.setTextColor(Color.WHITE);
                    btnAct.setTextSize(12f);
                    btnAct.setTypeface(null, Typeface.BOLD);
                    btnAct.setInsetTop(0);
                    btnAct.setInsetBottom(0);
                    btnAct.setCornerRadius(dp(12));
                    btnAct.setBackgroundTintList(ColorStateList.valueOf(
                            t.getStatus() == TicketStatus.DISPATCHED ? BrandColors.primaryFill(requireContext()) : BrandColors.successFill(requireContext())));
                    btnAct.setOnClickListener(v -> {
                        dismiss.run();
                        onPrimaryAction(t);
                    });
                    actions.addView(btnAct);
                }

                MaterialButton btnDet = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
                btnDet.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 0.8f));
                btnDet.setText("Details");
                btnDet.setAllCaps(false);
                btnDet.setTextColor(textPrimary);
                btnDet.setTextSize(12f);
                btnDet.setTypeface(null, Typeface.BOLD);
                btnDet.setInsetTop(0);
                btnDet.setInsetBottom(0);
                btnDet.setCornerRadius(dp(12));
                btnDet.setBackgroundTintList(ColorStateList.valueOf(
                        resolveThemeColor(com.google.android.material.R.attr.colorSurface)));
                btnDet.setOnClickListener(v -> {
                    dismiss.run();
                    onViewDetails(t);
                });
                actions.addView(btnDet);

                inner.addView(actions);
                card.addView(inner);
                box.addView(card);
            }

            int maxH = Math.min(dp(300), (int) (getResources().getDisplayMetrics().heightPixels * 0.44f));
            sheet.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, zoneTickets.size() > 2 ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        sheet.addView(createCloseSheetButton("Close", dismiss));
        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);
    }

    private List<Ticket> findLiveTicketsForZone(String zoneTag) {
        List<Ticket> matches = new ArrayList<>();
        String target = zoneTag.toUpperCase(Locale.ROOT);
        for (Ticket t : latestTickets) {
            String z = t.getZone() != null ? t.getZone().toUpperCase(Locale.ROOT) : "";
            if ("WATER_KK10".equals(target)) {
                if (z.contains("WATER") && z.contains("KK10")) matches.add(t);
            } else if (z.contains(target) && !(z.contains("WATER") && "KK10".equals(target))) {
                matches.add(t);
            }
        }
        return matches;
    }

    // ---- FR4.1: Queue Rendering, Filtering & Sorting -----------------------------------------

    /** The admin dispatches but never takes tickets, so the "Assigned to Me" chip is staff-only. */
    private void applyRoleToFilterChips() {
        if (statusFilterChips == null || statusFilterChips.length < 2 || statusFilterChips[1] == null) return;
        statusFilterChips[1].setVisibility(isAdmin() ? View.GONE : View.VISIBLE);
        if (isAdmin() && FILTER_MINE.equals(statusFilter)) {
            selectStatusFilter(FILTER_ALL);
        }
    }

    private void selectStatusFilter(String filter) {
        statusFilter = filter;
        styleStatusFilterChips();
        renderQueue(true);
    }

    private void styleStatusFilterChips() {
        if (statusFilterChips == null || !isAdded()) return;
        String[] keys = {FILTER_ALL, FILTER_MINE, FILTER_REPORTED, FILTER_IN_PROGRESS, FILTER_PENDING_VERIFY};
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int onPrimary = ContextCompat.getColor(requireContext(), R.color.pure_white);
        int glassFill = ContextCompat.getColor(requireContext(), R.color.glass_card_fill);
        int glassStroke = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);

        for (int i = 0; i < statusFilterChips.length; i++) {
            MaterialButton b = statusFilterChips[i];
            if (b == null) continue;
            boolean sel = keys[i].equals(statusFilter);
            b.setBackgroundTintList(ColorStateList.valueOf(sel ? BrandColors.primaryFill(requireContext()) : glassFill));
            b.setTextColor(sel ? onPrimary : textPrimary);
            b.setStrokeColor(ColorStateList.valueOf(sel ? primary : glassStroke));
            b.setStrokeWidth(sel ? 0 : 2);
            b.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void styleMapFilterChips() {
        if (mapFilterChips == null || !isAdded()) return;
        String[] cats = OPS_MAP_CATEGORIES;
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int glassFill = ContextCompat.getColor(requireContext(), R.color.glass_pill_fill);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);

        for (int i = 0; i < mapFilterChips.length; i++) {
            MaterialButton b = mapFilterChips[i];
            if (b == null) continue;
            boolean sel = cats[i].equals(opsMapCategory);
            b.setBackgroundTintList(ColorStateList.valueOf(sel ? BrandColors.primaryFill(requireContext()) : glassFill));
            b.setTextColor(sel ? Color.WHITE : textPrimary);
            b.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void renderQueue(boolean scrollToTop) {
        if (getView() == null) return;

        List<Ticket> filtered = new ArrayList<>();
        int critical = 0;
        int inProgress = 0;

        for (Ticket t : latestTickets) {
            if (t.getSeverity() == Severity.CRITICAL && t.getStatus().canStaffAdvance()) critical++;
            if (t.getStatus() == TicketStatus.DISPATCHED || t.getStatus() == TicketStatus.IN_REPAIR) inProgress++;

            boolean matches;
            if (FILTER_MINE.equals(statusFilter)) {
                matches = !TextUtils.isEmpty(staffUid) && staffUid.equals(t.getAssignedStaffUid());
            } else if (FILTER_REPORTED.equals(statusFilter)) {
                matches = t.getStatus() == TicketStatus.REPORTED;
            } else if (FILTER_IN_PROGRESS.equals(statusFilter)) {
                matches = t.getStatus() == TicketStatus.DISPATCHED || t.getStatus() == TicketStatus.IN_REPAIR;
            } else if (FILTER_PENDING_VERIFY.equals(statusFilter)) {
                matches = t.getStatus() == TicketStatus.PENDING_VERIFICATION;
            } else {
                matches = true;
            }
            if (matches) filtered.add(t);
        }

        Collections.sort(filtered, TicketSorter.comparator(sortMode));
        adapter.submitList(filtered, scrollToTop ? () -> rvTickets.scrollToPosition(0) : null);

        tvCountCritical.setText(String.valueOf(critical));
        tvCountInProgress.setText(String.valueOf(inProgress));
        tvActiveCount.setText(filtered.size() == 1 ? "1 ticket" : filtered.size() + " tickets");

        progressLoading.setVisibility(View.GONE);
        boolean empty = filtered.isEmpty();
        layoutEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            if (FILTER_ALL.equals(statusFilter)) {
                tvEmptyMessage.setText("No open tickets right now.\nNew resident reports will appear here live.");
            } else if (FILTER_MINE.equals(statusFilter)) {
                tvEmptyMessage.setText("No tickets currently assigned to you.");
            } else {
                tvEmptyMessage.setText("No tickets in this status filter right now.");
            }
            btnAddSamples.setVisibility(FILTER_ALL.equals(statusFilter) && isDebugBuild() ? View.VISIBLE : View.GONE);
        }

        if (showingMapTab && opsMapReady) {
            pushZonesToOpsMap();
        }
    }

    private void showLoadError(@NonNull Exception error) {
        if (getView() == null) return;
        progressLoading.setVisibility(View.GONE);
        String reason = error instanceof FirebaseFirestoreException
                && ((FirebaseFirestoreException) error).getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED
                ? "Permission denied. Sign in with a maintenance staff account."
                : messageOf(error);
        if (latestTickets.isEmpty()) {
            layoutEmptyState.setVisibility(View.VISIBLE);
            btnAddSamples.setVisibility(View.GONE);
            tvEmptyMessage.setText("Couldn't load tickets.\n" + reason);
        } else {
            toast("Live updates paused: " + reason);
        }
    }

    private void showSortSheet() {
        TicketSorter.SortMode[] modes = TicketSorter.SortMode.values();
        String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) labels[i] = modes[i].getDescription();

        showLiquidPickerSheet("Sort Operations Queue", labels, sortMode.getDescription(), "jiesync_ops_sort", chosen -> {
            for (int i = 0; i < modes.length; i++) {
                if (labels[i].equals(chosen)) {
                    sortMode = modes[i];
                    updateSortLabels();
                    renderQueue(true);
                    break;
                }
            }
        });
    }

    private void updateSortLabels() {
        if (tvSortLabel != null) tvSortLabel.setText("≡  Sort: " + sortMode.getPillLabel());
        if (tvSectionTitle != null) tvSectionTitle.setText(sortMode.getSectionTitle());
    }

    // ---- FR4.2: Status Updates & Proof Upload ------------------------------------------------

    @Override
    public void onPrimaryAction(@NonNull Ticket ticket) {
        TicketStatus current = ticket.getStatus();
        OpsAction action = OpsAction.forTicket(ticket, staffUid, isAdmin());
        if (action == null) return;
        switch (action.kind) {
            case DISPATCH:
            case REASSIGN:
                showAssignStaffPicker(ticket);
                return;
            case NONE:
                if (current == TicketStatus.REPORTED) {
                    toast("Ticket #" + ticket.getDisplayCode() + " is waiting for the admin to dispatch it");
                } else {
                    toast("Ticket #" + ticket.getDisplayCode() + " is assigned to "
                            + (!TextUtils.isEmpty(ticket.getAssignedStaffName()) ? ticket.getAssignedStaffName() : "another technician"));
                }
                return;
            default:
                break; // START_REPAIR / UPLOAD_PROOF: the assigned staff member continues below
        }
        if (current.requiresProofPhoto()) {
            chooseProofPhotoSource(ticket);
            return;
        }
        TicketStatus next = current.next();
        showConfirmActionSheet(
                next == TicketStatus.DISPATCHED ? "Accept & Dispatch Ticket?" : "Start On-Site Repair?",
                "Ticket #" + ticket.getDisplayCode() + " at " + ticket.getFullLocation()
                        + " will move from " + current.getLabel() + " to " + next.getLabel()
                        + ". The reporting resident will be notified immediately.",
                next == TicketStatus.DISPATCHED ? "Accept & Dispatch" : "Start Repair",
                next == TicketStatus.DISPATCHED
                        ? BrandColors.successFill(requireContext())
                        : BrandColors.primaryFill(requireContext()),
                () -> advanceStatus(ticket, current, next)
        );
    }

    private void advanceStatus(Ticket ticket, TicketStatus current, TicketStatus next) {
        String ticketId = ticket.getId();
        adapter.setBusy(ticketId, true);
        repository.advanceStatus(ticketId, current, staffUid, staffName, isAdmin(), new TicketRepository.Callback() {
            @Override
            public void onSuccess() {
                adapter.setBusy(ticketId, false);
                toast("Ticket #" + ticket.getDisplayCode() + " → " + next.getLabel());
            }

            @Override
            public void onFailure(@NonNull Exception error) {
                adapter.setBusy(ticketId, false);
                toast("Update failed: " + messageOf(error));
            }
        });
    }

    /**
     * Admin: pick any Maintenance Staff account to dispatch (REPORTED) or reassign (DISPATCHED / IN_REPAIR)
     * the ticket to. Staff are listed most available first, with their current active job count.
     */
    private void showAssignStaffPicker(@NonNull Ticket ticket) {
        if (!isAdded() || !isAdmin()) return;
        final TicketStatus expected = ticket.getStatus();
        toast("Loading staff list…");
        FirebaseFirestore.getInstance().collection("users")
                .whereEqualTo("role", LoginScreen.ROLE_STAFF)
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (!isAdded()) return;
                    if (snapshot == null || snapshot.isEmpty()) {
                        toast("No Maintenance Staff accounts yet. Set an account's role to STAFF in the Admin tab first.");
                        return;
                    }
                    final List<String[]> staff = new ArrayList<>(); // {uid, name, label}
                    final List<Integer> loads = new ArrayList<>();
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        String uid = doc.getId();
                        String name = doc.getString("fullName");
                        if (name == null || name.trim().isEmpty()) name = "UM Staff";
                        name = name.trim();
                        String email = doc.getString("email");
                        String handle = (email != null && email.contains("@")) ? email.substring(0, email.indexOf('@')) : "";
                        int load = 0;
                        for (Ticket t : latestTickets) {
                            if (uid.equals(t.getAssignedStaffUid())
                                    && (t.getStatus() == TicketStatus.DISPATCHED || t.getStatus() == TicketStatus.IN_REPAIR)) {
                                load++;
                            }
                        }
                        String label = name + (handle.isEmpty() ? "" : " (" + handle + ")")
                                + " · " + (load == 0 ? "Available" : load + " active job" + (load == 1 ? "" : "s"));
                        // keep the list sorted: most available first
                        int pos = 0;
                        while (pos < loads.size() && loads.get(pos) <= load) pos++;
                        staff.add(pos, new String[]{uid, name, label});
                        loads.add(pos, load);
                    }

                    String[] labels = new String[staff.size()];
                    String currentLabel = null;
                    for (int i = 0; i < staff.size(); i++) {
                        labels[i] = staff.get(i)[2];
                        if (staff.get(i)[0].equals(ticket.getAssignedStaffUid())) currentLabel = labels[i];
                    }
                    String title = expected == TicketStatus.REPORTED
                            ? "Dispatch #" + ticket.getDisplayCode() + " to…"
                            : "Reassign #" + ticket.getDisplayCode() + " to…";
                    showLiquidPickerSheet(title, labels, currentLabel, "jiesync_ops_assign_picker", picked -> {
                        for (String[] s : staff) {
                            if (!s[2].equals(picked)) continue;
                            if (s[0].equals(ticket.getAssignedStaffUid())) {
                                toast(s[1] + " already has this ticket");
                                return;
                            }
                            assignTicketTo(ticket, expected, s[0], s[1]);
                            return;
                        }
                    });
                })
                .addOnFailureListener(e -> {
                    if (isAdded()) toast("Couldn't load staff: " + messageOf(e));
                });
    }

    private void assignTicketTo(@NonNull Ticket ticket, @NonNull TicketStatus expected,
                                @NonNull String assigneeUid, @NonNull String assigneeName) {
        String ticketId = ticket.getId();
        adapter.setBusy(ticketId, true);
        repository.assignToStaff(ticketId, expected, staffUid, assigneeUid, assigneeName, new TicketRepository.Callback() {
            @Override
            public void onSuccess() {
                adapter.setBusy(ticketId, false);
                toast(expected == TicketStatus.REPORTED
                        ? "Ticket #" + ticket.getDisplayCode() + " dispatched to " + assigneeName
                        : "Ticket #" + ticket.getDisplayCode() + " reassigned to " + assigneeName);
            }

            @Override
            public void onFailure(@NonNull Exception error) {
                adapter.setBusy(ticketId, false);
                toast("Assign failed: " + messageOf(error));
            }
        });
    }

    private void chooseProofPhotoSource(Ticket ticket) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_ops_proof";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = createBaseOverlay(tag, 30);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText("Upload Proof of Repair");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(18.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(requireContext());
        tvSub.setText("Ticket #" + ticket.getDisplayCode() + " • " + ticket.getFullLocation());
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, dp(3), 0, dp(12));
        sheet.addView(tvSub);

        TextInputLayout tilNote = new TextInputLayout(requireContext(), null,
                com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox);
        tilNote.setHint("What did you fix? e.g. Replaced flush valve & tested flow");
        LinearLayout.LayoutParams tilLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tilLp.bottomMargin = dp(12);
        tilNote.setLayoutParams(tilLp);
        TextInputEditText etNote = new TextInputEditText(tilNote.getContext());
        etNote.setTextColor(textPrimary);
        etNote.setTextSize(13.5f);
        etNote.setMaxLines(3);
        if (!TextUtils.isEmpty(pendingContractorNote)) {
            etNote.setText(pendingContractorNote);
        }
        tilNote.addView(etNote);
        sheet.addView(tilNote);

        MaterialButton btnCamera = new MaterialButton(requireContext());
        LinearLayout.LayoutParams camLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        camLp.bottomMargin = dp(8);
        btnCamera.setLayoutParams(camLp);
        btnCamera.setText("Take Photo with Camera");
        btnCamera.setAllCaps(false);
        btnCamera.setTextColor(Color.WHITE);
        btnCamera.setTextSize(14f);
        btnCamera.setTypeface(null, Typeface.BOLD);
        btnCamera.setBackgroundTintList(ColorStateList.valueOf(BrandColors.successFill(requireContext())));
        btnCamera.setCornerRadius(dp(15));
        btnCamera.setOnClickListener(v -> {
            proofTicketId = ticket.getId();
            pendingContractorNote = etNote.getText() != null ? etNote.getText().toString().trim() : "";
            dismiss.run();
            launchCamera(ticket.getId());
        });
        sheet.addView(btnCamera);

        MaterialButton btnGallery = new MaterialButton(requireContext());
        btnGallery.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        btnGallery.setText("Choose Photo from Gallery");
        btnGallery.setAllCaps(false);
        btnGallery.setTextColor(Color.WHITE);
        btnGallery.setTextSize(14f);
        btnGallery.setTypeface(null, Typeface.BOLD);
        btnGallery.setBackgroundTintList(ColorStateList.valueOf(BrandColors.primaryFill(requireContext())));
        btnGallery.setCornerRadius(dp(15));
        btnGallery.setOnClickListener(v -> {
            proofTicketId = ticket.getId();
            pendingContractorNote = etNote.getText() != null ? etNote.getText().toString().trim() : "";
            dismiss.run();
            pickPhotoLauncher.launch(new PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                    .build());
        });
        sheet.addView(btnGallery);

        sheet.addView(createCloseSheetButton("Cancel", dismiss));
        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);
    }

    private void launchCamera(String ticketId) {
        if (!CameraAccess.isGranted(requireContext())) {
            // proofTicketId is already set; the permission callback starts the camera for it.
            cameraPermissionLauncher.launch(CameraAccess.PERMISSION);
            return;
        }
        startProofCamera(ticketId);
    }

    private void startProofCamera(String ticketId) {
        try {
            Context ctx = requireContext();
            File folder = new File(ctx.getCacheDir(), "proof_photos");
            if (!folder.exists() && !folder.mkdirs()) {
                throw new IOException("Cannot create photo folder");
            }
            File photoFile = new File(folder, "proof_" + ticketId + ".jpg");
            cameraPhotoUri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", photoFile);
            takePhotoLauncher.launch(cameraPhotoUri);
        } catch (IOException | IllegalArgumentException | ActivityNotFoundException | SecurityException e) {
            clearPendingProof();
            toast("Can't open camera: " + messageOf(e));
        }
    }

    /**
     * Step 2 of proof upload: the technician sees the photo, writes or edits the repair note, and only
     * then taps Submit. Nothing is uploaded until Submit (the photo used to upload as soon as it was taken).
     */
    private void showProofReviewSheet(@NonNull Uri photoUri) {
        final String ticketId = proofTicketId;
        if (!isAdded() || getActivity() == null || ticketId == null) {
            clearPendingProof();
            return;
        }
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_ops_proof_review";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        Ticket ticket = null;
        for (Ticket t : latestTickets) {
            if (ticketId.equals(t.getId())) { ticket = t; break; }
        }
        final Ticket reviewTicket = ticket;

        FrameLayout overlay = createBaseOverlay(tag, 30);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText("Review Repair Proof");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(18.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(requireContext());
        tvSub.setText(reviewTicket != null
                ? "Ticket #" + reviewTicket.getDisplayCode() + " • " + reviewTicket.getFullLocation()
                : "Check the photo and describe the repair before submitting.");
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, dp(3), 0, dp(10));
        sheet.addView(tvSub);

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout body = new LinearLayout(requireContext());
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);

        // Photo preview (decoded off the main thread)
        MaterialCardView photoCard = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(200));
        pcLp.bottomMargin = dp(12);
        photoCard.setLayoutParams(pcLp);
        photoCard.setRadius(dp(16));
        photoCard.setCardElevation(0f);
        ImageView ivPreview = new ImageView(requireContext());
        ivPreview.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ivPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivPreview.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.slate_gray));
        photoCard.addView(ivPreview);
        body.addView(photoCard);
        Context appContext = requireContext().getApplicationContext();
        imageExecutor.execute(() -> {
            Bitmap preview = decodePreview(appContext, photoUri, 1024);
            mainHandler.post(() -> {
                if (preview != null) ivPreview.setImageBitmap(preview);
            });
        });

        TextInputLayout tilNote = new TextInputLayout(requireContext(), null,
                com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox);
        tilNote.setHint("What did you fix? (required)");
        tilNote.setHelperText("e.g. Replaced flush valve & tested water flow");
        tilNote.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextInputEditText etNote = new TextInputEditText(tilNote.getContext());
        etNote.setTextColor(textPrimary);
        etNote.setTextSize(13.5f);
        etNote.setMinLines(2);
        etNote.setMaxLines(5);
        if (!TextUtils.isEmpty(pendingContractorNote)) etNote.setText(pendingContractorNote);
        tilNote.addView(etNote);
        body.addView(tilNote);

        int maxScrollH = (int) (getResources().getDisplayMetrics().heightPixels * 0.5f);
        sheet.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.post(() -> {
            if (scroll.getHeight() > maxScrollH) {
                scroll.getLayoutParams().height = maxScrollH;
                scroll.requestLayout();
            }
        });

        MaterialButton btnSubmit = new MaterialButton(requireContext());
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        sLp.topMargin = dp(12);
        btnSubmit.setLayoutParams(sLp);
        btnSubmit.setText("Submit Proof");
        btnSubmit.setAllCaps(false);
        btnSubmit.setTextColor(Color.WHITE);
        btnSubmit.setTextSize(14f);
        btnSubmit.setTypeface(null, Typeface.BOLD);
        btnSubmit.setBackgroundTintList(ColorStateList.valueOf(BrandColors.successFill(requireContext())));
        btnSubmit.setCornerRadius(dp(15));
        btnSubmit.setOnClickListener(v -> {
            String note = etNote.getText() != null ? etNote.getText().toString().trim() : "";
            if (note.length() < 5) {
                tilNote.setError("Please describe what you repaired");
                etNote.requestFocus();
                return;
            }
            tilNote.setError(null);
            dismiss.run();
            clearPendingProof();
            uploadProofPhoto(photoUri, ticketId, note);
        });
        sheet.addView(btnSubmit);

        MaterialButton btnRetake = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        rLp.topMargin = dp(6);
        btnRetake.setLayoutParams(rLp);
        btnRetake.setText("Change Photo");
        btnRetake.setAllCaps(false);
        btnRetake.setTextColor(textPrimary);
        btnRetake.setTextSize(13.5f);
        btnRetake.setTypeface(null, Typeface.BOLD);
        btnRetake.setCornerRadius(dp(14));
        btnRetake.setOnClickListener(v -> {
            pendingContractorNote = etNote.getText() != null ? etNote.getText().toString().trim() : "";
            dismiss.run();
            if (reviewTicket != null) {
                chooseProofPhotoSource(reviewTicket);
            } else {
                clearPendingProof();
            }
        });
        sheet.addView(btnRetake);

        Runnable cancel = () -> {
            dismiss.run();
            clearPendingProof();
            toast("Proof not submitted");
        };
        sheet.addView(createCloseSheetButton("Cancel", cancel));
        scrim.setOnClickListener(v -> cancel.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);
    }

    @Nullable
    private static Bitmap decodePreview(@NonNull Context context, @NonNull Uri uri, int maxSide) {
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                android.graphics.BitmapFactory.decodeStream(in, null, bounds);
            }
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                return android.graphics.BitmapFactory.decodeStream(in, null, opts);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private void uploadProofPhoto(@NonNull Uri photoUri, @NonNull String ticketId, @NonNull String contractorNote) {

        adapter.setBusy(ticketId, true);
        toast("Uploading repair proof photo...");

        Context appContext = requireContext().getApplicationContext();
        imageExecutor.execute(() -> {
            try {
                byte[] jpeg = ImageCompressor.compressForUpload(appContext.getContentResolver(), photoUri);
                mainHandler.post(() -> repository.completeWithProof(ticketId, jpeg, staffUid, staffName,
                        contractorNote, isAdmin(), new TicketRepository.Callback() {
                            @Override
                            public void onSuccess() {
                                adapter.setBusy(ticketId, false);
                                toast("Proof uploaded • Now awaiting resident verification");
                            }

                            @Override
                            public void onFailure(@NonNull Exception error) {
                                adapter.setBusy(ticketId, false);
                                toast("Upload failed: " + messageOf(error));
                            }
                        }));
            } catch (IOException e) {
                mainHandler.post(() -> {
                    adapter.setBusy(ticketId, false);
                    toast("Couldn't read photo: " + messageOf(e));
                });
            }
        });
    }

    private void clearPendingProof() {
        proofTicketId = null;
        pendingContractorNote = null;
        cameraPhotoUri = null;
    }

    // ---- Resolved Today Summary Sheet (jiesync_ops_resolved_sheet) -------------------------

    private void showResolvedTodaySheet() {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_ops_resolved_sheet";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = createBaseOverlay(tag, 26);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText("Resolved Today");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(requireContext());
        tvSub.setText("Loading today's resolved tickets...");
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, dp(3), 0, dp(12));
        sheet.addView(tvSub);

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout listBox = new LinearLayout(requireContext());
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);

        int maxH = Math.min(dp(360), (int) (getResources().getDisplayMetrics().heightPixels * 0.48f));
        sheet.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        sheet.addView(createCloseSheetButton("Close", dismiss));
        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);

        Calendar startOfToday = Calendar.getInstance();
        startOfToday.set(Calendar.HOUR_OF_DAY, 0);
        startOfToday.set(Calendar.MINUTE, 0);
        startOfToday.set(Calendar.SECOND, 0);
        startOfToday.set(Calendar.MILLISECOND, 0);

        FirebaseFirestore.getInstance().collection(Ticket.COLLECTION)
                .whereGreaterThanOrEqualTo(Ticket.FIELD_RESOLVED_AT, new Timestamp(startOfToday.getTime()))
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (!isAdded()) return;
                    listBox.removeAllViews();
                    List<DocumentSnapshot> resolvedDocs = new ArrayList<>();
                    if (snapshot != null) {
                        for (DocumentSnapshot doc : snapshot.getDocuments()) {
                            String st = doc.getString(Ticket.FIELD_STATUS);
                            if (TicketStatus.RESOLVED.name().equalsIgnoreCase(st)) {
                                resolvedDocs.add(doc);
                            }
                        }
                    }

                    tvSub.setText(resolvedDocs.size() == 1
                            ? "1 ticket resolved since midnight"
                            : resolvedDocs.size() + " tickets resolved since midnight");

                    if (resolvedDocs.isEmpty()) {
                        MaterialCardView emptyCard = new MaterialCardView(requireContext());
                        emptyCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
                        emptyCard.setRadius(dp(16));
                        emptyCard.setCardElevation(0f);
                        emptyCard.setStrokeWidth(0);
                        TextView tvEmpty = new TextView(requireContext());
                        tvEmpty.setText("No tickets resolved yet today.");
                        tvEmpty.setTextColor(textSecondary);
                        tvEmpty.setTextSize(13f);
                        tvEmpty.setPadding(dp(14), dp(16), dp(14), dp(16));
                        emptyCard.addView(tvEmpty);
                        listBox.addView(emptyCard);
                        return;
                    }

                    for (DocumentSnapshot doc : resolvedDocs) {
                        String id = doc.getId();
                        String shortId = id.length() > 6 ? id.substring(0, 6).toUpperCase(Locale.ROOT) : id.toUpperCase(Locale.ROOT);
                        String zone = doc.getString(Ticket.FIELD_ZONE);
                        String block = doc.getString(Ticket.FIELD_BLOCK);
                        String floor = doc.getString(Ticket.FIELD_FLOOR);
                        String issue = doc.getString(Ticket.FIELD_ISSUE_TYPE);
                        String staff = doc.getString(Ticket.FIELD_ASSIGNED_STAFF_NAME);
                        String note = doc.getString(Ticket.FIELD_CONTRACTOR_NOTE);
                        String resType = doc.getString(Ticket.FIELD_RESOLUTION_TYPE);
                        Date createdAt = doc.getDate(Ticket.FIELD_CREATED_AT);
                        Date completedAt = doc.getDate(Ticket.FIELD_COMPLETED_AT);
                        Date resolvedAt = doc.getDate(Ticket.FIELD_RESOLVED_AT);

                        Ticket temp = new Ticket(id).setZone(zone).setBlock(block).setFloor(floor).setIssueType(issue);
                        double waterSaved = WaterSavingsCalculator.calculateTicketWaterSaved(
                                issue, createdAt, completedAt != null ? completedAt : resolvedAt, resType);

                        MaterialCardView card = new MaterialCardView(requireContext());
                        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        cLp.bottomMargin = dp(10);
                        card.setLayoutParams(cLp);
                        card.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
                        card.setRadius(dp(16));
                        card.setCardElevation(0f);
                        card.setStrokeWidth(0);

                        LinearLayout inner = new LinearLayout(requireContext());
                        inner.setOrientation(LinearLayout.VERTICAL);
                        inner.setPadding(dp(14), dp(12), dp(14), dp(12));

                        String resBadge = Ticket.RESOLUTION_DISMISSED_INVALID.equalsIgnoreCase(resType)
                                ? "Dismissed Invalid" : "Verified Fix";
                        TextView tvHeader = new TextView(requireContext());
                        tvHeader.setText("Ticket #JS-" + shortId + " • " + resBadge);
                        tvHeader.setTextColor(Ticket.RESOLUTION_DISMISSED_INVALID.equalsIgnoreCase(resType) ? primary : emerald);
                        tvHeader.setTextSize(11.5f);
                        tvHeader.setTypeface(null, Typeface.BOLD);
                        inner.addView(tvHeader);

                        TextView tvLoc = new TextView(requireContext());
                        tvLoc.setText(temp.getLocationTitle() + " • " + temp.getIssueLabel());
                        tvLoc.setTextColor(textPrimary);
                        tvLoc.setTextSize(13.5f);
                        tvLoc.setTypeface(null, Typeface.BOLD);
                        tvLoc.setPadding(0, dp(3), 0, 0);
                        inner.addView(tvLoc);

                        StringBuilder meta = new StringBuilder();
                        if (!TextUtils.isEmpty(staff)) meta.append("By ").append(staff);
                        if (resolvedAt != null) {
                            if (meta.length() > 0) meta.append("  •  ");
                            meta.append(new SimpleDateFormat("h:mm a", Locale.getDefault()).format(resolvedAt));
                        }
                        if (waterSaved > 0) {
                            if (meta.length() > 0) meta.append("  •  ");
                            meta.append(WaterSavingsCalculator.formatWaterSaved(waterSaved)).append(" saved");
                        }
                        TextView tvMeta = new TextView(requireContext());
                        tvMeta.setText(meta.toString());
                        tvMeta.setTextColor(textSecondary);
                        tvMeta.setTextSize(11.5f);
                        tvMeta.setPadding(0, dp(3), 0, 0);
                        inner.addView(tvMeta);

                        if (!TextUtils.isEmpty(note)) {
                            TextView tvNote = new TextView(requireContext());
                            tvNote.setText("Note: “" + note.trim() + "”");
                            tvNote.setTextColor(textSecondary);
                            tvNote.setTextSize(11.5f);
                            tvNote.setPadding(0, dp(4), 0, 0);
                            inner.addView(tvNote);
                        }

                        card.addView(inner);
                        listBox.addView(card);
                    }
                })
                .addOnFailureListener(err -> {
                    if (!isAdded()) return;
                    tvSub.setText("Couldn't load resolved tickets: " + messageOf(err));
                });
    }

    // ---- Liquid Glass Ticket Details Sheet (With Inline Before/After Photos & Direct CTA) -----

    @Override
    public void onViewDetails(@NonNull Ticket t) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_ops_detail";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = createBaseOverlay(tag, 26);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);

        // Title + Status Row
        LinearLayout hdr = new LinearLayout(requireContext());
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvTitle.setText("Ticket #" + t.getDisplayCode());
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        hdr.addView(tvTitle);

        TextView tvStatus = new TextView(requireContext());
        tvStatus.setText(t.getStatus().getLabel());
        tvStatus.setTextColor(primary);
        tvStatus.setTextSize(11.5f);
        tvStatus.setTypeface(null, Typeface.BOLD);
        tvStatus.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable statusBg = new GradientDrawable();
        statusBg.setColor(ContextCompat.getColor(requireContext(), R.color.pill_blue_bg));
        statusBg.setCornerRadius(dp(12));
        tvStatus.setBackground(statusBg);
        hdr.addView(tvStatus);
        sheet.addView(hdr);

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout body = new LinearLayout(requireContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(10), 0, dp(6));
        scroll.addView(body);

        // Metadata Card
        MaterialCardView metaCard = new MaterialCardView(requireContext());
        metaCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
        metaCard.setRadius(dp(16));
        metaCard.setCardElevation(0f);
        metaCard.setStrokeWidth(0);
        LinearLayout metaInner = new LinearLayout(requireContext());
        metaInner.setOrientation(LinearLayout.VERTICAL);
        metaInner.setPadding(dp(14), dp(12), dp(14), dp(12));

        addMetaRow(metaInner, "Location", t.getFullLocation(), textSecondary, textPrimary);
        addMetaRow(metaInner, "Issue", t.getIssueLabel(), textSecondary, textPrimary);
        addMetaRow(metaInner, "AI Severity", TicketAdapter.severityChipText(t).replace("⚡ ", "").replace("⚙ ", ""), textSecondary, textPrimary);
        addMetaRow(metaInner, "Reported", formatTime(t.getCreatedAt()), textSecondary, textPrimary);
        if (!TextUtils.isEmpty(t.getAssignedStaffName())) {
            addMetaRow(metaInner, "Assigned To", t.getAssignedStaffName(), textSecondary, textPrimary);
        }
        if (t.getDispatchedAt() != null) addMetaRow(metaInner, "Dispatched", formatTime(t.getDispatchedAt()), textSecondary, textPrimary);
        if (t.getRepairStartedAt() != null) addMetaRow(metaInner, "Repair Started", formatTime(t.getRepairStartedAt()), textSecondary, textPrimary);
        if (t.getCompletedAt() != null) addMetaRow(metaInner, "Proof Uploaded", formatTime(t.getCompletedAt()), textSecondary, textPrimary);
        metaCard.addView(metaInner);
        body.addView(metaCard);

        // Contractor / Reporter Notes
        if (!TextUtils.isEmpty(t.getDescription())) {
            TextView tvNoteHdr = new TextView(requireContext());
            tvNoteHdr.setText("Incident & Voice Notes");
            tvNoteHdr.setTextColor(textSecondary);
            tvNoteHdr.setTextSize(11.5f);
            tvNoteHdr.setTypeface(null, Typeface.BOLD);
            tvNoteHdr.setPadding(0, dp(12), 0, dp(4));
            body.addView(tvNoteHdr);

            TextView tvDesc = new TextView(requireContext());
            tvDesc.setText("“" + t.getDescription().trim() + "”");
            tvDesc.setTextColor(textPrimary);
            tvDesc.setTextSize(13f);
            body.addView(tvDesc);
        }

        if (!TextUtils.isEmpty(t.getContractorNote())) {
            TextView tvCNoteHdr = new TextView(requireContext());
            tvCNoteHdr.setText("Contractor Repair Note");
            tvCNoteHdr.setTextColor(textSecondary);
            tvCNoteHdr.setTextSize(11.5f);
            tvCNoteHdr.setTypeface(null, Typeface.BOLD);
            tvCNoteHdr.setPadding(0, dp(10), 0, dp(4));
            body.addView(tvCNoteHdr);

            TextView tvCNote = new TextView(requireContext());
            tvCNote.setText("“" + t.getContractorNote().trim() + "”");
            tvCNote.setTextColor(emerald);
            tvCNote.setTextSize(13f);
            tvCNote.setTypeface(null, Typeface.BOLD);
            body.addView(tvCNote);
        }

        // Inline Before (up to 3 resident photos) & After Photo Strip (tappable to zoom!)
        List<String> residentPhotos = new ArrayList<>();
        for (String u : t.getPhotoUrls()) {
            if (hasPhoto(u) && residentPhotos.size() < 3) {
                residentPhotos.add(u);
            }
        }
        if (residentPhotos.isEmpty() && hasPhoto(t.getPhotoUrl())) {
            residentPhotos.add(t.getPhotoUrl());
        }
        boolean hasAfter = hasPhoto(t.getProofPhotoUrl());
        if (!residentPhotos.isEmpty() || hasAfter) {
            TextView tvPhotoHdr = new TextView(requireContext());
            tvPhotoHdr.setText("Photo Evidence (Tap to enlarge)");
            tvPhotoHdr.setTextColor(textSecondary);
            tvPhotoHdr.setTextSize(11.5f);
            tvPhotoHdr.setTypeface(null, Typeface.BOLD);
            tvPhotoHdr.setPadding(0, dp(14), 0, dp(6));
            body.addView(tvPhotoHdr);

            HorizontalScrollView photoScroll = new HorizontalScrollView(requireContext());
            photoScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout photoRow = new LinearLayout(requireContext());
            photoRow.setOrientation(LinearLayout.HORIZONTAL);
            int totalTiles = residentPhotos.size() + (hasAfter ? 1 : 0);
            for (int i = 0; i < residentPhotos.size(); i++) {
                String label = residentPhotos.size() == 1 ? "Before (Resident)" : "Resident #" + (i + 1);
                boolean addMargin = (i < totalTiles - 1);
                photoRow.addView(createInlinePhotoTileFixed(label, residentPhotos.get(i), addMargin));
            }
            if (hasAfter) {
                photoRow.addView(createInlinePhotoTileFixed("After (Proof)", t.getProofPhotoUrl(), false));
            }
            photoScroll.addView(photoRow);
            body.addView(photoScroll);
        }

        int maxScrollH = Math.min(dp(380), (int) (getResources().getDisplayMetrics().heightPixels * 0.52f));
        sheet.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxScrollH));

        // Direct Primary Action CTA inside Details Sheet (respecting ownership lock)
        OpsAction sheetAction = OpsAction.forTicket(t, staffUid, isAdmin());
        if (sheetAction != null) {
            boolean lockedByOther = !sheetAction.isEnabled();

            MaterialButton btnAdvance = new MaterialButton(requireContext());
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
            aLp.topMargin = dp(10);
            btnAdvance.setLayoutParams(aLp);
            btnAdvance.setAllCaps(false);
            btnAdvance.setTextColor(Color.WHITE);
            btnAdvance.setTextSize(14f);
            btnAdvance.setTypeface(null, Typeface.BOLD);
            btnAdvance.setCornerRadius(dp(15));
            if (lockedByOther) {
                btnAdvance.setText(sheetAction.label);
                btnAdvance.setEnabled(false);
                btnAdvance.setAlpha(0.55f);
                btnAdvance.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.slate_gray)));
            } else {
                btnAdvance.setText(sheetAction.label);
                boolean blue = sheetAction.kind == OpsAction.Kind.START_REPAIR || sheetAction.kind == OpsAction.Kind.REASSIGN;
                btnAdvance.setBackgroundTintList(ColorStateList.valueOf(
                        blue ? BrandColors.primaryFill(requireContext()) : BrandColors.successFill(requireContext())));
                btnAdvance.setOnClickListener(v -> {
                    dismiss.run();
                    onPrimaryAction(t);
                });
            }
            sheet.addView(btnAdvance);
        }

        // Release Ticket (for DISPATCHED tickets owned by current staff or ADMIN)
        if (t.getStatus() == TicketStatus.DISPATCHED
                && (isAdmin() || (!TextUtils.isEmpty(staffUid) && staffUid.equals(t.getAssignedStaffUid())))) {
            MaterialButton btnRelease = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
            rLp.topMargin = dp(6);
            btnRelease.setLayoutParams(rLp);
            btnRelease.setText("Release Ticket");
            btnRelease.setAllCaps(false);
            btnRelease.setTextColor(ContextCompat.getColor(requireContext(), R.color.pill_amber_text));
            btnRelease.setTextSize(13.5f);
            btnRelease.setTypeface(null, Typeface.BOLD);
            btnRelease.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.pill_amber_bg)));
            btnRelease.setCornerRadius(dp(14));
            btnRelease.setOnClickListener(v -> {
                dismiss.run();
                showConfirmActionSheet(
                        "Release Ticket?",
                        "Ticket #" + t.getDisplayCode() + " will return to Reported status so another technician can pick it up.",
                        "Release Ticket",
                        BrandColors.warningFill(requireContext()),
                        () -> {
                            adapter.setBusy(t.getId(), true);
                            repository.releaseTicket(t.getId(), staffUid, isAdmin(), new TicketRepository.Callback() {
                                @Override
                                public void onSuccess() {
                                    adapter.setBusy(t.getId(), false);
                                    toast("Ticket #" + t.getDisplayCode() + " released to queue");
                                }

                                @Override
                                public void onFailure(@NonNull Exception error) {
                                    adapter.setBusy(t.getId(), false);
                                    toast("Release failed: " + messageOf(error));
                                }
                            });
                        }
                );
            });
            sheet.addView(btnRelease);
        }

        // Dismiss Invalid / Duplicate (for REPORTED tickets or ADMIN)
        if ((t.getStatus() == TicketStatus.REPORTED || isAdmin()) && t.getStatus() != TicketStatus.RESOLVED) {
            MaterialButton btnDismiss = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
            dLp.topMargin = dp(6);
            btnDismiss.setLayoutParams(dLp);
            btnDismiss.setText("Dismiss Invalid / Duplicate");
            btnDismiss.setAllCaps(false);
            btnDismiss.setTextColor(ContextCompat.getColor(requireContext(), R.color.pill_red_text));
            btnDismiss.setTextSize(13.5f);
            btnDismiss.setTypeface(null, Typeface.BOLD);
            btnDismiss.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.pill_red_bg)));
            btnDismiss.setCornerRadius(dp(14));
            btnDismiss.setOnClickListener(v -> {
                dismiss.run();
                String[] reasons = {"Duplicate report", "No issue found on inspection", "Non-facility / spam photo"};
                showLiquidPickerSheet("Dismiss Invalid / Duplicate", reasons, null, "jiesync_ops_option_picker", reason -> {
                    adapter.setBusy(t.getId(), true);
                    repository.dismissInvalidTicket(t.getId(), staffUid, staffName, reason, new TicketRepository.Callback() {
                        @Override
                        public void onSuccess() {
                            adapter.setBusy(t.getId(), false);
                            toast("Ticket #" + t.getDisplayCode() + " dismissed (" + reason + ")");
                        }

                        @Override
                        public void onFailure(@NonNull Exception error) {
                            adapter.setBusy(t.getId(), false);
                            toast("Dismiss failed: " + messageOf(error));
                        }
                    });
                });
            });
            sheet.addView(btnDismiss);
        }

        sheet.addView(createCloseSheetButton("Close", dismiss));
        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);
    }

    private void addMetaRow(LinearLayout parent, String label, String value, int labelColor, int valueColor) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(5);
        row.setLayoutParams(lp);

        TextView tvL = new TextView(requireContext());
        tvL.setLayoutParams(new LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT));
        tvL.setText(label);
        tvL.setTextColor(labelColor);
        tvL.setTextSize(12f);
        row.addView(tvL);

        TextView tvV = new TextView(requireContext());
        tvV.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvV.setText(value);
        tvV.setTextColor(valueColor);
        tvV.setTextSize(12.5f);
        tvV.setTypeface(null, Typeface.BOLD);
        row.addView(tvV);

        parent.addView(row);
    }

    private View createInlinePhotoTileFixed(String caption, String photoRef, boolean addEndMargin) {
        MaterialCardView card = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(144), dp(124));
        if (addEndMargin) lp.setMarginEnd(dp(8));
        card.setLayoutParams(lp);
        card.setRadius(dp(14));
        card.setCardElevation(dp(2));
        card.setStrokeWidth(dp(1));
        card.setStrokeColor(ContextCompat.getColor(requireContext(), R.color.glass_card_stroke));

        FrameLayout frame = new FrameLayout(requireContext());
        ImageView iv = new ImageView(requireContext());
        iv.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImageResource(R.drawable.bg_before_leak_art);
        frame.addView(iv);

        TextView badge = new TextView(requireContext());
        badge.setText(caption);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(10.5f);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setBackgroundColor(Color.parseColor("#B30F172A"));
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        bLp.setMargins(dp(6), 0, 0, dp(6));
        frame.addView(badge, bLp);

        card.addView(frame);
        card.setOnClickListener(v -> showPhotoPreviewOverlay(caption, photoRef));
        RemoteImageLoader.load(requireContext(), photoRef, iv, R.drawable.bg_before_leak_art);
        return card;
    }

    private static boolean hasPhoto(@Nullable String url) {
        return PhotoStore.isDisplayable(url);
    }

    private void showPhotoPreviewOverlay(String title, String photoRef) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;
        final String tag = "jiesync_photo_viewer";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = createBaseOverlay(tag, 32);
        overlay.setBackgroundColor(Color.parseColor("#CC06090F"));

        LinearLayout card = new LinearLayout(requireContext());
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.setMargins(dp(18), dp(40), dp(18), dp(40));
        card.setLayoutParams(lp);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_bottom_sheet);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setClickable(true);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(title);
        tvTitle.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        card.addView(tvTitle);

        ImageView iv = new ImageView(requireContext());
        LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300));
        ivLp.topMargin = dp(12);
        iv.setLayoutParams(ivLp);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(iv);

        card.addView(createCloseSheetButton("Close", () -> contentRoot.removeView(overlay)));
        overlay.setOnClickListener(v -> contentRoot.removeView(overlay));
        overlay.addView(card);
        contentRoot.addView(overlay);

        RemoteImageLoader.load(requireContext(), photoRef, iv, R.drawable.bg_before_leak_art);
    }

    // ---- One-Per-Floor Door QR Sticker Generator Sheet ---------------------------------------

    private void showDoorQrGeneratorSheet() {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_admin_qr_sheet";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        // One sticker per floor: Building, Block, Floor (no per-cubicle stickers)
        final String[] selected = {"KK10", "Block B", "Ground Floor"};
        final Bitmap[] currentSticker = {null};

        FrameLayout overlay = createBaseOverlay(tag, 26);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int pillBlueBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText("Restroom QR Generator");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(18.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(requireContext());
        tvSub.setText("One sticker per floor: scanning fills Building, Block & Floor, so residents only take a photo and submit.");
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12f);
        tvSub.setPadding(0, dp(3), 0, dp(12));
        sheet.addView(tvSub);

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout body = new LinearLayout(requireContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        scroll.addView(body);

        // 3 Entrance Location Chips (Building, Block, Floor)
        LinearLayout row1 = new LinearLayout(requireContext());
        row1.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row1.setOrientation(LinearLayout.HORIZONTAL);

        MaterialButton btnBuilding = createQrPickerChip(selected[0], pillBlueBg, primary);
        MaterialButton btnBlock = createQrPickerChip(selected[1], pillBlueBg, primary);
        MaterialButton btnFloor = createQrPickerChip(selected[2], pillBlueBg, primary);

        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0, dp(36), 1.2f);
        c1.setMarginEnd(dp(4));
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0, dp(36), 0.95f);
        c2.setMarginEnd(dp(4));
        LinearLayout.LayoutParams c3 = new LinearLayout.LayoutParams(0, dp(36), 1.15f);

        row1.addView(btnBuilding, c1);
        row1.addView(btnBlock, c2);
        row1.addView(btnFloor, c3);
        body.addView(row1);

        MaterialCardView qrCard = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams qrCardLp = new LinearLayout.LayoutParams(dp(220), dp(264));
        qrCardLp.topMargin = dp(12);
        qrCard.setLayoutParams(qrCardLp);
        qrCard.setCardBackgroundColor(Color.WHITE);
        qrCard.setRadius(dp(18));
        qrCard.setCardElevation(dp(4));
        qrCard.setStrokeColor(emerald);
        qrCard.setStrokeWidth(dp(1));

        ImageView ivQr = new ImageView(requireContext());
        ivQr.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ivQr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivQr.setPadding(dp(6), dp(6), dp(6), dp(6));
        qrCard.addView(ivQr);
        body.addView(qrCard);

        TextView tvPayload = new TextView(requireContext());
        tvPayload.setTextColor(textSecondary);
        tvPayload.setTextSize(10.5f);
        tvPayload.setGravity(Gravity.CENTER);
        tvPayload.setPadding(dp(8), dp(8), dp(8), dp(4));
        body.addView(tvPayload);

        Runnable refreshQr = () -> {
            btnBuilding.setText(selected[0] + " ▾");
            btnBlock.setText(selected[1] + " ▾");
            btnFloor.setText(selected[2] + " ▾");
            Bitmap sticker = DoorQrCodec.renderDoorSticker(selected[0], selected[1], selected[2], null);
            if (sticker != null) {
                currentSticker[0] = sticker;
                ivQr.setImageBitmap(sticker);
            }
            tvPayload.setText(DoorQrCodec.encodePayload(selected[0], selected[1], selected[2], null));
        };
        refreshQr.run();

        btnBuilding.setOnClickListener(v -> showLiquidPickerSheet("Select Building / KK",
                CampusDirectory.getReportableBuildingNames(), selected[0], "jiesync_ops_option_picker", val -> {
                    selected[0] = val;
                    String[] blocks = CampusDirectory.getBlocksFor(val);
                    if (!Arrays.asList(blocks).contains(selected[1]) && blocks.length > 0) {
                        selected[1] = blocks[0];
                    }
                    String[] floors = CampusDirectory.getFloorsFor(val);
                    if (!Arrays.asList(floors).contains(selected[2]) && floors.length > 0) {
                        selected[2] = floors[0];
                    }
                    refreshQr.run();
                }));
        btnBlock.setOnClickListener(v -> showLiquidPickerSheet("Select Block",
                CampusDirectory.getBlocksFor(selected[0]), selected[1], "jiesync_ops_option_picker", val -> {
                    selected[1] = val;
                    refreshQr.run();
                }));
        btnFloor.setOnClickListener(v -> showLiquidPickerSheet("Select Floor",
                CampusDirectory.getFloorsFor(selected[0]), selected[2], "jiesync_ops_option_picker", val -> {
                    selected[2] = val;
                    refreshQr.run();
                }));

        int maxScrollH = Math.min(dp(370), (int) (getResources().getDisplayMetrics().heightPixels * 0.50f));
        sheet.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxScrollH));

        MaterialButton btnShare = new MaterialButton(requireContext());
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        sLp.topMargin = dp(10);
        btnShare.setLayoutParams(sLp);
        btnShare.setText("Share / Save Printable Sticker");
        btnShare.setAllCaps(false);
        btnShare.setTextColor(Color.WHITE);
        btnShare.setTextSize(14f);
        btnShare.setTypeface(null, Typeface.BOLD);
        btnShare.setBackgroundTintList(ColorStateList.valueOf(BrandColors.successFill(requireContext())));
        btnShare.setCornerRadius(dp(15));
        btnShare.setOnClickListener(v -> shareQrSticker(currentSticker[0], selected[0], selected[1], selected[2]));
        sheet.addView(btnShare);

        sheet.addView(createCloseSheetButton("Close", dismiss));
        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);
    }

    // ---- Staff / Admin Shift & Profile Sheet -------------------------------------------------

    private void showShiftProfileSheet() {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_ops_shift_sheet";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = createBaseOverlay(tag, 26);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int redText = ContextCompat.getColor(requireContext(), R.color.pill_red_text);
        int redBg = ContextCompat.getColor(requireContext(), R.color.pill_red_bg);

        boolean admin = isAdmin();

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(admin ? "UM System Admin Console" : "Maintenance Staff Shift");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout body = new LinearLayout(requireContext());
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);

        // Identity Summary Card
        MaterialCardView idCard = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams idLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        idLp.topMargin = dp(12);
        idCard.setLayoutParams(idLp);
        idCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
        idCard.setRadius(dp(16));
        idCard.setCardElevation(0f);
        idCard.setStrokeWidth(0);

        LinearLayout idInner = new LinearLayout(requireContext());
        idInner.setOrientation(LinearLayout.VERTICAL);
        idInner.setPadding(dp(14), dp(12), dp(14), dp(12));

        TextView tvName = new TextView(requireContext());
        tvName.setText(staffName);
        tvName.setTextColor(textPrimary);
        tvName.setTextSize(15.5f);
        tvName.setTypeface(null, Typeface.BOLD);
        idInner.addView(tvName);

        TextView tvEmail = new TextView(requireContext());
        tvEmail.setText((!staffEmail.isEmpty() ? staffEmail : "UM Operations")
                + " • " + (admin ? "ADMIN" : "STAFF"));
        tvEmail.setTextColor(textSecondary);
        tvEmail.setTextSize(12f);
        tvEmail.setPadding(0, dp(2), 0, dp(10));
        idInner.addView(tvEmail);

        int critical = 0, inProg = 0, slaTotal = 0, slaWithin = 0;
        long now = System.currentTimeMillis();
        for (Ticket t : latestTickets) {
            if (t.getSeverity() == Severity.CRITICAL && t.getStatus().canStaffAdvance()) critical++;
            if (t.getStatus() == TicketStatus.DISPATCHED || t.getStatus() == TicketStatus.IN_REPAIR) inProg++;
            if (t.getCreatedAt() != null) {
                slaTotal++;
                if (t.getCreatedAt().getTime() + t.getSeverity().getSlaMillis() >= now) {
                    slaWithin++;
                }
            }
        }

        TextView tvStats = new TextView(requireContext());
        tvStats.setText("Active Queue: " + latestTickets.size()
                + "  •  Critical: " + critical
                + "  •  In Progress: " + inProg
                + "  •  Resolved Today: " + resolvedTodayCount);
        tvStats.setTextColor(emerald);
        tvStats.setTextSize(12f);
        tvStats.setTypeface(null, Typeface.BOLD);
        idInner.addView(tvStats);

        idCard.addView(idInner);
        body.addView(idCard);

        if (admin) {
            // SDG 6 Campus Analytics Card (FR5.3)
            MaterialCardView sdgCard = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams sdgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sdgLp.topMargin = dp(10);
            sdgCard.setLayoutParams(sdgLp);
            sdgCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
            sdgCard.setRadius(dp(16));
            sdgCard.setCardElevation(0f);
            sdgCard.setStrokeWidth(0);

            LinearLayout sdgInner = new LinearLayout(requireContext());
            sdgInner.setOrientation(LinearLayout.VERTICAL);
            sdgInner.setPadding(dp(14), dp(12), dp(14), dp(12));

            TextView tvSdgHdr = new TextView(requireContext());
            tvSdgHdr.setText("SDG 6 Campus Analytics");
            tvSdgHdr.setTextColor(primary);
            tvSdgHdr.setTextSize(13.5f);
            tvSdgHdr.setTypeface(null, Typeface.BOLD);
            tvSdgHdr.setPadding(0, 0, 0, dp(8));
            sdgInner.addView(tvSdgHdr);

            double totalWaterSaved = DataManager.getInstance().getTotalCampusWaterSavedLiters();
            addMetaRow(sdgInner, "Water Saved", WaterSavingsCalculator.formatWaterSaved(totalWaterSaved), textSecondary, emerald);
            addMetaRow(sdgInner, "Active vs Resolved", latestTickets.size() + " active  •  " + resolvedTodayCount + " today", textSecondary, textPrimary);
            int slaPct = slaTotal == 0 ? 100 : (int) Math.round((slaWithin * 100.0) / slaTotal);
            String slaText = slaTotal == 0 ? "100% (no active SLA)" : slaPct + "% within SLA (" + slaWithin + "/" + slaTotal + ")";
            addMetaRow(sdgInner, "SLA Compliance", slaText, textSecondary, textPrimary);

            List<RestroomFacility> facilities = new ArrayList<>(DataManager.getInstance().getFacilities("ALL", ""));
            Collections.sort(facilities, (a, b) -> {
                int cmp = Integer.compare(a.getHealthPercentage(), b.getHealthPercentage());
                return cmp != 0 ? cmp : Integer.compare(b.getReportCount(), a.getReportCount());
            });
            if (!facilities.isEmpty()) {
                TextView tvHealthHdr = new TextView(requireContext());
                tvHealthHdr.setText("Top 3 Zones Needing Attention");
                tvHealthHdr.setTextColor(textSecondary);
                tvHealthHdr.setTextSize(11.5f);
                tvHealthHdr.setTypeface(null, Typeface.BOLD);
                tvHealthHdr.setPadding(0, dp(8), 0, dp(4));
                sdgInner.addView(tvHealthHdr);

                int limit = Math.min(3, facilities.size());
                for (int i = 0; i < limit; i++) {
                    RestroomFacility f = facilities.get(i);
                    int health = f.getHealthPercentage();
                    int hColor = health >= 85 ? emerald
                            : (health >= 65 ? ContextCompat.getColor(requireContext(), R.color.amber_warn)
                            : ContextCompat.getColor(requireContext(), R.color.emergency_red));
                    addMetaRow(sdgInner,
                            f.getLocationTag(),
                            health + "% operational",
                            textSecondary,
                            hColor);
                }
            }
            sdgCard.addView(sdgInner);
            body.addView(sdgCard);

            // Staff Provisioning Tool (FR1.2)
            MaterialCardView roleCard = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams roleLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            roleLp.topMargin = dp(10);
            roleCard.setLayoutParams(roleLp);
            roleCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
            roleCard.setRadius(dp(16));
            roleCard.setCardElevation(0f);
            roleCard.setStrokeWidth(0);

            LinearLayout roleInner = new LinearLayout(requireContext());
            roleInner.setOrientation(LinearLayout.VERTICAL);
            roleInner.setPadding(dp(14), dp(12), dp(14), dp(12));

            TextView tvRoleHdr = new TextView(requireContext());
            tvRoleHdr.setText("Staff Provisioning (FR1.2)");
            tvRoleHdr.setTextColor(textPrimary);
            tvRoleHdr.setTextSize(13.5f);
            tvRoleHdr.setTypeface(null, Typeface.BOLD);
            roleInner.addView(tvRoleHdr);

            TextView tvRoleSub = new TextView(requireContext());
            tvRoleSub.setText("Assign or revoke STAFF role for @um.edu.my accounts");
            tvRoleSub.setTextColor(textSecondary);
            tvRoleSub.setTextSize(11.5f);
            tvRoleSub.setPadding(0, dp(2), 0, dp(8));
            roleInner.addView(tvRoleSub);

            TextInputLayout tilEmail = new TextInputLayout(requireContext(), null,
                    com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox);
            tilEmail.setHint("Staff email (e.g. ali@um.edu.my)");
            TextInputEditText etEmail = new TextInputEditText(tilEmail.getContext());
            etEmail.setTextColor(textPrimary);
            etEmail.setTextSize(13f);
            etEmail.setSingleLine(true);
            tilEmail.addView(etEmail);
            roleInner.addView(tilEmail);

            LinearLayout roleBtns = new LinearLayout(requireContext());
            roleBtns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rbLp.topMargin = dp(8);
            roleBtns.setLayoutParams(rbLp);

            MaterialButton btnAssignStaff = new MaterialButton(requireContext());
            LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            asLp.setMarginEnd(dp(6));
            btnAssignStaff.setLayoutParams(asLp);
            btnAssignStaff.setText("Assign STAFF");
            btnAssignStaff.setAllCaps(false);
            btnAssignStaff.setTextColor(Color.WHITE);
            btnAssignStaff.setTextSize(12.5f);
            btnAssignStaff.setTypeface(null, Typeface.BOLD);
            btnAssignStaff.setBackgroundTintList(ColorStateList.valueOf(BrandColors.successFill(requireContext())));
            btnAssignStaff.setCornerRadius(dp(12));
            btnAssignStaff.setInsetTop(0);
            btnAssignStaff.setInsetBottom(0);

            MaterialButton btnSetStudent = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
            btnSetStudent.setLayoutParams(new LinearLayout.LayoutParams(0, dp(42), 1f));
            btnSetStudent.setText("Set STUDENT");
            btnSetStudent.setAllCaps(false);
            btnSetStudent.setTextColor(textPrimary);
            btnSetStudent.setTextSize(12.5f);
            btnSetStudent.setTypeface(null, Typeface.BOLD);
            btnSetStudent.setBackgroundTintList(ColorStateList.valueOf(
                    resolveThemeColor(com.google.android.material.R.attr.colorSurface)));
            btnSetStudent.setCornerRadius(dp(12));
            btnSetStudent.setInsetTop(0);
            btnSetStudent.setInsetBottom(0);

            btnAssignStaff.setOnClickListener(v -> {
                String raw = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";
                provisionUserRole(raw, LoginScreen.ROLE_STAFF, btnAssignStaff, btnSetStudent);
            });
            btnSetStudent.setOnClickListener(v -> {
                String raw = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";
                provisionUserRole(raw, LoginScreen.ROLE_STUDENT, btnAssignStaff, btnSetStudent);
            });

            roleBtns.addView(btnAssignStaff);
            roleBtns.addView(btnSetStudent);
            roleInner.addView(roleBtns);
            roleCard.addView(roleInner);
            body.addView(roleCard);
        }

        int maxScrollH = Math.min(dp(440), (int) (getResources().getDisplayMetrics().heightPixels * 0.58f));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, admin ? maxScrollH : ViewGroup.LayoutParams.WRAP_CONTENT));

        MaterialButton btnSignOut = new MaterialButton(requireContext());
        LinearLayout.LayoutParams outLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        outLp.topMargin = dp(12);
        btnSignOut.setLayoutParams(outLp);
        btnSignOut.setText("End Shift & Sign Out");
        btnSignOut.setAllCaps(false);
        btnSignOut.setTextColor(redText);
        btnSignOut.setTextSize(14f);
        btnSignOut.setTypeface(null, Typeface.BOLD);
        btnSignOut.setBackgroundTintList(ColorStateList.valueOf(redBg));
        btnSignOut.setCornerRadius(dp(15));
        btnSignOut.setOnClickListener(v -> {
            dismiss.run();
            toast("Signed out • Shift ended");
            if (getActivity() instanceof MainActivity) {
                LoginScreen.logout((MainActivity) getActivity());
            }
        });
        sheet.addView(btnSignOut);

        sheet.addView(createCloseSheetButton("Stay On Duty", dismiss));
        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);
    }

    // ---- Shared Liquid Glass Sheet Primitives ------------------------------------------------

    private interface OnSheetOptionPicked {
        void onPicked(String value);
    }

    private void showLiquidPickerSheet(String title, String[] options, @Nullable String current,
                                       String tag, OnSheetOptionPicked callback) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = createBaseOverlay(tag, 30);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int highlightBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(title);
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setPadding(0, 0, 0, dp(10));
        sheet.addView(tvTitle);

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout listBox = new LinearLayout(requireContext());
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);

        for (String opt : options) {
            boolean isCurrent = opt.equals(current);
            MaterialButton item = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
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
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
            lp.bottomMargin = dp(4);
            item.setLayoutParams(lp);
            item.setOnClickListener(v -> {
                dismiss.run();
                callback.onPicked(opt);
            });
            listBox.addView(item);
        }

        int maxListH = (int) (getResources().getDisplayMetrics().heightPixels * 0.46f);
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, options.length > 6 ? maxListH : ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(createCloseSheetButton("Cancel", dismiss));

        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);
    }

    private void showConfirmActionSheet(String title, String message, String confirmLabel,
                                        int confirmColor, Runnable onConfirm) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_ops_confirm";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = createBaseOverlay(tag, 28);
        View scrim = createScrim();
        overlay.addView(scrim);
        LinearLayout sheet = createBottomSheetCard();
        Runnable dismiss = () -> animateDismiss(contentRoot, overlay, scrim, sheet);
        sheet.addView(createGrabHandle());

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(title);
        tvTitle.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
        tvTitle.setTextSize(18.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvMsg = new TextView(requireContext());
        tvMsg.setText(message);
        tvMsg.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
        tvMsg.setTextSize(13f);
        tvMsg.setPadding(0, dp(6), 0, dp(16));
        sheet.addView(tvMsg);

        MaterialButton btnOk = new MaterialButton(requireContext());
        btnOk.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        btnOk.setText(confirmLabel);
        btnOk.setAllCaps(false);
        btnOk.setTextColor(Color.WHITE);
        btnOk.setTextSize(14.5f);
        btnOk.setTypeface(null, Typeface.BOLD);
        btnOk.setBackgroundTintList(ColorStateList.valueOf(confirmColor));
        btnOk.setCornerRadius(dp(15));
        btnOk.setOnClickListener(v -> {
            dismiss.run();
            onConfirm.run();
        });
        sheet.addView(btnOk);

        sheet.addView(createCloseSheetButton("Cancel", dismiss));
        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);
        animateReveal(scrim, sheet);
    }

    private FrameLayout createBaseOverlay(String tag, int elevationDp) {
        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(tag);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(dp(elevationDp));
        return overlay;
    }

    private View createScrim() {
        View scrim = new View(requireContext());
        scrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.setBackgroundColor(Color.parseColor("#8A06090F"));
        scrim.setAlpha(0f);
        return scrim;
    }

    private LinearLayout createBottomSheetCard() {
        LinearLayout sheet = new LinearLayout(requireContext());
        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sheetParams.setMargins(dp(12), dp(36), dp(12), dp(22));
        sheet.setLayoutParams(sheetParams);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.bg_bottom_sheet);
        sheet.setPadding(dp(20), dp(12), dp(20), dp(18));
        sheet.setClickable(true);
        sheet.setTranslationY(dp(320));
        sheet.setAlpha(0f);
        return sheet;
    }

    private View createGrabHandle() {
        View handle = new View(requireContext());
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(12);
        handle.setLayoutParams(handleLp);
        handle.setBackgroundColor(resolveThemeColor(android.R.attr.textColorSecondary));
        handle.setAlpha(0.35f);
        return handle;
    }

    private MaterialButton createCloseSheetButton(String label, Runnable dismiss) {
        MaterialButton btn = new MaterialButton(requireContext());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        lp.topMargin = dp(8);
        btn.setLayoutParams(lp);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
        btn.setBackgroundTintList(ColorStateList.valueOf(resolveThemeColor(com.google.android.material.R.attr.colorSurfaceVariant)));
        btn.setCornerRadius(dp(14));
        btn.setOnClickListener(v -> dismiss.run());
        return btn;
    }

    private void animateReveal(View scrim, View sheet) {
        scrim.animate().alpha(1f).setDuration(200).start();
        sheet.animate().translationY(0f).alpha(1f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
    }

    private void animateDismiss(ViewGroup root, View overlay, View scrim, View sheet) {
        scrim.animate().alpha(0f).setDuration(170).start();
        sheet.animate().translationY(dp(280)).alpha(0f).setDuration(190)
                .setInterpolator(new AccelerateInterpolator(1.6f))
                .withEndAction(() -> root.removeView(overlay))
                .start();
    }

    private MaterialButton createQrPickerChip(String label, int bgColor, int textColor) {
        MaterialButton btn = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        btn.setText(label + " ▾");
        btn.setAllCaps(false);
        btn.setTextSize(11.5f);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setTextColor(textColor);
        btn.setBackgroundTintList(ColorStateList.valueOf(bgColor));
        btn.setCornerRadius(dp(11));
        btn.setInsetTop(0);
        btn.setInsetBottom(0);
        btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        return btn;
    }

    private void shareQrSticker(@Nullable Bitmap sticker, String zone, String block, String floor) {
        if (sticker == null || !isAdded()) return;
        try {
            Context ctx = requireContext();
            File folder = new File(ctx.getCacheDir(), "qr_stickers");
            if (!folder.exists() && !folder.mkdirs()) throw new IOException("Could not create QR folder");
            String safeName = ("jiesync_qr_" + zone + "_" + block + "_" + floor)
                    .replaceAll("[^a-zA-Z0-9_-]", "_").toLowerCase(Locale.ROOT) + ".png";
            File outFile = new File(folder, safeName);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                sticker.compress(Bitmap.CompressFormat.PNG, 100, fos);
            }
            Uri uri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", outFile);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("image/png");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.putExtra(Intent.EXTRA_SUBJECT, "UM JieSync Restroom QR — " + zone + " " + block + " " + floor);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Share or Print Restroom QR Sticker"));
        } catch (Exception e) {
            toast("Could not export QR sticker: " + messageOf(e));
        }
    }

    // ---- Staff Identity & Helpers ------------------------------------------------------------

    private void loadStaffIdentity() {
        if (getContext() != null) {
            SharedPreferences prefs = requireContext().getSharedPreferences(LoginScreen.PREFS_NAME, Context.MODE_PRIVATE);
            String cachedUid = prefs.getString(LoginScreen.KEY_UID, "");
            String cachedName = prefs.getString(LoginScreen.KEY_FULL_NAME, "");
            String cachedEmail = prefs.getString(LoginScreen.KEY_EMAIL, "");
            String cachedRole = prefs.getString(LoginScreen.KEY_ROLE, LoginScreen.ROLE_STAFF);
            if (!cachedUid.isEmpty()) staffUid = cachedUid;
            if (!cachedName.isEmpty()) staffName = cachedName;
            if (!cachedEmail.isEmpty()) staffEmail = cachedEmail;
            if (!cachedRole.isEmpty()) staffRole = cachedRole;
        }

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;
        staffUid = user.getUid();
        if (!TextUtils.isEmpty(user.getEmail())) {
            staffEmail = user.getEmail();
            if ("Maintenance Staff".equals(staffName)) staffName = staffEmail;
        }
        FirebaseFirestore.getInstance().collection("users").document(staffUid).get()
                .addOnSuccessListener(doc -> {
                    if (doc == null || !doc.exists()) return;
                    Object fn = doc.get("fullName");
                    if (fn != null && !fn.toString().trim().isEmpty()) {
                        staffName = fn.toString().trim();
                    }
                    Object rl = doc.get("role");
                    if (rl != null && !rl.toString().trim().isEmpty()) {
                        staffRole = rl.toString().trim().toUpperCase(Locale.ROOT);
                    }
                    if (isAdded()) updateRoleHeader();
                });
    }

    private void provisionUserRole(String rawEmail, String targetRole,
                                   MaterialButton btn1, MaterialButton btn2) {
        provisionUserRole(rawEmail, targetRole, btn1, btn2, null);
    }

    private void provisionUserRole(String rawEmail, String targetRole,
                                   MaterialButton btn1, MaterialButton btn2,
                                   @Nullable Runnable onUpdated) {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        if (email.isEmpty() || !email.endsWith("@um.edu.my")) {
            toast("Enter a valid @um.edu.my email");
            return;
        }
        btn1.setEnabled(false);
        btn2.setEnabled(false);
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        db.collection("users")
                .whereEqualTo("email", email)
                .limit(1)
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (!isAdded()) return;
                    if (snapshot == null || snapshot.isEmpty()) {
                        btn1.setEnabled(true);
                        btn2.setEnabled(true);
                        toast("No user account found for " + email);
                        return;
                    }
                    DocumentSnapshot doc = snapshot.getDocuments().get(0);
                    doc.getReference().update(LoginScreen.KEY_ROLE, targetRole)
                            .addOnSuccessListener(unused -> {
                                if (!isAdded()) return;
                                btn1.setEnabled(true);
                                btn2.setEnabled(true);
                                toast("Updated " + email + " → " + targetRole);
                                if (onUpdated != null) onUpdated.run();
                            })
                            .addOnFailureListener(err -> {
                                if (!isAdded()) return;
                                btn1.setEnabled(true);
                                btn2.setEnabled(true);
                                toast("Role update failed: " + messageOf(err));
                            });
                })
                .addOnFailureListener(err -> {
                    if (!isAdded()) return;
                    btn1.setEnabled(true);
                    btn2.setEnabled(true);
                    toast("Lookup failed: " + messageOf(err));
                });
    }

    private boolean isAdmin() {
        return LoginScreen.ROLE_ADMIN.equalsIgnoreCase(staffRole);
    }

    private void updateRoleHeader() {
        if (adapter != null) {
            adapter.setCurrentStaff(staffUid, isAdmin());
        }
        if (tvShift != null) {
            tvShift.setText(isAdmin() ? "Admin" : "Shift");
        }
        if (ivShift != null) {
            ivShift.setImageResource(isAdmin() ? R.drawable.ic_nav_admin : R.drawable.ic_nav_shift);
        }
        applyRoleToFilterChips();
        if (tvOpsRoleBadge == null) return;
        if (isAdmin()) {
            tvOpsRoleBadge.setText("UM System Admin • " + staffName);
        } else {
            tvOpsRoleBadge.setText("JPPHB Maintenance • " + staffName);
        }
    }

    private void addSampleTickets() {
        btnAddSamples.setEnabled(false);
        String reporter = staffUid.isEmpty() ? "demo-student" : staffUid;
        Context appCtx = requireContext().getApplicationContext();
        // Read the sample fault photos off the main thread, then write the tickets with them
        imageExecutor.execute(() -> {
            List<byte[]> photos = new ArrayList<>();
            for (String asset : SampleTickets.FIRESTORE_SAMPLE_PHOTOS) {
                photos.add(readAssetBytes(appCtx, asset));
            }
            mainHandler.post(() -> {
                if (!isAdded()) return;
                repository.addSampleTickets(reporter, photos, new TicketRepository.Callback() {
                    @Override
                    public void onSuccess() {
                        if (btnAddSamples != null) btnAddSamples.setEnabled(true);
                        toast("3 sample tickets added");
                    }

                    @Override
                    public void onFailure(@NonNull Exception error) {
                        if (btnAddSamples != null) btnAddSamples.setEnabled(true);
                        toast("Couldn't add sample tickets: " + messageOf(error));
                    }
                });
            });
        });
    }

    /** Bytes of an asset file, or an empty array if it is missing (sample photos ship in debug builds only). */
    @NonNull
    private static byte[] readAssetBytes(@NonNull Context ctx, @NonNull String path) {
        try (InputStream is = ctx.getAssets().open(path);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private boolean isDebugBuild() {
        return (requireContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    private void toast(String message) {
        if (isAdded()) {
            GlassBanner.show(getActivity(), message);
        }
    }

    private static String formatTime(@Nullable Date date) {
        if (date == null) return "–";
        String clock = new SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(date);
        return clock + " (" + TicketAdapter.formatDuration(System.currentTimeMillis() - date.getTime()) + " ago)";
    }

    private static String messageOf(Exception e) {
        String message = e.getLocalizedMessage();
        return message != null ? message : e.getClass().getSimpleName();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int resolveThemeColor(int attr) {
        TypedValue tv = new TypedValue();
        requireContext().getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
