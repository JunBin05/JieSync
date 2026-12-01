package my.edu.um.jiesync;

import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import my.edu.um.jiesync.notifications.NotificationHelper;
import my.edu.um.jiesync.ui.HeatmapScreen;
import my.edu.um.jiesync.ui.LoginScreen;
import my.edu.um.jiesync.ui.OperationsQueueScreen;
import my.edu.um.jiesync.ui.ProfileLeaderboardScreen;
import my.edu.um.jiesync.ui.ReportIncidentScreen;

public class MainActivity extends AppCompatActivity {

    private BottomNavigationView bottomNav;
    private View dockContainer;
    private boolean suppressNavSelection = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bottomNav = findViewById(R.id.bottom_navigation);
        dockContainer = findViewById(R.id.dock_container);

        getSupportFragmentManager().addOnBackStackChangedListener(this::syncChromeWithCurrentFragment);

        // FR4.3: ask once for notification permission (Android 13+) so ticket updates can be shown
        NotificationHelper.requestPermissionIfNeeded(this);

        // Start at Screen 01 (Login)
        if (savedInstanceState == null) {
            loadFragment(new LoginScreen(), false);
        }

        if (bottomNav != null) {
            bottomNav.setOnItemSelectedListener(item -> {
                if (suppressNavSelection) return true;
                bottomNav.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
                int itemId = item.getItemId();
                if (itemId == R.id.nav_heatmap) {
                    if (!(current instanceof HeatmapScreen)) {
                        loadFragment(new HeatmapScreen(), true);
                    }
                    return true;
                } else if (itemId == R.id.nav_report) {
                    if (!(current instanceof ReportIncidentScreen)) {
                        loadFragment(new ReportIncidentScreen(), true);
                    }
                    return true;
                } else if (itemId == R.id.nav_profile) {
                    if (!(current instanceof ProfileLeaderboardScreen)) {
                        loadFragment(new ProfileLeaderboardScreen(), true);
                    }
                    return true;
                }
                return false;
            });
        }
    }

    public void loadFragment(Fragment fragment) {
        loadFragment(fragment, true);
    }

    public void loadFragment(Fragment fragment, boolean addToBackStack) {
        FragmentTransaction transaction = getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(
                        R.anim.ios_enter,
                        R.anim.ios_exit,
                        R.anim.ios_pop_enter,
                        R.anim.ios_pop_exit
                )
                .replace(R.id.fragment_container, fragment);
        if (addToBackStack) {
            transaction.addToBackStack(null);
        }
        transaction.commit();
        updateChromeForFragment(fragment);
    }

    private void syncChromeWithCurrentFragment() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        updateChromeForFragment(current);
    }

    private void updateChromeForFragment(Fragment fragment) {
        boolean showStudentDock = !(fragment instanceof LoginScreen) && !(fragment instanceof OperationsQueueScreen);
        setDockVisible(showStudentDock);

        if (bottomNav != null && showStudentDock) {
            suppressNavSelection = true;
            if (fragment instanceof HeatmapScreen) {
                bottomNav.setSelectedItemId(R.id.nav_heatmap);
            } else if (fragment instanceof ReportIncidentScreen) {
                bottomNav.setSelectedItemId(R.id.nav_report);
            } else if (fragment instanceof ProfileLeaderboardScreen) {
                bottomNav.setSelectedItemId(R.id.nav_profile);
            }
            suppressNavSelection = false;
        }
    }

    private void setDockVisible(boolean visible) {
        if (dockContainer == null) return;
        if (visible) {
            if (dockContainer.getVisibility() != View.VISIBLE) {
                dockContainer.setVisibility(View.VISIBLE);
                dockContainer.setAlpha(0f);
                dockContainer.setTranslationY(48f);
                dockContainer.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(260)
                        .setInterpolator(new DecelerateInterpolator(2.2f))
                        .start();
            }
        } else {
            dockContainer.animate().cancel();
            dockContainer.setVisibility(View.GONE);
        }
    }
}
