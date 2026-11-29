package my.edu.um.jiesync.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.Severity;
import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketRepository;
import my.edu.um.jiesync.data.TicketRepositoryProvider;
import my.edu.um.jiesync.data.TicketSorter;
import my.edu.um.jiesync.data.TicketStatus;
import my.edu.um.jiesync.util.ImageCompressor;

/**
 * Screen 05: Operations Dispatch queue (Module 4, Member 5).
 *
 * FR4.1  Live list of open tickets, sortable by urgency (default), location or status.
 * FR4.2  Staff move a ticket Reported -> Dispatched -> In Repair -> Pending Verification.
 *        The last step needs a proof-of-repair photo, which is compressed and uploaded to
 *        Cloud Storage. Pending Verification -> Resolved happens on VerifyFixScreen (FR5.1).
 * FR4.3  Each status change reaches the original reporter as a push notification
 *        (functions/index.js + the notifications package); nothing extra is needed here.
 */
public class OperationsQueueScreen extends Fragment implements TicketAdapter.Listener {

    private static final String STATE_SORT_MODE = "ops_sort_mode";
    private static final String STATE_PROOF_TICKET_ID = "ops_proof_ticket_id";
    private static final String STATE_CAMERA_URI = "ops_camera_uri";
    private static final long TIME_REFRESH_INTERVAL_MS = 60_000L;

    private TicketRepository repository;
    private TicketAdapter adapter;
    @Nullable private TicketRepository.Subscription queueSubscription;
    @Nullable private TicketRepository.Subscription resolvedSubscription;
    private List<Ticket> latestTickets = new ArrayList<>();
    private TicketSorter.SortMode sortMode = TicketSorter.SortMode.URGENCY;

    // Who is doing the work (from Firebase Auth / users/{uid}); used for "assigned to".
    private String staffUid = "";
    private String staffName = "Maintenance Staff";

    // Proof-of-repair photo flow. Saved in onSaveInstanceState because Android may
    // destroy this screen while the camera app is open.
    @Nullable private String proofTicketId;
    @Nullable private Uri cameraPhotoUri;
    private ActivityResultLauncher<Uri> takePhotoLauncher;
    private ActivityResultLauncher<PickVisualMediaRequest> pickPhotoLauncher;
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable timeRefresher = new Runnable() {
        @Override
        public void run() {
            if (adapter != null) adapter.refreshTimes();
            mainHandler.postDelayed(this, TIME_REFRESH_INTERVAL_MS);
        }
    };

    private AppBarLayout appBar;
    private RecyclerView rvTickets;
    private TextView tvSortLabel;
    private TextView tvSectionTitle;
    private TextView tvActiveCount;
    private TextView tvCountCritical;
    private TextView tvCountInProgress;
    private TextView tvCountResolved;
    private TextView tvEmptyMessage;
    private View progressLoading;
    private View layoutEmptyState;
    private Button btnAddSamples;

