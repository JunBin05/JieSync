package my.edu.um.jiesync;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ScrollView;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.widget.NestedScrollView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketStatus;
import my.edu.um.jiesync.notifications.NotificationHelper;
import my.edu.um.jiesync.ui.HeatmapScreen;
import my.edu.um.jiesync.ui.LoginScreen;
import my.edu.um.jiesync.ui.OperationsQueueScreen;
import my.edu.um.jiesync.ui.ProfileLeaderboardScreen;
import my.edu.um.jiesync.ui.ReportIncidentScreen;
import my.edu.um.jiesync.ui.ReportTrackerSheet;
import my.edu.um.jiesync.ui.VerifyFixScreen;
import my.edu.um.jiesync.ui.GlassBanner;
import my.edu.um.jiesync.util.DoorQrCodec;

public class MainActivity extends AppCompatActivity {

    /** Largest system font scale the app follows (KI-08). */
    static final float MAX_FONT_SCALE = 1.5f;

    private BottomNavigationView bottomNav;
    private View dockContainer;
    private boolean suppressNavSelection = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private String pendingDeepLinkTicketId;
    /** A floor QR scanned with the phone camera, waiting until a student is signed in. */
    @Nullable private DoorQrCodec.ParsedDoorQr pendingDoorQr;
    private DataManager.OnDataChangeListener deepLinkDataListener;
    private Runnable deepLinkTimeoutRunnable;

    @Override
    protected void attachBaseContext(Context newBase) {
        Configuration orig = newBase.getResources().getConfiguration();
        Configuration config = new Configuration(orig);
        boolean modified = false;

        // KI-08: text follows the system font size up to 1.5x (raised from 1.3x after the location pills
        // were made to wrap, KI-18). Above 1.5x (Android 14 allows 2.0x) fixed-height pills, the dock
        // and the Operations cards start to clip, so larger settings are held at 1.5x by design.
        if (config.fontScale > MAX_FONT_SCALE) {
            config.fontScale = MAX_FONT_SCALE;
            modified = true;
        } else if (config.fontScale < 0.85f) {
            config.fontScale = 0.85f;
            modified = true;
        }

        // Normalize phones with large Display Size (< 360dp logical width) to a clean 360dp baseline
        if (config.screenWidthDp > 0 && config.screenWidthDp < 360 && config.densityDpi > 0) {
            int scaledDpi = Math.round(config.densityDpi * (config.screenWidthDp / 360f));
            if (scaledDpi >= 160 && scaledDpi < config.densityDpi) {
                config.densityDpi = scaledDpi;
                modified = true;
            }
        }

        super.attachBaseContext(modified ? newBase.createConfigurationContext(config) : newBase);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bottomNav = findViewById(R.id.bottom_navigation);
        dockContainer = findViewById(R.id.dock_container);
        View rootMain = findViewById(R.id.root_main);
        View fragmentContainer = findViewById(R.id.fragment_container);

        // Dynamic WindowInsets so every phone (notch/cutout, 3-button nav, gesture bar, keyboard) fits cleanly
        if (rootMain != null && fragmentContainer != null) {
            final int baseDockBottom = Math.round(14 * getResources().getDisplayMetrics().density);
            ViewCompat.setOnApplyWindowInsetsListener(rootMain, (v, windowInsets) -> {
                Insets sysBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
                int bottomPad = Math.max(sysBars.bottom, ime.bottom);
                fragmentContainer.setPadding(sysBars.left, sysBars.top, sysBars.right, ime.bottom);
                if (dockContainer != null) {
                    ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) dockContainer.getLayoutParams();
                    if (lp != null) {
                        lp.bottomMargin = baseDockBottom + sysBars.bottom;
                        dockContainer.setLayoutParams(lp);
                    }
                }
                return windowInsets;
            });
            ViewCompat.requestApplyInsets(rootMain);
        }

