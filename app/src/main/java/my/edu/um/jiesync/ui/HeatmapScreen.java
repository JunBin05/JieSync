package my.edu.um.jiesync.ui;

import my.edu.um.jiesync.data.PhotoStore;
import my.edu.um.jiesync.util.BrandColors;
import my.edu.um.jiesync.util.RemoteImageLoader;
import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.transition.TransitionManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.ViewTreeObserver;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketStatus;
import my.edu.um.jiesync.model.CampusDirectory;
import my.edu.um.jiesync.model.RestroomFacility;
import my.edu.um.jiesync.model.WaterSavingsCalculator;

public class HeatmapScreen extends Fragment implements DataManager.OnDataChangeListener {

    private MaterialButton[] filterChips;
    private TextView tvStatusBadge;
    private TextView tvMapStatusPill;
    private TextView tvFacilitiesCount;
    private EditText etSearch;
    private WebView webviewUmMap;
    private FrameLayout mapPinsOverlay;
    private ViewGroup cardFacilitiesList;
    private LinearLayout llFacilitiesContainer;
    private View dividerFacilitiesToggle;
    private MaterialButton btnToggleFacilities;

    private View cardMyReportsBanner;
    private TextView tvMyReportsTitle;
    private TextView tvMyReportsSub;
    private ProgressBar progressMyReportStage;

    private View cardVerifyBanner;
    private TextView tvVerifyBannerTitle;
    private TextView tvVerifyBannerSub;

    private String activeCategory = "ALL";
    private String searchQuery = "";
    private boolean isFacilitiesExpanded = false;
    @Nullable private String lastFacilitiesSignature;
    private final Map<WebView, String> lastZonesJs = new WeakHashMap<>();
    private static final int DEFAULT_FACILITY_LIMIT = 5;
    private boolean previewMapReady = false;
    private boolean useVectorMapFallback = false;

    // Reference to full-screen interactive map WebView when open
    private WebView fullscreenWebView = null;
    private String fullscreenCategory = "ALL";
    private boolean fullscreenMapReady = false;

    // Fallback normalized coordinates if offline Leaflet cannot load
    private static final Object[][] FALLBACK_ZONES = {
            {"ENG", 0.21f, 0.36f},
            {"KK10", 0.48f, 0.27f},
            {"KK12", 0.74f, 0.31f},
            {"FSKTM", 0.30f, 0.69f},
            {"SCIENCE", 0.56f, 0.54f},
            {"KK1", 0.80f, 0.66f}
    };

