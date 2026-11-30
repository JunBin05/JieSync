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
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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

    private ViewGroup cardLoginForm;
    private View cardLoginError;
    private TextView tvLoginError;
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

        bindViews(view);
        updateRoleUI();
        setupListeners();

        // Tactile spring feedback & subtle entrance choreography
        UiMotion.attachSpringPress(btnRoleCommunity, btnRoleOperations, btnLogin, tvForgotPassword, tvRegister);
        UiMotion.playSubtleEntrance(view.findViewById(R.id.login_content_root));

        FirebaseUser currentUser = mAuth.getCurrentUser();
        if (currentUser != null) {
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
        if (etDefaultZone != null) etDefaultZone.addTextChangedListener(clearOnType);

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
        String defaultZone = getTrimmedText(etDefaultZone).toUpperCase(Locale.ROOT);
        String email = getTrimmedText(etEmail).toLowerCase(Locale.ROOT);
        String password = getTrimmedText(etPassword);

        if (TextUtils.isEmpty(fullName)) {
            if (tilFullName != null) tilFullName.setError("Full name is required");
            return;
        }
        if (TextUtils.isEmpty(defaultZone)) {
            defaultZone = "KK10";
        }
        if (!validateCredentials(email, password)) return;

        if (STRICT_UM_DOMAIN_ONLY
                && !email.endsWith("@siswa.um.edu.my")
                && !email.endsWith("@um.edu.my")) {
            if (tilEmail != null) tilEmail.setError("Use your @siswa.um.edu.my or @um.edu.my email");
            return;
        }

        final String assignedRole = ROLE_STUDENT;
        final String finalZone = defaultZone;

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
                    userDoc.put(KEY_DEFAULT_ZONE, finalZone);
                    userDoc.put(KEY_WATER_SAVED, 0.0);
                    userDoc.put(KEY_REPORTS_COUNT, 0);
                    userDoc.put(KEY_VERIFICATIONS_COUNT, 0);
                    userDoc.put("createdAt", Timestamp.now());

                    db.collection("users").document(uid)
                            .set(userDoc)
                            .addOnSuccessListener(unused -> {
                                if (!isAdded()) return;
                                saveSessionToPrefs(uid, email, fullName, assignedRole, finalZone, 0.0, 0, 0);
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

                        double waterSaved = snapshot.getDouble(KEY_WATER_SAVED) != null ? snapshot.getDouble(KEY_WATER_SAVED) : 0.0;
                        Long reportsLong = snapshot.getLong(KEY_REPORTS_COUNT);
                        Long verifLong = snapshot.getLong(KEY_VERIFICATIONS_COUNT);
                        int reportsCount = reportsLong != null ? reportsLong.intValue() : 0;
                        int verificationsCount = verifLong != null ? verifLong.intValue() : 0;

                        if (selectedGroup == ToggleGroup.OPERATIONS && ROLE_STUDENT.equals(role)) {
                            showInlineError("Access denied: this account is registered as a UM Resident, not Maintenance Staff.");
                            mAuth.signOut();
                            return;
                        }

                        saveSessionToPrefs(uid, email, fullName, role, defaultZone, waterSaved, reportsCount, verificationsCount);
                        routeByRole(role);
                    } else {
                        String inferredRole = (fallbackEmail != null && fallbackEmail.endsWith("@um.edu.my"))
                                ? ROLE_STAFF : ROLE_STUDENT;
                        if (selectedGroup == ToggleGroup.OPERATIONS && ROLE_STUDENT.equals(inferredRole)) {
                            showInlineError("Access denied: Maintenance Staff accounts require an @um.edu.my email.");
                            mAuth.signOut();
                            return;
                        }
                        saveSessionToPrefs(uid, fallbackEmail != null ? fallbackEmail : "", "UM User", inferredRole, "KK10", 0.0, 0, 0);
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
        activity.getSupportFragmentManager().popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        activity.loadFragment(new LoginScreen(), false);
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
        if (tilDefaultZone != null) tilDefaultZone.setError(null);
        if (tilEmail != null) tilEmail.setError(null);
        if (tilPassword != null) tilPassword.setError(null);
        hideInlineError();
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
