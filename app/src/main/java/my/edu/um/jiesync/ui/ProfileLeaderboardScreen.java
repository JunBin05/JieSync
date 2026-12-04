package my.edu.um.jiesync.ui;

import my.edu.um.jiesync.util.BrandColors;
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
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.model.LeaderboardEntry;
import my.edu.um.jiesync.model.UserProfile;
import my.edu.um.jiesync.model.UserSubmission;
import my.edu.um.jiesync.model.WaterSavingsCalculator;

public class ProfileLeaderboardScreen extends Fragment implements DataManager.OnDataChangeListener {

    private TextView tvAvatarInitials;
    private TextView tvProfileName;
    private TextView tvProfileMeta;
    private TextView tvUserRank;
    private TextView tvTotalXp;
    private TextView tvXpToNext;
    private ProgressBar progressTierXp;
    private TextView tvWaterSavedStat;
    private TextView tvReportsStat;
    private TextView tvRankStat;

    private LinearLayout llRecentReportsContainer;
    private View btnSeeAllReports;

    private MaterialCardView cardMilestoneWater;
    private TextView tvMilestoneWaterSub;
    private ProgressBar progressBadgeFirst;
    private MaterialCardView cardMilestoneReporter;
    private TextView tvMilestoneReporterSub;
    private ProgressBar progressBadgeReporter;
    private MaterialCardView cardMilestoneVerifier;
    private TextView tvMilestoneVerifierSub;
    private ProgressBar progressBadgeWater;

    private MaterialButton tabActivity;
    private MaterialButton tabLeaderboard;
    private View sectionActivity;
    private View sectionLeaderboard;

    private MaterialButton[] filterButtons;
    private LinearLayout llLeaderboardRows;
    private ViewGroup cardLeaderboardList;
    private View dividerLeaderboardToggle;
    private MaterialButton btnToggleLeaderboard;

