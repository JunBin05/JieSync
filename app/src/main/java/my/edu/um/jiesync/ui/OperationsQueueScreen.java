package my.edu.um.jiesync.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;

public class OperationsQueueScreen extends Fragment {

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_operations_queue, container, false);

        Button btnAccept = view.findViewById(R.id.btn_accept_dispatch);
        Button btnViewDetails = view.findViewById(R.id.btn_view_details);
        View btnSort = view.findViewById(R.id.btn_sort_urgent);
        View tabMap = view.findViewById(R.id.tab_ops_map);
        View tabStaffShift = view.findViewById(R.id.tab_ops_shift);

        UiMotion.attachSpringPress(btnAccept, btnViewDetails, btnSort, tabMap, tabStaffShift);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.ops_content_root));

        // Accept & Dispatch -> simulates assigning technician
        if (btnAccept != null) {
            btnAccept.setOnClickListener(v -> GlassBanner.show(
                    getActivity(),
                    "Dispatched • Technician assigned to KK10 Block B"
            ));
        }

        // View Details -> shows ticket metadata
        if (btnViewDetails != null) {
            btnViewDetails.setOnClickListener(v -> GlassBanner.show(
                    getActivity(),
                    "Ticket #JS-1042 • Urgent overflow at KK10 Block B"
            ));
        }

        if (btnSort != null) {
            btnSort.setOnClickListener(v -> GlassBanner.show(
                    getActivity(),
                    "Sorted by AI severity & shortest SLA"
            ));
        }

        if (tabMap != null) {
            tabMap.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).loadFragment(new HeatmapScreen());
                }
            });
        }

        // Tapping Staff Shift / Sign Out signs out of Firebase Auth and returns to Login
        if (tabStaffShift != null) {
            tabStaffShift.setOnClickListener(v -> {
                GlassBanner.show(getActivity(), "Signed out • Shift ended");
                if (getActivity() instanceof MainActivity) {
                    LoginScreen.logout((MainActivity) getActivity());
                }
            });
        }

        return view;
    }
}
