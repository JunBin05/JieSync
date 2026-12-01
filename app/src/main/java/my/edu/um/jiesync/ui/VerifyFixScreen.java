package my.edu.um.jiesync.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Ticket;

public class VerifyFixScreen extends Fragment implements DataManager.OnDataChangeListener {

    private static final String ARG_TICKET_ID = "ticket_id";

    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private String requestedTicketId;
    private Ticket activeTicket;
    private String loadedBeforeUrl = null;
    private String loadedAfterUrl = null;

    private TextView tvRepairTimestamp;
    private TextView tvVerifyLocation;
    private TextView tvVerifyFaultType;
    private TextView tvConsensusRatio;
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
        tvConsensusRatio = view.findViewById(R.id.tv_consensus_ratio);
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
    public void onDestroy() {
        super.onDestroy();
        imageExecutor.shutdownNow();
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
            if (tvConsensusRatio != null) tvConsensusRatio.setText("0 Pending");
            if (ivBeforePhoto != null) ivBeforePhoto.setImageResource(R.drawable.bg_before_leak_art);
            if (ivAfterPhoto != null) ivAfterPhoto.setImageResource(R.drawable.bg_after_fixed_art);
            setButtonsEnabled(false);
            return;
        }

        setButtonsEnabled(true);

        if (tvVerifyLocation != null) {
            tvVerifyLocation.setText(ticket.getFullLocation());
        }
        if (tvVerifyFaultType != null) {
            String desc = (ticket.getDescription() != null && !ticket.getDescription().isEmpty())
                    ? ticket.getIssueLabel() + "\n" + ticket.getDescription()
                    : ticket.getIssueLabel();
            tvVerifyFaultType.setText(desc);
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
        if (tvConsensusRatio != null) {
            tvConsensusRatio.setText("1 / 2 Verified");
        }

        // Load real Cloud Storage Before/After photos when URLs exist
        String beforeUrl = ticket.getPhotoUrl();
        if (beforeUrl == null || !beforeUrl.equals(loadedBeforeUrl)) {
            loadedBeforeUrl = beforeUrl;
            loadRemoteImage(ivBeforePhoto, beforeUrl, R.drawable.bg_before_leak_art);
        }
        String afterUrl = ticket.getProofPhotoUrl();
        if (afterUrl == null || !afterUrl.equals(loadedAfterUrl)) {
            loadedAfterUrl = afterUrl;
            loadRemoteImage(ivAfterPhoto, afterUrl, R.drawable.bg_after_fixed_art);
        }
    }

    private void loadRemoteImage(@Nullable ImageView target, @Nullable String url, int fallbackRes) {
        if (target == null) return;
        if (url == null || url.trim().isEmpty() || !url.startsWith("http")) {
            target.setImageResource(fallbackRes);
            return;
        }
        target.setImageResource(fallbackRes);
        final String fetchUrl = url.trim();
        imageExecutor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(fetchUrl).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setDoInput(true);
                conn.connect();
                try (InputStream is = conn.getInputStream()) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    if (bmp != null) {
                        mainHandler.post(() -> {
                            if (isAdded()) {
                                target.setImageBitmap(bmp);
                            }
                        });
                    }
                }
            } catch (Exception ignored) {
                // Keep crisp fallback art
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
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
                        if (!isAdded()) return;
                        if (confirmed) {
                            GlassBanner.show(getActivity(), "Fix Confirmed • +" + xpAwarded + " XP awarded!");
                            if (getActivity() instanceof MainActivity) {
                                ((MainActivity) getActivity()).loadFragment(new ProfileLeaderboardScreen());
                            }
                        } else {
                            GlassBanner.show(getActivity(), "Reopened & escalated to JPPHB Operations Queue (Urgent)");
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
}