    private String activeScope = "OVERALL";
    private boolean isLeaderboardExpanded = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_profile, container, false);

        bindViews(view);

        View btnSignOut = view.findViewById(R.id.btn_sign_out);
        View btnInfo = view.findViewById(R.id.btn_info);
        View xpProgressContainer = view.findViewById(R.id.xp_progress_container);
        View btnSeeAllMilestones = view.findViewById(R.id.btn_see_all_milestones);

        MaterialButton btnOverall = view.findViewById(R.id.btn_filter_overall);
        MaterialButton btnHostels = view.findViewById(R.id.btn_filter_hostels);
        MaterialButton btnFaculties = view.findViewById(R.id.btn_filter_faculties);
        filterButtons = new MaterialButton[]{btnOverall, btnHostels, btnFaculties};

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

        UiMotion.attachSpringPress(btnSignOut, tabActivity, tabLeaderboard,
                cardMilestoneWater, cardMilestoneReporter, cardMilestoneVerifier);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.profile_content_root));

        if (cardMilestoneWater != null) {
            cardMilestoneWater.setOnClickListener(v -> openBadgeDetail(0));
        }
        if (cardMilestoneReporter != null) {
            cardMilestoneReporter.setOnClickListener(v -> openBadgeDetail(1));
        }
        if (cardMilestoneVerifier != null) {
            cardMilestoneVerifier.setOnClickListener(v -> openBadgeDetail(2));
        }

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
                R.layout.dialog_xp_guide, R.id.btn_close_xp_sheet, "jiesync_xp_sheet",
                sheet -> {
                    TextView tvNext = sheet.findViewById(R.id.tv_xp_guide_next_tier);
                    UserProfile u = DataManager.getInstance().getCurrentUser();
                    if (tvNext != null && u != null) {
                        if (u.getTotalXp() >= 1000) {
                            tvNext.setText("Current Tier: " + u.getRankTitle() + " (" + u.getTotalXp() + " XP • Top SDG 6 tier unlocked)");
                        } else {
                            tvNext.setText("Next Tier: " + u.getNextTierName() + " unlocks at "
                                    + u.getNextTierTargetXp() + " XP (" + u.getXpToNextLabel() + ")");
                        }
                    }
                });
        if (btnInfo != null) btnInfo.setOnClickListener(openXpGuide);
        if (xpProgressContainer != null) xpProgressContainer.setOnClickListener(openXpGuide);

        if (btnSeeAllReports != null) {
            btnSeeAllReports.setOnClickListener(v -> showOverlaySheet(
                    R.layout.dialog_all_reports, R.id.btn_close_reports_sheet, "jiesync_reports_sheet",
                    this::bindAllReportsSheet));
        }

        if (btnSeeAllMilestones != null) {
            btnSeeAllMilestones.setOnClickListener(v -> showOverlaySheet(
                    R.layout.dialog_all_milestones, R.id.btn_close_milestones_sheet, "jiesync_milestones_sheet",
                    this::bindAllMilestonesSheet));
        }

        // Start listening to real-time Firestore user profile, reports, and leaderboards
        DataManager.getInstance().ensureListening(requireContext());
        renderAllFromDataManager();

        return view;
    }

    private void bindViews(View view) {
        tvAvatarInitials = view.findViewById(R.id.tv_avatar_initials);
        tvProfileName = view.findViewById(R.id.tv_profile_name);
        tvProfileMeta = view.findViewById(R.id.tv_profile_meta);
        tvUserRank = view.findViewById(R.id.tv_user_rank);
        tvTotalXp = view.findViewById(R.id.tv_total_xp);
        tvXpToNext = view.findViewById(R.id.tv_xp_to_next);
        progressTierXp = view.findViewById(R.id.progress_tier_xp);
        tvWaterSavedStat = view.findViewById(R.id.tv_water_saved_stat);
        tvReportsStat = view.findViewById(R.id.tv_reports_stat);
        tvRankStat = view.findViewById(R.id.tv_rank_stat);

        llRecentReportsContainer = view.findViewById(R.id.ll_recent_reports_container);
        btnSeeAllReports = view.findViewById(R.id.btn_see_all_reports);

        cardMilestoneWater = view.findViewById(R.id.card_milestone_water);
        tvMilestoneWaterSub = view.findViewById(R.id.tv_milestone_water_sub);
        progressBadgeFirst = view.findViewById(R.id.progress_badge_first);
        cardMilestoneReporter = view.findViewById(R.id.card_milestone_reporter);
        tvMilestoneReporterSub = view.findViewById(R.id.tv_milestone_reporter_sub);
        progressBadgeReporter = view.findViewById(R.id.progress_badge_reporter);
        cardMilestoneVerifier = view.findViewById(R.id.card_milestone_verifier);
        tvMilestoneVerifierSub = view.findViewById(R.id.tv_milestone_verifier_sub);
        progressBadgeWater = view.findViewById(R.id.progress_badge_water);

        tabActivity = view.findViewById(R.id.tab_achievements);
        tabLeaderboard = view.findViewById(R.id.tab_leaderboard);
        sectionActivity = view.findViewById(R.id.section_achievements);
        sectionLeaderboard = view.findViewById(R.id.section_leaderboard);

        llLeaderboardRows = view.findViewById(R.id.ll_leaderboard_rows);
        cardLeaderboardList = view.findViewById(R.id.card_leaderboard_list);
        dividerLeaderboardToggle = view.findViewById(R.id.divider_leaderboard_toggle);
        btnToggleLeaderboard = view.findViewById(R.id.btn_toggle_leaderboard);
    }

    @Override
    public void onStart() {
        super.onStart();
        DataManager.getInstance().addListener(this);
        DataManager.getInstance().ensureListening(requireContext());
        renderAllFromDataManager();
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
            renderAllFromDataManager();
        });
    }

    private void renderAllFromDataManager() {
        DataManager dm = DataManager.getInstance();
        UserProfile user = dm.getCurrentUser();
        if (user == null) return;

        // 1. Hero Identity & Impact Card
        if (tvAvatarInitials != null) tvAvatarInitials.setText(user.getInitials());
        if (tvProfileName != null) tvProfileName.setText(user.getName());
        if (tvProfileMeta != null) tvProfileMeta.setText(user.getFormattedMeta());
        if (tvUserRank != null) tvUserRank.setText(user.getRankTitle());

        int xp = user.getTotalXp();
        int nextTarget = user.getNextTierTargetXp();
        if (tvTotalXp != null) {
            tvTotalXp.setText(String.format(Locale.US, "%d / %d XP", xp, nextTarget));
        }
        if (tvXpToNext != null) {
            tvXpToNext.setText(user.getXpToNextLabel());
        }
        if (progressTierXp != null) {
            progressTierXp.setMax(nextTarget);
            progressTierXp.setProgress(Math.min(xp, nextTarget));
        }

        if (tvWaterSavedStat != null) {
            tvWaterSavedStat.setText(WaterSavingsCalculator.formatWaterSaved(user.getWaterSavedLiters()));
        }
        List<UserSubmission> submissions = dm.getUserSubmissions();
        int reportsDisplay = Math.max(user.getReportsCount(), submissions.size());
        if (tvReportsStat != null) {
            tvReportsStat.setText(String.valueOf(reportsDisplay));
        }
        int campusRank = dm.getCurrentUserCampusRank();
        if (tvRankStat != null) {
            tvRankStat.setText(campusRank > 0 ? ("#" + campusRank) : (campusRank < 0 ? "#60+" : "—"));
        }

        // 2. Recent Reports (top 2 newest, or clean empty state)
        renderRecentReports(submissions);

        // 3. SDG 6 Milestones (dynamic progress + dim locked badges cleanly)
        renderMilestonesSummary(user, reportsDisplay);

        // 4. Live Campus Leaderboard
        renderLeaderboardRows();
    }

    private void renderRecentReports(List<UserSubmission> submissions) {
        if (llRecentReportsContainer == null || !isAdded()) return;
        llRecentReportsContainer.removeAllViews();

        if (btnSeeAllReports != null) {
            btnSeeAllReports.setVisibility(submissions.isEmpty() ? View.GONE : View.VISIBLE);
        }

        if (submissions.isEmpty()) {
            TextView emptyTitle = new TextView(requireContext());
            emptyTitle.setText("No reports submitted yet");
            emptyTitle.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
            emptyTitle.setTextSize(14f);
            emptyTitle.setTypeface(null, Typeface.BOLD);
            llRecentReportsContainer.addView(emptyTitle);

            TextView emptySub = new TextView(requireContext());
            emptySub.setText("Tap Report in the dock to flag a UM restroom issue and earn +10 XP.");
            emptySub.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
            emptySub.setTextSize(12f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(4);
            emptySub.setLayoutParams(lp);
            llRecentReportsContainer.addView(emptySub);
            return;
        }

        int count = Math.min(2, submissions.size());
        for (int i = 0; i < count; i++) {
            addReportRow(llRecentReportsContainer, submissions.get(i), i < count - 1);
        }
    }

    private void addReportRow(LinearLayout parent, UserSubmission sub, boolean withDivider) {
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);

        LinearLayout rowWrapper = new LinearLayout(requireContext());
        rowWrapper.setOrientation(LinearLayout.VERTICAL);
        rowWrapper.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rowWrapper.setClickable(true);
        rowWrapper.setFocusable(true);
        rowWrapper.setOnClickListener(v -> ReportTrackerSheet.show(this, sub.getId()));

        RelativeLayout header = new RelativeLayout(requireContext());
        header.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvStatus = new TextView(requireContext());
        tvStatus.setId(View.generateViewId());
        tvStatus.setText(sub.getDisplayStatus() + " ›");
        tvStatus.setTextSize(11f);
        tvStatus.setTypeface(null, Typeface.BOLD);
        tvStatus.setTextColor(resolveStatusColor(sub.getStatus()));
        RelativeLayout.LayoutParams statusLp = new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.addRule(RelativeLayout.ALIGN_PARENT_END);
        statusLp.addRule(RelativeLayout.CENTER_VERTICAL);
        header.addView(tvStatus, statusLp);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(sub.getTitle());
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(14f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        RelativeLayout.LayoutParams titleLp = new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.addRule(RelativeLayout.ALIGN_PARENT_START);
        titleLp.addRule(RelativeLayout.START_OF, tvStatus.getId());
        titleLp.setMarginEnd(dp(10));
        header.addView(tvTitle, titleLp);

        rowWrapper.addView(header);

        StringBuilder meta = new StringBuilder(sub.getTimestamp());
        meta.append(" • +").append(sub.getXpEarned()).append(" XP");
        if (sub.getWaterSavedLiters() > 0) {
            meta.append(" • ").append(WaterSavingsCalculator.formatWaterSaved(sub.getWaterSavedLiters())).append(" est.");
        }

        TextView tvMeta = new TextView(requireContext());
        tvMeta.setText(meta.toString());
        tvMeta.setTextColor(textSecondary);
        tvMeta.setTextSize(12f);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = dp(2);
        rowWrapper.addView(tvMeta, metaLp);

        parent.addView(rowWrapper);

        if (withDivider) {
            View divider = new View(requireContext());
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            divLp.topMargin = dp(12);
            divLp.bottomMargin = dp(12);
            divider.setBackgroundColor(resolveThemeColor(com.google.android.material.R.attr.colorOutline));
            parent.addView(divider, divLp);
        }
    }

    private int resolveStatusColor(String status) {
        if ("RESOLVED".equalsIgnoreCase(status) || "VERIFIED_FIXED".equalsIgnoreCase(status)) {
            return ContextCompat.getColor(requireContext(), R.color.emerald_green);
        }
        if ("PENDING_VERIFICATION".equalsIgnoreCase(status)) {
            return resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        }
        if ("IN_REPAIR".equalsIgnoreCase(status) || "DISPATCHED".equalsIgnoreCase(status)) {
            return ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
        }
        return resolveThemeColor(android.R.attr.textColorSecondary);
    }

    private void renderMilestonesSummary(UserProfile user, int reportsCount) {
        int waterInt = (int) Math.round(user.getWaterSavedLiters());
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int amber = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
        int defaultStroke = ContextCompat.getColor(requireContext(), R.color.glass_card_stroke);
        int secondaryText = resolveThemeColor(android.R.attr.textColorSecondary);

        // Badge 1: First Drop (1 report)
        boolean firstEarned = reportsCount >= 1;
        if (cardMilestoneWater != null) {
            cardMilestoneWater.setAlpha(1f);
            cardMilestoneWater.setStrokeColor(firstEarned ? emerald : defaultStroke);
            cardMilestoneWater.setStrokeWidth(dp(firstEarned ? 2 : 1));
        }
        if (tvMilestoneWaterSub != null) {
            tvMilestoneWaterSub.setText(firstEarned ? "Earned ✓" : reportsCount + " / 1 report");
            tvMilestoneWaterSub.setTextColor(firstEarned ? emerald : secondaryText);
        }
        if (progressBadgeFirst != null) {
            progressBadgeFirst.setMax(1);
            progressBadgeFirst.setProgress(Math.min(1, reportsCount));
        }

        // Badge 2: Quick Reporter (5 reports)
        boolean reporterEarned = reportsCount >= 5;
        if (cardMilestoneReporter != null) {
            cardMilestoneReporter.setAlpha(1f);
            cardMilestoneReporter.setStrokeColor(reporterEarned ? primary : defaultStroke);
            cardMilestoneReporter.setStrokeWidth(dp(reporterEarned ? 2 : 1));
        }
        if (tvMilestoneReporterSub != null) {
            tvMilestoneReporterSub.setText(reporterEarned ? "Earned ✓" : reportsCount + " / 5 reports");
            tvMilestoneReporterSub.setTextColor(reporterEarned ? primary : secondaryText);
        }
        if (progressBadgeReporter != null) {
            progressBadgeReporter.setMax(5);
            progressBadgeReporter.setProgress(Math.min(5, reportsCount));
        }

        // Badge 3: Water Saver (500 L)
        boolean waterEarned = waterInt >= 500;
        if (cardMilestoneVerifier != null) {
            cardMilestoneVerifier.setAlpha(1f);
            cardMilestoneVerifier.setStrokeColor(waterEarned ? amber : defaultStroke);
            cardMilestoneVerifier.setStrokeWidth(dp(waterEarned ? 2 : 1));
        }
        if (tvMilestoneVerifierSub != null) {
            tvMilestoneVerifierSub.setText(waterEarned ? "Earned ✓" : WaterSavingsCalculator.formatWaterSaved(waterInt) + " / 500 L");
            tvMilestoneVerifierSub.setTextColor(waterEarned ? amber : secondaryText);
        }
        if (progressBadgeWater != null) {
            progressBadgeWater.setMax(500);
            progressBadgeWater.setProgress(Math.min(500, waterInt));
        }
    }

    private void openBadgeDetail(int badgeIndex) {
        if (!isAdded() || getActivity() == null) return;
        DataManager dm = DataManager.getInstance();
        UserProfile user = dm.getCurrentUser();
        if (user == null) return;

        int reports = Math.max(user.getReportsCount(), dm.getUserSubmissions().size());
        int waterInt = (int) Math.round(user.getWaterSavedLiters());

        String title, subtitle, reward, progressText;
        int iconRes, tintColor, bgColor, current, target, bonusXp;
        if (badgeIndex == 0) {
            title = "First Drop";
            subtitle = "Submit your very first UM restroom report to kick-start campus water conservation.";
            bonusXp = 25;
            reward = "+25 Bonus XP Badge";
            iconRes = R.drawable.ic_badge_water;
            tintColor = ContextCompat.getColor(requireContext(), R.color.emerald_green);
            bgColor = ContextCompat.getColor(requireContext(), R.color.pill_emerald_bg);
            current = reports;
            target = 1;
            progressText = reports + " / 1 report";
        } else if (badgeIndex == 1) {
            title = "Quick Reporter";
            subtitle = "Flag 5 UM restroom issues so JPPHB contractors can resolve leaks before water is wasted.";
            bonusXp = 50;
            reward = "+50 Bonus XP Badge";
            iconRes = R.drawable.ic_badge_bolt;
            tintColor = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
            bgColor = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);
            current = reports;
            target = 5;
            progressText = reports + " / 5 reports";
        } else {
            title = "Water Saver";
            subtitle = "Help prevent 500 L+ of clean water loss across Universiti Malaya hostels and faculties.";
            bonusXp = 100;
            reward = "+100 Bonus XP Badge";
            iconRes = R.drawable.ic_badge_verified;
            tintColor = ContextCompat.getColor(requireContext(), R.color.pill_amber_text);
            bgColor = ContextCompat.getColor(requireContext(), R.color.pill_amber_bg);
            current = waterInt;
            target = 500;
            progressText = WaterSavingsCalculator.formatWaterSaved(waterInt) + " / 500 L";
        }

        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;
        final String tag = "jiesync_badge_detail";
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
        sheetParams.setMargins(dp(12), dp(24), dp(12), dp(22));
        sheet.setLayoutParams(sheetParams);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setGravity(Gravity.CENTER_HORIZONTAL);
        sheet.setBackgroundResource(R.drawable.bg_bottom_sheet);
        sheet.setPadding(dp(24), dp(14), dp(24), dp(22));
        sheet.setClickable(true);
        sheet.setTranslationY(dp(300));
        sheet.setAlpha(0f);

        Runnable dismiss = () -> {
            scrim.animate().alpha(0f).setDuration(180).start();
            sheet.animate().translationY(dp(280)).alpha(0f).setDuration(200)
                    .setInterpolator(new AccelerateInterpolator(1.6f))
                    .withEndAction(() -> contentRoot.removeView(overlay))
                    .start();
        };

        View handle = new View(requireContext());
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        handleLp.bottomMargin = dp(18);
        handle.setLayoutParams(handleLp);
        handle.setBackgroundColor(resolveThemeColor(android.R.attr.textColorSecondary));
        handle.setAlpha(0.35f);
        sheet.addView(handle);

        MaterialCardView medal = new MaterialCardView(requireContext());
        medal.setLayoutParams(new LinearLayout.LayoutParams(dp(76), dp(76)));
        medal.setCardBackgroundColor(bgColor);
        medal.setRadius(dp(38));
        medal.setCardElevation(dp(4));
        medal.setStrokeColor(tintColor);
        medal.setStrokeWidth(dp(2));
        android.widget.ImageView iv = new android.widget.ImageView(requireContext());
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER);
        iv.setLayoutParams(ivLp);
        iv.setImageResource(iconRes);
        iv.setImageTintList(ColorStateList.valueOf(tintColor));
        medal.addView(iv);
        sheet.addView(medal);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(title);
        tvTitle.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
        tvTitle.setTextSize(20f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setPadding(0, dp(14), 0, dp(4));
        sheet.addView(tvTitle);

        TextView tvReward = new TextView(requireContext());
        boolean earned = current >= target;
        tvReward.setText(earned ? "Unlocked • " + reward + " Awarded ✓" : reward + " • One-time unlock bonus");
        tvReward.setTextColor(tintColor);
        tvReward.setTextSize(12.5f);
        tvReward.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvReward);

        TextView tvDesc = new TextView(requireContext());
        tvDesc.setText(subtitle + "\n\nUnlocking this badge awards +" + bonusXp + " bonus XP once to your account.");
        tvDesc.setGravity(Gravity.CENTER);
        tvDesc.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
        tvDesc.setTextSize(13f);
        tvDesc.setPadding(dp(8), dp(10), dp(8), dp(14));
        sheet.addView(tvDesc);

        ProgressBar bar = new ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        bar.setLayoutParams(barLp);
        bar.setMax(target);
        bar.setProgress(Math.min(current, target));
        bar.setProgressDrawable(ContextCompat.getDrawable(requireContext(), R.drawable.bg_ios_progress));
        sheet.addView(bar);

        TextView tvProg = new TextView(requireContext());
        tvProg.setText(earned ? "Badge Completed ✓" : "Progress: " + progressText);
        tvProg.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
        tvProg.setTextSize(12f);
        tvProg.setTypeface(null, Typeface.BOLD);
        tvProg.setPadding(0, dp(6), 0, dp(16));
        sheet.addView(tvProg);

        MaterialButton btnAction = new MaterialButton(requireContext());
        btnAction.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        btnAction.setText(earned ? "Awesome!" : "Report an Issue to Earn");
        btnAction.setAllCaps(false);
        btnAction.setTextColor(Color.WHITE);
        btnAction.setTextSize(14.5f);
        btnAction.setTypeface(null, Typeface.BOLD);
        btnAction.setBackgroundTintList(ColorStateList.valueOf(BrandColors.successFill(requireContext())));
        btnAction.setCornerRadius(dp(15));
        btnAction.setOnClickListener(v -> {
            dismiss.run();
            if (!earned && getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).loadFragment(new ReportIncidentScreen());
            }
        });
        sheet.addView(btnAction);

        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);

        scrim.animate().alpha(1f).setDuration(200).start();
        sheet.animate().translationY(0f).alpha(1f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
    }

    private void bindAllReportsSheet(View sheet) {
        List<UserSubmission> submissions = DataManager.getInstance().getUserSubmissions();
        TextView tvCount = sheet.findViewById(R.id.tv_all_reports_count);
        LinearLayout llList = sheet.findViewById(R.id.ll_all_reports_list);
        if (tvCount != null) {
            tvCount.setText(submissions.size() + " Total");
        }
        if (llList != null) {
            llList.removeAllViews();
            if (submissions.isEmpty()) {
                TextView empty = new TextView(requireContext());
                empty.setText("No reports submitted yet.");
                empty.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
                empty.setTextSize(13f);
                llList.addView(empty);
            } else {
                for (int i = 0; i < submissions.size(); i++) {
                    addReportRow(llList, submissions.get(i), i < submissions.size() - 1);
                }
            }
        }
    }

    private void bindAllMilestonesSheet(View sheet) {
        DataManager dm = DataManager.getInstance();
        UserProfile user = dm.getCurrentUser();
        if (user == null) return;

        int reports = Math.max(user.getReportsCount(), dm.getUserSubmissions().size());
        int verifs = user.getVerificationsCount();
        int xp = user.getTotalXp();
        int waterInt = (int) Math.round(user.getWaterSavedLiters());

        Object[][] milestones = new Object[][]{
                {"First Drop", "Submit your first UM restroom report", reports, 1, reports + " / 1 report"},
                {"Quick Reporter", "Submit 5+ AI-triaged restroom reports", reports, 5, reports + " / 5 reports"},
                {"Water Saver", "Save 500 L+ of clean campus water", waterInt, 500, WaterSavingsCalculator.formatWaterSaved(waterInt) + " / 500 L"},
                {"Fix Verifier", "Confirm 5+ completed JPPHB repairs", verifs, 5, verifs + " / 5 verified"},
                {"Eco Champion Tier", "Reach 500 XP in community impact", xp, 500, xp + " / 500 XP"},
                {"Campus Water Hero", "Prevent 2,500 L of campus water waste", waterInt, 2500, WaterSavingsCalculator.formatWaterSaved(waterInt) + " / 2.5 kL"}
        };

        int unlocked = 0;
        for (Object[] m : milestones) {
            if ((int) m[2] >= (int) m[3]) unlocked++;
        }

        TextView tvUnlocked = sheet.findViewById(R.id.tv_milestones_unlocked_count);
        if (tvUnlocked != null) {
            tvUnlocked.setText(unlocked + " of " + milestones.length + " Unlocked");
        }

        LinearLayout body = sheet.findViewById(R.id.ll_milestones_sheet_body);
        if (body == null) return;
        body.removeAllViews();

        int primary = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(requireContext(), R.color.emerald_green);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int textSecondary = resolveThemeColor(android.R.attr.textColorSecondary);

        for (int i = 0; i < milestones.length; i++) {
            String title = (String) milestones[i][0];
            String desc = (String) milestones[i][1];
            int current = (int) milestones[i][2];
            int target = (int) milestones[i][3];
            String progressText = (String) milestones[i][4];
            boolean done = current >= target;

            MaterialCardView card = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(10);
            card.setLayoutParams(cardLp);
            card.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.glass_track_fill));
            card.setRadius(dp(16));
            card.setCardElevation(0f);
            card.setStrokeWidth(0);

            LinearLayout inner = new LinearLayout(requireContext());
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setPadding(dp(14), dp(12), dp(14), dp(12));

            LinearLayout top = new LinearLayout(requireContext());
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView tvTitle = new TextView(requireContext());
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            titleLp.setMarginEnd(dp(8));
            tvTitle.setLayoutParams(titleLp);
            tvTitle.setText(title);
            tvTitle.setTextColor(textPrimary);
            tvTitle.setTextSize(14f);
            tvTitle.setTypeface(null, Typeface.BOLD);
            top.addView(tvTitle);

            TextView tvBadge = new TextView(requireContext());
            tvBadge.setText(done ? "Earned ✓" : progressText);
            tvBadge.setTextColor(done ? emerald : primary);
            tvBadge.setTextSize(11f);
            tvBadge.setTypeface(null, Typeface.BOLD);
            top.addView(tvBadge);
            inner.addView(top);

            TextView tvDesc = new TextView(requireContext());
            tvDesc.setText(desc);
            tvDesc.setTextColor(textSecondary);
            tvDesc.setTextSize(11.5f);
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            descLp.topMargin = dp(2);
            inner.addView(tvDesc, descLp);

            ProgressBar bar = new ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(7));
            barLp.topMargin = dp(8);
            bar.setLayoutParams(barLp);
            bar.setMax(target);
            bar.setProgress(Math.min(current, target));
            bar.setProgressDrawable(ContextCompat.getDrawable(requireContext(), R.drawable.bg_ios_progress));
            inner.addView(bar);

            card.addView(inner);
            body.addView(card);
        }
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
            btn.setBackgroundTintList(ColorStateList.valueOf(selected ? BrandColors.primaryFill(requireContext()) : glassFill));
            btn.setTextColor(selected ? onPrimary : textPrimary);
            btn.setStrokeColor(ColorStateList.valueOf(selected ? primary : glassStroke));
            btn.setStrokeWidth(selected ? 0 : 2);
            btn.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }

        if (activeBtn == null) return;
        int id = activeBtn.getId();
        if (id == R.id.btn_filter_hostels) {
            activeScope = "HOSTEL";
        } else if (id == R.id.btn_filter_faculties) {
            activeScope = "FACULTY";
        } else {
            activeScope = "OVERALL";
        }
        isLeaderboardExpanded = false;
        renderLeaderboardRows();
    }

    private void renderLeaderboardRows() {
        if (llLeaderboardRows == null || !isAdded()) return;
        llLeaderboardRows.removeAllViews();

        List<LeaderboardEntry> entries = DataManager.getInstance().getLeaderboard(activeScope);
        if (entries.isEmpty()) {
            TextView empty = new TextView(requireContext());
            if ("HOSTEL".equals(activeScope)) {
                empty.setText("No residential college entries yet. Off-Campus residents are ranked under Overall & Faculties.");
            } else {
                empty.setText("No rankings yet. Submit a report to appear on the UM leaderboard!");
            }
            empty.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
            empty.setTextSize(13f);
            empty.setPadding(dp(12), dp(14), dp(12), dp(14));
            llLeaderboardRows.addView(empty);

            if (btnToggleLeaderboard != null) btnToggleLeaderboard.setVisibility(View.GONE);
            if (dividerLeaderboardToggle != null) dividerLeaderboardToggle.setVisibility(View.GONE);
            return;
        }

        int limit = isLeaderboardExpanded ? entries.size() : Math.min(3, entries.size());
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
            LeaderboardEntry entry = entries.get(i);
            View rowView = inflater.inflate(R.layout.item_leaderboard_row, llLeaderboardRows, false);
            MaterialCardView rowCard = rowView.findViewById(R.id.row_root);
            MaterialCardView badgeCard = rowView.findViewById(R.id.badge_rank_bg);
            TextView tvBadge = rowView.findViewById(R.id.tv_rank_num);
            TextView tvName = rowView.findViewById(R.id.tv_row_name);
            TextView tvSub = rowView.findViewById(R.id.tv_row_sub);
            TextView tvXp = rowView.findViewById(R.id.tv_row_xp);

            int rankNum = entry.getRank();
            boolean isGroupScope = "HOSTEL".equals(activeScope) || "FACULTY".equals(activeScope);
            tvBadge.setText(String.valueOf(rankNum));
            tvName.setText(entry.getName());
            tvSub.setText(isGroupScope
                    ? "Avg XP / active resident • " + entry.getSubtitle()
                    : entry.getSubtitle());
            tvXp.setText(isGroupScope
                    ? entry.getXp() + " avg XP"
                    : entry.getXp() + " XP");

            if (entry.isCurrentUser()) {
                rowCard.setCardBackgroundColor(highlightBg);
                badgeCard.setCardBackgroundColor(BrandColors.primaryFill(requireContext()));
                tvBadge.setTextColor(white);
                tvName.setTextColor(primary);
                tvXp.setTextColor(primary);
            } else if (rankNum == 1) {
                rowCard.setCardBackgroundColor(Color.TRANSPARENT);
                badgeCard.setCardBackgroundColor(goldBg);
                tvBadge.setTextColor(goldText);
                tvName.setTextColor(textPrimary);
                tvXp.setTextColor(textPrimary);
            } else {
                rowCard.setCardBackgroundColor(Color.TRANSPARENT);
                badgeCard.setCardBackgroundColor(neutralBg);
                tvBadge.setTextColor(textSecondary);
                tvName.setTextColor(textPrimary);
                tvXp.setTextColor(textSecondary);
            }

            llLeaderboardRows.addView(rowView);
        }

        boolean showToggle = entries.size() > 3;
        if (dividerLeaderboardToggle != null) {
            dividerLeaderboardToggle.setVisibility(showToggle ? View.VISIBLE : View.GONE);
        }
        if (btnToggleLeaderboard != null) {
            btnToggleLeaderboard.setVisibility(showToggle ? View.VISIBLE : View.GONE);
            btnToggleLeaderboard.setText(isLeaderboardExpanded
                    ? "Show Top 3 Only"
                    : "Show All Rankings (" + entries.size() + ")");
        }
    }

    private interface SheetBinder {
        void bind(View sheet);
    }

    private void showOverlaySheet(int layoutRes, int closeBtnId, String tag, @Nullable SheetBinder binder) {
        if (!isAdded() || getActivity() == null) return;

        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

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

        View sheet = LayoutInflater.from(requireContext()).inflate(layoutRes, overlay, false);
        if (binder != null) {
            binder.bind(sheet);
        }
        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sheetParams.setMargins(dp(12), dp(24), dp(12), dp(22));
        sheet.setLayoutParams(sheetParams);
        sheet.setClickable(true);
        sheet.setTranslationY(dp(360));
        sheet.setAlpha(0f);
        overlay.addView(sheet);

        Runnable dismiss = () -> {
            scrim.animate().alpha(0f).setDuration(180).start();
            sheet.animate()
                    .translationY(dp(320))
                    .alpha(0f)
                    .setDuration(200)
                    .setInterpolator(new AccelerateInterpolator(1.6f))
                    .withEndAction(() -> contentRoot.removeView(overlay))
                    .start();
        };

        scrim.setOnClickListener(v -> dismiss.run());
        View btnClose = sheet.findViewById(closeBtnId);
        if (btnClose != null) {
            UiMotion.attachSpringPress(btnClose);
            btnClose.setOnClickListener(v -> dismiss.run());
        }

        contentRoot.addView(overlay);
        scrim.animate().alpha(1f).setDuration(200).start();
        sheet.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(280)
                .setInterpolator(new DecelerateInterpolator(2.2f))
                .start();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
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
