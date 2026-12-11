package my.edu.um.jiesync.ui;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.Date;
import java.util.List;

import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.util.DemoPhotos;
import my.edu.um.jiesync.util.RemoteImageLoader;

public class VerifyFixScreen extends Fragment implements DataManager.OnDataChangeListener {

    private static final String ARG_TICKET_ID = "ticket_id";
    private static final String PHOTO_VIEWER_TAG = "jiesync_photo_viewer";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private String requestedTicketId;
    private Ticket activeTicket;
    private String loadedBeforeUrl = null;
    private String loadedAfterUrl = null;

    private TextView tvRepairTimestamp;
    private TextView tvVerifyLocation;
    private TextView tvVerifyFaultType;
    private TextView tvContractorNote;
    private TextView tvConsensusRatio;
    private TextView tvConsensusHint;
    private ProgressBar progressConsensus;
    private ImageView ivBeforePhoto;
    private ImageView ivAfterPhoto;
    private Button btnConfirm;
    private Button btnStillBroken;

    public static VerifyFixScreen newInstance(@Nullable String ticketId) {
        VerifyFixScreen fragment = new VerifyFixScreen();
        if (ticketId != null && !ticketId.isEmpty()) {
            Bundle args = new Bundle();
            args.putString(ARG_TICKET_ID, ticketId);
            fragment.setArguments(args);
        }
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_verify_fix, container, false);

        if (getArguments() != null) {
            requestedTicketId = getArguments().getString(ARG_TICKET_ID, null);
        }

        View btnBack = view.findViewById(R.id.btn_verify_back);
        tvRepairTimestamp = view.findViewById(R.id.tv_repair_timestamp);
        tvVerifyLocation = view.findViewById(R.id.tv_verify_location);
        tvVerifyFaultType = view.findViewById(R.id.tv_verify_fault_type);
        tvContractorNote = view.findViewById(R.id.tv_contractor_note);
        tvConsensusRatio = view.findViewById(R.id.tv_consensus_ratio);
        tvConsensusHint = view.findViewById(R.id.tv_consensus_hint);
        progressConsensus = view.findViewById(R.id.progress_consensus);
        ivBeforePhoto = view.findViewById(R.id.iv_before_photo);
        ivAfterPhoto = view.findViewById(R.id.iv_after_photo);
        btnConfirm = view.findViewById(R.id.btn_confirm_fixed);
        btnStillBroken = view.findViewById(R.id.btn_still_broken);

