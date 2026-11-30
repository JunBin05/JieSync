package my.edu.um.jiesync.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputLayout;
import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;

public class LoginScreen extends Fragment {

    private enum UserRole { COMMUNITY, OPERATIONS }
    private UserRole selectedRole = UserRole.COMMUNITY;

    private MaterialButton btnRoleCommunity;
    private MaterialButton btnRoleOperations;
    private TextInputLayout tilEmail;
    private TextView tvRegister;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_login, container, false);

        btnRoleCommunity = view.findViewById(R.id.btn_role_community);
        btnRoleOperations = view.findViewById(R.id.btn_role_operations);
        tilEmail = view.findViewById(R.id.til_email);
        tvRegister = view.findViewById(R.id.tv_register);
        Button btnLogin = view.findViewById(R.id.btn_login);
        TextView tvForgot = view.findViewById(R.id.tv_forgot_password);

        // Apply initial Apple-style segmented control state & role-aware hints
        updateRoleUI();

        // Tactile spring feedback & subtle entrance choreography
        UiMotion.attachSpringPress(btnRoleCommunity, btnRoleOperations, btnLogin, tvForgot, tvRegister);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.login_content_root));

        if (tvRegister != null) {
            tvRegister.setOnClickListener(v -> {
                String msg = (selectedRole == UserRole.COMMUNITY)
                        ? "Use your @siswa.um.edu.my email to create a JieSync account."
                        : "Contact JPPHB Facilities Office to activate your maintenance account.";
                GlassBanner.show(getActivity(), msg);
            });
        }

        if (tvForgot != null) {
            tvForgot.setOnClickListener(v -> GlassBanner.show(
                    getActivity(),
                    "Reset link will be sent to your UM email"
            ));
        }

        // Tap UM Resident Role
        if (btnRoleCommunity != null) {
            btnRoleCommunity.setOnClickListener(v -> {
                selectedRole = UserRole.COMMUNITY;
                updateRoleUI();
            });
        }

        // Tap Maintenance Staff Role
        if (btnRoleOperations != null) {
            btnRoleOperations.setOnClickListener(v -> {
                selectedRole = UserRole.OPERATIONS;
                updateRoleUI();
            });
        }

        // Tap Log In Button -> Routes based on selected role
        if (btnLogin != null) {
            btnLogin.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    MainActivity activity = (MainActivity) getActivity();
                    if (selectedRole == UserRole.COMMUNITY) {
                        GlassBanner.show(activity, "Welcome back • UM Resident");
                        activity.loadFragment(new HeatmapScreen());
                    } else if (selectedRole == UserRole.OPERATIONS) {
                        GlassBanner.show(activity, "Welcome back • Maintenance Staff");
                        activity.loadFragment(new OperationsQueueScreen());
                    }
                }
            });
        }

        return view;
    }

    private void updateRoleUI() {
        int activeBg = resolveThemeColor(com.google.android.material.R.attr.colorSurface);
        int activeText = resolveThemeColor(android.R.attr.textColorPrimary);
        int inactiveText = resolveThemeColor(android.R.attr.textColorSecondary);

        boolean isResident = (selectedRole == UserRole.COMMUNITY);
        applySegmentStyle(btnRoleCommunity, isResident, activeBg, activeText, inactiveText);
        applySegmentStyle(btnRoleOperations, !isResident, activeBg, activeText, inactiveText);

        if (tilEmail != null) {
            tilEmail.setHint(getString(isResident ? R.string.hint_email : R.string.hint_email_staff));
        }

        if (tvRegister != null) {
            String fullText = getString(isResident ? R.string.hint_register : R.string.hint_register_staff);
            String accentPart = isResident ? "Register with Siswamail" : "Contact JPPHB Admin";
            int start = fullText.indexOf(accentPart);
            if (start >= 0) {
                SpannableString spannable = new SpannableString(fullText);
                int primaryColor = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
                spannable.setSpan(new ForegroundColorSpan(primaryColor), start, start + accentPart.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                spannable.setSpan(new StyleSpan(Typeface.BOLD), start, start + accentPart.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                tvRegister.setText(spannable);
            } else {
                tvRegister.setText(fullText);
            }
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
        TypedValue typedValue = new TypedValue();
        requireContext().getTheme().resolveAttribute(attr, typedValue, true);
        return typedValue.data;
    }
}
