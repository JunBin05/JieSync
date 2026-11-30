package my.edu.um.jiesync.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.transition.TransitionManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;

public class ProfileLeaderboardScreen extends Fragment {

    private static final class RankEntry {
        final String name;
        final String subtitle;
        final String xp;
        final boolean isUser;

        RankEntry(String name, String subtitle, String xp, boolean isUser) {
            this.name = name;
            this.subtitle = subtitle;
            this.xp = xp;
            this.isUser = isUser;
        }
    }

    private static final RankEntry[] OVERALL_DATA = new RankEntry[]{
            new RankEntry("Alex Tan (KK12)", "1,540 L water saved", "520 XP", false),
            new RankEntry("You (KK10)", "1,240 L water saved", "420 XP", true),
            new RankEntry("Sarah Lim (KK10)", "1,120 L water saved", "390 XP", false),
            new RankEntry("Aiman Hakim (KK8)", "980 L water saved", "345 XP", false),
            new RankEntry("Mei Ling (FSKTM)", "870 L water saved", "310 XP", false),
            new RankEntry("Daniel Raj (KK7)", "760 L water saved", "285 XP", false),
            new RankEntry("Nurul Izzah (KK4)", "640 L water saved", "240 XP", false),
            new RankEntry("Jason Chong (KK1)", "520 L water saved", "210 XP", false)
    };

    private static final RankEntry[] HOSTELS_DATA = new RankEntry[]{
            new RankEntry("KK10 (Your College)", "4,820 L water saved", "1,840 XP", true),
            new RankEntry("KK12 (Raja Dr. Nazrin)", "3,910 L water saved", "1,520 XP", false),
            new RankEntry("KK8 (Kinabalu)", "3,400 L water saved", "1,290 XP", false),
            new RankEntry("KK7 (Za'ba)", "2,980 L water saved", "1,140 XP", false),
            new RankEntry("KK4 (Bestari)", "2,540 L water saved", "960 XP", false),
            new RankEntry("KK1 (Tunku Abdul Rahman)", "2,120 L water saved", "840 XP", false),
            new RankEntry("KK2 (Tuanku Bahiyah)", "1,890 L water saved", "760 XP", false),
            new RankEntry("KK3 (Tuanku Kurshiah)", "1,620 L water saved", "680 XP", false)
    };

    private static final RankEntry[] FACULTIES_DATA = new RankEntry[]{
            new RankEntry("FSKTM (Your Faculty)", "3,650 L water saved", "1,410 XP", true),
            new RankEntry("Faculty of Engineering", "3,120 L water saved", "1,190 XP", false),
            new RankEntry("Faculty of Science", "2,740 L water saved", "980 XP", false),
            new RankEntry("Faculty of Medicine", "2,310 L water saved", "890 XP", false),
            new RankEntry("Faculty of Business & Econ", "1,940 L water saved", "740 XP", false),
            new RankEntry("Faculty of Law", "1,580 L water saved", "610 XP", false),
            new RankEntry("Faculty of Arts & Soc. Sci.", "1,290 L water saved", "520 XP", false)
    };

    private MaterialButton tabActivity;
    private MaterialButton tabLeaderboard;
    private View sectionActivity;
    private View sectionLeaderboard;

    private MaterialButton[] filterButtons;
    private LinearLayout llLeaderboardRows;
    private ViewGroup cardLeaderboardList;
    private MaterialButton btnToggleLeaderboard;