        // System Back: (1) dismiss open overlay, (2) pop back stack, (3) return to Heatmap from secondary tabs, (4) exit cleanly
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (dismissTopOverlayIfAny()) {
                    return;
                }
                if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
                    getSupportFragmentManager().popBackStack();
                    return;
                }
                Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
                if (current instanceof ReportIncidentScreen || current instanceof ProfileLeaderboardScreen) {
                    switchTopLevelTab(new HeatmapScreen());
                    return;
                }
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
                setEnabled(true);
            }
        });

        getSupportFragmentManager().addOnBackStackChangedListener(this::syncChromeWithCurrentFragment);

        // KI-17: drive the dock from whichever screen actually resumes, not from the transaction we
        // just queued. popBackStack() is asynchronous, so the old code could highlight Heatmap while
        // the Report screen was showing. Also re-apply the dock clearance to each new screen.
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment f) {
                if (f.getId() == R.id.fragment_container) {
                    updateChromeForFragment(f);
                }
            }

            @Override
            public void onFragmentViewCreated(@NonNull FragmentManager fm, @NonNull Fragment f,
                                              @NonNull View v, @Nullable Bundle savedInstanceState) {
                if (f.getId() == R.id.fragment_container) {
                    v.post(() -> applyDockClearance(f));
                }
            }
        }, false);
        if (dockContainer != null) {
            dockContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (b - t != ob - ot) {
                    applyDockClearance(getSupportFragmentManager().findFragmentById(R.id.fragment_container));
                }
            });
        }

        // FR4.3: ask once for notification permission (Android 13+) so ticket updates can be shown
        NotificationHelper.requestPermissionIfNeeded(this);

        if (savedInstanceState == null) {
            extractDeepLinkTicketId(getIntent());
            extractDoorQr(getIntent());
            FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
            SharedPreferences prefs = getSharedPreferences(LoginScreen.PREFS_NAME, Context.MODE_PRIVATE);
            String cachedRole = prefs.getString(LoginScreen.KEY_ROLE, "");
            String cachedUid = prefs.getString(LoginScreen.KEY_UID, "");
            boolean hasCachedSession = currentUser != null
                    && !cachedRole.isEmpty()
                    && (cachedUid.isEmpty() || cachedUid.equals(currentUser.getUid()));

            if (hasCachedSession) {
                DataManager.getInstance().ensureListening(this);
                boolean isOps = LoginScreen.ROLE_STAFF.equalsIgnoreCase(cachedRole)
                        || LoginScreen.ROLE_ADMIN.equalsIgnoreCase(cachedRole);
                if (!isOps && pendingDoorQr != null) {
                    DoorQrCodec.ParsedDoorQr door = pendingDoorQr;
                    pendingDoorQr = null;
                    loadFragment(ReportIncidentScreen.newInstanceForDoor(door.building, door.block, door.floor), false);
                } else {
                    loadFragment(isOps ? new OperationsQueueScreen() : new HeatmapScreen(), false);
                }
            } else {
                loadFragment(new LoginScreen(), false);
            }
        }

        if (bottomNav != null) {
            bottomNav.setOnItemSelectedListener(item -> {
                if (suppressNavSelection) return true;
                bottomNav.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
                int itemId = item.getItemId();
                if (itemId == R.id.nav_heatmap) {
                    if (!(current instanceof HeatmapScreen)) {
                        switchTopLevelTab(new HeatmapScreen());
                    }
                    return true;
                } else if (itemId == R.id.nav_report) {
                    if (!(current instanceof ReportIncidentScreen)) {
                        switchTopLevelTab(new ReportIncidentScreen());
                    }
                    return true;
                } else if (itemId == R.id.nav_profile) {
                    if (!(current instanceof ProfileLeaderboardScreen)) {
                        switchTopLevelTab(new ProfileLeaderboardScreen());
                    }
                    return true;
                }
                return false;
            });
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        extractDeepLinkTicketId(intent);
        consumePendingDeepLinkIfReady();
        extractDoorQr(intent);
        consumePendingDoorQrIfReady();
    }

    /** Remembers a floor QR link (https://<host>/door?... or jiesync://door?...) opened outside the app. */
    private void extractDoorQr(@Nullable Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) return;
        String scheme = intent.getData().getScheme();
        if (!DoorQrCodec.SCHEME.equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)
                && !"http".equalsIgnoreCase(scheme)) return;
        DoorQrCodec.ParsedDoorQr parsed = DoorQrCodec.parse(intent.getData().toString());
        if (parsed != null) pendingDoorQr = parsed;
        intent.setData(null); // handle each scan once, not again on rotation / re-delivery
    }

    /** Opens the Report screen for a scanned floor QR once a student is signed in. */
    private void consumePendingDoorQrIfReady() {
        if (pendingDoorQr == null) return;
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (current == null || current instanceof LoginScreen) {
            return; // signed out: keep it until they sign in
        }
        DoorQrCodec.ParsedDoorQr door = pendingDoorQr;
        pendingDoorQr = null;
        String role = LoginScreen.getCurrentUserRole(this);
        if (!LoginScreen.ROLE_STUDENT.equalsIgnoreCase(role)) {
            GlassBanner.show(this, "Floor QR " + door.building + " • " + door.block + " • " + door.floor
                    + " is for residents' reports");
            return;
        }
        switchTopLevelTab(ReportIncidentScreen.newInstanceForDoor(door.building, door.block, door.floor));
    }

    @Override
    protected void onDestroy() {
        detachDeepLinkListener();
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void switchTopLevelTab(Fragment tabFragment) {
        getSupportFragmentManager().popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        loadFragment(tabFragment, false);
    }

    private void extractDeepLinkTicketId(@Nullable Intent intent) {
        if (intent == null) return;
        String ticketId = intent.getStringExtra(NotificationHelper.EXTRA_TICKET_ID);
        if (ticketId != null && !ticketId.trim().isEmpty()) {
            pendingDeepLinkTicketId = ticketId.trim();
        }
    }

    private void consumePendingDeepLinkIfReady() {
        if (pendingDeepLinkTicketId == null || pendingDeepLinkTicketId.isEmpty()) return;
        String role = LoginScreen.getCurrentUserRole(this);
        if (!LoginScreen.ROLE_STUDENT.equalsIgnoreCase(role)) {
            pendingDeepLinkTicketId = null;
            return;
        }
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (current instanceof LoginScreen) {
            return;
        }
        if (!(current instanceof HeatmapScreen)) {
            switchTopLevelTab(new HeatmapScreen());
            return;
        }
        final String targetId = pendingDeepLinkTicketId;
        Ticket ticket = DataManager.getInstance().findTicketById(targetId);
        if (ticket != null) {
            pendingDeepLinkTicketId = null;
            detachDeepLinkListener();
            openDeepLinkTicket(current, targetId, ticket);
        } else {
            attachDeepLinkListener(targetId);
        }
    }

    private void attachDeepLinkListener(String targetId) {
        if (deepLinkDataListener != null) return;
        deepLinkDataListener = () -> {
            Ticket found = DataManager.getInstance().findTicketById(targetId);
            if (found != null) {
                pendingDeepLinkTicketId = null;
                detachDeepLinkListener();
                Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
                openDeepLinkTicket(current, targetId, found);
            }
        };
        DataManager.getInstance().addListener(deepLinkDataListener);
        deepLinkTimeoutRunnable = () -> {
            if (targetId.equals(pendingDeepLinkTicketId)) {
                pendingDeepLinkTicketId = null;
                detachDeepLinkListener();
                Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
                openDeepLinkTicket(current, targetId, DataManager.getInstance().findTicketById(targetId));
            }
        };
        mainHandler.postDelayed(deepLinkTimeoutRunnable, 2500L);
    }

    private void detachDeepLinkListener() {
        if (deepLinkDataListener != null) {
            DataManager.getInstance().removeListener(deepLinkDataListener);
            deepLinkDataListener = null;
        }
        if (deepLinkTimeoutRunnable != null) {
            mainHandler.removeCallbacks(deepLinkTimeoutRunnable);
            deepLinkTimeoutRunnable = null;
        }
    }

    private void openDeepLinkTicket(@Nullable Fragment current, String ticketId, @Nullable Ticket ticket) {
        if (isFinishing() || isDestroyed()) return;
        if (ticket != null && ticket.getStatus() == TicketStatus.PENDING_VERIFICATION) {
            loadFragment(VerifyFixScreen.newInstance(ticketId), true);
        } else if (current != null && current.isAdded()) {
            ReportTrackerSheet.show(current, ticketId);
        }
    }

    public void loadFragment(Fragment fragment) {
        loadFragment(fragment, true);
    }

    public void loadFragment(Fragment fragment, boolean addToBackStack) {
        FragmentTransaction transaction = getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(
                        R.anim.ios_enter,
                        R.anim.ios_exit,
                        R.anim.ios_pop_enter,
                        R.anim.ios_pop_exit
                )
                .setReorderingAllowed(true)
                .replace(R.id.fragment_container, fragment);
        if (addToBackStack) {
            transaction.addToBackStack(null);
        }
        transaction.commit();
        updateChromeForFragment(fragment);
        if (pendingDeepLinkTicketId != null && fragment instanceof HeatmapScreen) {
            mainHandler.post(this::consumePendingDeepLinkIfReady);
        }
        // e.g. right after sign-in, which loads the Heatmap / Operations screen
        if (pendingDoorQr != null && !(fragment instanceof LoginScreen)) {
            mainHandler.post(this::consumePendingDoorQrIfReady);
        }
    }

    private void syncChromeWithCurrentFragment() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        updateChromeForFragment(current);
    }

    private boolean dismissTopOverlayIfAny() {
        ViewGroup contentRoot = findViewById(android.R.id.content);
        if (contentRoot == null) return false;
        String[] overlayTags = {
                "jiesync_photo_viewer",
                "jiesync_upvote_sheet",
                "jiesync_my_reports_sheet",
                "jiesync_ops_resolved_sheet",
                "jiesync_ops_option_picker",
                "jiesync_ops_confirm",
                "jiesync_ops_proof",
                "jiesync_ops_sort",
                "jiesync_ops_detail",
                "jiesync_ops_zone_sheet",
                "jiesync_ops_shift_sheet",
                "jiesync_admin_qr_sheet",
                "jiesync_facility_sheet",
                "jiesync_verify_picker",
                "jiesync_location_picker",
                "jiesync_login_picker",
                "jiesync_badge_detail",
                "jiesync_xp_sheet",
                "jiesync_reports_sheet",
                "jiesync_milestones_sheet",
                "jiesync_fullscreen_map"
        };
        for (String tag : overlayTags) {
            View v = contentRoot.findViewWithTag(tag);
            if (v != null) {
                contentRoot.removeView(v);
                return true;
            }
        }
        return false;
    }

    private void updateChromeForFragment(@Nullable Fragment fragment) {
        String role = LoginScreen.getCurrentUserRole(this);
        boolean isResidentRole = LoginScreen.ROLE_STUDENT.equalsIgnoreCase(role);
        boolean isResidentDestination = (fragment instanceof HeatmapScreen)
                || (fragment instanceof ReportIncidentScreen)
                || (fragment instanceof ProfileLeaderboardScreen)
                || (fragment instanceof VerifyFixScreen);
        boolean showStudentDock = isResidentRole && isResidentDestination;
        setDockVisible(showStudentDock);

        if (bottomNav != null && showStudentDock) {
            suppressNavSelection = true;
            if (fragment instanceof HeatmapScreen) {
                bottomNav.setSelectedItemId(R.id.nav_heatmap);
            } else if (fragment instanceof ReportIncidentScreen) {
                bottomNav.setSelectedItemId(R.id.nav_report);
            } else if (fragment instanceof ProfileLeaderboardScreen) {
                bottomNav.setSelectedItemId(R.id.nav_profile);
            }
            suppressNavSelection = false;
        }
    }

    /**
     * KI-17: the floating dock overlays the bottom of every resident screen. Each screen reserves a
     * fixed 108-116dp of bottom padding, which is not enough with 3-button navigation or large fonts,
     * so the dock could cover the Submit button. Grow the scroll content's bottom padding to the
     * dock's real footprint (height + bottom margin, which already includes the navigation bar).
     */
    private void applyDockClearance(@Nullable Fragment fragment) {
        if (fragment == null || fragment.getView() == null) return;
        View root = fragment.getView();
        if (!(root instanceof NestedScrollView || root instanceof ScrollView)) return;
        if (((ViewGroup) root).getChildCount() == 0) return;
        View content = ((ViewGroup) root).getChildAt(0);
        Object tag = content.getTag(R.id.tag_base_padding_bottom);
        int basePadding = tag instanceof Integer ? (Integer) tag : content.getPaddingBottom();
        content.setTag(R.id.tag_base_padding_bottom, basePadding);
        int needed = 0;
        if (dockContainer != null && dockContainer.getVisibility() == View.VISIBLE && dockContainer.getHeight() > 0) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) dockContainer.getLayoutParams();
            int gap = Math.round(20 * getResources().getDisplayMetrics().density);
            needed = dockContainer.getHeight() + (lp != null ? lp.bottomMargin : 0) + gap;
        }
        int target = Math.max(basePadding, needed);
        if (content.getPaddingBottom() != target) {
            content.setPadding(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), target);
        }
    }

    private void setDockVisible(boolean visible) {
        if (dockContainer == null) return;
        if (visible) {
            if (dockContainer.getVisibility() != View.VISIBLE) {
                dockContainer.setVisibility(View.VISIBLE);
                dockContainer.post(() -> applyDockClearance(
                        getSupportFragmentManager().findFragmentById(R.id.fragment_container)));
                dockContainer.setAlpha(0f);
                dockContainer.setTranslationY(48f);
                dockContainer.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(260)
                        .setInterpolator(new DecelerateInterpolator(2.2f))
                        .start();
            }
        } else {
            dockContainer.animate().cancel();
            dockContainer.setVisibility(View.GONE);
        }
    }
}
