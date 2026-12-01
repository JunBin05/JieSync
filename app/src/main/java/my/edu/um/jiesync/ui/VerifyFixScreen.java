package my.edu.um.jiesync.ui;

import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.util.Date;
import java.util.List;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.data.Ticket;

public class VerifyFixScreen extends Fragment implements DataManager.OnDataChangeListener {

    private static final String ARG_TICKET_ID = "ticket_id";

    private String requestedTicketId;
    private Ticket activeTicket;

    private TextView tvRepairTimestamp;
    private TextView tvVerifyLocation;
    private TextView tvVerifyFaultType;
    private TextView tvConsensusRatio;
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

        tvRepairTimestamp = view.findViewById(R.id.tv_repair_timestamp);
        tvVerifyLocation = view.findViewById(R.id.tv_verify_location);
        tvVerifyFaultType = view.findViewById(R.id.tv_verify_fault_type);
        tvConsensusRatio = view.findViewById(R.id.tv_consensus_ratio);
        btnConfirm = view.findViewById(R.id.btn_confirm_fixed);
        btnStillBroken = view.findViewById(R.id.btn_still_broken);

        UiMotion.attachSpringPress(btnConfirm, btnStillBroken);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.verify_content_root));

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
    public void onDataChanged() {
        if (!isAdded()) return;
        requireActivity().runOnUiThread(() -> {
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
            if (btnConfirm != null) {
                btnConfirm.setEnabled(false);
                btnConfirm.setAlpha(0.5f);
            }
            if (btnStillBroken != null) {
                btnStillBroken.setEnabled(false);
                btnStillBroken.setAlpha(0.5f);
            }
            return;
        }

        if (btnConfirm != null) {
            btnConfirm.setEnabled(true);
            btnConfirm.setAlpha(1f);
        }
        if (btnStillBroken != null) {
            btnStillBroken.setEnabled(true);
            btnStillBroken.setAlpha(1f);
        }

        if (tvVerifyLocation != null) {
            tvVerifyLocation.setText(ticket.getLocationTitle());
        }
        if (tvVerifyFaultType != null) {
            String desc = (ticket.getDescription() != null && !ticket.getDescription().isEmpty())
                    ? ticket.getStallAndIssue() + "\n" + ticket.getDescription()
                    : ticket.getStallAndIssue();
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
                            GlassBanner.show(getActivity(), "Ticket reopened for urgent JPPHB dispatch");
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
