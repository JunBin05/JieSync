package my.edu.um.jiesync.ui;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;

public class HeatmapScreen extends Fragment {

    private MaterialButton[] filterChips;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_heatmap, container, false);

        MaterialCardView facilityCard = view.findViewById(R.id.card_heatmap);
        View cardKk10 = view.findViewById(R.id.card_facility_kk10);
        View cardKk12 = view.findViewById(R.id.card_facility_kk12);
        View ivNotifications = view.findViewById(R.id.iv_notifications);
        View ivAvatar = view.findViewById(R.id.iv_avatar);
        View cardSearch = view.findViewById(R.id.card_search);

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

        UiMotion.attachSpringPress(facilityCard, cardKk10, cardKk12, ivNotifications, ivAvatar, cardSearch);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.heatmap_content_root));

        View.OnClickListener openVerifyListener = v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).loadFragment(new VerifyFixScreen());
            }
        };

        if (facilityCard != null) facilityCard.setOnClickListener(openVerifyListener);
        if (cardKk10 != null) cardKk10.setOnClickListener(openVerifyListener);
        if (cardKk12 != null) cardKk12.setOnClickListener(openVerifyListener);

        if (ivAvatar != null) {
            ivAvatar.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).loadFragment(new ProfileLeaderboardScreen());
                }
            });
        }

        if (ivNotifications != null) {
            ivNotifications.setOnClickListener(v -> GlassBanner.show(
                    getActivity(),
                    "1 repair at KK10 Block B awaits verification"
            ));
        }

        if (cardSearch != null) {
            cardSearch.setOnClickListener(v -> GlassBanner.show(
                    getActivity(),
                    "Filter facilities by KK or Faculty"
            ));
        }

        return view;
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
    }

    private int resolveThemeColor(int attr) {
        TypedValue tv = new TypedValue();
        requireContext().getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
