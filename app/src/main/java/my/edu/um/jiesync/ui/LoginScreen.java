package my.edu.um.jiesync.ui;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.transition.TransitionManager;
import android.util.Patterns;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseAuthWeakPasswordException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.DataManager;
import my.edu.um.jiesync.notifications.PushTokenManager;

public class LoginScreen extends Fragment {

    public static final String ROLE_STUDENT = "STUDENT";
    public static final String ROLE_STAFF = "STAFF";
    public static final String ROLE_ADMIN = "ADMIN";

    public static final String PREFS_NAME = "JieSyncSession";

    /**
     * KI-12: true from the moment Sign Out is tapped until FirebaseAuth.signOut() has actually run.
     * The FCM token is deleted first (the rules need the user still signed in), so for up to a second
     * the old user is still "current". Without this flag the new Login screen saw that user, auto-routed
     * back to the home screen and was then left signed out (PERMISSION_DENIED on every read).
     */
    private static volatile boolean signOutInProgress = false;
    public static final String KEY_UID = "uid";
    public static final String KEY_EMAIL = "email";
    public static final String KEY_FULL_NAME = "fullName";
    public static final String KEY_ROLE = "role";
    public static final String KEY_FACULTY = "faculty";
    public static final String KEY_RESIDENTIAL_COLLEGE = "residentialCollege";
    public static final String KEY_DEFAULT_ZONE = "defaultZone";
    public static final String KEY_XP = "xp";
    public static final String KEY_WATER_SAVED = "waterSavedLiters";
    public static final String KEY_REPORTS_COUNT = "reportsCount";
    public static final String KEY_VERIFICATIONS_COUNT = "verificationsCount";

    public static final String COLLEGE_OFF_CAMPUS = "OFF_CAMPUS";

    private static final String[][] UM_FACULTIES = {
            {"FSKTM", "FSKTM — Computer Science & IT"},
            {"ENG", "Faculty of Engineering"},
            {"SCIENCE", "Faculty of Science"},
            {"FPE", "Faculty of Business & Economics"},
            {"MED", "Faculty of Medicine"},
            {"LAW", "Faculty of Law"},
            {"FASS", "Faculty of Arts & Social Sciences"},
            {"EDU", "Faculty of Education"},
            {"FBE", "Faculty of Built Environment"},
            {"PHARM", "Faculty of Pharmacy"},
            {"DENT", "Faculty of Dentistry"},
            {"FLL", "Faculty of Languages & Linguistics"},
            {"FCA", "Faculty of Creative Arts"},
            {"API", "Academy of Islamic Studies"},
            {"APM", "Academy of Malay Studies"},
            {"IAS", "Institute for Advanced Studies (IAS)"}
    };

    private static final String[][] UM_COLLEGES = {
            {COLLEGE_OFF_CAMPUS, "Off-Campus / Non-Resident (Renting Outside)"},
            {"KK1", "KK1 — Tuanku Abdul Rahman"},
            {"KK2", "KK2 — Tuanku Bahiyah"},
            {"KK3", "KK3 — Tuanku Kurshiah"},
            {"KK4", "KK4 — Bestari"},
            {"KK5", "KK5 — Dayasari"},
            {"KK6", "KK6 — Ibnu Sina"},
            {"KK7", "KK7 — Za'ba"},
            {"KK8", "KK8 — Kinabalu"},
            {"KK9", "KK9 — Tun Syed Zahiruddin"},
            {"KK10", "KK10 — Tun Ahmad Zaidi"},
            {"KK11", "KK11 — Ungku Aziz"},
            {"KK12", "KK12 — Raja Dr. Nazrin Shah"},
            {"KK13", "KK13 — Kolej Kediaman Ketiga Belas"},
            {"IH", "International House (IH)"}
    };

    private static final boolean STRICT_UM_DOMAIN_ONLY = true;

