package my.edu.um.jiesync.ui;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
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
import my.edu.um.jiesync.model.RestroomFacility;
import my.edu.um.jiesync.model.WaterSavingsCalculator;

public class HeatmapScreen extends Fragment implements DataManager.OnDataChangeListener {

    private MaterialButton[] filterChips;
    private TextView tvStatusBadge;
    private TextView tvMapStatusPill;
    private EditText etSearch;
    private LinearLayout llFacilitiesContainer;

    private String activeCategory = "ALL";
    private String searchQuery = "";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_heatmap, container, false);

        MaterialCardView facilityCard = view.findViewById(R.id.card_heatmap);
        View ivNotifications = view.findViewById(R.id.iv_notifications);
        View ivAvatar = view.findViewById(R.id.iv_avatar);

        tvStatusBadge = view.findViewById(R.id.tv_status_badge);
        tvMapStatusPill = view.findViewById(R.id.tv_map_status_pill);
        etSearch = view.findViewById(R.id.et_search_facilities);
        llFacilitiesContainer = view.findViewById(R.id.ll_facilities_container);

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
                    renderFacilities();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }

        UiMotion.attachSpringPress(facilityCard, ivNotifications, ivAvatar);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.heatmap_content_root));

        if (facilityCard != null) {
            facilityCard.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).loadFragment(new VerifyFixScreen());
                }
            });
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
                int pending = DataManager.getInstance().getPendingVerificationCount();
                String msg = (pending > 0)
                        ? pending + " repair" + (pending > 1 ? "s" : "") + " await community verification"
                        : "All campus repairs are up to date";
                GlassBanner.show(getActivity(), msg);
            });
        }

        DataManager.getInstance().ensureListening(requireContext());
        renderAll();

        return view;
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
        int operationalZones = 0;
        for (RestroomFacility f : all) {
            totalStalls += f.getTotalRestrooms();
            opStalls += f.getOperationalRestrooms();
            if ("OPERATIONAL".equalsIgnoreCase(f.getStatus())) {
                operationalZones++;
            }
        }
        int pct = (totalStalls > 0) ? (int) Math.round((opStalls * 100.0) / totalStalls) : 100;
        String saved = WaterSavingsCalculator.formatWaterSaved(dm.getTotalCampusWaterSavedLiters());

        if (tvStatusBadge != null) {
            tvStatusBadge.setText(String.format(Locale.US, "Campus Live • %d%% Operational • %s Saved", pct, saved));
        }
        if (tvMapStatusPill != null) {
            tvMapStatusPill.setText(String.format(Locale.US, "%d/%d Zones Healthy • Tap to Verify Fix", operationalZones, all.size()));
        }

        renderFacilities();
    }

    private void renderFacilities() {
        if (llFacilitiesContainer == null || !isAdded()) return;
        llFacilitiesContainer.removeAllViews();

        List<RestroomFacility> list = DataManager.getInstance().getFacilities(activeCategory, searchQuery);
        if (list.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("No matching UM facilities found.");
            empty.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
            empty.setTextSize(13f);
            empty.setPadding(dp(8), dp(12), dp(8), dp(12));
            llFacilitiesContainer.addView(empty);
            return;
        }

        int glassFill = ContextCompat.getColor(requireContext(), R.color.glass_card_fill);
        int glassStroke = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int amber = ContextCompat.getColor(requireContext(), R.color.amber_warn);
        int red = ContextCompat.getColor(requireContext(), R.color.emergency_red);

        // Render in clean 2-column Apple Liquid Glass grid rows
        for (int i = 0; i < list.size(); i += 2) {
            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(10);
            row.setLayoutParams(rowLp);

            row.addView(createFacilityCard(list.get(i), true, glassFill, glassStroke, textPrimary, textSecondary, emerald, amber, red));
            if (i + 1 < list.size()) {
                row.addView(createFacilityCard(list.get(i + 1), false, glassFill, glassStroke, textPrimary, textSecondary, emerald, amber, red));
            } else {
                View spacer = new View(requireContext());
                LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, 1, 1f);
                spLp.setMarginStart(dp(6));
                spacer.setLayoutParams(spLp);
                row.addView(spacer);
            }
            llFacilitiesContainer.addView(row);
        }
    }

    private MaterialCardView createFacilityCard(RestroomFacility f, boolean isLeft,
                                                int glassFill, int glassStroke,
                                                int textPrimary, int textSecondary,
                                                int emerald, int amber, int red) {
        MaterialCardView card = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (isLeft) {
            lp.setMarginEnd(dp(6));
        } else {
            lp.setMarginStart(dp(6));
        }
        card.setLayoutParams(lp);
        card.setCardBackgroundColor(glassFill);
        card.setRadius(dp(20));
        card.setCardElevation(dp(4));
        card.setStrokeColor(glassStroke);
        card.setStrokeWidth(dp(1));

        LinearLayout inner = new LinearLayout(requireContext());
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(15), dp(15), dp(15), dp(15));

        TextView tvName = new TextView(requireContext());
        tvName.setText(f.getName());
        tvName.setTextColor(textPrimary);
        tvName.setTextSize(13.5f);
        tvName.setTypeface(null, Typeface.BOLD);
        tvName.setMaxLines(2);
        inner.addView(tvName);

        TextView tvTag = new TextView(requireContext());
        tvTag.setText(f.getLocationTag() + " • " + f.getOperationalRestrooms() + "/" + f.getTotalRestrooms() + " ok");
        tvTag.setTextColor(textSecondary);
        tvTag.setTextSize(11f);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = dp(2);
        inner.addView(tvTag, tagLp);

        TextView tvStatus = new TextView(requireContext());
        String statusText;
        int statusColor;
        if ("URGENT_OVERFLOW".equalsIgnoreCase(f.getStatus())) {
            statusText = "● Urgent Issue";
            statusColor = red;
        } else if ("MINOR_LEAK".equalsIgnoreCase(f.getStatus())) {
            statusText = "● Active Issue";
            statusColor = amber;
        } else {
            statusText = "● Operational";
            statusColor = emerald;
        }
        tvStatus.setText(statusText);
        tvStatus.setTextColor(statusColor);
        tvStatus.setTextSize(12f);
        tvStatus.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(10);
        inner.addView(tvStatus, stLp);

        TextView tvMeta = new TextView(requireContext());
        tvMeta.setText(f.getLastInspected());
        tvMeta.setTextColor(textSecondary);
        tvMeta.setTextSize(11f);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = dp(4);
        inner.addView(tvMeta, metaLp);

        card.addView(inner);
        UiMotion.attachSpringPress(card);
        card.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).loadFragment(new VerifyFixScreen());
            }
        });
        return card;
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
        renderFacilities();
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
