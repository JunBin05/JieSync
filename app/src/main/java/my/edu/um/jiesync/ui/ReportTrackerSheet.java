package my.edu.um.jiesync.ui;

import my.edu.um.jiesync.util.BrandColors;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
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

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketStatus;

/**
 * Reusable Apple Liquid Glass sheet showing a resident's submitted reports with a live
 * 4-stage repair progress tracker (Reported -> Dispatched -> In Repair -> Verify / Resolved).
 * Accessible directly from the Home (Heatmap) screen and by tapping any report in Profile.
 */
public final class ReportTrackerSheet {

    public static final String OVERLAY_TAG = "jiesync_my_reports_sheet";

    private ReportTrackerSheet() {}

    public static void show(@NonNull Fragment host, @Nullable String focusTicketId) {
        if (!host.isAdded() || host.getActivity() == null) return;
        Activity activity = host.getActivity();
        Context ctx = host.requireContext();
        ViewGroup contentRoot = activity.findViewById(android.R.id.content);
        if (contentRoot == null) return;

        View existing = contentRoot.findViewWithTag(OVERLAY_TAG);
        if (existing != null) contentRoot.removeView(existing);

        List<Ticket> allMine = DataManager.getInstance().getCurrentUserTickets();
        List<Ticket> activeList = new ArrayList<>();
        List<Ticket> resolvedList = new ArrayList<>();
        boolean focusIsResolved = false;
        for (Ticket t : allMine) {
            if (t.getStatus() == TicketStatus.RESOLVED) {
                resolvedList.add(t);
                if (t.getId().equals(focusTicketId)) focusIsResolved = true;
            } else {
                activeList.add(t);
            }
        }

        final boolean[] showCompleted = {focusIsResolved || (activeList.isEmpty() && !resolvedList.isEmpty())};

        FrameLayout overlay = new FrameLayout(ctx);
        overlay.setTag(OVERLAY_TAG);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(dp(ctx, 28));

        View scrim = new View(ctx);
        scrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.setBackgroundColor(Color.parseColor("#8A06090F"));
        scrim.setAlpha(0f);
        overlay.addView(scrim);

        LinearLayout sheet = new LinearLayout(ctx);
        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sheetParams.setMargins(dp(ctx, 12), dp(ctx, 36), dp(ctx, 12), dp(ctx, 22));
        sheet.setLayoutParams(sheetParams);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.bg_bottom_sheet);
        sheet.setPadding(dp(ctx, 20), dp(ctx, 12), dp(ctx, 20), dp(ctx, 18));
        sheet.setClickable(true);
        sheet.setTranslationY(dp(ctx, 340));
        sheet.setAlpha(0f);

        Runnable dismiss = () -> {
            scrim.animate().alpha(0f).setDuration(180).start();
            sheet.animate().translationY(dp(ctx, 300)).alpha(0f).setDuration(200)
                    .setInterpolator(new AccelerateInterpolator(1.6f))
                    .withEndAction(() -> contentRoot.removeView(overlay))
                    .start();
        };

        View handle = new View(ctx);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(ctx, 12);
        handle.setLayoutParams(handleLp);
        handle.setBackgroundColor(resolveAttr(ctx, android.R.attr.textColorSecondary));
        handle.setAlpha(0.35f);
        sheet.addView(handle);

        int textPrimary = resolveAttr(ctx, android.R.attr.textColorPrimary);
        int textSecondary = resolveAttr(ctx, android.R.attr.textColorSecondary);
        int primary = resolveAttr(ctx, androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(ctx, R.color.emerald_green);
        int surfaceColor = resolveAttr(ctx, com.google.android.material.R.attr.colorSurface);
        int trackFill = ContextCompat.getColor(ctx, R.color.glass_track_fill);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("My Report Progress");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(ctx);
        tvSub.setText("Live updates as JPPHB dispatches, repairs & completes your reports");
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12f);
        tvSub.setPadding(0, dp(ctx, 2), 0, dp(ctx, 12));
        sheet.addView(tvSub);

        // 2-Tab Switcher: Active (X) | Completed (Y)
        MaterialCardView switcher = new MaterialCardView(ctx);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.bottomMargin = dp(ctx, 12);
        switcher.setLayoutParams(swLp);
        switcher.setCardBackgroundColor(trackFill);
        switcher.setRadius(dp(ctx, 12));
        switcher.setCardElevation(0f);
        switcher.setStrokeWidth(0);