        UiMotion.attachSpringPress(btnBack, btnConfirm, btnStillBroken);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.verify_content_root));

        if (btnBack != null) {
            btnBack.setOnClickListener(v -> getParentFragmentManager().popBackStack());
        }
        if (btnConfirm != null) {
            btnConfirm.setOnClickListener(v -> submitVerification(true));
        }
        if (btnStillBroken != null) {
            btnStillBroken.setOnClickListener(v -> submitVerification(false));
        }

        if (ivBeforePhoto != null) {
            ivBeforePhoto.setOnClickListener(v -> {
                String url = activeTicket != null ? activeTicket.getPhotoUrl() : null;
                showPhotoViewer(url, R.drawable.bg_before_leak_art, "Before Repair", false);
            });
        }
        if (ivAfterPhoto != null) {
            ivAfterPhoto.setOnClickListener(v -> {
                String url = activeTicket != null ? activeTicket.getProofPhotoUrl() : null;
                showPhotoViewer(url, R.drawable.bg_after_fixed_art, "After Fix", true);
            });
        }

        DataManager.getInstance().ensureListening(requireContext());
        bindActiveTicket();

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        DataManager.getInstance().addListener(this);
        bindActiveTicket();
    }

    @Override
    public void onStop() {
        super.onStop();
        DataManager.getInstance().removeListener(this);
    }

    @Override
    public void onDataChanged() {
        if (!isAdded()) return;
        mainHandler.post(() -> {
            if (!isAdded()) return;
            bindActiveTicket();
        });
    }

    private void bindActiveTicket() {
        DataManager dm = DataManager.getInstance();
        Ticket ticket = dm.findTicketById(requestedTicketId);
        if (ticket == null) {
            List<Ticket> pending = dm.getPendingVerificationTickets();
            if (!pending.isEmpty()) {
                ticket = pending.get(0);
            }
        }
        activeTicket = ticket;

        if (ticket == null) {
            if (tvVerifyLocation != null) tvVerifyLocation.setText("All Repairs Verified!");
            if (tvVerifyFaultType != null) tvVerifyFaultType.setText("No pending JPPHB repairs need community confirmation right now.");
            if (tvRepairTimestamp != null) tvRepairTimestamp.setText("Up to date");
            if (tvContractorNote != null) tvContractorNote.setVisibility(View.GONE);
            if (tvConsensusRatio != null) tvConsensusRatio.setText("0 Pending");
            if (tvConsensusHint != null) tvConsensusHint.setText("All campus repairs have been verified.");
            if (progressConsensus != null) {
                progressConsensus.setMax(1);
                progressConsensus.setProgress(1);
            }
            if (ivBeforePhoto != null) ivBeforePhoto.setImageResource(R.drawable.bg_before_leak_art);
            if (ivAfterPhoto != null) ivAfterPhoto.setImageResource(R.drawable.bg_after_fixed_art);
            setButtonsEnabled(false);
            return;
        }

        if (tvVerifyLocation != null) {
            tvVerifyLocation.setText(ticket.getFullLocation());
        }
        if (tvVerifyFaultType != null) {
            String desc = (ticket.getDescription() != null && !ticket.getDescription().isEmpty())
                    ? ticket.getIssueLabel() + "\n" + ticket.getDescription()
                    : ticket.getIssueLabel();
            tvVerifyFaultType.setText(desc);
        }
        if (tvContractorNote != null) {
            String note = ticket.getContractorNote();
            if (note != null && !note.trim().isEmpty()) {
                tvContractorNote.setText("Contractor Note: " + note.trim());
                tvContractorNote.setVisibility(View.VISIBLE);
            } else {
                tvContractorNote.setVisibility(View.GONE);
            }
        }
        if (tvRepairTimestamp != null) {
            Date ts = ticket.getCompletedAt() != null ? ticket.getCompletedAt() : ticket.getCreatedAt();
            if (ts != null) {
                CharSequence rel = DateUtils.getRelativeTimeSpanString(
                        ts.getTime(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
                tvRepairTimestamp.setText("Fixed " + rel);
            } else {
                tvRepairTimestamp.setText("Recently fixed");
            }
        }

        bindSmartConsensusUi(ticket);

        // Load real Cloud Storage / Base64 Before & After photos with cache
        String beforeUrl = ticket.getPhotoUrl();
        if (ivBeforePhoto != null && (beforeUrl == null || !beforeUrl.equals(loadedBeforeUrl))) {
            loadedBeforeUrl = beforeUrl;
            if (!DemoPhotos.showIfNoPhoto(requireContext(), beforeUrl, ticket.getIssueType(), false, ivBeforePhoto)) {
                final ImageView target = ivBeforePhoto;
                final String issueType = ticket.getIssueType();
                RemoteImageLoader.load(requireContext(), beforeUrl, target, R.drawable.bg_before_leak_art,
                        () -> { if (isAdded()) DemoPhotos.show(requireContext(), issueType, false, target); });
            }
        }
        String afterUrl = ticket.getProofPhotoUrl();
        if (ivAfterPhoto != null && (afterUrl == null || !afterUrl.equals(loadedAfterUrl))) {
            loadedAfterUrl = afterUrl;
            if (!DemoPhotos.showIfNoPhoto(requireContext(), afterUrl, ticket.getIssueType(), true, ivAfterPhoto)) {
                final ImageView target = ivAfterPhoto;
                final String issueType = ticket.getIssueType();
                RemoteImageLoader.load(requireContext(), afterUrl, target, R.drawable.bg_after_fixed_art,
                        () -> { if (isAdded()) DemoPhotos.show(requireContext(), issueType, true, target); });
            }
        }
    }

    private void bindSmartConsensusUi(@NonNull Ticket ticket) {
        String uid = resolveCurrentUid();
        List<String> verifiers = ticket.getVerifierUids();
        int req = Math.max(1, ticket.getRequiredConfirmations());

        boolean isReporter = !uid.isEmpty() && uid.equals(ticket.getReporterUid());
        boolean isStaffSelf = !uid.isEmpty() && uid.equals(ticket.getAssignedStaffUid());
        boolean alreadyVerified = !uid.isEmpty() && verifiers.contains(uid);

        if (isReporter) {
            if (tvConsensusRatio != null) {
                tvConsensusRatio.setText("Your Report • 1-Tap Confirm Closes Ticket");
            }
            if (progressConsensus != null) {
                progressConsensus.setMax(1);
                progressConsensus.setProgress(alreadyVerified ? 1 : 0);
            }
            if (tvConsensusHint != null) {
                tvConsensusHint.setText("As the original reporter, confirming closes this ticket immediately.");
            }
        } else {
            if (tvConsensusRatio != null) {
                tvConsensusRatio.setText("Community Consensus • " + verifiers.size() + " / " + req + " Confirmed");
            }
            if (progressConsensus != null) {
                progressConsensus.setMax(req);
                progressConsensus.setProgress(Math.min(verifiers.size(), req));
            }
            if (tvConsensusHint != null) {
                int remaining = Math.max(0, req - verifiers.size());
                tvConsensusHint.setText(remaining == 0
                        ? "Consensus reached"
                        : remaining + " more student verification" + (remaining == 1 ? "" : "s") + " required to close ticket");
            }
        }

        if (isStaffSelf) {
            setButtonsEnabled(false);
            if (tvConsensusHint != null) {
                tvConsensusHint.setText("Staff cannot verify own repair");
            }
        } else if (alreadyVerified) {
            setButtonsEnabled(false);
            if (tvConsensusHint != null) {
                tvConsensusHint.setText("You already confirmed this repair ✓");
            }
        } else {
            setButtonsEnabled(true);
        }
    }

    @NonNull
    private String resolveCurrentUid() {
        FirebaseUser fbUser = FirebaseAuth.getInstance().getCurrentUser();
        if (fbUser != null && !TextUtils.isEmpty(fbUser.getUid())) {
            return fbUser.getUid();
        }
        String localUid = LoginScreen.getCurrentUserId(requireContext());
        return localUid != null ? localUid : "";
    }

    private void showPhotoViewer(@Nullable String urlOrDataUri,
                                 @DrawableRes int fallbackRes,
                                 @NonNull String label,
                                 boolean afterPhoto) {
        if (!isAdded() || getActivity() == null) return;
        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        View existing = contentRoot.findViewWithTag(PHOTO_VIEWER_TAG);
        if (existing != null) {
            contentRoot.removeView(existing);
        }

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(PHOTO_VIEWER_TAG);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setBackgroundColor(Color.parseColor("#E606090F"));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(dp(36));
        overlay.setAlpha(0f);

        ImageView fullImage = new ImageView(requireContext());
        FrameLayout.LayoutParams imgLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        int pad = dp(16);
        imgLp.setMargins(pad, dp(64), pad, dp(48));
        fullImage.setLayoutParams(imgLp);
        fullImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        String issueType = activeTicket != null ? activeTicket.getIssueType() : null;
        if (!DemoPhotos.showIfNoPhoto(requireContext(), urlOrDataUri, issueType, afterPhoto, fullImage)) {
            RemoteImageLoader.load(requireContext(), urlOrDataUri, fullImage, fallbackRes,
                    () -> { if (isAdded()) DemoPhotos.show(requireContext(), issueType, afterPhoto, fullImage); });
        }
        overlay.addView(fullImage);

        TextView tvLabel = new TextView(requireContext());
        FrameLayout.LayoutParams lblLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        lblLp.setMargins(dp(20), dp(42), dp(20), 0);
        tvLabel.setLayoutParams(lblLp);
        tvLabel.setText(label);
        tvLabel.setTextColor(Color.WHITE);
        tvLabel.setTextSize(16f);
        tvLabel.setTypeface(null, Typeface.BOLD);
        overlay.addView(tvLabel);

        TextView btnClose = new TextView(requireContext());
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        closeLp.setMargins(dp(20), dp(38), dp(20), 0);
        btnClose.setLayoutParams(closeLp);
        btnClose.setText("Close ✕");
        btnClose.setTextColor(Color.WHITE);
        btnClose.setTextSize(14f);
        btnClose.setTypeface(null, Typeface.BOLD);
        btnClose.setPadding(dp(12), dp(6), dp(12), dp(6));
        overlay.addView(btnClose);

        Runnable dismiss = () -> overlay.animate()
                .alpha(0f)
                .setDuration(180)
                .withEndAction(() -> contentRoot.removeView(overlay))
                .start();

        overlay.setOnClickListener(v -> dismiss.run());
        btnClose.setOnClickListener(v -> dismiss.run());

        contentRoot.addView(overlay);
        overlay.animate().alpha(1f).setDuration(200).start();
    }

    private void submitVerification(boolean confirmedFixed) {
        if (activeTicket == null) {
            GlassBanner.show(getActivity(), "No pending repair to verify right now");
            return;
        }
        setButtonsEnabled(false);

        DataManager.getInstance().verifyTicket(requireContext(), activeTicket.getId(), confirmedFixed,
                new DataManager.OnVerifyCallback() {
                    @Override
                    public void onSuccess(boolean confirmed, int xpAwarded) {
                        onSuccessResult(confirmed, true, xpAwarded);
                    }

                    @Override
                    public void onSuccessResult(boolean confirmed, boolean ticketResolved, int xpAwarded) {
                        if (!isAdded()) return;
                        if (confirmed) {
                            if (ticketResolved) {
                                GlassBanner.show(getActivity(), "Fix Verified & Ticket Closed • +" + xpAwarded + " XP!");
                            } else {
                                GlassBanner.show(getActivity(), "Vote Recorded (1/2 Confirmed) • +" + xpAwarded + " XP!");
                            }
                        } else {
                            GlassBanner.show(getActivity(), "Reopened & escalated to JPPHB Operations Queue (Urgent)");
                        }
                        if (getParentFragmentManager().getBackStackEntryCount() > 0) {
                            getParentFragmentManager().popBackStack();
                        }
                    }

                    @Override
                    public void onFailure(String errorMessage) {
                        if (!isAdded()) return;
                        setButtonsEnabled(true);
                        GlassBanner.show(getActivity(), "Verification failed • " + errorMessage);
                    }
                });
    }

    private void setButtonsEnabled(boolean enabled) {
        float alpha = enabled ? 1f : 0.65f;
        if (btnConfirm != null) {
            btnConfirm.setEnabled(enabled);
            btnConfirm.setAlpha(alpha);
        }
        if (btnStillBroken != null) {
            btnStillBroken.setEnabled(enabled);
            btnStillBroken.setAlpha(alpha);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