    // ---- Lifecycle -------------------------------------------------------------------------

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            sortMode = TicketSorter.SortMode.valueOf(
                    savedInstanceState.getString(STATE_SORT_MODE, TicketSorter.SortMode.URGENCY.name()));
            proofTicketId = savedInstanceState.getString(STATE_PROOF_TICKET_ID);
            String savedUri = savedInstanceState.getString(STATE_CAMERA_URI);
            cameraPhotoUri = savedUri != null ? Uri.parse(savedUri) : null;
        }

        repository = TicketRepositoryProvider.get();

        takePhotoLauncher = registerForActivityResult(new ActivityResultContracts.TakePicture(), saved -> {
            if (Boolean.TRUE.equals(saved) && cameraPhotoUri != null) {
                uploadProofPhoto(cameraPhotoUri);
            } else {
                clearPendingProof();
            }
        });
        pickPhotoLauncher = registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
            if (uri != null) {
                uploadProofPhoto(uri);
            } else {
                clearPendingProof();
            }
        });

        loadStaffIdentity();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_operations_queue, container, false);

        appBar = view.findViewById(R.id.ops_app_bar);
        rvTickets = view.findViewById(R.id.rv_tickets);
        tvSortLabel = view.findViewById(R.id.tv_sort_label);
        tvSectionTitle = view.findViewById(R.id.tv_section_title);
        tvActiveCount = view.findViewById(R.id.tv_active_count);
        tvCountCritical = view.findViewById(R.id.tv_count_critical);
        tvCountInProgress = view.findViewById(R.id.tv_count_in_progress);
        tvCountResolved = view.findViewById(R.id.tv_count_resolved);
        tvEmptyMessage = view.findViewById(R.id.tv_empty_message);
        progressLoading = view.findViewById(R.id.progress_ops);
        layoutEmptyState = view.findViewById(R.id.layout_empty_state);
        btnAddSamples = view.findViewById(R.id.btn_add_sample_tickets);

        adapter = new TicketAdapter(this);
        adapter.setCurrentStaffUid(staffUid);
        rvTickets.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvTickets.setAdapter(adapter);

        // Sort pill -> urgency / location / status (FR4.1)
        view.findViewById(R.id.btn_sort_urgent).setOnClickListener(v -> showSortDialog());
        updateSortLabels();

        // Queue tab -> back to the top of the list
        view.findViewById(R.id.tab_ops_queue).setOnClickListener(v -> {
            appBar.setExpanded(true);
            rvTickets.smoothScrollToPosition(0);
        });

        // Staff Shift tab -> end shift and sign out
        view.findViewById(R.id.tab_ops_shift).setOnClickListener(v -> confirmEndShift());

        btnAddSamples.setOnClickListener(v -> addSampleTickets());

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        // Live updates only while the screen is visible (saves battery and Firestore reads).
        queueSubscription = repository.listenToActiveTickets(new TicketRepository.QueueListener() {
            @Override
            public void onTicketsChanged(@NonNull List<Ticket> activeTickets) {
                latestTickets = activeTickets;
                renderQueue(false);
            }

            @Override
            public void onError(@NonNull Exception error) {
                showLoadError(error);
            }
        });
        resolvedSubscription = repository.listenToResolvedTodayCount(count -> {
            if (tvCountResolved != null) tvCountResolved.setText(String.valueOf(count));
        });
        mainHandler.postDelayed(timeRefresher, TIME_REFRESH_INTERVAL_MS);
    }

    @Override
    public void onResume() {
        super.onResume();
        // Hide standard student bottom nav on staff screen
        if (getActivity() != null) {
            View bottomNav = getActivity().findViewById(R.id.bottom_navigation);
            if (bottomNav != null) {
                bottomNav.setVisibility(View.GONE);
            }
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        if (queueSubscription != null) queueSubscription.cancel();
        if (resolvedSubscription != null) resolvedSubscription.cancel();
        queueSubscription = null;
        resolvedSubscription = null;
        mainHandler.removeCallbacks(timeRefresher);

        // Restore student bottom nav when leaving staff screen
        if (getActivity() != null) {
            View bottomNav = getActivity().findViewById(R.id.bottom_navigation);
            if (bottomNav != null) {
                bottomNav.setVisibility(View.VISIBLE);
            }
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SORT_MODE, sortMode.name());
        outState.putString(STATE_PROOF_TICKET_ID, proofTicketId);
        outState.putString(STATE_CAMERA_URI, cameraPhotoUri != null ? cameraPhotoUri.toString() : null);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (rvTickets != null) rvTickets.setAdapter(null);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        imageExecutor.shutdown();
    }

    // ---- FR4.1: show and sort the queue ------------------------------------------------------

    private void renderQueue(boolean scrollToTop) {
        if (getView() == null) {
            return;
        }
        List<Ticket> sorted = new ArrayList<>(latestTickets);
        Collections.sort(sorted, TicketSorter.comparator(sortMode));
        adapter.submitList(sorted, scrollToTop ? () -> rvTickets.scrollToPosition(0) : null);

        int critical = 0;
        int inProgress = 0;
        for (Ticket t : latestTickets) {
            if (t.getSeverity() == Severity.CRITICAL && t.getStatus().canStaffAdvance()) critical++;
            if (t.getStatus() == TicketStatus.DISPATCHED || t.getStatus() == TicketStatus.IN_REPAIR) inProgress++;
        }
        tvCountCritical.setText(String.valueOf(critical));
        tvCountInProgress.setText(String.valueOf(inProgress));
        tvActiveCount.setText(latestTickets.size() == 1 ? "1 active ticket" : latestTickets.size() + " active tickets");

        progressLoading.setVisibility(View.GONE);
        boolean empty = sorted.isEmpty();
        layoutEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            tvEmptyMessage.setText("No open tickets right now.\nNew reports will appear here automatically.");
            btnAddSamples.setVisibility(isDebugBuild() ? View.VISIBLE : View.GONE);
        }
    }

    private void showLoadError(@NonNull Exception error) {
        if (getView() == null) {
            return;
        }
        progressLoading.setVisibility(View.GONE);
        String reason = error instanceof FirebaseFirestoreException
                && ((FirebaseFirestoreException) error).getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED
                ? "Permission denied. Sign in with a maintenance staff account and check the Firestore security rules."
                : messageOf(error);
        if (latestTickets.isEmpty()) {
            layoutEmptyState.setVisibility(View.VISIBLE);
            btnAddSamples.setVisibility(View.GONE);
            tvEmptyMessage.setText("Couldn't load tickets.\n" + reason);
        } else {
            toast("Live updates stopped: " + reason);
        }
    }

    private void showSortDialog() {
        TicketSorter.SortMode[] modes = TicketSorter.SortMode.values();
        String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) {
            labels[i] = modes[i].getDescription();
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Sort tickets by")
                .setSingleChoiceItems(labels, sortMode.ordinal(), (dialog, which) -> {
                    sortMode = modes[which];
                    updateSortLabels();
                    renderQueue(true);
                    dialog.dismiss();
                })
                .show();
    }

    private void updateSortLabels() {
        tvSortLabel.setText("≡  Sort: " + sortMode.getPillLabel());
        tvSectionTitle.setText(sortMode.getSectionTitle());
    }

    // ---- FR4.2: status updates -----------------------------------------------------------------

    @Override
    public void onPrimaryAction(@NonNull Ticket ticket) {
        TicketStatus current = ticket.getStatus();
        if (!current.canStaffAdvance()) {
            return;
        }
        if (current.requiresProofPhoto()) {
            chooseProofPhotoSource(ticket);
            return;
        }
        TicketStatus next = current.next();
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(next == TicketStatus.DISPATCHED ? "Accept & dispatch?" : "Start repair?")
                .setMessage("Ticket #" + ticket.getDisplayCode() + " at " + ticket.getLocationTitle()
                        + " will move from " + current.getLabel() + " to " + next.getLabel()
                        + ". The student who reported it will be notified.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(next == TicketStatus.DISPATCHED ? "Accept" : "Start",
                        (dialog, which) -> advanceStatus(ticket, current, next))
                .show();
    }

    private void advanceStatus(Ticket ticket, TicketStatus current, TicketStatus next) {
        String ticketId = ticket.getId();
        adapter.setBusy(ticketId, true);
        repository.advanceStatus(ticketId, current, staffUid, staffName, new TicketRepository.Callback() {
            @Override
            public void onSuccess() {
                adapter.setBusy(ticketId, false);
                toast("Ticket #" + ticket.getDisplayCode() + " is now " + next.getLabel() + ".");
            }

            @Override
            public void onFailure(@NonNull Exception error) {
                adapter.setBusy(ticketId, false);
                toast("Update failed: " + messageOf(error));
            }
        });
    }

    private void chooseProofPhotoSource(Ticket ticket) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Upload proof of repair")
                .setItems(new String[]{"Take photo", "Choose from gallery"}, (dialog, which) -> {
                    proofTicketId = ticket.getId();
                    if (which == 0) {
                        launchCamera(ticket.getId());
                    } else {
                        pickPhotoLauncher.launch(new PickVisualMediaRequest.Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                                .build());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void launchCamera(String ticketId) {
        try {
            Context ctx = requireContext();
            File folder = new File(ctx.getCacheDir(), "proof_photos");
            if (!folder.exists() && !folder.mkdirs()) {
                throw new IOException("Cannot create photo folder");
            }
            File photoFile = new File(folder, "proof_" + ticketId + ".jpg");
            cameraPhotoUri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", photoFile);
            takePhotoLauncher.launch(cameraPhotoUri);
        } catch (IOException | IllegalArgumentException | ActivityNotFoundException e) {
            clearPendingProof();
            toast("Can't open the camera: " + messageOf(e));
        }
    }

    private void uploadProofPhoto(@NonNull Uri photoUri) {
        String ticketId = proofTicketId;
        clearPendingProof();
        if (ticketId == null) {
            return;
        }
        adapter.setBusy(ticketId, true);
        toast("Uploading proof photo…");

        Context appContext = requireContext().getApplicationContext();
        imageExecutor.execute(() -> {
            try {
                // Compress off the main thread (NFR 1), then upload + update the ticket.
                byte[] jpeg = ImageCompressor.compressForUpload(appContext.getContentResolver(), photoUri);
                mainHandler.post(() -> repository.completeWithProof(ticketId, jpeg, staffUid, staffName,
                        new TicketRepository.Callback() {
                            @Override
                            public void onSuccess() {
                                adapter.setBusy(ticketId, false);
                                toast("Proof uploaded. The ticket is now waiting for student verification.");
                            }

                            @Override
                            public void onFailure(@NonNull Exception error) {
                                adapter.setBusy(ticketId, false);
                                toast("Upload failed: " + messageOf(error));
                            }
                        }));
            } catch (IOException e) {
                mainHandler.post(() -> {
                    adapter.setBusy(ticketId, false);
                    toast("Couldn't read the photo: " + messageOf(e));
                });
            }
        });
    }

    private void clearPendingProof() {
        proofTicketId = null;
        cameraPhotoUri = null;
    }

    // ---- Ticket details ------------------------------------------------------------------------

    @Override
    public void onViewDetails(@NonNull Ticket t) {
        StringBuilder sb = new StringBuilder();
        appendLine(sb, "Location", t.getFullLocation());
        appendLine(sb, "Issue", t.getIssueLabel());
        appendLine(sb, "AI severity", TicketAdapter.severityChipText(t).replace("⚡ ", "").replace("⚙ ", ""));
        appendLine(sb, "Status", t.getStatus().getLabel());
        appendLine(sb, "Reported", formatTime(t.getCreatedAt()));
        if (!TextUtils.isEmpty(t.getAssignedStaffName())) appendLine(sb, "Assigned to", t.getAssignedStaffName());
        if (t.getDispatchedAt() != null) appendLine(sb, "Dispatched", formatTime(t.getDispatchedAt()));
        if (t.getRepairStartedAt() != null) appendLine(sb, "Repair started", formatTime(t.getRepairStartedAt()));
        if (t.getCompletedAt() != null) appendLine(sb, "Completed", formatTime(t.getCompletedAt()));
        if (!TextUtils.isEmpty(t.getDescription())) sb.append("\n“").append(t.getDescription().trim()).append("”");

        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Ticket #" + t.getDisplayCode())
                .setMessage(sb.toString().trim())
                .setPositiveButton("Close", null);
        if (isWebUrl(t.getPhotoUrl())) {
            dialog.setNeutralButton("Reporter photo", (d, w) -> openUrl(t.getPhotoUrl()));
        }
        if (isWebUrl(t.getProofPhotoUrl())) {
            dialog.setNegativeButton("Proof photo", (d, w) -> openUrl(t.getProofPhotoUrl()));
        }
        dialog.show();
    }

    private static void appendLine(StringBuilder sb, String label, String value) {
        sb.append(label).append(": ").append(value).append('\n');
    }

    private static String formatTime(@Nullable Date date) {
        if (date == null) return "–";
        String clock = new SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(date);
        return clock + " (" + TicketAdapter.formatDuration(System.currentTimeMillis() - date.getTime()) + " ago)";
    }

    private static boolean isWebUrl(@Nullable String url) {
        return url != null && (url.startsWith("https://") || url.startsWith("http://"));
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            toast("No app available to open the photo.");
        }
    }

    // ---- Staff identity, shift and testing helpers -------------------------------------------

    private void loadStaffIdentity() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return; // not signed in yet (placeholder login): actions are recorded as "Maintenance Staff"
        }
        staffUid = user.getUid();
        if (!TextUtils.isEmpty(user.getEmail())) {
            staffName = user.getEmail();
        }
        // Prefer the full name saved at registration (users/{uid}.fullName, Module 1).
        FirebaseFirestore.getInstance().collection("users").document(staffUid).get()
                .addOnSuccessListener(doc -> {
                    Object fullName = doc.get("fullName");
                    if (fullName != null && !fullName.toString().trim().isEmpty()) {
                        staffName = fullName.toString().trim();
                    }
                });
    }

    private void confirmEndShift() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("End shift?")
                .setMessage("You will be signed out of the operations dashboard.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Sign out", (dialog, which) -> {
                    // When Module 1 is merged, LoginScreen.logout(activity) can replace these lines.
                    FirebaseAuth.getInstance().signOut();
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).loadFragment(new LoginScreen(), false);
                    }
                })
                .show();
    }

    private void addSampleTickets() {
        btnAddSamples.setEnabled(false);
        // Samples are "reported by" you, so you can also test FR4.3 notifications on one phone.
        String reporter = staffUid.isEmpty() ? "demo-student" : staffUid;
        repository.addSampleTickets(reporter, new TicketRepository.Callback() {
            @Override
            public void onSuccess() {
                if (btnAddSamples != null) btnAddSamples.setEnabled(true);
                toast("Sample tickets added.");
            }

            @Override
            public void onFailure(@NonNull Exception error) {
                if (btnAddSamples != null) btnAddSamples.setEnabled(true);
                toast("Couldn't add sample tickets: " + messageOf(error));
            }
        });
    }

    private boolean isDebugBuild() {
        return (requireContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    private void toast(String message) {
        if (isAdded()) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
        }
    }

    private static String messageOf(Exception e) {
        String message = e.getLocalizedMessage();
        return message != null ? message : e.getClass().getSimpleName();
    }
}
