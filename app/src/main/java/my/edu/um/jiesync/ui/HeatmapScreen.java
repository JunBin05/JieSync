package my.edu.um.jiesync.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.util.List;
import java.util.Locale;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketStatus;
import my.edu.um.jiesync.model.RestroomFacility;
import my.edu.um.jiesync.model.WaterSavingsCalculator;

public class HeatmapScreen extends Fragment implements DataManager.OnDataChangeListener {

    private MaterialButton[] filterChips;
    private TextView tvStatusBadge;
    private TextView tvMapStatusPill;
    private TextView tvFacilitiesCount;
    private EditText etSearch;
    private FrameLayout mapPinsOverlay;
    private LinearLayout llFacilitiesContainer;

    private View cardVerifyBanner;
    private TextView tvVerifyBannerTitle;
    private TextView tvVerifyBannerSub;

    private String activeCategory = "ALL";
    private String searchQuery = "";

    // Normalized map coordinates [xFraction, yFraction] for UM zones on the 360x196 campus canvas
    private static final Object[][] MAP_ZONES = {
            {"ENG", 0.21f, 0.36f},
            {"KK10", 0.48f, 0.27f},
            {"KK12", 0.74f, 0.31f},
            {"FSKTM", 0.30f, 0.69f},
            {"SCIENCE", 0.56f, 0.54f},
            {"KK1", 0.80f, 0.66f}
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_heatmap, container, false);

        View ivNotifications = view.findViewById(R.id.iv_notifications);
        View ivAvatar = view.findViewById(R.id.iv_avatar);

        tvStatusBadge = view.findViewById(R.id.tv_status_badge);
        tvMapStatusPill = view.findViewById(R.id.tv_map_status_pill);
        tvFacilitiesCount = view.findViewById(R.id.tv_facilities_count);
        etSearch = view.findViewById(R.id.et_search_facilities);
        mapPinsOverlay = view.findViewById(R.id.map_pins_overlay);
        llFacilitiesContainer = view.findViewById(R.id.ll_facilities_container);

        cardVerifyBanner = view.findViewById(R.id.card_verify_banner);
        tvVerifyBannerTitle = view.findViewById(R.id.tv_verify_banner_title);
        tvVerifyBannerSub = view.findViewById(R.id.tv_verify_banner_sub);

        MaterialButton chipAll = view.findViewById(R.id.chip_all);
        MaterialButton chipAcademic = view.findViewById(R.id.chip_academic);
        MaterialButton chipHostels = view.findViewById(R.id.chip_hostels);
        MaterialButton chipWater = view.findViewById(R.id.chip_water);
        filterChips = new MaterialButton[]{chipAll, chipAcademic, chipHostels, chipWater};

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

