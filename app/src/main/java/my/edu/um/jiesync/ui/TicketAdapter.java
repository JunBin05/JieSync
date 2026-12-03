package my.edu.um.jiesync.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.Severity;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketStatus;

/** Binds tickets to item_ticket.xml cards for the Operations Dispatch queue. */
public class TicketAdapter extends ListAdapter<Ticket, TicketAdapter.TicketViewHolder> {

    public interface Listener {
        /** Accept & Dispatch / Start Repair / Upload Proof & Complete. */
        void onPrimaryAction(@NonNull Ticket ticket);

        void onViewDetails(@NonNull Ticket ticket);
    }

    /** Payload for the once-a-minute refresh: only the SLA / time text changes. */
    private static final Object PAYLOAD_TIME = new Object();

    private final Listener listener;
    private final Set<String> busyTicketIds = new HashSet<>();
    private String currentStaffUid = "";
    private boolean isAdmin = false;

    public TicketAdapter(@NonNull Listener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    public void setCurrentStaffUid(@NonNull String uid) {
        setCurrentStaff(uid, this.isAdmin);
    }

    public void setCurrentStaff(@NonNull String uid, boolean isAdmin) {
        boolean changed = !uid.equals(this.currentStaffUid) || this.isAdmin != isAdmin;
        this.currentStaffUid = uid;
        this.isAdmin = isAdmin;
        if (changed) {
            notifyDataSetChanged();
        }
    }

    /** Disables the action button while an update or upload for that ticket is running. */
    public void setBusy(@NonNull String ticketId, boolean busy) {
        boolean changed = busy ? busyTicketIds.add(ticketId) : busyTicketIds.remove(ticketId);
        if (!changed) {
            return;
        }
        List<Ticket> items = getCurrentList();
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).getId().equals(ticketId)) {
                notifyItemChanged(i);
                return;
            }
        }
    }

    @Override
    public void onCurrentListChanged(@NonNull List<Ticket> previousList, @NonNull List<Ticket> currentList) {
        super.onCurrentListChanged(previousList, currentList);
        if (!currentList.isEmpty()) {
            notifyItemRangeChanged(0, currentList.size());
        }
    }

    public void refreshTimes() {
        notifyItemRangeChanged(0, getItemCount(), PAYLOAD_TIME);
    }

    @NonNull
    @Override
    public TicketViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_ticket, parent, false);
        return new TicketViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TicketViewHolder holder, int position) {
        holder.bind(getItem(position), position);
    }

    @Override
    public void onBindViewHolder(@NonNull TicketViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && allTimePayloads(payloads)) {
            holder.bindInfoLine(getItem(position));
        } else {
            super.onBindViewHolder(holder, position, payloads);
        }
    }

    private static boolean allTimePayloads(List<Object> payloads) {
        for (Object p : payloads) {
            if (p != PAYLOAD_TIME) return false;
        }
        return true;
    }

    class TicketViewHolder extends RecyclerView.ViewHolder {
        private final MaterialCardView cardTicket;
        private final View severityStripe;
        private final MaterialCardView rankPill;
        private final TextView tvRank;
        private final TextView tvCode;
        private final MaterialCardView statusPill;
        private final TextView tvStatus;
        private final TextView tvLocation;
        private final TextView tvIssue;
        private final MaterialCardView severityChipCard;
        private final TextView tvSeverity;
        private final View upvotePill;
        private final TextView tvUpvote;
        private final TextView tvInfo;
        private final MaterialButton btnPrimary;
        private final MaterialButton btnDetails;
        /** Theme text colour from item_ticket.xml (follows light/dark mode). */
        private final ColorStateList defaultInfoColor;

        TicketViewHolder(@NonNull View itemView) {
            super(itemView);
            cardTicket = itemView.findViewById(R.id.card_ticket);
            severityStripe = itemView.findViewById(R.id.view_severity_stripe);
            rankPill = itemView.findViewById(R.id.card_rank_pill);
            tvRank = itemView.findViewById(R.id.tv_rank_pill);
            tvCode = itemView.findViewById(R.id.tv_ticket_code);
            statusPill = itemView.findViewById(R.id.card_status_pill);
            tvStatus = itemView.findViewById(R.id.tv_status_pill);
            tvLocation = itemView.findViewById(R.id.tv_ticket_location);
            tvIssue = itemView.findViewById(R.id.tv_ticket_issue);
            severityChipCard = itemView.findViewById(R.id.card_severity_chip);
            tvSeverity = itemView.findViewById(R.id.tv_severity_chip);
            upvotePill = itemView.findViewById(R.id.card_upvote_pill);
            tvUpvote = itemView.findViewById(R.id.tv_upvote_pill);
            tvInfo = itemView.findViewById(R.id.tv_ticket_info);
            btnPrimary = itemView.findViewById(R.id.btn_accept_dispatch);
            btnDetails = itemView.findViewById(R.id.btn_view_details);
            defaultInfoColor = tvInfo.getTextColors();

            btnPrimary.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) listener.onPrimaryAction(getItem(pos));
            });
            btnDetails.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) listener.onViewDetails(getItem(pos));
            });
        }

        void bind(@NonNull Ticket t, int position) {
            Context ctx = itemView.getContext();

            int sevColor = color(ctx, severityColor(t.getSeverity()));
            severityStripe.setBackgroundColor(sevColor);
            tvCode.setText("#" + t.getDisplayCode());

            // Prominent Queue Rank Badge (#1 TOP PRIORITY for highest-urgency actionable ticket)
            boolean isTopPriority = position == 0 && t.getStatus() != TicketStatus.PENDING_VERIFICATION
                    && (t.isUrgentDispatch() || t.getSeverity() == Severity.CRITICAL || t.getSeverity() == Severity.HIGH);
            if (rankPill != null && tvRank != null) {
                if (t.getStatus() == TicketStatus.PENDING_VERIFICATION) {
                    rankPill.setVisibility(View.GONE);
                } else {
                    rankPill.setVisibility(View.VISIBLE);
                    if (isTopPriority) {
                        tvRank.setText("#1 TOP PRIORITY");
                        tvRank.setTextColor(color(ctx, R.color.pure_white));
                        rankPill.setCardBackgroundColor(sevColor);
                    } else {
                        tvRank.setText("#" + (position + 1));
                        tvRank.setTextColor(color(ctx, severityPillTextColor(t.getSeverity())));
                        rankPill.setCardBackgroundColor(color(ctx, severityPillBgColor(t.getSeverity())));
                    }
                }
            }
            if (cardTicket != null) {
                if (isTopPriority) {
                    cardTicket.setStrokeColor(sevColor);
                    cardTicket.setStrokeWidth(Math.round(1.5f * ctx.getResources().getDisplayMetrics().density));
                } else {
                    cardTicket.setStrokeColor(color(ctx, R.color.glass_card_stroke));
                    cardTicket.setStrokeWidth(Math.round(1f * ctx.getResources().getDisplayMetrics().density));
                }
            }

            tvStatus.setText(t.getStatus().getLabel());
            tvStatus.setTextColor(color(ctx, statusTextColor(t.getStatus())));
            statusPill.setCardBackgroundColor(color(ctx, statusBackgroundColor(t.getStatus())));

            tvLocation.setText(t.getLocationTitle());
            tvIssue.setText(t.getStallAndIssue());

            // Color-coded Priority & AI Severity pill
            tvSeverity.setText(severityChipText(t));
            tvSeverity.setTextColor(color(ctx, severityPillTextColor(t.getSeverity())));
            if (severityChipCard != null) {
                severityChipCard.setCardBackgroundColor(color(ctx, severityPillBgColor(t.getSeverity())));
            }

            int upvotes = t.getUpvoteCount();
            if (upvotePill != null && tvUpvote != null) {
                if (upvotes > 0) {
                    upvotePill.setVisibility(View.VISIBLE);
                    String escalated = upvotes >= 3 ? " · Auto-Escalated" : "";
                    tvUpvote.setText("▲ +" + upvotes + (upvotes == 1 ? " resident upvoted" : " residents upvoted") + escalated);
                } else {
                    upvotePill.setVisibility(View.GONE);
                }
            }

            bindInfoLine(t);
            bindPrimaryButton(ctx, t);
        }

        void bindInfoLine(@NonNull Ticket t) {
            Context ctx = itemView.getContext();
            long now = System.currentTimeMillis();
            List<String> parts = new ArrayList<>();
            boolean alert = false;

            if (t.getStatus() == TicketStatus.PENDING_VERIFICATION) {
                parts.add("✓ Proof uploaded");
                parts.add("waiting for student verification");
            } else {
                Date created = t.getCreatedAt();
                if (created != null) {
                    long remaining = created.getTime() + t.getSeverity().getSlaMillis() - now;
                    if (remaining >= 0) {
                        parts.add("⏰ SLA: " + formatDuration(remaining) + " left");
                    } else {
                        parts.add("⏰ SLA overdue by " + formatDuration(-remaining));
                        alert = true;
                    }
                }
                if (t.getSeverity() == Severity.CRITICAL) {
                    alert = true;
                }
                switch (t.getStatus()) {
                    case REPORTED:
                        if (created != null) parts.add("reported " + formatDuration(now - created.getTime()) + " ago");
                        break;
                    case DISPATCHED:
                        parts.add("👷 " + assigneeText(t));
                        break;
                    case IN_REPAIR:
                        parts.add("🔧 " + assigneeText(t).replace("Assigned to", "In repair by"));
                        break;
                    default:
                        break;
                }
            }
            tvInfo.setText(TextUtils.join("  ·  ", parts));
            if (alert) {
                tvInfo.setTextColor(color(ctx, R.color.ops_alert_text)); // red, lighter in dark mode
            } else {
                tvInfo.setTextColor(defaultInfoColor);
            }
        }

        private void bindPrimaryButton(Context ctx, Ticket t) {
            TicketStatus status = t.getStatus();
            if (!status.canStaffAdvance()) {
                btnPrimary.setVisibility(View.GONE); // Pending Verification: students close it (FR5.1)
                return;
            }
            btnPrimary.setVisibility(View.VISIBLE);

            String label;
            int background;
            switch (status) {
                case REPORTED:
                    label = "Accept & Dispatch";
                    background = R.color.emerald_green;
                    break;
                case DISPATCHED:
                    label = "Start Repair";
                    background = R.color.cobalt_blue;
                    break;
                case IN_REPAIR:
                default:
                    label = "Upload Proof";
                    background = R.color.emerald_green;
                    break;
            }

            boolean busy = busyTicketIds.contains(t.getId());
            String assignedUid = t.getAssignedStaffUid();
            boolean lockedByOther = (status == TicketStatus.DISPATCHED || status == TicketStatus.IN_REPAIR)
                    && !TextUtils.isEmpty(assignedUid)
                    && !assignedUid.equals(currentStaffUid)
                    && !isAdmin;

            if (lockedByOther) {
                btnPrimary.setText("Assigned to " + shortName(t.getAssignedStaffName()));
                btnPrimary.setEnabled(false);
                btnPrimary.setAlpha(0.55f);
                btnPrimary.setBackgroundTintList(ColorStateList.valueOf(color(ctx, R.color.slate_gray)));
            } else {
                btnPrimary.setText(busy ? "Updating…" : label);
                btnPrimary.setEnabled(!busy);
                btnPrimary.setAlpha(busy ? 0.6f : 1f);
                btnPrimary.setBackgroundTintList(ColorStateList.valueOf(color(ctx, background)));
            }
        }

        private String shortName(String name) {
            if (TextUtils.isEmpty(name)) return "staff";
            String trimmed = name.trim();
            int space = trimmed.indexOf(' ');
            return space > 0 ? trimmed.substring(0, space) : trimmed;
        }

        private String assigneeText(Ticket t) {
            String uid = t.getAssignedStaffUid();
            if (uid != null && !uid.isEmpty() && uid.equals(currentStaffUid)) {
                return "Assigned to you";
            }
            String name = t.getAssignedStaffName();
            return (name != null && !name.isEmpty()) ? "Assigned to " + name : "Assigned";
        }
    }

    // ---- Formatting helpers (also used by OperationsQueueScreen) ------------------------------

    static String severityChipText(Ticket t) {
        StringBuilder sb = new StringBuilder();
        if (t.isUrgentDispatch()) {
            sb.append(t.getUpvoteCount() >= 3 ? "⚡ Escalated  ·  " : "⚡ Urgent  ·  ");
        }
        sb.append(priorityTierLabel(t.getSeverity()));
        if (t.getSeverityScore() > 0) {
            sb.append(" · ").append(t.getSeverityScore()).append("/5");
        }
        return sb.toString();
    }

    private static String priorityTierLabel(Severity severity) {
        switch (severity) {
            case CRITICAL: return "P1 CRITICAL";
            case HIGH: return "P2 HIGH";
            case MEDIUM: return "P3 MEDIUM";
            case LOW:
            default: return "P4 LOW";
        }
    }

    @ColorRes
    private static int severityPillBgColor(Severity severity) {
        switch (severity) {
            case CRITICAL: return R.color.ops_status_reported_bg;
            case HIGH: return R.color.pill_amber_bg;
            case MEDIUM: return R.color.pill_blue_bg;
            case LOW:
            default: return R.color.pill_emerald_bg;
        }
    }

    @ColorRes
    private static int severityPillTextColor(Severity severity) {
        switch (severity) {
            case CRITICAL: return R.color.ops_status_reported_text;
            case HIGH: return R.color.pill_amber_text;
            case MEDIUM: return R.color.cobalt_blue;
            case LOW:
            default: return R.color.emerald_green;
        }
    }

    /** 45s -> "<1m", 28 min -> "28m", 2h10m -> "2h 10m", 50h -> "2d 2h". */
    static String formatDuration(long millis) {
        long minutes = Math.max(0, millis) / 60_000L;
        if (minutes < 1) return "<1m";
        if (minutes < 60) return minutes + "m";
        long hours = minutes / 60;
        if (hours < 24) {
            long rest = minutes % 60;
            return rest == 0 ? hours + "h" : hours + "h " + rest + "m";
        }
        long days = hours / 24;
        long restHours = hours % 24;
        return restHours == 0 ? days + "d" : days + "d " + restHours + "h";
    }

    @ColorRes
    private static int severityColor(Severity severity) {
        switch (severity) {
            case CRITICAL: return R.color.ops_severity_critical;
            case HIGH: return R.color.ops_severity_high;
            case MEDIUM: return R.color.ops_severity_medium;
            case LOW:
            default: return R.color.ops_severity_low;
        }
    }

    @ColorRes
    private static int statusBackgroundColor(TicketStatus status) {
        switch (status) {
            case DISPATCHED: return R.color.ops_status_dispatched_bg;
            case IN_REPAIR: return R.color.ops_status_in_repair_bg;
            case PENDING_VERIFICATION: return R.color.ops_status_pending_bg;
            case RESOLVED: return R.color.ops_status_resolved_bg;
            case REPORTED:
            default: return R.color.ops_status_reported_bg;
        }
    }

    @ColorRes
    private static int statusTextColor(TicketStatus status) {
        switch (status) {
            case DISPATCHED: return R.color.ops_status_dispatched_text;
            case IN_REPAIR: return R.color.ops_status_in_repair_text;
            case PENDING_VERIFICATION: return R.color.ops_status_pending_text;
            case RESOLVED: return R.color.ops_status_resolved_text;
            case REPORTED:
            default: return R.color.ops_status_reported_text;
        }
    }

    private static int color(Context ctx, @ColorRes int res) {
        return ContextCompat.getColor(ctx, res);
    }

    private static final DiffUtil.ItemCallback<Ticket> DIFF_CALLBACK = new DiffUtil.ItemCallback<Ticket>() {
        @Override
        public boolean areItemsTheSame(@NonNull Ticket oldItem, @NonNull Ticket newItem) {
            return oldItem.getId().equals(newItem.getId());
        }

        @Override
        public boolean areContentsTheSame(@NonNull Ticket oldItem, @NonNull Ticket newItem) {
            return oldItem.equals(newItem);
        }
    };
}