        LinearLayout swRow = new LinearLayout(ctx);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setPadding(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3));

        MaterialButton tabActive = createTabBtn(ctx, "In Progress (" + activeList.size() + ")");
        MaterialButton tabDone = createTabBtn(ctx, "Resolved (" + resolvedList.size() + ")");
        swRow.addView(tabActive, new LinearLayout.LayoutParams(0, dp(ctx, 36), 1f));
        swRow.addView(tabDone, new LinearLayout.LayoutParams(0, dp(ctx, 36), 1f));
        switcher.addView(swRow);
        sheet.addView(switcher);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout listBox = new LinearLayout(ctx);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);

        Runnable renderList = () -> {
            boolean doneTab = showCompleted[0];
            tabActive.setBackgroundTintList(ColorStateList.valueOf(!doneTab ? surfaceColor : Color.TRANSPARENT));
            tabActive.setTextColor(!doneTab ? textPrimary : textSecondary);
            tabActive.setTypeface(null, !doneTab ? Typeface.BOLD : Typeface.NORMAL);
            tabDone.setBackgroundTintList(ColorStateList.valueOf(doneTab ? surfaceColor : Color.TRANSPARENT));
            tabDone.setTextColor(doneTab ? textPrimary : textSecondary);
            tabDone.setTypeface(null, doneTab ? Typeface.BOLD : Typeface.NORMAL);

            listBox.removeAllViews();
            List<Ticket> target = doneTab ? resolvedList : activeList;
            if (target.isEmpty()) {
                TextView empty = new TextView(ctx);
                empty.setText(doneTab
                        ? "No resolved reports yet."
                        : "You have no pending reports right now.");
                empty.setTextColor(textSecondary);
                empty.setTextSize(13f);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(dp(ctx, 16), dp(ctx, 22), dp(ctx, 16), dp(ctx, 22));
                listBox.addView(empty);
                return;
            }

            for (Ticket t : target) {
                listBox.addView(buildTicketProgressCard(ctx, activity, t, t.getId().equals(focusTicketId), dismiss));
            }
        };

        tabActive.setOnClickListener(v -> {
            showCompleted[0] = false;
            renderList.run();
        });
        tabDone.setOnClickListener(v -> {
            showCompleted[0] = true;
            renderList.run();
        });
        renderList.run();

        int maxH = Math.min(dp(ctx, 400), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.52f));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(activeList.size(), resolvedList.size()) > 1 ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT));

        MaterialButton btnClose = new MaterialButton(ctx);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44));
        cLp.topMargin = dp(ctx, 10);
        btnClose.setLayoutParams(cLp);
        btnClose.setText("Close");
        btnClose.setAllCaps(false);
        btnClose.setTextColor(textPrimary);
        btnClose.setBackgroundTintList(ColorStateList.valueOf(resolveAttr(ctx, com.google.android.material.R.attr.colorSurfaceVariant)));
        btnClose.setCornerRadius(dp(ctx, 14));
        btnClose.setOnClickListener(v -> dismiss.run());
        sheet.addView(btnClose);

        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);

        scrim.animate().alpha(1f).setDuration(200).start();
        sheet.animate().translationY(0f).alpha(1f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
    }

    private static View buildTicketProgressCard(Context ctx, Activity activity, Ticket t,
                                                boolean highlighted, Runnable dismissSheet) {
        int textPrimary = resolveAttr(ctx, android.R.attr.textColorPrimary);
        int textSecondary = resolveAttr(ctx, android.R.attr.textColorSecondary);
        int primary = resolveAttr(ctx, androidx.appcompat.R.attr.colorPrimary);
        int emerald = ContextCompat.getColor(ctx, R.color.emerald_green);
        int amberText = ContextCompat.getColor(ctx, R.color.pill_amber_text);
        int trackFill = ContextCompat.getColor(ctx, R.color.glass_track_fill);

        MaterialCardView card = new MaterialCardView(ctx);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = dp(ctx, 10);
        card.setLayoutParams(cardLp);
        card.setCardBackgroundColor(trackFill);
        card.setRadius(dp(ctx, 16));
        card.setCardElevation(0f);
        card.setStrokeColor(highlighted ? primary : Color.TRANSPARENT);
        card.setStrokeWidth(highlighted ? dp(ctx, 1) : 0);

        LinearLayout inner = new LinearLayout(ctx);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));

        // Top Row: Code + Live Status Pill
        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvCode = new TextView(ctx);
        tvCode.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvCode.setText("#" + t.getDisplayCode() + " • " + relativeTime(t.getCreatedAt()));
        tvCode.setTextColor(textSecondary);
        tvCode.setTextSize(11.5f);
        tvCode.setTypeface(null, Typeface.BOLD);
        topRow.addView(tvCode);

        TextView tvPill = new TextView(ctx);
        tvPill.setText(t.getStatus().getLabel());
        tvPill.setTextSize(11f);
        tvPill.setTypeface(null, Typeface.BOLD);
        tvPill.setPadding(dp(ctx, 9), dp(ctx, 3), dp(ctx, 9), dp(ctx, 3));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(ctx, 10));
        if (t.getStatus() == TicketStatus.RESOLVED) {
            pillBg.setColor(ContextCompat.getColor(ctx, R.color.pill_emerald_bg));
            tvPill.setTextColor(emerald);
        } else if (t.getStatus() == TicketStatus.PENDING_VERIFICATION) {
            pillBg.setColor(ContextCompat.getColor(ctx, R.color.pill_blue_bg));
            tvPill.setTextColor(primary);
        } else if (t.getStatus() == TicketStatus.IN_REPAIR || t.getStatus() == TicketStatus.DISPATCHED) {
            pillBg.setColor(ContextCompat.getColor(ctx, R.color.pill_amber_bg));
            tvPill.setTextColor(amberText);
        } else {
            pillBg.setColor(ContextCompat.getColor(ctx, R.color.pill_red_bg));
            tvPill.setTextColor(ContextCompat.getColor(ctx, R.color.pill_red_text));
        }
        tvPill.setBackground(pillBg);
        topRow.addView(tvPill);
        inner.addView(topRow);

        TextView tvLoc = new TextView(ctx);
        tvLoc.setText(t.getFullLocation());
        tvLoc.setTextColor(textPrimary);
        tvLoc.setTextSize(14f);
        tvLoc.setTypeface(null, Typeface.BOLD);
        tvLoc.setPadding(0, dp(ctx, 5), 0, 0);
        inner.addView(tvLoc);

        TextView tvIssue = new TextView(ctx);
        tvIssue.setText(t.getIssueLabel() + " • Severity: " + t.getSeverity().getLabel());
        tvIssue.setTextColor(textSecondary);
        tvIssue.setTextSize(12f);
        tvIssue.setPadding(0, dp(ctx, 2), 0, dp(ctx, 10));
        inner.addView(tvIssue);

        // 4-Stage Visual Progress Bar
        int stage = stageIndex(t.getStatus()); // 1..4 (5 if RESOLVED)
        ProgressBar bar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 7));
        bar.setLayoutParams(bLp);
        bar.setMax(4);
        bar.setProgress(Math.min(4, stage));
        bar.setProgressDrawable(ContextCompat.getDrawable(ctx, R.drawable.bg_ios_progress));
        inner.addView(bar);

        // 4 Step Labels
        LinearLayout stepsRow = new LinearLayout(ctx);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(ctx, 6);
        stepsRow.setLayoutParams(srLp);
        stepsRow.setOrientation(LinearLayout.HORIZONTAL);

        String[] stepNames = {"Reported", "Dispatched", "In Repair", "Verified"};
        for (int i = 0; i < stepNames.length; i++) {
            int stepNum = i + 1;
            boolean done = (t.getStatus() == TicketStatus.RESOLVED) || (stepNum < stage);
            boolean current = (t.getStatus() != TicketStatus.RESOLVED) && (stepNum == stage);

            TextView tvStep = new TextView(ctx);
            tvStep.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tvStep.setGravity(i == 0 ? Gravity.START : (i == 3 ? Gravity.END : Gravity.CENTER_HORIZONTAL));
            tvStep.setText((done ? "✓ " : (current ? "● " : "")) + stepNames[i]);
            tvStep.setTextSize(10f);
            tvStep.setMaxLines(1);
            tvStep.setEllipsize(TextUtils.TruncateAt.END);
            if (done) {
                tvStep.setTextColor(emerald);
                tvStep.setTypeface(null, Typeface.BOLD);
            } else if (current) {
                tvStep.setTextColor(primary);
                tvStep.setTypeface(null, Typeface.BOLD);
            } else {
                tvStep.setTextColor(textSecondary);
            }
            stepsRow.addView(tvStep);
        }
        inner.addView(stepsRow);

        // Latest Live Status Update Note
        TextView tvUpdate = new TextView(ctx);
        tvUpdate.setText(buildLiveStatusSummary(t));
        tvUpdate.setTextColor(textSecondary);
        tvUpdate.setTextSize(11.5f);
        tvUpdate.setPadding(0, dp(ctx, 8), 0, 0);
        inner.addView(tvUpdate);

        if (!TextUtils.isEmpty(t.getContractorNote())) {
            TextView tvNote = new TextView(ctx);
            tvNote.setText("Contractor Note: " + t.getContractorNote().trim());
            tvNote.setTextColor(textPrimary);
            tvNote.setTextSize(11.5f);
            tvNote.setPadding(0, dp(ctx, 5), 0, 0);
            inner.addView(tvNote);
        }

        if (!TextUtils.isEmpty(t.getResolutionType())) {
            String resType = t.getResolutionType().trim();
            boolean isDismissed = Ticket.RESOLUTION_DISMISSED_INVALID.equalsIgnoreCase(resType);
            boolean isAuto = Ticket.RESOLUTION_AUTO_VERIFIED_TTL.equalsIgnoreCase(resType);
            String badgeLabel = isDismissed ? "Dismissed (Invalid)"
                    : (isAuto ? "Auto-Verified" : "Verified Fix");

            TextView tvResBadge = new TextView(ctx);
            tvResBadge.setText(badgeLabel);
            tvResBadge.setTextSize(10.5f);
            tvResBadge.setTypeface(null, Typeface.BOLD);
            tvResBadge.setPadding(dp(ctx, 9), dp(ctx, 3), dp(ctx, 9), dp(ctx, 3));
            GradientDrawable resBg = new GradientDrawable();
            resBg.setCornerRadius(dp(ctx, 10));
            if (isDismissed) {
                resBg.setColor(ContextCompat.getColor(ctx, R.color.pill_red_bg));
                tvResBadge.setTextColor(ContextCompat.getColor(ctx, R.color.pill_red_text));
            } else if (isAuto) {
                resBg.setColor(ContextCompat.getColor(ctx, R.color.pill_blue_bg));
                tvResBadge.setTextColor(primary);
            } else {
                resBg.setColor(ContextCompat.getColor(ctx, R.color.pill_emerald_bg));
                tvResBadge.setTextColor(emerald);
            }
            tvResBadge.setBackground(resBg);
            LinearLayout.LayoutParams resLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            resLp.topMargin = dp(ctx, 6);
            tvResBadge.setLayoutParams(resLp);
            inner.addView(tvResBadge);
        }

        // If awaiting verification, let resident verify directly in 1 tap!
        if (t.getStatus() == TicketStatus.PENDING_VERIFICATION) {
            MaterialButton btnVerify = new MaterialButton(ctx);
            LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 40));
            vLp.topMargin = dp(ctx, 10);
            btnVerify.setLayoutParams(vLp);
            btnVerify.setText("Verify This Fix (+5 XP)");
            btnVerify.setAllCaps(false);
            btnVerify.setTextColor(Color.WHITE);
            btnVerify.setTextSize(12.5f);
            btnVerify.setTypeface(null, Typeface.BOLD);
            btnVerify.setInsetTop(0);
            btnVerify.setInsetBottom(0);
            btnVerify.setCornerRadius(dp(ctx, 12));
            btnVerify.setBackgroundTintList(ColorStateList.valueOf(BrandColors.primaryFill(ctx)));
            btnVerify.setOnClickListener(v -> {
                dismissSheet.run();
                if (activity instanceof MainActivity) {
                    ((MainActivity) activity).loadFragment(VerifyFixScreen.newInstance(t.getId()));
                }
            });
            inner.addView(btnVerify);
        }

        card.addView(inner);
        return card;
    }

    public static int stageIndex(TicketStatus status) {
        if (status == null) return 1;
        switch (status) {
            case REPORTED: return 1;
            case DISPATCHED: return 2;
            case IN_REPAIR: return 3;
            case PENDING_VERIFICATION:
            case RESOLVED:
            default: return 4;
        }
    }

    public static String buildLiveStatusSummary(Ticket t) {
        String staff = !TextUtils.isEmpty(t.getAssignedStaffName()) ? t.getAssignedStaffName() : "JPPHB Team";
        switch (t.getStatus()) {
            case DISPATCHED:
                return "Dispatched to " + staff + (t.getDispatchedAt() != null ? " • " + relativeTime(t.getDispatchedAt()) : "");
            case IN_REPAIR:
                return "On-site repair in progress by " + staff + (t.getRepairStartedAt() != null ? " • " + relativeTime(t.getRepairStartedAt()) : "");
            case PENDING_VERIFICATION:
                return "Repair proof uploaded by " + staff + " — tap below to verify & earn +5 XP";
            case RESOLVED:
                return "Verified & resolved" + (t.getResolvedAt() != null ? " • " + relativeTime(t.getResolvedAt()) : "");
            case REPORTED:
            default:
                return "Queued for JPPHB maintenance dispatch • Reported " + relativeTime(t.getCreatedAt());
        }
    }

    private static String relativeTime(@Nullable Date d) {
        if (d == null) return "just now";
        return DateUtils.getRelativeTimeSpanString(
                d.getTime(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString();
    }

    private static MaterialButton createTabBtn(Context ctx, String text) {
        MaterialButton b = new MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12f);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setCornerRadius(dp(ctx, 9));
        return b;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    private static int resolveAttr(Context ctx, int attr) {
        TypedValue tv = new TypedValue();
        ctx.getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
