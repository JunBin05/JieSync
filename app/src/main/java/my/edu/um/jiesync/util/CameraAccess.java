package my.edu.um.jiesync.util;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

/**
 * Camera permission checks for taking report and repair-proof photos.
 *
 * The Door QR scanner library (zxing-android-embedded) adds the CAMERA permission to the merged
 * manifest. Once an app declares CAMERA, Android refuses to start the camera app for a photo
 * (ACTION_IMAGE_CAPTURE) with a SecurityException until the user has granted that permission, so
 * the permission has to be requested before every camera launch.
 */
public final class CameraAccess {

    public static final String PERMISSION = Manifest.permission.CAMERA;

    private CameraAccess() {}

    /** True when the camera app can be started for a photo. */
    public static boolean isGranted(@NonNull Context context) {
        return ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Call right after the user refused the permission. True when Android will no longer show the
     * permission dialog ("Don't allow" chosen twice), so only the app's Settings page can turn it on.
     */
    public static boolean isBlockedAfterRefusal(@NonNull Fragment fragment) {
        return !fragment.shouldShowRequestPermissionRationale(PERMISSION);
    }

    /** Opens this app's page in system Settings, where the user can allow the camera. */
    public static void openAppSettings(@NonNull Context context) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.getPackageName(), null));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
            // No Settings screen to open; the banner already tells the user what to do.
        }
    }
}
