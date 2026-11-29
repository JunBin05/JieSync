package my.edu.um.jiesync.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;

public class LoginScreen extends Fragment {

    public static final String ROLE_STUDENT = "STUDENT";
    public static final String ROLE_STAFF = "STAFF";
    public static final String ROLE_ADMIN = "ADMIN";

    public static final String PREFS_NAME = "JieSyncSession";
    public static final String KEY_UID = "uid";
    public static final String KEY_EMAIL = "email";
    public static final String KEY_FULL_NAME = "fullName";
    public static final String KEY_ROLE = "role";
    public static final String KEY_DEFAULT_ZONE = "defaultZone";
    public static final String KEY_WATER_SAVED = "waterSavedLiters";
    public static final String KEY_REPORTS_COUNT = "reportsCount";
    public static final String KEY_VERIFICATIONS_COUNT = "verificationsCount";

    private static final boolean STRICT_UM_DOMAIN_ONLY = true;

    private enum ToggleGroup { COMMUNITY, OPERATIONS }
    private ToggleGroup selectedGroup = ToggleGroup.COMMUNITY;
    private boolean isRegisterMode = false;

    private FirebaseAuth mAuth;
    private FirebaseFirestore db;

    private MaterialButton btnRoleCommunity;
    private MaterialButton btnRoleOperations;
    private MaterialButton btnLogin;
    private TextInputLayout tilFullName;
    private TextInputLayout tilDefaultZone;
    private TextInputLayout tilEmail;
    private TextInputLayout tilPassword;
    private TextInputEditText etFullName;
    private TextInputEditText etDefaultZone;
    private TextInputEditText etEmail;
    private TextInputEditText etPassword;
    private TextView tvForgotPassword;
    private TextView tvRegister;
    private ProgressBar progressLogin;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_login, container, false);

        mAuth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();

        setBottomNavVisibility(View.GONE);

        bindViews(view);
        setupListeners();

        FirebaseUser currentUser = mAuth.getCurrentUser();
        if (currentUser != null) {
            setLoading(true);
            fetchUserProfileAndRoute(currentUser.getUid(), currentUser.getEmail());
        }

        return view;
    }

    private void bindViews(View view) {
        btnRoleCommunity = view.findViewById(R.id.btn_role_community);
        btnRoleOperations = view.findViewById(R.id.btn_role_operations);
        btnLogin = view.findViewById(R.id.btn_login);
        tilFullName = view.findViewById(R.id.til_full_name);
        tilDefaultZone = view.findViewById(R.id.til_default_zone);
        tilEmail = view.findViewById(R.id.til_email);
        tilPassword = view.findViewById(R.id.til_password);
        etFullName = view.findViewById(R.id.et_full_name);
        etDefaultZone = view.findViewById(R.id.et_default_zone);
        etEmail = view.findViewById(R.id.et_email);
        etPassword = view.findViewById(R.id.et_password);
        tvForgotPassword = view.findViewById(R.id.tv_forgot_password);
        tvRegister = view.findViewById(R.id.tv_register);
        progressLogin = view.findViewById(R.id.progress_login);
    }

    private void setupListeners() {
        if (btnRoleCommunity != null) {
            btnRoleCommunity.setOnClickListener(v -> {
                selectedGroup = ToggleGroup.COMMUNITY;
                updateRoleUI();
            });
        }

        if (btnRoleOperations != null) {
            btnRoleOperations.setOnClickListener(v -> {
                selectedGroup = ToggleGroup.OPERATIONS;
                updateRoleUI();
            });
        }

        if (tvRegister != null) {
            tvRegister.setOnClickListener(v -> toggleAuthMode());
        }

        if (tvForgotPassword != null) {
            tvForgotPassword.setOnClickListener(v -> handleForgotPassword());
        }

        if (btnLogin != null) {
            btnLogin.setOnClickListener(v -> {
                if (isRegisterMode) {
                    handleRegistration();
                } else {
                    handleLogin();
                }
            });
        }
    }

    private void toggleAuthMode() {
        isRegisterMode = !isRegisterMode;
        clearErrors();

        if (isRegisterMode) {
            if (tilFullName != null) tilFullName.setVisibility(View.VISIBLE);
            if (tilDefaultZone != null) tilDefaultZone.setVisibility(View.VISIBLE);
            if (tvForgotPassword != null) tvForgotPassword.setVisibility(View.GONE);
            if (btnLogin != null) btnLogin.setText("Create Account");
            if (tvRegister != null) tvRegister.setText("Already have an account? Log In");
        } else {
            if (tilFullName != null) tilFullName.setVisibility(View.GONE);
            if (tilDefaultZone != null) tilDefaultZone.setVisibility(View.GONE);
            if (tvForgotPassword != null) tvForgotPassword.setVisibility(View.VISIBLE);
            if (btnLogin != null) btnLogin.setText(R.string.action_login);
            if (tvRegister != null) tvRegister.setText(R.string.hint_register);
        }
    }

    private void handleLogin() {
        clearErrors();
        String email = getTrimmedText(etEmail).toLowerCase(Locale.ROOT);
        String password = getTrimmedText(etPassword);

        if (!validateCredentials(email, password)) return;

        setLoading(true);
        mAuth.signInWithEmailAndPassword(email, password)
                .addOnSuccessListener(authResult -> {
                    FirebaseUser user = authResult.getUser();
                    if (user != null) {
                        fetchUserProfileAndRoute(user.getUid(), email);
                    } else {
                        setLoading(false);
                        showToast("Authentication failed. Please try again.");
                    }
                })
                .addOnFailureListener(e -> {
                    setLoading(false);
                    showToast("Login failed: " + e.getLocalizedMessage());
                });
    }

    private void handleRegistration() {
        clearErrors();
        String fullName = getTrimmedText(etFullName);
        String defaultZone = getTrimmedText(etDefaultZone).toUpperCase(Locale.ROOT);
        String email = getTrimmedText(etEmail).toLowerCase(Locale.ROOT);
        String password = getTrimmedText(etPassword);

        if (TextUtils.isEmpty(fullName)) {
            if (tilFullName != null) tilFullName.setError("Full name is required");
            return;
        }
        if (TextUtils.isEmpty(defaultZone)) {
            defaultZone = "KK12";
        }
        if (!validateCredentials(email, password)) return;

        if (selectedGroup == ToggleGroup.COMMUNITY && !email.endsWith("@siswa.um.edu.my") && !email.endsWith("@um.edu.my")) {
            if (tilEmail != null) tilEmail.setError("Use your @siswa.um.edu.my or @um.edu.my email");
            return;
        }
        if (selectedGroup == ToggleGroup.OPERATIONS && STRICT_UM_DOMAIN_ONLY && !email.endsWith("@um.edu.my")) {
            if (tilEmail != null) tilEmail.setError("Operations/JPPHB staff must register with @um.edu.my");
            return;
        }

        final String assignedRole = (selectedGroup == ToggleGroup.OPERATIONS) ? ROLE_STAFF : ROLE_STUDENT;
        final String finalZone = defaultZone;

        setLoading(true);
        mAuth.createUserWithEmailAndPassword(email, password)
                .addOnSuccessListener(authResult -> {
                    FirebaseUser firebaseUser = authResult.getUser();
                    if (firebaseUser == null) {
                        setLoading(false);
                        showToast("Registration failed. Please try again.");
                        return;
                    }

                    String uid = firebaseUser.getUid();
                    Map<String, Object> userDoc = new HashMap<>();
                    userDoc.put(KEY_UID, uid);
                    userDoc.put(KEY_EMAIL, email);
                    userDoc.put(KEY_FULL_NAME, fullName);
                    userDoc.put(KEY_ROLE, assignedRole);
                    userDoc.put(KEY_DEFAULT_ZONE, finalZone);
                    userDoc.put(KEY_WATER_SAVED, 0.0);
                    userDoc.put(KEY_REPORTS_COUNT, 0);
                    userDoc.put(KEY_VERIFICATIONS_COUNT, 0);
                    userDoc.put("createdAt", Timestamp.now());

                    db.collection("users").document(uid)
                            .set(userDoc)
                            .addOnSuccessListener(unused -> {
                                saveSessionToPrefs(uid, email, fullName, assignedRole, finalZone, 0.0, 0, 0);
                                setLoading(false);
                                routeByRole(assignedRole);
                            })
                            .addOnFailureListener(e -> {
                                setLoading(false);
                                showToast("Failed to save user profile: " + e.getLocalizedMessage());
                            });
                })
                .addOnFailureListener(e -> {
                    setLoading(false);
                    showToast("Registration failed: " + e.getLocalizedMessage());
                });
    }

    private void handleForgotPassword() {
        clearErrors();
        String email = getTrimmedText(etEmail).toLowerCase(Locale.ROOT);
        if (TextUtils.isEmpty(email) || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            if (tilEmail != null) tilEmail.setError("Enter your registered UM email first");
            return;
        }

        setLoading(true);
        mAuth.sendPasswordResetEmail(email)
                .addOnSuccessListener(unused -> {
                    setLoading(false);
                    showToast("Password reset link sent to " + email);
                })
                .addOnFailureListener(e -> {
                    setLoading(false);
                    showToast("Reset failed: " + e.getLocalizedMessage());
                });
    }

    private void fetchUserProfileAndRoute(String uid, @Nullable String fallbackEmail) {
        db.collection("users").document(uid).get()
                .addOnSuccessListener(snapshot -> {
                    setLoading(false);
                    if (snapshot.exists()) {
                        String email = getStringOrDefault(snapshot, KEY_EMAIL, fallbackEmail != null ? fallbackEmail : "");
                        String fullName = getStringOrDefault(snapshot, KEY_FULL_NAME, "UM User");
                        String role = getStringOrDefault(snapshot, KEY_ROLE, ROLE_STUDENT).toUpperCase(Locale.ROOT);
                        String defaultZone = getStringOrDefault(snapshot, KEY_DEFAULT_ZONE, "KK12");

                        double waterSaved = snapshot.getDouble(KEY_WATER_SAVED) != null ? snapshot.getDouble(KEY_WATER_SAVED) : 0.0;
                        Long reportsLong = snapshot.getLong(KEY_REPORTS_COUNT);
                        Long verifLong = snapshot.getLong(KEY_VERIFICATIONS_COUNT);
                        int reportsCount = reportsLong != null ? reportsLong.intValue() : 0;
                        int verificationsCount = verifLong != null ? verifLong.intValue() : 0;

                        if (selectedGroup == ToggleGroup.OPERATIONS && ROLE_STUDENT.equals(role)) {
                            showToast("Access denied: Account is registered as Student.");
                            mAuth.signOut();
                            return;
                        }

                        saveSessionToPrefs(uid, email, fullName, role, defaultZone, waterSaved, reportsCount, verificationsCount);
                        routeByRole(role);
                    } else {
                        String inferredRole = (fallbackEmail != null && fallbackEmail.endsWith("@um.edu.my"))
                                ? ROLE_STAFF : ROLE_STUDENT;
                        saveSessionToPrefs(uid, fallbackEmail != null ? fallbackEmail : "", "UM User", inferredRole, "KK12", 0.0, 0, 0);
                        routeByRole(inferredRole);
                    }
                })
                .addOnFailureListener(e -> {
                    setLoading(false);
                    showToast("Failed to load user role: " + e.getLocalizedMessage());
                });
    }

    private void routeByRole(String role) {
        if (!(getActivity() instanceof MainActivity)) return;
        MainActivity activity = (MainActivity) getActivity();

        if (ROLE_STAFF.equals(role)) {
            setBottomNavVisibility(View.GONE);
            showToast("Logged in as Maintenance Staff / JPPHB Contractor");
            activity.loadFragment(new OperationsQueueScreen(), false);
        } else if (ROLE_ADMIN.equals(role)) {
            setBottomNavVisibility(View.VISIBLE);
            showToast("Logged in as System Administrator");
            activity.loadFragment(new OperationsQueueScreen(), false);
        } else {
            setBottomNavVisibility(View.VISIBLE);
            showToast("Logged in as UM Student");
            activity.loadFragment(new HeatmapScreen(), false);
        }
    }

    private boolean validateCredentials(String email, String password) {
        boolean isValid = true;

        if (TextUtils.isEmpty(email) || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            if (tilEmail != null) tilEmail.setError("Enter a valid email address");
            isValid = false;
        } else if (STRICT_UM_DOMAIN_ONLY
                && !email.endsWith("@siswa.um.edu.my")
                && !email.endsWith("@um.edu.my")) {
            if (tilEmail != null) tilEmail.setError("Please use a valid UM email (@siswa.um.edu.my or @um.edu.my)");
            isValid = false;
        }

        if (TextUtils.isEmpty(password) || password.length() < 6) {
            if (tilPassword != null) tilPassword.setError("Password must be at least 6 characters");
            isValid = false;
        }

        return isValid;
    }

    private void saveSessionToPrefs(String uid, String email, String fullName, String role,
                                    String defaultZone, double waterSaved, int reportsCount, int verificationsCount) {
        if (!isAdded()) return;
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_UID, uid)
                .putString(KEY_EMAIL, email)
                .putString(KEY_FULL_NAME, fullName)
                .putString(KEY_ROLE, role)
                .putString(KEY_DEFAULT_ZONE, defaultZone)
                .putFloat(KEY_WATER_SAVED, (float) waterSaved)
                .putInt(KEY_REPORTS_COUNT, reportsCount)
                .putInt(KEY_VERIFICATIONS_COUNT, verificationsCount)
                .apply();
    }

    public static String getCurrentUserId(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_UID, "");
    }

    public static String getCurrentUserRole(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_ROLE, ROLE_STUDENT);
    }

    public static void logout(MainActivity activity) {
        FirebaseAuth.getInstance().signOut();
        activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply();
        BottomNavigationView bottomNav = activity.findViewById(R.id.bottom_navigation);
        if (bottomNav != null) {
            bottomNav.setVisibility(View.GONE);
        }
        activity.loadFragment(new LoginScreen(), false);
    }

    private void setBottomNavVisibility(int visibility) {
        if (getActivity() != null) {
            BottomNavigationView bottomNav = getActivity().findViewById(R.id.bottom_navigation);
            if (bottomNav != null) {
                bottomNav.setVisibility(visibility);
            }
        }
    }

    private void setLoading(boolean loading) {
        if (progressLogin != null) {
            progressLogin.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        if (btnLogin != null) {
            btnLogin.setEnabled(!loading);
        }
    }

    private void clearErrors() {
        if (tilFullName != null) tilFullName.setError(null);
        if (tilDefaultZone != null) tilDefaultZone.setError(null);
        if (tilEmail != null) tilEmail.setError(null);
        if (tilPassword != null) tilPassword.setError(null);
    }

    private String getTrimmedText(@Nullable TextInputEditText editText) {
        if (editText == null || editText.getText() == null) return "";
        return editText.getText().toString().trim();
    }

    private String getStringOrDefault(DocumentSnapshot snapshot, String key, String defaultValue) {
        String val = snapshot.getString(key);
        return (val != null && !val.isEmpty()) ? val : defaultValue;
    }

    private void showToast(String message) {
        if (isAdded()) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
        }
    }

    private void updateRoleUI() {
        if (!isAdded()) return;
        int cobaltBlue = ContextCompat.getColor(requireContext(), R.color.cobalt_blue);
        int slateGray = ContextCompat.getColor(requireContext(), R.color.slate_gray);
        int pureWhite = ContextCompat.getColor(requireContext(), R.color.pure_white);

        if (selectedGroup == ToggleGroup.COMMUNITY) {
            if (btnRoleCommunity != null) {
                btnRoleCommunity.setBackgroundTintList(ColorStateList.valueOf(cobaltBlue));
                btnRoleCommunity.setTextColor(pureWhite);
            }
            if (btnRoleOperations != null) {
                btnRoleOperations.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
                btnRoleOperations.setTextColor(slateGray);
            }
        } else {
            if (btnRoleOperations != null) {
                btnRoleOperations.setBackgroundTintList(ColorStateList.valueOf(cobaltBlue));
                btnRoleOperations.setTextColor(pureWhite);
            }
            if (btnRoleCommunity != null) {
                btnRoleCommunity.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
                btnRoleCommunity.setTextColor(slateGray);
            }
        }
    }
}