        UiMotion.attachSpringPress(cardVerifyBanner, ivNotifications, ivAvatar);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.heatmap_content_root));

        if (cardVerifyBanner != null) {
            cardVerifyBanner.setOnClickListener(v -> openNextPendingVerification());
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
                List<Ticket> pending = DataManager.getInstance().getPendingVerificationTickets();
                if (!pending.isEmpty()) {
                    openNextPendingVerification();
                } else {
                    GlassBanner.show(getActivity(), "All campus repairs are up to date");
                }
            });
        }

        DataManager.getInstance().ensureListening(requireContext());
        renderAll();

        return view;
    }

    private void openNextPendingVerification() {
        List<Ticket> pending = DataManager.getInstance().getPendingVerificationTickets();
        if (pending.isEmpty()) {
            GlassBanner.show(getActivity(), "No repairs currently await verification");
            return;
        }
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).loadFragment(VerifyFixScreen.newInstance(pending.get(0).getId()));
        }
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
            pill.append("● ").append(healthyZones).append(" Healthy");
            if (activeZones > 0) pill.append("  •  ").append(activeZones).append(" Active");
            if (urgentZones > 0) pill.append("  •  ").append(urgentZones).append(" Urgent");
            tvMapStatusPill.setText(pill.toString());
        }

        // Dedicated "Pending Verification (+5 XP)" Banner
        List<Ticket> pending = dm.getPendingVerificationTickets();
        if (cardVerifyBanner != null) {
            if (pending.isEmpty()) {
                cardVerifyBanner.setVisibility(View.GONE);
            } else {
                cardVerifyBanner.setVisibility(View.VISIBLE);
                Ticket first = pending.get(0);
                if (tvVerifyBannerTitle != null) {
                    tvVerifyBannerTitle.setText(pending.size() + " Repair"
                            + (pending.size() > 1 ? "s" : "") + " Need Your Verification");
                }
                if (tvVerifyBannerSub != null) {
                    tvVerifyBannerSub.setText(first.getLocationTitle() + " • " + first.getIssueLabel() + " (+5 XP)");
                }
            }
        }

        renderLiveMapPins(all);
        renderFacilitiesList();
    }

    private void renderLiveMapPins(List<RestroomFacility> allFacilities) {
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
            int white = ContextCompat.getColor(requireContext(), R.color.pure_white);

            for (Object[] z : MAP_ZONES) {
                String tag = (String) z[0];
                float xf = (float) z[1];
                float yf = (float) z[2];

                RestroomFacility matched = null;
                for (RestroomFacility f : allFacilities) {
                    if (tag.equalsIgnoreCase(f.getLocationTag())) {
                        matched = f;
                        break;
                    }
                }
                if (matched == null) continue;
                final RestroomFacility facility = matched;

                int pinColor = emerald;
                if ("URGENT_OVERFLOW".equalsIgnoreCase(facility.getStatus())) {
                    pinColor = red;
                } else if ("MINOR_LEAK".equalsIgnoreCase(facility.getStatus())) {
                    pinColor = amber;
                }

                // Sleek Apple Maps floating zone pill pin (dot + short zone code)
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
        llFacilitiesContainer.removeAllViews();

        List<RestroomFacility> list = DataManager.getInstance().getFacilities(activeCategory, searchQuery);
        if (tvFacilitiesCount != null) {
            tvFacilitiesCount.setText(list.size() + " zone" + (list.size() == 1 ? "" : "s"));
        }

        if (list.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("No matching UM facilities found.");
            empty.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
            empty.setTextSize(13f);
            empty.setPadding(dp(18), dp(18), dp(18), dp(18));
            llFacilitiesContainer.addView(empty);
            return;
        }

        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int outline = resolveThemeColor(com.google.android.material.R.attr.colorOutline);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int emeraldBg = ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg);
        int amberText = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
        int amberBg = ContextCompat.getColor(requireContext(), R.color.pill_amber_bg);
        int redText = ContextCompat.getColor(requireContext(), R.color.pill_red_text);
        int redBg = ContextCompat.getColor(requireContext(), R.color.pill_red_bg);

        for (int i = 0; i < list.size(); i++) {
            final RestroomFacility f = list.get(i);

            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(13), dp(14), dp(13));
            row.setClickable(true);
            row.setFocusable(true);

            // Live status dot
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

            // Name + compact subtitle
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
            tvSub.setText(f.getLocationTag() + " • " + f.getOperationalRestrooms() + "/" + f.getTotalRestrooms() + " stalls ok");
            tvSub.setTextColor(textSecondary);
            tvSub.setTextSize(11.5f);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(2);
            textCol.addView(tvSub, subLp);
            row.addView(textCol);

            // Compact status pill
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

            // Trailing chevron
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

            if (i < list.size() - 1) {
                View divider = new View(requireContext());
                LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                divLp.setMargins(dp(37), 0, dp(16), 0);
                divider.setBackgroundColor(outline);
                llFacilitiesContainer.addView(divider, divLp);
            }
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
        overlay.setElevation(dp(24));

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

        // Grab handle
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

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(facility.getName());
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvMeta = new TextView(requireContext());
        tvMeta.setText(facility.getLocationTag() + " • "
                + facility.getOperationalRestrooms() + "/" + facility.getTotalRestrooms()
                + " stalls operational (" + facility.getHealthPercentage() + "%)");
        tvMeta.setTextColor(textSecondary);
        tvMeta.setTextSize(12.5f);
        tvMeta.setPadding(0, dp(3), 0, dp(14));
        sheet.addView(tvMeta);

        // Live active tickets for this zone
        List<Ticket> activeTickets = DataManager.getInstance().getActiveTicketsForZone(facility.getLocationTag());

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout ticketsBox = new LinearLayout(requireContext());
        ticketsBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(ticketsBox);
        int maxH = Math.min(dp(220), (int) (getResources().getDisplayMetrics().heightPixels * 0.30f));

        if (activeTickets.isEmpty()) {
            MaterialCardView okCard = new MaterialCardView(requireContext());
            okCard.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg));
            okCard.setRadius(dp(16));
            okCard.setCardElevation(0f);
            okCard.setStrokeWidth(0);
            TextView tvOk = new TextView(requireContext());
            tvOk.setText("All restrooms in " + facility.getLocationTag() + " are currently operational with no open tickets.");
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
                tvIssue.setText(t.getStallAndIssue());
                tvIssue.setTextColor(textPrimary);
                tvIssue.setTextSize(13.5f);
                tvIssue.setTypeface(null, Typeface.BOLD);
                tInner.addView(tvIssue);

                TextView tvStatus = new TextView(requireContext());
                tvStatus.setText("Status: " + t.getStatus().getLabel() + " • Severity: " + t.getSeverity().getLabel());
                tvStatus.setTextColor(textSecondary);
                tvStatus.setTextSize(11.5f);
                tvStatus.setPadding(0, dp(2), 0, 0);
                tInner.addView(tvStatus);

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
                    btnVerify.setBackgroundTintList(ColorStateList.valueOf(primary));
                    btnVerify.setCornerRadius(dp(12));
                    btnVerify.setInsetTop(0);
                    btnVerify.setInsetBottom(0);
                    btnVerify.setOnClickListener(v -> {
                        dismiss.run();
                        if (getActivity() instanceof MainActivity) {
                            ((MainActivity) getActivity()).loadFragment(VerifyFixScreen.newInstance(t.getId()));
                        }
                    });
                    tInner.addView(btnVerify);
                }

                tCard.addView(tInner);
                ticketsBox.addView(tCard);
            }
            LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, activeTickets.size() > 2 ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT);
            sheet.addView(scroll, scrollLp);
        }

        // Primary Action: 1-tap Report Issue Here (pre-fills Building!)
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
        btnReportHere.setBackgroundTintList(ColorStateList.valueOf(emerald));
        btnReportHere.setCornerRadius(dp(15));
        btnReportHere.setOnClickListener(v -> {
            dismiss.run();
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).loadFragment(
                        ReportIncidentScreen.newInstance(mapLocationTagToBuilding(facility.getLocationTag())));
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

    private String mapLocationTagToBuilding(String tag) {
        if ("ENG".equalsIgnoreCase(tag)) return "Faculty of Engineering";
        if ("SCIENCE".equalsIgnoreCase(tag)) return "Faculty of Science";
        if ("WATER_KK10".equalsIgnoreCase(tag)) return "KK10";
        return tag;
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
            chip.setBackgroundTintList(ColorStateList.valueOf(selected ? primary : glassFill));
            chip.setTextColor(selected ? onPrimary : textPrimary);
            chip.setStrokeColor(ColorStateList.valueOf(selected ? primary : glassStroke));
            chip.setStrokeWidth(selected ? 0 : 2);
            chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }

        if (activeChip != null) {
            int id = activeChip.getId();
            if (id == R.id.chip_academic) activeCategory = "ACADEMIC";
            else if (id == R.id.chip_hostels) activeCategory = "HOSTEL";
            else if (id == R.id.chip_water) activeCategory = "WATER";
            else activeCategory = "ALL";
        }
        renderFacilitiesList();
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
