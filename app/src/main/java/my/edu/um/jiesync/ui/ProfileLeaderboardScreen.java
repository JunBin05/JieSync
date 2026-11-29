package my.edu.um.jiesync.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import com.google.android.material.card.MaterialCardView;
import java.util.List;
import java.util.Locale;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.model.LeaderboardEntry;
import my.edu.um.jiesync.model.UserProfile;
import my.edu.um.jiesync.model.UserSubmission;

public class ProfileLeaderboardScreen extends Fragment implements DataManager.OnDataChangeListener {

    private String activeLeaderboardFilter = "OVERALL";

    private TextView tvProfileName;
    private TextView tvProfileMeta;
    private TextView tvUserRank;
    private TextView tvTotalXp;

    private View btnFilterOverall;
    private TextView btnFilterHostels;
    private TextView btnFilterFaculties;

    private LinearLayout llLeaderboardContainer;
    private LinearLayout llSubmissionHistoryContainer;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_profile, container, false);

        // Bind Views
        TextView btnBack = view.findViewById(R.id.btn_back);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> getParentFragmentManager().popBackStack());
        }

        tvProfileName = view.findViewById(R.id.tv_profile_name);
        tvProfileMeta = view.findViewById(R.id.tv_profile_meta);
        tvUserRank = view.findViewById(R.id.tv_user_rank);
        tvTotalXp = view.findViewById(R.id.tv_total_xp);

        btnFilterOverall = view.findViewById(R.id.btn_filter_overall);
        btnFilterHostels = view.findViewById(R.id.btn_filter_hostels);
        btnFilterFaculties = view.findViewById(R.id.btn_filter_faculties);

        llLeaderboardContainer = view.findViewById(R.id.ll_leaderboard_container);
        llSubmissionHistoryContainer = view.findViewById(R.id.ll_submission_history_container);

        // Setup Leaderboard Filter Listeners
        setupLeaderboardFilterListeners();

        // Register Data Listener
        DataManager.getInstance().addListener(this);

        // Initial Data Render
        renderUserProfile();
        renderLeaderboard();
        renderSubmissionHistory();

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
            renderUserProfile();
            renderLeaderboard();
            renderSubmissionHistory();
        }
    }

    private void renderUserProfile() {
        UserProfile user = DataManager.getInstance().getCurrentUser();
        if (user == null || !isAdded()) return;

        if (tvProfileName != null) {
            tvProfileName.setText(user.getName());
        }
        if (tvProfileMeta != null) {
            tvProfileMeta.setText(String.format(
                    Locale.US,
                    "Student • %s • %s",
                    user.getCollege(),
                    user.getFaculty()
            ));
        }
        if (tvUserRank != null) {
            tvUserRank.setText(String.format("Overall Rank: %s", user.getRankTitle()));
        }
        if (tvTotalXp != null) {
            tvTotalXp.setText(String.format(Locale.US, "%d XP", user.getTotalXp()));
        }
    }

    private void setupLeaderboardFilterListeners() {
        if (btnFilterOverall != null) {
            btnFilterOverall.setOnClickListener(v -> {
                activeLeaderboardFilter = "OVERALL";
                updateFilterButtonsUI();
                renderLeaderboard();
            });
        }
        if (btnFilterHostels != null) {
            btnFilterHostels.setOnClickListener(v -> {
                activeLeaderboardFilter = "HOSTELS";
                updateFilterButtonsUI();
                renderLeaderboard();
            });
        }
        if (btnFilterFaculties != null) {
            btnFilterFaculties.setOnClickListener(v -> {
                activeLeaderboardFilter = "FACULTIES";
                updateFilterButtonsUI();
                renderLeaderboard();
            });
        }
        updateFilterButtonsUI();
    }

    private void updateFilterButtonsUI() {
        if (!isAdded()) return;

        int slateGray = ContextCompat.getColor(requireContext(), R.color.slate_gray);
        int cobaltBlue = ContextCompat.getColor(requireContext(), R.color.cobalt_blue);
        int pureWhite = ContextCompat.getColor(requireContext(), R.color.pure_white);

        // Overall
        if (btnFilterOverall != null) {
            if (activeLeaderboardFilter.equalsIgnoreCase("OVERALL")) {
                btnFilterOverall.setBackgroundTintList(ColorStateList.valueOf(cobaltBlue));
                if (btnFilterOverall instanceof TextView) {
                    ((TextView) btnFilterOverall).setTextColor(pureWhite);
                }
            } else {
                btnFilterOverall.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
                if (btnFilterOverall instanceof TextView) {
                    ((TextView) btnFilterOverall).setTextColor(slateGray);
                }
            }
        }

        // Hostels
        if (btnFilterHostels != null) {
            if (activeLeaderboardFilter.equalsIgnoreCase("HOSTELS")) {
                btnFilterHostels.setBackgroundTintList(ColorStateList.valueOf(cobaltBlue));
                btnFilterHostels.setTextColor(pureWhite);
            } else {
                btnFilterHostels.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
                btnFilterHostels.setTextColor(slateGray);
            }
        }

        // Faculties
        if (btnFilterFaculties != null) {
            if (activeLeaderboardFilter.equalsIgnoreCase("FACULTIES")) {
                btnFilterFaculties.setBackgroundTintList(ColorStateList.valueOf(cobaltBlue));
                btnFilterFaculties.setTextColor(pureWhite);
            } else {
                btnFilterFaculties.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
                btnFilterFaculties.setTextColor(slateGray);
            }
        }
    }

    private void renderLeaderboard() {
        if (llLeaderboardContainer == null || !isAdded()) return;

        llLeaderboardContainer.removeAllViews();
        List<LeaderboardEntry> entries = DataManager.getInstance().getLeaderboardEntries(activeLeaderboardFilter);

        for (LeaderboardEntry entry : entries) {
            View rowView = createLeaderboardRowView(entry);
            llLeaderboardContainer.addView(rowView);
        }
    }

    private View createLeaderboardRowView(LeaderboardEntry entry) {
        if (entry.isCurrentUser()) {
            MaterialCardView card = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    120
            );
            params.setMargins(0, 8, 0, 8);
            card.setLayoutParams(params);
            card.setRadius(24);
            card.setCardElevation(0);
            card.setCardBackgroundColor(Color.parseColor("#E6F0FD"));
            card.setStrokeWidth(0);

            LinearLayout inner = new LinearLayout(requireContext());
            inner.setOrientation(LinearLayout.HORIZONTAL);
            inner.setGravity(android.view.Gravity.CENTER_VERTICAL);
            inner.setPadding(32, 0, 32, 0);

            TextView tvRank = new TextView(requireContext());
            tvRank.setLayoutParams(new LinearLayout.LayoutParams(70, ViewGroup.LayoutParams.WRAP_CONTENT));
            tvRank.setText(String.valueOf(entry.getRank()));
            tvRank.setTextColor(ContextCompat.getColor(requireContext(), R.color.cobalt_blue));
            tvRank.setTextSize(14);
            tvRank.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView tvName = new TextView(requireContext());
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
            tvName.setLayoutParams(nameParams);
            tvName.setText(entry.getName());
            tvName.setTextColor(ContextCompat.getColor(requireContext(), R.color.cobalt_blue));
            tvName.setTextSize(13);
            tvName.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView tvXp = new TextView(requireContext());
            tvXp.setText(String.format(Locale.US, "%d XP", entry.getXp()));
            tvXp.setTextColor(ContextCompat.getColor(requireContext(), R.color.cobalt_blue));
            tvXp.setTextSize(13);
            tvXp.setTypeface(null, android.graphics.Typeface.BOLD);

            inner.addView(tvRank);
            inner.addView(tvName);
            inner.addView(tvXp);
            card.addView(inner);
            return card;
        } else {
            LinearLayout row = new LinearLayout(requireContext());
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    110
            ));
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(32, 0, 32, 0);

            TextView tvRank = new TextView(requireContext());
            tvRank.setLayoutParams(new LinearLayout.LayoutParams(70, ViewGroup.LayoutParams.WRAP_CONTENT));
            tvRank.setText(String.valueOf(entry.getRank()));
            tvRank.setTextColor(ContextCompat.getColor(requireContext(), R.color.dark_slate));
            tvRank.setTextSize(14);
            tvRank.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView tvName = new TextView(requireContext());
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
            tvName.setLayoutParams(nameParams);
            tvName.setText(String.format("%s (%s)", entry.getName(), entry.getCollegeOrFaculty()));
            tvName.setTextColor(ContextCompat.getColor(requireContext(), R.color.dark_slate));
            tvName.setTextSize(13);
            tvName.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView tvXp = new TextView(requireContext());
            tvXp.setText(String.format(Locale.US, "%d XP", entry.getXp()));
            tvXp.setTextColor(ContextCompat.getColor(requireContext(), R.color.dark_slate));
            tvXp.setTextSize(13);
            tvXp.setTypeface(null, android.graphics.Typeface.BOLD);

            row.addView(tvRank);
            row.addView(tvName);
            row.addView(tvXp);
            return row;
        }
    }

    private void renderSubmissionHistory() {
        if (llSubmissionHistoryContainer == null || !isAdded()) return;

        llSubmissionHistoryContainer.removeAllViews();
        List<UserSubmission> submissions = DataManager.getInstance().getUserSubmissions();

        for (UserSubmission sub : submissions) {
            MaterialCardView card = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            params.setMargins(0, 0, 0, 16);
            card.setLayoutParams(params);
            card.setRadius(24);
            card.setCardElevation(0);
            card.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.pure_white));
            card.setStrokeColor(Color.parseColor("#E2E8F0"));
            card.setStrokeWidth(2);

            LinearLayout inner = new LinearLayout(requireContext());
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setPadding(28, 24, 28, 24);

            TextView tvTitle = new TextView(requireContext());
            tvTitle.setText(sub.getTitle());
            tvTitle.setTextColor(ContextCompat.getColor(requireContext(), R.color.dark_slate));
            tvTitle.setTextSize(13);
            tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView tvLocTime = new TextView(requireContext());
            tvLocTime.setPadding(0, 4, 0, 0);
            tvLocTime.setText(String.format("%s • %s", sub.getLocation(), sub.getTimestamp()));
            tvLocTime.setTextColor(ContextCompat.getColor(requireContext(), R.color.slate_gray));
            tvLocTime.setTextSize(11);

            TextView tvXpBadge = new TextView(requireContext());
            tvXpBadge.setPadding(0, 6, 0, 0);
            tvXpBadge.setText(String.format(Locale.US, "+%d XP Awarded • Status: %s", sub.getXpEarned(), sub.getStatus()));
            tvXpBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.emerald_green));
            tvXpBadge.setTextSize(11);
            tvXpBadge.setTypeface(null, android.graphics.Typeface.BOLD);

            inner.addView(tvTitle);
            inner.addView(tvLocTime);
            inner.addView(tvXpBadge);
            card.addView(inner);

            llSubmissionHistoryContainer.addView(card);
        }
    }
}