    private enum ToggleGroup { COMMUNITY, OPERATIONS }
    private ToggleGroup selectedGroup = ToggleGroup.COMMUNITY;
    private boolean isRegisterMode = false;

    private String selectedFacultyCode = "";
    private String selectedCollegeCode = "";

    private FirebaseAuth mAuth;
    private FirebaseFirestore db;

    private ViewGroup cardLoginForm;
    private View cardLoginError;
    private TextView tvLoginError;
    private MaterialButton btnRoleCommunity;
    private MaterialButton btnRoleOperations;
    private MaterialButton btnLogin;
    private TextInputLayout tilFullName;
    private TextInputLayout tilFaculty;
    private TextInputLayout tilDefaultZone;
    private TextInputLayout tilEmail;
    private TextInputLayout tilPassword;
    private TextInputEditText etFullName;
    private TextInputEditText etFaculty;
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

        bindViews(view);
        updateRoleUI();
        setupListeners();

        // Tactile spring feedback & subtle entrance choreography
        UiMotion.attachSpringPress(btnRoleCommunity, btnRoleOperations, btnLogin, tvForgotPassword, tvRegister);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.login_content_root));

        FirebaseUser currentUser = mAuth.getCurrentUser();
        if (currentUser != null && !signOutInProgress) {
            setLoading(true);
            fetchUserProfileAndRoute(currentUser.getUid(), currentUser.getEmail());
        }

        return view;
    }

    private void bindViews(View view) {
        cardLoginForm = view.findViewById(R.id.card_login_form);
        cardLoginError = view.findViewById(R.id.card_login_error);
        tvLoginError = view.findViewById(R.id.tv_login_error);
        btnRoleCommunity = view.findViewById(R.id.btn_role_community);
        btnRoleOperations = view.findViewById(R.id.btn_role_operations);
        btnLogin = view.findViewById(R.id.btn_login);
        tilFullName = view.findViewById(R.id.til_full_name);
        tilFaculty = view.findViewById(R.id.til_faculty);
        tilDefaultZone = view.findViewById(R.id.til_default_zone);
        tilEmail = view.findViewById(R.id.til_email);
        tilPassword = view.findViewById(R.id.til_password);
        etFullName = view.findViewById(R.id.et_full_name);
        etFaculty = view.findViewById(R.id.et_faculty);
        etDefaultZone = view.findViewById(R.id.et_default_zone);
        etEmail = view.findViewById(R.id.et_email);
        etPassword = view.findViewById(R.id.et_password);
        tvForgotPassword = view.findViewById(R.id.tv_forgot_password);
        tvRegister = view.findViewById(R.id.tv_register);
        progressLogin = view.findViewById(R.id.progress_login);
    }

    private void setupListeners() {
        TextWatcher clearOnType = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (cardLoginError != null && cardLoginError.getVisibility() == View.VISIBLE) {
                    hideInlineError();
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        };
        if (etEmail != null) etEmail.addTextChangedListener(clearOnType);
        if (etPassword != null) etPassword.addTextChangedListener(clearOnType);
        if (etFullName != null) etFullName.addTextChangedListener(clearOnType);

        View.OnClickListener openFacultyPicker = v -> showOptionPicker(
                "Select UM Faculty / Academy",
                "Required — links your reports to your faculty's restroom health & leaderboard.",
                UM_FACULTIES,
                selectedFacultyCode,
                (code, label) -> {
                    selectedFacultyCode = code;
                    if (etFaculty != null) etFaculty.setText(label);
                    if (tilFaculty != null) tilFaculty.setError(null);
                    hideInlineError();
                }
        );
        if (etFaculty != null) etFaculty.setOnClickListener(openFacultyPicker);
        if (tilFaculty != null) tilFaculty.setEndIconOnClickListener(openFacultyPicker);

        View.OnClickListener openCollegePicker = v -> showOptionPicker(
                "Select Living College / Accommodation",
                "Renting outside campus? Pick Off-Campus — your XP still counts for Faculty & Overall.",
                UM_COLLEGES,
                selectedCollegeCode,
                (code, label) -> {
                    selectedCollegeCode = code;
                    if (etDefaultZone != null) etDefaultZone.setText(label);
                    if (tilDefaultZone != null) tilDefaultZone.setError(null);
                    hideInlineError();
                }
        );
        if (etDefaultZone != null) etDefaultZone.setOnClickListener(openCollegePicker);
        if (tilDefaultZone != null) tilDefaultZone.setEndIconOnClickListener(openCollegePicker);

        if (btnRoleCommunity != null) {
            btnRoleCommunity.setOnClickListener(v -> {
                selectedGroup = ToggleGroup.COMMUNITY;
                clearErrors();
                updateRoleUI();
            });
        }

        if (btnRoleOperations != null) {
            btnRoleOperations.setOnClickListener(v -> {
                selectedGroup = ToggleGroup.OPERATIONS;
                clearErrors();
                if (isRegisterMode) {
                    setRegisterMode(false);
                }
                updateRoleUI();
            });
        }

        if (tvRegister != null) {
            tvRegister.setOnClickListener(v -> {
                if (selectedGroup == ToggleGroup.COMMUNITY) {
                    setRegisterMode(!isRegisterMode);
                } else {
                    showBanner("Contact JPPHB Facilities Office to activate your maintenance account.");
                }
            });
        }

        if (tvForgotPassword != null) {
            tvForgotPassword.setOnClickListener(v -> handleForgotPassword());
        }

        if (btnLogin != null) {
            btnLogin.setOnClickListener(v -> {
                if (isRegisterMode && selectedGroup == ToggleGroup.COMMUNITY) {
                    handleRegistration();
                } else {
                    handleLogin();
                }
            });
        }
    }

    private void setRegisterMode(boolean register) {
        isRegisterMode = register;
        clearErrors();

        if (cardLoginForm != null) {
            TransitionManager.beginDelayedTransition(cardLoginForm);
        }

        if (tilFullName != null) tilFullName.setVisibility(register ? View.VISIBLE : View.GONE);
        if (tilFaculty != null) tilFaculty.setVisibility(register ? View.VISIBLE : View.GONE);
        if (tilDefaultZone != null) tilDefaultZone.setVisibility(register ? View.VISIBLE : View.GONE);
        if (tvForgotPassword != null) tvForgotPassword.setVisibility(register ? View.GONE : View.VISIBLE);
        if (btnLogin != null) {
            btnLogin.setText(register ? R.string.action_create_account : R.string.action_login);
        }
        updateRegisterLinkText();
    }

    private void handleLogin() {
        clearErrors();
        String email = getTrimmedText(etEmail).toLowerCase(Locale.ROOT);
        String password = getTrimmedText(etPassword);

        if (!validateCredentials(email, password)) return;

        setLoading(true);
        mAuth.signInWithEmailAndPassword(email, password)
                .addOnSuccessListener(authResult -> {
                    if (!isAdded()) return;
                    FirebaseUser user = authResult.getUser();
                    if (user != null) {
                        fetchUserProfileAndRoute(user.getUid(), email);
                    } else {
                        setLoading(false);
                        showInlineError("Authentication failed. Please try again.");
                    }
                })
                .addOnFailureListener(e -> {
                    if (!isAdded()) return;
                    setLoading(false);
                    showInlineError(formatAuthError(e, false));
                });
    }

    private void handleRegistration() {
        clearErrors();
        String fullName = getTrimmedText(etFullName);
        String email = getTrimmedText(etEmail).toLowerCase(Locale.ROOT);
        String password = getTrimmedText(etPassword);

        boolean valid = true;
        if (TextUtils.isEmpty(fullName)) {
            if (tilFullName != null) tilFullName.setError("Full name is required");
            valid = false;
        }
        if (TextUtils.isEmpty(selectedFacultyCode)) {
            if (tilFaculty != null) tilFaculty.setError("Please select your UM faculty");
            valid = false;
        }
        if (TextUtils.isEmpty(selectedCollegeCode)) {
            if (tilDefaultZone != null) tilDefaultZone.setError("Please select your living college or Off-Campus");
            valid = false;
        }
        if (!validateCredentials(email, password)) {
            valid = false;
        }
        if (!valid) {
            showInlineError("Please complete all required fields above.");
            return;
        }

        if (STRICT_UM_DOMAIN_ONLY
                && !email.endsWith("@siswa.um.edu.my")
                && !email.endsWith("@um.edu.my")) {
            if (tilEmail != null) tilEmail.setError("Use your @siswa.um.edu.my or @um.edu.my email");
            showInlineError("Registration requires a valid @siswa.um.edu.my or @um.edu.my email.");
            return;
        }

        final String assignedRole = ROLE_STUDENT;
        final String finalFaculty = selectedFacultyCode;
        final String finalCollege = selectedCollegeCode;
        // Off-Campus students default to their Faculty as primary campus zone for heatmap/reporting
        final String finalDefaultZone = COLLEGE_OFF_CAMPUS.equals(finalCollege) ? finalFaculty : finalCollege;

        setLoading(true);
        mAuth.createUserWithEmailAndPassword(email, password)
                .addOnSuccessListener(authResult -> {
                    if (!isAdded()) return;
                    FirebaseUser firebaseUser = authResult.getUser();
                    if (firebaseUser == null) {
                        setLoading(false);
                        showInlineError("Registration failed. Please try again.");
                        return;
                    }

                    String uid = firebaseUser.getUid();
                    Map<String, Object> userDoc = new HashMap<>();
                    userDoc.put(KEY_UID, uid);
                    userDoc.put(KEY_EMAIL, email);
                    userDoc.put(KEY_FULL_NAME, fullName);
                    userDoc.put(KEY_ROLE, assignedRole);
                    userDoc.put(KEY_FACULTY, finalFaculty);
                    userDoc.put(KEY_RESIDENTIAL_COLLEGE, finalCollege);
                    userDoc.put(KEY_DEFAULT_ZONE, finalDefaultZone);
                    userDoc.put(KEY_XP, 0);
                    userDoc.put(KEY_WATER_SAVED, 0.0);
                    userDoc.put(KEY_REPORTS_COUNT, 0);
                    userDoc.put(KEY_VERIFICATIONS_COUNT, 0);
                    userDoc.put("createdAt", Timestamp.now());

                    db.collection("users").document(uid)
                            .set(userDoc)
                            .addOnSuccessListener(unused -> {
                                if (!isAdded()) return;
                                saveSessionToPrefs(uid, email, fullName, assignedRole, finalFaculty, finalCollege, finalDefaultZone, 0, 0.0, 0, 0);
                                setLoading(false);
                                routeByRole(assignedRole);
                            })
                            .addOnFailureListener(e -> {
                                if (!isAdded()) return;
                                setLoading(false);
                                showInlineError("Couldn't save your profile. Please check your connection and try again.");
                            });
                })
                .addOnFailureListener(e -> {
                    if (!isAdded()) return;
                    setLoading(false);
                    showInlineError(formatAuthError(e, true));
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
                    if (!isAdded()) return;
                    setLoading(false);
                    showBanner("Password reset link sent to " + email);
                })
                .addOnFailureListener(e -> {
                    if (!isAdded()) return;
                    setLoading(false);
                    showInlineError(formatAuthError(e, false));
                });
    }

    private void fetchUserProfileAndRoute(String uid, @Nullable String fallbackEmail) {
        db.collection("users").document(uid).get()
                .addOnSuccessListener(snapshot -> {
                    if (!isAdded()) return;
                    setLoading(false);
                    if (snapshot.exists()) {
                        String email = getStringOrDefault(snapshot, KEY_EMAIL, fallbackEmail != null ? fallbackEmail : "");
                        String fullName = getStringOrDefault(snapshot, KEY_FULL_NAME, "UM User");
                        String role = getStringOrDefault(snapshot, KEY_ROLE, ROLE_STUDENT).toUpperCase(Locale.ROOT);
                        String defaultZone = getStringOrDefault(snapshot, KEY_DEFAULT_ZONE, "KK10");
                        String faculty = getStringOrDefault(snapshot, KEY_FACULTY, "");
                        String residentialCollege = getStringOrDefault(snapshot, KEY_RESIDENTIAL_COLLEGE, defaultZone);

                        double waterSaved = snapshot.getDouble(KEY_WATER_SAVED) != null ? snapshot.getDouble(KEY_WATER_SAVED) : 0.0;
                        Long reportsLong = snapshot.getLong(KEY_REPORTS_COUNT);
                        Long verifLong = snapshot.getLong(KEY_VERIFICATIONS_COUNT);
                        Long xpLong = snapshot.getLong(KEY_XP);
                        int reportsCount = reportsLong != null ? reportsLong.intValue() : 0;
                        int verificationsCount = verifLong != null ? verifLong.intValue() : 0;
                        int xp = xpLong != null ? xpLong.intValue() : (reportsCount * 10 + verificationsCount * 5);

                        if (selectedGroup == ToggleGroup.OPERATIONS && ROLE_STUDENT.equals(role)) {
                            showInlineError("Access denied: this account is registered as a UM Resident, not Maintenance Staff.");
                            mAuth.signOut();
                            return;
                        }

                        saveSessionToPrefs(uid, email, fullName, role, faculty, residentialCollege, defaultZone, xp, waterSaved, reportsCount, verificationsCount);
                        routeByRole(role);
                    } else {
                        String inferredRole = ROLE_STUDENT;
                        if (selectedGroup == ToggleGroup.OPERATIONS) {
                            showInlineError("Access denied: this account is not provisioned as Maintenance Staff.");
                            mAuth.signOut();
                            return;
                        }
                        saveSessionToPrefs(uid, fallbackEmail != null ? fallbackEmail : "", "UM User", inferredRole, "", COLLEGE_OFF_CAMPUS, "FSKTM", 0, 0.0, 0, 0);
                        routeByRole(inferredRole);
                    }
                })
                .addOnFailureListener(e -> {
                    if (!isAdded()) return;
                    setLoading(false);
                    showInlineError("Unable to load your profile right now. Please check your connection.");
                });
    }

    private void routeByRole(String role) {
        if (!(getActivity() instanceof MainActivity)) return;
        MainActivity activity = (MainActivity) getActivity();

        if (ROLE_STAFF.equals(role)) {
            showBanner("Welcome back • Maintenance Staff");
            activity.loadFragment(new OperationsQueueScreen(), false);
        } else if (ROLE_ADMIN.equals(role)) {
            showBanner("Welcome back • System Administrator");
            activity.loadFragment(new OperationsQueueScreen(), false);
        } else {
            showBanner("Welcome back • UM Resident");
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
            if (tilEmail != null) tilEmail.setError("Use a valid UM email (@siswa.um.edu.my or @um.edu.my)");
            isValid = false;
        }

        if (TextUtils.isEmpty(password) || password.length() < 6) {
            if (tilPassword != null) tilPassword.setError("Password must be at least 6 characters");
            isValid = false;
        }

        return isValid;
    }

    private void saveSessionToPrefs(String uid, String email, String fullName, String role,
                                    String faculty, String residentialCollege, String defaultZone,
                                    int xp, double waterSaved, int reportsCount, int verificationsCount) {
        if (!isAdded()) return;
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_UID, uid)
                .putString(KEY_EMAIL, email)
                .putString(KEY_FULL_NAME, fullName)
                .putString(KEY_ROLE, role)
                .putString(KEY_FACULTY, faculty)
                .putString(KEY_RESIDENTIAL_COLLEGE, residentialCollege)
                .putString(KEY_DEFAULT_ZONE, defaultZone)
                .putInt(KEY_XP, xp)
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

    public static String getCurrentUserFaculty(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_FACULTY, "");
    }

    public static String getCurrentUserCollege(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_RESIDENTIAL_COLLEGE, COLLEGE_OFF_CAMPUS);
    }

    public static void logout(MainActivity activity) {
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        String uid = currentUser != null ? currentUser.getUid() : getCurrentUserId(activity);
        signOutInProgress = true;
        activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply();
        // KI-12: pop and replace in one reordered batch, so screens on the back stack (e.g. Heatmap
        // under Verify or Profile) are not recreated and do not re-attach their Firestore listeners.
        FragmentManager fm = activity.getSupportFragmentManager();
        fm.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        activity.loadFragment(new LoginScreen(), false);
        fm.executePendingTransactions();
        DataManager.getInstance().stopListening();
        PushTokenManager.clearTokenAndSignOut(uid, () -> signOutInProgress = false);
    }

    private void setLoading(boolean loading) {
        if (progressLogin != null) {
            progressLogin.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        if (btnLogin != null) {
            btnLogin.setEnabled(!loading);
            btnLogin.setAlpha(loading ? 0.72f : 1f);
        }
    }

    private void clearErrors() {
        if (tilFullName != null) tilFullName.setError(null);
        if (tilFaculty != null) tilFaculty.setError(null);
        if (tilDefaultZone != null) tilDefaultZone.setError(null);
        if (tilEmail != null) tilEmail.setError(null);
        if (tilPassword != null) tilPassword.setError(null);
        hideInlineError();
    }

    private interface OnOptionSelected {
        void onSelected(String code, String label);
    }

    private void showOptionPicker(String title, String subtitle, String[][] options,
                                  String currentCode, OnOptionSelected callback) {
        if (!isAdded() || getActivity() == null) return;

        // Dismiss soft keyboard so it never obscures the floating sheet
        View focused = getActivity().getCurrentFocus();
        if (focused != null) {
            InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            }
            focused.clearFocus();
        }

        ViewGroup contentRoot = getActivity().findViewById(android.R.id.content);
        if (contentRoot == null) return;

        final String tag = "jiesync_login_picker";
        View existing = contentRoot.findViewWithTag(tag);
        if (existing != null) contentRoot.removeView(existing);

        FrameLayout overlay = new FrameLayout(requireContext());
        overlay.setTag(tag);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setElevation(dp(24));

        View scrim = new View(requireContext());
        scrim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.setBackgroundColor(Color.parseColor("#8A06090F"));
        scrim.setAlpha(0f);
        overlay.addView(scrim);

        LinearLayout sheet = new LinearLayout(requireContext());
        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sheetParams.setMargins(dp(12), dp(48), dp(12), dp(22));
        sheet.setLayoutParams(sheetParams);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.bg_bottom_sheet);
        sheet.setPadding(dp(20), dp(12), dp(20), dp(18));
        sheet.setClickable(true);
        sheet.setTranslationY(dp(320));
        sheet.setAlpha(0f);

        // Grab handle
        View handle = new View(requireContext());
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(40), dp(4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.bottomMargin = dp(14);
        handle.setLayoutParams(handleParams);
        handle.setBackgroundColor(resolveThemeColor(android.R.attr.textColorSecondary));
        handle.setAlpha(0.35f);
        sheet.addView(handle);

        TextView tvTitle = new TextView(requireContext());
        tvTitle.setText(title);
        tvTitle.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        sheet.addView(tvTitle);

        TextView tvSub = new TextView(requireContext());
        tvSub.setText(subtitle);
        tvSub.setTextColor(resolveThemeColor(android.R.attr.textColorSecondary));
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, dp(4), 0, dp(12));
        sheet.addView(tvSub);

        ScrollView scrollView = new ScrollView(requireContext());
        int maxListHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.48f);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxListHeight);
        scrollView.setLayoutParams(scrollParams);
        scrollView.setVerticalScrollBarEnabled(true);

        LinearLayout listContainer = new LinearLayout(requireContext());
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(listContainer);

        Runnable dismiss = () -> {
            scrim.animate().alpha(0f).setDuration(180).start();
            sheet.animate().translationY(dp(280)).alpha(0f).setDuration(200)
                    .withEndAction(() -> contentRoot.removeView(overlay))
                    .start();
        };

        int primaryColor = resolveThemeColor(androidx.appcompat.R.attr.colorPrimary);
        int textPrimary = resolveThemeColor(android.R.attr.textColorPrimary);
        int selectedPillBg = ContextCompat.getColor(requireContext(), R.color.pill_blue_bg);

        for (String[] opt : options) {
            final String code = opt[0];
            final String label = opt[1];
            boolean isSelected = code.equals(currentCode);

            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = dp(4);
            row.setLayoutParams(rowParams);
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            row.setClickable(true);
            row.setFocusable(true);
            if (isSelected) {
                row.setBackgroundColor(selectedPillBg);
            }

            TextView tvLabel = new TextView(requireContext());
            tvLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tvLabel.setText(label);
            tvLabel.setTextSize(14f);
            tvLabel.setTextColor(isSelected ? primaryColor : textPrimary);
            tvLabel.setTypeface(null, isSelected || COLLEGE_OFF_CAMPUS.equals(code) ? Typeface.BOLD : Typeface.NORMAL);
            row.addView(tvLabel);

            if (isSelected) {
                TextView tvCheck = new TextView(requireContext());
                tvCheck.setText("✓");
                tvCheck.setTextColor(primaryColor);
                tvCheck.setTextSize(15f);
                tvCheck.setTypeface(null, Typeface.BOLD);
                row.addView(tvCheck);
            }

            row.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                callback.onSelected(code, label);
                dismiss.run();
            });
            listContainer.addView(row);
        }

        sheet.addView(scrollView);

        MaterialButton btnCancel = new MaterialButton(requireContext());
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        cancelParams.topMargin = dp(10);
        btnCancel.setLayoutParams(cancelParams);
        btnCancel.setText("Cancel");
        btnCancel.setAllCaps(false);
        btnCancel.setTextColor(resolveThemeColor(android.R.attr.textColorPrimary));
        btnCancel.setBackgroundTintList(ColorStateList.valueOf(resolveThemeColor(com.google.android.material.R.attr.colorSurfaceVariant)));
        btnCancel.setCornerRadius(dp(14));
        btnCancel.setOnClickListener(v -> dismiss.run());
        sheet.addView(btnCancel);

        scrim.setOnClickListener(v -> dismiss.run());
        overlay.addView(sheet);
        contentRoot.addView(overlay);

        scrim.animate().alpha(1f).setDuration(200).start();
        sheet.animate().translationY(0f).alpha(1f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void showInlineError(String message) {
        if (!isAdded()) return;
        if (cardLoginForm != null) {
            TransitionManager.beginDelayedTransition(cardLoginForm);
        }
        if (tvLoginError != null) {
            tvLoginError.setText(message);
        }
        if (cardLoginError != null) {
            cardLoginError.setVisibility(View.VISIBLE);
        }
        if (cardLoginForm != null) {
            int haptic = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    ? HapticFeedbackConstants.REJECT
                    : HapticFeedbackConstants.LONG_PRESS;
            cardLoginForm.performHapticFeedback(haptic);
            ObjectAnimator.ofFloat(cardLoginForm, "translationX",
                            0f, -14f, 14f, -10f, 10f, -5f, 5f, 0f)
                    .setDuration(380)
                    .start();
        }
    }

    private void hideInlineError() {
        if (cardLoginError != null && cardLoginError.getVisibility() != View.GONE) {
            if (cardLoginForm != null) {
                TransitionManager.beginDelayedTransition(cardLoginForm);
            }
            cardLoginError.setVisibility(View.GONE);
        }
    }

    private String formatAuthError(@Nullable Exception e, boolean isRegistration) {
        if (e instanceof FirebaseNetworkException) {
            return "No internet connection. Please check your network and try again.";
        }
        if (e instanceof FirebaseAuthUserCollisionException) {
            return "This UM email is already registered. Try logging in instead.";
        }
        if (e instanceof FirebaseAuthWeakPasswordException) {
            return "Password is too weak. Use at least 6 characters.";
        }
        if (e instanceof FirebaseAuthInvalidUserException) {
            return "No account found with this UM email. Register with Siswamail first.";
        }
        if (e instanceof FirebaseAuthInvalidCredentialsException) {
            return isRegistration
                    ? "Invalid email or password format. Please check and try again."
                    : "Incorrect email or password. Please check and try again.";
        }
        if (e instanceof FirebaseAuthException) {
            String code = ((FirebaseAuthException) e).getErrorCode();
            if ("ERROR_TOO_MANY_REQUESTS".equals(code)) {
                return "Too many failed attempts. Please wait a moment and try again.";
            }
            if ("ERROR_INVALID_CREDENTIAL".equals(code) || "ERROR_WRONG_PASSWORD".equals(code)) {
                return "Incorrect email or password. Please check and try again.";
            }
            if ("ERROR_USER_DISABLED".equals(code)) {
                return "This account has been disabled. Contact JPPHB Admin.";
            }
        }
        String msg = (e != null && e.getLocalizedMessage() != null) ? e.getLocalizedMessage() : "";
        if (msg.toLowerCase(Locale.ROOT).contains("network")) {
            return "No internet connection. Please check your network and try again.";
        }
        return isRegistration
                ? "Couldn't create account. Please check your details and try again."
                : "Sign in failed. Please check your email and password.";
    }

    private String getTrimmedText(@Nullable TextInputEditText editText) {
        if (editText == null || editText.getText() == null) return "";
        return editText.getText().toString().trim();
    }

    private String getStringOrDefault(DocumentSnapshot snapshot, String key, String defaultValue) {
        String val = snapshot.getString(key);
        return (val != null && !val.isEmpty()) ? val : defaultValue;
    }

    private void showBanner(String message) {
        if (isAdded()) {
            GlassBanner.show(getActivity(), message);
        }
    }

    private void updateRoleUI() {
        if (!isAdded()) return;
        int activeBg = resolveThemeColor(com.google.android.material.R.attr.colorSurface);
        int activeText = resolveThemeColor(android.R.attr.textColorPrimary);
        int inactiveText = resolveThemeColor(android.R.attr.textColorSecondary);

        boolean isResident = (selectedGroup == ToggleGroup.COMMUNITY);
        applySegmentStyle(btnRoleCommunity, isResident, activeBg, activeText, inactiveText);
        applySegmentStyle(btnRoleOperations, !isResident, activeBg, activeText, inactiveText);

        if (tilEmail != null) {
            tilEmail.setHint(getString(isResident ? R.string.hint_email : R.string.hint_email_staff));
        }

        updateRegisterLinkText();
    }

    private void updateRegisterLinkText() {
        if (tvRegister == null || !isAdded()) return;

        boolean isResident = (selectedGroup == ToggleGroup.COMMUNITY);
        String fullText;
        String accentPart;
        if (!isResident) {
            fullText = getString(R.string.hint_register_staff);
            accentPart = "Contact JPPHB Admin";
        } else if (isRegisterMode) {
            fullText = getString(R.string.hint_already_have_account);
            accentPart = "Log In";
        } else {
            fullText = getString(R.string.hint_register);
            accentPart = "Register with Siswamail";
        }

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