    private RankEntry[] activeDataset = OVERALL_DATA;
    private boolean isLeaderboardExpanded = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_profile, container, false);

        View btnSignOut = view.findViewById(R.id.btn_sign_out);
        View btnInfo = view.findViewById(R.id.btn_info);
        View xpProgressContainer = view.findViewById(R.id.xp_progress_container);
        View btnSeeAllReports = view.findViewById(R.id.btn_see_all_reports);
        View btnSeeAllMilestones = view.findViewById(R.id.btn_see_all_milestones);

        tabActivity = view.findViewById(R.id.tab_achievements);
        tabLeaderboard = view.findViewById(R.id.tab_leaderboard);
        sectionActivity = view.findViewById(R.id.section_achievements);
        sectionLeaderboard = view.findViewById(R.id.section_leaderboard);

        MaterialButton btnOverall = view.findViewById(R.id.btn_filter_overall);
        MaterialButton btnHostels = view.findViewById(R.id.btn_filter_hostels);
        MaterialButton btnFaculties = view.findViewById(R.id.btn_filter_faculties);
        filterButtons = new MaterialButton[]{btnOverall, btnHostels, btnFaculties};

        llLeaderboardRows = view.findViewById(R.id.ll_leaderboard_rows);
        cardLeaderboardList = view.findViewById(R.id.card_leaderboard_list);
        btnToggleLeaderboard = view.findViewById(R.id.btn_toggle_leaderboard);

        // Wire 2-Tab Switcher (My Activity | Leaderboard), default to My Activity
        if (tabActivity != null) {
            tabActivity.setOnClickListener(v -> selectMainTab(false));
        }
        if (tabLeaderboard != null) {
            tabLeaderboard.setOnClickListener(v -> selectMainTab(true));
        }
        selectMainTab(false);

        // Wire Leaderboard Scope Pills (Overall | Hostels | Faculties)
        for (MaterialButton btn : filterButtons) {
            if (btn != null) {
                UiMotion.attachSpringPress(btn);
                btn.setOnClickListener(v -> selectLeaderboardScope(btn));
            }
        }
        selectLeaderboardScope(btnOverall);

        // Inline expand/collapse leaderboard
        if (btnToggleLeaderboard != null) {
            btnToggleLeaderboard.setOnClickListener(v -> {
                isLeaderboardExpanded = !isLeaderboardExpanded;
                if (cardLeaderboardList != null) {
                    TransitionManager.beginDelayedTransition(cardLeaderboardList);
                }
                renderLeaderboardRows();
            });
        }

        UiMotion.attachSpringPress(btnSignOut, tabActivity, tabLeaderboard);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.profile_content_root));

        // Top-right Sign Out (signs out of Firebase Auth & clears JieSyncSession)
        if (btnSignOut != null) {
            btnSignOut.setOnClickListener(v -> {
                GlassBanner.show(getActivity(), "Signed out • See you soon");
                if (getActivity() instanceof MainActivity) {
                    LoginScreen.logout((MainActivity) getActivity());
                }
            });
        }

        // Open Apple Floating Bottom Sheets
        View.OnClickListener openXpGuide = v -> showOverlaySheet(
                R.layout.dialog_xp_guide, R.id.btn_close_xp_sheet, "jiesync_xp_sheet");
        if (btnInfo != null) btnInfo.setOnClickListener(openXpGuide);
        if (xpProgressContainer != null) xpProgressContainer.setOnClickListener(openXpGuide);

        if (btnSeeAllReports != null) {
            btnSeeAllReports.setOnClickListener(v -> showOverlaySheet(
                    R.layout.dialog_all_reports, R.id.btn_close_reports_sheet, "jiesync_reports_sheet"));
        }

        if (btnSeeAllMilestones != null) {
            btnSeeAllMilestones.setOnClickListener(v -> showOverlaySheet(
                    R.layout.dialog_all_milestones, R.id.btn_close_milestones_sheet, "jiesync_milestones_sheet"));
        }

        return view;
    }

    private void selectMainTab(boolean showLeaderboard) {
        int activeBg = resolveThemeColor(com.google.android.material.R.attr.colorSurface);
        int activeText = resolveThemeColor(android.R.attr.textColorPrimary);
        int inactiveText = resolveThemeColor(android.R.attr.textColorSecondary);

        applySegmentStyle(tabActivity, !showLeaderboard, activeBg, activeText, inactiveText);
        applySegmentStyle(tabLeaderboard, showLeaderboard, activeBg, activeText, inactiveText);

        View incoming = showLeaderboard ? sectionLeaderboard : sectionActivity;
        View outgoing = showLeaderboard ? sectionActivity : sectionLeaderboard;

        if (outgoing != null) {
            outgoing.setVisibility(View.GONE);
        }
        if (incoming != null) {
            incoming.setVisibility(View.VISIBLE);
            incoming.setAlpha(0f);
            incoming.setTranslationY(14f);
            incoming.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator(2.0f))
                    .start();
        }
    }

    private void selectLeaderboardScope(MaterialButton activeBtn) {
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int onPrimary = ContextCompat.getColor(requireContext(), R.color.pure_white);
        int glassFill = ContextCompat.getColor(requireContext(), R.color.glass_card_fill);
        int glassStroke = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);

        for (MaterialButton btn : filterButtons) {
            if (btn == null) continue;
            boolean selected = (btn == activeBtn);
            btn.setBackgroundTintList(ColorStateList.valueOf(selected ? primary : glassFill));
            btn.setTextColor(selected ? onPrimary : textPrimary);
            btn.setStrokeColor(ColorStateList.valueOf(selected ? primary : glassStroke));
            btn.setStrokeWidth(selected ? 0 : 2);
            btn.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }

        if (activeBtn == null) return;
        int id = activeBtn.getId();
        if (id == R.id.btn_filter_hostels) {
            activeDataset = HOSTELS_DATA;
        } else if (id == R.id.btn_filter_faculties) {
            activeDataset = FACULTIES_DATA;
        } else {
            activeDataset = OVERALL_DATA;
        }
        isLeaderboardExpanded = false;
        renderLeaderboardRows();
    }

    private void renderLeaderboardRows() {
        if (llLeaderboardRows == null) return;
        llLeaderboardRows.removeAllViews();

        int limit = isLeaderboardExpanded ? activeDataset.length : Math.min(3, activeDataset.length);
        LayoutInflater inflater = LayoutInflater.from(requireContext());

        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);
        int white = ContextCompat.getColor(requireContext(), R.color.pure_white);
        int highlightBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);
        int goldBg = ContextCompat.getColor(requireContext(), R.color.pill_amber_bg);
        int goldText = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
        int neutralBg = ContextCompat.getColor(requireContext(), R.color.glass_track_fill);

        for (int i = 0; i < limit; i++) {
            RankEntry entry = activeDataset[i];
            View rowView = inflater.inflate(R.layout.item_leaderboard_row, llLeaderboardRows, false);

            MaterialCardView rowRoot = rowView.findViewById(R.id.row_root);
            MaterialCardView badgeBg = rowView.findViewById(R.id.badge_rank_bg);
            TextView tvRank = rowView.findViewById(R.id.tv_rank_num);
            TextView tvName = rowView.findViewById(R.id.tv_row_name);
            TextView tvSub = rowView.findViewById(R.id.tv_row_sub);
            TextView tvXp = rowView.findViewById(R.id.tv_row_xp);

            tvRank.setText(String.valueOf(i + 1));
            tvName.setText(entry.name);
            tvSub.setText(entry.subtitle);
            tvXp.setText(entry.xp);

            if (entry.isUser) {
                rowRoot.setCardBackgroundColor(highlightBg);
                badgeBg.setCardBackgroundColor(primary);
                tvRank.setTextColor(white);
                tvName.setTextColor(primary);
                tvXp.setTextColor(primary);
            } else {
                rowRoot.setCardBackgroundColor(Color.TRANSPARENT);
                if (i == 0) {
                    badgeBg.setCardBackgroundColor(goldBg);
                    tvRank.setTextColor(goldText);
                } else {
                    badgeBg.setCardBackgroundColor(neutralBg);
                    tvRank.setTextColor(textSecondary);
                }
                tvName.setTextColor(textPrimary);
                tvXp.setTextColor(i < 3 ? textPrimary : textSecondary);
            }

            llLeaderboardRows.addView(rowView);
        }

        if (btnToggleLeaderboard != null) {
            if (activeDataset.length <= 3) {
                btnToggleLeaderboard.setVisibility(View.GONE);
            } else {
                btnToggleLeaderboard.setVisibility(View.VISIBLE);
                btnToggleLeaderboard.setText(isLeaderboardExpanded
                        ? "Show Top 3"
                        : "Show All Rankings (" + activeDataset.length + ")");
            }
        }
    }

    private void showOverlaySheet(int layoutResId, int closeBtnId, String tag) {
        if (getActivity() == null) return;
        ViewGroup root = getActivity().findViewById(android.R.id.content);
        if (root == null) return;

        View existing = root.findViewWithTag(tag);
        if (existing != null) {
            root.removeView(existing);
        }

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(tag);
        overlay.setBackgroundColor(Color.parseColor("#73000000"));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(40f);

        View sheetCard = LayoutInflater.from(requireContext()).inflate(layoutResId, overlay, false);
        sheetCard.setClickable(true);

        int marginPx = Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 12, getResources().getDisplayMetrics()));
        int bottomMarginPx = Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 16, getResources().getDisplayMetrics()));

        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
        );
        sheetParams.setMargins(marginPx, 0, marginPx, bottomMarginPx);
        overlay.addView(sheetCard, sheetParams);

        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(220).start();

        sheetCard.setTranslationY(900f);
        sheetCard.animate()
                .translationY(0f)
                .setDuration(280)
                .setInterpolator(new DecelerateInterpolator(2.2f))
                .start();

        Runnable dismissAction = () -> {
            overlay.animate().alpha(0f).setDuration(180).start();
            sheetCard.animate()
                    .translationY(900f)
                    .setDuration(200)
                    .setInterpolator(new AccelerateInterpolator(1.6f))
                    .withEndAction(() -> root.removeView(overlay))
                    .start();
        };

        overlay.setOnClickListener(v -> dismissAction.run());
        View btnClose = sheetCard.findViewById(closeBtnId);
        if (btnClose != null) {
            UiMotion.attachSpringPress(btnClose);
            btnClose.setOnClickListener(v -> dismissAction.run());
        }
    }

    private void applySegmentStyle(MaterialButton button, boolean selected, int activeBg, int activeText, int inactiveText) {
        if (button == null) return;
        button.setBackgroundTintList(ColorStateList.valueOf(selected ? activeBg : Color.TRANSPARENT));
        button.setTextColor(selected ? activeText : inactiveText);
        button.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        button.setElevation(selected ? 4f : 0f);
    }

    private int resolveThemeColor(int attr) {
        TypedValue tv = new TypedValue();
        requireContext().getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