    private class MapBridge {
        @JavascriptInterface
        public void onZoneClicked(String tag) {
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!isAdded()) return;
                RestroomFacility target = findFacilityByTag(tag);
                if (target != null) {
                    showFacilityDetailSheet(target);
                }
            });
        }

        @JavascriptInterface
        public void onMapError(String reason) {
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!isAdded()) return;
                useVectorMapFallback = true;
                if (webviewUmMap != null) webviewUmMap.setVisibility(View.GONE);
                if (mapPinsOverlay != null) mapPinsOverlay.setVisibility(View.VISIBLE);
                renderFallbackPins(DataManager.getInstance().getFacilities("ALL", ""));
            });
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_heatmap, container, false);

        View ivNotifications = view.findViewById(R.id.iv_notifications);
        View ivAvatar = view.findViewById(R.id.iv_avatar);
        View btnExpandMap = view.findViewById(R.id.btn_expand_map);

        tvStatusBadge = view.findViewById(R.id.tv_status_badge);
        tvMapStatusPill = view.findViewById(R.id.tv_map_status_pill);
        tvFacilitiesCount = view.findViewById(R.id.tv_facilities_count);
        etSearch = view.findViewById(R.id.et_search_facilities);
        webviewUmMap = view.findViewById(R.id.webview_um_map);
        mapPinsOverlay = view.findViewById(R.id.map_pins_overlay);
        cardFacilitiesList = view.findViewById(R.id.card_facilities_list);
        llFacilitiesContainer = view.findViewById(R.id.ll_facilities_container);
        dividerFacilitiesToggle = view.findViewById(R.id.divider_facilities_toggle);
        btnToggleFacilities = view.findViewById(R.id.btn_toggle_facilities);

        cardMyReportsBanner = view.findViewById(R.id.card_my_reports_banner);
        tvMyReportsTitle = view.findViewById(R.id.tv_my_reports_title);
        tvMyReportsSub = view.findViewById(R.id.tv_my_reports_sub);
        progressMyReportStage = view.findViewById(R.id.progress_my_report_stage);

        cardVerifyBanner = view.findViewById(R.id.card_verify_banner);
        tvVerifyBannerTitle = view.findViewById(R.id.tv_verify_banner_title);
        tvVerifyBannerSub = view.findViewById(R.id.tv_verify_banner_sub);

        MaterialButton chipAll = view.findViewById(R.id.chip_all);
        MaterialButton chipIssues = view.findViewById(R.id.chip_issues);
        MaterialButton chipAcademic = view.findViewById(R.id.chip_academic);
        MaterialButton chipHostels = view.findViewById(R.id.chip_hostels);
        MaterialButton chipWater = view.findViewById(R.id.chip_water);
        filterChips = new MaterialButton[]{chipAll, chipIssues, chipAcademic, chipHostels, chipWater};

        if (btnToggleFacilities != null) {
            btnToggleFacilities.setOnClickListener(v -> {
                isFacilitiesExpanded = !isFacilitiesExpanded;
                if (cardFacilitiesList != null) {
                    TransitionManager.beginDelayedTransition(cardFacilitiesList);
                }
                renderFacilitiesList();
            });
        }

        for (MaterialButton chip : filterChips) {
            if (chip != null) {
                UiMotion.attachSpringPress(chip);
                chip.setOnClickListener(v -> selectFilterChip(chip));
            }
        }
        selectFilterChip(chipAll);

        if (etSearch != null) {
            etSearch.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    searchQuery = s != null ? s.toString() : "";
                    renderFacilitiesList();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }

        setupPreviewMapWebView();

        UiMotion.attachSpringPress(cardMyReportsBanner, cardVerifyBanner, ivNotifications, ivAvatar, btnExpandMap);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.heatmap_content_root));

        if (cardMyReportsBanner != null) {
            cardMyReportsBanner.setOnClickListener(v -> ReportTrackerSheet.show(this, null));
        }

        if (btnExpandMap != null) {
            btnExpandMap.setOnClickListener(v -> showFullScreenMap());
        }

        if (cardVerifyBanner != null) {
            cardVerifyBanner.setOnClickListener(v -> openPendingVerificationPicker());
        }

        if (ivAvatar != null) {
            ivAvatar.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).loadFragment(new ProfileLeaderboardScreen());
                }
            });
        }

        if (ivNotifications != null) {
            ivNotifications.setOnClickListener(v -> {
                List<Ticket> pending = DataManager.getInstance().getPendingVerificationTicketsToReview();
                if (!pending.isEmpty()) {
                    openPendingVerificationPicker();
                } else {
                    GlassBanner.show(getActivity(), "All campus repairs are up to date");
                }
            });
        }

        DataManager.getInstance().ensureListening(requireContext());
        renderAll();

        return view;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureMapWebView(WebView wv, boolean interactive, Runnable onReady) {
        WebSettings settings = wv.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUserAgentString(settings.getUserAgentString() + " UM-JieSync/1.0");
        wv.setBackgroundColor(Color.TRANSPARENT);
        wv.addJavascriptInterface(new MapBridge(), "JieSyncMap");
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                lastZonesJs.remove(view); // fresh page: the next push must not be skipped
                if (isAdded() && onReady != null) {
                    onReady.run();
                }
            }
        });
        String html = readMapAssetHtml();
        if (html != null) {
            wv.loadDataWithBaseURL("https://" + my.edu.um.jiesync.BuildConfig.DOOR_LINK_HOST + "/", html, "text/html", "UTF-8", null);
        } else {
            wv.loadUrl("file:///android_asset/um_map.html");
        }
    }

    @Nullable
    private String readMapAssetHtml() {
        try (InputStream is = requireContext().getAssets().open("um_map.html");
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupPreviewMapWebView() {
        if (webviewUmMap == null) return;
        previewMapReady = false;
        configureMapWebView(webviewUmMap, false, () -> {
            previewMapReady = true;
            pushZonesToWebView(webviewUmMap, "ALL", false);
        });
        // Prevent NestedScrollView from stealing drags, and let tapping non-marker area expand map cleanly
        webviewUmMap.setOnClickListener(v -> showFullScreenMap());
    }

    private void pushZonesToWebView(@Nullable WebView target, String category, boolean interactive) {
        if (target == null || !isAdded()) return;
        List<RestroomFacility> list = DataManager.getInstance().getFacilities(category, "");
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
        boolean isDark = isNightMode();
        String js = "if (window.updateZones) window.updateZones(" + jsonLiteral + ", " + interactive + ", " + isDark + ");";
        // Skip identical pushes: re-adding every marker makes the WebView redraw for nothing
        if (js.equals(lastZonesJs.get(target))) return;
        lastZonesJs.put(target, js);
        target.evaluateJavascript(js, null);
    }

    /** The ticket's photos that can be shown: the report photo first, then any added by upvoters. */
    @NonNull
    private static List<String> displayablePhotos(@NonNull Ticket t) {
        List<String> out = new ArrayList<>();
        if (PhotoStore.isDisplayable(t.getPhotoUrl())) out.add(t.getPhotoUrl().trim());
        for (String url : t.getPhotoUrls()) {
            if (PhotoStore.isDisplayable(url) && !out.contains(url.trim())) out.add(url.trim());
        }
        return out;
    }

    /** A row of rounded thumbnails; tapping one opens it full screen. */
    @NonNull
    private View buildTicketPhotoStrip(@NonNull Ticket t, @NonNull List<String> photos) {
        HorizontalScrollView strip = new HorizontalScrollView(requireContext());
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams stripLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stripLp.topMargin = dp(8);
        strip.setLayoutParams(stripLp);

        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        strip.addView(row);

        for (int i = 0; i < photos.size(); i++) {
            String url = photos.get(i);
            ImageView iv = new ImageView(requireContext());
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(104), dp(78));
            if (i < photos.size() - 1) ivLp.setMarginEnd(dp(6));
            iv.setLayoutParams(ivLp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(10));
            shape.setColor(ContextCompat.getColor(requireContext(), R.color.glass_card_fill));
            iv.setBackground(shape);
            iv.setClipToOutline(true);
            iv.setContentDescription("Reported photo " + (i + 1) + " of " + photos.size());
            RemoteImageLoader.load(requireContext(), url, iv, R.drawable.bg_before_leak_art);
            iv.setOnClickListener(v -> showTicketPhotoFullScreen(t, url));
            row.addView(iv);
        }
        return strip;
    }

    private void showTicketPhotoFullScreen(@NonNull Ticket t, @NonNull String url) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;
        dismissOverlayIfPresent(contentRoot, "jiesync_ticket_photo_viewer");

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag("jiesync_ticket_photo_viewer");
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setBackgroundColor(Color.parseColor("#E606090F"));
        overlay.setClickable(true);
        overlay.setElevation(dp(48));
        overlay.setAlpha(0f);

        ImageView full = new ImageView(requireContext());
        FrameLayout.LayoutParams imgLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        imgLp.setMargins(dp(16), dp(64), dp(16), dp(48));
        full.setLayoutParams(imgLp);
        full.setScaleType(ImageView.ScaleType.FIT_CENTER);
        RemoteImageLoader.load(requireContext(), url, full, R.drawable.bg_before_leak_art);
        overlay.addView(full);

        TextView label = new TextView(requireContext());
        FrameLayout.LayoutParams lblLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lblLp.setMargins(dp(20), dp(20), dp(20), 0);
        label.setLayoutParams(lblLp);
        label.setText(t.getIssueLabel() + " • " + t.getFullLocation() + "\nTap anywhere to close");
        label.setTextColor(Color.WHITE);
        label.setTextSize(13f);
        overlay.addView(label);

        overlay.setOnClickListener(v -> overlay.animate().alpha(0f).setDuration(160)
                .withEndAction(() -> contentRoot.removeView(overlay)).start());
        contentRoot.addView(overlay);
        overlay.animate().alpha(1f).setDuration(180).start();
    }

    /** Pause / resume the map WebViews, e.g. while the notification shade covers the app. */
    private void setMapsPaused(boolean paused) {
        for (WebView wv : new WebView[]{webviewUmMap, fullscreenWebView}) {
            if (wv == null) continue;
            if (paused) wv.onPause(); else wv.onResume();
        }
    }

    private final ViewTreeObserver.OnWindowFocusChangeListener mapFocusPauser =
            hasFocus -> setMapsPaused(!hasFocus);

    @Override
    public void onResume() {
        super.onResume();
        setMapsPaused(false);
        View root = getView();
        if (root != null) root.getViewTreeObserver().addOnWindowFocusChangeListener(mapFocusPauser);
    }

    @Override
    public void onPause() {
        View root = getView();
        if (root != null) root.getViewTreeObserver().removeOnWindowFocusChangeListener(mapFocusPauser);
        setMapsPaused(true);
        super.onPause();
    }

    private boolean isNightMode() {
        if (!isAdded()) return false;
        int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    @Nullable
    private RestroomFacility findFacilityByTag(String tag) {
        if (tag == null) return null;
        for (RestroomFacility f : DataManager.getInstance().getFacilities("ALL", "")) {
            if (tag.equalsIgnoreCase(f.getLocationTag())) {
                return f;
            }
        }
        return null;
    }

    private void openPendingVerificationPicker() {
        List<Ticket> pending = DataManager.getInstance().getPendingVerificationTicketsToReview();
        if (pending.isEmpty()) {
            GlassBanner.show(getActivity(), "No repairs currently await verification");
            return;
        }
        if (pending.size() == 1) {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).loadFragment(VerifyFixScreen.newInstance(pending.get(0).getId()));
            }
            return;
        }

        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_verify_picker";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(tag);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(dp(28));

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
        sheet.setPadding(dp(22), dp(12), dp(22), dp(20));
        sheet.setClickable(true);
        sheet.setTranslationY(dp(340));
        sheet.setAlpha(0f);

        Runnable dismiss = () -> {
            scrim.animate().alpha(0f).setDuration(180).start();
            sheet.animate().translationY(dp(300)).alpha(0f).setDuration(200)
                    .setInterpolator(new AccelerateInterpolator(1.6f))
                    .withEndAction(() -> contentRoot.removeView(overlay))
                    .start();
        };

        View handle = new View(requireContext());
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(14);
        handle.setLayoutParams(handleLp);
        handle.setBackgroundColor(resolveThemeColor(android.R.attr.textColorSecondary));
        handle.setAlpha(0.35f);
        sheet.addView(handle);

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int redText = ContextCompat.getColor(requireContext(), R.color.pill_red_text);
        int redBg = ContextCompat.getColor(requireContext(), R.color.pill_red_bg);
        int amberText = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
        int amberBg = ContextCompat.getColor(requireContext(), R.color.pill_amber_bg);
        int trackFill = ContextCompat.getColor(requireContext(), R.color.glass_track_fill);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText("Choose a Repair to Verify");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(requireContext());
        tvSub.setText(pending.size() + " completed JPPHB repairs await community confirmation (+5 XP each)");
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, dp(3), 0, dp(14));
        sheet.addView(tvSub);

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout listBox = new LinearLayout(requireContext());
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);

        for (Ticket t : pending) {
            MaterialCardView itemCard = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(10);
            itemCard.setLayoutParams(cardLp);
            itemCard.setCardBackgroundColor(trackFill);
            itemCard.setRadius(dp(16));
            itemCard.setCardElevation(0f);
            itemCard.setStrokeWidth(0);

            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));

            LinearLayout col = new LinearLayout(requireContext());
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvLoc = new TextView(requireContext());
            tvLoc.setText(t.getFullLocation());
            tvLoc.setTextColor(textPrimary);
            tvLoc.setTextSize(13.5f);
            tvLoc.setTypeface(null, Typeface.BOLD);
            col.addView(tvLoc);

            Date ts = t.getCompletedAt() != null ? t.getCompletedAt() : t.getCreatedAt();
            String rel = ts != null
                    ? DateUtils.getRelativeTimeSpanString(ts.getTime(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                    : "Recently";

            TextView tvIssue = new TextView(requireContext());
            tvIssue.setText(t.getIssueLabel() + " • Fixed " + rel);
            tvIssue.setTextColor(textSecondary);
            tvIssue.setTextSize(12f);
            tvIssue.setPadding(0, dp(2), 0, 0);
            col.addView(tvIssue);

            row.addView(col);

            boolean isCritical = t.isUrgentDispatch() || "CRITICAL".equalsIgnoreCase(t.getSeverity().name());
            TextView tvSev = new TextView(requireContext());
            tvSev.setText(t.getSeverity().getLabel());
            tvSev.setTextColor(isCritical ? redText : amberText);
            tvSev.setTextSize(11f);
            tvSev.setTypeface(null, Typeface.BOLD);
            tvSev.setPadding(dp(8), dp(4), dp(8), dp(4));
            GradientDrawable sevBg = new GradientDrawable();
            sevBg.setCornerRadius(dp(10));
            sevBg.setColor(isCritical ? redBg : amberBg);
            tvSev.setBackground(sevBg);
            LinearLayout.LayoutParams sevLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sevLp.setMarginStart(dp(8));
            row.addView(tvSev, sevLp);

            TextView tvGo = new TextView(requireContext());
            tvGo.setText("›");
            tvGo.setTextColor(primary);
            tvGo.setTextSize(20f);
            tvGo.setTypeface(null, Typeface.BOLD);
            tvGo.setPadding(dp(8), 0, 0, 0);
            row.addView(tvGo);

            itemCard.addView(row);
            UiMotion.attachSpringPress(itemCard);
            itemCard.setOnClickListener(v -> {
                dismiss.run();
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).loadFragment(VerifyFixScreen.newInstance(t.getId()));
                }
            });
            listBox.addView(itemCard);
        }

        int maxH = Math.min(dp(300), (int) (getResources().getDisplayMetrics().heightPixels * 0.42f));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, pending.size() > 3 ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT);
        sheet.addView(scroll, scrollLp);

        MaterialButton btnCancel = new MaterialButton(requireContext());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        cLp.topMargin = dp(10);
        btnCancel.setLayoutParams(cLp);
        btnCancel.setText("Close");
        btnCancel.setAllCaps(false);
        btnCancel.setTextColor(textPrimary);
        btnCancel.setBackgroundTintList(ColorStateList.valueOf(resolveThemeColor(com.google.android.material.R.attr.colorSurfaceVariant)));
        btnCancel.setCornerRadius(dp(14));
        btnCancel.setOnClickListener(v -> dismiss.run());
        sheet.addView(btnCancel);

        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);

        scrim.animate().alpha(1f).setDuration(200).start();
        sheet.animate().translationY(0f).alpha(1f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
    }

    private void showFullScreenMap() {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_fullscreen_map";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        fullscreenCategory = activeCategory;
        fullscreenMapReady = false;

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(tag);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(dp(20));
        overlay.setBackgroundColor(resolveThemeColor(android.R.attr.colorBackground));
        overlay.setAlpha(0f);

        WebView fullWv = new WebView(requireContext());
        fullWv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fullscreenWebView = fullWv;
        configureMapWebView(fullWv, true, () -> {
            fullscreenMapReady = true;
            pushZonesToWebView(fullWv, fullscreenCategory, true);
        });
        overlay.addView(fullWv);

        Runnable dismiss = () -> {
            overlay.animate().alpha(0f).setDuration(180).withEndAction(() -> {
                if (fullscreenWebView != null) {
                    fullscreenWebView.destroy();
                    fullscreenWebView = null;
                }
                fullscreenMapReady = false;
                contentRoot.removeView(overlay);
            }).start();
        };

        // Top Floating Liquid Glass Controls Bar (Title, Filter Chips, Recenter, Close)
        LinearLayout topControls = new LinearLayout(requireContext());
        topControls.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        topLp.setMargins(dp(14), dp(42), dp(14), 0);
        topControls.setLayoutParams(topLp);

        LinearLayout headerBar = new LinearLayout(requireContext());
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);

        MaterialCardView titlePill = new MaterialCardView(requireContext());
        titlePill.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_pill_fill));
        titlePill.setRadius(dp(18));
        titlePill.setCardElevation(dp(4));
        titlePill.setStrokeColor(ContextCompat.getColor(requireContext(), R.color.glass_pill_stroke));
        titlePill.setStrokeWidth(dp(1));
        TextView tvMapHdr = new TextView(requireContext());
        tvMapHdr.setText("UM Campus Live Map");
        tvMapHdr.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
        tvMapHdr.setTextSize(14f);
        tvMapHdr.setTypeface(null, Typeface.BOLD);
        tvMapHdr.setPadding(dp(14), dp(8), dp(14), dp(8));
        tvMapHdr.setSingleLine(true);
        tvMapHdr.setEllipsize(TextUtils.TruncateAt.END);
        titlePill.addView(tvMapHdr);
        // The title takes only the space Recenter and Close leave, so a large font or display
        // size shortens the title instead of pushing Close off the screen.
        FrameLayout titleSlot = new FrameLayout(requireContext());
        LinearLayout.LayoutParams titleSlotLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleSlotLp.setMarginEnd(dp(8));
        titleSlot.setLayoutParams(titleSlotLp);
        titlePill.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL));
        titleSlot.addView(titlePill);
        headerBar.addView(titleSlot);

        MaterialButton btnRecenter = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        btnRecenter.setText("Recenter");
        btnRecenter.setAllCaps(false);
        btnRecenter.setTextSize(12f);
        btnRecenter.setTypeface(null, Typeface.BOLD);
        btnRecenter.setTextColor(resolveThemeColor(androidx.appcompat.R.attr.colorPrimary));
        btnRecenter.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.glass_pill_fill)));
        btnRecenter.setCornerRadius(dp(16));
        btnRecenter.setInsetTop(0);
        btnRecenter.setInsetBottom(0);
        btnRecenter.setSingleLine(true);
        btnRecenter.setMinWidth(0);
        btnRecenter.setMinimumWidth(0);
        btnRecenter.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams recLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        recLp.setMarginEnd(dp(8));
        btnRecenter.setLayoutParams(recLp);
        btnRecenter.setOnClickListener(v -> fullWv.evaluateJavascript("if (window.recenterUm) window.recenterUm();", null));
        headerBar.addView(btnRecenter);

        MaterialButton btnClose = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        btnClose.setText("✕ Close");
        btnClose.setAllCaps(false);
        btnClose.setTextSize(12f);
        btnClose.setTypeface(null, Typeface.BOLD);
        btnClose.setTextColor(Color.WHITE);
        btnClose.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#CC0F172A")));
        btnClose.setCornerRadius(dp(16));
        btnClose.setInsetTop(0);
        btnClose.setInsetBottom(0);
        btnClose.setSingleLine(true);
        btnClose.setMinWidth(0);
        btnClose.setMinimumWidth(0);
        btnClose.setPadding(dp(14), 0, dp(14), 0);
        btnClose.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        btnClose.setOnClickListener(v -> dismiss.run());
        headerBar.addView(btnClose);

        topControls.addView(headerBar);

        // Live Zone Filter Chips inside Full-Screen Map. Five chips do not fit on narrow screens or
        // with a large font size, so the row scrolls sideways, like the chips on the main map card.
        HorizontalScrollView chipScroll = new HorizontalScrollView(requireContext());
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        csLp.topMargin = dp(10);
        chipScroll.setLayoutParams(csLp);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setClipToPadding(false);

        LinearLayout chipRow = new LinearLayout(requireContext());
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        String[][] scopes = {{"All", "ALL"}, {"Issues", "ISSUES"}, {"Academic", "ACADEMIC"}, {"Hostels", "HOSTEL"}, {"Water", "WATER"}};
        MaterialButton[] mapFilterBtns = new MaterialButton[scopes.length];
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int glassFill = ContextCompat.getColor(requireContext(), R.color.glass_pill_fill);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);

        for (int i = 0; i < scopes.length; i++) {
            final int idx = i;
            final String label = scopes[i][0];
            final String cat = scopes[i][1];
            MaterialButton b = new MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
            b.setText(label);
            b.setAllCaps(false);
            b.setTextSize(11.5f);
            b.setTypeface(null, Typeface.BOLD);
            b.setInsetTop(0);
            b.setInsetBottom(0);
            b.setSingleLine(true);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(dp(14), 0, dp(14), 0);
            b.setCornerRadius(dp(15));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
            bLp.setMarginEnd(dp(6));
            b.setLayoutParams(bLp);
            mapFilterBtns[i] = b;

            boolean sel = cat.equalsIgnoreCase(fullscreenCategory);
            b.setBackgroundTintList(ColorStateList.valueOf(sel ? BrandColors.primaryFill(requireContext()) : glassFill));
            b.setTextColor(sel ? Color.WHITE : textPrimary);

            b.setOnClickListener(v -> {
                fullscreenCategory = cat;
                for (int j = 0; j < mapFilterBtns.length; j++) {
                    boolean active = (j == idx);
                    mapFilterBtns[j].setBackgroundTintList(ColorStateList.valueOf(active ? BrandColors.primaryFill(requireContext()) : glassFill));
                    mapFilterBtns[j].setTextColor(active ? Color.WHITE : textPrimary);
                }
                if (fullscreenMapReady) {
                    pushZonesToWebView(fullWv, fullscreenCategory, true);
                }
            });
            chipRow.addView(b);
        }
        chipScroll.addView(chipRow);
        topControls.addView(chipScroll);
        overlay.addView(topControls);

        // Bottom Legend Pill
        MaterialCardView legendCard = new MaterialCardView(requireContext());
        FrameLayout.LayoutParams legLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        legLp.bottomMargin = dp(28);
        legendCard.setLayoutParams(legLp);
        legendCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_pill_fill));
        legendCard.setRadius(dp(18));
        legendCard.setCardElevation(dp(4));
        legendCard.setStrokeColor(ContextCompat.getColor(requireContext(), R.color.glass_pill_stroke));
        legendCard.setStrokeWidth(dp(1));

        TextView tvLegend = new TextView(requireContext());
        tvLegend.setText("🟢 Healthy   🟠 Active   🔴 Urgent   •   Tap any pin");
        tvLegend.setTextColor(textPrimary);
        tvLegend.setTextSize(11.5f);
        tvLegend.setTypeface(null, Typeface.BOLD);
        tvLegend.setPadding(dp(14), dp(8), dp(14), dp(8));
        legendCard.addView(tvLegend);
        overlay.addView(legendCard);

        contentRoot.addView(overlay);
        overlay.animate().alpha(1f).setDuration(220).start();
    }

    @Override
    public void onStart() {
        super.onStart();
        DataManager.getInstance().addListener(this);
        DataManager.getInstance().ensureListening(requireContext());
        renderAll();
    }

    @Override
    public void onStop() {
        super.onStop();
        DataManager.getInstance().removeListener(this);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (webviewUmMap != null) {
            webviewUmMap.destroy();
            webviewUmMap = null;
        }
        if (fullscreenWebView != null) {
            fullscreenWebView.destroy();
            fullscreenWebView = null;
        }
        previewMapReady = false;
        fullscreenMapReady = false;
    }

    @Override
    public void onDataChanged() {
        if (!isAdded()) return;
        requireActivity().runOnUiThread(() -> {
            if (!isAdded()) return;
            renderAll();
        });
    }

    private void renderAll() {
        DataManager dm = DataManager.getInstance();
        List<RestroomFacility> all = dm.getFacilities("ALL", "");
        int totalStalls = 0;
        int opStalls = 0;
        int healthyZones = 0;
        int activeZones = 0;
        int urgentZones = 0;

        for (RestroomFacility f : all) {
            totalStalls += f.getTotalRestrooms();
            opStalls += f.getOperationalRestrooms();
            if ("URGENT_OVERFLOW".equalsIgnoreCase(f.getStatus())) {
                urgentZones++;
            } else if ("MINOR_LEAK".equalsIgnoreCase(f.getStatus())) {
                activeZones++;
            } else {
                healthyZones++;
            }
        }
        int pct = (totalStalls > 0) ? (int) Math.round((opStalls * 100.0) / totalStalls) : 100;
        String saved = WaterSavingsCalculator.formatWaterSaved(dm.getTotalCampusWaterSavedLiters());

        if (tvStatusBadge != null) {
            tvStatusBadge.setText(String.format(Locale.US, "Campus Live • %d%% Operational • %s Saved", pct, saved));
        }

        if (tvMapStatusPill != null) {
            StringBuilder pill = new StringBuilder();
            pill.append("● ").append(healthyZones).append(" OK");
            if (activeZones > 0) pill.append(" • ").append(activeZones).append(" Active");
            if (urgentZones > 0) pill.append(" • ").append(urgentZones).append(" Urgent");
            tvMapStatusPill.setText(pill.toString());
        }

        // Prominent "My Active Reports" Live Progress Card (right on Home screen!)
        List<Ticket> myActive = dm.getCurrentUserActiveTickets();
        if (cardMyReportsBanner != null) {
            if (myActive.isEmpty()) {
                cardMyReportsBanner.setVisibility(View.GONE);
            } else {
                cardMyReportsBanner.setVisibility(View.VISIBLE);
                Ticket latest = myActive.get(0);
                if (tvMyReportsTitle != null) {
                    tvMyReportsTitle.setText(myActive.size() == 1
                            ? "My Active Report • " + latest.getStatus().getLabel()
                            : "My Active Reports (" + myActive.size() + ") • " + latest.getStatus().getLabel());
                }
                if (tvMyReportsSub != null) {
                    tvMyReportsSub.setText(latest.getFullLocation() + " — "
                            + ReportTrackerSheet.buildLiveStatusSummary(latest));
                }
                if (progressMyReportStage != null) {
                    progressMyReportStage.setMax(4);
                    progressMyReportStage.setProgress(ReportTrackerSheet.stageIndex(latest.getStatus()));
                }
            }
        }

        // Dedicated "Pending Verification (+5 XP)" Banner
        List<Ticket> pending = dm.getPendingVerificationTicketsToReview();
        if (cardVerifyBanner != null) {
            if (pending.isEmpty()) {
                cardVerifyBanner.setVisibility(View.GONE);
            } else {
                cardVerifyBanner.setVisibility(View.VISIBLE);
                Ticket first = pending.get(0);
                if (tvVerifyBannerTitle != null) {
                    tvVerifyBannerTitle.setText(pending.size() + " Repair"
                            + (pending.size() > 1 ? "s Need" : " Needs") + " Your Verification");
                }
                if (tvVerifyBannerSub != null) {
                    String preview = first.getFullLocation() + " • " + first.getIssueLabel();
                    tvVerifyBannerSub.setText(pending.size() > 1
                            ? preview + " (Tap to choose)"
                            : preview + " (+5 XP)");
                }
            }
        }

        if (useVectorMapFallback) {
            renderFallbackPins(all);
        } else if (previewMapReady) {
            pushZonesToWebView(webviewUmMap, activeCategory, false);
        }

        if (fullscreenWebView != null && fullscreenMapReady) {
            pushZonesToWebView(fullscreenWebView, fullscreenCategory, true);
        }

        renderFacilitiesList();
    }

    private void renderFallbackPins(List<RestroomFacility> allFacilities) {
        if (mapPinsOverlay == null || !isAdded()) return;
        mapPinsOverlay.post(() -> {
            if (!isAdded() || mapPinsOverlay == null) return;
            int w = mapPinsOverlay.getWidth();
            int h = mapPinsOverlay.getHeight();
            if (w <= 0 || h <= 0) return;

            mapPinsOverlay.removeAllViews();

            int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
            int amber = ContextCompat.getColor(requireContext(), R.color.amber_warn);
            int red = ContextCompat.getColor(requireContext(), R.color.emergency_red);

            for (Object[] z : FALLBACK_ZONES) {
                String tag = (String) z[0];
                float xf = (float) z[1];
                float yf = (float) z[2];

                RestroomFacility matched = findFacilityByTag(tag);
                if (matched == null) continue;
                final RestroomFacility facility = matched;

                int pinColor = emerald;
                if ("URGENT_OVERFLOW".equalsIgnoreCase(facility.getStatus())) {
                    pinColor = red;
                } else if ("MINOR_LEAK".equalsIgnoreCase(facility.getStatus())) {
                    pinColor = amber;
                }

                LinearLayout pin = new LinearLayout(requireContext());
                pin.setOrientation(LinearLayout.HORIZONTAL);
                pin.setGravity(Gravity.CENTER_VERTICAL);
                pin.setPadding(dp(7), dp(4), dp(8), dp(4));
                pin.setElevation(dp(4));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(ContextCompat.getColor(requireContext(), R.color.glass_pill_fill));
                bg.setCornerRadius(dp(12));
                bg.setStroke(dp(1), pinColor);
                pin.setBackground(bg);

                View dot = new View(requireContext());
                LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
                dotLp.setMarginEnd(dp(5));
                dot.setLayoutParams(dotLp);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(GradientDrawable.OVAL);
                dotBg.setColor(pinColor);
                dot.setBackground(dotBg);
                pin.addView(dot);

                TextView tvCode = new TextView(requireContext());
                tvCode.setText(tag);
                tvCode.setTextSize(10.5f);
                tvCode.setTypeface(null, Typeface.BOLD);
                tvCode.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
                pin.addView(tvCode);

                pin.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
                int pw = pin.getMeasuredWidth();
                int ph = pin.getMeasuredHeight();
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = Math.max(dp(8), Math.min(w - pw - dp(8), Math.round(w * xf - pw / 2f)));
                lp.topMargin = Math.max(dp(38), Math.min(h - ph - dp(38), Math.round(h * yf - ph / 2f)));
                pin.setLayoutParams(lp);

                UiMotion.attachSpringPress(pin);
                pin.setOnClickListener(v -> showFacilityDetailSheet(facility));
                mapPinsOverlay.addView(pin);
            }
        });
    }

    private void renderFacilitiesList() {
        if (llFacilitiesContainer == null || !isAdded()) return;

        List<RestroomFacility> list = DataManager.getInstance().getFacilities(activeCategory, searchQuery);
        // Live data often arrives with nothing visible changed: don't rebuild the rows then
        StringBuilder sig = new StringBuilder()
                .append(activeCategory).append('|').append(searchQuery).append('|').append(isFacilitiesExpanded);
        for (RestroomFacility f : list) {
            sig.append('|').append(f.getLocationTag()).append(',').append(f.getName()).append(',')
                    .append(f.getStatus()).append(',').append(f.getReportCount()).append(',')
                    .append(f.getOperationalRestrooms()).append('/').append(f.getTotalRestrooms());
        }
        String signature = sig.toString();
        if (signature.equals(lastFacilitiesSignature) && llFacilitiesContainer.getChildCount() > 0) return;
        lastFacilitiesSignature = signature;
        llFacilitiesContainer.removeAllViews();

        if (tvFacilitiesCount != null) {
            tvFacilitiesCount.setText(list.size() + " zone" + (list.size() == 1 ? "" : "s"));
        }

        if (list.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("ISSUES".equalsIgnoreCase(activeCategory)
                    ? "All UM facilities are currently healthy — zero open issues!"
                    : "No matching UM facilities found.");
            empty.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
            empty.setTextSize(13f);
            empty.setPadding(dp(18), dp(18), dp(18), dp(18));
            llFacilitiesContainer.addView(empty);
            if (dividerFacilitiesToggle != null) dividerFacilitiesToggle.setVisibility(View.GONE);
            if (btnToggleFacilities != null) btnToggleFacilities.setVisibility(View.GONE);
            return;
        }

        boolean shouldCollapse = "ALL".equalsIgnoreCase(activeCategory)
                && (searchQuery == null || searchQuery.trim().isEmpty())
                && list.size() > DEFAULT_FACILITY_LIMIT;
        int visibleCount = (shouldCollapse && !isFacilitiesExpanded)
                ? DEFAULT_FACILITY_LIMIT
                : list.size();

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int outline = resolveThemeColor(com.google.android.material.R.attr.colorOutline);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int emeraldBg = ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg);
        int amberText = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
        int amberBg = ContextCompat.getColor(requireContext(), R.color.pill_amber_bg);
        int redText = ContextCompat.getColor(requireContext(), R.color.pill_red_text);
        int redBg = ContextCompat.getColor(requireContext(), R.color.pill_red_bg);

        for (int i = 0; i < visibleCount; i++) {
            final RestroomFacility f = list.get(i);

            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(13), dp(14), dp(13));
            row.setClickable(true);
            row.setFocusable(true);

            int dotColor = emerald;
            int pillBg = emeraldBg;
            int pillTextColor = emerald;
            String pillLabel = "Healthy";
            if ("URGENT_OVERFLOW".equalsIgnoreCase(f.getStatus())) {
                dotColor = redText;
                pillBg = redBg;
                pillTextColor = redText;
                pillLabel = "Urgent";
            } else if ("MINOR_LEAK".equalsIgnoreCase(f.getStatus())) {
                dotColor = amberText;
                pillBg = amberBg;
                pillTextColor = amberText;
                pillLabel = f.getReportCount() + " Active";
            }

            View dot = new View(requireContext());
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
            dotLp.setMarginEnd(dp(12));
            dot.setLayoutParams(dotLp);
            GradientDrawable dotDrawable = new GradientDrawable();
            dotDrawable.setShape(GradientDrawable.OVAL);
            dotDrawable.setColor(dotColor);
            dot.setBackground(dotDrawable);
            row.addView(dot);

            LinearLayout textCol = new LinearLayout(requireContext());
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvName = new TextView(requireContext());
            tvName.setText(f.getName());
            tvName.setTextColor(textPrimary);
            tvName.setTextSize(14f);
            tvName.setTypeface(null, Typeface.BOLD);
            tvName.setMaxLines(1);
            tvName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textCol.addView(tvName);

            TextView tvSub = new TextView(requireContext());
            // 100% when there is no open report; each open report lowers it a little
            tvSub.setText(f.getLocationTag() + " • " + f.getHealthPercentage() + "% operational");
            tvSub.setTextColor(textSecondary);
            tvSub.setTextSize(11.5f);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(2);
            textCol.addView(tvSub, subLp);
            row.addView(textCol);

            TextView tvPill = new TextView(requireContext());
            tvPill.setText(pillLabel);
            tvPill.setTextColor(pillTextColor);
            tvPill.setTextSize(11f);
            tvPill.setTypeface(null, Typeface.BOLD);
            tvPill.setPadding(dp(10), dp(4), dp(10), dp(4));
            GradientDrawable pillDrawable = new GradientDrawable();
            pillDrawable.setColor(pillBg);
            pillDrawable.setCornerRadius(dp(12));
            tvPill.setBackground(pillDrawable);
            LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pillLp.setMarginStart(dp(8));
            row.addView(tvPill, pillLp);

            TextView tvChevron = new TextView(requireContext());
            tvChevron.setText("›");
            tvChevron.setTextColor(textSecondary);
            tvChevron.setTextSize(18f);
            tvChevron.setPadding(dp(8), 0, 0, 0);
            row.addView(tvChevron);

            row.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                showFacilityDetailSheet(f);
            });
            llFacilitiesContainer.addView(row);

            if (i < visibleCount - 1) {
                View divider = new View(requireContext());
                LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                divLp.setMargins(dp(37), 0, dp(16), 0);
                divider.setBackgroundColor(outline);
                llFacilitiesContainer.addView(divider, divLp);
            }
        }

        if (dividerFacilitiesToggle != null) {
            dividerFacilitiesToggle.setVisibility(shouldCollapse ? View.VISIBLE : View.GONE);
        }
        if (btnToggleFacilities != null) {
            btnToggleFacilities.setVisibility(shouldCollapse ? View.VISIBLE : View.GONE);
            btnToggleFacilities.setText(isFacilitiesExpanded
                    ? "Show Top " + DEFAULT_FACILITY_LIMIT + " Only ⌃"
                    : "Show All " + list.size() + " Zones ⌄");
        }
    }

    private void showFacilityDetailSheet(RestroomFacility facility) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_facility_sheet";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(tag);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        // Higher than fullscreen map overlay (20dp) so it renders cleanly above it
        overlay.setElevation(dp(32));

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
        sheet.setPadding(dp(22), dp(12), dp(22), dp(20));
        sheet.setClickable(true);
        sheet.setTranslationY(dp(340));
        sheet.setAlpha(0f);

        Runnable dismiss = () -> {
            scrim.animate().alpha(0f).setDuration(180).start();
            sheet.animate().translationY(dp(300)).alpha(0f).setDuration(200)
                    .setInterpolator(new AccelerateInterpolator(1.6f))
                    .withEndAction(() -> contentRoot.removeView(overlay))
                    .start();
        };

        View handle = new View(requireContext());
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(14);
        handle.setLayoutParams(handleLp);
        handle.setBackgroundColor(resolveThemeColor(android.R.attr.textColorSecondary));
        handle.setAlpha(0.35f);
        sheet.addView(handle);

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int redText = ContextCompat.getColor(requireContext(), R.color.pill_red_text);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(facility.getName());
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvMeta = new TextView(requireContext());
        tvMeta.setText(facility.getLocationTag() + " • " + facility.getHealthPercentage() + "% operational");
        tvMeta.setTextColor(textSecondary);
        tvMeta.setTextSize(12.5f);
        tvMeta.setPadding(0, dp(3), 0, dp(14));
        sheet.addView(tvMeta);

        List<Ticket> activeTickets = DataManager.getInstance().getActiveTicketsForZone(facility.getLocationTag());

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout ticketsBox = new LinearLayout(requireContext());
        ticketsBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(ticketsBox);
        int maxH = Math.min(dp(240), (int) (getResources().getDisplayMetrics().heightPixels * 0.34f));

        if (activeTickets.isEmpty()) {
            MaterialCardView okCard = new MaterialCardView(requireContext());
            okCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg));
            okCard.setRadius(dp(16));
            okCard.setCardElevation(0f);
            okCard.setStrokeWidth(0);
            TextView tvOk = new TextView(requireContext());
            String areaWord = "WATER".equalsIgnoreCase(facility.getCategory()) ? "water dispensers" : "restrooms";
            tvOk.setText("All " + areaWord + " in " + facility.getLocationTag() + " are currently operational with no open tickets.");
            tvOk.setTextColor(emerald);
            tvOk.setTextSize(13f);
            tvOk.setTypeface(null, Typeface.BOLD);
            tvOk.setPadding(dp(14), dp(14), dp(14), dp(14));
            okCard.addView(tvOk);
            sheet.addView(okCard);
        } else {
            TextView tvActiveHdr = new TextView(requireContext());
            tvActiveHdr.setText("Active Issues (" + activeTickets.size() + ")");
            tvActiveHdr.setTextColor(textSecondary);
            tvActiveHdr.setTextSize(12f);
            tvActiveHdr.setTypeface(null, Typeface.BOLD);
            tvActiveHdr.setPadding(0, 0, 0, dp(8));
            sheet.addView(tvActiveHdr);

            for (Ticket t : activeTickets) {
                MaterialCardView tCard = new MaterialCardView(requireContext());
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tLp.bottomMargin = dp(8);
                tCard.setLayoutParams(tLp);
                tCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
                tCard.setRadius(dp(14));
                tCard.setCardElevation(0f);
                tCard.setStrokeWidth(0);

                LinearLayout tInner = new LinearLayout(requireContext());
                tInner.setOrientation(LinearLayout.VERTICAL);
                tInner.setPadding(dp(14), dp(11), dp(14), dp(11));

                TextView tvIssue = new TextView(requireContext());
                tvIssue.setText(t.getIssueLabel());
                tvIssue.setTextColor(textPrimary);
                tvIssue.setTextSize(14f);
                tvIssue.setTypeface(null, Typeface.BOLD);
                tInner.addView(tvIssue);

                // Always show exact Building, Block, Floor & Stall
                TextView tvLoc = new TextView(requireContext());
                tvLoc.setText(t.getFullLocation());
                tvLoc.setTextColor(primary);
                tvLoc.setTextSize(12f);
                tvLoc.setTypeface(null, Typeface.BOLD);
                tvLoc.setPadding(0, dp(2), 0, 0);
                tInner.addView(tvLoc);

                TextView tvStatus = new TextView(requireContext());
                String statusText = "Status: " + t.getStatus().getLabel() + " • Severity: " + t.getSeverity().getLabel();
                if (t.getUpvoteCount() > 0) {
                    statusText += " • +" + t.getUpvoteCount() + " reports";
                }
                tvStatus.setText(statusText);
                tvStatus.setTextColor(textSecondary);
                tvStatus.setTextSize(11.5f);
                tvStatus.setPadding(0, dp(2), 0, 0);
                tInner.addView(tvStatus);

                // Everyone can see the reporter's photo (and photos added by upvoters) before upvoting
                List<String> ticketPhotos = displayablePhotos(t);
                if (!ticketPhotos.isEmpty()) {
                    tInner.addView(buildTicketPhotoStrip(t, ticketPhotos));
                }

                if (t.getStatus() == TicketStatus.REPORTED && t.isUrgentDispatch()) {
                    TextView tvUrgent = new TextView(requireContext());
                    tvUrgent.setText("Urgent • Queued for JPPHB Operations");
                    tvUrgent.setTextColor(redText);
                    tvUrgent.setTextSize(11f);
                    tvUrgent.setTypeface(null, Typeface.BOLD);
                    tvUrgent.setPadding(0, dp(3), 0, 0);
                    tInner.addView(tvUrgent);
                }

                if (t.getStatus() == TicketStatus.PENDING_VERIFICATION) {
                    MaterialButton btnVerify = new MaterialButton(requireContext());
                    LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
                    vLp.topMargin = dp(8);
                    btnVerify.setLayoutParams(vLp);
                    btnVerify.setText("Verify This Fix (+5 XP)");
                    btnVerify.setAllCaps(false);
                    btnVerify.setTextSize(12f);
                    btnVerify.setTextColor(Color.WHITE);
                    btnVerify.setBackgroundTintList(ColorStateList.valueOf(BrandColors.primaryFill(requireContext())));
                    btnVerify.setCornerRadius(dp(12));
                    btnVerify.setInsetTop(0);
                    btnVerify.setInsetBottom(0);
                    btnVerify.setOnClickListener(v -> {
                        dismiss.run();
                        dismissOverlayIfPresent(contentRoot, "jiesync_fullscreen_map");
                        if (getActivity() instanceof MainActivity) {
                            ((MainActivity) getActivity()).loadFragment(VerifyFixScreen.newInstance(t.getId()));
                        }
                    });
                    tInner.addView(btnVerify);
                } else if (t.getStatus() != TicketStatus.RESOLVED) {
                    String myUid = LoginScreen.getCurrentUserId(requireContext());
                    boolean isMine = myUid != null && !myUid.isEmpty() && myUid.equals(t.getReporterUid());
                    boolean alreadyUpvoted = myUid != null && !myUid.isEmpty() && t.getUpvoterUids().contains(myUid);
                    if (!isMine) {
                        MaterialButton btnSupport = new MaterialButton(requireContext());
                        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
                        sLp.topMargin = dp(8);
                        btnSupport.setLayoutParams(sLp);
                        btnSupport.setAllCaps(false);
                        btnSupport.setTextSize(12f);
                        btnSupport.setCornerRadius(dp(12));
                        btnSupport.setInsetTop(0);
                        btnSupport.setInsetBottom(0);
                        if (alreadyUpvoted) {
                            btnSupport.setText("Upvoted ✓");
                            btnSupport.setEnabled(false);
                            btnSupport.setTextColor(textSecondary);
                            btnSupport.setBackgroundTintList(ColorStateList.valueOf(
                                    ContextCompat.getColor(requireContext(), R.color.glass_card_fill)));
                        } else {
                            btnSupport.setText("Upvote / Add Note (+3 XP)");
                            btnSupport.setTextColor(Color.WHITE);
                            btnSupport.setBackgroundTintList(ColorStateList.valueOf(
                                    BrandColors.warningFill(requireContext())));
                            btnSupport.setOnClickListener(v -> showResidentSupportSheet(t, btnSupport));
                        }
                        tInner.addView(btnSupport);
                    }
                }

                tCard.addView(tInner);
                ticketsBox.addView(tCard);
            }
            LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, activeTickets.size() > 2 ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT);
            sheet.addView(scroll, scrollLp);
        }

        MaterialButton btnReportHere = new MaterialButton(requireContext());
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        rLp.topMargin = dp(14);
        btnReportHere.setLayoutParams(rLp);
        btnReportHere.setText("Report Issue at " + facility.getLocationTag());
        btnReportHere.setAllCaps(false);
        btnReportHere.setTextColor(Color.WHITE);
        btnReportHere.setTextSize(14.5f);
        btnReportHere.setTypeface(null, Typeface.BOLD);
        btnReportHere.setBackgroundTintList(ColorStateList.valueOf(BrandColors.successFill(requireContext())));
        btnReportHere.setCornerRadius(dp(15));
        btnReportHere.setOnClickListener(v -> {
            dismiss.run();
            dismissOverlayIfPresent(contentRoot, "jiesync_fullscreen_map");
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).loadFragment(
                        ReportIncidentScreen.newInstance(CampusDirectory.tagToBuildingName(facility.getLocationTag())));
            }
        });
        sheet.addView(btnReportHere);

        MaterialButton btnClose = new MaterialButton(requireContext());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        cLp.topMargin = dp(8);
        btnClose.setLayoutParams(cLp);
        btnClose.setText("Close");
        btnClose.setAllCaps(false);
        btnClose.setTextColor(textPrimary);
        btnClose.setBackgroundTintList(ColorStateList.valueOf(resolveThemeColor(com.google.android.material.R.attr.colorSurfaceVariant)));
        btnClose.setCornerRadius(dp(14));
        btnClose.setOnClickListener(v -> dismiss.run());
        sheet.addView(btnClose);

        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);

        scrim.animate().alpha(1f).setDuration(200).start();
        sheet.animate().translationY(0f).alpha(1f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
    }

    private void dismissOverlayIfPresent(ViewGroup contentRoot, String tag) {
        if ("jiesync_fullscreen_map".equals(tag) && fullscreenWebView != null) {
            fullscreenWebView.destroy();
            fullscreenWebView = null;
            fullscreenMapReady = false;
        }
        View v = contentRoot.findViewWithTag(tag);
        if (v != null) {
            contentRoot.removeView(v);
        }
    }

    private void selectFilterChip(MaterialButton activeChip) {
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int onPrimary = ContextCompat.getColor(requireContext(), R.color.pure_white);
        int glassFill = ContextCompat.getColor(requireContext(), R.color.glass_card_fill);
        int glassStroke = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);

        for (MaterialButton chip : filterChips) {
            if (chip == null) continue;
            boolean selected = (chip == activeChip);
            chip.setBackgroundTintList(ColorStateList.valueOf(selected ? BrandColors.primaryFill(requireContext()) : glassFill));
            chip.setTextColor(selected ? onPrimary : textPrimary);
            chip.setStrokeColor(ColorStateList.valueOf(selected ? primary : glassStroke));
            chip.setStrokeWidth(selected ? 0 : 2);
            chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }

        if (activeChip != null) {
            int id = activeChip.getId();
            if (id == R.id.chip_issues) activeCategory = "ISSUES";
            else if (id == R.id.chip_academic) activeCategory = "ACADEMIC";
            else if (id == R.id.chip_hostels) activeCategory = "HOSTEL";
            else if (id == R.id.chip_water) activeCategory = "WATER";
            else activeCategory = "ALL";
        }
        isFacilitiesExpanded = false;
        if (previewMapReady) {
            pushZonesToWebView(webviewUmMap, activeCategory, false);
        }
        renderFacilitiesList();
    }

    private void showResidentSupportSheet(@NonNull Ticket ticket, @NonNull MaterialButton sourceButton) {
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

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText("Support Active Report • " + ticket.getDisplayCode());
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(requireContext());
        tvSub.setText(ticket.getIssueLabel() + " • " + ticket.getFullLocation()
                + "\nUpvoting boosts queue priority (≥3 upvotes auto-escalates to Urgent).");
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, dp(4), 0, dp(12));
        sheet.addView(tvSub);

        android.widget.EditText etAddOn = new android.widget.EditText(requireContext());
        etAddOn.setHint("Optional add-on update for JPPHB (e.g. still flooding corridor)");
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
            String note = etAddOn.getText() != null ? etAddOn.getText().toString().trim() : "";
            DataManager.getInstance().upvoteTicket(requireContext(), ticket.getId(), null, note,
                    new DataManager.OnSubmitCallback() {
                        @Override
                        public void onSuccess(String ticketId, int xpAwarded, double waterSavedLiters) {
                            if (!isAdded()) return;
                            sourceButton.setText("Upvoted ✓");
                            sourceButton.setEnabled(false);
                            sourceButton.setTextColor(textSecondary);
                            sourceButton.setBackgroundTintList(ColorStateList.valueOf(
                                    ContextCompat.getColor(requireContext(), R.color.glass_card_fill)));
                            dismiss.run();
                            GlassBanner.show(getActivity(), "Upvoted " + ticket.getDisplayCode() + " • +" + xpAwarded + " XP");
                        }

                        @Override
                        public void onFailure(String errorMessage) {
                            if (!isAdded()) return;
                            btnConfirm.setEnabled(true);
                            GlassBanner.show(getActivity(), errorMessage);
                        }
                    });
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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int resolveThemeColor(int attr) {
        TypedValue tv = new TypedValue();
        requireContext().getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
