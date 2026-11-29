package my.edu.um.jiesync.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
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

    private String activeCategoryFilter = "ALL";
    private String currentSearchQuery = "";

    private MaterialButton chipAll;
    private MaterialButton chipAcademic;
    private MaterialButton chipHostels;
    private MaterialButton chipWater;
    private EditText etSearchCampus;

    private TextView tvHeatmapPillStatus;
    private TextView tvWaterFlowRate;
    private TextView tvWaterHoursSaved;
    private TextView tvWaterTotalSaved;
    private LinearLayout llFacilitiesContainer;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_heatmap, container, false);

        // Bind Views
        chipAll = view.findViewById(R.id.chip_all);
        chipAcademic = view.findViewById(R.id.chip_academic);
        chipHostels = view.findViewById(R.id.chip_hostels);
        chipWater = view.findViewById(R.id.chip_water);
        etSearchCampus = view.findViewById(R.id.et_search_campus);

        tvHeatmapPillStatus = view.findViewById(R.id.tv_heatmap_pill_status);
        tvWaterFlowRate = view.findViewById(R.id.tv_water_flow_rate);
        tvWaterHoursSaved = view.findViewById(R.id.tv_water_hours_saved);
        tvWaterTotalSaved = view.findViewById(R.id.tv_water_total_saved);
        llFacilitiesContainer = view.findViewById(R.id.ll_facilities_container);

        MaterialCardView cardHeatmap = view.findViewById(R.id.card_heatmap);

        // Heatmap Card Click -> Inspect issue on VerifyFixScreen
        if (cardHeatmap != null) {
            cardHeatmap.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).loadFragment(new VerifyFixScreen());
                }
            });
        }

        // Setup Filter Chips
        setupChipListeners();

        // Setup Search Listener
        if (etSearchCampus != null) {
            etSearchCampus.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    currentSearchQuery = s.toString();
                    renderFacilities();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }

        // Register Data Listener
        DataManager.getInstance().addListener(this);

        // Initial Data Binding & Render
        updateHeatmapHeaderAndCalculator();
        renderFacilities();

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        DataManager.getInstance().removeListener(this);
    }

    @Override
    public void onDataChanged() {
        if (isAdded()) {
            updateHeatmapHeaderAndCalculator();
            renderFacilities();
        }
    }

    private void setupChipListeners() {
        if (chipAll != null) {
            chipAll.setOnClickListener(v -> {
                activeCategoryFilter = "ALL";
                updateChipUI();
                renderFacilities();
            });
        }
        if (chipAcademic != null) {
            chipAcademic.setOnClickListener(v -> {
                activeCategoryFilter = "ACADEMIC";
                updateChipUI();
                renderFacilities();
            });
        }
        if (chipHostels != null) {
            chipHostels.setOnClickListener(v -> {
                activeCategoryFilter = "HOSTEL";
                updateChipUI();
                renderFacilities();
            });
        }
        if (chipWater != null) {
            chipWater.setOnClickListener(v -> {
                activeCategoryFilter = "WATER";
                updateChipUI();
                renderFacilities();
            });
        }
        updateChipUI();
    }

    private void updateChipUI() {
        if (!isAdded()) return;

        setChipStyle(chipAll, activeCategoryFilter.equalsIgnoreCase("ALL"));
        setChipStyle(chipAcademic, activeCategoryFilter.equalsIgnoreCase("ACADEMIC"));
        setChipStyle(chipHostels, activeCategoryFilter.equalsIgnoreCase("HOSTEL"));
        setChipStyle(chipWater, activeCategoryFilter.equalsIgnoreCase("WATER"));
    }

    private void setChipStyle(MaterialButton chip, boolean isActive) {
        if (chip == null) return;
        int cobaltBlue = ContextCompat.getColor(requireContext(), R.color.cobalt_blue);
        int darkSlate = ContextCompat.getColor(requireContext(), R.color.dark_slate);
        int pureWhite = ContextCompat.getColor(requireContext(), R.color.pure_white);

        if (isActive) {
            chip.setBackgroundTintList(ColorStateList.valueOf(cobaltBlue));
            chip.setTextColor(pureWhite);
            chip.setStrokeWidth(0);
        } else {
            chip.setBackgroundTintList(ColorStateList.valueOf(pureWhite));
            chip.setTextColor(darkSlate);
            chip.setStrokeColor(ColorStateList.valueOf(Color.parseColor("#CBD5E1")));
            chip.setStrokeWidth(2);
        }
    }

    private void updateHeatmapHeaderAndCalculator() {
        DataManager dm = DataManager.getInstance();

        // 1. Campus-wide Restroom Health Heatmap Status
        int totalOp = dm.getTotalOperationalRestrooms();
        int totalRes = dm.getTotalRestroomsCount();
        int healthPct = dm.getOverallCampusHealthPercentage();

        if (tvHeatmapPillStatus != null) {
            tvHeatmapPillStatus.setText(String.format(
                    Locale.US,
                    "%d/%d Restrooms • %d%% Operational",
                    totalOp, totalRes, healthPct
            ));
        }

        // 2. Clean Water Saved Calculator
        // Formula: Water Saved (Liters) = Leak Rate (L/min) * 60 * AI Dispatch Hours Saved
        double avgFlowRate = dm.getAverageLeakFlowRateLpm();
        double hoursSaved = dm.getTotalHoursSavedByAi();
        double totalSavedLiters = dm.getTotalWaterSavedLiters();

        if (tvWaterFlowRate != null) {
            tvWaterFlowRate.setText(String.format(Locale.US, "Avg Leak Rate: %.1f L/min", avgFlowRate));
        }
        if (tvWaterHoursSaved != null) {
            tvWaterHoursSaved.setText(String.format(Locale.US, "AI Dispatch Hours Saved: %.1f h", hoursSaved));
        }
        if (tvWaterTotalSaved != null) {
            tvWaterTotalSaved.setText(WaterSavingsCalculator.formatWaterSaved(totalSavedLiters));
        }
    }

    private void renderFacilities() {
        if (llFacilitiesContainer == null || !isAdded()) return;

        llFacilitiesContainer.removeAllViews();
        List<RestroomFacility> facilities = DataManager.getInstance().getFilteredFacilities(activeCategoryFilter, currentSearchQuery);

        if (facilities.isEmpty()) {
            TextView emptyTv = new TextView(requireContext());
            emptyTv.setText("No restroom facilities found matching filter.");
            emptyTv.setTextColor(ContextCompat.getColor(requireContext(), R.color.slate_gray));
            emptyTv.setPadding(16, 32, 16, 32);
            llFacilitiesContainer.addView(emptyTv);
            return;
        }

        // Render facilities in pairs or individual cards
        for (RestroomFacility f : facilities) {
            View cardView = createFacilityCardView(f);
            llFacilitiesContainer.addView(cardView);
        }
    }

    private View createFacilityCardView(RestroomFacility f) {
        MaterialCardView card = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.setMargins(0, 0, 0, 16);
        card.setLayoutParams(params);
        card.setRadius(28);
        card.setCardElevation(0);
        card.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.pure_white));
        card.setStrokeColor(Color.parseColor("#E2E8F0"));
        card.setStrokeWidth(2);

        LinearLayout inner = new LinearLayout(requireContext());
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(32, 28, 32, 28);

        TextView tvName = new TextView(requireContext());
        tvName.setText(f.getName());
        tvName.setTextColor(ContextCompat.getColor(requireContext(), R.color.dark_slate));
        tvName.setTextSize(14);
        tvName.setTypeface(null, android.graphics.Typeface.BOLD);

        TextView tvStatus = new TextView(requireContext());
        tvStatus.setPadding(0, 8, 0, 0);
        tvStatus.setTextSize(12);
        tvStatus.setTypeface(null, android.graphics.Typeface.BOLD);

        if ("OPERATIONAL".equalsIgnoreCase(f.getStatus())) {
            tvStatus.setText("● Operational (" + f.getHealthPercentage() + "%)");
            tvStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.emerald_green));
        } else if ("MINOR_LEAK".equalsIgnoreCase(f.getStatus())) {
            tvStatus.setText("● Minor Leak (" + f.getReportCount() + " reports)");
            tvStatus.setTextColor(Color.parseColor("#EAB308"));
        } else if ("URGENT_OVERFLOW".equalsIgnoreCase(f.getStatus())) {
            tvStatus.setText("● URGENT OVERFLOW (" + f.getReportCount() + " reports)");
            tvStatus.setTextColor(Color.parseColor("#EF4444"));
        } else {
            tvStatus.setText("● Out of Order");
            tvStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.slate_gray));
        }

        TextView tvMeta = new TextView(requireContext());
        tvMeta.setPadding(0, 8, 0, 0);
        tvMeta.setTextSize(11);
        tvMeta.setTextColor(ContextCompat.getColor(requireContext(), R.color.slate_gray));
        tvMeta.setText(String.format(
                Locale.US,
                "Tag: %s • Water Saved: %s • Inspected %s",
                f.getLocationTag(),
                WaterSavingsCalculator.formatWaterSaved(f.calculateWaterSavedLiters()),
                f.getLastInspected()
        ));

        inner.addView(tvName);
        inner.addView(tvStatus);
        inner.addView(tvMeta);
        card.addView(inner);

        card.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).loadFragment(new VerifyFixScreen());
            }
        });

        return card;
    }
}
